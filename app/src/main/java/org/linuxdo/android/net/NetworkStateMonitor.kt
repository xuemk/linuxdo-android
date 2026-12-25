package org.linuxdo.android.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.ProxyInfo
import android.net.RouteInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.linuxdo.android.Config

data class ForegroundReconcileResult(
    val defaultNetworkChanged: Boolean = false,
    val routeStateChanged: Boolean = false,
)

data class NetworkSecurityState(
    val isVpn: Boolean = false,
    val isProxy: Boolean = false,
    val physicalNetworkHandle: Long = 0L,
    val vpnBypassBlocked: Boolean = false,
    /** 当前 VPN 路由表是否接管了公网流量（Tailscale/ZeroTier 组网及纯 DNS 拦截型跳广/去广告 VPN 未接管公网路由时为 false） */
    val vpnRoutesPublicInternet: Boolean = true,
    /** 物理网卡/隧道系统 DNS 检测到旁路由/透明代理 Fake-IP 时为 true，自动让行透明代理。 */
    val isUpstreamFakeIp: Boolean = false,
    /** 开启「代理环境保持 DoH」后若直连过盾连续受阻，在当前网络会话内临时回退至活跃系统代理/VPN 通道。 */
    val isTemporaryProxyYield: Boolean = false,
) {
    /** 当开启 VPN、系统代理或检测到旁路由 Fake-IP 时，DoH 安全直连应当自动暂停，直透系统/透明代理 */
    val shouldPauseDoh: Boolean get() = isVpn || isProxy || isUpstreamFakeIp

    /** 纯系统 HTTP 代理（未开 VPN，仅在网络设置中配置了手动代理） */
    val isSystemHttpProxyOnly: Boolean get() = !isVpn && isProxy

    /** 分流/组网及纯 DNS 拦截型 VPN（如 Tailscale 常规组网、纯 DNS 跳广/去广告 VPN）：未接管公网路由 */
    val isSplitTunnelIntranetVpn: Boolean
        get() = isVpn && !vpnRoutesPublicInternet && !isProxy

    /**
     * 接管公网流量的 VPN 未开放系统 allowBypass 权限（无法强绑物理网卡）时，
     * 若用户开启「代理环境保持 DoH」且无附带系统 HTTP 代理，则在 VPN 隧道内继续保持 DoH + ECH + Anycast，
     * 兼容 AdGuard / NetGuard / Blokada / 本地跳广 VPN、WireGuard 与 Tailscale 出口节点等场景。
     */
    fun isBlockedVpnKeepingDoh(forceOverProxy: Boolean): Boolean =
        !isUpstreamFakeIp && !isTemporaryProxyYield && isVpn && vpnRoutesPublicInternet && vpnBypassBlocked && forceOverProxy && !isProxy

    /**
     * 开启真正接管公网流量的 VPN 且勾选「代理环境保持 DoH」时，若存在底层可用物理网卡且未被严格 VPN 拒绝绕过，
     * 则启用物理网卡直连绕过 VPN（即使 Clash 同时设置了附带 HTTP 代理 isProxy=true 也一并绕过）。
     */
    fun shouldBypassVpnWithPhysicalNetwork(forceOverProxy: Boolean): Boolean =
        !isUpstreamFakeIp && !isTemporaryProxyYield && isVpn && vpnRoutesPublicInternet && forceOverProxy && physicalNetworkHandle != 0L && !vpnBypassBlocked

    /**
     * 是否让渡系统网络：
     * - 若检测到旁路由/宿主/隧道 Fake-IP 透明代理，返回 true 让行，避免与透明代理分流冲突；
     * - 若当前网络会话因直连过盾受阻而临时回退至活跃代理/VPN，返回 true；
     * - 若为纯内网组网或纯 DNS 拦截型跳广 VPN（未接管公网路由），返回 false，继续保持内置 DoH + ECH 直连分流；
     * - 若满足物理网卡绕过 VPN 条件，返回 false（保持内置 DoH + ECH 并直绑物理网卡）；
     * - 若为不可绕过的全流量 VPN 且用户开启「代理环境保持 DoH」（无系统 HTTP 代理），返回 false，在隧道内保持 DoH + ECH；
     * - 否则，只要开启了系统代理或 VPN，即返回 true 让渡系统网络。
     */
    fun shouldYieldToSystem(forceOverProxy: Boolean): Boolean {
        if (isUpstreamFakeIp) return true
        if (isTemporaryProxyYield && (isVpn || isProxy)) return true
        if (isSplitTunnelIntranetVpn) return false
        if (shouldBypassVpnWithPhysicalNetwork(forceOverProxy)) return false
        if (isBlockedVpnKeepingDoh(forceOverProxy)) return false
        return isProxy || isVpn
    }

    val summary: String get() = when {
        isUpstreamFakeIp -> "检测到旁路由/透明代理 Fake-IP，直连已让行"
        isTemporaryProxyYield && (isVpn || isProxy) -> "直连过盾受阻，当前网络已临时切换代理/VPN 通道"
        isSplitTunnelIntranetVpn -> "分流/DNS 类 VPN 已开启，公网流量直连分流"
        isVpn && vpnRoutesPublicInternet && physicalNetworkHandle != 0L && !vpnBypassBlocked -> "VPN 已开启，支持物理网络直连绕过"
        isVpn && vpnRoutesPublicInternet && vpnBypassBlocked && !isProxy -> "不可绕过 VPN 已开启，支持隧道内保持 DoH"
        isVpn -> "VPN 已开启，DoH 暂停"
        isProxy -> "系统代理已开启，DoH 暂停"
        else -> "正常直连"
    }
}

