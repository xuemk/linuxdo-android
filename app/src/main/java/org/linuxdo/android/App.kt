package org.linuxdo.android

import android.app.Application
import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.linuxdo.android.data.Diagnostics
import org.linuxdo.android.data.AccountManager
import org.linuxdo.android.data.DraftStore
import org.linuxdo.android.data.HistoryStore
import org.linuxdo.android.data.ReadingStore
import org.linuxdo.android.data.SessionStore
import org.linuxdo.android.net.BrowserSession
import org.linuxdo.android.net.NetworkPath
import org.linuxdo.android.net.OkHttpTransport
import org.linuxdo.android.net.Transport
import org.linuxdo.android.net.UserApiKeyAuthService
import org.linuxdo.android.net.WebViewFetchTransport
import org.linuxdo.android.net.AdaptiveDohDns
import org.linuxdo.android.net.DohFailoverCoordinator
import org.linuxdo.android.net.DohPresets
import org.linuxdo.android.net.DohTransport
import org.linuxdo.android.net.anycast.AnycastPool
import org.linuxdo.android.net.proxy.LocalProxyServer
import org.linuxdo.android.net.NetworkStateMonitor
import org.linuxdo.android.net.buildBootstrapClient
import org.linuxdo.android.net.buildSharedHttpClient

/** 实现 ImageLoaderFactory,Coil 的 AsyncImage 就会自动用上带凭据的共享客户端。 */
class App : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    private fun getProcessNameCompat(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Application.getProcessName()
        }
        return try {
            val cmdline = File("/proc/self/cmdline").readText().trim { it <= ' ' || it == '\u0000' }
            if (cmdline.isNotEmpty()) cmdline else packageName
        } catch (_: Exception) {
            packageName
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        val currentProcess = getProcessNameCompat()
        if (currentProcess != packageName) {
            // 是 GeckoView 的沙盒子进程（如 :gpu, :tab 等），设置专属目录后缀并跳过主进程业务容器初始化
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val suffix = currentProcess.substringAfter(":", "child")
                try {
                    WebView.setDataDirectorySuffix(suffix)
                } catch (_: Exception) {}
            }
            return
        }

        container = AppContainer(this)

        org.linuxdo.android.push.LinuxDoPushSdk.init(
            org.linuxdo.android.push.PushConfig(
                targetActivityClass = MainActivity::class.java,
                smallIconResId = R.drawable.ic_launcher_foreground,
                baseUrl = Config.BASE_URL,
                httpClientProvider = { container.httpClient },
                sessionProvider = { ctx ->
                    val store = (ctx.applicationContext as? App)?.container?.sessionStore ?: container.sessionStore
                    object : org.linuxdo.android.push.PushSessionProvider {
                        override fun hasSession(): Boolean = store.hasSession()
                        override fun isBackgroundNotificationEnabled(): Boolean = store.isBackgroundNotificationEnabled()
                        override fun backgroundRequestDelayMs(): Long = maxOf(
                            org.linuxdo.android.data.TopicRepository.mainSiteGateWaitMs(),
                            org.linuxdo.android.data.ApiQuotaPool.UNREAD_POLL.penaltyRemainingMs(),
                            org.linuxdo.android.data.ApiQuotaPool.inAppBrowserPauseRemainingMs(),
                            if (org.linuxdo.android.data.TopicRepository.isSilentRevalidating() ||
                                store.isClearanceRecoveryInProgress() ||
                                store.sessionChanging ||
                                store.shouldPauseBackgroundForChallengedClearance()
                            ) 1_000L else 0L,
                        )
                        override suspend fun tryAcquireBackgroundPoll(includeUnreadQuota: Boolean): Boolean {
                            if (backgroundRequestDelayMs() > 0L) return false
                            val isTestReplay = !store.getPendingTestReplayTag().isNullOrBlank() || store.isTestWaitScreenOnArmed()
                            if (!isTestReplay && store.isAppInForeground() &&
                                org.linuxdo.android.data.ApiQuotaPool.sinceAppForegroundMs() < 8_000L
                            ) {
                                return false
                            }
                            val force = !store.getPendingTestReplayTag().isNullOrBlank()
                            if (includeUnreadQuota && !org.linuxdo.android.data.ApiQuotaPool.UNREAD_POLL.tryAcquire(force = force)) {
                                return false
                            }
                            return org.linuxdo.android.data.TopicRepository.tryAcquireBackgroundGetSlot(store)
                        }
                        override fun recordBackgroundPollResponse(
                            path: String,
                            status: Int,
                            cfMitigated: String?,
                            retryAfterSeconds: Long?,
                            sentClearanceFp: String,
                        ): Long {
                            val repo = (ctx.applicationContext as? App)?.container?.topicRepository ?: container.topicRepository
                            return repo.recordBackgroundPollHttpResult(path, status, cfMitigated, retryAfterSeconds, sentClearanceFp)
                        }
                        override fun getCookie(): String = store.storedCookies().entries.joinToString("; ") { "${it.key}=${it.value}" }
                        override fun getUserAgent(): String = container.userAgent
                        override fun getUserId(): Long = store.currentUserId()
                        override fun getSessionGeneration(): Long = store.sessionGeneration
                        override fun saveUserId(id: Long) = store.saveCurrentUserId(id)
                        override fun getLastSeenNotificationId(): Long = store.getLastSeenNotificationId()
                        override fun setLastSeenNotificationId(id: Long) = store.setLastSeenNotificationId(id)
                        override fun getLastBadgeCount(): Int = store.getLastBadgeCount()
                        override fun setLastBadgeCount(count: Int, force: Boolean) = store.setLastBadgeCount(count, force)
                        override fun incrementLastBadgeCount(): Int = store.incrementLastBadgeCount()
                        override fun isBadgeTestHolding(): Boolean = store.isBadgeTestHolding()
                        override fun setBadgeTestHoldUntil(timestamp: Long) = store.setBadgeTestHoldUntil(timestamp)
                        override fun getPendingTestReplayTag(): String? = store.getPendingTestReplayTag()
                        override fun setPendingTestReplayTag(tag: String?) = store.setPendingTestReplayTag(tag)
                        override fun isTestWaitScreenOnArmed(): Boolean = store.isTestWaitScreenOnArmed()
                        override fun setTestWaitScreenOnArmed(armed: Boolean) = store.setTestWaitScreenOnArmed(armed)
                        override fun isAppInForeground(): Boolean = store.isAppInForeground()
                        override fun setAppInForeground(inForeground: Boolean) = store.setAppInForeground(inForeground)
                        override fun getNotificationScope(): org.linuxdo.android.push.PushNotificationScope =
                            org.linuxdo.android.push.PushNotificationScope.fromRaw(store.getNotificationScope().code)
                        override fun getCustomRealtimeSeconds(): Int = store.getCustomRealtimeSeconds()
                        override fun setNotificationTransportHealthyAtMillis(timestamp: Long) {}
                    }
                },
                logger = { key, message, force ->
                    container.diagnostics.logThrottled(key, message, force)
                }
            )
        )
    }

    override fun newImageLoader(): ImageLoader = container.imageLoader

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.onTrimMemory(level)
        }
    }
}

