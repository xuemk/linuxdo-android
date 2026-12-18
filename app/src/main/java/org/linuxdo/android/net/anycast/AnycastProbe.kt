package org.linuxdo.android.net.anycast

import android.net.Network
import android.system.ErrnoException
import android.system.OsConstants
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.linuxdo.android.net.DohPresets
import org.linuxdo.android.net.DohServer
import org.linuxdo.android.net.DohTransport
import org.linuxdo.android.net.NativeTunnelCore
import org.linuxdo.android.net.TunnelConfig

/**
 * 单个节点的探测结果。[elapsedMs] 为 TCP connect 与 TLS 握手的总耗时，仅在 [ok] 为 true 时有意义。
 */
data class ProbeResult(
    val ip: String,
    val ok: Boolean,
    val elapsedMs: Long,
    val failure: String? = null,
)

/**
 * Anycast 节点健康探测。
 *
 * **判据必须是完整的 TLS 握手，绝不能用 TCP 可达性。** 实测四个 CF Anycast IP（含此前被误判为
 * 「物理不可达」的两个）的 TCP 443 全部 OPEN，而携带目标域名的 TLS 握手全部在 0.2~0.4s 内被
 * 主动 RST —— 若以 TCP Ping 为判据，整池会恒被判为健康，淘汰机制形同虚设。
 */
object AnycastProbe {

    /** Cloudflare 全网统一的 ECH `public_name`，由 libtunnel_core.so 解密提供 */
    val PUBLIC_NAME: String = runCatching { NativeTunnelCore.getProbeSni() }.getOrElse { "" }

    const val DEFAULT_CONNECT_TIMEOUT_MS = 3_000
    const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 5_000

    fun probe(
        ip: String,
        connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
        handshakeTimeoutMs: Int = DEFAULT_HANDSHAKE_TIMEOUT_MS,
        network: Network? = null,
        onBypassDenied: (() -> Unit)? = null,
    ): ProbeResult {
        val startedAt = System.nanoTime()
        var raw: Socket? = null
        return try {
            raw = Socket().apply {
                tcpNoDelay = true
                if (network != null) {
                    try {
                        network.bindSocket(this)
                    } catch (bindError: Exception) {
                        if (isPermissionDenied(bindError)) {
                            onBypassDenied?.invoke()
                        }
                        throw bindError
                    }
                }
                connect(InetSocketAddress(ip, HTTPS_PORT), connectTimeoutMs)
                soTimeout = handshakeTimeoutMs
            }
            handshake(raw)
            ProbeResult(ip = ip, ok = true, elapsedMs = elapsedMsSince(startedAt))
        } catch (error: Exception) {
            ProbeResult(
                ip = ip,
                ok = false,
                elapsedMs = elapsedMsSince(startedAt),
                failure = "${error.javaClass.simpleName}:${error.message ?: ""}",
            )
        } finally {
            runCatching { raw?.close() }
        }
    }

    private fun isPermissionDenied(error: Throwable): Boolean {
        var cur: Throwable? = error
        repeat(4) {
            if (cur == null) return false
            if (cur is ErrnoException && (cur.errno == OsConstants.EPERM || cur.errno == OsConstants.EACCES)) {
                return true
            }
            val msg = cur.message.orEmpty()
            if (msg.contains("EPERM", ignoreCase = true) ||
                msg.contains("Operation not permitted", ignoreCase = true) ||
                msg.contains("Permission denied", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun handshake(raw: Socket) {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        (factory.createSocket(raw, PUBLIC_NAME, HTTPS_PORT, false) as SSLSocket).use { ssl ->
            ssl.sslParameters = ssl.sslParameters.apply {
                serverNames = listOf(SNIHostName(PUBLIC_NAME))
            }
            ssl.startHandshake()
        }
    }

    /**
     * 按需单点回源校验：仅对未知借壳节点或出现回源疑难错误的当前节点执行 1 次无 Cookie ECH 请求，
     * 校验 `GET https://linux.do/cdn-cgi/trace` 返回 `h=linux.do`，杜绝全池并发扫描带来额外特征。
     */
    fun verifyZoneOrigin(
        ip: String,
        targetHost: String = TunnelConfig.DEFAULT_TARGET_HOST,
        network: Network? = null,
        onBypassDenied: (() -> Unit)? = null,
        dohServer: DohServer = DohPresets.SHIHUANG_DOH,
    ): Boolean {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return false
        val fixedAddr = runCatching {
            InetAddress.getByAddress(targetHost, InetAddress.getByName(cleanIp).address)
        }.getOrNull() ?: return false
        val netHandle = network?.networkHandle ?: 0L
        val transport = runCatching {
            DohTransport(dohServer, networkHandle = netHandle)
        }.getOrElse {
            if (dohServer != DohPresets.SHIHUANG_DOH) {
                runCatching { DohTransport(DohPresets.SHIHUANG_DOH, networkHandle = netHandle) }.getOrNull()
            } else null
        } ?: return false
        return try {
            val builder = OkHttpClient.Builder()
                .cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .callTimeout(6, TimeUnit.SECONDS)
            transport.configure(builder)
            builder.dns(
                object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> {
                        val h = hostname.trimEnd('.').lowercase()
                        return if (h == targetHost.lowercase() || h.endsWith(".${targetHost.lowercase()}")) {
                            listOf(fixedAddr)
                        } else {
                            network?.getAllByName(hostname)?.toList()?.ifEmpty { Dns.SYSTEM.lookup(hostname) }
                                ?: Dns.SYSTEM.lookup(hostname)
                        }
                    }
                },
            )
            val client = builder.build()
            val req = Request.Builder()
                .url("https://$targetHost/cdn-cgi/trace")
                .header("Accept", "text/plain")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code != 200) return false
                val body = resp.body?.string().orEmpty()
                body.lineSequence().any { line -> line.trim().equals("h=$targetHost", ignoreCase = true) }
            }
        } catch (error: Exception) {
            if (isPermissionDenied(error) || error.message.orEmpty().contains("vpn_bypass_denied")) {
                onBypassDenied?.invoke()
            }
            false
        } finally {
            runCatching { transport.close() }
        }
    }

    private fun elapsedMsSince(startedAtNanos: Long): Long =
        (System.nanoTime() - startedAtNanos) / 1_000_000

    private const val HTTPS_PORT = 443
}
