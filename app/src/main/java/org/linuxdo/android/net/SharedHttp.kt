package org.linuxdo.android.net

import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import org.linuxdo.android.Config
import org.linuxdo.android.data.SessionStore
import org.linuxdo.android.net.anycast.AnycastDns
import org.linuxdo.android.net.anycast.AnycastPool

private val ZONE_ORIGIN_SUSPECT_CODES = setOf(409, 521, 522, 523, 525, 526, 530)

/**
 * 全应用共用的 HTTP 客户端。
 *
 * 图片(Coil)和 JSON 请求必须走同一个客户端:cf_clearance 与 UA 绑定,
 * 图片请求若用了 Coil 默认客户端(不同 UA、没有 Cookie),会被 Cloudflare 直接拦掉,
 * 结果就是列表里头像全空。
 *
 * @param store     会话 Cookie 存储
 * @param userAgent 全局统一 UA
 * @param dns          可选的自定义 DNS 实现（注入 DoH 时传入 AdaptiveDohDns 实例；null 表示使用系统默认 DNS）
 * @param dohTransport 可选的原生 DoH + ECH TLS 传输层（注入后替换底层 Socket 与 TLS 握手）
 * @param anycastPool  可选的内置 Anycast IP 池；DoH 开关关闭时用它接管目标域名解析（零 DNS）
 */
fun buildSharedHttpClient(
    store: SessionStore,
    userAgent: String,
    dns: Dns? = null,
    dohTransport: DohTransport? = null,
    failoverCoordinator: DohFailoverCoordinator? = null,
    anycastPool: AnycastPool? = null,
    routeMode: NetworkRouteMode = NetworkRouteMode.DIRECT,
): OkHttpClient {
    val dispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 24
    }
    val connectionPool = ConnectionPool(24, 5, TimeUnit.MINUTES)
    val builder = OkHttpClient.Builder()
        .dispatcher(dispatcher)
        .connectionPool(connectionPool)
        .connectTimeout(Config.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        // 读超时保持较长:Coil 的图片请求复用同一个客户端,大图需要时间读完。
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)

    if (failoverCoordinator != null) {
        // 应用级故障上报与幂等单次重试拦截器（置于最外层，感知 DNS/连接/TLS 全阶段）
        builder.addInterceptor(DohFailoverInterceptor(failoverCoordinator))
    }

    if (dohTransport != null) {
        // 原生 ECH + TLS 传输配置：注入 DNS、SocketFactory、SSLSocketFactory (Rustls ECH)
        dohTransport.configure(builder)
        // 智能双轨与直连优先：
        // 当 DoH 开关关闭，或者智能调度仲裁为 DIRECT 模式时，由内置 Anycast IP 池接管目标域名解析（零额外 DNS 往返）；
        // 仲裁为 DOH 模式时，优先走 DohTransport 动态解析，全部社区 DoH 异常时自动回退 AnycastPool（配合纯 IP 公共 DoH 拿 ECH）。
        val shouldUseDirect = !store.isDohEnabled() || routeMode == NetworkRouteMode.DIRECT
        if (anycastPool != null) {
            val anycastFallbackDns = AnycastDns(
                pool = anycastPool,
                fallback = if (shouldUseDirect) dohTransport.dns else Dns.SYSTEM,
            )
            if (shouldUseDirect) {
                builder.dns(anycastFallbackDns)
            } else {
                builder.dns(object : Dns {
                    override fun lookup(hostname: String): List<java.net.InetAddress> = try {
                        dohTransport.dns.lookup(hostname)
                    } catch (dohError: Exception) {
                        val host = hostname.trimEnd('.').lowercase()
                        val isSiteHost = host == Config.HOST || host.endsWith(".${Config.HOST}") ||
                            host == "ldstatic.com" || host.endsWith(".ldstatic.com")
                        if (!isSiteHost) throw dohError
                        runCatching { anycastFallbackDns.lookup(hostname) }
                            .onSuccess { ips ->
                                NetDiagnostics.logThrottled(
                                    key = "diag:doh_anycast_fallback:$host",
                                    windowMs = 30_000L,
                                    message = "网络链路: DoH 动态解析异常(${dohError.javaClass.simpleName}: ${dohError.message?.take(60)})，已回退 Anycast 节点池兜底($host -> ${ips.size} IP)",
                                )
                            }
                            .getOrElse { throw dohError }
                    }
                })
            }
            builder.addNetworkInterceptor { chain ->
                val request = chain.request()
                val response = chain.proceed(request)
                val host = request.url.host.lowercase()
                if ((host == Config.HOST || host.endsWith(".${Config.HOST}") ||
                        host == "ldstatic.com" || host.endsWith(".ldstatic.com")) &&
                    response.code in ZONE_ORIGIN_SUSPECT_CODES
                ) {
                    anycastPool.checkWinnerOriginAsync()
                }
                response
            }
        }
    } else if (dns != null) {
        builder.dns(dns)
    }

    return builder
        .addInterceptor(StaticCdnRewriteInterceptor())
        .addInterceptor { chain ->
            val request = chain.request()
            val session = request.tag(ActiveSessionRequest::class.java)
                ?: ActiveSessionRequest(store.sessionGeneration)
            chain.proceed(request.newBuilder().tag(ActiveSessionRequest::class.java, session).build())
        }
        .addInterceptor { chain -> SiteImageGateInterceptor.intercept(chain, store) }
        .addNetworkInterceptor(
            SessionHeaderInterceptor(
                store,
                userAgent,
                transportLabelProvider = {
                    when {
                        dohTransport != null -> when {
                            !store.isDohEnabled() -> "Anycast直连"
                            routeMode == NetworkRouteMode.DIRECT ->
                                if (anycastPool?.isUsingDohAlignedWinner() == true) "DoH对齐直连" else "Anycast直连"
                            else -> "DoH解析"
                        }
                        dns != null -> "DoH-DNS"
                        else -> "系统网络"
                    }
                },
            ),
        )
        .build()
}

/**
 * 显式附件/媒体下载专用活跃客户端：继承当前主通道，延长单次读取与总超时并开启连接重试。
 * 仅用于 GET/HEAD 下载，不影响全局 API 客户端及任何写操作。
 */
internal fun buildActiveMediaDownloadClient(base: OkHttpClient): OkHttpClient =
    base.newBuilder()
        .retryOnConnectionFailure(true)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

/**
 * 显式附件/媒体下载专用系统通道客户端：当原生 Rust DoH/Anycast 通道在读取 CDN 大响应体中途断流时，
 * 用全新 [OkHttpClient.Builder] 切换到平台默认 Socket/TLS、系统 DNS、系统代理与独立连接池重试，
 * 保留同源会话/Cookie 拦截器语义并剔除原生 DoH 与 failover 拦截器。
 */
