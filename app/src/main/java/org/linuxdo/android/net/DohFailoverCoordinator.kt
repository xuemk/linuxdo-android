package org.linuxdo.android.net

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.linuxdo.android.Config
import org.linuxdo.android.net.anycast.AnycastPool
import org.linuxdo.android.net.anycast.AnycastProbe
import java.net.ConnectException
import java.net.Inet4Address
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/**
 * 传输层代次（Generation）快照。
 *
 * 持有当前代次的代号、绑定的 DoH 节点、底层原生传输 Transport 以及配置完成的 OkHttpClient。
 */
/**
 * 双轨网络路由模式。
 *
 * 当 DoH 开关开启时，系统支持智能双轨调度：
 * - [DIRECT]：通过 AnycastPool 接管解析并直接握手（零额外 DNS 往返，基础延迟极低）；
 * - [DOH]：通过 DoH 动态解析获取目标 A 记录后再进行原生 ECH 握手。
 */
enum class NetworkRouteMode(val label: String, val shortLabel: String) {
    DIRECT("本地直连 (Anycast)", "本地直连"),
    DOH("DoH 动态安全解析", "DoH 解析")
}

/**
 * 传输层代次（Generation）快照。
 *
 * 持有当前代次的代号、绑定的 DoH 节点、底层原生传输 Transport 以及配置完成的 OkHttpClient。
 */
