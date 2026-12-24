package org.linuxdo.android.net

import android.util.Log
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * 原生 DoH + ECH 应用级故障感知与安全重试拦截器。
 *
 * 核心设计：
 * 1. 注册在应用级拦截器链（builder.addInterceptor，位于最外层），能完整感知 DNS、连接建立与 TLS 握手全程异常。
 * 2. 失败仅上报协调器，绝不在拦截器内部同步执行耗时重构或关闭旧 Profile。
 * 3. 严格遵循幂等性：
 *    - 仅对 GET / HEAD 且非 one-shot 的只读请求最多重试一次（附带 X-Doh-Retried 标头防循环）；
 *    - POST / PUT / DELETE 等写操作发生异常时立即抛出，绝对不自动重放！
 */
class DohFailoverInterceptor(
    private val coordinator: DohFailoverCoordinator,
) : Interceptor {

    companion object {
        private const val TAG = "DohFailover"
        private const val HEADER_RETRIED = "X-Doh-Retried"
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val currentEpoch = coordinator.currentEpoch.get()

        try {
            return chain.proceed(request)
        } catch (e: IOException) {
            val isVpnBypassFallback = e.message?.contains("vpn_bypass_denied") == true
            val host = request.url.host.lowercase()
            val isStaticCdnOrImage = request.tag(SiteImageGateInterceptor.PassiveImageRequest::class.java) != null ||
                host == "ldstatic.com" || host.endsWith(".ldstatic.com")
            // 1. 仅对主站 DoH 故障上报节点惩罚；静态 CDN/图片连接抖动与严格 VPN 拒绝绕过不误杀健康 DoH 节点
            val shouldReportServerFailure = !isVpnBypassFallback &&
                coordinator.isFailoverEligible(e) &&
                (!isStaticCdnOrImage || coordinator.isDefinitiveDohEchError(e))
            val maySwitchEpoch = if (shouldReportServerFailure) {
                coordinator.reportFailure(currentEpoch.generation, currentEpoch.server.id, e)
            } else false

            // 2. 幂等安全重试检查（显式附件/媒体下载由下载编排层自行控制超时、取消与通道切换，不在拦截器内同步重放）
            val isExplicitDownload = request.tag(SiteImageGateInterceptor.ExplicitDownloadRequest::class.java) != null
            val isIdempotent = request.method in listOf("GET", "HEAD")
            val isOneShot = request.body?.isOneShot() == true
            val hasRetried = request.header(HEADER_RETRIED) != null

            if (!isExplicitDownload && isIdempotent && !isOneShot && !hasRetried &&
                (isVpnBypassFallback || coordinator.isFailoverEligible(e))
            ) {
                Log.w(TAG, "只读请求 ${request.method} ${request.url} 遭遇网络异常: ${e.message}，准备单次幂等重试...")
                val nextEpoch = if (maySwitchEpoch) {
                    runBlocking { coordinator.awaitOrGetNextEpoch(currentEpoch.generation) }
                } else {
                    coordinator.currentEpoch.get()
                }

                val retryRequest = request.newBuilder()
                    .header(HEADER_RETRIED, "1")
                    .build()
                if (nextEpoch.generation > currentEpoch.generation) {
                    Log.i(TAG, "使用新代次 [gen ${nextEpoch.generation}: ${nextEpoch.server.name}] 发起单次重试")
                    return coordinator.clientForRequest(retryRequest, nextEpoch).newCall(retryRequest).execute()
                }
                // 首次抖动尚未跨代次时，淘汰当前卡死的连接/Anycast 节点并在同代次发起 1 次无感重试
                coordinator.onIdempotentSingleFailureRetry(currentEpoch.generation)
                Log.i(TAG, "单次故障尚未切换代次，轮换直连节点并清理空闲连接后发起 1 次幂等重试")
                return coordinator.clientForRequest(retryRequest, nextEpoch).newCall(retryRequest).execute()
            }

            // 凡是不符合重试条件（如 POST 请求、已重试过、或无新代次），如实抛出原始异常
            throw e
        }
    }
}
