package org.linuxdo.android.net.proxy

import android.net.Network
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import org.linuxdo.android.net.NativeTunnelCore
import org.linuxdo.android.net.TunnelConfig
import org.linuxdo.android.net.anycast.AnycastPool
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 单笔 CONNECT 代理请求的诊断记录 */
data class LocalProxyTrace(
    val host: String,
    val port: Int,
    val upstreamIp: String,
    val recordSplit: Boolean,
    val error: String?,
    val elapsedMs: Long,
) {
    override fun toString(): String = buildString {
        append(host).append(':').append(port)
        append(" -> ").append(upstreamIp)
        append(if (recordSplit) " [RECORD-SPLIT]" else " [DIRECT]")
        append(" ").append(elapsedMs).append("ms")
        error?.let { append(" ERR=").append(it) }
    }
}

/**
 * 本地 HTTP CONNECT 代理服务器与 TLS Record 级分片服务（零 DoH 全端直连方案 路径 B）。
 *
 * 核心机制（RFC 8446 §5.1 / design §3.2）：
 * 1. 监听 127.0.0.1 动态端口，提供本地 HTTP CONNECT 隧道；
 * 2. 对目标域名（*.linux.do）：跳过系统 DNS，直连 [anycastPool] 优选出的 Anycast IP；
 * 3. 对 WebView 发出的首个 TLS ClientHello：在 SNI 域名中段切分，重构为两个各自具备完整 5 字节
 *    合法 Record Header 的 TLS Record 分开发送，从根源规避骨干网 DPI 的 TCP 流重组（Stream Reassembly）；
 * 4. 全程下沉至 libtunnel_core.so（C++ 原生层）执行，零明文 SNI 泄露，纳秒级物理延迟控制，高抗逆向防护。
 */