internal fun buildSystemMediaDownloadClient(base: OkHttpClient): OkHttpClient =
    OkHttpClient.Builder()
        .dns(Dns.SYSTEM)
        .connectionPool(ConnectionPool(4, 1, TimeUnit.MINUTES))
        .cookieJar(base.cookieJar)
        .authenticator(base.authenticator)
        .proxyAuthenticator(base.proxyAuthenticator)
        .followRedirects(base.followRedirects)
        .followSslRedirects(base.followSslRedirects)
        .connectTimeout(Config.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .apply {
            base.interceptors
                .filterNot { it is DohNoReplayInterceptor || it is DohFailoverInterceptor }
                .forEach { addInterceptor(it) }
            base.networkInterceptors.forEach { addNetworkInterceptor(it) }
        }
        .build()

/**
 * 结合设置开关以及是否开启 VPN/代理综合判断，解析出当前应走哪个 HTTP 客户端。
 *
 * 判定矩阵：
 * 1. 优先复用 [AppContainer] 的当前活跃客户端（若实例存在）；
 *    - 进程存活时，协调器已持续监听 VPN 状态、用户开关与代次自动故障转移，享有活跃连接池和 ECH 会话复用；
 * 2. 兜底与静态独立唤醒路径：
 *    - 用户开关未开启 DoH (`!sessionStore.isDohEnabled()`) -> 走普通系统网络；
 *    - 检测到 VPN 或系统代理开启 (`networkMonitor.detect().shouldPauseDoh`) -> 自动暂停 DoH，走系统代理网络；
 *    - 开启 DoH 且处于无代理直连网络 -> 必须走原生 DoH + ECH TLS 传输通道（构建失败则降级纯 DNS）。
 */
fun resolveActiveHttpClient(
    context: Context,
    sessionStore: SessionStore,
): OkHttpClient {
    val app = context.applicationContext as? org.linuxdo.android.App
    val container = app?.container
    if (container != null) {
        return container.httpClient
    }

    val userAgent = org.linuxdo.android.AppContainer.resolveUserAgent(context, sessionStore)
    val isDohSwitchOn = sessionStore.isDohEnabled()
    val forceOverProxy = sessionStore.isDohForceOverProxyEnabled()
    val networkMonitor = NetworkStateMonitor(context)
    val yieldToSystem = networkMonitor.detect().shouldYieldToSystem(forceOverProxy)

    // 综合判断：设置开启且未让渡系统网络时才走 DoH + ECH；满足 VPN 绕过条件时绑定物理网络句柄
    val shouldUseDoh = isDohSwitchOn && !yieldToSystem
    val bypassNetwork = if (shouldUseDoh) networkMonitor.activePhysicalNetwork(forceOverProxy) else null

    val transport = if (shouldUseDoh) {
        buildActiveDohTransport(sessionStore, bypassNetwork)
    } else {
        null
    }

    val dns = if (shouldUseDoh && transport == null) {
        buildDohDns(sessionStore, bypassNetwork)
    } else {
        null
    }

    return buildSharedHttpClient(
        store = sessionStore,
        userAgent = userAgent,
        dns = dns,
        dohTransport = transport,
    )
}

/**
 * 构建仅用于 DoH 探测与 Bootstrap 连接的底层客户端。
 *
 * 此客户端：
 * - 不注入 DoH（避免递归依赖）
 * - 不注入 Cookie/UA（减少指纹）
 * - 超时参数与探测需求匹配（连接 5s，读 5s）
 * - 当开启 VPN 物理网络绕过时，绑定到底层物理网卡并禁止系统代理
 *
 * 由 [AppContainer] 在初始化 DoH 时传入 [AdaptiveDohDns] 使用。
 */
internal fun networkBoundDns(network: android.net.Network): Dns = object : Dns {
    override fun lookup(hostname: String): List<java.net.InetAddress> =
        network.getAllByName(hostname).toList().ifEmpty {
            throw java.net.UnknownHostException(hostname)
        }
}

fun buildBootstrapClient(bypassNetwork: android.net.Network? = null): OkHttpClient =
    OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .apply {
            if (bypassNetwork != null) {
                socketFactory(bypassNetwork.socketFactory)
                proxy(java.net.Proxy.NO_PROXY)
                dns(networkBoundDns(bypassNetwork))
            }
        }
        .build()

/** 给站内请求统一注入固定 UA 与会话 Cookie。 */
private class SessionHeaderInterceptor(
    private val store: SessionStore,
    private val userAgent: String,
    private val transportLabelProvider: () -> String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response = try {
        interceptSession(chain)
    } catch (error: org.linuxdo.android.data.EncryptedStorageUnavailableException) {
        throw IOException(error.message, error)
    }

    private fun interceptSession(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val isExplicitImage = SiteImageGateInterceptor.isExplicitRequest(original)
        SiteImageGateInterceptor.awaitSendSlot(chain, original, store)
        val host = original.url.host
        val isLinuxDoHost = host == Config.HOST || host.endsWith(".${Config.HOST}")
        val isChallengePlatformHost = host == CHALLENGES_HOST || host.endsWith(".$CHALLENGES_HOST")
        if ((!isLinuxDoHost && !isChallengePlatformHost) || !original.url.isHttps) {
            val cleanBuilder = original.newBuilder()
                .removeHeader("Cookie")
                .removeHeader("X-CSRF-Token")
                .removeHeader(SiteImageGateInterceptor.EXPLICIT_IMAGE_HEADER)
            if (original.url.isHttps && isCdnHost(host)) {
                val activeUa = runCatching { store.userAgentOrNull() }.getOrNull() ?: userAgent
                cleanBuilder.header("User-Agent", activeUa)
                if (original.header("Referer") == null) {
                    cleanBuilder.header("Referer", "${Config.BASE_URL}/")
                }
            }
            return chain.proceed(cleanBuilder.build())
        }

        val generation = original.tag(ActiveSessionRequest::class.java)?.generation
            ?: store.sessionGeneration
        val sendCookies = original.tag(ActiveSessionRequest::class.java)?.sendCookies != false
        fun checkSession() {
            if (generation != store.sessionGeneration || store.sessionChanging || store.isSessionRecoveryPending()) {
                throw IOException("会话已切换，请重新操作")
            }
        }
        checkSession()

        var requestUserAgent = store.userAgentOrNull() ?: userAgent
        val builder = original.newBuilder()
            .removeHeader(SiteImageGateInterceptor.EXPLICIT_IMAGE_HEADER)
        val siteReferer = when (host) {
            "credit.linux.do" -> "https://credit.linux.do/home"
            "cdk.linux.do" -> "https://cdk.linux.do/dashboard"
            else -> null
        }
        val isGetOrHead = original.method.equals("GET", ignoreCase = true) ||
            original.method.equals("HEAD", ignoreCase = true)
        if (siteReferer != null) {
            if (isGetOrHead) {
                builder.removeHeader("Origin")
            } else if (original.header("Origin") == null) {
                builder.header("Origin", "https://$host")
            }
            if (original.header("Referer") == null) {
                builder.header("Referer", siteReferer)
            }
        } else if (isLinuxDoHost) {
            if (isGetOrHead) {
                builder.removeHeader("Origin")
            }
            if (original.header("Referer") == null) {
                builder.header("Referer", "${Config.BASE_URL}/")
            }
        }
        val encodedPath = original.url.encodedPath
        val isCdnAsset = isCdnHost(host)
        val isPublicStaticIcon = !isCdnAsset && isPublicStaticIconUrl(original.url)
        val isCookielessAsset = !sendCookies || isCdnAsset
        var rawWebCookieHeader = ""
        var cookieHeader = if (isCookielessAsset) {
            ""
        } else if (isPublicStaticIcon) {
            // 对齐 fluxdo：公开静态头像/表情仅只读携带 cf_clearance 等过盾与匿名 Cookie，
            // 剥离 _t / _forum_session 登录凭据，既避免消耗源站容器的登录用户限流配额，
            // 又避免并发加载图标时阻塞主线程或触发持久化写入。
            checkSession()
            val manager = runCatching { CookieManager.getInstance() }.getOrNull()
            rawWebCookieHeader = manager?.getCookie(original.url.toString()).orEmpty()
            val webCookies = SessionStore.parseCookieHeader(rawWebCookieHeader).toMutableMap()
            val clearanceName = Config.CF_CLEARANCE_COOKIE
            val rawClearances = rawWebCookieHeader.split(';')
                .map { it.trim() }
                .filter { it.substringBefore('=').trim().equals(clearanceName, ignoreCase = true) }
                .map { it.substringAfter('=').trim() }
                .filter { it.isNotBlank() }
                .distinct()
            if (host == Config.HOST && rawClearances.size > 1) {
                val bestRaw = rawClearances.lastOrNull { !store.isClearanceChallenged(it) }
                if (bestRaw != null) {
                    webCookies[clearanceName] = bestRaw
                } else {
                    webCookies.remove(clearanceName)
                }
            } else if (host == Config.HOST && rawClearances.size == 1 && store.isClearanceChallenged(rawClearances.single())) {
                webCookies.remove(clearanceName)
            }
            val publicCookies = webCookies.filterKeys { key ->
                !key.equals(Config.SESSION_COOKIE, ignoreCase = true) &&
                    !key.equals("_forum_session", ignoreCase = true)
            }
            SessionStore.toCookieHeader(publicCookies)
        } else {
            runBlocking(Dispatchers.Main) {
                checkSession()
                requestUserAgent = store.userAgentOrNull() ?: userAgent
                rawWebCookieHeader = CookieManager.getInstance().getCookie(original.url.toString()).orEmpty()
                if (host == Config.HOST) SessionStore.toCookieHeader(store.syncFromWebView())
                else SessionStore.filterSubsiteCookies(host, rawWebCookieHeader)
            }
        }
        val currentUserAgent = store.userAgentOrNull() ?: userAgent
        if (currentUserAgent != requestUserAgent) {
            // 标识切换不能把上一身份的安全凭据和新 UA 组合发送；登录 Cookie 仍保留。
            requestUserAgent = currentUserAgent
            cookieHeader = SessionStore.toCookieHeader(
                SessionStore.parseCookieHeader(cookieHeader).filterKeys { !isCloudflareCookie(it) },
            )
        }
        builder.header("User-Agent", requestUserAgent)
        val sentClearance = SessionStore.parseCookieHeader(cookieHeader)[Config.CF_CLEARANCE_COOKIE]
        original.tag(ActiveSessionRequest::class.java)?.sentClearanceFp = NetDiagnostics.fingerprint(sentClearance)
        original.tag(ActiveSessionRequest::class.java)?.sentSessionTokenHash =
            SessionStore.authTokenHash(SessionStore.parseCookieHeader(cookieHeader)[Config.SESSION_COOKIE])
        builder.removeHeader("Cookie")
        if (isPublicStaticIcon || isCookielessAsset) {
            builder.removeHeader("X-CSRF-Token")
        }
        if (cookieHeader.isNotBlank()) {
            builder.header("Cookie", cookieHeader)
        }
        val outgoing = builder.build()
        SiteImageGateInterceptor.checkRecovery(
            outgoing.url,
            store,
            isSignature = outgoing.tag(SiteImageGateInterceptor.SignatureRequest::class.java) != null,
            isExplicitDownload = isExplicitImage,
        )
        if ((original.tag(org.linuxdo.android.push.PushSessionProvider::class.java)
                ?.backgroundRequestDelayMs() ?: 0L) > 0L) {
            throw IOException("后台通知请求暂缓，等待验证或限流结束")
        }
        ZoneRequestLedger.record(outgoing.url)
        val response = chain.proceed(outgoing)
        val isDisposableBeacon = encodedPath == Transport.BEACON_PV_PATH ||
            outgoing.tag(ActiveSessionRequest::class.java)?.isDisposableBeacon == true
        // 主站任何 429 / CF 挑战都记录为风险信号（网络拦截器能看到子站授权重定向经过主站的每一跳），但可丢弃信标例外。
        if (!isDisposableBeacon && host == Config.HOST && (response.code == 429 || (response.code in setOf(403, 503) &&
                response.header("cf-mitigated")?.contains("challenge", ignoreCase = true) == true))) {
            org.linuxdo.android.data.TopicRepository.noteMainSiteChallengeSignal()
            if (ZoneRequestLedger.shouldLogSnapshot()) {
                NetDiagnostics.log(
                    "主站 HTTP ${response.code} 挑战 $encodedPath | linux.do 区域请求（App 内，含重定向每一跳，不含内置浏览器）" +
                        "近10秒 ${ZoneRequestLedger.summary(10_000L)}；近30秒 ${ZoneRequestLedger.summary(30_000L)}",
                )
            }
            if (encodedPath == "/session/sso_provider") {
                // 子站授权跳到主站 SSO 被挑战：说明主站已进入风控，后台自动请求先整体退让，避免紧接着撞主站 429。
                org.linuxdo.android.data.ApiQuotaPool.onServerRateLimited(60_000L, cfChallenge = true)
                NetDiagnostics.log("子站授权经主站 /session/sso_provider 被挑战(HTTP ${response.code})，后台请求退让 60s，30 分钟内不再自动授权子站")
            }
        }
        val responseMatchesUserAgent = runCatching {
            requestUserAgent == (store.userAgentOrNull() ?: userAgent)
        }.getOrDefault(false)
        if (
            responseMatchesUserAgent &&
            !sentClearance.isNullOrBlank() &&
            shouldInvalidateClearance(outgoing, response.code, response.header("cf-mitigated"))
        ) {
            store.noteClearanceChallenged(
                sentClearance, host = host,
                source = "${original.method} ${original.url.encodedPath} -> ${response.code}",
            )
        }
        if (shouldTraceCfFlow(encodedPath, response.code)) {
            val webClearance = SessionStore.parseCookieHeader(rawWebCookieHeader)[Config.CF_CLEARANCE_COOKIE]
            val bodyFeatures = if (response.code >= 400) {
                runCatching { NetDiagnostics.bodyFeatures(response.peekBody(8_192L).string()) }.getOrDefault("读取失败")
            } else {
                "-"
            }
            val transportLabel = transportLabelProvider()
            Log.i(
                CF_TRACE_TAG,
                "HTTP ${original.method} $encodedPath -> ${response.code}" +
                    " sentCf=${NetDiagnostics.fingerprint(sentClearance)}" +
                    " purpose=${clearanceRequestPurpose(outgoing)}" +
                    " candidateFp=${outgoing.tag(ActiveSessionRequest::class.java)?.sentClearanceFp ?: "-"}" +
                    " webCf=${NetDiagnostics.fingerprint(webClearance)}" +
                    " mitigated=${response.header("cf-mitigated") ?: "-"}" +
                    " ray=${response.header("cf-ray") ?: "-"}" +
                    " body=$bodyFeatures route=$transportLabel",
            )
        }
        runCatching { NetDiagnostics.traceOkHttp(chain, outgoing, response, cookieHeader, rawWebCookieHeader, transportLabelProvider()) }
        if (isPublicStaticIcon || isCookielessAsset) {
            return response
        }
        try {
            // 每次重定向都在进入下一跳前落 Cookie；普通 API 和 OAuth 共用此入口。
            runBlocking(Dispatchers.Main) {
                checkSession()
                val responseCookies = Cookie.parseAll(original.url, response.headers)
                val sameUserAgent = requestUserAgent == (store.userAgentOrNull() ?: userAgent)
                if (!sameUserAgent && responseCookies.any { isCloudflareCookie(it.name) }) {
                    NetDiagnostics.log("忽略浏览器标识切换前的响应安全 Cookie，保留登录凭据更新")
                }
                val isSessionDeletionProbe = original.tag(ActiveSessionRequest::class.java)?.isSessionDeletionProbe == true
                val isExplicitLogoutPath = encodedPath == "/session" ||
                    encodedPath.startsWith("/session/logout") ||
                    encodedPath.startsWith("/logout")
                val isCfChallenge = response.header("cf-mitigated")?.contains("challenge", ignoreCase = true) == true
                val deferAuthDeletion = !isSessionDeletionProbe && !isExplicitLogoutPath &&
                    (response.code in 200..399 || response.code == 429 || isCfChallenge)
                store.applyResponseCookies(
                    if (sameUserAgent) responseCookies else responseCookies.filterNot { isCloudflareCookie(it.name) },
                    requestUrl = original.url.toString(),
                    requestGeneration = generation,
                    sentCookies = SessionStore.parseCookieHeader(cookieHeader),
                    source = "OkHttp HTTP ${response.code}",
                    deferAuthTokenDeletion = deferAuthDeletion,
                )
            }
            return response
        } catch (error: Exception) {
            response.close()
            throw error
        }
    }

    private fun isCloudflareCookie(name: String): Boolean =
        name.equals(Config.CF_CLEARANCE_COOKIE, ignoreCase = true) ||
            name.startsWith("__cf", ignoreCase = true) || name.startsWith("_cf", ignoreCase = true)

    private fun shouldTraceCfFlow(path: String, status: Int): Boolean =
        status in setOf(401, 403, 429) ||
            path == "/session/csrf" ||
            path == "/session/csrf.json" ||
            path == "/session.json" ||
            path.startsWith("/session/email-login/") ||
            path == "/u/email-login.json" ||
            path == "/captcha/hcaptcha/create.json" ||
            path == "/hcaptcha/create.json"

    private companion object {
        const val CF_TRACE_TAG = "CF-TRACE"
        const val CHALLENGES_HOST = "challenges.cloudflare.com"
    }
}

/**
 * 传输层静态资源 CDN 兜底改写拦截器：
 * 将发往 `https://linux.do` 的头像/表情/内置图/S3 默认上传静态 GET/HEAD 请求强制分流至站点 CDN 域名，
 * 避免历史缓存链接或遗漏调用点继续消耗主站源站限流配额；仅 `/uploads/default/` 在 CDN 403/404 时安全回退源站。
 */
private class StaticCdnRewriteInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if ((request.method != "GET" && request.method != "HEAD") || !request.url.isHttps) {
            return chain.proceed(request)
        }
        val url = request.url
        val encodedPath = url.encodedPath
        val cdnBase = (Config.cdnUrl ?: Config.DEFAULT_CDN_URL).toHttpUrlOrNull()
        if (cdnBase != null &&
            url.host.equals(cdnBase.host, ignoreCase = true) &&
            encodedPath.startsWith("/uploads/default/")
        ) {
            val response = chain.proceed(request)
            if (response.code in setOf(403, 404)) {
                response.close()
                val originUrl = url.newBuilder()
                    .scheme("https")
                    .host(Config.HOST)
                    .port(443)
                    .build()
                return chain.proceed(request.newBuilder().url(originUrl).build())
            }
            return response
        }
        if (request.tag(SiteImageGateInterceptor.ExplicitDownloadRequest::class.java) != null) {
            return chain.proceed(request)
        }
        if (!url.host.equals(Config.HOST, ignoreCase = true)) {
            return chain.proceed(request)
        }
        if (!Config.isStaticCdnPath(encodedPath)) {
            return chain.proceed(request)
        }
        cdnBase ?: return chain.proceed(request)
        if (cdnBase.host.equals(url.host, ignoreCase = true)) {
            return chain.proceed(request)
        }
        val rewrittenUrl = url.newBuilder()
            .scheme(cdnBase.scheme)
            .host(cdnBase.host)
            .port(cdnBase.port)
            .build()
        val rewrittenRequest = request.newBuilder().url(rewrittenUrl).build()
        val response = chain.proceed(rewrittenRequest)
        if (encodedPath.startsWith("/uploads/default/") && response.code in setOf(403, 404)) {
            response.close()
            return chain.proceed(request)
        }
        return response
    }
}