class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext
    val preferences = context.getSharedPreferences("display_preferences", Context.MODE_PRIVATE)
    val diagnostics = Diagnostics(File(context.filesDir, "diagnostics.log")).also {
        org.linuxdo.android.net.NetDiagnostics.sink = it
    }

    init {
        installCrashHandler(context, diagnostics)
        Thread({
            runCatching { diagnostics.recordHistoricalProcessExits(appContext) }
        }, "diag-exit-harvest").apply { isDaemon = true; start() }
    }
    val sessionStore = SessionStore(context).also {
        org.linuxdo.android.data.TopicRepository.restoreRateLimitCooldown(it, diagnostics)
    }
    val reading = ReadingStore(context)
    val accountManager = AccountManager(context).also { manager ->
        org.linuxdo.android.net.gecko.GeckoAuthBridge.bindSessionStore(sessionStore)
        sessionStore.onAccountCookiesChanged = { uid, cookies -> manager.updateActiveSessionCookies(uid, cookies) }
        sessionStore.accountCookieFallback = { uid ->
            val account = manager.account(uid)?.takeIf { it.userId == uid }
            account?.token?.takeIf { it.isNotBlank() }?.let { token ->
                buildMap {
                    put(Config.SESSION_COOKIE, token)
                    account.forumSession?.takeIf { it.isNotBlank() }?.let { put("_forum_session", it) }
                }
            }
        }
        try {
            sessionStore.refreshAccountCookieBackup()
        } catch (error: org.linuxdo.android.data.EncryptedStorageUnavailableException) {
            diagnostics.log("账号槽位凭据同步暂缓：安全存储不可用")
        }
    }
    val draftStore = DraftStore(context)
    val historyStore = HistoryStore(context)
    private val initialUserAgent: String = resolveUserAgent(context, sessionStore)
    val userAgent: String get() = try {
        sessionStore.userAgentOrNull() ?: initialUserAgent
    } catch (_: org.linuxdo.android.data.EncryptedStorageUnavailableException) {
        initialUserAgent
    }
    val browser = BrowserSession(
        appContext = context,
        userAgent = userAgent,
        store = sessionStore,
        diagnostics = diagnostics,
        httpClientProvider = { dohCoordinator.currentClient },
        isProxyOrVpnActiveProvider = { networkMonitor.detect().shouldYieldToSystem(sessionStore.isDohForceOverProxyEnabled()) },
    )

    private data class NetworkRouteSignature(
        val yieldToSystem: Boolean,
        val bypassPhysicalHandle: Long,
        val isUpstreamFakeIp: Boolean,
        val isSystemHttpProxyOnly: Boolean,
        val isTemporaryProxyYield: Boolean,
    )

    private fun routeSignatureOf(state: org.linuxdo.android.net.NetworkSecurityState): NetworkRouteSignature {
        val forceOverProxy = sessionStore.isDohForceOverProxyEnabled()
        return NetworkRouteSignature(
            yieldToSystem = state.shouldYieldToSystem(forceOverProxy),
            bypassPhysicalHandle = if (state.shouldBypassVpnWithPhysicalNetwork(forceOverProxy)) state.physicalNetworkHandle else 0L,
            isUpstreamFakeIp = state.isUpstreamFakeIp,
            isSystemHttpProxyOnly = state.isSystemHttpProxyOnly,
            isTemporaryProxyYield = state.isTemporaryProxyYield,
        )
    }

    @Volatile private var lastNetworkRouteSignature: NetworkRouteSignature? = null
    @Volatile private var containerInitialized: Boolean = false

    fun syncRouteSignature() {
        syncProcessNetworkBinding()
        lastNetworkRouteSignature = routeSignatureOf(networkMonitor.detect())
    }

    val networkMonitor: org.linuxdo.android.net.NetworkStateMonitor = org.linuxdo.android.net.NetworkStateMonitor(context) { _ ->
        if (!containerInitialized) return@NetworkStateMonitor
        val prevSig = lastNetworkRouteSignature
        syncProcessNetworkBinding()
        val nextSig = routeSignatureOf(networkMonitor.detect())
        if (prevSig != nextSig) {
            lastNetworkRouteSignature = nextSig
            if (prevSig != null && prevSig.bypassPhysicalHandle != nextSig.bypassPhysicalHandle) {
                sessionStore.clearChallengedClearances()
                org.linuxdo.android.data.TopicRepository.clearGetRevalidateCooldown("物理出口切换", networkChanged = true)
                browser.clearInteractiveChallengeSkip()
                anycastPool.clearStickyWinner()
                dohCoordinator.refreshAnycastOnNetworkChange()
            }
            if (prevSig != null && !sessionStore.isAppInForeground()) {
                pendingForegroundTurnstileReason = "后台出口切换回前台"
            }
            // 当开启/关闭 VPN、系统代理、旁路由 Fake-IP 让行或物理绕过网卡改变时，通知协调器刷新代次并同步重置 Gecko TRR
            if (!networkMonitor.isNetworkTransitionWindowActive(postSwitchGraceMs = 0L)) {
                dohCoordinator.refresh()
            }
            updateWebViewProxyState()
        }
        dohCoordinator.startSmartRouteMonitoring()
    }

    /**
     * 内置 Cloudflare Anycast IP 池 ——「直连优先」的寻址基座。
     *
     * 进程级单例：健康探测结果必须跨 transport 代次复用。若随代次重建，每次 VPN 切换或
     * 故障轮换都会把已测得的节点健康状态清空，重新交一遍探测学费。
     */
    val anycastPool: AnycastPool = AnycastPool()

    /**
     * 本地 HTTP CONNECT 代理与 TLS Record 级分片服务（路径 B）。
     * 为系统原生 WebView 访问 *.linux.do 提供免 DNS、Anycast 直连与 ClientHello Record 分片抗审查能力。
     */
    val localProxyServer: LocalProxyServer = LocalProxyServer(
        targetSuffix = Config.HOST,
        anycastPool = anycastPool,
    )

    /**
     * 原生 DoH + ECH 自动故障转移协调器。
     * 维护代次（Generation）、在途请求宽限期退役、单飞轮换与 Call.Factory 动态分发。
     */
    val dohCoordinator: DohFailoverCoordinator = DohFailoverCoordinator(
        context = context,
        store = sessionStore,
        userAgent = userAgent,
        networkMonitor = networkMonitor,
        anycastPool = anycastPool,
        shouldPauseBackgroundProbe = {
            sessionStore.sessionChanging || sessionStore.isClearanceRecoveryInProgress() || !sessionStore.isAppInForeground() ||
                org.linuxdo.android.data.ApiQuotaPool.inAppBrowserPauseRemainingMs() > 0L
        },
        probeUserAgentProvider = { userAgent },
        clientFactory = { dns, transport, coordinator, routeMode ->
            buildSharedHttpClient(
                store = sessionStore,
                userAgent = userAgent,
                dns = dns,
                dohTransport = transport,
                failoverCoordinator = coordinator,
                anycastPool = anycastPool,
                routeMode = routeMode,
            )
        },
    )

    /** 动态分发的全局 Call.Factory：新发起的请求永远自动获取当前最新代次的 Client */
    val dynamicCallFactory: okhttp3.Call.Factory = dohCoordinator

    val imageCallFactory: okhttp3.Call.Factory = dohCoordinator.imageCallFactory
    val imageHttpClient: okhttp3.OkHttpClient
        get() = dohCoordinator.currentImageClient

    /** 保持向后兼容：全局共享的当前活跃 Client */
    val httpClient: okhttp3.OkHttpClient
        get() = dohCoordinator.currentClient

    /** LDC 打赏走动态 Call.Factory，始终使用当前代次的 DoH / ECH / VPN 通道。 */
    val ldcRewardService = org.linuxdo.android.net.LdcRewardService({ dynamicCallFactory }, diagnostics)

    val userApiKeyAuthService: UserApiKeyAuthService = UserApiKeyAuthService(
        sessionStore,
        dohCoordinator.currentClient,
        diagnostics,
        // 网页授权兑换发生在 App 内的原生网络栈，外部浏览器里的 cf_clearance 带不过来。
        // 撞盾时复用共享 WebView 静默过一次，比直接抛"获取 CSRF 失败"可靠得多。
        silentRevalidate = { reason -> browser.clearChallenge(reason) },
    )

    private val systemFallbackImageClient: okhttp3.OkHttpClient by lazy {
        org.linuxdo.android.net.buildCookielessSystemImageClient()
    }

    val imageLoader: ImageLoader = ImageLoader.Builder(context)
        .callFactory(imageCallFactory)
        .components {
            add(
                org.linuxdo.android.net.RustEchImageFetcher.Factory(
                    coordinator = dohCoordinator,
                    anycastPool = anycastPool,
                    sessionStore = sessionStore,
                    userAgentProvider = { userAgent },
                    systemFallbackClientProvider = { systemFallbackImageClient },
                    diagnostics = diagnostics,
                ),
            )
            if (Build.VERSION.SDK_INT >= 28) {
                add(ImageDecoderDecoder.Factory(enforceMinimumFrameDelay = true))
            } else {
                add(GifDecoder.Factory(enforceMinimumFrameDelay = true))
            }
            add(StaticModernImageDecoderFactory())
            add(SvgDecoder.Factory())
        }
        .memoryCache {
            MemoryCache.Builder(context)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(File(context.cacheDir, "image_cache"))
                .maxSizeBytes(256L * 1024 * 1024)
                .build()
        }
        .crossfade(true)
        .respectCacheHeaders(false)
        .build()

    private val mediaCacheLock = Any()
    @Volatile private var _mediaCache: androidx.media3.datasource.cache.SimpleCache? = null

    /** 话题内嵌视频/音频的本地 LRU 磁盘缓存（256 MB，位于 cacheDir/media_cache）；异常时降级返回 null 不阻断播放。 */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun mediaCacheOrNull(): androidx.media3.datasource.cache.SimpleCache? {
        _mediaCache?.let { return it }
        return synchronized(mediaCacheLock) {
            _mediaCache ?: runCatching {
                val dir = File(appContext.cacheDir, "media_cache").apply { mkdirs() }
                androidx.media3.datasource.cache.SimpleCache(
                    dir,
                    androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024),
                    androidx.media3.database.StandaloneDatabaseProvider(appContext),
                )
            }.onFailure {
                android.util.Log.w("AppContainer", "初始化本地视频缓存失败，降级直连播放: ${it.message}")
            }.getOrNull()?.also { _mediaCache = it }
        }
    }

    /** 安全清理本地图片、视频及临时缓存（先在主线程停播内联媒体，避免直接删除持锁缓存根目录）。 */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearLocalCaches() {
        org.linuxdo.android.ui.screen.stopActiveInlineMedia()
        runCatching { imageLoader.memoryCache?.clear() }
        runCatching { imageLoader.diskCache?.clear() }
        val mediaCacheActive: Boolean
        synchronized(mediaCacheLock) {
            val cache = _mediaCache
            mediaCacheActive = cache != null
            if (cache != null) {
                runCatching {
                    cache.keys.toList().forEach { key ->
                        runCatching { cache.removeResource(key) }
                    }
                }
            }
        }
        val managedDirs = buildSet {
            add("image_cache")
            if (mediaCacheActive) add("media_cache")
        }
        runCatching {
            appContext.cacheDir?.listFiles()?.forEach { child ->
                if (child.name !in managedDirs) {
                    runCatching { child.deleteRecursively() }
                }
            }
            listOfNotNull(appContext.codeCacheDir, appContext.externalCacheDir).forEach { dir ->
                runCatching { dir.deleteRecursively() }
            }
        }
    }

    private val okHttpTransport: OkHttpTransport = OkHttpTransport(
        sessionStore,
        browser,
        dohCoordinator.currentClient,
        diagnostics,
        epochLabel(dohCoordinator.currentEpoch.get()),
    )
    private val webViewTransport: WebViewFetchTransport = WebViewFetchTransport(browser, diagnostics)

    /** 最近一次退到后台的时间（elapsedRealtime）；0 表示当前在前台或尚未退过后台。 */
    @Volatile private var backgroundSince = 0L

    /** 退后台期间发生切网或出口切换但当时处于后台未执行轻量预签时，记录待回前台补跑的原因。 */
    @Volatile private var pendingForegroundTurnstileReason: String? = null

    @Volatile private var lastShouldPauseDoh: Boolean? = null

    init {
        browser.networkGenerationProvider = { dohCoordinator.currentEpoch.get().generation }
        browser.isDohEdgeDegradedProvider = { dohCoordinator.isCurrentDohEdgeDegraded() }
        browser.onVerifyChallengeLoop = {
            dohCoordinator.switchAfterVerificationLoop()?.let { (server, gen) -> server.name to gen }
        }
        browser.onVerifyLoadErrorSwitchDoh = { reason ->
            dohCoordinator.switchAfterVerificationLoadError(reason)?.let { (server, gen) -> server.name to gen }
        }
        browser.onVerifyFallbackToSystemProxyOrVpn = { reason ->
            fallbackVerificationToActiveProxyOrVpn(reason)
        }
        browser.onClearanceRotatedResetConnections = {
            runCatching { dohCoordinator.currentClient.connectionPool.evictAll() }
        }
        browser.onPublicSitekeyInvalidatedOrMissing = { reason ->
            if (containerInitialized) {
                topicRepository.scheduleIsolatedPublicSitekeyRefreshIfNeeded(
                    reason = reason,
                    forceImmediate = reason.startsWith("config_error:"),
                )
            }
        }
        DohTransport.onVpnBypassDenied = { networkMonitor.noteVpnBypassRejected() }
        sessionStore.onDeferredSessionDeletion = { generation, sentTokenHash, source, path ->
            topicRepository.scheduleDeferredSessionVerification(generation, sentTokenHash, source, path)
        }
        anycastPool.boundNetworkProvider = { networkMonitor.activePhysicalNetwork(sessionStore.isDohForceOverProxyEnabled()) }
        anycastPool.onBypassDenied = { networkMonitor.noteVpnBypassRejected() }
        val epochRouteOf = { epoch: org.linuxdo.android.net.TransportEpoch ->
            Triple(epoch.server.url, epoch.routeMode, epoch.transport != null)
        }
        var lastEpochRoute = epochRouteOf(dohCoordinator.currentEpoch.get())
        dohCoordinator.onEpochChanged = { epoch ->
            val label = epochLabel(epoch)
            // 同节点回收连接也会推进代次，只有解析链路真正变化才解除在位票粘性
            val epochRoute = epochRouteOf(epoch)
            if (epochRoute != lastEpochRoute) {
                lastEpochRoute = epochRoute
                sessionStore.markClearanceNetworkChanged()
            }
            okHttpTransport.updateClient(epoch.client, label)
            userApiKeyAuthService.updateClient(epoch.client)
            org.linuxdo.android.net.gecko.GeckoManager.refreshNetworkSettings(context, forceResetTrr = true)
            org.linuxdo.android.data.TopicRepository.clearGetRevalidateCooldown("DoH链路切换")
            browser.clearInteractiveChallengeSkip()
            diagnostics.log("网络链路: 切换到 $label")
        }
        networkMonitor.onDefaultNetworkChanged = {
            syncProcessNetworkBinding()
            lastNetworkRouteSignature = routeSignatureOf(networkMonitor.detect())
            diagnostics.log("网络链路: 默认网络已切换，回收连接")
            sessionStore.clearChallengedClearances()
            org.linuxdo.android.data.TopicRepository.clearGetRevalidateCooldown("默认网络切换", networkChanged = true)
            browser.clearInteractiveChallengeSkip()
            anycastPool.clearStickyWinner()
            anycastPool.clearDohAlignedIps()
            dohCoordinator.onDefaultNetworkSwitched("默认网络切换")
            dohCoordinator.refreshAnycastOnNetworkChange()
            updateWebViewProxyState()
            topicRepository.onNetworkRouteChangedForSitekeyProbe()
            if (sessionStore.isAppInForeground()) {
                pendingForegroundTurnstileReason = null
                browser.schedulePostNetworkSwitchTurnstileRefresh("默认网络切换")
            } else {
                pendingForegroundTurnstileReason = "后台切网回前台"
            }
        }
        networkMonitor.forceOverProxyProvider = { sessionStore.isDohForceOverProxyEnabled() }
        lastNetworkRouteSignature = routeSignatureOf(networkMonitor.detect())
        // 挑战型 429 不再换线降温：换 Anycast 节点不改变出口 IP，实测换线后立即再次被挑战，改由 TopicRepository 递增冷却与熔断处理。
        // 内置浏览器打开期间暂停自动轮询只在 App 处于前台时生效，避免切后台后长期压住后台通知。
        org.linuxdo.android.data.ApiQuotaPool.appForegroundProvider = { sessionStore.isAppInForeground() }
        syncProcessNetworkBinding()
        updateWebViewProxyState()
        dohCoordinator.warmUpAnycastIfNeeded()
        containerInitialized = true
    }

    /** 按当前「代理环境保持 DoH」策略同步进程级物理网络绑定状态。 */
    fun syncProcessNetworkBinding(): Boolean =
        networkMonitor.syncProcessNetworkBinding(sessionStore.isDohForceOverProxyEnabled())

    /**
     * 开启「代理环境保持 DoH」且直连/换节点过盾仍卡死时，若当前存在可用 VPN 或系统代理，
     * 临时在当前网络会话内退回系统代理/VPN 通道使 OkHttp 与 GeckoView 同出口完成过盾。
     */
    suspend fun fallbackVerificationToActiveProxyOrVpn(reason: String): Pair<String, Long>? {
        if (!networkMonitor.canFallbackToActiveProxyOrVpn(sessionStore.isDohForceOverProxyEnabled())) return null
        if (!networkMonitor.activateTemporaryProxyOrVpnYield(reason, notifyStateCallback = false)) return null
        lastNetworkRouteSignature = routeSignatureOf(networkMonitor.detect())
        sessionStore.clearChallengedClearances()
        org.linuxdo.android.data.TopicRepository.clearGetRevalidateCooldown("验证回退代理/VPN")
        browser.clearInteractiveChallengeSkip()
        updateWebViewProxyState(externalChange = false)
        val newGen = dohCoordinator.refreshAwait("验证受阻临时切换代理/VPN")
        return "系统代理/VPN通道" to newGen
    }

    /**
     * 根据当前网络环境自动更新 WebView 代理挂载状态（Task 3.1 / 3.5）。
     * 开启 VPN 且启用「代理环境保持 DoH」时挂载物理网卡绕过代理；让渡系统代理时释放本地代理；
     * 纯直连时挂载本地分片代理。并在代理与直连策略切换时仅清理旧网络出口的判废标记，避免误删原凭据。
     *
     * [externalChange] 为 false 表示由过盾流程自身回退代理触发，此时不推进补签冷却代次，保证补签失败仍能写入冷却。
     */
    fun updateWebViewProxyState(externalChange: Boolean = true) {
        syncProcessNetworkBinding()
        val netState = networkMonitor.detect()
        val forceOverProxy = sessionStore.isDohForceOverProxyEnabled()
        val shouldPause = netState.shouldYieldToSystem(forceOverProxy)
        val bypassVpn = netState.shouldBypassVpnWithPhysicalNetwork(forceOverProxy)
        val previousPause = lastShouldPauseDoh
        if (previousPause != null && previousPause != shouldPause) {
            val oldFp = sessionStore.currentCfClearanceFp()
            sessionStore.clearChallengedClearances()
            org.linuxdo.android.data.TopicRepository.clearGetRevalidateCooldown("代理策略切换", networkChanged = externalChange)
            browser.clearInteractiveChallengeSkip()
            if (oldFp != "-") {
                diagnostics.log("网络链路: 出口策略切换(shouldPause: $previousPause -> $shouldPause)，清理旧网络判废记录并保留原凭据(fp=$oldFp)")
            }
        }
        lastShouldPauseDoh = shouldPause
        if (bypassVpn) {
            val bypassPort = localProxyServer.updateBypassNetwork(
                networkMonitor.activePhysicalNetwork(forceOverProxy),
            ) {
                networkMonitor.noteVpnBypassRejected()
            }
            if (bypassPort > 0) {
                LocalProxyServer.applyWebViewProxyOverride(bypassPort)
            } else {
                LocalProxyServer.clearWebViewProxyOverride()
            }
        } else {
            localProxyServer.updateBypassNetwork(null)
            if (shouldPause) {
                LocalProxyServer.clearWebViewProxyOverride()
            } else {
                LocalProxyServer.applyWebViewProxyOverride(localProxyServer.port)
            }
        }
    }

    fun onAppBackground() {
        backgroundSince = android.os.SystemClock.elapsedRealtime()
        dohCoordinator.setAppForeground(false)
        browser.onAppBackground()
        org.linuxdo.android.ui.screen.MiniAppSessionPool.trimIdleOnBackground()
    }

    /** 响应系统内存裁剪等级，回收后台空闲 Gecko / 小程序与图片内存缓存。 */
    fun onTrimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                browser.onTrimMemory(level)
                org.linuxdo.android.ui.screen.MiniAppSessionPool.trimIdleOnBackground()
            }
        }
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            runCatching { imageLoader.memoryCache?.clear() }
        }
    }

    /**
     * 非冷启动回前台：先核对后台期间是否发生漏网/延迟的切网或出口变更，再按需回收久置连接并补签。
     * 必须在回前台的首批请求发出之前调用。
     */
    fun onAppForeground() {
        org.linuxdo.android.data.ApiQuotaPool.markAppForeground()
        dohCoordinator.setAppForeground(true)
        browser.onAppForeground()
        val since = backgroundSince
        backgroundSince = 0L
        if (since == 0L) return

        val idleMs = (android.os.SystemClock.elapsedRealtime() - since).coerceAtLeast(0L)
        val reconcile = networkMonitor.reconcileOnForegroundResume()
        val prevSig = lastNetworkRouteSignature
        syncProcessNetworkBinding()
        val nextSig = routeSignatureOf(networkMonitor.detect())
        lastNetworkRouteSignature = nextSig
        val routeChanged = reconcile.routeStateChanged || (prevSig != null && prevSig != nextSig)
        val pendingReason = pendingForegroundTurnstileReason
        pendingForegroundTurnstileReason = null

        when {
            reconcile.defaultNetworkChanged || routeChanged -> {
                val resumeReason = when {
                    reconcile.defaultNetworkChanged -> "后台切网回前台"
                    else -> "后台出口切换回前台"
                }
                diagnostics.log("网络链路: 后台 ${idleMs / 1_000L} 秒后回前台（$resumeReason），全链路重建并轻量预签")
                sessionStore.clearChallengedClearances()
                org.linuxdo.android.data.TopicRepository.clearGetRevalidateCooldown(resumeReason, networkChanged = true)
                browser.clearInteractiveChallengeSkip()
                anycastPool.clearStickyWinner()
                anycastPool.clearDohAlignedIps()
                dohCoordinator.onDefaultNetworkSwitched(resumeReason)
                dohCoordinator.refreshAnycastOnNetworkChange()
                updateWebViewProxyState()
                topicRepository.onNetworkRouteChangedForSitekeyProbe()
                browser.schedulePostNetworkSwitchTurnstileRefresh(resumeReason)
            }
            idleMs >= STALE_CONNECTION_IDLE_MS -> {
                diagnostics.log("网络链路: 后台 ${idleMs / 60_000L} 分钟后回前台，回收连接并同步网络状态")
                networkMonitor.markTransitionGrace(2_500L)
                networkMonitor.probeUpstreamFakeIpOnForeground(force = false)
                if (idleMs >= 10 * 60_000L) {
                    anycastPool.clearStickyWinner()
                    dohCoordinator.refreshAnycastOnNetworkChange()
                }
                dohCoordinator.onForegroundResumedAfterIdle(idleMs)
                updateWebViewProxyState()
                if (pendingReason != null || idleMs >= LONG_BACKGROUND_TURNSTILE_REFRESH_MS) {
                    browser.schedulePostNetworkSwitchTurnstileRefresh(pendingReason ?: "后台久置回前台", routeSwitched = pendingReason != null)
                }
            }
            pendingReason != null -> {
                diagnostics.log("网络链路: 后台短暂切换回前台（$pendingReason），补跑轻量预签")
                org.linuxdo.android.data.TopicRepository.clearGetRevalidateCooldown(pendingReason, networkChanged = true)
                browser.clearInteractiveChallengeSkip()
                networkMonitor.markTransitionGrace(2_000L)
                updateWebViewProxyState()
                browser.schedulePostNetworkSwitchTurnstileRefresh(pendingReason)
            }
        }
    }

    fun transport(path: NetworkPath): Transport = when (path) {
        NetworkPath.OKHTTP -> okHttpTransport
        NetworkPath.WEBVIEW -> webViewTransport
    }

    val topicRepository: org.linuxdo.android.data.TopicRepository by lazy {
        org.linuxdo.android.data.TopicRepository(
            transportProvider = { transport(NetworkPath.OKHTTP) },
            diagnostics = diagnostics,
            reading = reading,
            sessionStore = sessionStore,
            fallbackTransportProvider = { transport(NetworkPath.WEBVIEW) },
            httpClientProvider = { httpClient },
            preclearanceWaiter = { timeoutMs ->
                if (timeoutMs <= 0L) {
                    if (browser.hasActiveNetworkSwitchPreclearance() ||
                        networkMonitor.isNetworkTransitionWindowActive(postSwitchGraceMs = 0L)
                    ) {
                        org.linuxdo.android.net.BrowserSession.PreclearanceWaitOutcome.FAILED_OR_TIMEOUT
                    } else {
                        org.linuxdo.android.net.BrowserSession.PreclearanceWaitOutcome.NONE
                    }
                } else {
                    val deadline = android.os.SystemClock.elapsedRealtime() + timeoutMs
                    while (!browser.hasActiveNetworkSwitchPreclearance() &&
                        networkMonitor.isNetworkTransitionWindowActive(postSwitchGraceMs = 0L)
                    ) {
                        val remain = deadline - android.os.SystemClock.elapsedRealtime()
                        if (remain <= 0L) break
                        kotlinx.coroutines.delay(minOf(200L, remain))
                    }
                    val remainBudget = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    if (remainBudget <= 0L &&
                        (browser.hasActiveNetworkSwitchPreclearance() || networkMonitor.isNetworkTransitionWindowActive(postSwitchGraceMs = 0L))
                    ) {
                        org.linuxdo.android.net.BrowserSession.PreclearanceWaitOutcome.FAILED_OR_TIMEOUT
                    } else {
                        browser.awaitActiveNetworkSwitchPreclearance(remainBudget)
                    }
                }
            },
        )
    }
    /**
     * 重建或刷新 OkHttp 客户端（DoH 偏好设置变更或手动切换后调用）。
     */
    fun rebuildHttpClient() {
        dohCoordinator.refresh()
        if (sessionStore.isDohEnabled()) {
            dohCoordinator.triggerSmartRouteEvaluation()
        }
    }

    companion object {
        /** 与共享连接池的 keep-alive 对齐：后台超过这么久，池里的连接就不再可信。 */
        private const val STALE_CONNECTION_IDLE_MS = 5 * 60_000L
        /** 长时间最小化/息屏后回前台，即使网络句柄未变，出口 IP 或凭据也可能轮换，补一次轻量 /robots.txt 预签。 */
        private const val LONG_BACKGROUND_TURNSTILE_REFRESH_MS = 30 * 60_000L

        private fun epochLabel(epoch: org.linuxdo.android.net.TransportEpoch): String =
            "gen=${epoch.generation} " + if (epoch.transport != null) "${epoch.routeMode.label}(${epoch.server.name})" else "系统网络"

        /**
         * 全应用共用同一个 UA。首次运行时由系统 WebView 的默认 UA 规整成 Chrome 移动端的形态
         * (去掉 "; wv" 与 "Version/4.0"),并持久化——WebView 升级也不改变它,
         * 因为 cf_clearance 与 UA 绑定,UA 漂移会触发重新挑战。
         */
        fun resolveUserAgent(context: Context, store: SessionStore): String {
            var storageReadable = true
            val stored = try { store.userAgentOrNull() } catch (_: org.linuxdo.android.data.EncryptedStorageUnavailableException) {
                storageReadable = false
                null
            }
            // 旧版本把设备段强行改成固定的 Android 10; K。它会与 WebView 自动
            // 发送的 Client Hints 不一致，CF 可能将同一会话视为指纹漂移。
            if (!stored.isNullOrBlank() && !stored.contains("Android 10; K")) return stored
            val raw = try {
                WebSettings.getDefaultUserAgent(context)
            } catch (_: Throwable) {
                "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            }
            val normalized = normalize(raw)
            try { if (storageReadable) store.saveUserAgent(normalized) } catch (_: org.linuxdo.android.data.EncryptedStorageUnavailableException) {
                // 临时展示默认 UA，不把不可读的旧配置覆盖掉。
            }
            return normalized
        }

        fun normalize(raw: String): String = raw
            .replace(Regex("[;\\s]*\\bwv\\b[;\\s]*(?=\\))"), "")
            .replace(Regex("Version/[^ ]+ *"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }
}

private fun installCrashHandler(context: Context, diagnostics: Diagnostics) {
    val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        try {
            diagnostics.recordCrash(thread, throwable, context)
        } catch (_: Throwable) {
        } finally {
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}

/**
 * 静态 AVIF (Android 12+) 与静态 HEIF/HEIC (Android 9+) 原生 ImageDecoder 解码器：
 * Coil 2.7.0 的 ImageDecoderDecoder 仅触发动图分支，静态 AVIF 原图会落入 BitmapFactory 导致加载失败。
 */
private class StaticModernImageDecoderFactory : coil.decode.Decoder.Factory {
    override fun create(
        result: coil.fetch.SourceResult,
        options: coil.request.Options,
        imageLoader: ImageLoader,
    ): coil.decode.Decoder? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val peek = result.source.source().peek()
        if (!peek.request(12L)) return null
        val header = ByteArray(64)
        var totalRead = 0
        while (totalRead < header.size) {
            val read = peek.read(header, totalRead, header.size - totalRead)
            if (read <= 0) break
            totalRead += read
        }
        if (totalRead < 12) return null
        if (header[4] != 'f'.code.toByte() ||
            header[5] != 't'.code.toByte() ||
            header[6] != 'y'.code.toByte() ||
            header[7] != 'p'.code.toByte()
        ) {
            return null
        }
        val boxSize = ((header[0].toInt() and 0xFF) shl 24) or
            ((header[1].toInt() and 0xFF) shl 16) or
            ((header[2].toInt() and 0xFF) shl 8) or
            (header[3].toInt() and 0xFF)
        val effectiveLen = if (boxSize in 12..totalRead) boxSize else totalRead
        val brands = buildList {
            add(String(header, 8, 4, Charsets.US_ASCII))
            var offset = 16
            while (offset + 4 <= effectiveLen) {
                add(String(header, offset, 4, Charsets.US_ASCII))
                offset += 4
            }
        }
        val isAvif = brands.any { it == "avif" || it == "avis" }
        val isHeif = brands.any {
            it == "heic" || it == "heix" || it == "hevc" || it == "hevx" || it == "heim" || it == "heis"
        }
        val supported = (isAvif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ||
            (isHeif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        return if (supported) StaticModernDecoder(result.source, options) else null
    }
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
private class StaticModernDecoder(
    private val source: coil.decode.ImageSource,
    private val options: coil.request.Options,
) : coil.decode.Decoder {
    override suspend fun decode(): coil.decode.DecodeResult = source.use { imageSource ->
        val file = imageSource.file().toFile()
        val decoderSource = android.graphics.ImageDecoder.createSource(file)
        var isSampled = false
        val drawable = android.graphics.ImageDecoder.decodeDrawable(decoderSource) { decoder, info, _ ->
            val srcW = info.size.width
            val srcH = info.size.height
            if (srcW > 0 && srcH > 0) {
                val dstW = (options.size.width as? coil.size.Dimension.Pixels)?.px ?: srcW
                val dstH = (options.size.height as? coil.size.Dimension.Pixels)?.px ?: srcH
                var scale = coil.decode.DecodeUtils.computeSizeMultiplier(
                    srcWidth = srcW,
                    srcHeight = srcH,
                    dstWidth = dstW,
                    dstHeight = dstH,
                    scale = options.scale,
                )
                if (options.allowInexactSize) {
                    scale = scale.coerceAtMost(1.0)
                }
                val maxDim = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 8192.0 else 4096.0
                if (srcW * scale > maxDim) {
                    scale = minOf(scale, maxDim / srcW)
                }
                if (srcH * scale > maxDim) {
                    scale = minOf(scale, maxDim / srcH)
                }
                val estPixels = (srcW * scale) * (srcH * scale)
                if (estPixels > 16_000_000.0) {
                    scale *= sqrt(16_000_000.0 / estPixels)
                }
                val targetW = (srcW * scale).roundToInt().coerceAtLeast(1)
                val targetH = (srcH * scale).roundToInt().coerceAtLeast(1)
                isSampled = targetW < srcW || targetH < srcH
                if (targetW != srcW || targetH != srcH) {
                    decoder.setTargetSize(targetW, targetH)
                }
            }
            val useHardware = options.config == android.graphics.Bitmap.Config.HARDWARE
            decoder.allocator = if (useHardware) {
                android.graphics.ImageDecoder.ALLOCATOR_DEFAULT
            } else {
                android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
            decoder.memorySizePolicy = if (options.allowRgb565) {
                android.graphics.ImageDecoder.MEMORY_POLICY_LOW_RAM
            } else {
                android.graphics.ImageDecoder.MEMORY_POLICY_DEFAULT
            }
            options.colorSpace?.let { decoder.setTargetColorSpace(it) }
            decoder.isUnpremultipliedRequired = !options.premultipliedAlpha
        }
        coil.decode.DecodeResult(drawable = drawable, isSampled = isSampled)
    }
}

