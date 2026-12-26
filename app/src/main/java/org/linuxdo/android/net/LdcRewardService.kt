package org.linuxdo.android.net

import android.os.SystemClock
import java.io.IOException
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.linuxdo.android.data.Diagnostics

/** 商户凭据：clientId 与 clientSecret 作为一个整体按账号加密保存，避免只写入一半。 */
data class LdcRewardCredentials(val clientId: String, val clientSecret: String) {
    val isValid: Boolean get() = clientId.isNotBlank() && clientSecret.isNotBlank()

    /** 界面与日志只展示前缀遮罩，任何地方都不输出 clientSecret。 */
    val maskedClientId: String get() = clientId.take(4) + "****"

    companion object {
        private val invisibleChars = setOf('\u200B', '\u200C', '\u200D', '\uFEFF')

        /** 从网页或聊天里复制的凭据常混入空白与零宽字符，会让 Basic Auth 签名错位返回 401。 */
        fun sanitize(input: String): String =
            input.filterNot { it.isWhitespace() || it in invisibleChars }
    }
}

data class LdcRewardTarget(
    val userId: Long,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val topicId: Long,
    val postId: Long,
)

sealed interface LdcRewardResult {
    data class Success(val tradeNo: String?) : LdcRewardResult
    data class Failure(val message: String) : LdcRewardResult
}

/**
 * LDC 积分打赏：对接 POST https://credit.linux.do/epay/pay/distribute（Basic Auth 商户凭据）。
 *
 * 只在用户确认后发起单次请求，不做任何轮询或自动重试；走全局共享通道以继承 DoH / ECH / VPN 策略，
 * 请求目标是独立子站，不经过主站读写闸门，也不会触发主站 429 冷却。
 */