data class ActiveSessionRequest(
    val generation: Long,
    @Volatile var sentClearanceFp: String = "-",
    val sendCookies: Boolean = true,
    @Volatile var sentSessionTokenHash: String? = null,
    val isClearanceProbe: Boolean = false,
    val isDisposableBeacon: Boolean = false,
    val isSessionDeletionProbe: Boolean = false,
)

internal fun isCdnHost(host: String): Boolean {
    val h = host.trimEnd('.').lowercase()
    if (h == Config.HOST) return false
    val configuredCdnHost = Config.cdnUrl?.toHttpUrlOrNull()?.host?.lowercase()
    val configuredS3CdnHost = Config.s3CdnUrl?.toHttpUrlOrNull()?.host?.lowercase()
    val configuredS3BaseHost = Config.s3BaseUrl?.let {
        (if (it.startsWith("//")) "https:$it" else it).toHttpUrlOrNull()?.host?.lowercase()
    }
    return h == configuredCdnHost ||
        h == configuredS3CdnHost ||
        h == configuredS3BaseHost ||
        h.startsWith("cdn.") ||
        h.startsWith("cdn3.") ||
        h.contains(".s3.") ||
        h == "ldstatic.com" ||
        h.endsWith(".ldstatic.com")
}

internal fun isPublicStaticIconUrl(url: okhttp3.HttpUrl): Boolean =
    (url.host == Config.HOST || url.host.endsWith(".${Config.HOST}")) && (
        url.encodedPath.startsWith("/user_avatar/") ||
            url.encodedPath.startsWith("/letter_avatar") ||
            url.encodedPath.startsWith("/images/emoji/") ||
            url.encodedPath.startsWith("/svg-sprite/")
        )