data class TransportEpoch(
    val generation: Long,
    val server: DohServer,
    val transport: DohTransport?,
    val client: OkHttpClient,
    val routeMode: NetworkRouteMode = NetworkRouteMode.DIRECT,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * 原生 DoH + ECH 自动故障转移协调器。
 *
 * 核心机制：
 * 1. 单飞并发控制（Single-Flight）：同一 generation 的批量故障仅触发一次原子轮换，忽略旧代次的滞后报错。
 * 2. 宽限期优雅停机（Graceful Retirement）：旧代次进入 30 秒宽限期队列，在后台异步释放，绝不瞬杀在途连接。
 * 3. 故障精准分类：
 *    - 确定性 DoH/ECH 故障（如 ECH 被拒、缺少配置、DNS 超时等）立即切换；
 *    - 普通连接超时/握手抖动设短窗口阈值防抖，避免弱网频繁切换。
 * 4. 偏好分离：用户持久化的“首选节点”与运行时的“有效节点”独立，自动故障转移不擅自覆盖用户配置。
 * 5. 动态分发：图片和业务分别调度，新请求都获取当前代次的 Client。
 */
class DohFailoverCoordinator(
    private val context: Context,
    private val store: DohConfigProvider,
    private val userAgent: String,
    private val networkMonitor: NetworkStateMonitor,
    private val anycastPool: org.linuxdo.android.net.anycast.AnycastPool? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    var onEpochChanged: (TransportEpoch) -> Unit = {},
    var onLatenciesUpdated: ((latencies: Map<String, Long?>, summaries: Map<String, String>, selectedUrl: String) -> Unit)? = null,
    private val shouldPauseBackgroundProbe: () -> Boolean = { false },
    private val probeUserAgentProvider: () -> String = { userAgent },
    private val clientFactory: (dns: Dns?, transport: DohTransport?, coordinator: DohFailoverCoordinator, routeMode: NetworkRouteMode) -> OkHttpClient,
) : Call.Factory {

    companion object {
        private const val TAG = "DohCoordinator"
        /** 故障惩罚窗口：2 分钟 */
        private const val PENALTY_DURATION_MS = 120_000L
        /** 旧 Generation 宽限期：30 秒 */
        private const val GRACE_PERIOD_MS = 30_000L
        /** 抖动计数窗口：8 秒 */
        private const val JITTER_WINDOW_MS = 8_000L
        /** 抖动触发阈值：8 秒内连续发生 2 次才触发切换 */
        private const val JITTER_THRESHOLD = 2
        /** 智能双轨定时探测周期：10 分钟（低频防 CF 风控） */
        private const val SMART_ROUTE_INTERVAL_MS = 10 * 60 * 1000L
        /** 定时优选周期：10 分钟；与双轨测速错开首轮，避免同一时刻叠加探测 */
        private const val AUTO_OPTIMIZE_INTERVAL_MS = 10 * 60 * 1000L
        private const val AUTO_OPTIMIZE_INITIAL_DELAY_MS = 45_000L
        /** 验证页在某节点下点选后反复被重新挑战：6 小时内定时优选与故障切换都不再选它 */
        private const val VERIFY_LOOP_PENALTY_MS = 6 * 60 * 60 * 1000L
        /** 验证页/离屏静默遇连接重置等网络错误时，对当前 DoH 施加 10 分钟短惩罚 */
        private const val VERIFY_LOAD_ERROR_PENALTY_MS = 10 * 60 * 1000L
        /** 验证页/离屏 Turnstile 卡死或加载异常换线后，30 分钟内跨切网与定时优选均不再自动切回该节点 */
        private const val VERIFY_STALL_CROSS_NET_PENALTY_MS = 30 * 60 * 1000L
        /** DoH 边缘节点全员回源失败或高延迟劣化时，对该节点施加 5 分钟短惩罚并自动切换 */
        private const val DEGRADED_EDGE_PENALTY_MS = 5 * 60 * 1000L
        private const val FOREGROUND_PROBE_DELAY_MS = 30_000L
        /** DoH 边缘对齐极慢节点保护：超过 1.8s 且慢于内置常青节点 2.5 倍以上时放弃锁定，回退常青节点。 */
        private const val MAX_ALIGNED_EDGE_LATENCY_MS = 1_800L
        private const val MAX_ALIGNED_VS_EVERGREEN_RATIO = 2.5
    }

    private val generationCounter = AtomicLong(1L)
    private val failoverMutex = Mutex()
    private val jitterLock = Any()

    /** 节点故障熔断表：serverId -> 惩罚截止时间戳 */
    private val penalties = ConcurrentHashMap<String, Long>()

    /** 抖动计数跟踪：记录抖动次数与起始时间戳 */
    private var jitterCount = 0
    private var jitterWindowStart = 0L

    /** 运行时有效节点（与用户持久化的首选节点分离） */
    private val effectiveServer: AtomicReference<DohServer>

    /** 当前活跃代次 */
    val currentEpoch: AtomicReference<TransportEpoch>

    /** 当前生效的双轨模式 */
    val activeRouteMode = AtomicReference<NetworkRouteMode>(NetworkRouteMode.DIRECT)
    val latestDirectLatencyMs = AtomicLong(-1L)
    val latestDohLatencyMs = AtomicLong(-1L)
    val latestSmartSummary = AtomicReference<String>("尚未完成双轨探测")
    var onSmartRouteUpdated: ((mode: NetworkRouteMode, directMs: Long, dohMs: Long, summary: String) -> Unit)? = null

    @Volatile private var isAppInForeground: Boolean = true
    private var lastSmartProbeTimeMs = 0L
    private var smartRouteJob: kotlinx.coroutines.Job? = null
    private var foregroundProbeJob: Job? = null
    @Volatile private var foregroundProbeNotBeforeElapsed = 0L
    @Volatile private var lastNetworkAnycastRefreshAtMs = 0L
    private val imageClients = SiteImageHttpClientFactory()

    val imageCallFactory: Call.Factory = object : Call.Factory {
        override fun newCall(request: Request): Call {
            val tagged = request.newBuilder().tag(
                SiteImageGateInterceptor.PassiveImageRequest::class.java, SiteImageGateInterceptor.PassiveImageRequest,
            ).build()
            return clientForRequest(tagged).newCall(tagged)
        }
    }

    /**
     * GeckoView 与 OkHttp 边缘节点一致性实时状态（供设置页展示与诊断日志核对）。
     */
    data class EdgeIpConsistencyState(
        val aligned: Boolean = false,
        val activeIp: String? = null,
        val latencyMs: Long? = null,
        val dohServerName: String = "",
        val summary: String = "",
    )

    private val _edgeIpState = MutableStateFlow(EdgeIpConsistencyState())
    val edgeIpState: StateFlow<EdgeIpConsistencyState> = _edgeIpState.asStateFlow()

    /** 已通过 `/cdn-cgi/trace` 验证 `h=linux.do` 的 DoH 候选 IP 缓存，避免进程内重复探测。 */
    private val verifiedDohOriginIps = ConcurrentHashMap<String, Boolean>()
    private var edgeIpSyncJob: Job? = null
    @Volatile private var currentServerEdgeDegraded = false

    /** 当前 DoH 节点的边缘 IP 是否已处于回源失败或高延迟劣化状态，用于阻止离屏复用劣质通道死页。 */
    fun isCurrentDohEdgeDegraded(): Boolean =
        store.isDohEnabled() && !shouldPauseDohForProxy() && currentServerEdgeDegraded

    /** 验证循环惩罚表：serverId -> 截止时间戳 */
    private val verifyLoopPenalties = ConcurrentHashMap<String, Long>()
    /** 验证卡死/加载异常跨切网惩罚表：serverId -> 截止时间戳（不受切网 penalties.clear() 清空） */
    private val verifyStallPenalties = ConcurrentHashMap<String, Long>()

    private fun crossNetPenaltyUntil(serverId: String): Long =
        maxOf(verifyLoopPenalties[serverId] ?: 0L, verifyStallPenalties[serverId] ?: 0L)
    private var autoOptimizeJob: Job? = null
    private val isAutoOptimizing = AtomicBoolean(false)
    /** 定时优选或验证循环自动换节点后回调新节点 URL，供设置页同步选中状态 */
    var onServerAutoSwitched: ((url: String) -> Unit)? = null

    init {
        val initialServer = resolveInitialServer()
        effectiveServer = AtomicReference(initialServer)
        val initialEpoch = buildEpoch(generationCounter.get(), initialServer)
        currentEpoch = AtomicReference(initialEpoch)
        scheduleConsistentEdgeIpSync(initialEpoch)
        if (store.isDohAutoOptimizeEnabled()) startAutoOptimize()
    }

    /** 作为业务 Call.Factory 分发；图片经 imageCallFactory 使用独立 Dispatcher。 */
    override fun newCall(request: Request): Call {
        return clientForRequest(request).newCall(request)
    }

    internal fun clientForRequest(request: Request, epoch: TransportEpoch = currentEpoch.get()): OkHttpClient {
        val base = if (request.tag(SiteImageGateInterceptor.PassiveImageRequest::class.java) != null) {
            imageClients.clientFor(epoch.client)
        } else epoch.client
        return clientForRequestTags(base, request)
    }

    val currentImageClient: OkHttpClient
        get() = imageClients.clientFor(currentEpoch.get().client)

    val currentClient: OkHttpClient
        get() = currentEpoch.get().client

    /** 当前实际生效的 DoH 节点（含故障转移或定时优选切换后的运行时节点），供诊断展示。 */
    val activeServer: DohServer
        get() = effectiveServer.get()

    private fun shouldPauseDohForProxy(state: NetworkSecurityState = networkMonitor.detect()): Boolean =
        state.shouldYieldToSystem(store.isDohForceOverProxyEnabled())

    private fun activeBypassNetwork(): android.net.Network? =
        networkMonitor.activePhysicalNetwork(store.isDohForceOverProxyEnabled())

    /**
     * 判断异常是否符合故障转移触发资格。
     */
    fun isFailoverEligible(error: Throwable): Boolean {
        // 如果未开启自动故障切换，或 DoH 本身已关闭，或当前处于 VPN/系统代理暂停中，则不触发切换
        if (!store.isDohEnabled() || !store.isDohAutoFailoverEnabled()) return false
        if (shouldPauseDohForProxy()) return false

        return isDefinitiveDohEchError(error) || isJitterError(error)
    }

    /**
     * 上报故障（由应用级拦截器触发）。
     *
     * 返回是否真正触发了可能推进代次的故障转移评估；首次弱网抖动未达切换阈值时
     * 同步返回 false，让调用方立即轮换直连节点重试，免去无意义的跨代次等待。
     */
    fun reportFailure(fromGeneration: Long, serverId: String, error: Throwable): Boolean {
        val epoch = currentEpoch.get()
        // 忽略来自旧代次的滞后报错
        if (fromGeneration != epoch.generation) {
            Log.d(TAG, "忽略旧代次 (gen $fromGeneration < 当前 ${epoch.generation}) 的滞后异常")
            return false
        }

        if (!isFailoverEligible(error)) {
            return false
        }

        val isDefinitive = isDefinitiveDohEchError(error)
        if (!isDefinitive && networkMonitor.isNetworkTransitionWindowActive()) {
            Log.d(TAG, "切网过渡窗口内忽略旧连接瞬态异常，不惩罚当前 DoH 节点 ($serverId): ${error.message}")
            return false
        }
        if (!isDefinitive) {
            val now = System.currentTimeMillis()
            val shouldEscalate = synchronized(jitterLock) {
                if (now - jitterWindowStart > JITTER_WINDOW_MS) {
                    jitterWindowStart = now
                    jitterCount = 1
                    Log.d(TAG, "节点 $serverId 发生首次弱网抖动，开启 8s 窗口防抖")
                    false
                } else {
                    jitterCount++
                    if (jitterCount < JITTER_THRESHOLD) {
                        Log.d(TAG, "节点 $serverId 抖动计数 $jitterCount < $JITTER_THRESHOLD，暂不触发切换")
                        false
                    } else {
                        jitterCount = 0
                        jitterWindowStart = 0L
                        true
                    }
                }
            }
            if (!shouldEscalate) return false
        } else {
            synchronized(jitterLock) {
                jitterCount = 0
                jitterWindowStart = 0L
            }
        }

        scope.launch {
            failoverMutex.withLock {
                val latestEpoch = currentEpoch.get()
                if (fromGeneration != latestEpoch.generation) {
                    return@withLock
                }

                // 确认为有效故障，执行代次轮换
                val nextServer = selectNextHealthyServer(latestEpoch.server)
                if (nextServer.id == latestEpoch.server.id) {
                    Log.w(TAG, "无其他可用候选节点，保留当前节点 ${latestEpoch.server.name}")
                    return@withLock
                }

                Log.w(TAG, "触发 DoH 自动故障转移 [gen ${latestEpoch.generation}]: ${latestEpoch.server.name} -> ${nextServer.name}，原因: ${error.message}")
                NetDiagnostics.log(
                    "DoH 自动故障转移 [gen ${latestEpoch.generation}]: ${latestEpoch.server.name} -> ${nextServer.name}，" +
                        "原因: ${error.javaClass.simpleName}${error.message?.take(80)?.let { " ($it)" } ?: ""}",
                )

                // 对故障节点施加 2 分钟熔断惩罚
                penalties[latestEpoch.server.id] = System.currentTimeMillis() + PENALTY_DURATION_MS

                // 原子推进到新代次
                val newGen = generationCounter.incrementAndGet()
                currentServerEdgeDegraded = false
                effectiveServer.set(nextServer)
                val newEpoch = buildEpoch(newGen, nextServer)
                val retiredEpoch = currentEpoch.getAndSet(newEpoch)

                // 优雅退役旧代次（宽限期延迟释放）
                retireEpochGracefully(retiredEpoch)

                // 回调通知外部客户端
                onEpochChanged(newEpoch)
                scheduleConsistentEdgeIpSync(newEpoch)
            }
        }
        return true
    }

    /**
     * 等待或获取最新代次（供 GET/HEAD 请求安全重试）。
     */
    suspend fun awaitOrGetNextEpoch(fromGeneration: Long): TransportEpoch {
        // 如果已经切到新代次，直接返回
        val current = currentEpoch.get()
        if (current.generation > fromGeneration) return current

        // 若仍在同代次，短暂等待单飞协程完成轮换（最多等 1500ms）
        for (i in 0 until 15) {
            delay(100)
            val updated = currentEpoch.get()
            if (updated.generation > fromGeneration) return updated
        }
        return currentEpoch.get()
    }

    /**
     * 用户在设置页手动选择节点（优先级最高）。
     *
     * 重置该节点的故障惩罚，并同步重置有效节点。
     */
    fun manualSelect(server: DohServer) {
        scope.launch {
            failoverMutex.withLock {
                penalties.remove(server.id)
                verifyLoopPenalties.remove(server.id)
                verifyStallPenalties.remove(server.id)
                synchronized(jitterLock) {
                    jitterCount = 0
                    jitterWindowStart = 0L
                }
                val newGen = generationCounter.incrementAndGet()
                currentServerEdgeDegraded = false
                effectiveServer.set(server)
                val newEpoch = buildEpoch(newGen, server)
                val retiredEpoch = currentEpoch.getAndSet(newEpoch)
                retireEpochGracefully(retiredEpoch)
                onEpochChanged(newEpoch)
                scheduleConsistentEdgeIpSync(newEpoch)
                Log.i(TAG, "用户手动切换节点至: ${server.name} (gen $newGen)")
            }
        }
    }

    /**
     * 当全局网络环境变动（如 VPN/代理开启或关闭，或 DoH 开关变更）时触发刷新。
     */
    /**
     * 默认网络切换稳定后回收连接、清理旧网络上的瞬态故障惩罚，并在安全前提下恢复首选节点后同步边缘 IP。
     */
    fun onDefaultNetworkSwitched(reason: String = "默认网络切换") {
        runCatching {
            currentEpoch.get().client.connectionPool.evictAll()
        }
        penalties.clear()
        currentServerEdgeDegraded = false
        synchronized(jitterLock) {
            jitterCount = 0
            jitterWindowStart = 0L
        }
        scope.launch {
            failoverMutex.withLock {
                val now = System.currentTimeMillis()
                val preferred = resolveInitialServer()
                val current = effectiveServer.get()
                val target = if (preferred.id != current.id && crossNetPenaltyUntil(preferred.id) <= now) {
                    effectiveServer.set(preferred)
                    NetDiagnostics.log("DoH 节点随网络切换恢复首选: ${preferred.name} (原运行时节点 ${current.name})")
                    preferred
                } else {
                    current
                }
                val newGen = generationCounter.incrementAndGet()
                val newEpoch = buildEpoch(newGen, target)
                val retiredEpoch = currentEpoch.getAndSet(newEpoch)
                retireEpochGracefully(retiredEpoch)
                onEpochChanged(newEpoch)
                scheduleConsistentEdgeIpSync(newEpoch)
                Log.i(TAG, "$reason，已清理旧网瞬态惩罚并生成新代次 (gen $newGen, ${target.name})")
            }
        }
    }

    /**
     * 后台久置后回前台：回收僵死连接池、清理过时瞬态故障惩罚并刷新 Gecko TRR；
     * 若后台时长超过 10 分钟且首选 DoH 未处于验证循环惩罚期，顺势恢复首选节点。
     */
    fun onForegroundResumedAfterIdle(idleMs: Long, reason: String = "后台久置回前台") {
        runCatching {
            currentEpoch.get().client.connectionPool.evictAll()
        }
        penalties.clear()
        currentServerEdgeDegraded = false
        synchronized(jitterLock) {
            jitterCount = 0
            jitterWindowStart = 0L
        }
        scope.launch {
            failoverMutex.withLock {
                val now = System.currentTimeMillis()
                val current = effectiveServer.get()
                val target = if (idleMs >= 10 * 60_000L) {
                    val preferred = resolveInitialServer()
                    if (preferred.id != current.id && crossNetPenaltyUntil(preferred.id) <= now) {
                        effectiveServer.set(preferred)
                        NetDiagnostics.log("DoH 节点随后台久置回前台恢复首选: ${preferred.name} (原运行时节点 ${current.name})")
                        preferred
                    } else {
                        current
                    }
                } else {
                    current
                }
                val newGen = generationCounter.incrementAndGet()
                val newEpoch = buildEpoch(newGen, target)
                val retiredEpoch = currentEpoch.getAndSet(newEpoch)
                retireEpochGracefully(retiredEpoch)
                onEpochChanged(newEpoch)
                scheduleConsistentEdgeIpSync(newEpoch)
                Log.i(TAG, "$reason，已回收连接并生成新代次 (gen $newGen, ${target.name})")
            }
        }
    }

    /**
     * 回收当前客户端的连接池，并原子推进代次以建立新连接（如默认网络切换或后台久置回前台）。
     */
    fun recycleConnections(reason: String) {
        runCatching {
            currentEpoch.get().client.connectionPool.evictAll()
        }
        scope.launch {
            failoverMutex.withLock {
                val server = effectiveServer.get()
                val newGen = generationCounter.incrementAndGet()
                val newEpoch = buildEpoch(newGen, server)
                val retiredEpoch = currentEpoch.getAndSet(newEpoch)
                retireEpochGracefully(retiredEpoch)
                onEpochChanged(newEpoch)
                scheduleConsistentEdgeIpSync(newEpoch)
                Log.i(TAG, "$reason，生成新代次 (gen $newGen)")
            }
        }
    }

    fun refresh() {
        scope.launch {
            refreshAwait()
        }
    }

    suspend fun refreshAwait(reason: String = "网络环境变化"): Long = failoverMutex.withLock {
        val server = effectiveServer.get()
        currentServerEdgeDegraded = false
        val newGen = generationCounter.incrementAndGet()
        val newEpoch = buildEpoch(newGen, server)
        val retiredEpoch = currentEpoch.getAndSet(newEpoch)
        retireEpochGracefully(retiredEpoch)
        onEpochChanged(newEpoch)
        scheduleConsistentEdgeIpSync(newEpoch)
        Log.i(TAG, "$reason，刷新 TransportEpoch (gen $newGen)")
        newGen
    }

    /** 主动清理空闲/半开连接，并在直连 Anycast 模式下轮换优选节点（供幂等单次重试恢复）。 */
    fun onIdempotentSingleFailureRetry(epochGen: Long) {
        val epoch = currentEpoch.get()
        if (epoch.generation != epochGen) return
        runCatching { epoch.client.connectionPool.evictAll() }
        if (epoch.transport != null && (!store.isDohEnabled() || epoch.routeMode == NetworkRouteMode.DIRECT)) {
            anycastPool?.rotateWinner()
        }
    }

    /** 进程启动或冷态预热 Anycast 节点池，避免首个业务请求盲选未探测节点超时。 */
    fun warmUpAnycastIfNeeded() {
        val pool = anycastPool ?: return
        if (pool.hasHealthyProbedNode() || shouldPauseDohForProxy()) return
        scope.launch {
            if (!pool.hasHealthyProbedNode() && !shouldPauseDohForProxy()) {
                runCatching { pool.refresh() }
            }
        }
    }

    /** 默认网络切换或久置回前台后，节流异步重测 Anycast 节点池（仅测 TLS 握手、不发业务请求）。 */
    fun refreshAnycastOnNetworkChange() {
        val pool = anycastPool ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastNetworkAnycastRefreshAtMs < 15_000L) return
        lastNetworkAnycastRefreshAtMs = now
        scope.launch {
            delay(150L)
            if (!shouldPauseBackgroundProbe() && !shouldPauseDohForProxy()) {
                runCatching { pool.refresh() }
            }
        }
    }

    /** 清除所有惩罚（供用户重置使用） */
    fun clearAllPenalties() {
        penalties.clear()
        verifyLoopPenalties.clear()
        verifyStallPenalties.clear()
        synchronized(jitterLock) {
            jitterCount = 0
            jitterWindowStart = 0L
        }
    }

    /** 设置是否开启定时优选（v1.5.0 迁入 app 模块时这里只剩空实现，开关一直不起作用）。 */
    fun setAutoOptimizeEnabled(enabled: Boolean) {
        autoOptimizeJob?.cancel()
        autoOptimizeJob = null
        if (enabled) startAutoOptimize()
    }

    private fun startAutoOptimize() {
        autoOptimizeJob?.cancel()
        autoOptimizeJob = scope.launch {
            delay(AUTO_OPTIMIZE_INITIAL_DELAY_MS)
            while (true) {
                runCatching { optimizeDohServer() }.onFailure {
                    Log.w(TAG, "定时优选异常: ${it.message}")
                }
                delay(AUTO_OPTIMIZE_INTERVAL_MS)
            }
        }
    }

    /**
     * 定时优选：按优先级回到更靠前且可用的节点，而不是追求最低延迟（自建节点慢但稳定，不应因慢被换掉）。
     * 当前已是目标节点时不发任何探测；否则按优先级逐个对排在当前节点之前的候选做一次 TLS+ECH 探测，
     * 第一个可用的即切换。用户手动指定的节点只在被故障切走后才会被探测并切回。
     */
    suspend fun optimizeDohServer(): Boolean {
        if (!store.isDohEnabled() || !store.isDohAutoOptimizeEnabled()) return false
        val canProbe = {
            isAppInForeground && !shouldPauseDohForProxy() && !shouldPauseBackgroundProbe() &&
                !org.linuxdo.android.data.TopicRepository.isMainSiteGateBusy() &&
                !org.linuxdo.android.data.TopicRepository.isSilentRevalidating() &&
                !org.linuxdo.android.data.TopicRepository.isRateLimitCoolingDown()
        }
        if (!canProbe()) return false
        if (!isAutoOptimizing.compareAndSet(false, true)) return false
        try {
            val current = effectiveServer.get()
            val now = System.currentTimeMillis()
            val pinnedId = if (store.isDohServerPinned()) store.getDohServerUrl()?.trimEnd('/') else null
            val ordered = prioritizedServers()
            val targets = if (pinnedId != null) ordered.filter { it.id == pinnedId } else ordered
            val ahead = targets.takeWhile { it.id != current.id }
                .filter { (penalties[it.id] ?: 0L) <= now && crossNetPenaltyUntil(it.id) <= now }
            if (ahead.isEmpty()) return false
            val bypassHandle = activeBypassNetwork()?.networkHandle ?: 0L
            for (server in ahead) {
                if (!canProbe()) return false
                val result = DohProbeEngine.probeTlsHandshake(
                    server, null, timeoutSeconds = 6,
                    canProbe = canProbe, userAgent = probeUserAgentProvider(),
                    networkHandle = bypassHandle,
                )
                if (result.latencyMs != null) {
                    val reason = if (pinnedId != null) "切回手动指定的节点" else "按优先级切回"
                    switchServerAutomatically(server, "$reason(探测 ${result.latencyMs}ms，原节点 ${current.name})", persist = pinnedId == null)
                    return true
                }
                NetDiagnostics.log("DoH 定时优选: ${server.name} 暂不可用(${result.summary})，继续使用 ${current.name}")
            }
            return false
        } finally {
            isAutoOptimizing.set(false)
        }
    }

    private fun canGeckoUseDohForSwitch(): Boolean {
        if (!store.isDohEnabled()) return false
        val state = networkMonitor.detect()
        val forceOverProxy = store.isDohForceOverProxyEnabled()
        if (state.shouldYieldToSystem(forceOverProxy)) return false
        if (state.shouldBypassVpnWithPhysicalNetwork(forceOverProxy) && !networkMonitor.isProcessBoundToPhysicalNetwork()) {
            return false
        }
        return true
    }

    /**
     * 验证页点选后又被重新挑战时换一个 DoH 节点再试，并让原节点 6 小时内不再被自动选中。
     * Gecko 没在走 DoH（让渡系统网络或未走物理网卡进程直连的兜底中继）时换节点没有意义，返回 null；成功时返回新节点及代次。
     */
    suspend fun switchAfterVerificationLoop(): Pair<DohServer, Long>? {
        if (!canGeckoUseDohForSwitch()) return null
        val current = effectiveServer.get()
        val next = selectNextHealthyServer(current)
        if (next.id == current.id) return null
        verifyLoopPenalties[current.id] = System.currentTimeMillis() + VERIFY_LOOP_PENALTY_MS
        val newGen = switchServerAutomatically(next, "验证页点选后反复被重新挑战，原节点 ${current.name}", persist = true)
            ?: return null
        return next to newGen
    }

    /**
     * 验证页或离屏静默遇连接重置、DNS、卡死超时等异常时切换下一个可用 DoH 节点，
     * 对原节点施加 30 分钟跨切网冷却（不受切网瞬态惩罚清空影响），且不覆盖用户持久化的手动首选配置。
     */
    suspend fun switchAfterVerificationLoadError(reason: String): Pair<DohServer, Long>? {
        if (!canGeckoUseDohForSwitch()) return null
        val current = effectiveServer.get()
        val next = selectNextHealthyServer(current)
        if (next.id == current.id) return null
        val now = System.currentTimeMillis()
        penalties[current.id] = maxOf(penalties[current.id] ?: 0L, now + VERIFY_LOAD_ERROR_PENALTY_MS)
        verifyStallPenalties[current.id] = maxOf(verifyStallPenalties[current.id] ?: 0L, now + VERIFY_STALL_CROSS_NET_PENALTY_MS)
        val newGen = switchServerAutomatically(next, "$reason，原节点 ${current.name}", persist = false)
            ?: return null
        return next to newGen
    }

    private suspend fun switchServerAutomatically(server: DohServer, reason: String, persist: Boolean): Long? {
        val newGen = failoverMutex.withLock {
            if (effectiveServer.get().id == server.id) return@withLock null
            penalties.remove(server.id)
            synchronized(jitterLock) {
                jitterCount = 0
                jitterWindowStart = 0L
            }
            currentServerEdgeDegraded = false
            val gen = generationCounter.incrementAndGet()
            effectiveServer.set(server)
            if (persist) store.saveAutoSelectedDohServer(server.url)
            val newEpoch = buildEpoch(gen, server)
            val retiredEpoch = currentEpoch.getAndSet(newEpoch)
            retireEpochGracefully(retiredEpoch)
            onEpochChanged(newEpoch)
            scheduleConsistentEdgeIpSync(newEpoch)
            gen
        } ?: return null
        NetDiagnostics.log("DoH 自动切换节点: ${server.name}，$reason")
        if (persist) {
            onServerAutoSwitched?.invoke(server.url)
        }
        return newGen
    }

    /**
     * 优雅退役旧代次：等 30 秒宽限期后再释放 Native Profile，保证存量在途请求不受影响。
     */
    private fun retireEpochGracefully(epoch: TransportEpoch) {
        if (epoch.transport == null) return
        scope.launch {
            Log.d(TAG, "旧代次 [gen ${epoch.generation}] 进入 ${GRACE_PERIOD_MS / 1000}s 宽限期...")
            delay(GRACE_PERIOD_MS)
            try {
                epoch.client.connectionPool.evictAll()
                epoch.transport.close()
                Log.d(TAG, "旧代次 [gen ${epoch.generation}] 宽限期结束，已安全销毁 Profile")
            } catch (e: Exception) {
                Log.w(TAG, "销毁旧代次异常: ${e.message}")
            }
        }
    }

    private fun resolveInitialServer(): DohServer {
        val allServers = loadDohServers(store)
        val selectedUrl = store.getDohServerUrl() ?: DohPresets.DEFAULT.url
        return allServers.firstOrNull { it.id == selectedUrl.trimEnd('/') } ?: allServers.firstOrNull() ?: DohPresets.DEFAULT
    }

    private fun selectNextHealthyServer(current: DohServer): DohServer {
        val allServers = prioritizedServers()
        val now = System.currentTimeMillis()

        // 按优先级在未受惩罚的节点中选择下一个
        val healthyCandidates = allServers.filter {
            it.id != current.id && (penalties[it.id] ?: 0L) <= now && crossNetPenaltyUntil(it.id) <= now
        }
        if (healthyCandidates.isNotEmpty()) {
            return healthyCandidates.first()
        }

        // 若全部节点都处于惩罚期，选熔断最快到期的节点
        val soonest = allServers.filter { it.id != current.id }
            .minByOrNull { maxOf(penalties[it.id] ?: 0L, crossNetPenaltyUntil(it.id)) }
        return soonest ?: current
    }

    /** 内置节点按 [DohPresets.ALL] 的优先级在前，自定义节点按保存顺序排在后面。 */
    private fun prioritizedServers(): List<DohServer> {
        val presetOrder = DohPresets.ALL.map { it.id }
        return loadDohServers(store).sortedBy { server ->
            presetOrder.indexOf(server.id).let { if (it >= 0) it else presetOrder.size }
        }
    }

    private fun buildEpoch(gen: Long, server: DohServer): TransportEpoch {
        // VPN / 系统代理默认让渡系统网络；仅当用户显式开启「代理环境保持 DoH」时才继续维持 DoH + ECH 直连。
        val shouldYieldToSystem = shouldPauseDohForProxy()
        val bypassNet = if (!shouldYieldToSystem) activeBypassNetwork() else null
        val bypassHandle = bypassNet?.networkHandle ?: 0L
        // 「直连优先」：无 VPN（或允许物理网卡绕过 VPN）时**始终**建立原生传输层。它用内置 ECH 公钥握手，不依赖 DoH
        // 可达性（见 native 的 ech.rs），因此设置里的 DoH 开关只决定 A 记录解析源，
        // 不再决定直连能力的存亡 —— 旧实现把 transport 绑在 isDohEnabled 上，用户一关开关
        // 就退回明文 SNI，与「直连优先」直接冲突。
        val transport = if (!shouldYieldToSystem) {
            runCatching { DohTransport(server, networkHandle = bypassHandle) }.getOrNull()
        } else null
        // 原生层构建失败时的纯 DNS 退路，仅在用户确实开启了 DoH 时才有意义。
        val dns = if (!shouldYieldToSystem && transport == null && store.isDohEnabled()) {
            buildDohDns(store, bypassNet)
        } else null

        val routeMode = if (!store.isDohEnabled()) {
            NetworkRouteMode.DIRECT
        } else {
            activeRouteMode.get()
        }

        val client = clientFactory(dns, transport, this, routeMode)

        return TransportEpoch(
            generation = gen,
            server = server,
            transport = transport,
            client = client,
            routeMode = routeMode,
        )
    }

    internal fun isDefinitiveDohEchError(t: Throwable): Boolean {
        val msg = t.message.orEmpty()
        return msg.contains("ech_rejected") ||
            msg.contains("ech_config_missing") ||
            msg.contains("doh_status_or_content_type") ||
            msg.contains("dns_timeout") ||
            msg.contains("bootstrap_lookup_failed") ||
            msg.contains("doh_request_failed") ||
            (t is UnknownHostException && msg.contains("DoH"))
    }

    private fun isJitterError(t: Throwable): Boolean {
        val msg = t.message.orEmpty()
        return t is SocketTimeoutException ||
            t is ConnectException ||
            (t is SSLHandshakeException && !isDefinitiveDohEchError(t)) ||
            (t is SSLException && !isDefinitiveDohEchError(t)) ||
            msg.contains("connection_failed") ||
            msg.contains("connect_timeout") ||
            msg.contains("handshake_timeout") ||
            msg.contains("connect_refused") ||
            msg.contains("connect_unreachable") ||
            msg.contains("connect_reset") ||
            msg.contains("read_eof") ||
            msg.contains("read_reset") ||
            msg.contains("read_broken_pipe") ||
            msg.contains("write_broken_pipe") ||
            msg.contains("write_reset")
    }

    /**
     * 防颠簸滞后仲裁（Hysteresis）。
     *
     * 本地直连少一层 DNS 往返，基础优势明显，偏好直连；
     * 仅当 DoH 显著更快（比直连快 35% 以上且绝对差值 >= 40ms）时才切换至 DoH；
     * 当直连恢复良好或接近时，倾向切回直连，防止在临界点频繁颠簸触发 Cloudflare 会话与风控刷新。
     */
    fun arbitrateRoute(current: NetworkRouteMode, directMs: Long, dohMs: Long): Pair<NetworkRouteMode, String> {
        if (directMs > 0 && dohMs <= 0) {
            return NetworkRouteMode.DIRECT to "DoH 握手失败，保持/切回本地直连 (${directMs}ms)"
        }
        if (directMs <= 0 && dohMs > 0) {
            return NetworkRouteMode.DOH to "本地直连握手失败，智能切换至 DoH 动态解析 (${dohMs}ms)"
        }
        if (directMs <= 0 && dohMs <= 0) {
            return current to "两路握手均异常，保持当前 ${current.shortLabel} 模式"
        }

        return when (current) {
            NetworkRouteMode.DIRECT -> {
                if (dohMs < (directMs * 0.65).toLong() && (directMs - dohMs) >= 40L) {
                    NetworkRouteMode.DOH to "DoH 显著优于直连 (DoH: ${dohMs}ms < 直连: ${directMs}ms)，智能优选 DoH"
                } else {
                    NetworkRouteMode.DIRECT to "本地直连极速稳定 (直连: ${directMs}ms, DoH: ${dohMs}ms)，优选直连"
                }
            }
            NetworkRouteMode.DOH -> {
                if (directMs <= dohMs || (directMs - dohMs) < 30L) {
                    NetworkRouteMode.DIRECT to "本地直连恢复低延迟 (直连: ${directMs}ms, DoH: ${dohMs}ms)，切回直连"
                } else {
                    NetworkRouteMode.DOH to "DoH 表现持续更优 (DoH: ${dohMs}ms < 直连: ${directMs}ms)，保持 DoH"
                }
            }
        }
    }

    /**
     * 评估并执行智能双轨路由调度。
     */
    suspend fun evaluateSmartRoute(force: Boolean = false) {
        if (!store.isDohEnabled()) {
            activeRouteMode.set(NetworkRouteMode.DIRECT)
            latestDirectLatencyMs.set(-1L)
            latestDohLatencyMs.set(-1L)
            val summary = "DoH 开关已关闭，默认强制本地直连 (Anycast)"
            latestSmartSummary.set(summary)
            onSmartRouteUpdated?.invoke(NetworkRouteMode.DIRECT, -1L, -1L, summary)
            return
        }

        if (!force && foregroundProbeQuietRemainingMs() > 0L) return

        val netState = networkMonitor.detect()
        if (shouldPauseDohForProxy(netState)) {
            val summary = if (netState.isProxy) "系统代理已开启，直连已让渡系统网络" else "VPN 已开启，直连已让渡系统网络"
            latestSmartSummary.set(summary)
            onSmartRouteUpdated?.invoke(activeRouteMode.get(), -1L, -1L, summary)
            return
        }

        if (!force && shouldDeferSmartRouteProbe()) {
            lastSmartProbeTimeMs = System.currentTimeMillis()
            Log.d(TAG, "周期双轨测速暂缓：主站闸门忙或近期业务请求已成功")
            return
        }

        val canProbe = { force || !shouldDeferSmartRouteProbe() }
        val probeUserAgent = probeUserAgentProvider()

        val currentServer = effectiveServer.get()
        val bypassNet = activeBypassNetwork()
        val bypassHandle = bypassNet?.networkHandle ?: 0L
        val directFallbackDns = bypassNet?.let(::networkBoundDns) ?: Dns.SYSTEM
        val directDns = anycastPool?.let { org.linuxdo.android.net.anycast.AnycastDns(it, fallback = directFallbackDns) }

        var directLatency: Long = -1L
        var dohLatency: Long = -1L
        kotlinx.coroutines.coroutineScope {
            val directJob = launch {
                directLatency = DohProbeEngine.probeTlsHandshake(
                    currentServer, directDns, timeoutSeconds = 6,
                    canProbe = canProbe, userAgent = probeUserAgent,
                    networkHandle = bypassHandle,
                ).latencyMs ?: -1L
            }
            val dohJob = launch {
                dohLatency = DohProbeEngine.probeTlsHandshake(
                    currentServer, null, timeoutSeconds = 6,
                    canProbe = canProbe, userAgent = probeUserAgent,
                    networkHandle = bypassHandle,
                ).latencyMs ?: -1L
            }
            directJob.join()
            dohJob.join()
        }

        if (!canProbe()) {
            if (foregroundProbeQuietRemainingMs() == 0L) lastSmartProbeTimeMs = System.currentTimeMillis()
            return
        }

        latestDirectLatencyMs.set(directLatency)
        latestDohLatencyMs.set(dohLatency)
        lastSmartProbeTimeMs = System.currentTimeMillis()

        val currentMode = activeRouteMode.get()
        val (recommendedMode, summary) = arbitrateRoute(currentMode, directLatency, dohLatency)
        latestSmartSummary.set(summary)
        onSmartRouteUpdated?.invoke(recommendedMode, directLatency, dohLatency, summary)

        if (recommendedMode != currentMode || currentEpoch.get().routeMode != recommendedMode || force) {
            Log.i(TAG, "智能双轨决策更新: $currentMode -> $recommendedMode, 原因: $summary")
            activeRouteMode.set(recommendedMode)
            failoverMutex.withLock {
                val newGen = generationCounter.incrementAndGet()
                val newEpoch = buildEpoch(newGen, currentServer)
                val retiredEpoch = currentEpoch.getAndSet(newEpoch)
                retireEpochGracefully(retiredEpoch)
                onEpochChanged(newEpoch)
                scheduleConsistentEdgeIpSync(newEpoch)
            }
        } else if (recommendedMode == NetworkRouteMode.DIRECT && anycastPool?.isUsingDohAlignedWinner() != true) {
            scheduleConsistentEdgeIpSync(currentEpoch.get())
        }
    }

    private fun maybeFailoverDegradedEdgeDoh(
        targetGen: Long,
        server: DohServer,
        reason: String,
    ): Boolean {
        if (!store.isDohEnabled() || !store.isDohAutoFailoverEnabled() || shouldPauseDohForProxy()) return false
        if (targetGen != currentEpoch.get().generation || effectiveServer.get().id != server.id) return false
        val now = System.currentTimeMillis()
        val next = prioritizedServers().firstOrNull {
            it.id != server.id && (penalties[it.id] ?: 0L) <= now && crossNetPenaltyUntil(it.id) <= now
        } ?: return false
        penalties[server.id] = maxOf(penalties[server.id] ?: 0L, now + DEGRADED_EDGE_PENALTY_MS)
        // 从独立的 scope 协程发起切换，避免 switchServerAutomatically 内的 edgeIpSyncJob?.cancel() 误取消当前逻辑。
        scope.launch {
            switchServerAutomatically(
                next,
                "DoH 边缘节点劣化自动切换($reason)，原节点 ${server.name}",
                persist = false,
            )
        }
        return true
    }

    /**
     * 将 OkHttp AnycastPool 与当前活跃 DoH 节点解析到的优选边缘 IP 对齐：
     * - 对主站 DoH 候选 IP 做一次进程级 `/cdn-cgi/trace` 回源核验（严守 Zone 回源隔离）；
     * - 为 `cdn.ldstatic.com` 单独解析 DoH 边缘 IP，防止始皇等分流场景混用不同 Zone 节点；
     * - 校验并测速后选出唯一粘性赢家并刷新连接池，使 GeckoView 与 OkHttp 落入同一边缘 POP；
     * - 任何异常均保留 AnycastPool 内置常青种子池作为兜底，不阻断访问。
     */
    fun scheduleConsistentEdgeIpSync(epoch: TransportEpoch = currentEpoch.get()) {
        edgeIpSyncJob?.cancel()
        val pool = anycastPool
        if (!store.isDohEnabled() || epoch.transport == null || pool == null) {
            currentServerEdgeDegraded = false
            pool?.clearDohAlignedIps()
            val reason = when {
                !store.isDohEnabled() -> "已使用内置常青节点"
                shouldPauseDohForProxy() -> "已让渡系统网络"
                else -> "系统网络直连"
            }
            _edgeIpState.value = EdgeIpConsistencyState(
                aligned = false,
                activeIp = if (epoch.transport != null) pool?.winner() else null,
                latencyMs = if (epoch.transport != null) pool?.currentWinnerLatencyMs() else null,
                dohServerName = if (store.isDohEnabled()) epoch.server.name else "",
                summary = reason,
            )
            return
        }

        val targetGen = epoch.generation
        val server = epoch.server
        val transport = epoch.transport
        val evergreen = (AnycastPool.DEFAULT_SEEDS + AnycastPool.FALLBACK_SEEDS).toSet()
        if (pool.clearDohAlignedIpsIfServerDiffers(server.id)) {
            runCatching { epoch.client.connectionPool.evictAll() }
            _edgeIpState.value = EdgeIpConsistencyState(
                aligned = false,
                activeIp = pool.winner(),
                latencyMs = pool.currentWinnerLatencyMs(),
                dohServerName = server.name,
                summary = "正在同步边缘节点…",
            )
        }
        edgeIpSyncJob = scope.launch {
            val prevWinner = pool.winner()
            val mainCandidates = runCatching {
                transport.dns.lookup(Config.HOST)
                    .filterIsInstance<Inet4Address>()
                    .mapNotNull { it.hostAddress }
                    .distinct()
            }.getOrDefault(emptyList())

            if (targetGen != currentEpoch.get().generation || !store.isDohEnabled()) return@launch

            val cdnCandidates = runCatching {
                transport.dns.lookup("cdn.ldstatic.com")
                    .filterIsInstance<Inet4Address>()
                    .mapNotNull { it.hostAddress }
                    .distinct()
            }.getOrDefault(emptyList())

            val bypassNet = if (!shouldPauseDohForProxy()) activeBypassNetwork() else null
            val verifiedMain = mainCandidates.filter { ip ->
                if (ip in evergreen) return@filter true
                verifiedDohOriginIps[ip] ?: AnycastProbe.verifyZoneOrigin(
                    ip = ip,
                    targetHost = Config.HOST,
                    network = bypassNet,
                    onBypassDenied = { networkMonitor.noteVpnBypassRejected() },
                    dohServer = server,
                ).also { valid ->
                    if (valid) {
                        verifiedDohOriginIps[ip] = true
                    } else {
                        NetDiagnostics.log("边缘 IP 回源校验未通过，跳过对齐: $ip (${server.name})")
                    }
                }
            }

            if (targetGen != currentEpoch.get().generation || !store.isDohEnabled()) return@launch

            if (verifiedMain.isEmpty()) {
                currentServerEdgeDegraded = true
                pool.clearDohAlignedIps()
                val fallbackIp = pool.winner()
                val fallbackMs = pool.currentWinnerLatencyMs()
                _edgeIpState.value = EdgeIpConsistencyState(
                    aligned = false,
                    activeIp = fallbackIp,
                    latencyMs = fallbackMs,
                    dohServerName = server.name,
                    summary = "DoH 解析暂不可用，回退内置节点",
                )
                maybeFailoverDegradedEdgeDoh(targetGen, server, "候选边缘 IP 回源均失败")
                return@launch
            }

            // 先测速确认延迟，再决定是否切入 DoH 对齐集，避免测速期间或极慢节点污染线上请求
            pool.refreshIps(verifiedMain, reselectStickyWinner = false)
            if (targetGen != currentEpoch.get().generation || !store.isDohEnabled()) return@launch

            val bestAligned = pool.bestLatencyAmong(verifiedMain)
            var bestEvergreen = pool.bestLatencyAmong(evergreen)
            if (bestAligned != null && bestAligned.second > MAX_ALIGNED_EDGE_LATENCY_MS && bestEvergreen == null) {
                pool.refreshIps(AnycastPool.DEFAULT_SEEDS.take(2), reselectStickyWinner = false)
                if (targetGen != currentEpoch.get().generation || !store.isDohEnabled()) return@launch
                bestEvergreen = pool.bestLatencyAmong(evergreen)
            }

            val alignedTooSlow = bestAligned == null || (
                bestAligned.second > MAX_ALIGNED_EDGE_LATENCY_MS &&
                    bestEvergreen != null &&
                    bestAligned.second >= (bestEvergreen.second * MAX_ALIGNED_VS_EVERGREEN_RATIO).toLong()
                )
            if (alignedTooSlow) {
                currentServerEdgeDegraded = true
                pool.clearDohAlignedIps()
                val fallbackIp = pool.winner()
                val fallbackMs = pool.currentWinnerLatencyMs()
                if (fallbackIp != null && fallbackIp != prevWinner) {
                    runCatching { epoch.client.connectionPool.evictAll() }
                }
                _edgeIpState.value = EdgeIpConsistencyState(
                    aligned = false,
                    activeIp = fallbackIp,
                    latencyMs = fallbackMs,
                    dohServerName = server.name,
                    summary = if (bestAligned != null) {
                        "DoH 节点延迟偏高(${bestAligned.second}ms)，已回退内置节点"
                    } else {
                        "DoH 边缘节点暂不可达，已回退内置节点"
                    },
                )
                val detail = bestAligned?.let {
                    "${it.first} 延迟 ${it.second}ms 显著高于内置节点(${bestEvergreen?.second}ms)"
                } ?: "候选 IP 均不可达"
                NetDiagnostics.log("边缘 IP 对齐跳过(${server.name}): $detail，继续使用 ${fallbackIp ?: "-"}")
                maybeFailoverDegradedEdgeDoh(targetGen, server, detail)
                return@launch
            }

            currentServerEdgeDegraded = false
            pool.updateDohAlignedIps(server.id, verifiedMain, cdnCandidates)
            val winnerIp = pool.winner()
            val winnerLatency = pool.currentWinnerLatencyMs()
            val isAligned = pool.isUsingDohAlignedWinner()
            if (winnerIp != null && winnerIp != prevWinner) {
                runCatching { epoch.client.connectionPool.evictAll() }
            }
            _edgeIpState.value = EdgeIpConsistencyState(
                aligned = isAligned,
                activeIp = winnerIp,
                latencyMs = winnerLatency,
                dohServerName = server.name,
                summary = if (isAligned) "已与 GeckoView 统一边缘节点" else "内置节点兜底中",
            )
            if (isAligned && winnerIp != null) {
                val latLabel = winnerLatency?.let { "${it}ms" } ?: "-"
                NetDiagnostics.log("边缘 IP 一致性对齐(${server.name}): OkHttp 与 GeckoView 统一至 $winnerIp ($latLabel)")
            }
        }
    }

    private fun shouldDeferSmartRouteProbe(): Boolean =
        !isAppInForeground || foregroundProbeQuietRemainingMs() > 0L ||
            org.linuxdo.android.data.TopicRepository.isMainSiteGateBusy() ||
            org.linuxdo.android.data.TopicRepository.isSilentRevalidating() ||
            shouldPauseBackgroundProbe() ||
            org.linuxdo.android.data.TopicRepository.hasRecentMainSiteSuccess(SMART_ROUTE_INTERVAL_MS)

    private fun foregroundProbeQuietRemainingMs(): Long =
        (foregroundProbeNotBeforeElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0L)

    /** 手动触发一次智能双轨评估 */
    fun triggerSmartRouteEvaluation() {
        scope.launch {
            evaluateSmartRoute(force = true)
        }
    }

    /** 设置应用前后台状态，控制后台静默暂停定时测速 */
    fun setAppForeground(inForeground: Boolean) {
        val wasForeground = isAppInForeground
        if (!wasForeground && inForeground) {
            foregroundProbeNotBeforeElapsed = SystemClock.elapsedRealtime() + FOREGROUND_PROBE_DELAY_MS
        }
        isAppInForeground = inForeground
        if (!inForeground) {
            foregroundProbeJob?.cancel()
            foregroundProbeJob = null
            return
        }
        if (!wasForeground && inForeground) {
            val elapsed = System.currentTimeMillis() - lastSmartProbeTimeMs
            if (store.isDohEnabled() && elapsed >= SMART_ROUTE_INTERVAL_MS) {
                foregroundProbeJob = scope.launch {
                    delay(foregroundProbeQuietRemainingMs())
                    if (isAppInForeground && store.isDohEnabled() &&
                        System.currentTimeMillis() - lastSmartProbeTimeMs >= SMART_ROUTE_INTERVAL_MS) {
                        evaluateSmartRoute()
                    }
                }
            }
        }
    }

    /** 开启智能双轨低频定时监控（前台运行，10 分钟一次） */
    fun startSmartRouteMonitoring() {
        if (smartRouteJob != null) return
        smartRouteJob = scope.launch {
            while (true) {
                delay(SMART_ROUTE_INTERVAL_MS)
                if (isAppInForeground && store.isDohEnabled()) {
                    runCatching {
                        evaluateSmartRoute()
                    }.onFailure {
                        Log.w(TAG, "定时智能双轨评估异常: ${it.message}")
                    }
                }
            }
        }
    }
}