class LocalProxyServer(
    private val targetSuffix: String = TunnelConfig.DEFAULT_TARGET_HOST,
    private val anycastPool: AnycastPool,
) : Closeable {

    private val nativePort: Int = runCatching {
        NativeTunnelCore.startProxy(targetSuffix)
    }.getOrElse { -1 }

    /** 内核动态分配的本地监听端口（由 libtunnel_core.so 提供） */
    val port: Int get() = if (nativePort > 0) nativePort else NativeTunnelCore.getProxyPort()

    fun traces(): List<LocalProxyTrace> = emptyList()

    init {
        anycastPool.winner()?.let { winnerIp ->
            runCatching { NativeTunnelCore.setProxyUpstreamIp(winnerIp) }
        }
        Log.i(TAG, "LocalProxyServer (Native Engine) running on 127.0.0.1:$port (target: $targetSuffix)")
    }

    private val bypassLock = Any()
    private val bypassThreadCounter = AtomicInteger(1)
    private val bypassExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "PhysicalBypass-${bypassThreadCounter.getAndIncrement()}").apply { isDaemon = true }
    }
    @Volatile private var bypassServerSocket: ServerSocket? = null
    @Volatile private var bypassRunning: Boolean = false
    @Volatile private var bypassPort: Int = 0
    @Volatile private var activeBypassNetwork: Network? = null
    @Volatile private var bypassDeniedCallback: (() -> Unit)? = null

    /**
     * 更新物理网卡绕过代理的绑网状态：
     * - 传入非空 [network] 时确保本地绕过 CONNECT 转发端口就绪并返回端口号；
     * - 传入 null 时停用转发目标并返回 0。
     */
    fun updateBypassNetwork(network: Network?, onBypassDenied: (() -> Unit)? = null): Int {
        if (network == null) {
            activeBypassNetwork = null
            bypassDeniedCallback = null
            return 0
        }
        activeBypassNetwork = network
        bypassDeniedCallback = onBypassDenied
        return ensureBypassRelayStarted()
    }

    private fun ensureBypassRelayStarted(): Int {
        val currentPort = bypassPort
        val currentSocket = bypassServerSocket
        if (bypassRunning && currentPort > 0 && currentSocket != null && !currentSocket.isClosed) {
            return currentPort
        }
        synchronized(bypassLock) {
            val existingPort = bypassPort
            val existingSocket = bypassServerSocket
            if (bypassRunning && existingPort > 0 && existingSocket != null && !existingSocket.isClosed) {
                return existingPort
            }
            val server = runCatching {
                ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            }.onFailure {
                Log.w(TAG, "启动物理网卡绕过代理失败: ${it.message}")
            }.getOrNull() ?: return 0
            bypassServerSocket = server
            bypassPort = server.localPort
            bypassRunning = true
            Thread({
                Log.i(TAG, "PhysicalBypassProxy started on 127.0.0.1:${server.localPort}")
                while (bypassRunning && !server.isClosed) {
                    val client = try {
                        server.accept()
                    } catch (_: Exception) {
                        break
                    }
                    runCatching { bypassExecutor.execute { handleBypassClient(client) } }
                        .onFailure { runCatching { client.close() } }
                }
            }, "PhysicalBypassAccept").apply { isDaemon = true }.start()
            return server.localPort
        }
    }

    private fun handleBypassClient(client: Socket) {
        client.use { sock ->
            runCatching {
                sock.tcpNoDelay = true
                sock.soTimeout = 8_000
                val rawIn = sock.getInputStream()
                val rawOut = sock.getOutputStream()
                val headBytes = java.io.ByteArrayOutputStream()
                var tail = 0
                while (headBytes.size() < 8192 && tail != 0x0d0a0d0a) {
                    val b = rawIn.read()
                    if (b < 0) return
                    headBytes.write(b)
                    tail = (tail shl 8) or (b and 0xFF)
                }
                if (tail != 0x0d0a0d0a) return
                val firstLine = headBytes.toString(Charsets.US_ASCII.name())
                    .lineSequence().firstOrNull().orEmpty().trim()
                val parts = firstLine.split(' ', limit = 3)
                if (parts.size < 2 || !parts[0].equals("CONNECT", ignoreCase = true)) {
                    logBypass("method", "物理网卡绕过中继拒绝非 CONNECT 请求: ${parts.firstOrNull().orEmpty().take(16)}")
                    rawOut.write("HTTP/1.1 405 Method Not Allowed\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    rawOut.flush()
                    return
                }
                val authority = parts[1].trim()
                val colonIdx = authority.lastIndexOf(':')
                if (colonIdx <= 0 || colonIdx >= authority.length - 1) return
                val rawHost = authority.substring(0, colonIdx).trim()
                val host = if (rawHost.startsWith("[") && rawHost.endsWith("]")) {
                    rawHost.substring(1, rawHost.length - 1)
                } else rawHost
                val port = authority.substring(colonIdx + 1).toIntOrNull() ?: return
                if (port !in 1..65535 || host.isBlank() || isLoopbackHost(host)) return

                val net = activeBypassNetwork
                if (net == null) {
                    logBypass("no-network", "物理网卡绕过中继未绑定物理网络，$host:$port 返回 503")
                    rawOut.write("HTTP/1.1 503 Service Unavailable\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    rawOut.flush()
                    return
                }

                val isTunnelTarget = (isTargetHost(host, targetSuffix) || isTargetHost(host, CHALLENGES_HOST)) && port == 443
                val candidateAddresses = buildList {
                    if (isTunnelTarget) {
                        anycastPool.ordered().take(2).forEach { ip ->
                            runCatching { InetAddress.getByAddress(host, InetAddress.getByName(ip).address) }
                                .getOrNull()?.let(::add)
                        }
                    }
                    runCatching {
                        net.getAllByName(host).sortedBy { if (it is Inet4Address) 0 else 1 }.take(3)
                    }.getOrDefault(emptyList()).forEach { addr ->
                        if (none { it.hostAddress == addr.hostAddress }) add(addr)
                    }
                }.take(3)

                var upstream: Socket? = null
                var permissionDenied = false
                val failures = mutableListOf<String>()
                for (addr in candidateAddresses) {
                    val candidate = Socket()
                    try {
                        candidate.tcpNoDelay = true
                        net.bindSocket(candidate)
                        candidate.connect(InetSocketAddress(addr, port), 6_000)
                        upstream = candidate
                        break
                    } catch (error: Exception) {
                        runCatching { candidate.close() }
                        failures += "${addr.hostAddress}→${error.javaClass.simpleName}(${error.message.orEmpty().take(60)})"
                        if (isPermissionDenied(error)) {
                            permissionDenied = true
                            bypassDeniedCallback?.invoke()
                            break
                        }
                    }
                }
                if (upstream == null) {
                    val status = if (permissionDenied) "503 Service Unavailable" else "502 Bad Gateway"
                    logBypass(
                        "connect-failed",
                        "物理网卡绕过中继连接 $host:$port 失败，返回 ${status.substringBefore(' ')}: " +
                            "候选 ${candidateAddresses.size} 个，权限拒绝=$permissionDenied " +
                            failures.joinToString("; ").ifEmpty { "无可用地址(Anycast 与物理网 DNS 均为空)" },
                    )
                    rawOut.write("HTTP/1.1 $status\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    rawOut.flush()
                    return
                }
                logBypass(
                    "connected-$host",
                    "物理网卡绕过中继已连通 $host:$port via ${upstream.inetAddress?.hostAddress}" +
                        if (failures.isEmpty()) "" else "（先失败: ${failures.joinToString("; ")}）",
                )

                upstream.use { remote ->
                    rawOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    rawOut.flush()
                    sock.soTimeout = 300_000
                    remote.soTimeout = 300_000
                    val remoteIn = remote.getInputStream()
                    val remoteOut = remote.getOutputStream()
                    if (isTunnelTarget && !relayInitialTlsRecordWithSplit(rawIn, remoteOut, host)) {
                        logBypass("tls-head-$host", "物理网卡绕过中继未收到 $host 的 TLS 首包，客户端已断开")
                        return
                    }
                    val reversePump = bypassExecutor.submit {
                        pumpHalfDuplex(remoteIn, rawOut, sock, "upstream->client", host)
                    }
                    try {
                        pumpHalfDuplex(rawIn, remoteOut, remote, "client->upstream", host)
                    } finally {
                        runCatching { reversePump.get(2, TimeUnit.SECONDS) }
                    }
                }
            }.onFailure { error ->
                // Gecko 的空闲预连接迟迟不发请求头会读超时，属正常现象，不记。
                if (error is java.net.SocketTimeoutException) return@onFailure
                logBypass("relay-error", "物理网卡绕过中继异常: ${error.javaClass.simpleName}(${error.message.orEmpty().take(80)})")
            }
        }
    }

    private val bypassLogThrottle = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** 中继结果写入诊断日志：Gecko 只会报出笼统的加载失败码，具体卡在哪一步只有这里知道。同类事件 10 秒内只记一次。 */
    private fun logBypass(key: String, message: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        val last = bypassLogThrottle[key]
        if (last != null && now - last < BYPASS_LOG_THROTTLE_MS) return
        bypassLogThrottle[key] = now
        if (bypassLogThrottle.size > 64) bypassLogThrottle.clear()
        org.linuxdo.android.net.NetDiagnostics.log(message)
    }

    private fun relayInitialTlsRecordWithSplit(
        clientIn: InputStream,
        remoteOut: OutputStream,
        host: String,
    ): Boolean {
        val header = ByteArray(5)
        val headerRead = readExactOrEof(clientIn, header, 0, 5)
        if (headerRead <= 0) return false
        if (headerRead < 5) {
            remoteOut.write(header, 0, headerRead)
            remoteOut.flush()
            return true
        }
        val recordType = header[0].toInt() and 0xFF
        val recordLen = ((header[3].toInt() and 0xFF) shl 8) or (header[4].toInt() and 0xFF)
        if (recordType != 0x16 || recordLen <= 0 || recordLen > 16384) {
            remoteOut.write(header, 0, 5)
            remoteOut.flush()
            return true
        }
        val payload = ByteArray(recordLen)
        val payloadRead = readExactOrEof(clientIn, payload, 0, recordLen)
        if (payloadRead < recordLen) {
            remoteOut.write(header, 0, 5)
            if (payloadRead > 0) remoteOut.write(payload, 0, payloadRead)
            remoteOut.flush()
            return payloadRead >= 0
        }
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val sniIdx = findAsciiIgnoreCase(payload, hostBytes)
        if (sniIdx <= 4) {
            remoteOut.write(header, 0, 5)
            remoteOut.write(payload, 0, recordLen)
            remoteOut.flush()
            return true
        }
        val splitOffset = sniIdx + (hostBytes.size / 2)
        val len1 = splitOffset
        val len2 = recordLen - splitOffset
        val h1 = byteArrayOf(header[0], header[1], header[2], ((len1 ushr 8) and 0xFF).toByte(), (len1 and 0xFF).toByte())
        val h2 = byteArrayOf(header[0], header[1], header[2], ((len2 ushr 8) and 0xFF).toByte(), (len2 and 0xFF).toByte())
        remoteOut.write(h1)
        remoteOut.write(payload, 0, len1)
        remoteOut.flush()
        Thread.sleep(15L)
        remoteOut.write(h2)
        remoteOut.write(payload, splitOffset, len2)
        remoteOut.flush()
        return true
    }

    private fun readExactOrEof(input: InputStream, buffer: ByteArray, offset: Int, length: Int): Int {
        var total = 0
        while (total < length) {
            val n = input.read(buffer, offset + total, length - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun findAsciiIgnoreCase(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        for (i in 0..(haystack.size - needle.size)) {
            var match = true
            for (j in needle.indices) {
                val a = haystack[i + j].toInt() and 0xFF
                val b = needle[j].toInt() and 0xFF
                val la = if (a in 65..90) a + 32 else a
                val lb = if (b in 65..90) b + 32 else b
                if (la != lb) {
                    match = false
                    break
                }
            }
            if (match) return i
        }
        return -1
    }

    private fun pumpHalfDuplex(
        input: InputStream,
        output: OutputStream,
        targetSocket: Socket,
        direction: String,
        host: String,
    ) {
        val buf = ByteArray(16384)
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                output.write(buf, 0, n)
                output.flush()
            }
            runCatching { targetSocket.shutdownOutput() }
        } catch (error: Exception) {
            logBypass(
                "pump-$direction-$host",
                "物理网卡绕过中继传输中断($direction $host): ${error.javaClass.simpleName}: ${error.message.orEmpty().take(80)}",
            )
            runCatching { targetSocket.close() }
        }
    }

    private fun isTargetHost(host: String, suffix: String): Boolean {
        val h = host.trimEnd('.').lowercase()
        val s = suffix.trimEnd('.').lowercase()
        return h == s || h.endsWith(".$s")
    }

    private fun isLoopbackHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "127.0.0.1" || h == "::1" || h == "localhost"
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

    override fun close() {
        bypassRunning = false
        bypassPort = 0
        activeBypassNetwork = null
        bypassDeniedCallback = null
        runCatching { bypassServerSocket?.close() }
        bypassServerSocket = null
        runCatching { bypassExecutor.shutdownNow() }
        runCatching { NativeTunnelCore.stopProxy() }
        Log.i(TAG, "LocalProxyServer stopped")
    }

    companion object {
        private const val TAG = "LocalProxyServer"
        private const val BYPASS_LOG_THROTTLE_MS = 10_000L

        /** Cloudflare Turnstile 挑战平台后缀，仅允许其根域及实际验证使用的子域。 */
        const val CHALLENGES_HOST = "challenges.cloudflare.com"

        /**
         * 为系统原生 WebView 挂载本地代理反向绕过（Task 3.1）。
         *
         * 启用 [ProxyConfig.Builder.setReverseBypassEnabled]：
         * 仅目标域名（*.linux.do 以及 challenges.cloudflare.com 后缀）导流进入本地代理，hCaptcha / CDN 等第三方域名维持系统直连。
         */
        fun applyWebViewProxyOverride(
            localPort: Int,
            host: String = TunnelConfig.DEFAULT_TARGET_HOST,
            includeChallenges: Boolean = true,
            onApplied: (() -> Unit)? = null,
        ) {
            if (localPort <= 0 || !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                webViewProxyActive = false
                Log.w(TAG, "WebViewFeature.PROXY_OVERRIDE is not supported on this device")
                return
            }
            webViewProxyActive = false

            val builder = ProxyConfig.Builder().addProxyRule("127.0.0.1:$localPort")
            val reverseBypass = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE_REVERSE_BYPASS)
            if (reverseBypass) {
                builder.addBypassRule(host)
                    .addBypassRule("*.$host")
                if (includeChallenges) {
                    builder.addBypassRule(CHALLENGES_HOST)
                        .addBypassRule("*.$CHALLENGES_HOST")
                }
                builder.setReverseBypassEnabled(true)
            } else {
                builder.addBypassRule("*.hcaptcha.com")
                    .addBypassRule("hcaptcha.com")
                if (!includeChallenges) {
                    builder.addBypassRule(CHALLENGES_HOST)
                        .addBypassRule("*.$CHALLENGES_HOST")
                }
            }
            // 反向绕过时只有目标域会进代理，native 层据此拒绝其他目的地，防止被同机其他 App 借道
            runCatching { NativeTunnelCore.setAllowNonTarget(!reverseBypass) }

            // 注意：绝不调用 removeImplicitRules()，否则会导致 127.0.0.1 回环送入代理死锁
            ProxyController.getInstance().setProxyOverride(
                builder.build(),
                { it.run() },
                {
                    webViewProxyActive = true
                    Log.i(TAG, "WebView ProxyController active: 127.0.0.1:$localPort (target: $host, challenges: $includeChallenges)")
                    onApplied?.invoke()
                },
            )
        }

        /** 取消 WebView 代理挂载（让渡系统网络 / VPN） */
        fun clearWebViewProxyOverride(onCleared: (() -> Unit)? = null) {
            webViewProxyActive = false
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
            ProxyController.getInstance().clearProxyOverride({ it.run() }) {
                Log.i(TAG, "WebView ProxyController cleared")
                onCleared?.invoke()
            }
        }

        /** 已由 ProxyController 确认生效的 WebView CONNECT 通道。 */
        fun isWebViewProxyActive(): Boolean = webViewProxyActive

        @Volatile private var webViewProxyActive: Boolean = false
    }
}