/**
 * 公开图片、验证探针以及带独立路径级 WAF 规则的接口（附件 `/uploads/` 前缀、显式下载、子站 OAuth `/session/sso_provider`、
 * 以及可丢弃浏览信标 `/srv/pv`）的单次 403/503 挑战不等同于主站 API 凭据失效，绝不能据此拉黑健康的 `cf_clearance`。
 * 429 + cf-mitigated=challenge 是 WAF 速率规则，凭据本身仍有效，拉黑它只会让后续请求 0 份凭据裸奔撞盾，
 * 因此只有主站普通 API 的 403 / 503 交互挑战才判废。
 */
internal fun shouldInvalidateClearance(request: okhttp3.Request, status: Int, cfMitigated: String?): Boolean =
    request.url.isHttps && request.url.host == Config.HOST &&
        !isPublicStaticIconUrl(request.url) &&
        request.tag(SiteImageGateInterceptor.SignatureRequest::class.java) == null &&
        request.tag(SiteImageGateInterceptor.ExplicitDownloadRequest::class.java) == null &&
        !request.url.encodedPath.startsWith("/uploads/") &&
        request.url.encodedPath != "/session/sso_provider" &&
        request.url.encodedPath != Transport.BEACON_PV_PATH &&
        request.tag(ActiveSessionRequest::class.java)?.isClearanceProbe != true &&
        request.tag(ActiveSessionRequest::class.java)?.isDisposableBeacon != true &&
        status in setOf(403, 503) && cfMitigated?.contains("challenge", ignoreCase = true) == true

private fun clearanceRequestPurpose(request: okhttp3.Request): String = when {
    request.tag(ActiveSessionRequest::class.java)?.isClearanceProbe == true -> "验证探针"
    request.url.encodedPath == Transport.BEACON_PV_PATH ||
        request.tag(ActiveSessionRequest::class.java)?.isDisposableBeacon == true -> "浏览信标"
    request.tag(SiteImageGateInterceptor.ExplicitDownloadRequest::class.java) != null -> "显式下载"
    isCdnHost(request.url.host) -> "CDN资源"
    request.url.encodedPath.startsWith("/uploads/") -> "附件资源"
    request.url.encodedPath == "/session/sso_provider" -> "SSO授权"
    request.tag(SiteImageGateInterceptor.SignatureRequest::class.java) != null -> "签名图片"
    isPublicStaticIconUrl(request.url) -> "公开图片"
    else -> "普通API"
}

/** 供 Rust 进程内图片拉取返回的 HTTP 状态异常。 */
internal class RustImageHttpException(val statusCode: Int, message: String) : IOException(message)