class LdcRewardService(
    private val callFactory: () -> Call.Factory,
    private val diagnostics: Diagnostics,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val recentRewards = ConcurrentHashMap<String, Long>()

    /** 同一楼层同一收款人成功打赏后的防重复剩余秒数；null 表示可以打赏。 */
    fun cooldownRemainingSeconds(target: LdcRewardTarget): Long? {
        val key = cooldownKey(target)
        val until = recentRewards[key] ?: return null
        val remaining = until - SystemClock.elapsedRealtime()
        if (remaining <= 0L) {
            recentRewards.remove(key)
            return null
        }
        return (remaining + 999L) / 1_000L
    }

    suspend fun distribute(
        credentials: LdcRewardCredentials,
        target: LdcRewardTarget,
        amount: BigDecimal,
        remark: String?,
    ): LdcRewardResult {
        if (!credentials.isValid) return LdcRewardResult.Failure("尚未配置 LDC 打赏凭据")
        cooldownRemainingSeconds(target)?.let { seconds ->
            return LdcRewardResult.Failure("刚刚已打赏过这条楼层，请 $seconds 秒后再试")
        }
        val tradeNo = generateTradeNo(target)
        val body = buildJsonObject {
            put("user_id", target.userId)
            put("username", target.username)
            put("amount", JsonPrimitive(amount.stripTrailingZeros()))
            put("out_trade_no", tradeNo)
            remark?.trim()?.takeIf { it.isNotEmpty() }?.let { put("remark", it) }
        }.toString()
        val authorization = "Basic " + android.util.Base64.encodeToString(
            "${credentials.clientId}:${credentials.clientSecret}".toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP,
        )
        val request = Request.Builder()
            .url(DISTRIBUTE_URL)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", authorization)
            .header("Accept", "application/json")
            .build()

        return try {
            val (status, responseBody, mitigated, contentType) = execute(request)
            val parsed = runCatching { json.parseToJsonElement(responseBody) as? JsonObject }.getOrNull()
            val serverMessage = extractServerMessage(parsed, responseBody)
            val data = parsed?.get("data") as? JsonObject
            val errorMessage = parsed?.let { stringOf(it["error_msg"]) ?: stringOf(it["msg"]) }
            when {
                status == 200 && data != null && errorMessage.isNullOrBlank() -> {
                    recentRewards[cooldownKey(target)] = SystemClock.elapsedRealtime() + DUPLICATE_COOLDOWN_MS
                    diagnostics.log("LDC 打赏成功: @${target.username} $amount LDC trade=$tradeNo")
                    LdcRewardResult.Success(stringOf(data["trade_no"]))
                }
                ChallengeDetector.isChallenge(status, mitigated, responseBody, contentType) -> {
                    logFailure(status, tradeNo, credentials, "cloudflare challenge")
                    LdcRewardResult.Failure("credit.linux.do 触发了安全验证，请稍后重试或切换网络")
                }
                !serverMessage.isNullOrBlank() -> {
                    logFailure(status, tradeNo, credentials, serverMessage)
                    LdcRewardResult.Failure(if (status != 200) "$serverMessage (HTTP $status)" else serverMessage)
                }
                status == 401 -> {
                    logFailure(status, tradeNo, credentials, "unauthorized")
                    LdcRewardResult.Failure("凭据无效（HTTP 401），请检查 Client ID 与 Client Secret")
                }
                status == 429 -> {
                    logFailure(status, tradeNo, credentials, "rate limited")
                    LdcRewardResult.Failure("请求过于频繁（HTTP 429），请稍后再试")
                }
                else -> {
                    logFailure(status, tradeNo, credentials, "unexpected response")
                    LdcRewardResult.Failure("打赏失败（HTTP $status）")
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            diagnostics.log("LDC 打赏网络失败: ${error.javaClass.simpleName} trade=$tradeNo")
            LdcRewardResult.Failure("网络连接失败，请检查网络后重试（${error.message ?: error.javaClass.simpleName}）")
        }
    }

    private data class RawResponse(
        val status: Int,
        val body: String,
        val mitigated: String?,
        val contentType: String?,
    )

    private suspend fun execute(request: Request): RawResponse = suspendCancellableCoroutine { continuation ->
        val call = callFactory().newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        RawResponse(
                            it.code,
                            it.body?.string().orEmpty(),
                            it.header("cf-mitigated"),
                            it.header("Content-Type"),
                        )
                    }
                }
                if (!continuation.isActive) return
                result.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = { continuation.resumeWithException(it as? IOException ?: IOException(it)) },
                )
            }
        })
    }

    private fun extractServerMessage(parsed: JsonObject?, rawBody: String): String? {
        if (parsed != null) {
            ERROR_MESSAGE_KEYS.forEach { key -> stringOf(parsed[key])?.let { return it } }
            (parsed["error"] as? JsonObject)?.let { nested ->
                ERROR_MESSAGE_KEYS.forEach { key -> stringOf(nested[key])?.let { return it } }
            }
            return null
        }
        val trimmed = rawBody.trim()
        // 非 JSON（多为网关或拦截页 HTML）只截取开头，避免把整页塞进提示。
        return trimmed.takeIf { it.isNotEmpty() && !trimmed.startsWith("<") }?.let { if (it.length > 200) it.take(200) + "…" else it }
    }

    private fun stringOf(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun logFailure(status: Int, tradeNo: String, credentials: LdcRewardCredentials, reason: String) {
        diagnostics.log(
            "LDC 打赏失败: HTTP $status clientId=${credentials.maskedClientId} secretLen=${credentials.clientSecret.length} " +
                "trade=$tradeNo reason=${reason.take(160)}",
        )
    }

    private fun cooldownKey(target: LdcRewardTarget) = "${target.topicId}_${target.postId}_${target.userId}"

    private fun generateTradeNo(target: LdcRewardTarget): String {
        val random = (1000..9999).random()
        return "LDR_T${target.topicId}_P${target.postId}_${System.currentTimeMillis()}_$random"
    }

    companion object {
        const val DISTRIBUTE_URL = "https://credit.linux.do/epay/pay/distribute"
        const val MERCHANT_CONSOLE_URL = "https://credit.linux.do/merchant"
        val MIN_AMOUNT: BigDecimal = BigDecimal("0.01")
        val MAX_AMOUNT: BigDecimal = BigDecimal("10000")
        private const val DUPLICATE_COOLDOWN_MS = 2 * 60_000L
        private val ERROR_MESSAGE_KEYS = listOf("msg", "error_msg", "message", "errmsg", "error", "error_message", "detail")
    }
}