/**
 * 网络安全状态监听器（感知 VPN 与系统代理的开启/关闭）。
 *
 * 当用户手机启用 VPN 或系统代理时：
 * 自动暂停 DoH + ECH 传输，直走系统代理分流；
 * 当 VPN 或系统代理断开后，自动恢复 DoH 安全直连。
 */
class NetworkStateMonitor(
    context: Context,
    private val onStateChanged: (NetworkSecurityState) -> Unit = {}
) {
    companion object {
        private const val TAG = "NetworkStateMonitor"
        private const val DEFAULT_NETWORK_SWITCH_DEBOUNCE_MS = 2_000L
        private const val STATE_REFRESH_DEBOUNCE_MS = 350L
        private const val FAKE_IP_PROBE_MIN_INTERVAL_MS = 30_000L

        internal fun isFakeOrTunIp(address: InetAddress): Boolean {
            val octets = address.address
            if (octets.size == 4) {
                val o0 = octets[0].toInt() and 0xFF
                val o1 = octets[1].toInt() and 0xFF
                return (o0 == 198 && (o1 == 18 || o1 == 19)) ||
                    (o0 == 172 && o1 == 19) ||
                    o0 == 28
            }
            if (octets.size == 16) {
                val o0 = octets[0].toInt() and 0xFF
                return (o0 and 0xFE) == 0xFC
            }
            return false
        }

        private fun isPublicIpv4OrV6(address: InetAddress): Boolean {
            if (isFakeOrTunIp(address)) return false
            val octets = address.address
            if (octets.size == 16 && (octets[0].toInt() and 0xFE) == 0xFC) return false
            return !address.isAnyLocalAddress &&
                !address.isLoopbackAddress &&
                !address.isLinkLocalAddress &&
                !address.isSiteLocalAddress &&
                !address.isMulticastAddress
        }

        private val PUBLIC_ROUTE_PROBE_IPS: List<InetAddress> by lazy {
            listOf(
                byteArrayOf(104.toByte(), 21.toByte(), 72.toByte(), 1.toByte()),
                byteArrayOf(172.toByte(), 67.toByte(), 1.toByte(), 1.toByte()),
                // 使用非 DNS 公网 Anycast Web IP，避免纯 DNS 跳广 VPN 仅劫持 1.1.1.1/32 时被误判为全流量 VPN
                byteArrayOf(162.toByte(), 159.toByte(), 128.toByte(), 1.toByte()),
            ).mapNotNull { raw -> runCatching { InetAddress.getByAddress(raw) }.getOrNull() }
        }
        private val JAVA_PROXY_PROPERTY_KEYS = listOf(
            "http.proxyHost",
            "http.proxyPort",
            "http.nonProxyHosts",
            "https.proxyHost",
            "https.proxyPort",
            "https.nonProxyHosts",
            "proxyHost",
            "proxyPort",
            "socksProxyHost",
            "socksProxyPort",
        )
    }

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val physicalNetworks = ConcurrentHashMap<Network, NetworkCapabilities>()
    private val processBindLock = Any()
    @Volatile private var boundPhysicalNetworkHandle = 0L
    @Volatile private var vpnBypassBlocked = false
    @Volatile private var lastActiveVpnHandle = 0L
    @Volatile private var rejectedVpnNetworkHandle = 0L
    @Volatile private var cachedBindProbe: Pair<Pair<Long, Long>, Boolean>? = null
    private val fakeIpLock = Any()
    @Volatile private var upstreamFakeIpDetected = false
    private var consecutiveFakeIpPublic = 0
    private var lastFakeIpProbePhysHandle = 0L
    private var lastFakeIpProbeDnsSig = ""
    private var lastFakeIpProbeAtMs = 0L
    private val fakeIpProbeInFlight = AtomicBoolean(false)
    private val fakeIpExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "FakeIpProbe").apply { isDaemon = true }
    }
    var forceOverProxyProvider: () -> Boolean = { true }
    @Volatile private var settledDefaultNetworkHandle = 0L
    @Volatile private var settledBypassPhysicalHandle = 0L
    @Volatile private var temporaryProxyYieldScopeKey: String = ""
    @Volatile private var lastDefaultNetwork: Network? = null
    @Volatile private var networkDebouncePendingUntilElapsed = 0L
    @Volatile private var lastConfirmedSwitchAtElapsed = 0L
    var onDefaultNetworkChanged: (() -> Unit)? = null
    private var lastDetectedState = NetworkSecurityState()
    private val _state = MutableStateFlow(detect())
    val state = _state.asStateFlow()

    private val refreshTask = Runnable {
        val newState = detect()
        val oldState = _state.value
        if (newState != oldState) {
            Log.i(TAG, "网络安全状态变更: 旧 $oldState → 新 $newState")
            NetDiagnostics.log(
                "网络状态变更: vpn=${oldState.isVpn}->${newState.isVpn}" +
                    " proxy=${oldState.isProxy}->${newState.isProxy}" +
                    " fakeIp=${oldState.isUpstreamFakeIp}->${newState.isUpstreamFakeIp}" +
                    " tempYield=${oldState.isTemporaryProxyYield}->${newState.isTemporaryProxyYield}" +
                    " phys=${oldState.physicalNetworkHandle}->${newState.physicalNetworkHandle}" +
                    " bypassBlocked=${oldState.vpnBypassBlocked}->${newState.vpnBypassBlocked}" +
                    " routesPub=${oldState.vpnRoutesPublicInternet}->${newState.vpnRoutesPublicInternet}",
            )
            _state.value = newState
            onStateChanged(newState)
        }
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scheduleRefresh()
            val caps = runCatching { connectivity?.getNetworkCapabilities(network) }.getOrNull()
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                probeUpstreamFakeIpAsync(force = false)
            }
        }
        override fun onLost(network: Network) {
            networkDebouncePendingUntilElapsed = SystemClock.elapsedRealtime() + DEFAULT_NETWORK_SWITCH_DEBOUNCE_MS + 500L
            scheduleRefresh()
        }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { scheduleRefresh() }
        override fun onLinkPropertiesChanged(network: Network, properties: android.net.LinkProperties) {
            scheduleRefresh()
            val caps = runCatching { connectivity?.getNetworkCapabilities(network) }.getOrNull()
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                probeUpstreamFakeIpAsync(force = false)
            }
        }
    }

    private val physicalCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val caps = runCatching { connectivity?.getNetworkCapabilities(network) }.getOrNull()
            if (caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                physicalNetworks[network] = caps
                scheduleRefresh()
                probeUpstreamFakeIpAsync(force = true)
            }
        }

        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            if (physicalNetworks.containsKey(network)) {
                scheduleRefresh()
                probeUpstreamFakeIpAsync(force = false)
            }
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                physicalNetworks[network] = caps
            } else {
                physicalNetworks.remove(network)
            }
            scheduleRefresh()
        }

        override fun onLost(network: Network) {
            physicalNetworks.remove(network)
            if (boundPhysicalNetworkHandle == network.networkHandle) {
                synchronized(processBindLock) {
                    if (boundPhysicalNetworkHandle == network.networkHandle) {
                        runCatching { connectivity?.bindProcessToNetwork(null) }
                        boundPhysicalNetworkHandle = 0L
                        syncJavaProxyProperties(runCatching { connectivity?.defaultProxy }.getOrNull())
                    }
                }
            }
            scheduleRefresh()
        }
    }

    private val defaultNetworkChangedTask = Runnable {
        try {
            val cm = connectivity
            val currentDefaultHandle = lastDefaultNetwork?.networkHandle
                ?: runCatching { cm?.activeNetwork?.networkHandle }.getOrNull()
                ?: 0L
            val forceOverProxy = forceOverProxyProvider()
            val currentState = detect()
            val currentBypassPhysHandle = if (currentState.shouldBypassVpnWithPhysicalNetwork(forceOverProxy)) {
                currentState.physicalNetworkHandle
            } else {
                0L
            }

            if (currentDefaultHandle != 0L &&
                currentDefaultHandle == settledDefaultNetworkHandle &&
                currentBypassPhysHandle == settledBypassPhysicalHandle
            ) {
                NetDiagnostics.log("网络链路: 默认网络 2s 内已回切原链路(handle=$currentDefaultHandle)，忽略瞬态抖动")
                return@Runnable
            }

            if (currentBypassPhysHandle != 0L && currentBypassPhysHandle == settledBypassPhysicalHandle) {
                settledDefaultNetworkHandle = currentDefaultHandle
                syncProcessNetworkBinding(forceOverProxy)
                NetDiagnostics.log("网络链路: 物理绕过网卡未变(phys=$currentBypassPhysHandle)，忽略虚拟网络波动")
                return@Runnable
            }

            settledDefaultNetworkHandle = currentDefaultHandle
            settledBypassPhysicalHandle = currentBypassPhysHandle
            lastConfirmedSwitchAtElapsed = SystemClock.elapsedRealtime()
            Log.i(TAG, "默认网络已稳定切换(2s防抖后): handle=$currentDefaultHandle, bypassPhys=$currentBypassPhysHandle")
            NetDiagnostics.log("网络链路: 默认网络 2s 防抖确认切换(handle=$currentDefaultHandle, bypassPhys=$currentBypassPhysHandle)")
            synchronized(fakeIpLock) {
                upstreamFakeIpDetected = false
                consecutiveFakeIpPublic = 0
            }
            probeUpstreamFakeIpAsync(force = true)
            onDefaultNetworkChanged?.invoke()
        } finally {
            networkDebouncePendingUntilElapsed = 0L
        }
    }

    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val previousLive = lastDefaultNetwork
            val previousSettled = settledDefaultNetworkHandle
            lastDefaultNetwork = network
            scheduleRefresh()
            if (previousSettled == 0L) {
                settledDefaultNetworkHandle = network.networkHandle
                return
            }
            if (network.networkHandle != previousSettled || (previousLive != null && previousLive != network)) {
                val fromHandle = previousLive?.networkHandle ?: previousSettled
                Log.i(TAG, "默认网络变更待稳(2s去抖): $fromHandle -> ${network.networkHandle}")
                NetDiagnostics.logThrottled(
                    key = "diag:net_debounce_start:${network.networkHandle}",
                    windowMs = 1_000L,
                    message = "网络链路: 检测到默认网络变动($fromHandle -> ${network.networkHandle})，进入 2s 防抖观察",
                )
                handler.removeCallbacks(defaultNetworkChangedTask)
                networkDebouncePendingUntilElapsed = SystemClock.elapsedRealtime() + DEFAULT_NETWORK_SWITCH_DEBOUNCE_MS + 500L
                handler.postDelayed(defaultNetworkChangedTask, DEFAULT_NETWORK_SWITCH_DEBOUNCE_MS)
            }
        }

        override fun onLost(network: Network) {
            if (lastDefaultNetwork == network) {
                lastDefaultNetwork = null
            }
            networkDebouncePendingUntilElapsed = SystemClock.elapsedRealtime() + DEFAULT_NETWORK_SWITCH_DEBOUNCE_MS + 500L
            scheduleRefresh()
        }
    }

    init {
        runCatching {
            val initialActive = connectivity?.activeNetwork
            lastDefaultNetwork = initialActive
            settledDefaultNetworkHandle = initialActive?.networkHandle ?: 0L
            val initialState = _state.value
            settledBypassPhysicalHandle = if (initialState.shouldBypassVpnWithPhysicalNetwork(forceOverProxyProvider())) {
                initialState.physicalNetworkHandle
            } else {
                0L
            }
            val request = NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            connectivity?.registerNetworkCallback(request, callback)
            val physicalRequest = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            connectivity?.registerNetworkCallback(physicalRequest, physicalCallback)
            connectivity?.registerDefaultNetworkCallback(defaultNetworkCallback)
        }.onFailure {
            Log.w(TAG, "注册网络回调失败: ${it.message}")
        }
        probeUpstreamFakeIpAsync(force = true)
    }

    /**
     * 当前是否处于默认/物理网络切换防抖观察期或切换完成后的短缓冲窗口内。
     * 用于避免旧连接在切网瞬间断开被误记为当前 DoH 节点的故障惩罚。
     */
    fun isNetworkTransitionWindowActive(postSwitchGraceMs: Long = 2_500L): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now < networkDebouncePendingUntilElapsed) return true
        val switchedAt = lastConfirmedSwitchAtElapsed
        return switchedAt > 0L && now - switchedAt in 0L until postSwitchGraceMs
    }

    /** 延长或开启切网/回前台短过渡保护窗口，避免旧连接断开瞬间误判 DoH 故障。 */
    fun markTransitionGrace(graceMs: Long = 2_500L) {
        val until = SystemClock.elapsedRealtime() + graceMs
        if (until > networkDebouncePendingUntilElapsed) {
            networkDebouncePendingUntilElapsed = until
        }
    }

    fun probeUpstreamFakeIpOnForeground(force: Boolean = false) {
        probeUpstreamFakeIpAsync(force = force)
    }

    /**
     * 非冷启动回前台时主动核对默认网络句柄与安全路由状态：
     * 补齐退后台/Doze 期间可能丢失或仍在 2s 防抖队列中的默认网络切换及 VPN/代理状态变更。
     */
    fun reconcileOnForegroundResume(): ForegroundReconcileResult {
        val cm = connectivity
        val bound = runCatching { cm?.boundNetworkForProcess }.getOrNull()
        val rawActive = runCatching { cm?.activeNetwork }.getOrNull()
        val activeNet = if (bound != null && rawActive == bound) {
            lastDefaultNetwork?.takeUnless { it == bound } ?: rawActive
        } else {
            rawActive
        }

        var routeStateChanged = false
        val currentState = detect()
        val prevState = _state.value
        if (currentState != prevState) {
            Log.i(TAG, "回前台网络状态变更: 旧 $prevState → 新 $currentState")
            NetDiagnostics.log(
                "网络状态变更(回前台核对): vpn=${prevState.isVpn}->${currentState.isVpn}" +
                    " proxy=${prevState.isProxy}->${currentState.isProxy}" +
                    " fakeIp=${prevState.isUpstreamFakeIp}->${currentState.isUpstreamFakeIp}" +
                    " tempYield=${prevState.isTemporaryProxyYield}->${currentState.isTemporaryProxyYield}" +
                    " phys=${prevState.physicalNetworkHandle}->${currentState.physicalNetworkHandle}" +
                    " bypassBlocked=${prevState.vpnBypassBlocked}->${currentState.vpnBypassBlocked}" +
                    " routesPub=${prevState.vpnRoutesPublicInternet}->${currentState.vpnRoutesPublicInternet}",
            )
            _state.value = currentState
            routeStateChanged = true
        }

        val currentDefaultHandle = activeNet?.networkHandle ?: 0L
        if (currentDefaultHandle == 0L) {
            return ForegroundReconcileResult(defaultNetworkChanged = false, routeStateChanged = routeStateChanged)
        }
        lastDefaultNetwork = activeNet

        val forceOverProxy = forceOverProxyProvider()
        val currentBypassPhysHandle = if (currentState.shouldBypassVpnWithPhysicalNetwork(forceOverProxy)) {
            currentState.physicalNetworkHandle
        } else {
            0L
        }

        val oldHandle = settledDefaultNetworkHandle
        if (oldHandle == 0L) {
            settledDefaultNetworkHandle = currentDefaultHandle
            settledBypassPhysicalHandle = currentBypassPhysHandle
            return ForegroundReconcileResult(defaultNetworkChanged = false, routeStateChanged = routeStateChanged)
        }

        if (currentDefaultHandle == oldHandle && currentBypassPhysHandle == settledBypassPhysicalHandle) {
            return ForegroundReconcileResult(defaultNetworkChanged = false, routeStateChanged = routeStateChanged)
        }

        handler.removeCallbacks(defaultNetworkChangedTask)
        networkDebouncePendingUntilElapsed = 0L

        if (currentBypassPhysHandle != 0L && currentBypassPhysHandle == settledBypassPhysicalHandle) {
            settledDefaultNetworkHandle = currentDefaultHandle
            syncProcessNetworkBinding(forceOverProxy)
            NetDiagnostics.log("网络链路: 回前台核对物理绕过网卡未变(phys=$currentBypassPhysHandle)，忽略虚拟网络波动")
            return ForegroundReconcileResult(defaultNetworkChanged = false, routeStateChanged = routeStateChanged)
        }

        settledDefaultNetworkHandle = currentDefaultHandle
        settledBypassPhysicalHandle = currentBypassPhysHandle
        lastConfirmedSwitchAtElapsed = SystemClock.elapsedRealtime()
        Log.i(TAG, "回前台核对发现默认网络已切换: $oldHandle -> $currentDefaultHandle, bypassPhys=$currentBypassPhysHandle")
        NetDiagnostics.log(
            "网络链路: 回前台核对发现后台期间默认网络已切换($oldHandle -> $currentDefaultHandle, bypassPhys=$currentBypassPhysHandle)",
        )
        synchronized(fakeIpLock) {
            upstreamFakeIpDetected = false
            consecutiveFakeIpPublic = 0
        }
        probeUpstreamFakeIpAsync(force = true)
        return ForegroundReconcileResult(defaultNetworkChanged = true, routeStateChanged = routeStateChanged)
    }

    private fun scheduleRefresh(immediate: Boolean = false) {
        handler.removeCallbacks(refreshTask)
        if (immediate) {
            handler.post(refreshTask)
        } else {
            handler.postDelayed(refreshTask, STATE_REFRESH_DEBOUNCE_MS)
        }
    }

    private fun probeUpstreamFakeIpAsync(force: Boolean) {
        val cm = connectivity ?: return
        val physNet = resolveBestPhysicalNetwork(cm)
        val activeNet = runCatching { cm.activeNetwork }.getOrNull()
        val activeCaps = activeNet?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
        val probeTunnelVpn = activeNet != null &&
            activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true &&
            vpnBypassBlocked
        val targetNet = (if (probeTunnelVpn) activeNet else physNet) ?: return
        val targetHandle = targetNet.networkHandle
        val dnsSig = runCatching {
            cm.getLinkProperties(targetNet)?.dnsServers
                ?.mapNotNull { it.hostAddress }
                ?.sorted()
                ?.joinToString(",")
                .orEmpty()
        }.getOrDefault("")
        val nowMs = System.currentTimeMillis()
        synchronized(fakeIpLock) {
            if (!force &&
                targetHandle == lastFakeIpProbePhysHandle &&
                dnsSig == lastFakeIpProbeDnsSig &&
                nowMs - lastFakeIpProbeAtMs < FAKE_IP_PROBE_MIN_INTERVAL_MS
            ) {
                return
            }
        }
        if (!fakeIpProbeInFlight.compareAndSet(false, true)) return
        fakeIpExecutor.execute {
            try {
                val resolved = runCatching { targetNet.getAllByName(Config.HOST).toList() }.getOrDefault(emptyList())
                val hasFakeIp = resolved.any(::isFakeOrTunIp)
                val hasPublicIp = !hasFakeIp && resolved.any(::isPublicIpv4OrV6)
                val finishMs = System.currentTimeMillis()
                var changed = false
                var detectedNow = false
                synchronized(fakeIpLock) {
                    val networkSwitched = lastFakeIpProbePhysHandle != 0L && lastFakeIpProbePhysHandle != targetHandle
                    lastFakeIpProbePhysHandle = targetHandle
                    lastFakeIpProbeDnsSig = dnsSig
                    lastFakeIpProbeAtMs = finishMs
                    val wasDetected = upstreamFakeIpDetected
                    when {
                        hasFakeIp -> {
                            upstreamFakeIpDetected = true
                            consecutiveFakeIpPublic = 0
                        }
                        hasPublicIp -> {
                            if (networkSwitched || !upstreamFakeIpDetected || ++consecutiveFakeIpPublic >= 2) {
                                upstreamFakeIpDetected = false
                                consecutiveFakeIpPublic = 0
                            }
                        }
                    }
                    changed = wasDetected != upstreamFakeIpDetected
                    detectedNow = upstreamFakeIpDetected
                }
                if (changed) {
                    val netLabel = if (probeTunnelVpn) "隧道" else "物理网"
                    if (detectedNow) {
                        NetDiagnostics.log(
                            "网络链路: ${netLabel} DNS 返回 Fake-IP (${resolved.joinToString { it.hostAddress.orEmpty() }})，自动让行旁路由/透明代理",
                        )
                    } else {
                        NetDiagnostics.log("网络链路: ${netLabel} DNS 已恢复公网解析，解除旁路由 Fake-IP 让行")
                    }
                    scheduleRefresh(immediate = true)
                }
            } finally {
                fakeIpProbeInFlight.set(false)
            }
        }
    }

    private fun transportPriority(caps: NetworkCapabilities): Int = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 3
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 2
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 1
        else -> 0
    }

    private fun resolveBestPhysicalNetwork(cm: ConnectivityManager? = connectivity): Network? {
        if (cm == null) return null
        val candidates = mutableListOf<Pair<Network, NetworkCapabilities>>()
        for ((net, caps) in physicalNetworks) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                candidates += net to caps
            }
        }
        if (candidates.isEmpty()) {
            runCatching {
                @Suppress("DEPRECATION")
                cm.allNetworks.forEach { net ->
                    val caps = cm.getNetworkCapabilities(net) ?: return@forEach
                    if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    ) {
                        candidates += net to caps
                    }
                }
            }
        }
        if (candidates.isEmpty()) return null
        return candidates.maxWithOrNull { a, b ->
            val aValidated = if (a.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) 1 else 0
            val bValidated = if (b.second.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) 1 else 0
            if (aValidated != bValidated) {
                aValidated.compareTo(bValidated)
            } else {
                transportPriority(a.second).compareTo(transportPriority(b.second))
            }
        }?.first
    }

    private fun isPublicTrafficCapturedByLinkProperties(lp: LinkProperties): Boolean {
        val routes = lp.routes
        if (routes.isEmpty()) return true
        return PUBLIC_ROUTE_PROBE_IPS.any { probeIp ->
            val matching = routes.filter { it.matches(probeIp) }
            if (matching.isEmpty()) {
                false
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val best = matching.maxByOrNull { it.destination.prefixLength }
                best?.type == RouteInfo.RTN_UNICAST
            } else {
                true
            }
        }
    }

    private fun isPermissionDeniedError(error: Throwable): Boolean {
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

    private fun probePhysicalBindAllowed(vpnHandle: Long, physicalNet: Network): Boolean {
        val key = vpnHandle to physicalNet.networkHandle
        cachedBindProbe?.let { (cachedKey, allowed) ->
            if (cachedKey == key) return allowed
        }
        val allowed = try {
            DatagramSocket().use { sock ->
                physicalNet.bindSocket(sock)
                true
            }
        } catch (error: Exception) {
            !isPermissionDeniedError(error)
        }
        cachedBindProbe = key to allowed
        if (!allowed) {
            val msg = "网络链路: 预检物理网卡 bindSocket 被当前 VPN 拒绝(EPERM)，自动切换让渡/隧道内策略"
            Log.w(TAG, msg)
            NetDiagnostics.logThrottled(
                key = "diag:vpn_eperm_probe:${key.first}:${key.second}",
                windowMs = 60_000L,
                message = msg,
            )
        }
        return allowed
    }

    fun isProcessBoundToPhysicalNetwork(): Boolean = boundPhysicalNetworkHandle != 0L

    fun currentBoundPhysicalNetworkHandle(): Long = boundPhysicalNetworkHandle

    /**
     * 在「开启接管公网的 VPN + 允许绕过 + 开启代理环境保持 DoH」时将当前进程默认网络绑定到物理网卡，
     * 让同进程的 GeckoView 与原生请求共享同一物理出口，从而保持原生 DoH + ECH 直连；
     * 条件不满足、物理网卡丢失或遇 EPERM 时立即解绑并恢复代理系统属性。
     */
    fun syncProcessNetworkBinding(forceOverProxy: Boolean): Boolean {
        val cm = connectivity ?: return false
        val state = detect()
        synchronized(processBindLock) {
            if (state.shouldBypassVpnWithPhysicalNetwork(forceOverProxy) && !vpnBypassBlocked) {
                val physNet = resolveBestPhysicalNetwork(cm)
                if (physNet != null) {
                    val targetHandle = physNet.networkHandle
                    val currentBoundHandle = runCatching { cm.boundNetworkForProcess?.networkHandle ?: 0L }.getOrDefault(0L)
                    if (boundPhysicalNetworkHandle == targetHandle && currentBoundHandle == targetHandle) {
                        val physProxy = runCatching { cm.getLinkProperties(physNet)?.httpProxy }.getOrNull()
                        syncJavaProxyProperties(physProxy)
                        return true
                    }
                    val ok = runCatching { cm.bindProcessToNetwork(physNet) }.getOrDefault(false)
                    if (ok) {
                        boundPhysicalNetworkHandle = targetHandle
                        val physProxy = runCatching { cm.getLinkProperties(physNet)?.httpProxy }.getOrNull()
                        syncJavaProxyProperties(physProxy)
                        NetDiagnostics.log("进程网络已绑定物理网卡(handle=$targetHandle)，GeckoView 保持 DoH+ECH 直连")
                        return true
                    }
                    runCatching { cm.bindProcessToNetwork(null) }
                    boundPhysicalNetworkHandle = 0L
                    syncJavaProxyProperties(runCatching { cm.defaultProxy }.getOrNull())
                    NetDiagnostics.log("进程绑定物理网卡失败，GeckoView 回退本地中继模式")
                    return false
                }
            }
            val wasBound = boundPhysicalNetworkHandle != 0L ||
                runCatching { cm.boundNetworkForProcess != null }.getOrDefault(false)
            if (wasBound) {
                runCatching { cm.bindProcessToNetwork(null) }
                boundPhysicalNetworkHandle = 0L
                syncJavaProxyProperties(runCatching { cm.defaultProxy }.getOrNull())
                NetDiagnostics.log("进程网络已解绑物理网卡，恢复跟随系统网络")
            } else if (!state.isProxy && runCatching { cm.defaultProxy == null }.getOrDefault(false)) {
                if (!System.getProperty("http.proxyHost").isNullOrBlank() ||
                    !System.getProperty("https.proxyHost").isNullOrBlank() ||
                    !System.getProperty("proxyHost").isNullOrBlank() ||
                    !System.getProperty("socksProxyHost").isNullOrBlank()
                ) {
                    syncJavaProxyProperties(null)
                }
            }
            return false
        }
    }

    private fun syncJavaProxyProperties(proxyInfo: ProxyInfo?) {
        if (proxyInfo != null) {
            val pacUrl = runCatching { proxyInfo.pacFileUrl }.getOrNull()
            if (pacUrl != null && pacUrl != Uri.EMPTY) return
        }
        val host = proxyInfo?.host?.trim().takeIf { !it.isNullOrEmpty() }
        val port = proxyInfo?.port ?: -1
        if (host != null && port > 0) {
            val portText = port.toString()
            val exclusions = runCatching { proxyInfo?.exclusionList }.getOrNull()
                ?.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
                ?.joinToString("|")
                .orEmpty()
            System.setProperty("http.proxyHost", host)
            System.setProperty("http.proxyPort", portText)
            System.setProperty("https.proxyHost", host)
            System.setProperty("https.proxyPort", portText)
            if (exclusions.isNotEmpty()) {
                System.setProperty("http.nonProxyHosts", exclusions)
                System.setProperty("https.nonProxyHosts", exclusions)
            } else {
                System.clearProperty("http.nonProxyHosts")
                System.clearProperty("https.nonProxyHosts")
            }
            System.clearProperty("proxyHost")
            System.clearProperty("proxyPort")
            System.clearProperty("socksProxyHost")
            System.clearProperty("socksProxyPort")
        } else {
            JAVA_PROXY_PROPERTY_KEYS.forEach { key ->
                runCatching { System.clearProperty(key) }
            }
        }
    }

    /** 当前开启 VPN 且允许绕过时返回底层活跃物理网络，否则返回 null。 */
    fun activePhysicalNetwork(forceOverProxy: Boolean): Network? {
        val state = detect()
        if (!state.shouldBypassVpnWithPhysicalNetwork(forceOverProxy)) return null
        return resolveBestPhysicalNetwork()
    }

    private fun yieldScopeKey(vpnHandle: Long, physHandle: Long, isProxy: Boolean): String =
        if (vpnHandle == 0L && !isProxy) "" else "$vpnHandle:$physHandle:$isProxy"

    /** 当前是否处于被「代理环境保持 DoH」接管、但存在可作为退路的活跃 VPN 或系统代理。 */
    fun canFallbackToActiveProxyOrVpn(forceOverProxy: Boolean): Boolean {
        if (!forceOverProxy) return false
        val current = detect()
        if (current.shouldYieldToSystem(forceOverProxy)) return false
        return (current.isVpn && current.vpnRoutesPublicInternet) || current.isProxy
    }

    /** 直连过盾连续受阻时，仅在当前网络会话内临时退回系统代理/VPN 通道（换网或重开开关自动恢复 DoH 直连）。 */
    fun activateTemporaryProxyOrVpnYield(reason: String, notifyStateCallback: Boolean = true): Boolean {
        val current = detect()
        if (!((current.isVpn && current.vpnRoutesPublicInternet) || current.isProxy)) return false
        val scopeKey = yieldScopeKey(lastActiveVpnHandle, current.physicalNetworkHandle, current.isProxy)
        if (scopeKey.isEmpty()) return false
        temporaryProxyYieldScopeKey = scopeKey
        synchronized(processBindLock) {
            if (boundPhysicalNetworkHandle != 0L || runCatching { connectivity?.boundNetworkForProcess != null }.getOrDefault(false)) {
                runCatching { connectivity?.bindProcessToNetwork(null) }
                boundPhysicalNetworkHandle = 0L
                syncJavaProxyProperties(runCatching { connectivity?.defaultProxy }.getOrNull())
            }
        }
        NetDiagnostics.log("网络链路: $reason，当前网络已临时切换至系统代理/VPN 通道（换网或重开开关后自动恢复 DoH 直连）")
        val updated = detect()
        _state.value = updated
        if (notifyStateCallback) {
            scheduleRefresh(immediate = true)
        }
        return true
    }

    fun clearTemporaryProxyOrVpnYield(notifyStateCallback: Boolean = true) {
        if (temporaryProxyYieldScopeKey.isEmpty()) return
        temporaryProxyYieldScopeKey = ""
        val updated = detect()
        _state.value = updated
        if (notifyStateCallback) {
            scheduleRefresh(immediate = true)
        }
    }

    /** 当底层 bindSocket / android_setsocknetwork 遇严格 VPN 拒绝绕过（EPERM）时自动回退让渡或隧道内策略。 */
    fun noteVpnBypassRejected() {
        val current = detect()
        if (!current.isVpn || !current.vpnRoutesPublicInternet) return
        synchronized(this) {
            if (vpnBypassBlocked && rejectedVpnNetworkHandle == lastActiveVpnHandle) return
            rejectedVpnNetworkHandle = lastActiveVpnHandle
            vpnBypassBlocked = true
            cachedBindProbe = (lastActiveVpnHandle to current.physicalNetworkHandle) to false
        }
        synchronized(processBindLock) {
            if (boundPhysicalNetworkHandle != 0L || runCatching { connectivity?.boundNetworkForProcess != null }.getOrDefault(false)) {
                runCatching { connectivity?.bindProcessToNetwork(null) }
                boundPhysicalNetworkHandle = 0L
                syncJavaProxyProperties(runCatching { connectivity?.defaultProxy }.getOrNull())
            }
        }
        val msg = "网络链路: 当前 VPN 不允许应用绕过(EPERM)，已解绑物理网卡并回退让渡/隧道内策略"
        Log.w(TAG, msg)
        NetDiagnostics.logThrottled(
            key = "diag:vpn_eperm_runtime:$lastActiveVpnHandle",
            windowMs = 60_000L,
            message = msg,
        )
        scheduleRefresh(immediate = true)
        probeUpstreamFakeIpAsync(force = true)
    }

    @Synchronized
    fun detect(): NetworkSecurityState {
        val cm = connectivity
        val bound = runCatching { cm?.boundNetworkForProcess }.getOrNull()
        // 其他 UID 使用的 VPN 不代表本 App 的出口；进程绑定物理网时部分系统查询会受影响，需优先读取系统默认网络。
        val activeInfo = if (cm == null) null else runCatching {
            val rawActive = cm.activeNetwork
            val active = if (bound != null && rawActive == bound) {
                lastDefaultNetwork?.takeUnless { it == bound } ?: rawActive
            } else {
                rawActive
            }
            val caps = active?.let { cm.getNetworkCapabilities(it) }
            active to (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true)
        }.onFailure {
            Log.w(TAG, "读取应用默认网络失败，保留上次 VPN 状态: ${it.javaClass.simpleName}")
        }.getOrNull()

        val activeNetwork = activeInfo?.first
        val isVpn = activeInfo?.second

        val isProxy = if (cm == null) null else runCatching {
            if (bound != null) {
                activeNetwork?.let { cm.getLinkProperties(it)?.httpProxy != null } ?: false
            } else {
                cm.defaultProxy != null
            }
        }.onFailure {
            Log.w(TAG, "读取系统代理失败，保留上次代理状态: ${it.javaClass.simpleName}")
        }.getOrNull()

        val resolvedIsVpn = isVpn ?: lastDetectedState.isVpn
        val activeVpnHandle = if (resolvedIsVpn && isVpn == true && activeNetwork != null) {
            activeNetwork.networkHandle
        } else 0L

        if (!resolvedIsVpn) {
            vpnBypassBlocked = false
            lastActiveVpnHandle = 0L
            rejectedVpnNetworkHandle = 0L
            cachedBindProbe = null
        } else if (activeVpnHandle != 0L && lastActiveVpnHandle != activeVpnHandle) {
            lastActiveVpnHandle = activeVpnHandle
            if (rejectedVpnNetworkHandle != activeVpnHandle) {
                vpnBypassBlocked = false
                rejectedVpnNetworkHandle = 0L
                cachedBindProbe = null
            }
        }

        val vpnLinkProps = if (resolvedIsVpn && isVpn == true && activeNetwork != null) {
            runCatching { cm?.getLinkProperties(activeNetwork) }.getOrNull()
        } else null

        val routesPublic = when {
            !resolvedIsVpn -> true
            vpnLinkProps != null -> isPublicTrafficCapturedByLinkProperties(vpnLinkProps)
            else -> lastDetectedState.vpnRoutesPublicInternet
        }

        if (resolvedIsVpn && !routesPublic) {
            vpnBypassBlocked = false
        }

        val physicalNet = if (resolvedIsVpn) resolveBestPhysicalNetwork(cm) else null
        val physicalHandle = physicalNet?.networkHandle
            ?: if (resolvedIsVpn && isVpn == null) lastDetectedState.physicalNetworkHandle else 0L

        if (resolvedIsVpn && routesPublic && physicalNet != null && !vpnBypassBlocked) {
            if (!probePhysicalBindAllowed(activeVpnHandle, physicalNet)) {
                vpnBypassBlocked = true
                rejectedVpnNetworkHandle = activeVpnHandle
            }
        }

        val resolvedIsProxy = isProxy ?: lastDetectedState.isProxy
        val effectiveVpnHandle = if (resolvedIsVpn) {
            activeVpnHandle.takeIf { it != 0L } ?: lastActiveVpnHandle
        } else 0L
        val currentScopeKey = yieldScopeKey(effectiveVpnHandle, physicalHandle, resolvedIsProxy)
        val savedYieldKey = temporaryProxyYieldScopeKey
        val tempYieldActive = if (savedYieldKey.isNotEmpty()) {
            if (currentScopeKey == savedYieldKey) {
                true
            } else {
                temporaryProxyYieldScopeKey = ""
                false
            }
        } else false

        return NetworkSecurityState(
            isVpn = resolvedIsVpn,
            isProxy = resolvedIsProxy,
            physicalNetworkHandle = physicalHandle,
            vpnBypassBlocked = vpnBypassBlocked,
            vpnRoutesPublicInternet = routesPublic,
            isUpstreamFakeIp = upstreamFakeIpDetected,
            isTemporaryProxyYield = tempYieldActive,
        ).also { lastDetectedState = it }
    }
}