/** 专供无 Cookie 静态 CDN 资源在 Rust 通道失败后的系统 TLS 兜底客户端（平台 Socket/DNS + 自动连接重试）。 */
internal fun buildCookielessSystemImageClient(): OkHttpClient =
    OkHttpClient.Builder()
        .dns(Dns.SYSTEM)
        .cookieJar(CookieJar.NO_COOKIES)
        .connectionPool(ConnectionPool(4, 1, TimeUnit.MINUTES))
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(Config.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

/** 解析站内图片/附件请求应携带的 Cookie；独立 CDN 域恒返回空字符串以避开锁争用。 */
internal suspend fun resolveSiteImageCookieHeader(
    url: HttpUrl,
    store: SessionStore,
    isPublicStaticIcon: Boolean,
): String {
    val host = url.host
    if (!url.isHttps || isCdnHost(host)) return ""
    val isLinuxDoHost = host == Config.HOST || host.endsWith(".${Config.HOST}")
    if (!isLinuxDoHost) return ""
    if (isPublicStaticIcon) {
        val manager = runCatching { CookieManager.getInstance() }.getOrNull()
        val rawWebCookieHeader = manager?.getCookie(url.toString()).orEmpty()
        val webCookies = SessionStore.parseCookieHeader(rawWebCookieHeader).toMutableMap()
        val clearanceName = Config.CF_CLEARANCE_COOKIE
        val rawClearances = rawWebCookieHeader.split(';')
            .map { it.trim() }
            .filter { it.substringBefore('=').trim().equals(clearanceName, ignoreCase = true) }
            .map { it.substringAfter('=').trim() }
            .filter { it.isNotBlank() }
            .distinct()
        if (host == Config.HOST && rawClearances.size > 1) {
            val bestRaw = rawClearances.lastOrNull { !store.isClearanceChallenged(it) }
            if (bestRaw != null) webCookies[clearanceName] = bestRaw else webCookies.remove(clearanceName)
        } else if (host == Config.HOST && rawClearances.size == 1 && store.isClearanceChallenged(rawClearances.single())) {
            webCookies.remove(clearanceName)
        }
        val publicCookies = webCookies.filterKeys { key ->
            !key.equals(Config.SESSION_COOKIE, ignoreCase = true) &&
                !key.equals("_forum_session", ignoreCase = true)
        }
        return SessionStore.toCookieHeader(publicCookies)
    }
    return withContext(Dispatchers.Main) {
        val rawWebCookieHeader = runCatching { CookieManager.getInstance().getCookie(url.toString()).orEmpty() }.getOrDefault("")
        if (host == Config.HOST) SessionStore.toCookieHeader(store.syncFromWebView())
        else SessionStore.filterSubsiteCookies(host, rawWebCookieHeader)
    }
}

/**
 * 图片失败是否值得稍后自动重试：门禁拒绝、网络抖动、429/408/5xx。
 * 404、403（受保护附件 / 盾拦截）、解码失败等确定性错误返回 false，交给调用方降级或占位，不去反复撞墙。
 */
fun isTransientImageError(error: Throwable?): Boolean = when (error) {
    is RustImageHttpException -> error.statusCode.let { it == 408 || it == 429 || it >= 500 }
    is coil.network.HttpException -> error.response.code.let { it == 408 || it == 429 || it >= 500 }
    is IOException -> true
    else -> false
}

/**
 * 等到下一次图片重试的时机：先等图片门禁冷却结束，再叠加指数退避与随机抖动，
 * 避免一屏失败的图在同一刻集体重发，重新把 Cloudflare 计数打满。
 */
suspend fun awaitImageRetrySlot(attempt: Int) {
    SiteImageGateInterceptor.awaitClearanceRecovery()
    val backoffMs = 2_000L shl attempt.coerceIn(0, 3)
    val jitterMs = kotlin.random.Random.nextLong(400L, 1_800L)
    kotlinx.coroutines.delay(maxOf(SiteImageGateInterceptor.cooldownRemainingMs(), backoffMs) + jitterMs)
    while (true) {
        SiteImageGateInterceptor.awaitClearanceRecovery()
        val remaining = SiteImageGateInterceptor.cooldownRemainingMs()
        if (remaining <= 0L) return
        kotlinx.coroutines.delay(minOf(remaining, 1_000L))
    }
}

/** 每张图自动重试的上限，超过后停在占位，等用户手动重载或重新进入页面。 */
const val IMAGE_AUTO_RETRY_LIMIT = 2

/** 图片调度跨网络代次共享，连接池、拦截器与 TLS 配置仍来自当前业务客户端。 */
internal class SiteImageHttpClientFactory {
    private val dispatcher = Dispatcher().apply {
        maxRequests = 32
        maxRequestsPerHost = 8
    }
    private var baseClient: OkHttpClient? = null
    private var imageClient: OkHttpClient? = null

    @Synchronized
    fun clientFor(base: OkHttpClient): OkHttpClient {
        if (baseClient !== base) {
            imageClient = base.newBuilder().dispatcher(dispatcher).build()
            baseClient = base
        }
        return checkNotNull(imageClient)
    }
}

/** 头像与正文图片仅在限流后的恢复窗口共用发送预算；未获准或已取消的等待不消耗令牌。 */
internal class SiteImageRequestPacer(
    private val windowMs: Long = 3_000L,
    private val maxRequests: Int = 6,
    private val minSpacingMs: Long = 120L,
) {
    private val sentAt = java.util.ArrayDeque<Long>()
    private var recoveryUntil = 0L

    init {
        require(windowMs > 0L && maxRequests > 0 && minSpacingMs >= 0L)
    }

    @Synchronized
    fun enterRecoveryWindow(untilElapsed: Long) {
        recoveryUntil = maxOf(recoveryUntil, untilElapsed)
    }

    /**
     * 若无需等待，则占用并返回本次预约时间 (>= 0)；否则返回需要等待的毫秒数（以负数表示 `-waitMs`）。
     */
    @Synchronized
    fun tryAcquireOrWaitMs(nowElapsed: Long): Long {
        if (nowElapsed >= recoveryUntil) {
            sentAt.clear()
            return 0L
        }
        while (sentAt.isNotEmpty() && nowElapsed - sentAt.first >= windowMs) sentAt.removeFirst()
        val windowWait = if (sentAt.size >= maxRequests) windowMs - (nowElapsed - sentAt.first) else 0L
        val spacingWait = sentAt.peekLast()?.let { minSpacingMs - (nowElapsed - it) } ?: 0L
        val wait = maxOf(windowWait, spacingWait, 0L)
        if (wait == 0L) {
            val slot = nowElapsed.coerceAtLeast(1L)
            sentAt.addLast(slot)
            return slot
        }
        return -wait
    }

    @Synchronized
    fun refund(reservedAt: Long) {
        if (reservedAt <= 0L) return
        sentAt.remove(reservedAt)
    }
}

/** 支持取消秒跳与高/普通双优先级排队的轻量并发许可池，避免已滑出屏幕取消的图片阻塞后续有效加载。 */
internal class CancelAwarePrioritySemaphore(
    private val maxPermits: Int,
) {
    private val lock = Object()
    private var available = maxPermits
    private var nextSeq = 0L

    private class Waiter(
        val highPriority: Boolean,
        val seq: Long,
    )

    private val waiters = mutableListOf<Waiter>()

    fun tryAcquire(
        timeoutMs: Long,
        highPriority: Boolean,
        isCanceled: () -> Boolean,
    ): Boolean {
        if (isCanceled()) return false
        val deadline = android.os.SystemClock.elapsedRealtime() + timeoutMs
        synchronized(lock) {
            if (available > 0 && waiters.isEmpty()) {
                available--
                return true
            }
            val waiter = Waiter(highPriority, nextSeq++)
            waiters.add(waiter)
            try {
                while (true) {
                    if (isCanceled()) return false
                    if (available > 0) {
                        val best = waiters.minWithOrNull(
                            compareByDescending<Waiter> { it.highPriority }.thenBy { it.seq },
                        )
                        if (best === waiter) {
                            available--
                            return true
                        }
                    }
                    val remaining = deadline - android.os.SystemClock.elapsedRealtime()
                    if (remaining <= 0L) return false
                    lock.wait(minOf(remaining, 80L))
                }
            } finally {
                waiters.remove(waiter)
                if (available > 0 && waiters.isNotEmpty()) {
                    lock.notifyAll()
                }
            }
        }
    }

    fun release() {
        synchronized(lock) {
            available = (available + 1).coerceAtMost(maxPermits)
            if (waiters.isNotEmpty()) {
                lock.notifyAll()
            }
        }
    }
}

/**
 * 站内图片（头像 / 字母头像 / 上传图）的独立计量池。
 *
 * 对齐 fluxdo DioHttpClient 三通道并发隔离：
 * - EMOJI 通道 12 槽（KB 级极小图，RTT 主导）
 * - AVATAR 通道 3 槽（刷长帖时头像与主站 API 共享同一出口的 CF 速率额度，6 槽实测会把正文请求挤进 429 挑战）
 * - MEDIA 通道 4 槽（正文上传大图/附件，独立槽位避免饿死头像）
 * - 限流后的 30 秒恢复窗口内，AVATAR/MEDIA 合计每 3 秒最多 6 次发送、至少间隔 120ms
 * - 独立 CDN 域名（cdn.linux.do / cdn3.linux.do / ldstatic.com 等）直接放行，不消耗主站限流额度
 *
 * 主站 [org.linuxdo.android.data.TopicRepository] 处于 429 冷却时，图片与其自动重试同步暂缓，不单独冲锋。
 */
internal object SiteImageGateInterceptor {
    /** 门禁主动拒绝（排队超时 / 冷却中）。界面据此判定为瞬时失败，冷却后再重试，而不是降级或放弃。 */
    class ThrottledException(message: String) : IOException(message)

    /** 签名地址不一定有图片后缀或固定路径，显式标记后仍须经过图片门禁。 */
    data object SignatureRequest

    /** 在网络切换后的重试中继续使用图片 Dispatcher。 */
    data object PassiveImageRequest

    /** 用户主动点击触发的显式文件/附件下载，不进列表图片门禁排队与冷却。 */
    data object ExplicitDownloadRequest

    /** Coil 查看大图等用户主动触发的图片请求标记头，仅在本地拦截器消费并在发往网络前剥离。 */
    const val EXPLICIT_IMAGE_HEADER = "X-LinuxDo-Explicit-Image"

    fun isExplicitRequest(request: okhttp3.Request): Boolean =
        request.tag(ExplicitDownloadRequest::class.java) != null ||
            request.header(EXPLICIT_IMAGE_HEADER) == "1"

    private const val EMOJI_CONCURRENT = 12
    private const val AVATAR_CONCURRENT = 3
    private const val MEDIA_CONCURRENT = 4
    private const val ACQUIRE_TIMEOUT_MS = 15_000L
    private const val DEFAULT_COOLDOWN_MS = 4_000L
    private const val RECOVERY_WINDOW_MS = 30_000L

    private const val EMOJI_PREFIX = "/images/emoji/"
    private const val SVG_PREFIX = "/svg-sprite/"
    private val avatarPrefixes = listOf("/user_avatar/", "/letter_avatar")
    private const val UPLOADS_PREFIX = "/uploads/"
    private const val IMAGES_PREFIX = "/images/"
    private val mediaExtensions = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif", ".svg", ".ico")

    private val emojiPermits = CancelAwarePrioritySemaphore(EMOJI_CONCURRENT)
    private val avatarPermits = CancelAwarePrioritySemaphore(AVATAR_CONCURRENT)
    private val mediaPermits = CancelAwarePrioritySemaphore(MEDIA_CONCURRENT)
    private val requestPacer = SiteImageRequestPacer()
    @Volatile private var cooldownUntil = 0L
    @Volatile private var recoveryStore: SessionStore? = null

    private enum class ImageCategory {
        NONE, EMOJI, AVATAR, MEDIA
    }

    private fun categorize(url: okhttp3.HttpUrl, isSignature: Boolean = false): ImageCategory {
        val host = url.host.lowercase().trimEnd('.')
        // 已分流至独立 CDN 域名的静态资源直接放行，不再占用主站并发和限流窗口
        if (isCdnHost(host)) return ImageCategory.NONE
        val isLinuxDo = host == Config.HOST || host.endsWith(".${Config.HOST}")
        if (!isLinuxDo) return ImageCategory.NONE
        val path = url.encodedPath
        val lowerPath = path.lowercase()
        return when {
            path.startsWith(EMOJI_PREFIX) || path.startsWith(SVG_PREFIX) -> ImageCategory.EMOJI
            avatarPrefixes.any { path.startsWith(it) } -> ImageCategory.AVATAR
            isSignature -> ImageCategory.MEDIA
            path.startsWith(UPLOADS_PREFIX) || path.startsWith(IMAGES_PREFIX) -> ImageCategory.MEDIA
            mediaExtensions.any { lowerPath.endsWith(it) } -> ImageCategory.MEDIA
            else -> ImageCategory.NONE
        }
    }

    fun checkRecovery(
        url: okhttp3.HttpUrl,
        store: SessionStore,
        isSignature: Boolean = false,
        isExplicitDownload: Boolean = false,
    ) {
        if (isExplicitDownload || categorize(url, isSignature) == ImageCategory.NONE) return
        recoveryStore = store
        if (store.isClearanceRecoveryInProgress()) {
            throw ThrottledException("站内图片暂缓，等待安全验证完成")
        }
    }

    suspend fun awaitClearanceRecovery() {
        while (recoveryStore?.isClearanceRecoveryInProgress() == true) {
            kotlinx.coroutines.delay(250L)
        }
    }

    fun intercept(chain: Interceptor.Chain, store: SessionStore): Response {
        val request = chain.request()
        if (isExplicitRequest(request)) return chain.proceed(request)
        val isSignature = request.tag(SignatureRequest::class.java) != null
        val category = categorize(request.url, isSignature)
        if (category == ImageCategory.NONE) return chain.proceed(request)
        checkRecovery(request.url, store, isSignature)
        checkCooldown()
        val semaphore = when (category) {
            ImageCategory.EMOJI -> emojiPermits
            ImageCategory.AVATAR -> avatarPermits
            ImageCategory.MEDIA -> mediaPermits
            ImageCategory.NONE -> avatarPermits
        }
        val highPriority = category == ImageCategory.EMOJI || category == ImageCategory.AVATAR
        if (!semaphore.tryAcquire(ACQUIRE_TIMEOUT_MS, highPriority) { chain.call().isCanceled() }) {
            if (chain.call().isCanceled()) throw IOException("Canceled")
            throw ThrottledException("站内图片排队超时")
        }
        val response = try {
            if (chain.call().isCanceled()) throw IOException("Canceled")
            checkRecovery(request.url, store, isSignature)
            checkCooldown()
            chain.proceed(request)
        } finally {
            // 头部到达即释放：读 body 不占着并发名额
            semaphore.release()
        }
        if (response.code == 429 || (
                response.code in setOf(403, 503) &&
                    response.header("cf-mitigated")?.contains("challenge", ignoreCase = true) == true
                )) enterCooldown(response)
        return response
    }

    /** 网络拦截器逐次准入，重定向与重试也计数；异步图片使用独立 Dispatcher，取消时立刻退还时间窗名额。 */
    fun awaitSendSlot(chain: Interceptor.Chain, request: okhttp3.Request, store: SessionStore) {
        if (isExplicitRequest(request)) return
        val isSignature = request.tag(SignatureRequest::class.java) != null
        val category = categorize(request.url, isSignature)
        if (category != ImageCategory.AVATAR && category != ImageCategory.MEDIA) return
        val generation = request.tag(ActiveSessionRequest::class.java)?.generation ?: store.sessionGeneration
        while (true) {
            if (chain.call().isCanceled()) throw IOException("Canceled")
            if (generation != store.sessionGeneration || store.sessionChanging || store.isSessionRecoveryPending()) {
                throw IOException("会话已切换，请重新加载图片")
            }
            checkRecovery(request.url, store, isSignature)
            checkCooldown()
            val slotOrWait = requestPacer.tryAcquireOrWaitMs(android.os.SystemClock.elapsedRealtime())
            if (slotOrWait >= 0L) {
                if (chain.call().isCanceled()) {
                    requestPacer.refund(slotOrWait)
                    throw IOException("Canceled")
                }
                return
            }
            val waitMs = -slotOrWait
            try {
                Thread.sleep(minOf(waitMs, 100L))
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw java.io.InterruptedIOException("图片节流等待被中断").apply { initCause(interrupted) }
            }
        }
    }

    /** 图片自身冷却与主站真实 429 冷却取较长者（不受子站授权后台静默窗影响）；[retryImageAfterDelay] 的自动重试也据此等待。 */
    fun cooldownRemainingMs(): Long = maxOf(
        (cooldownUntil - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L),
        org.linuxdo.android.data.TopicRepository.mainSiteImageHoldMs(),
    )

    private fun checkCooldown() {
        val remaining = cooldownRemainingMs()
        if (remaining > 0L) {
            requestPacer.enterRecoveryWindow(android.os.SystemClock.elapsedRealtime() + remaining + RECOVERY_WINDOW_MS)
            throw ThrottledException("站内图片限流冷却中，还剩 ${remaining / 1_000L}s")
        }
    }

    internal fun responseCooldownMs(response: Response): Long {
        val cfChallenge = response.header("cf-mitigated")?.contains("challenge", ignoreCase = true) == true
        return HttpHeaderUtils.rateLimitCooldownMs(
            HttpHeaderUtils.parseRetryAfter(response.header("Retry-After")),
            if (cfChallenge) DEFAULT_COOLDOWN_MS * 2 else DEFAULT_COOLDOWN_MS,
        )
    }

    private fun enterCooldown(response: Response) {
        val cfChallenge = response.header("cf-mitigated")?.contains("challenge", ignoreCase = true) == true
        val cooldownMs = responseCooldownMs(response)
        val now = android.os.SystemClock.elapsedRealtime()
        val first = synchronized(this) {
            val wasCooling = now < cooldownUntil
            cooldownUntil = maxOf(cooldownUntil, now + cooldownMs)
            requestPacer.enterRecoveryWindow(cooldownUntil + RECOVERY_WINDOW_MS)
            !wasCooling
        }
        // 隔离改进：图片自身进入冷却即可（头像优雅降级为文字占位头像），不连带锁死前台主 API 计量池
        if (!first) return
        NetDiagnostics.log(
            "站内图片限流(${if (cfChallenge) "CF质询" else "429"}): ${response.request.url.encodedPath}，" +
                "图片暂停 ${cooldownMs / 1_000L}s (与主API隔离)",
        )
    }

    /** 供 Rust 图片 Fetcher 在主站非 CDN 图片请求前核验恢复窗口与限流冷却。 */
    fun checkBeforeExternalFetch(
        url: okhttp3.HttpUrl,
        store: SessionStore,
        isExplicit: Boolean,
    ) {
        if (isExplicit) return
        val category = categorize(url, isSignature = false)
        if (category == ImageCategory.NONE) return
        checkRecovery(url, store, isSignature = false, isExplicitDownload = false)
        checkCooldown()
    }

    /** 供 Rust 图片/媒体引擎同步 429 / CF 质询冷却信号，与主 API 隔离。 */
    fun recordExternalFailureSignal(
        status: Int,
        cfMitigated: String?,
        retryAfter: String?,
        path: String,
    ) {
        val cfChallenge = status in setOf(403, 503) &&
            cfMitigated?.contains("challenge", ignoreCase = true) == true
        if (status != 429 && !cfChallenge) return
        val cooldownMs = HttpHeaderUtils.rateLimitCooldownMs(
            HttpHeaderUtils.parseRetryAfter(retryAfter),
            if (cfChallenge) DEFAULT_COOLDOWN_MS * 2 else DEFAULT_COOLDOWN_MS,
        )
        recordImageCooldownMs(durationMs = cooldownMs, path = path, cfChallenge = cfChallenge)
    }

    /** 供站内签名/媒体加载器在遇到 429 或 CF 质询时同步站内图片冷却，不污染主站 API 冷却池。 */
    fun recordImageCooldownMs(durationMs: Long, path: String = "/signature", cfChallenge: Boolean = false) {
        val safeMs = durationMs.coerceAtLeast(1_000L)
        val now = android.os.SystemClock.elapsedRealtime()
        val first = synchronized(this) {
            val wasCooling = now < cooldownUntil
            cooldownUntil = maxOf(cooldownUntil, now + safeMs)
            requestPacer.enterRecoveryWindow(cooldownUntil + RECOVERY_WINDOW_MS)
            !wasCooling
        }
        if (!first) return
        NetDiagnostics.log(
            "站内图片限流(${if (cfChallenge) "CF质询" else "429"}): $path，图片暂停 ${safeMs / 1_000L}s (与主API隔离)",
        )
    }
}

/**
 * App 内发往 linux.do 区域（主站与各子站）的请求流水，只记时间与类别，用于在被挑战时还原前 10/30 秒的真实请求量
 * （接口诊断日志只记业务接口，看不到图片、表情和重定向跳转）。
 */
internal object ZoneRequestLedger {
    private const val KEEP_MS = 60_000L
    private const val MAX_EVENTS = 3_000
    private const val SNAPSHOT_LOG_INTERVAL_MS = 5_000L
    private const val WINDOW_10S_SPAN_MS = 10_600L
    private const val WINDOW_30S_SPAN_MS = 31_200L
    private const val FG_WINDOW_10S_MAX = 4
    private const val FG_POST_OAUTH_10S_MAX = 3
    private const val FG_WINDOW_30S_MAX = 6
    private const val FG_POST_OAUTH_30S_MAX = 6
    private const val FG_SUBSITE_30S_MAX = 5
    private const val SUBSITE_OAUTH_START_MAX_EXISTING_30S = 2
    private const val FG_MIN_GAP_MS = 380L
    private const val FG_HIGH_WATER_GAP_MS = 1_400L
    private const val BG_WINDOW_10S_MAX = 2
    private const val BG_WINDOW_30S_MAX = 3
    private const val BG_MIN_GAP_MS = 2_000L
    private val labels = arrayOf("主站接口", "子站接口", "头像/图片", "表情")
    private val imageExtensions = listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif", ".svg", ".ico")
    private val events = java.util.ArrayDeque<Pair<Long, Int>>()
    @Volatile private var lastSnapshotLogAt = 0L

    fun record(url: okhttp3.HttpUrl) {
        val host = url.host.lowercase()
        if (host != Config.HOST && !host.endsWith(".${Config.HOST}")) return
        val path = url.encodedPath
        if (host != Config.HOST && path.startsWith("/message-bus/")) return
        val lowerPath = path.lowercase()
        val category = when {
            path.startsWith("/images/emoji/") || path.startsWith("/svg-sprite/") -> 3
            path.startsWith("/user_avatar/") || path.startsWith("/letter_avatar") || path.startsWith("/uploads/") ||
                imageExtensions.any { lowerPath.endsWith(it) } -> 2
            host == Config.HOST -> 0
            else -> 1
        }
        synchronized(events) {
            val now = android.os.SystemClock.elapsedRealtime()
            events.addLast(now to category)
            trimLocked(now)
        }
    }

    private fun trimLocked(now: Long) {
        while (events.isNotEmpty() && (now - events.peekFirst()!!.first > KEEP_MS || events.size > MAX_EVENTS)) {
            events.removeFirst()
        }
    }

    fun summary(windowMs: Long): String {
        val now = android.os.SystemClock.elapsedRealtime()
        val counts = IntArray(labels.size)
        synchronized(events) {
            trimLocked(now)
            events.forEach { (time, category) -> if (now - time <= windowMs) counts[category]++ }
        }
        return "共 ${counts.sum()} 次（" + labels.indices.joinToString("，") { "${labels[it]} ${counts[it]}" } + "）"
    }

    /** 最近 [windowMs] 内发往 *.linux.do 的总请求次数（含子站跳转与静态漏网请求）。 */
    fun recentCount(windowMs: Long): Int {
        val now = android.os.SystemClock.elapsedRealtime()
        return synchronized(events) {
            trimLocked(now)
            events.count { (time, _) -> now - time <= windowMs }
        }
    }

    /** 最近 [windowMs] 内发往 *.linux.do 业务接口（主站/子站，不含静态头像、图片与表情）的请求次数。 */
    fun recentApiCount(windowMs: Long): Int {
        val now = android.os.SystemClock.elapsedRealtime()
        return synchronized(events) {
            trimLocked(now)
            events.count { (time, category) -> category <= 1 && now - time <= windowMs }
        }
    }

    /**
     * 基于 *.linux.do 业务接口（主站 + connect/credit/cdk）近 10s/30s 真实滑窗计数，
     * 返回建议继续等待的毫秒数（0 表示当前安全可立即发出）。静态头像/图片/表情不计入。
     */
    fun nextZoneApiWaitMs(present: Boolean, postOAuthActive: Boolean, isSubsite: Boolean = false): Long {
        val now = android.os.SystemClock.elapsedRealtime()
        return synchronized(events) {
            trimLocked(now)
            val apiTimes = mutableListOf<Long>()
            events.forEach { (time, category) ->
                if (category <= 1) apiTimes.add(time)
            }
            if (apiTimes.isEmpty()) return@synchronized 0L
            apiTimes.sort()
            val count30s = apiTimes.count { now - it < WINDOW_30S_SPAN_MS }
            val minGapMs = if (present) {
                if (postOAuthActive || isSubsite || count30s >= 4) FG_HIGH_WATER_GAP_MS else FG_MIN_GAP_MS
            } else {
                BG_MIN_GAP_MS
            }
            val gapWait = (apiTimes.last() + minGapMs - now).coerceAtLeast(0L)

            val max10s = when {
                !present -> BG_WINDOW_10S_MAX
                postOAuthActive || isSubsite -> FG_POST_OAUTH_10S_MAX
                else -> FG_WINDOW_10S_MAX
            }
            val window10s = apiTimes.filter { now - it < WINDOW_10S_SPAN_MS }
            val wait10s = if (window10s.size >= max10s) {
                (window10s[window10s.size - max10s] + WINDOW_10S_SPAN_MS - now).coerceAtLeast(0L)
            } else 0L

            val max30s = when {
                !present -> BG_WINDOW_30S_MAX
                isSubsite -> FG_SUBSITE_30S_MAX
                postOAuthActive -> FG_POST_OAUTH_30S_MAX
                else -> FG_WINDOW_30S_MAX
            }
            val window30s = apiTimes.filter { now - it < WINDOW_30S_SPAN_MS }
            val wait30s = if (window30s.size >= max30s) {
                (window30s[window30s.size - max30s] + WINDOW_30S_SPAN_MS - now).coerceAtLeast(0L)
            } else 0L

            maxOf(gapWait, wait10s, wait30s, 0L)
        }
    }

    /** 连续发起子站 OAuth 前等待全局 *.linux.do 30s 业务请求回落到 2 次以内，避免新授权 4~5 跳叠加撞上 CF 红线。 */
    fun subsiteOAuthQueueWaitMs(): Long {
        val now = android.os.SystemClock.elapsedRealtime()
        return synchronized(events) {
            trimLocked(now)
            val window30s = mutableListOf<Long>()
            events.forEach { (time, category) ->
                if (category <= 1 && now - time < WINDOW_30S_SPAN_MS) window30s.add(time)
            }
            if (window30s.size <= SUBSITE_OAUTH_START_MAX_EXISTING_30S) return@synchronized 0L
            window30s.sort()
            (window30s[window30s.size - SUBSITE_OAUTH_START_MAX_EXISTING_30S - 1] + WINDOW_30S_SPAN_MS - now)
                .coerceAtLeast(0L)
        }
    }

    /** 距离最近一次发往 *.linux.do 请求已静默的毫秒数；无记录时返回 [Long.MAX_VALUE]。 */
    fun idleSinceLastEventMs(): Long {
        val now = android.os.SystemClock.elapsedRealtime()
        return synchronized(events) {
            trimLocked(now)
            val last = events.peekLast()?.first ?: return Long.MAX_VALUE
            (now - last).coerceAtLeast(0L)
        }
    }

    /** 同一波挑战（多张图片同时 429）只记一次快照。 */
    fun shouldLogSnapshot(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastSnapshotLogAt < SNAPSHOT_LOG_INTERVAL_MS) return false
        lastSnapshotLogAt = now
        return true
    }
}

/**
 * 403/挑战定位用的脱敏诊断：Cookie 值、CSRF 一律只记 SHA-256 前 6 位指纹，绝不落明文。
 * 由 AppContainer 注入 [sink]；未注入时静默不记。
 */
object NetDiagnostics {
    @Volatile var sink: org.linuxdo.android.data.Diagnostics? = null

    private val throttle = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val cfErrorCode = Regex("error code:?\\s*(10\\d\\d)", RegexOption.IGNORE_CASE)

    fun fingerprint(value: String?): String {
        if (value.isNullOrEmpty()) return "-"
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(3).joinToString("") { "%02x".format(it) }
    }

    /** 同名 Cookie 在原始 Cookie 头里出现的所有值指纹，用于发现根域/子域/分区副本并存。 */
    fun cookieFingerprints(rawHeader: String, name: String): List<String> =
        rawHeader.split(';').map { it.trim() }
            .filter { it.substringBefore('=') == name }
            .map { fingerprint(it.substringAfter('=')) }

    fun cookieNames(rawHeader: String): String =
        rawHeader.split(';').map { it.trim().substringBefore('=') }.filter { it.isNotBlank() }.joinToString(",")

    /** 响应体只提取特征标签，不记正文。 */
    fun bodyFeatures(body: String): String {
        val head = body.take(8_000)
        val tags = buildList {
            if (head.contains("BAD CSRF", ignoreCase = true)) add("BAD_CSRF")
            if (head.contains("Just a moment", ignoreCase = true)) add("JUST_A_MOMENT")
            if (head.contains("challenge-platform")) add("CHALLENGE_PLATFORM")
            if (head.contains("cf-chl", ignoreCase = true)) add("CF_CHL")
            if (head.contains("turnstile", ignoreCase = true)) add("TURNSTILE")
            if (head.contains("Attention Required", ignoreCase = true)) add("ATTENTION_REQUIRED")
            if (head.contains("Sorry, you have been blocked", ignoreCase = true)) add("CF_BLOCKED")
            cfErrorCode.find(head)?.let { add("CF_" + it.groupValues[1]) }
            if (head.contains("not_logged_in", ignoreCase = true)) add("NOT_LOGGED_IN")
            if (head.contains("invalid_access", ignoreCase = true)) add("INVALID_ACCESS")
            if (head.trimStart().startsWith("{")) add("JSON")
            if (head.contains("<html", ignoreCase = true)) add("HTML")
        }
        return if (tags.isEmpty()) "len=${body.length}" else tags.joinToString("|") + ",len=${body.length}"
    }

    fun log(message: String) {
        sink?.log("[诊断] $message")
    }

    fun logThrottled(key: String, windowMs: Long = 30_000L, message: String) {
        if (sink == null) return
        val now = android.os.SystemClock.elapsedRealtime()
        val last = throttle[key]
        if (last != null && now - last < windowMs) return
        throttle[key] = now
        if (throttle.size > 512) throttle.clear()
        log(message)
    }

    /**
     * 把 /cdn-cgi/trace 的 key=value 文本压成一行出口摘要，IP 只保留前段，诊断日志会被用户转发。
     * 不是 trace 格式（被挑战页、错误页）时只给出正文特征。
     */
    fun egressTraceSummary(body: String): String {
        val fields = body.lineSequence()
            .mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }
            .toMap()
        if (!fields.containsKey("colo")) return "非trace响应 ${bodyFeatures(body)}"
        val ip = fields["ip"].orEmpty()
        val maskedIp = when {
            ip.contains(':') -> "v6 " + ip.split(':').take(2).joinToString(":") + ":*"
            ip.isNotBlank() -> "v4 " + ip.split('.').take(2).joinToString(".") + ".*.*"
            else -> "-"
        }
        return "ip=$maskedIp colo=${fields["colo"]} loc=${fields["loc"] ?: "-"} http=${fields["http"] ?: "-"}" +
            " tls=${fields["tls"] ?: "-"} sni=${fields["sni"] ?: "-"} warp=${fields["warp"] ?: "-"}"
    }

    /** 同一用途和候选凭据的 GET 诊断节流；探针成功也留证，避免新凭据被旧请求的日志节流隐藏。 */
    private fun shouldTrace(request: okhttp3.Request, status: Int): Boolean {
        if (request.method != "GET") return true
        val session = request.tag(ActiveSessionRequest::class.java)
        if (status < 400 && session?.isClearanceProbe != true) return false
        val key = "${request.method} ${request.url.host}${request.url.encodedPath} $status " +
            "${clearanceRequestPurpose(request)} ${session?.sentClearanceFp ?: "-"}"
        val now = android.os.SystemClock.elapsedRealtime()
        val last = throttle[key]
        if (last != null && now - last < 60_000L) return false
        throttle[key] = now
        if (throttle.size > 256) throttle.clear()
        return true
    }

    fun traceOkHttp(
        chain: Interceptor.Chain,
        request: okhttp3.Request,
        response: Response,
        sentCookieHeader: String,
        rawWebCookieHeader: String,
        transportLabel: String,
    ) {
        if (sink == null) return
        val path = request.url.encodedPath
        if (!shouldTrace(request, response.code)) return
        val connection = chain.connection()
        val route = connection?.route()
        val proxyType = route?.proxy?.type()?.name ?: "?"
        val peer = route?.socketAddress?.address?.hostAddress ?: "?"
        val handshake = runCatching { connection?.handshake() }.getOrNull()
        val features = if (response.code >= 400) {
            runCatching { bodyFeatures(response.peekBody(16_384).string()) }.getOrDefault("peek失败")
        } else "-"
        val setCookieNames = response.headers("Set-Cookie").joinToString(",") { it.substringBefore('=') }.ifBlank { "-" }
        val webClearance = cookieFingerprints(rawWebCookieHeader, Config.CF_CLEARANCE_COOKIE)
        val sentClearance = cookieFingerprints(sentCookieHeader, Config.CF_CLEARANCE_COOKIE)
        val webToken = cookieFingerprints(rawWebCookieHeader, Config.SESSION_COOKIE)
        val sentToken = cookieFingerprints(sentCookieHeader, Config.SESSION_COOKIE)
        log(
            "A ${request.method} ${request.url.host}$path -> ${response.code}" +
                " | purpose=${clearanceRequestPurpose(request)}" +
                " candidateFp=${request.tag(ActiveSessionRequest::class.java)?.sentClearanceFp ?: "-"}" +
                " | cf-mitigated=${response.header("cf-mitigated") ?: "-"}" +
                " cf-ray=${response.header("cf-ray") ?: "-"}" +
                " server=${response.header("server") ?: "-"}" +
                " ctype=${response.header("content-type")?.substringBefore(';') ?: "-"}" +
                " body=$features" +
                " | 发出cf_clearance=${sentClearance.size}份${sentClearance}" +
                " WebView原始cf_clearance=${webClearance.size}份${webClearance}" +
                " 发出_t=${sentToken} WebView_t=${webToken}" +
                " hasCsrf=${!request.header("X-CSRF-Token").isNullOrBlank()}" +
                " 发出Cookie名=[${cookieNames(sentCookieHeader)}]" +
                " Set-Cookie=[$setCookieNames]" +
                " | 链路 mode=$transportLabel proxy=$proxyType peer=$peer proto=${connection?.protocol() ?: "?"}" +
                " tls=${handshake?.tlsVersion?.javaName ?: "?"} cipher=${handshake?.cipherSuite?.javaName ?: "?"}" +
                " ua=${fingerprint(request.header("User-Agent"))}",
        )
    }
}
