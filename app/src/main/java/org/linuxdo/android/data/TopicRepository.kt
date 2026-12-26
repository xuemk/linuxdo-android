package org.linuxdo.android.data

import android.os.SystemClock
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.random.Random
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import org.linuxdo.android.net.HttpHeaderUtils
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import java.net.URI
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.intOrNull
import org.jsoup.Jsoup
import org.linuxdo.android.Config
import org.linuxdo.android.net.ChallengeDetector
import org.linuxdo.android.net.HttpStatusException
import org.linuxdo.android.net.LoginRejectedException
import org.linuxdo.android.net.NeedsInteractiveVerification
import org.linuxdo.android.net.NetDiagnostics
import org.linuxdo.android.net.NetworkTimeoutException
import org.linuxdo.android.net.RateLimitException
import org.linuxdo.android.net.RiskControlException
import org.linuxdo.android.net.SecondFactorRequiredException
import org.linuxdo.android.net.Transport
import org.linuxdo.android.net.TransportResult
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.linuxdo.android.net.ActiveSessionRequest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.Response
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.CookieJar
import java.io.IOException
import java.util.concurrent.TimeUnit

data class DiscourseTagInfo(
    val name: String,
    val text: String = name,
    val count: Int = 0,
)

data class DiscourseTagSearchResult(
    val results: List<DiscourseTagInfo> = emptyList(),
    val requiredTagName: String? = null,
    val requiredTagMinCount: Int = 1,
)

@Serializable
private data class TopicListPayload(
    val topics: List<Topic> = emptyList(),
    @SerialName("more_topics_url") val moreTopicsUrl: String? = null,
)

@Serializable
private data class TopicListResponse(
    @SerialName("topic_list") val topicList: TopicListPayload,
    /** 作者信息不在 topic 里,要按 posters[].user_id 和这个数组 join。 */
    val users: List<DiscourseUser> = emptyList(),
)

@Serializable
private data class CategoryListPayload(val categories: List<Category> = emptyList())

@Serializable
private data class CategoryListResponse(
    @SerialName("category_list") val categoryList: CategoryListPayload,
)

@Serializable
private data class PostStreamResponse(
    @SerialName("post_stream") val postStream: PostStream,
)

@Serializable
data class TopicBusMessage(
    val channel: String,
    @SerialName("message_id") val messageId: Long,
    val data: JsonElement = JsonNull,
)

internal class PriorityCoroutineSemaphore(private val maxPermits: Int = 1) {
    private class Waiter(val deferred: CompletableDeferred<Unit> = CompletableDeferred()) {
        var cancelled: Boolean = false
        var granted: Boolean = false
    }

    private val lock = Any()
    private val highWaiters = ArrayDeque<Waiter>()
    private val normalWaiters = ArrayDeque<Waiter>()
    private var available = maxPermits

    suspend fun <R> withPermit(highPriority: Boolean = true, action: suspend () -> R): R {
        acquire(highPriority)
        try {
            return action()
        } finally {
            release()
        }
    }

    private suspend fun acquire(highPriority: Boolean) {
        currentCoroutineContext().ensureActive()
        val waiter: Waiter? = synchronized(lock) {
            if (available > 0 && highWaiters.isEmpty() && normalWaiters.isEmpty()) {
                available--
                null
            } else {
                Waiter().also { w ->
                    if (highPriority) highWaiters.addLast(w) else normalWaiters.addLast(w)
                }
            }
        }
        if (waiter == null) return
        try {
            waiter.deferred.await()
        } catch (t: Throwable) {
            val needRelease = synchronized(lock) {
                waiter.cancelled = true
                highWaiters.remove(waiter)
                normalWaiters.remove(waiter)
                waiter.granted
            }
            if (needRelease) release()
            throw t
        }
    }

    private fun release() {
        val nextToComplete = synchronized(lock) {
            var chosen: Waiter? = null
            while (highWaiters.isNotEmpty() || normalWaiters.isNotEmpty()) {
                val candidate = if (highWaiters.isNotEmpty()) highWaiters.removeFirst() else normalWaiters.removeFirst()
                if (!candidate.cancelled) {
                    candidate.granted = true
                    chosen = candidate
                    break
                }
            }
            if (chosen == null) {
                available = (available + 1).coerceAtMost(maxPermits)
            }
            chosen
        }
        nextToComplete?.deferred?.complete(Unit)
    }
}

internal class MessageBusConfiguration(
    val baseUrl: HttpUrl,
    val sharedSessionKey: String?,
    val csrfToken: String?,
    val cdnUrl: String? = null,
    val s3CdnUrl: String? = null,
    val s3BaseUrl: String? = null,
    val topicTrackingStateMeta: Map<String, Long> = emptyMap(),
    val currentUserId: Long? = null,
    val currentUsername: String? = null,
    val currentUserTrustLevel: Int? = null,
    val gamificationScore: Int? = null,
    val notificationChannelPosition: Long = -1L,
    val unreadNotifications: Int = 0,
    val allUnreadNotificationsCount: Int = 0,
    val preloadedCategoriesJson: String? = null,
    val preloadedTopTags: List<DiscourseTag> = emptyList(),
    val preloadedCustomEmojis: Map<String, String> = emptyMap(),
    val publicTurnstileSitekey: String? = null,
) {
    val sendCookies: Boolean get() {
        val site = Config.BASE_URL.toHttpUrl()
        return sharedSessionKey.isNullOrBlank() && baseUrl.scheme == site.scheme &&
            baseUrl.host == site.host && baseUrl.port == site.port
    }

    /** 独立域名（如 ping.linux.do）且不携带主站 Cookie 时，全局长轮询不会占用 linux.do 主站速率配额。 */
    val isIndependentHost: Boolean get() =
        !baseUrl.host.equals(Config.HOST, ignoreCase = true) && !sendCookies

    fun pollUrl(clientId: String): HttpUrl = baseUrl.newBuilder()
        .addPathSegment("message-bus").addPathSegment(clientId).addPathSegment("poll").build()

    override fun toString(): String = "MessageBusConfiguration(host=${baseUrl.host})"
}

/** 读取站点自身发布的轮询地址、凭据与首页聚合预加载状态（CDN、分类、热门标签、频道初始游标、自定义表情）。 */
internal fun parseMessageBusConfiguration(html: String): MessageBusConfiguration {
    val document = Jsoup.parse(html)
    val element = document.getElementById("data-preloaded") ?: document.selectFirst("[data-preloaded]")
    val raw = if (element?.tagName() == "script") element.data() else element?.attr("data-preloaded")
    require(!raw.isNullOrBlank()) { "页面未包含站点预加载配置" }
    val preloaded = Json.parseToJsonElement(raw) as? JsonObject

    fun embeddedObject(value: JsonElement?): JsonObject? = when (value) {
        is JsonObject -> value
        is JsonPrimitive -> value.contentOrNull?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        else -> null
    }

    fun embeddedArray(value: JsonElement?): JsonArray? = when (value) {
        is JsonArray -> value
        is JsonPrimitive -> value.contentOrNull?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() }
        else -> null
    }

    val settings = embeddedObject(preloaded?.get("siteSettings"))
    require(settings != null) { "页面未包含 siteSettings" }
    val pollingValue = settings["long_polling_base_url"]
    require(pollingValue == null || pollingValue == JsonNull || (pollingValue is JsonPrimitive && pollingValue.isString)) {
        "轮询地址格式无效"
    }
    val polling = (pollingValue as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val baseUrl = Config.BASE_URL.toHttpUrl().resolve(polling.ifBlank { "/" })
    require(baseUrl != null && baseUrl.isHttps && baseUrl.username.isEmpty() && baseUrl.password.isEmpty() &&
        baseUrl.query == null && baseUrl.fragment == null) { "轮询地址必须是 HTTPS 站点地址" }
    fun meta(name: String): String? = document.selectFirst("meta[name=$name]")?.attr("content")
        ?.trim()?.takeIf { it.isNotEmpty() }?.also { value ->
            require(value.none { it == '\r' || it == '\n' || it == '\u0000' }) { "站点凭据格式无效" }
        }

    val setupEl = document.getElementById("data-discourse-setup")
    val cdnUrl = setupEl?.attr("data-cdn")?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    val s3CdnUrl = setupEl?.attr("data-s3-cdn")?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    val s3BaseUrl = setupEl?.attr("data-s3-base-url")?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }

    val trackingMeta = buildMap {
        val obj = runCatching { embeddedObject(preloaded?.get("topicTrackingStateMeta")) }.getOrNull()
        obj?.forEach { (channel, value) ->
            val pos = (value as? JsonPrimitive)?.longOrNull
            if (pos != null && channel.startsWith("/")) {
                put(channel, pos)
            }
        }
    }

    val currentUserObj = runCatching { embeddedObject(preloaded?.get("currentUser")) }.getOrNull()
    val currentUserId = (currentUserObj?.get("id") as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
    val currentUsername = (currentUserObj?.get("username") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    val currentUserTrustLevel = (currentUserObj?.get("trust_level") as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..4 }
    val gamificationScore = (currentUserObj?.get("gamification_score") as? JsonPrimitive)?.intOrNull
    val notificationPos = (currentUserObj?.get("notification_channel_position") as? JsonPrimitive)?.longOrNull ?: -1L
    val unreadNotifications = (currentUserObj?.get("unread_notifications") as? JsonPrimitive)?.intOrNull ?: 0
    val allUnreadCount = (currentUserObj?.get("all_unread_notifications_count") as? JsonPrimitive)?.intOrNull ?: 0

    val siteObj = runCatching { embeddedObject(preloaded?.get("site")) }.getOrNull()
    val categoriesJson = (siteObj?.get("categories") as? JsonArray)?.takeIf { it.isNotEmpty() }?.toString()
    val topTags = runCatching {
        (siteObj?.get("top_tags") as? JsonArray).orEmpty().mapNotNull { item ->
            when (item) {
                is JsonObject -> {
                    val name = (item["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    val count = (item["topic_count"] as? JsonPrimitive)?.intOrNull
                        ?: (item["count"] as? JsonPrimitive)?.intOrNull ?: 0
                    if (name.isEmpty()) null else DiscourseTag(id = name, name = name, text = name, count = count, topicCount = count)
                }
                is JsonPrimitive -> {
                    val name = item.contentOrNull?.trim().orEmpty()
                    if (name.isEmpty()) null else DiscourseTag(id = name, name = name, text = name)
                }
                else -> null
            }
        }
    }.getOrDefault(emptyList())

    val customEmojis = runCatching {
        buildMap {
            val arr = embeddedArray(preloaded?.get("customEmoji")) ?: return@buildMap
            arr.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val rawUrl = (obj["url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (name.isNotEmpty() && rawUrl.isNotEmpty()) {
                    put(name, rawUrl)
                }
            }
        }
    }.getOrDefault(emptyMap())

    val publicTurnstileSitekey = if (!html.contains("_cf_chl_opt")) {
        runCatching { extractPublicTurnstileSitekey(document) }.getOrNull()
    } else {
        null
    }

    return MessageBusConfiguration(
        baseUrl = baseUrl,
        sharedSessionKey = meta("shared_session_key"),
        csrfToken = meta("csrf-token"),
        cdnUrl = cdnUrl,
        s3CdnUrl = s3CdnUrl,
        s3BaseUrl = s3BaseUrl,
        topicTrackingStateMeta = trackingMeta,
        currentUserId = currentUserId,
        currentUsername = currentUsername,
        currentUserTrustLevel = currentUserTrustLevel,
        gamificationScore = gamificationScore,
        notificationChannelPosition = notificationPos,
        unreadNotifications = unreadNotifications,
        allUnreadNotificationsCount = allUnreadCount,
        preloadedCategoriesJson = categoriesJson,
        preloadedTopTags = topTags,
        preloadedCustomEmojis = customEmojis,
        publicTurnstileSitekey = publicTurnstileSitekey,
    )
}

private val TURNSTILE_SITEKEY_VALUE_REGEX = Regex("^0x4[0-9A-Za-z_-]{12,72}$")
private val TURNSTILE_RENDER_CALL_REGEX = Regex("""\bturnstile\s*\.\s*render\s*\(""")
private val TURNSTILE_RENDER_KEY_REGEX =
    Regex("""(?:["']sitekey["']|\bsitekey)\s*:\s*(["'])(0x4[0-9A-Za-z_-]{12,72})\1""")
private val CONTENT_CONTAINER_TAGS = setOf("article", "blockquote", "pre", "code")

/** 按与 FluxDO 同源的正文隔离规则提取首页公开 Turnstile sitekey，存在多个时不猜测。 */
private fun extractPublicTurnstileSitekey(document: org.jsoup.nodes.Document): String? {
    fun inContent(element: org.jsoup.nodes.Element): Boolean {
        var cursor: org.jsoup.nodes.Element? = element
        while (cursor != null) {
            if (cursor.tagName().lowercase() in CONTENT_CONTAINER_TAGS ||
                cursor.hasClass("cooked") ||
                cursor.hasClass("post-stream")
            ) {
                return true
            }
            cursor = cursor.parent()
        }
        return false
    }

    val originUrl = Config.BASE_URL.toHttpUrl()
    val providerPresent = document.select("script[src]").any { script ->
        val rawSrc = script.attr("src").trim()
        val resolved = rawSrc.takeIf { it.isNotEmpty() }?.let { originUrl.resolve(it) }
        resolved != null && resolved.isHttps &&
            resolved.host.equals("challenges.cloudflare.com", ignoreCase = true) &&
            resolved.encodedPath.startsWith("/turnstile/")
    }

    val candidates = linkedSetOf<String>()
    for (el in document.select("[data-sitekey], [data-cf-turnstile-sitekey]")) {
        if (inContent(el)) continue
        val hasCfAttr = el.hasAttr("data-cf-turnstile-sitekey")
        if (providerPresent || hasCfAttr || el.hasClass("cf-turnstile") ||
            el.id().contains("turnstile", ignoreCase = true)
        ) {
            val raw = el.attr("data-sitekey").ifBlank { el.attr("data-cf-turnstile-sitekey") }.trim()
            if (TURNSTILE_SITEKEY_VALUE_REGEX.matches(raw)) candidates.add(raw)
        }
    }
    for (script in document.select("script:not([src])")) {
        if (inContent(script)) continue
        val type = script.attr("type").trim().lowercase()
        if (type.isNotEmpty() && type != "text/javascript" && type != "module") continue
        val body = script.data()
        if (!TURNSTILE_RENDER_CALL_REGEX.containsMatchIn(body)) continue
        for (match in TURNSTILE_RENDER_KEY_REGEX.findAll(body)) {
            val raw = match.groupValues[2].trim()
            if (TURNSTILE_SITEKEY_VALUE_REGEX.matches(raw)) candidates.add(raw)
        }
    }
    return candidates.singleOrNull()
}

@Serializable
private data class SearchResults(
    @SerialName("more_full_page_results") val more: Boolean = false,
)

@Serializable
private data class SearchResponse(
    val topics: List<Topic> = emptyList(),
    val posts: List<Post> = emptyList(),
    @SerialName("grouped_search_result") val grouped: SearchResults = SearchResults(),
)

internal data class BookmarkTarget(val topicId: Long, val bookmarkId: Long?, val postNumber: Int?)

internal fun parseTopicMetadata(root: JsonObject, expectedId: Long): TopicMetadata {
    val id = (root["id"] as? JsonPrimitive)?.longOrNull
    require(id == expectedId && expectedId > 0) { "话题信息不匹配，请重新打开编辑" }
    val details = root["details"] as? JsonObject
    val tags = (root["tags"] as? JsonArray).orEmpty().mapNotNull {
        val name = (it as? JsonPrimitive)?.contentOrNull ?: ((it as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
        name?.takeIf(String::isNotBlank)
    }.distinct()
    return TopicMetadata(expectedId, (root["title"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        (root["category_id"] as? JsonPrimitive)?.intOrNull, tags,
        (details?.get("can_edit") as? JsonPrimitive)?.booleanOrNull == true,
        (root["archetype"] as? JsonPrimitive)?.contentOrNull == "private_message")
}

internal fun bookmarkTarget(value: JsonObject): BookmarkTarget? {
    fun number(key: String) = (value[key] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
    fun text(key: String) = (value[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val isTopic = text("bookmarkable_type").equals("Topic", ignoreCase = true)
    val explicitTopic = number("topic_id") ?: number("bookmarkable_id")?.takeIf { isTopic }
    val parts = runCatching { URI(text("bookmarkable_url")).path.orEmpty().split('/').filter(String::isNotEmpty) }.getOrDefault(emptyList())
    val topicIndex = when {
        parts.firstOrNull() != "t" -> -1
        parts.size >= 4 -> 2
        explicitTopic != null -> parts.indexOf(explicitTopic.toString()).takeIf { it > 0 } ?: -1
        parts.getOrNull(1)?.toLongOrNull() == null -> 2
        else -> 1
    }
    val topic = explicitTopic ?: parts.getOrNull(topicIndex)?.toLongOrNull()?.takeIf { it > 0 } ?: return null
    fun floor(key: String) = number(key)?.takeIf { it <= Int.MAX_VALUE }?.toInt()
    val post = floor("linked_post_number") ?: floor("post_number")
        ?: parts.getOrNull(topicIndex + 1)?.takeIf { topicIndex > 0 }?.toIntOrNull()?.takeIf { it > 0 }
        ?: 1.takeIf { isTopic }
    return BookmarkTarget(topic, number("id") ?: number("bookmark_id"), post)
}

class TopicRepository(
    private val transportProvider: () -> Transport,
    private val diagnostics: Diagnostics,
    private val reading: ReadingStore? = null,
    private val sessionStore: SessionStore? = null,
    private val fallbackTransportProvider: (() -> Transport)? = null,
    private val httpClientProvider: (() -> OkHttpClient)? = null,
    private val preclearanceWaiter: (suspend (Long) -> org.linuxdo.android.net.BrowserSession.PreclearanceWaitOutcome)? = null,
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val csrfGate = Mutex()
    private val pollingConfigGate = Mutex()
    private var pollingConfigGeneration: Long? = null
    private var pollingConfig: MessageBusConfiguration? = null
    private var nextPollingConfigAttemptAt = 0L
    private val deferredSessionVerifyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val deferredSessionVerifyInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val sitekeyProbeInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var nextSitekeyProbeAllowedAtElapsed = 0L
    @Volatile private var lastDeferredSessionVerifyTokenHash: String? = null
    @Volatile private var lastDeferredSessionVerifyAt = 0L
    // 双轨调度器 (策略二)：getSemaphore, postGate 及滑动窗口限流器全部位于 companion object，全进程单例共享

    init {
        sessionStore?.let { store ->
            restoreRateLimitCooldown(store, diagnostics)
        }
    }

    /** 切网/切换出口后允许处于失败退避期的公开 sitekey 回捞提前重试（保留 5s 防连闪）。 */
    fun onNetworkRouteChangedForSitekeyProbe() {
        val earliest = SystemClock.elapsedRealtime() + 5_000L
        if (nextSitekeyProbeAllowedAtElapsed > earliest) {
            nextSitekeyProbeAllowedAtElapsed = earliest
        }
    }

    /**
     * 隔离式匿名页（GET /login）公开 Turnstile sitekey 低频回捞：
     * - 仅剥离 _t / _forum_session / _rt 登录 Cookie，保留当前健康 cf_clearance 降低撞盾率；
     * - 完全跳过全局 403/429 判废与 CookieJar 回写，绝不反向污染正常登录会话；
     * - 成功提取后自然进入 24h 软有效周期；失败/撞盾只记 2 小时短退避（切网可提前恢复）。
     */
    fun scheduleIsolatedPublicSitekeyRefreshIfNeeded(reason: String, forceImmediate: Boolean = false) {
        val store = sessionStore ?: return
        val clientProvider = httpClientProvider ?: return
        if (!store.needsPublicTurnstileSitekeyRefresh()) return
        val now = SystemClock.elapsedRealtime()
        if (!forceImmediate && now < nextSitekeyProbeAllowedAtElapsed) return
        if (store.sessionChanging || isRateLimitCoolingDown() || store.isClearanceRecoveryInProgress()) return
        if (!sitekeyProbeInFlight.compareAndSet(false, true)) return

        deferredSessionVerifyScope.launch {
            try {
                if (store.sessionChanging || !store.needsPublicTurnstileSitekeyRefresh()) return@launch
                if (isRateLimitCoolingDown() || store.isClearanceRecoveryInProgress()) return@launch
                val probeClient = clientProvider().newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .retryOnConnectionFailure(false)
                    .connectTimeout(8, TimeUnit.SECONDS)
                    .readTimeout(8, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder()
                    .url("${Config.BASE_URL}/login")
                    .tag(
                        ActiveSessionRequest::class.java,
                        ActiveSessionRequest(
                            generation = store.sessionGeneration,
                            isIsolatedPublicHtmlProbe = true,
                        ),
                    )
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                    .header("Cache-Control", "no-cache")
                    .build()
                val (code, html) = probeClient.newCall(req).execute().use { resp ->
                    resp.code to resp.body?.string().orEmpty()
                }
                val extracted = if (code in 200..299 && html.isNotBlank() && !html.contains("_cf_chl_opt")) {
                    runCatching { extractPublicTurnstileSitekey(Jsoup.parse(html, Config.BASE_URL)) }.getOrNull()
                } else {
                    null
                }
                if (!extracted.isNullOrBlank() && store.savePublicTurnstileSitekey(extracted, "匿名登录页隔离回捞($reason)")) {
                    nextSitekeyProbeAllowedAtElapsed = 0L
                    diagnostics.logThrottled(
                        "sitekey-isolated-ok",
                        "[Turnstile配置] 匿名页隔离回捞成功更新 sitekey (${extracted.take(10)}…, 来源=$reason)",
                    )
                } else {
                    nextSitekeyProbeAllowedAtElapsed = SystemClock.elapsedRealtime() + 2 * 3_600_000L
                    diagnostics.logThrottled(
                        "sitekey-isolated-miss",
                        "[Turnstile配置] 隔离回捞未获取到 sitekey (HTTP=$code, 来源=$reason)，2小时后或切网重试",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                nextSitekeyProbeAllowedAtElapsed = SystemClock.elapsedRealtime() + 2 * 3_600_000L
                diagnostics.logThrottled(
                    "sitekey-isolated-err",
                    "[Turnstile配置] 隔离回捞异常 (${error.javaClass.simpleName}, 来源=$reason)，2小时后或切网重试",
                )
            } finally {
                sitekeyProbeInFlight.set(false)
            }
        }
    }

    /**
     * 收到非显式退出路径（涵盖 OkHttp 与 GeckoView）携带的当前 `_t` 删除指令时，
     * 按 tokenHash 去抖单飞，先等待 1.5s 让令牌轮换与子站 SSO 握手落定，再连续两次（间隔 2s）
     * 通过独立 `/session/current.json` 探针复核服务端真实登录态；仅连续两次明确确认未登录时才清除本地 `_t`。
     */
    fun scheduleDeferredSessionVerification(
        expectedGeneration: Long,
        sentTokenHash: String,
        triggerSource: String,
        triggerPath: String,
    ) {
        val store = sessionStore ?: return
        val clientProvider = httpClientProvider ?: return
        if (sentTokenHash.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (lastDeferredSessionVerifyTokenHash == sentTokenHash &&
            lastDeferredSessionVerifyAt > 0L &&
            now - lastDeferredSessionVerifyAt < 30_000L
        ) return
        if (!deferredSessionVerifyInFlight.compareAndSet(false, true)) return
        val expectedUserId = store.currentUserId()

        deferredSessionVerifyScope.launch {
            suspend fun stillCurrent(): Boolean {
                if (store.sessionChanging || store.sessionGeneration != expectedGeneration) return false
                if (expectedUserId > 0L && store.currentUserId() != expectedUserId) return false
                val currentToken = withContext(Dispatchers.Main) {
                    store.syncFromWebView()[Config.SESSION_COOKIE]
                }
                return !currentToken.isNullOrBlank() && SessionStore.authTokenHash(currentToken) == sentTokenHash
            }

            try {
                // 留出 Discourse 令牌轮换或 Connect SSO 跳转落定窗口，避免拿握手中间态误判会话失效。
                delay(1_500L)
                if (!stillCurrent()) {
                    diagnostics.log("[会话状态] 二次核验跳过：当前 _t 已轮换或账号已切换，保留当前会话")
                    return@launch
                }

                val probeClient = clientProvider().newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .retryOnConnectionFailure(false)
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()
                val probeReq = Request.Builder()
                    .url("${Config.BASE_URL}$DEFAULT_VERIFY_PROBE_PATH")
                    .tag(
                        ActiveSessionRequest::class.java,
                        ActiveSessionRequest(expectedGeneration, isSessionDeletionProbe = true),
                    )
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()

                var confirmedCount = 0
                var lastConfirmedCode = 0
                for (attempt in 0 until 2) {
                    if (!stillCurrent()) {
                        diagnostics.log("[会话状态] 二次核验跳过：当前 _t 已轮换或账号已切换，保留当前会话")
                        return@launch
                    }
                    if (isRateLimitCoolingDown() || store.isClearanceRecoveryInProgress() || challengeCircuitRemainingMs() > 0L) {
                        diagnostics.log("[会话状态] 二次核验暂缓(限流或安全验证进行中)，保守保留当前 _t")
                        return@launch
                    }

                    val probeResult = getSemaphore.withPermit {
                        if (store.sessionChanging || store.sessionGeneration != expectedGeneration) return@withPermit null
                        probeClient.newCall(probeReq).execute().use { resp ->
                            val body = resp.body?.string().orEmpty()
                            val challenged = ChallengeDetector.isChallenge(
                                resp.code,
                                resp.header("cf-mitigated"),
                                body,
                                resp.header("Content-Type"),
                            ) ||
                                ChallengeDetector.isChallenge429(resp.code, resp.header("cf-mitigated"), body)
                            Triple(resp.code, challenged, body)
                        }
                    } ?: return@launch

                    val (code, challenged, body) = probeResult
                    if (code == 429 || challenged || code in 500..599 || code in 300..399) {
                        diagnostics.log("[会话状态] 二次核验无确定结论(HTTP $code, challenged=$challenged)，保守保留本地 _t")
                        return@launch
                    }

                    when (code) {
                        200 -> {
                            val rootObj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                            if (rootObj == null) {
                                diagnostics.log("[会话状态] 二次核验响应非 JSON(HTTP 200)，保守保留本地 _t")
                                return@launch
                            }
                            val userObj = rootObj["current_user"] as? JsonObject
                            val uid = userObj?.get("id")?.jsonPrimitive?.longOrNull ?: 0L
                            val uname = userObj?.get("username")?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (uid > 0L) {
                                if (expectedUserId <= 0L || uid == expectedUserId) {
                                    diagnostics.log(
                                        "[会话状态] 二次核验确认登录态仍然有效(uid=$uid, user=$uname)，" +
                                            "已阻止 $triggerSource ($triggerPath) 误删 _t",
                                    )
                                } else {
                                    diagnostics.log(
                                        "[会话状态] 二次核验账号不一致(expected=$expectedUserId, actual=$uid)，保守保留凭据交由常规对账处理",
                                    )
                                }
                                return@launch
                            }
                            confirmedCount++
                            lastConfirmedCode = code
                        }
                        404 -> {
                            confirmedCount++
                            lastConfirmedCode = code
                        }
                        401, 403 -> {
                            if (isNotLoggedIn403(body)) {
                                confirmedCount++
                                lastConfirmedCode = code
                            } else {
                                diagnostics.log("[会话状态] 二次核验遇非未登录 HTTP $code，保守保留本地 _t")
                                return@launch
                            }
                        }
                        else -> {
                            diagnostics.log("[会话状态] 二次核验遇未知状态 HTTP $code，保守保留本地 _t")
                            return@launch
                        }
                    }

                    if (attempt == 0) {
                        delay(2_000L)
                    }
                }

                if (confirmedCount < 2) return@launch
                withContext(Dispatchers.Main) {
                    if (store.sessionChanging || store.sessionGeneration != expectedGeneration) return@withContext
                    if (expectedUserId > 0L && store.currentUserId() != expectedUserId) return@withContext
                    val latestToken = store.syncFromWebView()[Config.SESSION_COOKIE]
                    when {
                        !latestToken.isNullOrBlank() && SessionStore.authTokenHash(latestToken) == sentTokenHash -> {
                            store.noteRejectedAuthToken(sentTokenHash, store.currentUserId(), expectedGeneration)
                            store.clearSessionCookie(
                                "二次核验连续2次确认 /session/current.json 服务端已注销(HTTP $lastConfirmedCode, 触发=$triggerSource $triggerPath)",
                            )
                        }
                        latestToken.isNullOrBlank() -> {
                            diagnostics.log(
                                "[会话状态] 二次核验连续2次确认服务端已注销 _t (HTTP $lastConfirmedCode, 触发=$triggerSource $triggerPath)",
                            )
                        }
                        else -> {
                            diagnostics.log("[会话状态] 二次核验返回后本地 _t 已换新，放弃清理")
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                diagnostics.log("[会话状态] 二次核验异常(${error.javaClass.simpleName})，保守保留本地 _t")
            } finally {
                lastDeferredSessionVerifyTokenHash = sentTokenHash
                lastDeferredSessionVerifyAt = SystemClock.elapsedRealtime()
                deferredSessionVerifyInFlight.set(false)
            }
        }
    }

    /** 429 冷却期间，后台任务应直接退让，不能把限流误当作需要过盾。 */
    fun isRateLimitCoolingDown(): Boolean = Companion.isRateLimitCoolingDown()

    fun isNonChallengeRateLimitCoolingDown(): Boolean = Companion.isNonChallengeRateLimitCoolingDown()

    suspend fun fetchMiniApps(query: String = "", page: Int = 0, sort: MiniAppSort = MiniAppSort.Latest): MiniAppDirectoryPage {
        require(page >= 0)
        val keyword = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        return MiniAppDirectoryPage.parse(
            objectRequest("/mini-app-api/apps.json?sort=${sort.apiValue}&q=$keyword&page=$page&favorite=${sort.favorite}"),
            page,
        )
    }

    suspend fun fetchMiniAppInfo(id: String, present: Boolean = true): MiniAppEntry? {
        require(MiniAppEntry.idFromUrl("${Config.BASE_URL}/apps/$id") == id)
        val app = objectRequest("/mini-app-api/public/$id/info", present = present)["app"] as? JsonObject ?: return null
        return MiniAppEntry.fromJson(app)?.takeIf { it.id == id }
    }

    /** 后台静默预取（首楼摘要、新话题探测）撞盾后的退避期内，这类请求一律不发。 */
    fun isSilentPrefetchBackingOff(): Boolean =
        SystemClock.elapsedRealtime() < silentPrefetchBackoffUntil

    /**
     * 后台静默预取撞到 CF 挑战/403 时进入退避，返回是否命中。
     *
     * 逐个话题连拉 /t/{id}/1.json 是典型的爬取特征，撞盾后若继续换下一个 ID 或回退 /raw，
     * 只会把同一枚 cf_clearance 的风险分越推越高，连带前台正常浏览也被挑战。
     */
    fun enterSilentPrefetchBackoff(error: Throwable): Boolean {
        val challenged = error is NeedsInteractiveVerification ||
            (error is HttpStatusException && error.status == 403) ||
            (error is RateLimitException && isChallengeOnlyRateLimitCoolingDown())
        if (!challenged) return false
        val wasBackingOff = isSilentPrefetchBackingOff()
        silentPrefetchBackoffUntil = SystemClock.elapsedRealtime() + SILENT_PREFETCH_BACKOFF_MS
        if (!wasBackingOff) {
            diagnostics.log("后台预取撞盾，暂停摘要预取与新话题探测 ${SILENT_PREFETCH_BACKOFF_MS / 60_000L} 分钟")
        }
        return true
    }

    fun rateLimitRemainingMs(): Long = Companion.rateLimitRemainingMs()

    private fun throwIfRateLimitCoolingDown() {
        val remaining = rateLimitRemainingMs()
        if (remaining > 0L) throw RateLimitException(remaining)
    }

    private fun requestHost(path: String): String = Config.BASE_URL.toHttpUrl().resolve(path)?.host
        ?: throw IllegalArgumentException("请求地址无效")

    private fun checkSiteSession(userId: Long?, generation: Long?) {
        val store = sessionStore ?: return
        if (store.sessionChanging || store.currentUserId() != userId || store.sessionGeneration != generation) {
            throw CancellationException("账号已切换，取消子站请求")
        }
    }

    private fun throwIfSiteCoolingDown(host: String) {
        if (host == Config.HOST) return
        val remaining = synchronized(siteRateLimitedUntil) {
            ((siteRateLimitedUntil[host] ?: 0L) - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }
        if (remaining > 0L) throw RateLimitException(remaining)
    }

    private fun throwIfSubsiteAutoReadBlockedByChallenge(isMainSite: Boolean, present: Boolean, host: String) {
        // CF 速率规则按整个 linux.do 区域计数：主站处于挑战型 429 冷却时子站自动读取一并让行。
        // Discourse 自身的非挑战 429 只管主站应用，不连累子站。
        if (!isMainSite && !present && host.endsWith(".${Config.HOST}")) {
            val remaining = challengeOnlyRateLimitRemainingMs()
            if (remaining > 0L) throw RateLimitException(remaining)
        }
    }

    private fun noteRequestClearanceChallenged(
        value: String,
        path: String,
        usedGeneration: Long = -1L,
        bypassFreshGrace: Boolean = false,
    ) {
        val url = Config.BASE_URL.toHttpUrl().resolve(path) ?: return
        sessionStore?.noteClearanceChallenged(
            value,
            host = url.host,
            source = "request ${url.host}${url.encodedPath}",
            usedGeneration = usedGeneration,
            cfVerified = true,
            bypassFreshGrace = bypassFreshGrace,
        )
    }

    /** 授权成功后的数据请求若仅被短暂调度冷却拦住，等待一次即可，无需再次授权。 */
    suspend fun <T> readAfterShortCooldown(read: suspend () -> T): T {
        val userId = sessionStore?.currentUserId()
        val generation = sessionStore?.sessionGeneration
        checkSiteSession(userId, generation)
        return try {
            read().also { checkSiteSession(userId, generation) }
        } catch (limited: RateLimitException) {
            if (limited.retryAfterMs !in 1L..15_000L) throw limited
            delay(limited.retryAfterMs)
            checkSiteSession(userId, generation)
            read().also { checkSiteSession(userId, generation) }
        }
    }

    fun clearTimingsCache() {
        Companion.clearTimingsCache(sessionStore?.currentUserId())
    }

    private fun enterRateLimitCooldown(
        path: String,
        retryAfterSeconds: Long? = null,
        cfChallenge: Boolean = false,
        requestRound: Long = -1L,
        requestGeneration: Long = -1L,
        receivedAtElapsedMs: Long = 0L,
    ): RateLimitException {
        val host = requestHost(path)
        if (host != Config.HOST) {
            val cooldownMs = HttpHeaderUtils.rateLimitCooldownMs(retryAfterSeconds, RATE_LIMIT_COOLDOWN_MS)
            val now = SystemClock.elapsedRealtime()
            val origin = if (receivedAtElapsedMs in 1L..now) receivedAtElapsedMs else now
            val remaining = synchronized(siteRateLimitedUntil) {
                val until = maxOf(siteRateLimitedUntil[host] ?: 0L, origin + cooldownMs)
                siteRateLimitedUntil[host] = until
                (until - now).coerceAtLeast(0L)
            }
            diagnostics.log("子站限流(${if (cfChallenge) "CF质询" else "429"}): $host，暂停该站请求 ${(remaining + 999L) / 1_000L}s")
            return RateLimitException(remaining, round = requestRound, sessionGeneration = requestGeneration, receivedAtElapsedMs = origin, alreadyRecorded = true)
        }
        val remaining = Companion.enterRateLimitCooldown(
            path = path,
            retryAfterSeconds = retryAfterSeconds,
            sessionStore = sessionStore,
            cfChallenge = cfChallenge,
            requestRound = requestRound,
            requestGeneration = requestGeneration,
            receivedAtElapsedMs = receivedAtElapsedMs,
        )
        val kind = if (cfChallenge) "CF质询" else "429"
        if (remaining > 0L) {
            diagnostics.log(
                "服务端限流($kind): $path，暂停自动网络请求 ${remaining / 1_000L}s，" +
                    "后台池惩罚 ${ApiQuotaPool.UNREAD_POLL.penaltyRemainingMs() / 1_000L}s",
            )
        } else {
            diagnostics.log("服务端限流($kind)迟到旧响应: $path，归属旧轮次且已恢复，不重开冷却")
        }
        return RateLimitException(
            retryAfterMs = remaining,
            round = requestRound,
            sessionGeneration = requestGeneration,
            receivedAtElapsedMs = receivedAtElapsedMs,
            alreadyRecorded = true,
        )
    }

    /** 主站速率型 429 挑战：递增冷却 + 轻提示，凭据保留；提前手动探测失败不升档不计熔断，只保留原倒计时。 */
    private fun enterChallenge429Cooldown(
        path: String,
        retryAfterSeconds: Long?,
        sentClearanceFp: String = "-",
        requestRound: Long = -1L,
        requestGeneration: Long = -1L,
        receivedAtElapsedMs: Long = 0L,
    ): RateLimitException {
        if (requestHost(path) != Config.HOST) {
            return enterRateLimitCooldown(
                path = path,
                retryAfterSeconds = retryAfterSeconds,
                cfChallenge = true,
                requestRound = requestRound,
                requestGeneration = requestGeneration,
                receivedAtElapsedMs = receivedAtElapsedMs,
            )
        }
        val (remaining, streak, rotated, earlyProbeRetry) = Companion.enterChallenge429Cooldown(
            path = path,
            retryAfterSeconds = retryAfterSeconds,
            sessionStore = sessionStore,
            requestRound = requestRound,
            requestGeneration = requestGeneration,
            receivedAtElapsedMs = receivedAtElapsedMs,
        )
        if (remaining <= 0L) {
            diagnostics.log("429 速率挑战迟到旧响应: $path，已恢复或跨会话，不重开冷却")
        } else {
            val browserAgeMs = ApiQuotaPool.sinceInAppBrowserClosedMs()
            val browserTag = when {
                browserAgeMs == 0L -> "，内置浏览器打开中"
                browserAgeMs in 1L..179_999L -> "，距闭浏览器 ${browserAgeMs / 1_000L}s"
                else -> ""
            }
            val zoneTag = " | 30s请求=${org.linuxdo.android.net.ZoneRequestLedger.summary(30_000L)}$browserTag"
            when {
                earlyProbeRetry -> {
                    diagnostics.log("429 提前探测仍被挑战: $path，不升档不计熔断，继续剩余冷却 ${(remaining + 999L) / 1_000L}s$zoneTag")
                }
                rotated -> {
                    // 第三个返回值表示本次进入（或重新进入）熔断：挑战型 429 不再换线（换 Anycast 节点不改变出口 IP，实测无效）。
                    diagnostics.log("429 速率挑战(第 $streak 次): $path，熔断（${CHALLENGE_CIRCUIT_WINDOW_MS / 60_000L} 分钟内多次挑战或熔断期探测仍被挑战），" +
                        "暂停全部自动请求 ${(remaining + 999L) / 1_000L}s，仅允许用户每 ${CHALLENGE_CIRCUIT_MANUAL_PROBE_INTERVAL_MS / 1_000L}s 手动重试一次$zoneTag")
                }
                else -> {
                    diagnostics.log("429 速率挑战(第 $streak 次): $path，保留 cf_clearance，递增冷却 ${(remaining + 999L) / 1_000L}s 后自愈$zoneTag")
                }
            }
        }
        return RateLimitException(
            retryAfterMs = remaining,
            round = requestRound,
            sessionGeneration = requestGeneration,
            receivedAtElapsedMs = receivedAtElapsedMs,
            alreadyRecorded = true,
        )
    }

    fun resetChallenge429Streak() = Companion.resetChallenge429Streak()

    fun recordBackgroundPollHttpResult(
        path: String,
        status: Int,
        cfMitigated: String?,
        retryAfterSeconds: Long?,
        sentClearanceFp: String,
    ): Long {
        if (status in 200..299) {
            ApiQuotaPool.UNREAD_POLL.onSuccess()
            onBackgroundMainSiteGetSucceeded(sessionStore)
            return 0L
        }
        val challenged = ChallengeDetector.isChallenge429(status, cfMitigated, "") ||
            cfMitigated?.contains("challenge", ignoreCase = true) == true
        if (status == 429) {
            val ex = if (challenged) {
                enterChallenge429Cooldown(
                    path = path,
                    retryAfterSeconds = retryAfterSeconds,
                    sentClearanceFp = sentClearanceFp,
                )
            } else {
                enterRateLimitCooldown(
                    path = path,
                    retryAfterSeconds = retryAfterSeconds,
                    cfChallenge = false,
                )
            }
            return ex.retryAfterMs
        }
        if (challenged && status in listOf(403, 503)) {
            ApiQuotaPool.onServerRateLimited(60_000L, cfChallenge = true)
            return 60_000L
        }
        return 0L
    }

    /**
     * 阅读进度上报复用的 CSRF Token。
     * 写请求本来每次都要先 GET 一次 /session/csrf.json,统计这种可丢弃的请求不值得为此翻倍;
     * 失效(403/挑战)时清空重取即可。
     */
    @Volatile private var cachedCsrfToken: String? = null
    @Volatile private var cachedCsrfGeneration: Long = -1L
    @Volatile private var cachedCsrfUserId: Long = 0L
    @Volatile private var csrfFailureCooldownUntil: Long = 0L
    @Volatile private var csrfFailureGeneration: Long = -1L
    @Volatile private var csrfBootstrapDeferred: CompletableDeferred<String?>? = null
    @Volatile private var csrfBootstrapKey: String = ""
    private val csrfBootstrapLock = Any()
    @Volatile private var preloadedCustomEmojis: Map<String, String> = emptyMap()

    private fun hasAvailableCsrfToken(): Boolean {
        val generation = sessionStore?.sessionGeneration ?: 0L
        val userId = sessionStore?.currentUserId() ?: 0L
        cachedCsrfToken?.takeIf {
            it.isNotBlank() && cachedCsrfGeneration == generation && cachedCsrfUserId == userId
        }?.let { return true }
        if (userId > 0L && !sessionStore?.savedCsrfToken(userId).isNullOrBlank()) return true
        return false
    }

    fun clearCachedCsrfToken() {
        cachedCsrfToken = null
        cachedCsrfGeneration = -1L
        cachedCsrfUserId = 0L
        csrfFailureCooldownUntil = 0L
        sessionStore?.let { store ->
            val uid = store.currentUserId()
            if (uid > 0L) store.saveCsrfToken(uid, null)
        }
    }

    fun resetTimingsCooldown() {
        timingsCooldownUntil = 0L
        csrfFailureCooldownUntil = 0L
    }

    suspend fun refreshCsrf(): String = obtainCsrf(forceRefresh = true)

    /** 自动网络与会话自愈回调 (由 ViewModel 注册) */
    var onAutoHealRequested: (suspend () -> Unit)? = null

    data class Http403Event(val key: String, val timestamp: Long)

    /** 记录 6 分钟滑动窗口内的 403 / 挑战拦截事件以智能触发自愈 */
    private val recent403Events = java.util.Collections.synchronizedList(mutableListOf<Http403Event>())
    private var lastAutoHealAt = 0L

    fun notify403OrChallenged(key: String, reason: String = "") {
        val now = SystemClock.elapsedRealtime()
        synchronized(recent403Events) {
            recent403Events.removeAll { now - it.timestamp > 360_000L }
            recent403Events.add(Http403Event(key, now))
            diagnostics.log("网络监控: 记录 403/挑战事件 (特征: $key, 来源: $reason)")
        }
    }

    /** 分类表全站共用且很少变,整个进程只拉一次。 */
    private var categoryCache: Map<Int, Category>? = null
    private val categoryGate = Mutex()
    private var categoryListCache: List<Category>? = null
    private var tagListCache: List<DiscourseTag>? = null
    private val tagGate = Mutex()
    private val emojiGate = Mutex()
    private var emojiCache: Map<String, String>? = null

    suspend fun emojiUrls(): Map<String, String> {
        emojiCache?.let { return it }
        return emojiGate.withLock {
            emojiCache?.let { return@withLock it }
            val result = mutableMapOf<String, String>()
            preloadedCustomEmojis.forEach { (name, rawUrl) ->
                resolveEmojiCdnUrl(rawUrl)?.let { result[name] = it }
            }
            if (isMainSiteGateBusy()) {
                return@withLock result.toMap()
            }
            fun visit(element: JsonElement) {
                when (element) {
                    is JsonArray -> element.forEach(::visit)
                    is JsonObject -> {
                        val name = element.text("name").ifBlank { element.text("id") }
                        val url = element.text("url")
                        if (name.isNotBlank() && url.isNotBlank()) {
                            resolveEmojiCdnUrl(url)?.let { result[name] = it }
                        }
                        element.values.forEach(::visit)
                    }
                    else -> Unit
                }
            }
            var fetchedRemote = false
            try {
                visit(json.parseToJsonElement(request("/emojis.json", present = false, retryAllowed = false)))
                fetchedRemote = true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error is RateLimitException && !error.alreadyRecorded && !isRateLimitCoolingDown()) {
                    diagnostics.logThrottled("emoji-defer", "表情索引延后加载: 后台窗口繁忙")
                } else {
                    diagnostics.log("表情索引加载失败: ${error.message}")
                }
            }
            result.toMap().also { map ->
                if (fetchedRemote) {
                    emojiCache = map
                }
            }
        }
    }

    private fun resolveEmojiCdnUrl(rawUrl: String): String? = runCatching {
        val resolved = URI(Config.BASE_URL + "/").resolve(rawUrl.trim()).toASCIIString()
        Config.resolveUrlWithCdn(resolved)
    }.getOrNull()

    suspend fun fetchFeed(
        feed: HomeFeedType,
        page: Int,
        awaitCategories: Boolean = true,
        present: Boolean = true,
        order: String? = null,
        ascending: Boolean? = null,
        beforeDispatch: (() -> Unit)? = null,
    ): TopicPage {
        val excludeRead = feed == HomeFeedType.Unread
        val query = buildList {
            add("page=$page")
            if (!order.isNullOrBlank()) add("order=$order")
            if (ascending != null) add("ascending=$ascending")
        }.joinToString("&")
        val path = "${feed.apiPath}?$query"
        val body = request(path, burst = page == 0, present = present, retryAllowed = present, beforeDispatch = beforeDispatch)
        val result = withContext(Dispatchers.Default) {
            toPage(
                response = json.decodeFromString(body),
                awaitCategories = awaitCategories,
                excludeReadUnread = excludeRead,
            )
        }
        return if (feed == HomeFeedType.Latest) result.copy(
            items = result.items.filterNot { it.notificationLevel == TopicNotificationLevel.Muted },
        ) else result
    }

    suspend fun fetchLatest(page: Int, awaitCategories: Boolean = true, present: Boolean = true): TopicPage =
        fetchFeed(HomeFeedType.Latest, page, awaitCategories, present = present)

    /**
     * 按 topic_ids 批量静默获取话题最新统计快照（单次最多 20 条，对齐 FluxDO getTopicsByIds）。
     * 固定走 present = false 后台读轨道，不自动重试、不触发交互式安全验证弹窗。
     */
    suspend fun fetchTopicsByIds(
        topicIds: List<Long>,
        beforeDispatch: (() -> Unit)? = null,
    ): List<Topic> {
        val ids = topicIds.filter { it > 0L }.distinct().take(20)
        if (ids.isEmpty()) return emptyList()
        val joined = ids.joinToString(",")
        val body = request(
            "/latest.json?topic_ids=$joined",
            burst = false,
            present = false,
            retryAllowed = false,
            beforeDispatch = beforeDispatch,
        )
        return withContext(Dispatchers.Default) {
            json.decodeFromString<TopicListResponse>(body).topicList.topics
        }
    }

    suspend fun fetchCategoryTopics(
        slug: String,
        categoryId: Int,
        page: Int,
        present: Boolean = true,
        order: String? = null,
        ascending: Boolean? = null,
        beforeDispatch: (() -> Unit)? = null,
    ): TopicPage {
        val query = buildList {
            add("page=$page")
            if (!order.isNullOrBlank()) add("order=$order")
            if (ascending != null) add("ascending=$ascending")
        }.joinToString("&")
        val body = request(
            "/c/${encode(slug.ifBlank { "category" })}/$categoryId.json?$query",
            burst = page == 0,
            present = present,
            retryAllowed = present,
            beforeDispatch = beforeDispatch,
        )
        return withContext(Dispatchers.Default) {
            toPage(
                json.decodeFromString(body),
                awaitCategories = false,
            )
        }
    }

    suspend fun fetchUserCreatedTopics(username: String, page: Int): TopicPage =
        toPage(json.decodeFromString(request("/topics/created-by/${encode(username)}.json?page=$page", burst = page == 0)), awaitCategories = false)

    suspend fun fetchUserBookmarks(username: String, page: Int): TopicPage {
        val userPath = encode(username)
        val pageQuery = if (page > 0) "&page=$page" else ""
        val root = objectRequest("/u/$userPath/bookmarks.json?q=$pageQuery", burst = page == 0)
        val listObj = root["user_bookmark_list"] as? JsonObject
        val bookmarks = listObj?.objects("bookmarks") ?: root.objects("bookmarks")
        val moreUrl = listObj?.text("more_bookmarks_url").orEmpty().ifBlank { root.text("more_bookmarks_url") }
        val known = categoryCache ?: categories()

        val items = bookmarks.mapNotNull { bm ->
            val target = bookmarkTarget(bm) ?: return@mapNotNull null
            val topicId = target.topicId

            val rawTitle = bm.text("title").ifBlank { bm.text("fancy_title") }.ifBlank { bm.text("name") }
            val title = Jsoup.parseBodyFragment(rawTitle).text().ifBlank { "已收藏话题" }
            val slug = bm.text("slug").ifBlank { "topic" }
            val highest = bm.text("highest_post_number").toIntOrNull()
            val linked = target.postNumber
            val postsCount = bm.text("posts_count").toIntOrNull() ?: highest ?: linked ?: 1
            val replyCount = bm.text("reply_count").toIntOrNull() ?: (postsCount - 1).coerceAtLeast(0)
            val categoryId = bm.text("category_id").toIntOrNull()

            val userObj = (bm["user"] as? JsonObject) ?: (bm["post_user"] as? JsonObject)
            val author = userObj?.text("username")?.takeIf { it.isNotBlank() }
                ?: bm.text("username").ifBlank { bm.text("post_username") }.ifBlank { null }
            val authorName = userObj?.text("name")?.takeIf { it.isNotBlank() }
                ?: bm.text("name").ifBlank { null }
            val animAvatar = userObj?.text("animated_avatar")?.takeIf { it.isNotBlank() }
                ?: bm.text("animated_avatar").ifBlank { null }
            val avatar = userObj?.text("avatar_template")?.takeIf { it.isNotBlank() }
                ?: bm.text("avatar_template").ifBlank { bm.text("post_user_avatar_template") }

            val createdAt = bm.text("created_at")
            val bumpedAt = bm.text("bumped_at").ifBlank { bm.text("updated_at").ifBlank { createdAt } }
            val excerpt = Jsoup.parseBodyFragment(bm.text("excerpt").ifBlank { bm.text("cooked") }).text()
            val tags = (bm["tags"] as? JsonArray).orEmpty().mapNotNull { elem ->
                (elem as? JsonPrimitive)?.contentOrNull
                    ?: (elem as? JsonObject)?.text("name")?.takeIf { it.isNotBlank() }
            }

            val cachedLevel = sessionStore?.getTopicNotificationLevel(topicId)
            val notificationLevel = cachedLevel?.let { TopicNotificationLevel.fromCode(it) }

            TopicListItem(
                topic = Topic(
                    id = topicId,
                    title = title,
                    slug = slug,
                    postsCount = postsCount,
                    replyCount = replyCount,
                    createdAt = createdAt,
                    lastPostedAt = bumpedAt,
                    bumpedAt = bumpedAt,
                    categoryId = categoryId,
                    excerpt = excerpt,
                    tags = tags,
                ),
                authorUsername = author,
                authorName = authorName,
                avatarUrl = avatarUrlOf(avatar, animAvatar, size = 64),
                staticAvatarUrl = avatarUrlOf(avatar, null, size = 64),
                category = categoryId?.let { known[it] },
                trustLevel = null,
                notificationLevel = notificationLevel,
                bookmarkId = target.bookmarkId,
                targetPostNumber = linked,
            )
        }.distinctBy { it.listKey }

        return TopicPage(
            items = items,
            hasMore = moreUrl.isNotBlank() && items.isNotEmpty(),
        )
    }

    suspend fun fetchTopic(
        id: Long,
        postNumber: Int? = null,
        burst: Boolean = false,
        trackVisit: Boolean = true,
        present: Boolean = true,
    ): TopicDetail {
        val position = postNumber?.takeIf { it > 1 }?.let { "/$it" }.orEmpty()
        val body = request("/t/$id$position.json?track_visit=${present && trackVisit}",
            burst = burst, present = present, retryAllowed = present)
        val detail = withContext(Dispatchers.Default) {
            json.decodeFromString<TopicDetail>(body).also { detail ->
                detail.postStream.posts.forEach { post ->
                    AvatarCache.record(post.username, post.animatedAvatar)
                }
                detail.postStream.posts.firstOrNull { it.postNumber == 1 }?.let { firstPost ->
                    val rawDoc = Jsoup.parseBodyFragment(firstPost.cooked).apply {
                        select("aside.quote").remove()
                    }
                    fun org.jsoup.nodes.Element.isValidCoverImg(): Boolean {
                        val src = attr("src")
                        val lowerSrc = src.lowercase()
                        return !hasClass("emoji") &&
                            !hasClass("avatar") &&
                            !hasClass("site-icon") &&
                            !hasClass("d-icon") &&
                            !hasClass("hashtag-icon") &&
                            !src.contains("/user_avatar/") &&
                            !src.contains("/images/emoji/") &&
                            !lowerSrc.substringBefore('?').endsWith(".svg") &&
                            (src.startsWith("http") || src.startsWith("/") || src.startsWith("//"))
                    }
                    fun resolveImgSrc(src: String): String {
                        val resolved = when {
                            src.startsWith("//") -> "https:$src"
                            src.startsWith("/") -> "${Config.BASE_URL}$src"
                            else -> src
                        }
                        return Config.resolveUrlWithCdn(resolved)
                    }
                    val publicDoc = rawDoc.clone().apply {
                        select("details, .spoiler, .spoiled, .spoiler-blurred").remove()
                    }
                    val publicImg = publicDoc.select("img").firstOrNull { it.isValidCoverImg() }
                    val spoilerImg = if (publicImg == null) {
                        rawDoc.select(".spoiler img, .spoiled img, .spoiler-blurred img")
                            .firstOrNull { img ->
                                img.parents().none { it.normalName() == "details" } && img.isValidCoverImg()
                            }
                    } else null
                    val hasDetailsImg = if (publicImg == null && spoilerImg == null) {
                        rawDoc.select("details img").any { it.isValidCoverImg() }
                    } else false
                    val (coverUrl, coverVisibility) = when {
                        publicImg != null -> resolveImgSrc(publicImg.attr("src")) to TopicOpStore.COVER_PUBLIC
                        spoilerImg != null -> resolveImgSrc(spoilerImg.attr("src")) to TopicOpStore.COVER_BLURRED_SPOILER
                        hasDetailsImg -> null to TopicOpStore.COVER_HIDDEN_DETAILS
                        else -> null to TopicOpStore.COVER_PUBLIC
                    }
                    publicDoc.select(".lightbox-wrapper, .lightbox, .meta, .informations, .filename, img, svg, video, audio").remove()
                    val plainText = publicDoc.text().trim()
                    ExcerptCache.record(detail.id, plainText, coverUrl, coverVisibility)
                }
            }
        }
        if (present && trackVisit && detail.id > 0L && detail.archetype != "private_message") {
            scheduleTopicPageviewBeacon(detail.id)
        }
        return detail
    }

    private val prefetchingIds = java.util.Collections.synchronizedSet(mutableSetOf<Long>())


    private suspend fun fetchRawOp(topicId: Long, beforeDispatch: () -> Unit): Triple<String?, String?, Int> {
        // 不带楼层号的 /raw/{id} 会导出整篇话题；重试只由预览调度器统一计量。
        val raw = request("/raw/$topicId/1", present = false, retryAllowed = false, beforeDispatch = beforeDispatch)
        return withContext(Dispatchers.Default) {
            val withoutHidden = raw
                .replace(Regex("""(?is)\[details[^\]]*].*?\[/details]|<details\b[^>]*>.*?</details>"""), " ")
                .replace(Regex("""(?is)\[spoiler].*?\[/spoiler]"""), " ")
            val plainText = rawExcerptToPlainText(withoutHidden).take(150).takeIf { it.isNotEmpty() }
            val (coverUrl, coverVisibility) = extractMarkdownCover(raw)
            Triple(plainText, coverUrl, coverVisibility)
        }
    }

    private fun extractMarkdownCover(raw: String): Pair<String?, Int> {
        val withoutQuotes = raw.replace(Regex("""(?is)\[quote[^\]]*].*?\[/quote]"""), " ")
        val detailsRegex = Regex("""(?is)\[details[^\]]*].*?\[/details]|<details\b[^>]*>.*?</details>""")
        val spoilerRegex = Regex("""(?is)\[spoiler].*?\[/spoiler]|<(span|div)\b[^>]*class=["'][^"']*\bspoiler(?:-blurred)?\b[^"']*["'][^>]*>.*?</\1>""")
        val publicRaw = withoutQuotes.replace(detailsRegex, " ").replace(spoilerRegex, " ")
        extractMarkdownFirstImage(publicRaw)?.let { return it to TopicOpStore.COVER_PUBLIC }

        val nonDetailsRaw = withoutQuotes.replace(detailsRegex, " ")
        val spoilerCandidate = spoilerRegex.findAll(nonDetailsRaw)
            .mapNotNull { extractMarkdownFirstImage(it.value) }
            .firstOrNull()
        if (spoilerCandidate != null) return spoilerCandidate to TopicOpStore.COVER_BLURRED_SPOILER

        val hasDetailsImage = detailsRegex.findAll(withoutQuotes).any { extractMarkdownFirstImage(it.value) != null }
        if (hasDetailsImage) return null to TopicOpStore.COVER_HIDDEN_DETAILS
        return null to TopicOpStore.COVER_PUBLIC
    }

    private fun extractMarkdownFirstImage(raw: String): String? {
        val mdMatch = Regex("""!\[[^\]]*]\((https?://[^)\s]+|/uploads/[^)\s]+|upload://[^)\s]+)""").find(raw)
        if (mdMatch != null) {
            val url = mdMatch.groupValues[1]
            if (url.startsWith("upload://")) return "${Config.BASE_URL}/uploads/short-url/${url.removePrefix("upload://")}"
            val resolved = if (url.startsWith("/")) "${Config.BASE_URL}$url" else url
            return Config.resolveUrlWithCdn(resolved)
        }
        val htmlMatch = Regex("""<img\b[^>]*src=["'](https?://[^"'\s]+|/uploads/[^"'\s]+)["']""", RegexOption.IGNORE_CASE).find(raw)
        if (htmlMatch != null) {
            val url = htmlMatch.groupValues[1]
            val resolved = if (url.startsWith("/")) "${Config.BASE_URL}$url" else url
            return Config.resolveUrlWithCdn(resolved)
        }
        return null
    }

    /**
     * 单次首楼请求返回明确结果；是否重试交给持有可见性和总预算的调用方。
     */
    internal suspend fun prefetchExcerpt(topicId: Long, beforeDispatch: () -> Unit = {}): ExcerptFetchResult {
        if (topicId <= 0L) return ExcerptFetchResult(ExcerptFetchOutcome.PERMANENT_FAILURE)
        if (ExcerptCache.get(topicId) != null || ExcerptCache.getCoverVisibility(topicId) != null) {
            return ExcerptFetchResult(ExcerptFetchOutcome.COMPLETE)
        }
        if (isSilentPrefetchBackingOff() || isRateLimitCoolingDown()) return ExcerptFetchResult(ExcerptFetchOutcome.BLOCKED)
        if (!ApiQuotaPool.EXCERPT_PREFETCH.tryAcquire() || !prefetchingIds.add(topicId)) {
            return ExcerptFetchResult(ExcerptFetchOutcome.DEFERRED, ApiQuotaPool.EXCERPT_PREFETCH.remainingWaitMs().coerceAtLeast(1_000L))
        }
        return try {
            val (plainText, coverUrl, coverVisibility) = fetchRawOp(topicId, beforeDispatch)
            if (!plainText.isNullOrBlank() || !coverUrl.isNullOrBlank() || coverVisibility != TopicOpStore.COVER_PUBLIC) {
                ExcerptCache.record(topicId, plainText, coverUrl, coverVisibility)
            }
            ApiQuotaPool.EXCERPT_PREFETCH.onSuccess()
            ExcerptFetchResult(
                if (plainText == null && coverUrl == null && coverVisibility == TopicOpStore.COVER_PUBLIC) {
                    ExcerptFetchOutcome.EMPTY
                } else {
                    ExcerptFetchOutcome.COMPLETE
                },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val challenged = enterSilentPrefetchBackoff(error)
            val status = when (error) {
                is HttpStatusException -> error.status
                is RateLimitException -> 429
                is NetworkTimeoutException -> 0
                else -> -1
            }
            val retryAfterMs = when (error) {
                is RateLimitException -> error.retryAfterMs
                is HttpStatusException -> error.retryAfterSeconds?.coerceIn(0L, Long.MAX_VALUE / 1_000L)?.times(1_000L) ?: 0L
                else -> 0L
            }
            val outcome = ExcerptFetchOutcome.fromStatus(status, challenged)
            diagnostics.logThrottled("excerpt-result-$status", "预览请求结果: HTTP=$status 处理=$outcome")
            ExcerptFetchResult(outcome, retryAfterMs)
        } finally {
            prefetchingIds.remove(topicId)
        }
    }

    private fun rawExcerptToPlainText(raw: String): String {
        val withoutExportHeader = raw.replace(RAW_EXPORT_HEADER, "")
        val withoutAttachments = withoutExportHeader
            .replace(RAW_ATTACHMENT_MARKDOWN, " ")
            .replace(RAW_ATTACHMENT_PLAIN_LINE, " ")
        val withoutMedia = withoutAttachments
            .replace(Regex("""!\[[^\]]*]\([^)]*\)"""), " ")
            .replace(Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE), " ")
        val withoutLinks = withoutMedia.replace(
            Regex("""\[([^\]]+)]\([^)]*\)"""),
            "${'$'}1",
        )
        val withoutMarkers = withoutLinks
            .replace(Regex("""(?m)^\s{0,3}(?:#{1,6}\s+|>\s*|[-+*]\s+|\d+[.)]\s+)"""), "")
            .replace(Regex("""[`*_~]"""), "")
        return Jsoup.parseBodyFragment(withoutMarkers).text()
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    /** `/raw/{topicId}` 首行是导出元信息，不属于用户正文。 */
    private val RAW_EXPORT_HEADER = Regex(
        """\A\s*[^|\r\n]+\s*\|\s*\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\s+(?:UTC|GMT|[A-Z]{2,5}|[+-]\d{2}:?\d{2})\s*\|\s*#\d+\s*(?:\r?\n)?""",
    )

    /** Discourse 附件 Markdown 与可选的紧随体积行，例如 `[200.txt|attachment](upload://...)\n(2.4 KB)`。 */
    private val RAW_ATTACHMENT_MARKDOWN = Regex(
        """(?is)!?\[[^\]\r\n]*\|attachment]\([^)\r\n]*\)[ \t]*(?:\r?\n[ \t]*\([ \t]*[\d.,]+[ \t]*(?:B|KB|MB|GB|TB)[ \t]*\))?""",
    )

    /** 容错处理被服务端展开过的附件标题行。 */
    private val RAW_ATTACHMENT_PLAIN_LINE = Regex(
        """(?im)^[ \t]*[^\r\n|]{1,200}\|attachment[ \t]*(?:\r?\n[ \t]*\([ \t]*[\d.,]+[ \t]*(?:B|KB|MB|GB|TB)[ \t]*\))?[ \t]*$""",
    )

    /**
     * 上报阅读进度(`POST /topics/timings`),让网页端的未读蓝点消失、总结页的
     * 已读帖子与阅读时长正常增长。只有用户在设置里开启同步开关后才会被调用。
     *
     * 走全局 gate 串行节流。此为可丢弃的统计请求，遇 Cloudflare 挑战或服务异常直接返回 false，
     * 绝不抛异常打断用户正常阅读。
     */
    private var timingsCooldownUntil = 0L
    @Volatile private var timingsPreclearanceDiscardUntil = 0L

    fun readTimingsCooldownRemainingMs(): Long = maxOf(
        rateLimitRemainingMs(),
        timingsCooldownUntil - SystemClock.elapsedRealtime(),
        timingsPreclearanceDiscardUntil - SystemClock.elapsedRealtime(),
        backgroundChallengeQuietRemainingMs(),
        0L,
    )

    /**
     * 路径 B 已证明能过 timings 时置位：A 的 OkHttp 指纹/出口拿着同一枚 cf_clearance 仍会被
     * POST 写规则挑战，继续先打 A 只会每次多吃一个 403，所以后续心跳直接走 B。
     */
    @Volatile private var preferWebViewTimings = false

    /** timings 被 CF 挑战且静默兜底无果，需要请用户手工过盾（由 ViewModel 展示横幅）。 */
    var onTimingsVerificationRequired: ((readProbePath: String?) -> Unit)? = null

    /** timings 重新同步成功，横幅可以收起。 */
    var onTimingsRecovered: (() -> Unit)? = null

    /** 会话接口同步到网页端「启用签名」(see_signatures) 偏好时回调。 */
    var onUserSeeSignaturesSynced: ((userId: Long, enabled: Boolean) -> Unit)? = null

    /** 主站任意接口同步到最新活跃度积分 (gamification_score) 时回调。 */
    var onGamificationScoreSynced: ((username: String, score: Int, updatedAt: Long) -> Unit)? = null

    /** 主站任意权威接口同步到用户信任等级 (trust_level) 时回调。 */
    var onUserTrustLevelSynced: ((username: String, trustLevel: Int, userId: Long?) -> Unit)? = null

    private fun notifyUserTrustLevel(username: String?, trustLevel: Int?, userId: Long? = null) {
        val level = trustLevel?.takeIf { it in 0..4 } ?: return
        val cleanUser = username?.trim()?.removePrefix("@").orEmpty()
        val validId = userId?.takeIf { it > 0L }
        if (cleanUser.isEmpty() && validId == null) return
        if (cleanUser.isNotEmpty()) {
            userCardCache.computeIfPresent(cleanUser.lowercase()) { _, existing ->
                if (existing.trustLevel == level) existing else existing.copy(trustLevel = level)
            }
        }
        onUserTrustLevelSynced?.invoke(cleanUser, level, validId)
    }

    private fun notifyUserTrustLevelFromJson(userObj: JsonObject, fallbackUsername: String? = null) {
        val level = (userObj["trust_level"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..4 } ?: return
        val uid = (userObj["id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
        val uname = (userObj["username"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackUsername
        notifyUserTrustLevel(uname, level, uid)
    }

    private fun isTimingsGateBusy(): Boolean = Companion.isTimingsGateBusy(sessionStore)

    private fun timingsGateBusyReason(): String = when {
        isClearanceRecovering(sessionStore) -> "发送前正在恢复安全凭据"
        rateLimitRemainingMs() > 0L -> "发送前进入 429 冷却"
        backgroundChallengeQuietRemainingMs() > 0L -> "发送前处于挑战后台静默期"
        else -> "发送前主站通道忙碌"
    }

    private fun markTimingsSynced() {
        timingsCooldownUntil = 0L
        Companion.stepDownChallenge429Streak()
        onTimingsRecovered?.invoke()
    }

    /**
     * timings 是可丢弃统计：遇 429（无论速率挑战还是普通限流）只熔断自己，绝不写主站全局冷却，
     * 避免一次后台心跳把前台浏览一起锁死。凭据不判废、不弹验证页。
     */
    private fun fuseTimingsOn429(result: TransportResult, stage: String) {
        val cfChallenge = result.challenged ||
            ChallengeDetector.isChallenge429(result.status, result.cfMitigated, result.body) ||
            isCfChallengeBody(result.body, result.contentType)
        val retryAfterMs = result.retryAfterSeconds?.takeIf { it > 0L }?.coerceAtMost(86_400L)?.times(1_000L) ?: 0L
        val fuseMs = maxOf(retryAfterMs, if (cfChallenge) TIMINGS_CHALLENGE_429_FUSE_MS else TIMINGS_RATE_LIMIT_FUSE_MS)
        timingsCooldownUntil = maxOf(timingsCooldownUntil, SystemClock.elapsedRealtime() + fuseMs)
        if (cfChallenge) {
            Companion.enterBackgroundChallengeQuietWindow(fuseMs)
        }
        diagnostics.log(
            "阅读进度上报遇 429(${if (cfChallenge) "CF速率挑战" else "限流"}, $stage)，仅熔断阅读同步 ${fuseMs / 1_000L}s，主站请求不受影响",
        )
    }

    /** 退出验证页后保留短暂起飞缓冲（替代立即清零），让用户 resume() 的前台读取先单独落地。 */
    fun armPostVerificationRunway(runwayMs: Long) {
        timingsCooldownUntil = SystemClock.elapsedRealtime() + runwayMs
        clearCachedCsrfToken()
        clearGetRevalidateCooldown()
    }

    enum class VerificationProbeOutcome {
        /** 已有冷却尚未结束，本轮没有发出请求，不计入实际探测次数。 */
        DEFERRED,
        /** 站点返回明确的非挑战有效响应（2xx..4xx 且非 429），确认当前通道已放行。 */
        CLEARED,
        /** 仍被 Cloudflare 挑战拦截。 */
        CHALLENGED,
        /** 已尝试请求但暂无法判断：网络失败、超时或服务端异常。 */
        INCONCLUSIVE,
        /** 复核被 429 限流（含速率型挑战）：凭据未必失效，调用方应递增退避后换轻量接口重探。 */
        RATE_LIMITED,
    }

    data class VerificationProbeResult(
        val outcome: VerificationProbeOutcome,
        val status: Int? = null,
        val retryAfterSeconds: Long? = null,
        val detail: String? = null,
    ) {
        val retryAfterMillis: Long
            get() {
                val seconds = (retryAfterSeconds ?: 0L).coerceAtLeast(0L)
                return if (seconds > Long.MAX_VALUE / 1_000L) Long.MAX_VALUE else seconds * 1_000L
            }

        fun retryAtElapsedMillis(now: Long, minimumWaitMs: Long): Long {
            val elapsed = now.coerceAtLeast(0L)
            val waitMs = maxOf(minimumWaitMs.coerceAtLeast(0L), retryAfterMillis)
            return elapsed + waitMs.coerceAtMost(Long.MAX_VALUE - elapsed)
        }
    }

    fun resolveVerificationProbePath(probePath: String?): String {
        val candidate = probePath?.trim().orEmpty()
        return if (candidate.startsWith("/") && !candidate.startsWith("//")) {
            candidate
        } else {
            DEFAULT_VERIFY_PROBE_PATH
        }
    }

    /**
     * 验证页收口后，用 App 实际的请求通道发一个不重验的 GET 复核凭据（优先复核触发本次验证的只读原请求）。
     * 验证页走 Gecko 自己的 DoH/ECH 与 TLS 栈，签发的 cf_clearance 不一定被 CF 认作同一访客；
     * 区分“放行 / 挑战 / 暂时无法判断(0、429、5xx)”，并对 429 落实 Retry-After 与全局限流冷却。
     */
    suspend fun probeClearanceAfterVerification(probePath: String? = null): VerificationProbeResult =
        probeVerificationTarget(probePath = probePath, afterCompletion = true)

    /**
     * 验证页打开期间的旁路探测：App 自己的请求通道对目标只读请求是否已经不再被 Cloudflare 挑战。
     * 用户开了代理 / 切了网络后，出口变化让 CF 直接放行，此时验证页会停在回源 404 或加载失败上，
     * 不能再依赖页面 DOM 标记或 Gecko 新签发凭据来判定完成。
     * 严格遵守 429 冷却，且只有拿到明确非挑战的 2xx..4xx（非 429）响应才判为 CLEARED。
     */
    suspend fun probeAppPathDuringVerification(probePath: String? = null): VerificationProbeResult =
        probeVerificationTarget(probePath = probePath, afterCompletion = false)

    private suspend fun probeVerificationTarget(
        probePath: String?,
        afterCompletion: Boolean,
    ): VerificationProbeResult {
        val userId = sessionStore?.currentUserId()
        val generation = sessionStore?.sessionGeneration
        checkSiteSession(userId, generation)
        val targetPath = resolveVerificationProbePath(probePath)
        val stageLabel = if (afterCompletion) "验证后凭据复核" else "验证页旁路探测"
        if (isRateLimitCoolingDown() || (!afterCompletion && isMainSiteGateBusy())) {
            val remSec = (rateLimitRemainingMs() + 999L) / 1_000L
            diagnostics.logThrottled(
                "verify-probe-cooldown",
                if (remSec > 0L) "$stageLabel: 429 冷却还剩 ${remSec}s，跳过探测 $targetPath"
                else "$stageLabel: 主站正处单探针或低速恢复期，让行跳过旁路探测 $targetPath",
            )
            return VerificationProbeResult(
                VerificationProbeOutcome.DEFERRED,
                detail = if (remSec > 0L) "处于 429 冷却期 (${remSec}s)" else "主站正处恢复让行期",
            )
        }
        val transport = transportProvider()
        val result = try {
            withTimeoutOrNull(VERIFY_PROBE_TIMEOUT_MS) {
                transport.getForVerification(targetPath, present = false)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            checkSiteSession(userId, generation)
            diagnostics.logThrottled(
                "verify-probe-error",
                "$stageLabel(${transport.name}): $targetPath 异常(${error.javaClass.simpleName})，暂无法判断",
            )
            return VerificationProbeResult(
                VerificationProbeOutcome.INCONCLUSIVE,
                detail = "网络请求异常 (${error.javaClass.simpleName})",
            )
        }
        checkSiteSession(userId, generation)
        if (result == null) {
            diagnostics.logThrottled("verify-probe-timeout", "$stageLabel(${transport.name}): $targetPath 探测超时，继续等待")
            return VerificationProbeResult(
                VerificationProbeOutcome.INCONCLUSIVE,
                detail = "复核请求超时 (${VERIFY_PROBE_TIMEOUT_MS / 1_000L}s)",
            )
        }
        diagnostics.recordStatus(transport.name, result.status, targetPath)
        val challenge429 = result.status == 429 && (
            result.challenged ||
                ChallengeDetector.isChallenge429(result.status, result.cfMitigated, result.body) ||
                isCfChallengeBody(result.body, result.contentType)
            )
        if (result.status == 429) {
            // 速率型挑战只由验证页自身递增退避，不写主站全局冷却；真实业务限流仍需全局退让。
            if (!challenge429) enterRateLimitCooldown(targetPath, result.retryAfterSeconds)
            diagnostics.log("$stageLabel(${transport.name}): $targetPath -> 429(${if (challenge429) "速率挑战" else "限流"})，退避后重探")
            return VerificationProbeResult(
                VerificationProbeOutcome.RATE_LIMITED,
                result.status,
                result.retryAfterSeconds,
                detail = if (challenge429) "Cloudflare 速率限制 (HTTP 429)" else "站点请求限流 (HTTP 429)",
            )
        } else if (isRateLimitCoolingDown()) {
            // 探测在途时其他请求也可能收到 429，不能用本次 200 提前解除它的冷却。
            return VerificationProbeResult(
                VerificationProbeOutcome.INCONCLUSIVE,
                result.status,
                result.retryAfterSeconds,
                detail = "当前处于 429 限流冷却等待期",
            )
        }
        if (result.challenged) {
            if (afterCompletion) {
                diagnostics.log("$stageLabel(${transport.name}): $targetPath -> ${result.status} challenged=true")
            } else {
                diagnostics.logThrottled(
                    "verify-app-path-probe",
                    "$stageLabel(${transport.name}): $targetPath -> ${result.status} challenged=true，继续等待验证页",
                )
            }
            return VerificationProbeResult(
                VerificationProbeOutcome.CHALLENGED,
                result.status,
                result.retryAfterSeconds,
                detail = "HTTP ${result.status} 安全验证拦截",
            )
        }
        if (result.status in 200..499) {
            diagnostics.log("$stageLabel(${transport.name}): $targetPath -> ${result.status}，已放行")
            return VerificationProbeResult(VerificationProbeOutcome.CLEARED, result.status)
        }
        diagnostics.logThrottled(
            "verify-probe-inconclusive",
            "$stageLabel(${transport.name}): $targetPath -> ${result.status} challenged=false，暂无法判断",
        )
        val failureDetail = if (result.status == 0) {
            val summary = result.body.lineSequence().firstOrNull()?.trim()?.take(48).orEmpty()
            if (summary.isNotBlank()) "网络连接失败 ($summary)" else "网络连接中断或超时"
        } else {
            "源站服务异常 (HTTP ${result.status})"
        }
        return VerificationProbeResult(
            VerificationProbeOutcome.INCONCLUSIVE,
            result.status,
            result.retryAfterSeconds,
            detail = failureDetail,
        )
    }

    /** 阅读同步触发的手工过盾完成后调用：下一次心跳优先走 WebView 网络栈（起飞缓冲由 [armPostVerificationRunway] 统一设置）。 */
    fun onManualVerificationCompleted() {
        preferWebViewTimings = true
        pvCooldownUntilElapsed = 0L
        pvFailureStreak = 0
        clearCachedCsrfToken()
    }

    /**
     * Discourse v2026.12.0+ (PR #46794) 浏览统计信标 (`POST /srv/pv`)。
     * 进帖请求成功后异步延迟投递，0ms 阻塞详情渲染；遇 403/429 仅局部退避，绝不触发主站全局冷却或判废 cf_clearance。
     */
    private fun scheduleTopicPageviewBeacon(topicId: Long) {
        val store = sessionStore ?: return
        val userId = store.currentUserId()
        val generation = store.sessionGeneration
        if (topicId <= 0L || userId <= 0L || store.sessionChanging) return
        if (isRateLimitCoolingDown() || SystemClock.elapsedRealtime() < pvCooldownUntilElapsed) return

        val utcDate = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        val dedupKey = "$userId:$utcDate:$topicId"
        if (isTopicPageviewReported(dedupKey)) return
        if (inFlightPvTopics.putIfAbsent(dedupKey, true) != null) return

        pageviewBeaconScope.launch {
            try {
                delay(PV_INITIAL_DELAY_MS)
                if (store.sessionChanging || store.sessionGeneration != generation || store.currentUserId() != userId) {
                    return@launch
                }
                if (isRateLimitCoolingDown() || isMainSiteGateBusy() || isClearanceRecovering(store) ||
                    !hasAvailableCsrfToken() ||
                    org.linuxdo.android.net.ZoneRequestLedger.recentApiCount(31_200L) >= 4
                ) return@launch
                if (SystemClock.elapsedRealtime() < pvCooldownUntilElapsed) return@launch
                if (isTopicPageviewReported(dedupKey)) return@launch
                if (preclearanceWaiter?.invoke(15_000L) ==
                    org.linuxdo.android.net.BrowserSession.PreclearanceWaitOutcome.FAILED_OR_TIMEOUT
                ) {
                    diagnostics.logThrottled(
                        "pv-preclearance-drop",
                        "[诊断] 话题浏览信标让行切网预签超时，静默丢弃避免撞 403 (话题 $topicId)",
                    )
                    return@launch
                }
                if (store.sessionChanging || store.sessionGeneration != generation || store.currentUserId() != userId) {
                    return@launch
                }

                val topicUrl = "${Config.BASE_URL}/t/topic/$topicId"
                val payload = org.json.JSONObject()
                    .put("session_id", obtainPvSessionId(userId, generation))
                    .put("url", topicUrl)
                    .put("referrer", "${Config.BASE_URL}/")
                    .put("language", "zh-CN")
                    .put("topic_id", topicId.toString())
                    .put("navigation", true)
                    .toString()

                suspend fun sendBeaconSerialized(transport: Transport): TransportResult? = postGate.withLock {
                    currentCoroutineContext().ensureActive()
                    if (store.sessionChanging || store.sessionGeneration != generation || store.currentUserId() != userId) {
                        return@withLock null
                    }
                    if (isRateLimitCoolingDown() || isMainSiteGateBusy() || isClearanceRecovering(store) ||
                        !hasAvailableCsrfToken() ||
                        org.linuxdo.android.net.ZoneRequestLedger.recentApiCount(31_200L) >= 4
                    ) return@withLock null
                    throttlePost(burst = true)
                    currentCoroutineContext().ensureActive()
                    if (store.sessionChanging || store.sessionGeneration != generation || store.currentUserId() != userId) {
                        return@withLock null
                    }
                    if (isRateLimitCoolingDown() || isMainSiteGateBusy() || isClearanceRecovering(store) ||
                        !hasAvailableCsrfToken() ||
                        org.linuxdo.android.net.ZoneRequestLedger.recentApiCount(31_200L) >= 4
                    ) return@withLock null
                    try {
                        transport.postBeacon(Transport.BEACON_PV_PATH, payload, topicUrl)
                    } finally {
                        markPostCompleted()
                    }
                }

                val primaryTransport = transportProvider()
                val fallbackTransport = fallbackTransportProvider?.invoke()
                    ?.takeIf { it.name != primaryTransport.name }

                var usedTransportName = primaryTransport.name
                var result: TransportResult?
                if (preferWebViewTimings && fallbackTransport != null && fallbackTransport.isReady()) {
                    usedTransportName = fallbackTransport.name
                    result = sendBeaconSerialized(fallbackTransport)
                } else {
                    result = sendBeaconSerialized(primaryTransport)
                    if (result != null && result.status !in 200..299 &&
                        (result.status == 403 || result.challenged) &&
                        fallbackTransport != null && fallbackTransport.isReady()
                    ) {
                        val fallbackResult = sendBeaconSerialized(fallbackTransport)
                        if (fallbackResult != null) {
                            usedTransportName = fallbackTransport.name
                            result = fallbackResult
                        }
                    }
                }

                if (result == null) return@launch
                if (result.status in 200..299) {
                    pvFailureStreak = 0
                    pvCooldownUntilElapsed = 0L
                    recordTopicPageviewReported(dedupKey)
                    diagnostics.recordStatus(usedTransportName, result.status, Transport.BEACON_PV_PATH)
                    diagnostics.log("话题浏览信标已上报($usedTransportName): 话题 $topicId -> HTTP ${result.status}")
                } else if (result.status == 403 || result.status == 429 || result.challenged) {
                    val nextStreak = (pvFailureStreak + 1).coerceAtMost(PV_BACKOFF_STEPS_MS.size)
                    pvFailureStreak = nextStreak
                    val backoffMs = PV_BACKOFF_STEPS_MS[nextStreak - 1]
                    pvCooldownUntilElapsed = SystemClock.elapsedRealtime() + backoffMs
                    diagnostics.recordStatus(usedTransportName, result.status, Transport.BEACON_PV_PATH)
                    diagnostics.logThrottled(
                        "pv-beacon-blocked",
                        "[诊断] 话题浏览信标被拦截($usedTransportName): 话题 $topicId -> HTTP ${result.status} challenged=${result.challenged}，退避 ${backoffMs / 1_000L}s",
                    )
                } else {
                    diagnostics.recordStatus(usedTransportName, result.status, Transport.BEACON_PV_PATH)
                    diagnostics.logThrottled(
                        "pv-beacon-error",
                        "[诊断] 话题浏览信标异常($usedTransportName): 话题 $topicId -> HTTP ${result.status}",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                diagnostics.logThrottled(
                    "pv-beacon-ex",
                    "[诊断] 话题浏览信标异常: ${error.javaClass.simpleName} ${error.message.orEmpty().take(60)}",
                )
            } finally {
                inFlightPvTopics.remove(dedupKey)
            }
        }
    }

    suspend fun recordTopicTimings(
        topicId: Long,
        topicTimeMs: Long,
        postTimesMs: Map<Int, Long>,
        allowLongZoneWait: () -> Boolean = { true },
        isReadingActive: () -> Boolean,
    ): Boolean {
        val generation = sessionStore?.sessionGeneration
        suspend fun ensureReadingActive() {
            currentCoroutineContext().ensureActive()
            if (!isReadingActive() || sessionStore?.sessionChanging == true ||
                generation != sessionStore?.sessionGeneration
            ) throw CancellationException("阅读已暂停或会话已切换")
        }
        ensureReadingActive()
        if (sessionStore?.sessionChanging == true) {
            diagnostics.logThrottled("timings-gate", "[诊断] 阅读进度跳过: 会话切换中")
            return false
        }
        if (topicId <= 0L || topicTimeMs <= 0L) return false
        if (isRateLimitCoolingDown()) {
            diagnostics.logThrottled("timings-gate", "[诊断] 阅读进度跳过: 429 冷却还剩 ${rateLimitRemainingMs() / 1000}s")
            return false
        }
        val now = SystemClock.elapsedRealtime()
        if (now < timingsCooldownUntil) {
            diagnostics.logThrottled("timings-gate", "[诊断] 阅读进度跳过: 熔断冷却还剩 ${(timingsCooldownUntil - now) / 1000}s")
            return false
        }
        val timings = postTimesMs.filter { (number, time) -> number > 0 && time >= TopicReadTracker.MIN_POST_DWELL_MS }
            .mapValues { (_, time) -> time.coerceAtMost(MAX_POST_TIME_MS) }
        val numbers = timings.keys.sorted()
        if (numbers.isEmpty()) {
            diagnostics.log("阅读进度未上报: 话题 $topicId 没有可见楼层")
            return false
        }

        val currentUserId = sessionStore?.currentUserId() ?: 0L

        // 楼层已读不代表后续真实阅读时间重复；只拦截并发批次。
        val requestMarker = Any()
        if (inFlightTimingsTopics.putIfAbsent(topicId, requestMarker) != null) {
            diagnostics.log("阅读进度跳过: 话题 $topicId 已有正在进行的同步任务")
            return false
        }

        suspend fun yieldToSwitchPreclearanceIfNeeded(dropMessage: String): Boolean {
            val waitBudgetMs = if (allowLongZoneWait()) 15_000L else 0L
            val outcome = preclearanceWaiter?.invoke(waitBudgetMs)
                ?: org.linuxdo.android.net.BrowserSession.PreclearanceWaitOutcome.NONE
            ensureReadingActive()
            if (outcome == org.linuxdo.android.net.BrowserSession.PreclearanceWaitOutcome.FAILED_OR_TIMEOUT) {
                timingsPreclearanceDiscardUntil = SystemClock.elapsedRealtime() + 10_000L
                diagnostics.logThrottled("timings-preclearance-drop", dropMessage)
                return false
            }
            return true
        }

        try {
            if (!yieldToSwitchPreclearanceIfNeeded(
                    "[诊断] 阅读进度礼让切网预签超时或未换新票，丢弃本次上报免撞 403 (话题 $topicId)",
                )
            ) {
                return false
            }
            val topicTime = topicTimeMs.coerceAtMost(MAX_TOPIC_TIME_MS)
            // Rails 的嵌套参数写法:timings[楼层号]=停留毫秒数。JSON body 在这个端点上不被认。
            val form = buildString {
                append("topic_id=").append(topicId)
                append("&topic_time=").append(topicTime)
                numbers.forEach { number -> append("&timings%5B").append(number).append("%5D=").append(timings.getValue(number)) }
            }
            val primaryTransport = transportProvider()
            val fallbackTransport = fallbackTransportProvider?.invoke()
                ?.takeIf { it.name != primaryTransport.name }

            suspend fun sendViaFallback(transport: Transport, csrfFallback: String?): TransportResult? = try {
                postGate.withLock {
                    ensureReadingActive()
                    if (isTimingsGateBusy()) return@withLock null
                    throttlePost(burst = true)
                    if (isTimingsGateBusy()) return@withLock null
                    val fallbackCsrf = transport.obtainCsrfToken() ?: csrfFallback ?: return@withLock null
                    ensureReadingActive()
                    try {
                        transport.write("/topics/timings", "POST", form, fallbackCsrf, Transport.FORM_CONTENT_TYPE, present = false)
                    } finally {
                        markPostCompleted()
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                diagnostics.log("[诊断] timings 兜底异常 ${error.javaClass.simpleName}: ${error.message.orEmpty().take(60)}")
                null
            }

            // ── 已验证可用时优先路径 B (WebView fetch) ──
            if (preferWebViewTimings && fallbackTransport != null) {
                val ready = fallbackTransport.isReady()
                if (!ready) {
                    preferWebViewTimings = false
                }
                val preferred = if (ready) sendViaFallback(fallbackTransport, cachedCsrfToken) else null
                ensureReadingActive()
                diagnostics.log(
                    "[诊断] timings 优先路径 B ready=$ready status=${preferred?.status ?: "未发出"} challenged=${preferred?.challenged}" +
                        " body=${preferred?.let { NetDiagnostics.bodyFeatures(it.body) } ?: "-"}",
                )
                when {
                    preferred == null -> Unit
                    preferred.status == 429 -> {
                        fuseTimingsOn429(preferred, "${fallbackTransport.name} 优先")
                        return false
                    }
                    preferred.status in 200..299 -> {
                        markTimingsSynced()
                        recordTopicPostsReported(currentUserId, topicId, numbers)
                        diagnostics.log("阅读进度已同步(${fallbackTransport.name}): 话题 $topicId, ${numbers.size} 层(至 #${numbers.last()}), ${topicTime / 1000}s")
                        return true
                    }
                    preferred.challenged -> {
                        // B 也被挑战：WebView 侧凭据同样失效，回到 A 并请用户重新过盾
                        preferWebViewTimings = false
                        timingsCooldownUntil = SystemClock.elapsedRealtime() + 180_000L
                        diagnostics.log("阅读进度上报未成功(${fallbackTransport.name} 遭 CF 挑战)，进入 3 分钟熔断冷却，等待用户手工验证")
                        notify403OrChallenged("/topics/timings", "timings B CF挑战")
                        onTimingsVerificationRequired?.invoke(null)
                        return false
                    }
                    else -> Unit
                }
            }

            // ── 尝试路径 A (OkHttp) ──
            if (isTimingsGateBusy()) {
                diagnostics.log("[诊断] 阅读进度跳过: ${timingsGateBusyReason()}")
                return false
            }
            val csrfStartedAt = SystemClock.elapsedRealtime()
            val primaryCsrf = cachedCsrf(allowBootstrap = true)
            val csrfElapsedMs = SystemClock.elapsedRealtime() - csrfStartedAt
            if (primaryCsrf.isNullOrBlank()) {
                diagnostics.log("阅读进度未上报: CSRF Token 缺失 (hasCsrf=false)")
                return false
            }

            while (true) {
                ensureReadingActive()
                if (isTimingsGateBusy()) {
                    diagnostics.log("[诊断] 阅读进度跳过: ${timingsGateBusyReason()}")
                    return false
                }
                val zoneWait = org.linuxdo.android.net.ZoneRequestLedger.nextZoneApiWaitMs(
                    present = true,
                    postOAuthActive = postOAuthQuietRemainingMs() > 0L,
                    isSubsite = true,
                )
                if (zoneWait <= 0L) break
                if (!allowLongZoneWait() && zoneWait > 3_500L) {
                    diagnostics.log("[诊断] 阅读进度离帖放弃: 区域窗口繁忙(${zoneWait}ms)")
                    return false
                }
                delay(minOf(zoneWait, 1_000L))
            }

            if (!yieldToSwitchPreclearanceIfNeeded(
                    "[诊断] 阅读进度排队期间遇切网预签未完成，丢弃本次上报免撞 403 (话题 $topicId)",
                )
            ) {
                return false
            }

            val queuedAt = SystemClock.elapsedRealtime()
            var requestStartedAt = 0L
            var primarySkipReason: String? = null
            suspend fun sendViaPrimary(csrf: String, burst: Boolean = false): TransportResult? = postGate.withLock {
                ensureReadingActive()
                if (isTimingsGateBusy()) {
                    primarySkipReason = timingsGateBusyReason()
                    return@withLock null
                }
                throttlePost(burst = burst)
                ensureReadingActive()
                if (isTimingsGateBusy()) {
                    primarySkipReason = timingsGateBusyReason()
                    return@withLock null
                }
                val lockZoneWait = org.linuxdo.android.net.ZoneRequestLedger.nextZoneApiWaitMs(
                    present = true,
                    postOAuthActive = postOAuthQuietRemainingMs() > 0L,
                    isSubsite = true,
                )
                if (lockZoneWait > 1_500L) {
                    primarySkipReason = "发送前区域 30s 窗口接近上限，礼让看帖请求"
                    return@withLock null
                }
                if (lockZoneWait > 0L) {
                    delay(lockZoneWait)
                    ensureReadingActive()
                    if (isTimingsGateBusy()) {
                        primarySkipReason = timingsGateBusyReason()
                        return@withLock null
                    }
                }
                requestStartedAt = SystemClock.elapsedRealtime()
                try {
                    primaryTransport.write("/topics/timings", "POST", form, csrf, Transport.FORM_CONTENT_TYPE, present = false)
                } finally {
                    markPostCompleted()
                }
            }
            val primaryResult = try {
                sendViaPrimary(primaryCsrf)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                diagnostics.log("阅读进度上报异常(已忽略): ${error.javaClass.simpleName} ${error.message.orEmpty().take(80)}")
                return false
            }

            ensureReadingActive()
            if (requestStartedAt > 0L) diagnostics.log(
                "阅读同步耗时: 话题 $topicId, CSRF ${csrfElapsedMs}ms, " +
                    "排队 ${requestStartedAt - queuedAt}ms, POST ${SystemClock.elapsedRealtime() - requestStartedAt}ms",
            )
            if (primaryResult == null) {
                diagnostics.log("[诊断] 阅读进度跳过: ${primarySkipReason ?: timingsGateBusyReason()}")
                return false
            }

            diagnostics.recordStatus(primaryTransport.name, primaryResult.status, "/topics/timings")
            if (primaryResult.status !in 200..299) {
                diagnostics.log(
                    "[诊断] timings 主路径失败 status=${primaryResult.status} challenged=${primaryResult.challenged}" +
                        " body=${NetDiagnostics.bodyFeatures(primaryResult.body)} 话题=$topicId 楼层=${numbers.size}" +
                        " hasFallback=${fallbackTransport != null}",
                )
                logTimingsCookieInventory("timings主路径${primaryResult.status}")
            }

            if (primaryResult.status == 429) {
                fuseTimingsOn429(primaryResult, "${primaryTransport.name} 主路径")
                return false
            }

            if (primaryResult.status in 200..299) {
                markTimingsSynced()
                recordTopicPostsReported(currentUserId, topicId, numbers)
                diagnostics.log("阅读进度已同步(路径 ${primaryTransport.name}): 话题 $topicId, ${numbers.size} 层(至 #${numbers.last()}), ${topicTime / 1000}s, hasCsrf=${primaryCsrf.isNotBlank()}")
                return true
            }

            // 遇到 BAD CSRF 时（精确收紧匹配：非 CF 挑战且服务端返回 BAD CSRF），仅轻度校准 _forum_session 并拉新 Token 重试
            val isBadCsrf = primaryResult.status == 403 && !primaryResult.challenged && primaryResult.body.contains("BAD CSRF", ignoreCase = true)
            if (isBadCsrf) {
                diagnostics.log("阅读进度遇到 BAD CSRF，执行轻度会话校准并重试")
                clearCachedCsrfToken()
                sessionStore?.calibrateForumSessionForBadCsrf()
                val newCsrf = runCatching { obtainCsrf(forceRefresh = true) }.getOrNull()
                ensureReadingActive()
                if (newCsrf != null) {
                    val retryResult = try {
                        sendViaPrimary(newCsrf, burst = true)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) { null }
                    ensureReadingActive()
                    diagnostics.log(
                        "[诊断] timings BAD CSRF 重试结果 status=${retryResult?.status ?: "未发出"} challenged=${retryResult?.challenged}" +
                            " body=${retryResult?.let { NetDiagnostics.bodyFeatures(it.body) } ?: "-"}",
                    )
                    if (retryResult != null && retryResult.status in 200..299) {
                        markTimingsSynced()
                        recordTopicPostsReported(currentUserId, topicId, numbers)
                        diagnostics.log("阅读进度已同步(BAD CSRF 校准重试成功): 话题 $topicId, ${numbers.size} 层, hasCsrf=${newCsrf.isNotBlank()}")
                        return true
                    }
                }
            }

            var failureResult: TransportResult = primaryResult
            if (primaryResult.challenged) {
                if (isRateLimitCoolingDown()) return false
                // 换值重放最多一次、静默补签最多一次：换上的值若同样是死值，重放失败后仍要给静默补签机会，不能直接弹验证。
                var staleReplayed = false
                var revalidated = false
                while (failureResult.challenged && !revalidated) {
                    // Gecko 补签只更新共享 Cookie，不代表系统 WebView 已具备同源 fetch 环境。
                    val edgeGrace = !staleReplayed &&
                        sessionStore?.isInFreshClearanceEdgeGrace(
                            failureResult.sentClearanceFp,
                            failureResult.sentClearanceGeneration,
                        ) == true
                    val cleared = if (!staleReplayed && (edgeGrace || isCarriedClearanceStale(failureResult.sentClearanceFp))) {
                        staleReplayed = true
                        if (edgeGrace) {
                            diagnostics.log("阅读进度新票据同代际保护窗内首次 403 缓冲重放(sent=${failureResult.sentClearanceFp})")
                            delay(350L)
                        } else {
                            diagnostics.log("阅读进度携带过期 cf_clearance 撞盾(sent=${failureResult.sentClearanceFp})，直接换新值重试 ${primaryTransport.name}")
                        }
                        true
                    } else {
                        if (staleReplayed) {
                            noteRequestClearanceChallenged(
                                failureResult.sentClearanceFp,
                                "/topics/timings",
                                failureResult.sentClearanceGeneration,
                                bypassFreshGrace = true,
                            )
                        }
                        if (staleReplayed && isRateLimitCoolingDown()) return false
                        revalidated = true
                        diagnostics.log("阅读进度遭遇 Cloudflare 挑战，静默补签后重试 ${primaryTransport.name}")
                        primaryTransport.revalidate("timings 挑战重试", failureResult.sentClearanceFp, requestHost = Config.HOST).also {
                            diagnostics.log("[诊断] timings 静默补签结果 ready=$it")
                        }
                    }
                    ensureReadingActive()
                    if (!cleared) break
                    // 补签可能同时更新 _forum_session，必须在写闸门外重新获取与会话匹配的 CSRF。
                    clearCachedCsrfToken()
                    val retryCsrf = cachedCsrf(allowBootstrap = true)
                    ensureReadingActive()
                    if (retryCsrf.isNullOrBlank()) return false
                    val retryResult = try {
                        sendViaPrimary(retryCsrf, burst = true)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        diagnostics.log("[诊断] timings 静默补签后重试异常 ${error.javaClass.simpleName}: ${error.message.orEmpty().take(60)}")
                        null
                    }
                    ensureReadingActive()
                    diagnostics.log(
                        "[诊断] timings 静默补签后重试 status=${retryResult?.status ?: "未发出"} challenged=${retryResult?.challenged}" +
                            " body=${retryResult?.let { NetDiagnostics.bodyFeatures(it.body) } ?: "-"}",
                    )
                    if (retryResult == null) return false
                    diagnostics.recordStatus(primaryTransport.name, retryResult.status, "/topics/timings")
                    failureResult = retryResult
                    if (retryResult.status == 429) {
                        fuseTimingsOn429(retryResult, "补签后重试")
                        return false
                    }
                    if (retryResult.status in 200..299) {
                        markTimingsSynced()
                        preferWebViewTimings = false
                        recordTopicPostsReported(currentUserId, topicId, numbers)
                        diagnostics.log("阅读进度已同步(${primaryTransport.name} 静默补签后重试成功): 话题 $topicId, ${numbers.size} 层, ${topicTime / 1000}s")
                        return true
                    }
                }

                if (failureResult.challenged && fallbackTransport != null && fallbackTransport.isReady()) {
                    val fallbackResult = sendViaFallback(fallbackTransport, cachedCsrfToken ?: primaryCsrf)
                    ensureReadingActive()
                    diagnostics.log(
                        "[诊断] timings 兜底结果 status=${fallbackResult?.status ?: "未发出"} challenged=${fallbackResult?.challenged}" +
                            " body=${fallbackResult?.let { NetDiagnostics.bodyFeatures(it.body) } ?: "-"}",
                    )
                    if (fallbackResult != null && fallbackResult.status == 429) {
                        fuseTimingsOn429(fallbackResult, "${fallbackTransport.name} 兜底")
                        return false
                    }
                    if (fallbackResult != null && fallbackResult.status in 200..299) {
                        markTimingsSynced()
                        preferWebViewTimings = true
                        recordTopicPostsReported(currentUserId, topicId, numbers)
                        diagnostics.log("阅读进度已同步(${fallbackTransport.name} 兜底成功): 话题 $topicId, ${numbers.size} 层, ${topicTime / 1000}s")
                        return true
                    }
                    if (fallbackResult != null && fallbackResult.status > 0) failureResult = fallbackResult
                }
            }

            // 仅对鉴权/风控拦截（401/403/CF挑战）进入 3 分钟全局熔断冷却；
            // 普通网络抖动（HTTP 0）或服务端临时错误（5xx）不触发全局熔断，交由单话题调度器按 5/10/20/40s 退避并保留待报楼层。
            if (failureResult.challenged || failureResult.status == 401 || failureResult.status == 403) {
                timingsCooldownUntil = SystemClock.elapsedRealtime() + 180_000L
                val reason = if (failureResult.challenged) "CF挑战" else if (isBadCsrf) "BAD CSRF" else "HTTP ${failureResult.status}"
                diagnostics.log("阅读进度上报未成功($reason)，进入 3 分钟熔断冷却，静默放弃本次同步")
                // 仅对确认的 CF 挑战拦截记入 403/挑战事件，避免误伤
                if (failureResult.challenged) {
                    notify403OrChallenged("/topics/timings", "timings CF挑战")
                    onTimingsVerificationRequired?.invoke(null)
                }
            } else {
                diagnostics.log("阅读进度上报网络或临时异常(HTTP ${failureResult.status})，保留待报批次并按退避周期重试")
            }
            return false
        } catch (cancelled: CancellationException) {
            diagnostics.log("[诊断] 阅读进度上报协程被取消: 话题 $topicId (${cancelled.message.orEmpty().take(40)})")
            throw cancelled
        } finally {
            inFlightTimingsTopics.remove(topicId, requestMarker)
        }
    }

    private suspend fun logTimingsCookieInventory(stage: String) {
        val store = sessionStore ?: return
        val inventory = withContext(Dispatchers.Main) {
            runCatching { store.cookieInventory() }.getOrElse { "读取失败: ${it.javaClass.simpleName}" }
        }
        diagnostics.log("[诊断] Cookie清单($stage): $inventory")
    }

    private suspend fun obtainCsrf(forceRefresh: Boolean = false, present: Boolean = true): String = csrfGate.withLock {
        val generation = sessionStore?.sessionGeneration ?: 0L
        val userId = sessionStore?.currentUserId() ?: 0L
        if (!forceRefresh) {
            cachedCsrfToken?.takeIf {
                it.isNotBlank() && cachedCsrfGeneration == generation && cachedCsrfUserId == userId
            }?.let { return@withLock it }
            if (userId > 0L) {
                sessionStore?.savedCsrfToken(userId)?.takeIf { it.isNotBlank() }?.let { restored ->
                    cachedCsrfToken = restored
                    cachedCsrfGeneration = generation
                    cachedCsrfUserId = userId
                    return@withLock restored
                }
            }
        }
        val now = SystemClock.elapsedRealtime()
        if (!forceRefresh && csrfFailureGeneration == generation && now < csrfFailureCooldownUntil) {
            val remainSec = ((csrfFailureCooldownUntil - now + 999L) / 1_000L).coerceAtLeast(1L)
            throw IOException("CSRF 获取处于冷却期，请在 ${remainSec}s 后重试")
        }
        val token = try {
            objectRequest("/session/csrf.json", present = present).text("csrf").also { require(it.isNotBlank()) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val isLocalDeferral = error is RateLimitException && !error.alreadyRecorded && !isRateLimitCoolingDown()
            if (!isLocalDeferral) {
                csrfFailureGeneration = generation
                csrfFailureCooldownUntil = SystemClock.elapsedRealtime() + CSRF_FAILURE_COOLDOWN_MS
            }
            throw error
        }
        if (generation != (sessionStore?.sessionGeneration ?: 0L)) throw CancellationException("会话已切换")
        cachedCsrfToken = token
        cachedCsrfGeneration = generation
        cachedCsrfUserId = userId
        csrfFailureCooldownUntil = 0L
        if (userId > 0L) sessionStore?.saveCsrfToken(userId, token)
        token
    }

    /**
     * 全新安装或切号首次缺 CSRF 时，通过单飞后台任务按第 5 槽位安全上限引导一次 `/session/csrf.json`；
     * 即使当前帖子提前退出，任务仍会落盘，保证下一帖立即具备消点条件。
     */
    private suspend fun awaitBootstrapCsrf(): String? {
        val generation = sessionStore?.sessionGeneration ?: 0L
        val userId = sessionStore?.currentUserId() ?: 0L
        val key = "$generation:$userId"
        val deferred = synchronized(csrfBootstrapLock) {
            val active = csrfBootstrapDeferred
            if (active != null && !active.isCompleted && csrfBootstrapKey == key) {
                active
            } else {
                val created = CompletableDeferred<String?>()
                csrfBootstrapKey = key
                csrfBootstrapDeferred = created
                pageviewBeaconScope.launch {
                    var completed: String? = null
                    try {
                        if (generation != (sessionStore?.sessionGeneration ?: 0L) ||
                            userId != (sessionStore?.currentUserId() ?: 0L)
                        ) {
                            return@launch
                        }
                        if (hasAvailableCsrfToken()) {
                            completed = obtainCsrf(present = false)
                            return@launch
                        }
                        if (isTimingsGateBusy()) return@launch
                        awaitZoneApiBudget(present = true, isSubsite = true)
                        if (generation != (sessionStore?.sessionGeneration ?: 0L) ||
                            userId != (sessionStore?.currentUserId() ?: 0L) ||
                            isTimingsGateBusy()
                        ) {
                            return@launch
                        }
                        completed = if (hasAvailableCsrfToken()) {
                            obtainCsrf(present = false)
                        } else {
                            obtainCsrf(present = true).also {
                                diagnostics.log("已按安全配额引导并落盘首次 CSRF Token")
                            }
                        }
                    } catch (_: CancellationException) {
                        completed = null
                    } catch (error: NeedsInteractiveVerification) {
                        timingsCooldownUntil = SystemClock.elapsedRealtime() + 180_000L
                        onTimingsVerificationRequired?.invoke(error.readProbePath)
                        completed = null
                    } catch (error: HttpStatusException) {
                        if (error.status == 403) timingsCooldownUntil = SystemClock.elapsedRealtime() + 180_000L
                        completed = null
                    } catch (_: Exception) {
                        completed = null
                    } finally {
                        created.complete(completed)
                        synchronized(csrfBootstrapLock) {
                            if (csrfBootstrapDeferred === created) csrfBootstrapDeferred = null
                        }
                    }
                }
                created
            }
        }
        return deferred.await()
    }

    private suspend fun cachedCsrf(allowBootstrap: Boolean = false): String? {
        if (!hasAvailableCsrfToken() && allowBootstrap) {
            return awaitBootstrapCsrf()
        }
        return try { obtainCsrf(present = false) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: NeedsInteractiveVerification) {
                timingsCooldownUntil = SystemClock.elapsedRealtime() + 180_000L
                onTimingsVerificationRequired?.invoke(error.readProbePath)
                null
            }
            catch (error: HttpStatusException) {
                if (error.status == 403) timingsCooldownUntil = SystemClock.elapsedRealtime() + 180_000L
                null
            }
            catch (_: Exception) { null }
    }

    internal suspend fun getOrLoadMessageBusConfig(
        generation: Long = sessionStore?.sessionGeneration ?: 0L,
    ): MessageBusConfiguration = getPollingConfiguration(generation)

    private suspend fun applyPreloadedHomeConfiguration(
        config: MessageBusConfiguration,
        generation: Long,
    ) {
        sessionStore?.saveCdnConfig(config.cdnUrl, config.s3CdnUrl, config.s3BaseUrl)
        config.publicTurnstileSitekey?.let { sitekey ->
            sessionStore?.savePublicTurnstileSitekey(sitekey, "首页预加载HTML")
        } ?: run {
            if (sessionStore?.needsPublicTurnstileSitekeyRefresh() == true) {
                scheduleIsolatedPublicSitekeyRefreshIfNeeded("首页未含sitekey")
            }
        }
        if (!config.currentUsername.isNullOrBlank() && config.gamificationScore != null) {
            saveCachedGamificationScore(config.currentUsername, config.gamificationScore)
        }
        if (generation == sessionStore?.sessionGeneration) {
            notifyUserTrustLevel(config.currentUsername, config.currentUserTrustLevel, config.currentUserId)
        }
        if (config.preloadedCustomEmojis.isNotEmpty()) {
            preloadedCustomEmojis = config.preloadedCustomEmojis
        }
        val currentUserId = sessionStore?.currentUserId()?.takeIf { it > 0L }
            ?: config.currentUserId?.takeIf { it > 0L }
            ?: 0L
        csrfGate.withLock {
            if (generation != sessionStore?.sessionGeneration) throw CancellationException("会话已切换")
            val homeCsrf = config.csrfToken
            if (!homeCsrf.isNullOrBlank()) {
                cachedCsrfToken = homeCsrf
                cachedCsrfGeneration = generation
                cachedCsrfUserId = currentUserId
                csrfFailureCooldownUntil = 0L
                if (currentUserId > 0L) sessionStore?.saveCsrfToken(currentUserId, homeCsrf)
            }
        }
        config.preloadedCategoriesJson?.let { rawArrayJson ->
            categoryGate.withLock {
                if (generation != sessionStore?.sessionGeneration) throw CancellationException("会话已切换")
                val siteCats = runCatching {
                    val elements = json.parseToJsonElement(rawArrayJson) as? JsonArray ?: return@runCatching emptyList()
                    elements.map { json.decodeFromJsonElement(Category.serializer(), it) }
                }.getOrDefault(emptyList())
                if (siteCats.isNotEmpty()) {
                    val siteById = siteCats.associateBy { it.id }
                    val existingList = categoryListCache
                    val updatedList = if (existingList == null) {
                        val subsByParent = siteCats.filter { it.parentCategoryId != null }
                            .groupBy { it.parentCategoryId!! }
                        siteCats.filter { it.parentCategoryId == null }.map { parent ->
                            val subs = subsByParent[parent.id].orEmpty()
                            if (subs.isEmpty()) parent else parent.copy(subcategoryList = subs)
                        }.ifEmpty { siteCats }
                    } else if (!hasSyncedCategoryPermissions()) {
                        fun mergeOne(category: Category): Category {
                            val siteCat = siteById[category.id]
                            val mergedSubs = category.subcategoryList.map { sub ->
                                mergeOne(if (sub.parentCategoryId == null) sub.copy(parentCategoryId = category.id) else sub)
                            }
                            return if (siteCat != null) {
                                category.copy(
                                    permission = siteCat.permission,
                                    parentCategoryId = category.parentCategoryId ?: siteCat.parentCategoryId,
                                    allowedTags = siteCat.allowedTags.ifEmpty { category.allowedTags },
                                    minimumRequiredTags = siteCat.minimumRequiredTags,
                                    requiredTagGroups = siteCat.requiredTagGroups.ifEmpty { category.requiredTagGroups },
                                    allowedTagGroups = siteCat.allowedTagGroups.ifEmpty { category.allowedTagGroups },
                                    allowGlobalTags = siteCat.allowGlobalTags,
                                    readRestricted = siteCat.readRestricted,
                                    subcategoryList = mergedSubs,
                                )
                            } else {
                                category.copy(permission = null, subcategoryList = mergedSubs)
                            }
                        }
                        existingList.map(::mergeOne)
                    } else {
                        existingList
                    }
                    categoryListCache = updatedList
                    val flatMap = LinkedHashMap<Int, Category>(siteById)
                    flattenCategories(updatedList).forEach { flatMap[it.id] = it }
                    categoryCache = flatMap
                    categoryPermissionsSyncedGeneration = generation
                    lastCategoriesRefreshAt = SystemClock.elapsedRealtime()
                }
            }
        }
        if (tagListCache == null && config.preloadedTopTags.isNotEmpty()) {
            tagGate.withLock {
                if (tagListCache == null) {
                    tagListCache = config.preloadedTopTags
                }
            }
        }
    }

    private suspend fun getPollingConfiguration(generation: Long): MessageBusConfiguration = pollingConfigGate.withLock {
        if (pollingConfigGeneration != generation) {
            pollingConfigGeneration = generation
            pollingConfig = null
            nextPollingConfigAttemptAt = 0L
        }
        pollingConfig?.let { return@withLock it }
        val now = SystemClock.elapsedRealtime()
        if (now < nextPollingConfigAttemptAt) {
            throw HttpStatusException(503, "轮询配置读取正在退避", (nextPollingConfigAttemptAt - now + 999L) / 1_000L)
        }
        nextPollingConfigAttemptAt = now + 20_000L
        // 绝对地址让传输层请求 HTML；每个会话只取一次，同时聚合 CDN、CSRF、分类/标签预热与初始频道游标。
        val config = try {
            val foregroundBootstrap = !hasAvailableCsrfToken() &&
                sessionStore?.isAppInForeground() == true &&
                !isTimingsGateBusy()
            if (foregroundBootstrap) {
                awaitZoneApiBudget(present = true, isSubsite = true)
                if (generation != sessionStore?.sessionGeneration) throw CancellationException("会话已切换")
            }
            val usePresent = foregroundBootstrap && sessionStore?.isAppInForeground() == true && !isTimingsGateBusy()
            val html = request(Config.BASE_URL + "/", present = usePresent, retryAllowed = false)
            withContext(Dispatchers.Default) { parseMessageBusConfiguration(html) }
        } catch (cancelled: CancellationException) {
            nextPollingConfigAttemptAt = SystemClock.elapsedRealtime() + 3_000L
            throw cancelled
        } catch (error: Exception) {
            val isLocalDeferral = error is RateLimitException && !error.alreadyRecorded && !isRateLimitCoolingDown()
            if (isLocalDeferral) {
                val deferMs = (error.retryAfterMs + 300L).coerceIn(4_000L, 20_000L)
                nextPollingConfigAttemptAt = SystemClock.elapsedRealtime() + deferMs
                diagnostics.logThrottled(
                    "poll-config-defer",
                    "话题订阅配置延后: 后台窗口繁忙，${(deferMs + 999L) / 1_000L}秒后重试",
                )
            } else {
                val isRateOrChallenge = error is RateLimitException ||
                    error is NeedsInteractiveVerification ||
                    (error is HttpStatusException && error.status in setOf(403, 429))
                val backoffMs = if (isRateOrChallenge) 120_000L else 20_000L
                nextPollingConfigAttemptAt = SystemClock.elapsedRealtime() + backoffMs
                diagnostics.log("话题订阅配置未就绪，${backoffMs / 1_000L}秒后可重试(${error.javaClass.simpleName})")
            }
            throw error
        }
        ensureRequestAllowed()
        if (generation != sessionStore?.sessionGeneration) throw CancellationException("会话已切换")
        pollingConfig = config
        nextPollingConfigAttemptAt = 0L
        applyPreloadedHomeConfiguration(config, generation)
        diagnostics.log(
            "首页预加载聚合完成: poll=${config.baseUrl.host}, 独立通道=${config.isIndependentHost}, " +
                "hasCsrf=${!config.csrfToken.isNullOrBlank()}, cdn=${config.cdnUrl ?: "-"}, s3Cdn=${config.s3CdnUrl ?: "-"}",
        )
        config
    }

    suspend fun fetchPosts(topicId: Long, ids: List<Long>, present: Boolean = true): List<Post> {
        require(ids.size in 1..20)
        val query = ids.joinToString("&") { "post_ids%5B%5D=$it" }
        val body = request("/t/$topicId/posts.json?$query&track_visit=false",
            present = present, retryAllowed = present)
        return withContext(Dispatchers.Default) {
            json.decodeFromString<PostStreamResponse>(body).postStream.posts
        }
    }

    /** MessageBus 的 Dont-Chunk 长轮询；话题详情页专属单频道轮询。 */
    suspend fun pollTopicMessages(topicId: Long, clientId: String, cursor: Long, sequence: Long): List<TopicBusMessage> =
        topicPollGate.withLock {
            val generation = sessionStore?.sessionGeneration ?: return@withLock emptyList()
            val config = getPollingConfiguration(generation)
            performMessageBusPoll(
                config = config,
                generation = generation,
                clientId = clientId,
                channels = mapOf("/topic/$topicId" to cursor),
                sequence = sequence,
                referer = "${Config.BASE_URL}/t/$topicId",
            )
        }

    /**
     * 对齐 Fluxdo MessageBusService 全局多路复用长轮询：
     * 仅在 `config.isIndependentHost == true`（如 ping.linux.do 且不带主站 Cookie）时工作，
     * 同时监听 `/latest`、`/new`、`/unread`、`/unread/{uid}`、`/notification/{uid}`，
     * 避免常规主站轮询消耗 linux.do Cloudflare 速率配额。
     */
    suspend fun pollGlobalMessages(
        clientId: String,
        channels: Map<String, Long>,
        sequence: Long,
    ): List<TopicBusMessage> = globalPollGate.withLock {
        if (channels.isEmpty()) return@withLock emptyList()
        val generation = sessionStore?.sessionGeneration ?: return@withLock emptyList()
        val config = getPollingConfiguration(generation)
        if (!config.isIndependentHost) return@withLock emptyList()
        performMessageBusPoll(
            config = config,
            generation = generation,
            clientId = clientId,
            channels = channels,
            sequence = sequence,
            referer = "${Config.BASE_URL}/",
        )
    }

    private suspend fun performMessageBusPoll(
        config: MessageBusConfiguration,
        generation: Long,
        clientId: String,
        channels: Map<String, Long>,
        sequence: Long,
        referer: String,
    ): List<TopicBusMessage> {
        val store = sessionStore ?: return emptyList()
        val pollUrl = config.pollUrl(clientId)
        val pollIsMainSite = pollUrl.host == Config.HOST
        var pollRound = currentRateLimitRound()
        backgroundGetGate.withLock {
            val wait = Config.MIN_REQUEST_INTERVAL_MS - (SystemClock.elapsedRealtime() - lastBackgroundGetAt)
            if (wait > 0L) delay(wait)
            ensureRequestAllowed()
            throwIfSiteCoolingDown(pollUrl.host)
            throwIfRateLimitCoolingDown()
            if (isSilentPrefetchBackingOff()) throw NeedsInteractiveVerification("话题订阅正在退避")
            val slotTicket = acquireGetSlot(
                isMainSite = pollIsMainSite,
                present = false,
                allowClaimProbe = false,
                sessionStore = store,
            ) { generation }
            // 长轮询会挂起 70 秒，不能占住恢复期的单并发名额；它只服从放行间隔。
            releaseInFlight(slotTicket)
            pollRound = slotTicket.round
            currentCoroutineContext().ensureActive()
            lastBackgroundGetAt = SystemClock.elapsedRealtime()
        }
        val sharedClient = requireNotNull(httpClientProvider?.invoke())
        val client = sharedClient.newBuilder()
            .readTimeout(70, TimeUnit.SECONDS)
            .callTimeout(75, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .build()
        val formBuilder = FormBody.Builder()
        channels.forEach { (channel, cursor) ->
            formBuilder.add(channel, cursor.toString())
        }
        formBuilder.add("__seq", sequence.toString())
        val request = Request.Builder()
            .url(pollUrl)
            .header("Accept", "application/json")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Dont-Chunk", "true")
            .header("Discourse-Background", "true")
            .header("X-SILENCE-LOGGER", "true")
            .header("Origin", Config.BASE_URL)
            .header("Referer", referer)
            .tag(ActiveSessionRequest::class.java, ActiveSessionRequest(generation, sendCookies = config.sendCookies))
            .apply {
                config.sharedSessionKey?.let { header("X-Shared-Session-Key", it) }
                store.userAgentOrNull()?.let { header("User-Agent", it) }
            }
            .post(formBuilder.build())
            .build()
        val result = suspendCancellableCoroutine<TransportResult> { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { incoming ->
                            val body = incoming.body?.string().orEmpty()
                            val result = TransportResult(
                                status = incoming.code,
                                body = body,
                                challenged = ChallengeDetector.isChallenge(
                                    incoming.code,
                                    incoming.header("cf-mitigated"),
                                    body,
                                    incoming.header("Content-Type"),
                                ),
                                retryAfterSeconds = HttpHeaderUtils.extractRetryAfterSeconds(
                                    incoming.header("Retry-After"), incoming.header("x-ratelimit-reset"), body),
                                receivedAtElapsedMs = SystemClock.elapsedRealtime(),
                                contentType = incoming.header("Content-Type"),
                            )
                            if (continuation.isActive) continuation.resumeWith(Result.success(result))
                        }
                    } catch (error: Exception) {
                        if (continuation.isActive) continuation.resumeWith(Result.failure(error))
                    }
                }
            })
        }
        if (generation != store.sessionGeneration || store.sessionChanging) {
            throw CancellationException("会话已切换")
        }
        if (result.status in setOf(401, 403, 404)) {
            pollingConfig = null
            nextPollingConfigAttemptAt = SystemClock.elapsedRealtime() + 120_000L
        }
        return when {
            result.status == 429 -> {
                if (pollIsMainSite && result.challenged) {
                    enterSilentPrefetchBackoff(NeedsInteractiveVerification("话题订阅被挑战拦截"))
                }
                throw enterRateLimitCooldown(
                    path = pollUrl.toString(),
                    retryAfterSeconds = maxOf(if (result.challenged) 120L else 15L, result.retryAfterSeconds ?: 0L),
                    cfChallenge = result.challenged,
                    requestRound = pollRound,
                    requestGeneration = generation,
                    receivedAtElapsedMs = result.receivedAtElapsedMs,
                )
            }
            result.challenged || result.status == 403 -> {
                val error = NeedsInteractiveVerification("话题订阅被拦截，停止自动请求")
                if (pollIsMainSite) enterSilentPrefetchBackoff(error)
                throw error
            }
            result.status !in 200..299 -> throw HttpStatusException(result.status, "话题订阅失败", result.retryAfterSeconds)
            else -> json.decodeFromString<List<TopicBusMessage>>(result.body)
        }
    }

    suspend fun categoryById(id: Int?): Category? = id?.let { categories()[it] }

    suspend fun fetchReplies(postId: Long, after: Int): List<Post> {
        val body = request("/posts/$postId/replies.json?after=$after")
        return withContext(Dispatchers.Default) {
            val root = json.parseToJsonElement(body)
            val array = when (root) {
                is JsonArray -> root
                is JsonObject -> (root["post_stream"] as? JsonObject)?.get("posts") as? JsonArray
                    ?: root["replies"] as? JsonArray
                    ?: root["posts"] as? JsonArray
                else -> null
            } ?: return@withContext emptyList()
            array.map { json.decodeFromJsonElement(Post.serializer(), it) }
        }
    }

    suspend fun toggleReaction(postId: Long, reaction: String): Post {
        require(reaction.matches(Regex("[a-zA-Z0-9_+:-]+")))
        val path = "/discourse-reactions/posts/$postId/custom-reactions/${encode(reaction)}/toggle.json"
        return json.decodeFromString(mutate(path, "PUT", reactionToggle = true))
    }

    suspend fun createBoost(postId: Long, raw: String): Boost {
        // 和界面同一套规则再校一次,避免绕过输入框的调用路径把超长内容发出去。
        require(measureBoost(raw).submittable) { "简评最多 ${BoostLength.MAX_VISIBLE} 个可见字符、${BoostLength.MAX_EMOJI} 个表情" }
        val body = JsonObject(mapOf("raw" to JsonPrimitive(raw.trim()))).toString()
        return json.decodeFromString(mutate("/discourse-boosts/posts/$postId/boosts.json", "POST", body))
    }

    suspend fun fetchBoost(boostId: Long): Boost =
        json.decodeFromString(objectRequest("/discourse-boosts/boosts/$boostId").toString())

    suspend fun flagBoost(boostId: Long, flagTypeId: Int, message: String? = null) {
        val body = buildString {
            append("flag_type_id=").append(flagTypeId)
            message?.takeIf { it.isNotBlank() }?.let { append("&message=").append(encode(it.trim())) }
        }
        mutate(
            "/discourse-boosts/boosts/$boostId/flags",
            "POST",
            body,
            Transport.FORM_CONTENT_TYPE,
        )
    }

    suspend fun deleteBoost(boostId: Long) { mutate("/discourse-boosts/boosts/$boostId.json", "DELETE") }

    suspend fun createPrivateMessage(targetUsernames: List<String>, title: String, raw: String): Long {
        require(targetUsernames.isNotEmpty() && title.isNotBlank() && raw.isNotBlank())
        val body = buildString {
            append("title=").append(encode(title.trim()))
            append("&raw=").append(encode(raw.trim()))
            append("&archetype=private_message")
            append("&target_recipients=").append(encode(targetUsernames.distinct().joinToString(",")))
        }
        val response = json.parseToJsonElement(
            mutate("/posts.json", "POST", body, Transport.FORM_CONTENT_TYPE),
        ).jsonObject
        return response["topic_id"]?.jsonPrimitive?.longOrNull
            ?: response["id"]?.jsonPrimitive?.longOrNull
            ?: error("私信响应缺少话题 ID")
    }

    private val userCardCache = java.util.concurrent.ConcurrentHashMap<String, UserCardData>()

    fun getCachedUserCard(username: String): UserCardData? {
        val key = username.lowercase().trim().removePrefix("@")
        return userCardCache[key]
    }

    fun clearUserCardCache() {
        userCardCache.clear()
    }

    /**
     * 多源深层探测动图头像：
     * 1. 全局 AvatarCache 本地高速缓存；
     * 2. /u/search/users.json?term={username}（Discourse 的 BasicUserSerializer 包含 animated_avatar）；
     * 3. /user_actions.json?username={username}&offset=0&limit=1（动态历史中提取 acting_user_animated_avatar）；
     * 4. /u/{username}.json（用户公开资料根对象）。
     * 成功探测后自动录入 AvatarCache 全局单例。
     */
    suspend fun resolveAnimatedAvatar(username: String, present: Boolean = false): String? {
        val cleanUser = username.trim().removePrefix("@")
        if (cleanUser.isBlank()) return null
        val cached = AvatarCache.get(cleanUser)
        if (!cached.isNullOrBlank() && isAnimatedAvatarPath(cached)) {
            return cached
        }
        if (AvatarCache.isNonAnimated(cleanUser)) return null

        // 1. /u/search/users.json?term= (精准匹配 BasicUser)
        val fromSearch = runCatching {
            val searchJson = objectRequest("/u/search/users.json?term=${encode(cleanUser)}", present = present)
            val users = searchJson.objects("users")
            val matched = users.firstOrNull { it.text("username").equals(cleanUser, ignoreCase = true) }
            matched?.text("animated_avatar")?.takeIf(::isAnimatedAvatarPath)
        }.getOrNull()
        if (!fromSearch.isNullOrBlank()) {
            AvatarCache.record(cleanUser, fromSearch)
            return fromSearch
        }

        // 2. /user_actions.json
        val fromActions = runCatching {
            val acts = objectRequest("/user_actions.json?username=${encode(cleanUser)}&offset=0&limit=1", present = present).objects("user_actions")
            val firstAct = acts.firstOrNull()
            val candidate = firstAct?.text("acting_user_animated_avatar")?.ifBlank { null }
                ?: firstAct?.text("animated_avatar")?.ifBlank { null }
            candidate?.takeIf(::isAnimatedAvatarPath)
        }.getOrNull()
        if (!fromActions.isNullOrBlank()) {
            AvatarCache.record(cleanUser, fromActions)
            return fromActions
        }

        // 3. /u/{username}.json
        val fromUser = runCatching {
            val uJson = objectRequest("/u/${encode(cleanUser)}.json", present = present)
            val uUser = uJson["user"] as? JsonObject ?: uJson
            notifyUserTrustLevelFromJson(uUser, fallbackUsername = cleanUser)
            (uUser["gamification_score"] as? JsonPrimitive)?.intOrNull?.let { score ->
                saveCachedGamificationScore(cleanUser, score)
            }
            val candidate = uUser.text("animated_avatar")
            candidate.takeIf(::isAnimatedAvatarPath)
        }.getOrNull()
        if (!fromUser.isNullOrBlank()) {
            AvatarCache.record(cleanUser, fromUser)
            return fromUser
        }

        // 三条路径均未找到动图，写入负缓存，避免后续重复探测
        AvatarCache.recordNonAnimated(cleanUser)
        return null
    }

    data class UserCardStats(
        val topicCount: Int = 0,
        val postCount: Int = 0,
        val likesReceived: Int = 0,
        val badges: List<SummaryBadgeItem> = emptyList(),
        val animatedAvatar: String? = null,
        val isFollowed: Boolean? = null,
    )

    fun saveCachedUserCard(card: UserCardData) {
        val key = card.username.lowercase().trim().removePrefix("@")
        userCardCache[key] = card
    }

    /**
     * 用户资料卡。对齐 fluxdo：请求轻量的 /u/{username}/card.json，配合 burst 模式快速返回，
     * 绝不同步阻塞动图探测，配合内存缓存与 AvatarCache 实现 0ms 秒开。
     */
    /**
     * 已登录端确认跨设备分享 Key 是否仍存活：数据来自本人 /u/{username}.json 的 user_api_keys（只列未吊销的 Key）。
     * 对方兑换后会自我吊销，Key 从列表消失即表示已登录成功。返回 null 表示本轮查询失败，调用方忽略即可。
     * 只在用户打开登录码弹窗期间低频调用，撞盾或限流时不补签、不重试。
     */
    suspend fun isUserApiKeyAlive(username: String, applicationName: String): Boolean? = try {
        val root = objectRequest("/u/${encode(username)}.json", present = true, retryAllowed = false)
        val user = root["user"] as? JsonObject
        if (user != null) {
            notifyUserTrustLevelFromJson(user, fallbackUsername = username)
        }
        when (val keys = user?.get("user_api_keys")) {
            // 字段缺失说明不是本人视角（或接口变化），无法判断，不能误报为已登录。
            null -> null
            is JsonArray -> keys.any { (it as? JsonObject)?.text("application_name") == applicationName }
            // 本人视角下没有任何存活 Key 时服务端返回 null。
            is kotlinx.serialization.json.JsonNull -> false
            else -> null
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    suspend fun fetchUserCard(username: String, forceRefresh: Boolean = false): UserCardData {
        val key = username.lowercase().trim().removePrefix("@")
        val existingCached = userCardCache[key]
        if (!forceRefresh && existingCached != null) {
            val fallbackAnim = AvatarCache.get(key) ?: AvatarCache.get(existingCached.username)
            if (existingCached.animatedAvatar.isNullOrBlank() && !fallbackAnim.isNullOrBlank() && isAnimatedAvatarPath(fallbackAnim)) {
                val patched = existingCached.copy(animatedAvatar = fallbackAnim)
                userCardCache[key] = patched
                return patched
            }
            return existingCached
        }
        val root = objectRequest("/u/${encode(username)}/card.json", burst = true)
        val user = root["user"] as? JsonObject ?: root
        val card = json.decodeFromJsonElement<UserCardData>(user)
        saveCachedGamificationScore(card.username.ifBlank { username }, card.gamificationScore)
        val isFollowedInJson = (user["is_followed"] as? JsonPrimitive)?.booleanOrNull
            ?: (user["followed"] as? JsonPrimitive)?.booleanOrNull
            ?: (user["following"] as? JsonPrimitive)?.booleanOrNull
            ?: card.following

        val candidateAnim = if (!card.animatedAvatar.isNullOrBlank() && isAnimatedAvatarPath(card.animatedAvatar)) {
            card.animatedAvatar.also {
                AvatarCache.record(card.username, it)
                AvatarCache.record(username, it)
            }
        } else {
            AvatarCache.get(card.username) ?: AvatarCache.get(username)
        }
        // 若之前已有缓存的统计数据，保留之，防止刷新时指标闪烁归零
        val resolved = card.copy(
            animatedAvatar = candidateAnim,
            following = isFollowedInJson,
            topicCount = if (card.topicCount > 0) card.topicCount else (existingCached?.topicCount ?: 0),
            postCount = if (card.postCount > 0) card.postCount else (existingCached?.postCount ?: 0),
            likesReceived = if (card.likesReceived > 0) card.likesReceived else (existingCached?.likesReceived ?: 0),
            badges = if (card.badges.isNotEmpty()) card.badges else (existingCached?.badges ?: emptyList()),
        )
        userCardCache[key] = resolved
        notifyUserTrustLevel(
            username = resolved.username.ifBlank { username },
            trustLevel = resolved.trustLevel,
            userId = resolved.id.takeIf { it > 0L },
        )
        return resolved
    }

    /**
     * 快速获取用户资料卡统计指标 (话题数、帖子数、获赞数、徽章与动图头像)
     * 优先通过 /u/{username}.json 一次性拉取 user_stat，避免 summary.json 的复杂耗时查询。
     */
    suspend fun fetchUserCardStats(username: String): UserCardStats {
        val cleanUser = username.trim().removePrefix("@")
        val userPath = encode(cleanUser)
        return try {
            val raw = objectRequest("/u/$userPath.json", burst = true)
            val userObj = raw["user"] as? JsonObject ?: raw
            notifyUserTrustLevelFromJson(userObj, fallbackUsername = cleanUser)
            (userObj["gamification_score"] as? JsonPrimitive)?.intOrNull?.let { score ->
                saveCachedGamificationScore(cleanUser, score)
            }
            val statObj = userObj["user_stat"] as? JsonObject
            val badgesList = userObj.objects("badges").ifEmpty { raw.objects("badges") }.map { b ->
                SummaryBadgeItem(
                    id = b.number("id") ?: 0L,
                    name = b.text("name"),
                    description = b.text("description").ifBlank { null },
                    icon = b.text("icon").ifBlank { null },
                    badgeTypeId = b.number("badge_type_id")?.toInt() ?: 0,
                )
            }
            val anim = userObj.text("animated_avatar").takeIf(::isAnimatedAvatarPath)
            if (!anim.isNullOrBlank()) {
                AvatarCache.record(cleanUser, anim)
            }
            val isFollowed = (userObj["is_followed"] as? JsonPrimitive)?.booleanOrNull
                ?: (userObj["followed"] as? JsonPrimitive)?.booleanOrNull
                ?: (userObj["following"] as? JsonPrimitive)?.booleanOrNull

            val topicCount = statObj?.number("topic_count")?.toInt() ?: 0
            val postCount = statObj?.number("post_count")?.toInt() ?: 0
            val likesReceived = statObj?.number("likes_received")?.toInt() ?: 0

            if (topicCount == 0 && postCount == 0 && likesReceived == 0) {
                val sumRaw = runCatching { objectRequest("/u/$userPath/summary.json", burst = true) }.getOrNull()
                val sumObj = sumRaw?.get("user_summary") as? JsonObject
                if (sumObj != null) {
                    val sumBadges = sumRaw.objects("badges").map { b ->
                        SummaryBadgeItem(
                            id = b.number("id") ?: 0L,
                            name = b.text("name"),
                            description = b.text("description").ifBlank { null },
                            icon = b.text("icon").ifBlank { null },
                            badgeTypeId = b.number("badge_type_id")?.toInt() ?: 0,
                        )
                    }
                    return UserCardStats(
                        topicCount = sumObj.number("topic_count")?.toInt() ?: 0,
                        postCount = sumObj.number("post_count")?.toInt() ?: 0,
                        likesReceived = sumObj.number("likes_received")?.toInt() ?: 0,
                        badges = if (badgesList.isNotEmpty()) badgesList else sumBadges,
                        animatedAvatar = anim,
                        isFollowed = isFollowed,
                    )
                }
            }

            UserCardStats(
                topicCount = topicCount,
                postCount = postCount,
                likesReceived = likesReceived,
                badges = badgesList,
                animatedAvatar = anim,
                isFollowed = isFollowed,
            )
        } catch (_: Exception) {
            val sumRaw = objectRequest("/u/$userPath/summary.json", burst = true)
            val sumObj = sumRaw["user_summary"] as? JsonObject ?: JsonObject(emptyMap())
            val badgesList = sumRaw.objects("badges").map { b ->
                SummaryBadgeItem(
                    id = b.number("id") ?: 0L,
                    name = b.text("name"),
                    description = b.text("description").ifBlank { null },
                    icon = b.text("icon").ifBlank { null },
                    badgeTypeId = b.number("badge_type_id")?.toInt() ?: 0,
                )
            }
            UserCardStats(
                topicCount = sumObj.number("topic_count")?.toInt() ?: 0,
                postCount = sumObj.number("post_count")?.toInt() ?: 0,
                likesReceived = sumObj.number("likes_received")?.toInt() ?: 0,
                badges = badgesList,
            )
        }
    }

    /**
     * UserCardSerializer 不保证返回 animated_avatar。资料页已完成首屏展示后，
     * 再从完整用户资料补齐该字段，避免为每张资料卡引入同步等待。
     */
    suspend fun enrichUserCardAvatar(username: String, card: UserCardData): UserCardData {
        val cachedAnim = AvatarCache.get(username) ?: AvatarCache.get(card.username)
        if (!cachedAnim.isNullOrBlank() && isAnimatedAvatarPath(cachedAnim)) {
            val resolved = card.copy(animatedAvatar = cachedAnim)
            userCardCache[username.lowercase().trim().removePrefix("@")] = resolved
            return resolved
        }
        val finalAnim = resolveAnimatedAvatar(username) ?: resolveAnimatedAvatar(card.username)
        val resolved = card.copy(
            animatedAvatar = finalAnim ?: card.animatedAvatar,
        )
        val key = username.lowercase().trim().removePrefix("@")
        val old = userCardCache[key]
        val preserved = resolved.copy(
            topicCount = if (resolved.topicCount > 0) resolved.topicCount else (old?.topicCount ?: 0),
            postCount = if (resolved.postCount > 0) resolved.postCount else (old?.postCount ?: 0),
            likesReceived = if (resolved.likesReceived > 0) resolved.likesReceived else (old?.likesReceived ?: 0),
            badges = if (resolved.badges.isNotEmpty()) resolved.badges else (old?.badges ?: emptyList()),
        )
        userCardCache[key] = preserved
        return preserved
    }

    suspend fun setFollow(username: String, following: Boolean) {
        val method = if (following) "PUT" else "DELETE"
        mutate("/follow/${encode(username)}", method)
    }

    private val followingCache = java.util.concurrent.ConcurrentHashMap<String, List<FollowUser>>()

    fun getCachedFollowing(username: String): List<FollowUser>? {
        val key = username.lowercase().trim().removePrefix("@")
        followingCache[key]?.let { return it }
        val raw = sessionStore?.getString("following_users_$key") ?: return null
        return runCatching { json.decodeFromString<List<FollowUser>>(raw) }.getOrNull()?.also {
            followingCache[key] = it
        }
    }

    fun saveCachedFollowing(username: String, users: List<FollowUser>) {
        val key = username.lowercase().trim().removePrefix("@")
        followingCache[key] = users
        runCatching {
            sessionStore?.putString("following_users_$key", json.encodeToString(users))
        }
    }

    suspend fun fetchFollowing(username: String, present: Boolean = true): List<FollowUser> {
        val list = fetchFollowList(username, "following", present = present)
        saveCachedFollowing(username, list)
        return list
    }

    private suspend fun fetchFollowList(username: String, listName: String, present: Boolean = true): List<FollowUser> {
        val result = json.parseToJsonElement(request("/u/${encode(username)}/follow/$listName", present = present)) as? JsonArray
            ?: return emptyList()
        return result.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement<FollowUser>(element) }.getOrNull()
        }
    }

    fun getBlockedUsers(userId: Long = sessionStore?.currentUserId() ?: 0L): List<BlockedUser> {
        val store = sessionStore ?: return emptyList()
        val key = blockedUsersKey(userId)
        val raw = store.getString(key) ?: migrateLegacyBlockedUsers(store, userId) ?: return emptyList()
        return runCatching { json.decodeFromString<List<BlockedUser>>(raw) }.getOrDefault(emptyList())
    }

    fun saveBlockedUsers(users: List<BlockedUser>, userId: Long = sessionStore?.currentUserId() ?: 0L) {
        runCatching {
            sessionStore?.putString(blockedUsersKey(userId), json.encodeToString(users))
        }
    }

    private fun blockedUsersKey(userId: Long): String =
        if (userId > 0L) "${KEY_BLOCKED_USERS}_$userId" else KEY_BLOCKED_USERS

    private fun migrateLegacyBlockedUsers(store: SessionStore, userId: Long): String? {
        if (userId <= 0L) return null
        val legacy = store.getString(KEY_BLOCKED_USERS)?.takeIf { it.isNotBlank() } ?: return null
        store.putString(blockedUsersKey(userId), legacy)
        store.removeString(KEY_BLOCKED_USERS)
        return legacy
    }

    @Serializable
    data class CachedUserBadges(val badges: List<UserBadgeItem>, val updatedAt: Long = 0L) {
        fun isFresh(): Boolean = updatedAt > 0L && System.currentTimeMillis() - updatedAt in 0L until 600_000L
    }

    private val userBadgesCache = ConcurrentHashMap<String, CachedUserBadges>()

    fun getCachedUserBadges(username: String): CachedUserBadges? {
        val key = username.lowercase().trim().removePrefix("@")
        userBadgesCache[key]?.let { return it }
        val raw = sessionStore?.getString("user_badges_$key") ?: return null
        return runCatching {
            val data = json.parseToJsonElement(raw)
            if (data is JsonArray) {
                // 旧版只保存列表，可能在请求失败时写入空数组。
                val badges = json.decodeFromJsonElement<List<UserBadgeItem>>(data)
                badges.takeIf { it.isNotEmpty() }?.let { CachedUserBadges(it) }
            } else {
                json.decodeFromJsonElement<CachedUserBadges>(data)
            }
        }.getOrNull()?.let { userBadgesCache.putIfAbsent(key, it) ?: it }
    }

    private fun saveCachedUserBadges(key: String, snapshot: CachedUserBadges) {
        userBadgesCache[key] = snapshot
        runCatching {
            sessionStore?.putString("user_badges_$key", json.encodeToString(snapshot))
        }
    }

    private val trustReportMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<TrustReport, Long>>()
    private val ldcUserInfoMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<LdcUserInfo, Long>>()

    fun getCachedTrustReport(username: String): Pair<TrustReport, Long>? {
        val key = username.lowercase().trim().removePrefix("@")
        trustReportMemoryCache[key]?.let { return it }
        val raw = sessionStore?.getString("trust_report_$key") ?: return null
        val time = sessionStore?.getString("trust_report_time_$key")?.toLongOrNull() ?: 0L
        return runCatching { json.decodeFromString<TrustReport>(raw) }.getOrNull()?.let { report ->
            (report to time).also { trustReportMemoryCache[key] = it }
        }
    }

    fun saveCachedTrustReport(username: String, report: TrustReport) {
        val key = username.lowercase().trim().removePrefix("@")
        val now = System.currentTimeMillis()
        trustReportMemoryCache[key] = report to now
        runCatching {
            sessionStore?.putString("trust_report_$key", json.encodeToString(report))
            sessionStore?.putString("trust_report_time_$key", now.toString())
        }
    }

    private val gamificationScoreMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Long>>()
    private val ldcTodayIncomeMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    internal fun creditDateStrOf(epochMs: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        }.format(java.util.Date(epochMs))

    internal fun currentCreditDateStr(): String = creditDateStrOf(System.currentTimeMillis())

    private fun normalizeCreditStatsDate(raw: String?, todayStr: String): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        Regex("^(\\d{4})[-/](\\d{2})[-/](\\d{2})").find(clean)?.let { m ->
            return "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}"
        }
        Regex("^(\\d{1,2})[-/](\\d{1,2})$").find(clean)?.let { m ->
            val year = todayStr.substring(0, 4)
            val month = m.groupValues[1].padStart(2, '0')
            val day = m.groupValues[2].padStart(2, '0')
            return "$year-$month-$day"
        }
        return clean
    }

    fun getCachedGamificationScoreEntry(username: String): Pair<Int, Long>? {
        val key = username.lowercase().trim().removePrefix("@")
        if (key.isEmpty()) return null
        gamificationScoreMemoryCache[key]?.let { return it }
        val saved = sessionStore?.getString("gamification_score_$key")?.toIntOrNull() ?: return null
        val savedTime = sessionStore?.getString("gamification_score_time_$key")?.toLongOrNull() ?: 0L
        return (saved to savedTime).also { gamificationScoreMemoryCache[key] = it }
    }

    fun getCachedGamificationScore(username: String): Int? = getCachedGamificationScoreEntry(username)?.first

    fun saveCachedGamificationScore(username: String, score: Int?, updatedAt: Long = System.currentTimeMillis()) {
        if (score == null) return
        val key = username.lowercase().trim().removePrefix("@")
        if (key.isEmpty()) return
        gamificationScoreMemoryCache[key] = score to updatedAt
        runCatching {
            sessionStore?.putString("gamification_score_$key", score.toString())
            sessionStore?.putString("gamification_score_time_$key", updatedAt.toString())
        }
        ldcUserInfoMemoryCache[key]?.let { (cachedInfo, cachedTime) ->
            if (cachedInfo.gamificationScore != score || updatedAt > cachedInfo.gamificationScoreUpdatedAt) {
                val updated = cachedInfo.copy(
                    gamificationScore = score,
                    gamificationScoreUpdatedAt = maxOf(cachedInfo.gamificationScoreUpdatedAt, updatedAt),
                )
                ldcUserInfoMemoryCache[key] = updated to cachedTime
                runCatching {
                    sessionStore?.putString("ldc_user_info_$key", json.encodeToString(updated))
                }
            }
        }
        onGamificationScoreSynced?.invoke(key, score, updatedAt)
    }

    fun getCachedLdcTodayIncome(username: String): String? {
        val key = username.lowercase().trim().removePrefix("@")
        if (key.isEmpty()) return null
        val today = currentCreditDateStr()
        ldcTodayIncomeMemoryCache[key]?.let { (date, income) ->
            if (date == today) return income
        }
        val raw = sessionStore?.getString("ldc_today_income_$key") ?: return null
        val sep = raw.indexOf('|')
        if (sep <= 0) return null
        val savedDate = raw.substring(0, sep)
        val savedIncome = raw.substring(sep + 1).takeIf { it.isNotBlank() } ?: return null
        if (savedDate != today) return null
        ldcTodayIncomeMemoryCache[key] = savedDate to savedIncome
        return savedIncome
    }

    fun saveCachedLdcTodayIncome(username: String, income: String?, dateStr: String? = null) {
        val cleanIncome = income?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val key = username.lowercase().trim().removePrefix("@")
        if (key.isEmpty()) return
        val today = currentCreditDateStr()
        val effectiveDate = normalizeCreditStatsDate(dateStr, today) ?: today
        if (effectiveDate != today) return
        ldcTodayIncomeMemoryCache[key] = effectiveDate to cleanIncome
        runCatching {
            sessionStore?.putString("ldc_today_income_$key", "$effectiveDate|$cleanIncome")
        }
        ldcUserInfoMemoryCache[key]?.let { (cachedInfo, cachedTime) ->
            if (cachedInfo.todayIncome != cleanIncome || cachedInfo.todayIncomeDate != effectiveDate) {
                val updated = cachedInfo.copy(todayIncome = cleanIncome, todayIncomeDate = effectiveDate)
                ldcUserInfoMemoryCache[key] = updated to cachedTime
                runCatching {
                    sessionStore?.putString("ldc_user_info_$key", json.encodeToString(updated))
                }
            }
        }
    }

    fun getCachedLdcUserInfo(username: String): Pair<LdcUserInfo, Long>? {
        val key = username.lowercase().trim().removePrefix("@")
        val today = currentCreditDateStr()
        val scoreEntry = getCachedGamificationScoreEntry(key)
        val fallbackIncome = getCachedLdcTodayIncome(key)
        fun patchInfo(info: LdcUserInfo, cachedAt: Long): LdcUserInfo {
            val useScoreEntry = scoreEntry != null &&
                (info.gamificationScore == null || scoreEntry.second >= info.gamificationScoreUpdatedAt)
            val effectiveScore = if (useScoreEntry) scoreEntry!!.first else info.gamificationScore
            val effectiveScoreTime = if (useScoreEntry) scoreEntry!!.second else info.gamificationScoreUpdatedAt
            val validTodayIncome = fallbackIncome ?: info.todayIncome?.takeIf { info.todayIncomeDate == today }
            val validTodayDate = if (validTodayIncome != null) today else null
            val effectiveFetchedAt = if (info.userInfoFetchedAt > 0L) info.userInfoFetchedAt else cachedAt
            return info.copy(
                gamificationScore = effectiveScore,
                gamificationScoreUpdatedAt = effectiveScoreTime,
                todayIncome = validTodayIncome,
                todayIncomeDate = validTodayDate,
                userInfoFetchedAt = effectiveFetchedAt,
            )
        }
        ldcUserInfoMemoryCache[key]?.let { (info, time) ->
            return patchInfo(info, time) to time
        }
        val raw = sessionStore?.getString("ldc_user_info_$key") ?: return null
        val time = sessionStore?.getString("ldc_user_info_time_$key")?.toLongOrNull() ?: 0L
        return runCatching { json.decodeFromString<LdcUserInfo>(raw) }.getOrNull()?.let { info ->
            (patchInfo(info, time) to time).also { ldcUserInfoMemoryCache[key] = it }
        }
    }

    fun saveCachedLdcUserInfo(username: String, info: LdcUserInfo) {
        val key = username.lowercase().trim().removePrefix("@")
        val today = currentCreditDateStr()
        val existingScore = getCachedGamificationScoreEntry(key)
        if (info.gamificationScore != null && info.gamificationScoreUpdatedAt > (existingScore?.second ?: -1L)) {
            saveCachedGamificationScore(key, info.gamificationScore, info.gamificationScoreUpdatedAt)
        }
        if (info.todayIncome != null && (info.todayIncomeDate == null || info.todayIncomeDate == today)) {
            saveCachedLdcTodayIncome(key, info.todayIncome, info.todayIncomeDate ?: today)
        }
        val latestScore = getCachedGamificationScoreEntry(key)
        val useInfoScore = info.gamificationScore != null &&
            (latestScore == null || info.gamificationScoreUpdatedAt >= latestScore.second)
        val validIncome = info.todayIncome?.takeIf { info.todayIncomeDate == today } ?: getCachedLdcTodayIncome(key)
        val now = System.currentTimeMillis()
        val effectiveInfo = info.copy(
            gamificationScore = if (useInfoScore) info.gamificationScore else latestScore?.first,
            gamificationScoreUpdatedAt = if (useInfoScore) info.gamificationScoreUpdatedAt else (latestScore?.second ?: 0L),
            todayIncome = validIncome,
            todayIncomeDate = if (validIncome != null) today else null,
            userInfoFetchedAt = if (info.userInfoFetchedAt > 0L) info.userInfoFetchedAt else now,
        )
        ldcUserInfoMemoryCache[key] = effectiveInfo to now
        runCatching {
            sessionStore?.putString("ldc_user_info_$key", json.encodeToString(effectiveInfo))
            sessionStore?.putString("ldc_user_info_time_$key", now.toString())
        }
    }

    private val cdkScoreMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Long>>()

    fun getCachedCdkScore(username: String): Pair<Int, Long>? {
        val key = username.lowercase().trim().removePrefix("@")
        cdkScoreMemoryCache[key]?.let { return it }
        val score = sessionStore?.getString("cdk_score_$key")?.toIntOrNull() ?: return null
        val time = sessionStore?.getString("cdk_score_time_$key")?.toLongOrNull() ?: 0L
        return (score to time).also { cdkScoreMemoryCache[key] = it }
    }

    fun saveCachedCdkScore(username: String, score: Int) {
        val key = username.lowercase().trim().removePrefix("@")
        val now = System.currentTimeMillis()
        cdkScoreMemoryCache[key] = score to now
        runCatching {
            sessionStore?.putString("cdk_score_$key", score.toString())
            sessionStore?.putString("cdk_score_time_$key", now.toString())
        }
    }

    suspend fun fetchChatChannels(): List<ChatChannelSummary> {
        val root = objectRequest("/chat/api/me/channels")
        val tracking = ((root["tracking"] as? JsonObject)?.get("channel_tracking") as? JsonObject)
            ?: JsonObject(emptyMap())
        return (root.objects("public_channels") + root.objects("direct_message_channels"))
            .mapNotNull { channel ->
                val id = channel.number("id") ?: return@mapNotNull null
                val chatable = channel["chatable"] as? JsonObject
                val rawLastMessage = channel["last_message"] as? JsonObject
                val lastMessage = rawLastMessage
                    ?.takeIf { it.number("id") != null }
                    ?.let { message ->
                        val user = message["user"] as? JsonObject
                        ChatMessageSummary(
                            id = message.number("id") ?: return@let null,
                            channelId = id,
                            message = message.text("message"),
                            cooked = message.text("cooked"),
                            createdAt = message.text("created_at").ifBlank { null },
                            user = user?.let { rawUser ->
                                ChatUserSummary(
                                    username = rawUser.text("username"),
                                    name = rawUser.text("name").ifBlank { null },
                                    avatarTemplate = rawUser.text("avatar_template").ifBlank { null },
                                )
                            },
                        )
                    }
                val member = channel["current_user_membership"] as? JsonObject
                val channelTracking = tracking[id.toString()] as? JsonObject
                val dmUsers = chatable?.objects("users").orEmpty().mapNotNull { rawUser ->
                    val username = rawUser.text("username")
                    if (username.isBlank()) null
                    else ChatUserSummary(
                        username = username,
                        name = rawUser.text("name").ifBlank { null },
                        avatarTemplate = rawUser.text("avatar_template").ifBlank { null },
                    )
                }
                ChatChannelSummary(
                    id = id,
                    title = channel.text("unicode_title").ifBlank { channel.text("title") },
                    chatableType = channel.text("chatable_type"),
                    categoryName = chatable?.text("name"),
                    unreadCount = channelTracking?.text("unread_count")?.toIntOrNull() ?: 0,
                    lastMessage = lastMessage,
                    membership = member?.let {
                        ChatMembership(
                            following = it["following"]?.jsonPrimitive?.booleanOrNull ?: false,
                            muted = it["muted"]?.jsonPrimitive?.booleanOrNull ?: false,
                            lastReadMessageId = it["last_read_message_id"]?.jsonPrimitive?.longOrNull,
                        )
                    },
                    dmUsers = dmUsers,
                )
            }
            .distinctBy { it.id }
            .sortedByDescending { it.lastMessage?.createdAt.orEmpty() }
    }

    suspend fun fetchChatMessages(
        channelId: Long,
        fromLastRead: Boolean = true,
        direction: String? = null,
        targetMessageId: Long? = null,
    ): ChatMessagesPage {
        val params = mutableListOf("page_size=50")
        if (direction != null) {
            params.add("direction=$direction")
        } else if (fromLastRead) {
            params.add("fetch_from_last_read=true")
        }
        if (targetMessageId != null) {
            params.add("target_message_id=$targetMessageId")
        }
        val body = request(
            "/chat/api/channels/$channelId/messages?" + params.joinToString("&"),
        )
        val root = json.parseToJsonElement(body).jsonObject
        val messages = root.arrayObjects("messages").mapNotNull { message ->
            runCatching {
                json.decodeFromJsonElement<ChatMessageSummary>(message).copy(channelId = channelId)
            }.getOrNull()
        }
        val meta = root["meta"] as? JsonObject
        val canLoadMorePast = meta?.get("can_load_more_past")?.jsonPrimitive?.booleanOrNull ?: false
        val canLoadMoreFuture = meta?.get("can_load_more_future")?.jsonPrimitive?.booleanOrNull ?: false
        return ChatMessagesPage(
            messages = messages,
            canLoadMorePast = canLoadMorePast,
            canLoadMoreFuture = canLoadMoreFuture,
        )
    }

    suspend fun setChatChannelMuted(channelId: Long, muted: Boolean) {
        require(channelId > 0)
        val settings = JsonObject(mapOf("muted" to JsonPrimitive(muted)))
        val body = JsonObject(mapOf("notifications_settings" to settings))
        mutate("/chat/api/channels/$channelId/notifications-settings/me", "PUT", body.toString())
    }

    suspend fun markChatChannelRead(channelId: Long, messageId: Long?) {
        val query = messageId?.let { "?message_id=$it" }.orEmpty()
        mutate("/chat/api/channels/$channelId/read$query", "PUT", "{}")
    }

    suspend fun sendChatMessage(
        channelId: Long,
        message: String,
        uploadIds: List<Long> = emptyList(),
    ) {
        require(message.isNotBlank() || uploadIds.isNotEmpty())
        val fields = mutableMapOf<String, JsonElement>(
            "message" to JsonPrimitive(message.trim())
        )
        if (uploadIds.isNotEmpty()) {
            fields["upload_ids"] = JsonArray(uploadIds.map { JsonPrimitive(it) })
        }
        val body = JsonObject(fields).toString()
        mutate("/chat/$channelId", "POST", body)
    }

    suspend fun createOrGetDirectMessageChannel(targetUsername: String): ChatChannelSummary {
        val body = JsonObject(
            mapOf(
                "target_usernames" to JsonArray(listOf(JsonPrimitive(targetUsername))),
                "upsert" to JsonPrimitive(true),
            )
        ).toString()
        val raw = mutate("/chat/api/direct-message-channels", "POST", body)
        val root = json.parseToJsonElement(raw).jsonObject
        val channelObj = (root["channel"] as? JsonObject) ?: (root["chat_channel"] as? JsonObject) ?: root
        val id = channelObj.number("id") ?: throw IllegalStateException("返回数据中未找到有效频道 ID")
        val chatable = channelObj["chatable"] as? JsonObject
        val dmUsers = chatable?.objects("users").orEmpty().mapNotNull { rawUser ->
            val username = rawUser.text("username")
            if (username.isBlank()) null
            else ChatUserSummary(
                username = username,
                name = rawUser.text("name").ifBlank { null },
                avatarTemplate = rawUser.text("avatar_template").ifBlank { null },
            )
        }
        return ChatChannelSummary(
            id = id,
            title = channelObj.text("unicode_title").ifBlank { channelObj.text("title").ifBlank { targetUsername } },
            chatableType = channelObj.text("chatable_type").ifBlank { "DirectMessage" },
            categoryName = null,
            unreadCount = 0,
            lastMessage = null,
            membership = null,
            dmUsers = dmUsers,
        )
    }

    /**
     * 发表回复。replyToPostNumber 为 null 时回复整个话题,否则回复指定楼层。
     * POST /posts.json 返回的是裸 post 对象或 enqueued 状态。
     */
    suspend fun createPost(
        topicId: Long,
        raw: String,
        replyToPostNumber: Int? = null,
        draftKey: String? = null,
    ): PostResult {
        val trimmed = raw.trim()
        require(trimmed.isNotBlank()) { "回复内容不能为空" }
        val fields = mutableMapOf<String, JsonElement>(
            "raw" to JsonPrimitive(trimmed),
            "topic_id" to JsonPrimitive(topicId),
        )
        replyToPostNumber?.takeIf { it > 0 }?.let { fields["reply_to_post_number"] = JsonPrimitive(it) }
        draftKey?.takeIf { it.isNotBlank() }?.let { fields["draft_key"] = JsonPrimitive(it) }
        val responseText = mutate("/posts.json", "POST", JsonObject(fields).toString())
        val parsed = json.parseToJsonElement(responseText)
        val decoded = PostResult.decode(parsed, json)
        if (decoded is PostResult.Enqueued) {
            val reviewId = decoded.pendingId
                ?: (parsed as? JsonObject)?.let { (it["pending_post"] as? JsonObject)?.number("id") }
            if (reviewId != null && reviewId > 0L) {
                pendingReplyTargets[reviewId] = replyToPostNumber?.takeIf { it > 0 } ?: 0
            }
        }
        return decoded
    }

    /**
     * 创建新话题。
     * POST /posts.json
     */
    suspend fun createTopic(
        title: String,
        raw: String,
        categoryId: Int? = null,
        tags: List<String> = emptyList(),
        draftKey: String? = "new_topic",
    ): PostResult {
        val trimmedTitle = title.trim()
        val trimmedRaw = raw.trim()
        require(trimmedTitle.isNotBlank()) { "请输入话题标题" }
        require(trimmedRaw.isNotBlank()) { "请输入话题内容" }
        val fields = mutableMapOf<String, JsonElement>(
            "title" to JsonPrimitive(trimmedTitle),
            "raw" to JsonPrimitive(trimmedRaw),
            "archetype" to JsonPrimitive("regular"),
        )
        categoryId?.takeIf { it > 0 }?.let { fields["category"] = JsonPrimitive(it) }
        val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanTags.isNotEmpty()) {
            fields["tags"] = JsonArray(cleanTags.map { JsonPrimitive(it) })
        }
        draftKey?.takeIf { it.isNotBlank() }?.let { fields["draft_key"] = JsonPrimitive(it) }
        val responseText = mutate("/posts.json", "POST", JsonObject(fields).toString())
        val parsed = json.parseToJsonElement(responseText)
        val decoded = PostResult.decode(parsed, json)
        if (decoded is PostResult.Enqueued) {
            val reviewId = decoded.pendingId
                ?: (parsed as? JsonObject)?.let { (it["pending_post"] as? JsonObject)?.number("id") }
            if (reviewId != null && reviewId > 0L && cleanTags.isNotEmpty()) {
                pendingTopicTags[reviewId] = cleanTags
            }
        }
        return decoded
    }

    /**
     * 照搬 FluxDO (DiscourseService.searchTags) 搜索与过滤分类标签。
     * GET /tags/filter/search?q={query}&limit=8&categoryId={categoryId}&filterForInput=true
     */
    suspend fun searchTags(
        categoryId: Int?,
        query: String = "",
        selectedTags: List<String> = emptyList(),
        limit: Int = 8,
        filterForInput: Boolean = true,
    ): DiscourseTagSearchResult {
        val params = mutableListOf<String>()
        params.add("q=${encode(query)}")
        if (filterForInput) {
            params.add("filterForInput=true")
        }
        params.add("limit=$limit")
        if (categoryId != null && categoryId > 0) {
            params.add("categoryId=$categoryId")
        }
        for (tag in selectedTags) {
            if (tag.isNotBlank()) {
                params.add("selected_tags[]=${encode(tag)}")
            }
        }
        val path = "/tags/filter/search?${params.joinToString("&")}"
        return runCatching {
            val responseText = request(path)
            val root = json.parseToJsonElement(responseText) as? JsonObject
            val resultsArray = root?.get("results") as? JsonArray
            val results = resultsArray.orEmpty().mapNotNull { elem ->
                (elem as? JsonObject)?.let { obj ->
                    val name = obj.text("name")
                    val text = obj.text("text").ifBlank { name }
                    val count = obj.number("count")?.toInt() ?: 0
                    if (name.isNotBlank()) DiscourseTagInfo(name = name, text = text, count = count) else null
                }
            }
            val reqObj = root?.get("required_tag_group") as? JsonObject
            val reqName = reqObj?.text("name")
            val reqMin = reqObj?.number("min_count")?.toInt() ?: 1

            if (results.isNotEmpty()) {
                DiscourseTagSearchResult(results = results, requiredTagName = reqName, requiredTagMinCount = reqMin)
            } else {
                val cat = if (categoryId != null) categoryCache?.get(categoryId) else null
                val fallbackList = fixedTagsForCategory(cat)
                    .filter { query.isBlank() || it.contains(query, ignoreCase = true) }
                    .map { DiscourseTagInfo(name = it, text = it, count = 0) }
                DiscourseTagSearchResult(results = fallbackList)
            }
        }.getOrElse {
            val cat = if (categoryId != null) categoryCache?.get(categoryId) else null
            val fallbackList = fixedTagsForCategory(cat)
                .filter { query.isBlank() || it.contains(query, ignoreCase = true) }
                .map { DiscourseTagInfo(name = it, text = it, count = 0) }
            DiscourseTagSearchResult(results = fallbackList)
        }
    }

    suspend fun fetchCategoryTags(categoryId: Int?, query: String = "", limit: Int = 8): List<String> {
        return searchTags(categoryId, query, limit = limit).results.map { it.name }
    }

    /**
     * 拉取当前用户的草稿列表（与 PC 端 `/my/activity/drafts` 打通）。
     * GET /drafts.json
     */
    suspend fun fetchDrafts(burst: Boolean = false): List<DraftItem> {
        val root = objectRequest("/drafts.json?offset=0&limit=50", burst = burst)
        val draftObjs = root.objects("drafts")
        val known = categoryCache ?: categories()
        return draftObjs.mapNotNull { obj ->
            val draftKey = obj.text("draft_key").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val sequence = obj.text("sequence").toLongOrNull() ?: 0L
            val dataRaw = obj.text("data")
            val dataObj = runCatching {
                if (dataRaw.isNotBlank()) json.parseToJsonElement(dataRaw).jsonObject else null
            }.getOrNull()

            val raw = dataObj?.text("reply").orEmpty()
            val topicId = obj.number("topic_id") ?: dataObj?.number("topic_id")
            val action = dataObj?.text("action")?.takeIf { it.isNotBlank() }
                ?: if (topicId != null && topicId > 0L) "reply" else "createTopic"
            val title = dataObj?.text("title")?.takeIf { it.isNotBlank() }
                ?: Jsoup.parseBodyFragment(obj.text("title")).text()
            val categoryId = dataObj?.text("categoryId")?.toIntOrNull()
                ?: dataObj?.text("category_id")?.toIntOrNull()
                ?: obj.text("category_id").toIntOrNull()
            val tags = (dataObj?.get("tags") as? JsonArray).orEmpty().mapNotNull { elem ->
                (elem as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: (elem as? JsonObject)?.text("name")?.takeIf { it.isNotBlank() }
                    ?: (elem as? JsonObject)?.text("id")?.takeIf { it.isNotBlank() }
            }
            val replyToPostNumber = dataObj?.text("postId")?.toIntOrNull()?.takeIf { it > 0 }
                ?: obj.text("post_number").toIntOrNull()?.takeIf { it > 0 }
            val postId = dataObj?.number("postId")
            val excerptSource = obj.text("excerpt").ifBlank { raw }
            val excerpt = Jsoup.parseBodyFragment(excerptSource).text().trim()
            val createdAt = obj.text("created_at").ifBlank { null }
            val username = obj.text("username").ifBlank { obj.text("name") }.ifBlank { null }
            val avatarUrl = avatarUrlOf(obj.text("avatar_template"))
            val closed = (obj["closed"] as? JsonPrimitive)?.booleanOrNull == true
            val archetype = obj.text("archetype").ifBlank { dataObj?.text("archetypeId").orEmpty() }.ifBlank { "regular" }

            DraftItem(
                draftKey = draftKey,
                sequence = sequence,
                title = title,
                raw = raw,
                excerpt = excerpt,
                categoryId = categoryId,
                category = categoryId?.let { known[it] },
                tags = tags,
                action = action,
                topicId = topicId,
                replyToPostNumber = replyToPostNumber,
                postId = postId,
                createdAt = createdAt,
                username = username,
                avatarUrl = avatarUrl,
                closed = closed,
                archetype = archetype,
            )
        }
    }

    /**
     * 保存草稿至 Discourse 服务端（POST /drafts.json）。
     * 若遇到 409 Conflict（跨端编辑导致 sequence 过期），自动拉取最新 sequence 重试一次。
     */
    suspend fun saveDraft(
        draftKey: String = "new_topic",
        sequence: Long = 0L,
        title: String = "",
        raw: String,
        categoryId: Int? = null,
        tags: List<String> = emptyList(),
        action: String = "createTopic",
        topicId: Long? = null,
        replyToPostNumber: Int? = null,
    ): Long {
        val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val dataMap = mutableMapOf<String, JsonElement>(
            "reply" to JsonPrimitive(raw),
            "action" to JsonPrimitive(action),
            "title" to JsonPrimitive(title.trim()),
            "categoryId" to (categoryId?.takeIf { it > 0 }?.let { JsonPrimitive(it) } ?: JsonNull),
            "tags" to JsonArray(cleanTags.map { JsonPrimitive(it) }),
            "archetypeId" to JsonPrimitive("regular"),
            "metaData" to JsonNull,
            "composerTime" to JsonPrimitive(1500),
            "typingTime" to JsonPrimitive(1200),
        )
        if (topicId != null && topicId > 0L) {
            dataMap["topic_id"] = JsonPrimitive(topicId)
        }
        if (replyToPostNumber != null && replyToPostNumber > 0) {
            dataMap["postId"] = JsonPrimitive(replyToPostNumber)
        }
        val dataString = JsonObject(dataMap).toString()

        suspend fun doSave(seq: Long): Long {
            preclearanceWaiter?.invoke(6_000L)
            val payload = JsonObject(
                mapOf(
                    "draft_key" to JsonPrimitive(draftKey),
                    "sequence" to JsonPrimitive(seq),
                    "data" to JsonPrimitive(dataString),
                ),
            ).toString()
            val responseText = mutate("/drafts.json", "POST", payload)
            val root = runCatching { json.parseToJsonElement(responseText).jsonObject }.getOrNull()
            return root?.text("draft_sequence")?.toLongOrNull() ?: (seq + 1L)
        }

        return try {
            doSave(sequence)
        } catch (e: HttpStatusException) {
            if (e.status == 409) {
                val latestSeq = runCatching {
                    fetchDrafts(burst = true).firstOrNull { it.draftKey == draftKey }?.sequence
                }.getOrNull() ?: 0L
                doSave(latestSeq)
            } else {
                throw e
            }
        }
    }

    /**
     * 删除服务端草稿（DELETE /drafts/{draft_key}.json）。
     */
    suspend fun deleteDraft(draftKey: String, sequence: Long = 0L) {
        require(draftKey.isNotBlank()) { "草稿标识不能为空" }
        suspend fun doDelete(seq: Long) {
            val payload = JsonObject(
                mapOf(
                    "draft_key" to JsonPrimitive(draftKey),
                    "sequence" to JsonPrimitive(seq),
                ),
            ).toString()
            mutate(
                "/drafts/${encode(draftKey)}.json?draft_key=${encode(draftKey)}&sequence=$seq",
                "DELETE",
                payload,
            )
        }
        try {
            doDelete(sequence)
        } catch (e: HttpStatusException) {
            if (e.status == 409) {
                val latestSeq = runCatching {
                    fetchDrafts(burst = true).firstOrNull { it.draftKey == draftKey }?.sequence
                }.getOrNull() ?: return
                doDelete(latestSeq)
            } else {
                throw e
            }
        }
    }

    /** 编辑楼层。PUT /posts/{id}.json 返回的 post 被包在 `{"post":{...}}` 里,要解一层。 */
    suspend fun updatePost(postId: Long, raw: String): Post {
        val trimmed = raw.trim()
        require(trimmed.isNotBlank()) { "回复内容不能为空" }
        val body = JsonObject(mapOf(
            "post" to JsonObject(mapOf("raw" to JsonPrimitive(trimmed))),
        )).toString()
        val response = json.parseToJsonElement(mutate("/posts/$postId.json", "PUT", body)).jsonObject
        val post = response["post"] ?: error("编辑响应缺少 post 字段")
        return json.decodeFromJsonElement(Post.serializer(), post)
    }

    suspend fun deletePost(postId: Long) { mutate("/posts/$postId.json", "DELETE") }

    /**
     * 解析指定话题的 1 楼 Post ID（供列表页长按直接添加书签或举报使用）。
     */
    suspend fun fetchTopicFirstPostId(topicId: Long): Long {
        require(topicId > 0L) { "话题不存在" }
        val detail = fetchTopic(topicId, burst = true, trackVisit = false)
        return detail.postStream.posts.firstOrNull { it.postNumber == 1 }?.id
            ?: detail.postStream.posts.firstOrNull()?.id
            ?: detail.postStream.stream.firstOrNull()
            ?: error("无法获取该话题的首楼信息")
    }

    /**
     * 为楼层添加书签。
     * POST /bookmarks.json
     * 返回新建的书签 ID。
     */
    suspend fun bookmarkPost(postId: Long): Long {
        require(postId > 0L) { "楼层不存在" }
        val body = JsonObject(mapOf(
            "bookmarkable_id" to JsonPrimitive(postId),
            "bookmarkable_type" to JsonPrimitive("Post"),
        )).toString()
        val response = json.parseToJsonElement(mutate("/bookmarks.json", "POST", body)).jsonObject
        return (response["id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
            ?: error("书签结果无法确认，请刷新楼层后检查收藏状态")
    }

    /**
     * 从话题列表直接为话题添加书签。
     */
    suspend fun bookmarkTopic(topicId: Long, knownFirstPostId: Long? = null): Long {
        val firstPostId = knownFirstPostId?.takeIf { it > 0L } ?: fetchTopicFirstPostId(topicId)
        return bookmarkPost(firstPostId)
    }

    /**
     * 删除书签。
     * DELETE /bookmarks/{id}.json
     */
    suspend fun unbookmarkPost(bookmarkId: Long, expectedUserId: Long? = null, expectedGeneration: Long? = null) {
        require(bookmarkId > 0L) { "缺少书签信息，请刷新楼层后再取消收藏" }
        mutate("/bookmarks/$bookmarkId.json", "DELETE", beforeAttempt = {
            if (expectedUserId != null && (expectedUserId <= 0L || sessionStore?.currentUserId() != expectedUserId || sessionStore?.sessionGeneration != expectedGeneration)) {
                throw CancellationException("账号已切换，已取消操作")
            }
        })
    }

    /**
     * 举报楼层。
     * POST /post_actions.json
     */
    suspend fun flagPost(postId: Long, reasonId: Int, message: String? = null) {
        require(postId > 0L) { "楼层不存在" }
        val reason = PostFlagReason.entries.firstOrNull { it.id == reasonId }
        require(reason != null) { "请选择有效的举报原因" }
        require(!reason.requiresMessage || !message.isNullOrBlank()) { "请补充需要版主处理的问题" }
        val fields = mutableMapOf<String, JsonElement>(
            "id" to JsonPrimitive(postId),
            "post_action_type_id" to JsonPrimitive(reasonId),
            "flag_topic" to JsonPrimitive(false),
        )
        if (reason.requiresMessage && !message.isNullOrBlank()) {
            fields["message"] = JsonPrimitive(message.trim())
        }
        mutate("/post_actions.json", "POST", JsonObject(fields).toString())
    }

    /**
     * 设置话题通知级别 (0: 免打扰, 1: 常规, 2: 跟踪, 3: 关注)。
     * POST /t/{topic_id}/notifications.json
     */
    suspend fun setTopicNotificationLevel(topicId: Long, level: Int) {
        require(topicId > 0L && level in 0..3) { "无效的话题通知级别" }
        val body = JsonObject(mapOf(
            "notification_level" to JsonPrimitive(level),
        )).toString()
        mutate("/t/$topicId/notifications.json", "POST", body)
        sessionStore?.saveTopicNotificationLevel(topicId, level)
    }

    /**
     * 上传一个文件,返回可直接写进正文 raw 的结果。
     *
     * Discourse 的发帖接口只收纯文本,附件要分两步:先 POST /uploads.json 拿 short_url
     * (形如 `upload://xxx.png`),再把 Markdown 短码拼进 raw。
     * `synchronous=true` 让服务端同步处理完再返回,省掉轮询。
     */
    suspend fun uploadFile(fileName: String, mimeType: String, bytes: ByteArray): UploadedFile {
        ensureRequestAllowed()
        val expectedUserId = sessionStore?.currentUserId()
        val expectedGeneration = sessionStore?.sessionGeneration
        UploadLimits.rejectReason(fileName, bytes.size.toLong())?.let { throw LoginRejectedException(it) }
        var revalidated = false
        var csrfRefreshed = false
        var rateLimitRetried = false
        var authRestored = false
        while (true) {
            checkWriteSession(expectedUserId, expectedGeneration)
            val csrf = obtainCsrf(forceRefresh = csrfRefreshed)
            var roundSnapshot = currentRateLimitRound()
            val result = postGate.withLock {
                throttlePost(burst = true)
                checkWriteSession(expectedUserId, expectedGeneration)
                // 上传同样每次发送前（含重试）重新经过冷却/探针/恢复期闸门。
                val ticket = acquireWriteTicket(sessionStore = sessionStore) { sessionStore?.sessionGeneration ?: -1L }
                var status = -1
                try {
                    checkWriteSession(expectedUserId, expectedGeneration)
                    roundSnapshot = ticket.round
                    val transport = transportProvider()
                    transport.upload(
                        "/uploads.json", csrf, fileName, mimeType, bytes,
                        mapOf("type" to "composer", "synchronous" to "true"),
                    ).also { status = it.status }
                } finally {
                    lastPostRequestAt = SystemClock.elapsedRealtime()
                    if (status == 429) releaseInFlight(ticket) else settleWriteTicket(ticket, status, sessionStore)
                }
            }
            val receivedAt = result.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
            try {
                checkWriteSession(expectedUserId, expectedGeneration)
                diagnostics.recordStatus(transportProvider().name, result.status, "/uploads")
                if (result.status == 429) {
                    val cfChallenge = isCfChallengeBody(result.body, result.contentType)
                    val cooldownEx = enterRateLimitCooldown(
                        path = "/uploads.json",
                        retryAfterSeconds = result.retryAfterSeconds,
                        cfChallenge = cfChallenge,
                        requestRound = roundSnapshot,
                        requestGeneration = expectedGeneration ?: -1L,
                        receivedAtElapsedMs = receivedAt,
                    )
                    val waitSec = result.retryAfterSeconds ?: 3L
                    if (!cfChallenge && !rateLimitRetried && waitSec in 1L..AUTO_RETRY_MAX_WAIT_SECONDS) {
                        rateLimitRetried = true
                        delay(waitSec * 1_000L)
                        continue
                    }
                    throw cooldownEx
                }
            } finally {
                if (result.status == 429) releaseGetProbeForRound(roundSnapshot)
            }
            if (result.challenged) {
                clearCachedCsrfToken()
                if (!result.clearanceChallengedNoted) {
                    noteRequestClearanceChallenged(result.sentClearanceFp, "/uploads.json", result.sentClearanceGeneration)
                }
                // 对齐 v1.3.1：撞盾先静默过盾，连 CSRF 一起重取后重传一次。
                if (!revalidated && sessionStore?.sessionChanging != true && !isRateLimitCoolingDown() &&
                    transportProvider().revalidate("/uploads.json", result.sentClearanceFp, requestHost = Config.HOST)
                ) {
                    revalidated = true
                    csrfRefreshed = true
                    continue
                }
                throw NeedsInteractiveVerification("上传需要重新验证", failedClearanceFp = result.sentClearanceFp)
            }
            if (result.status == 0) {
                // 路径 B 的"不支持上传"也走这里,它把原因放在 body 里。
                throw result.body.takeIf { it.isNotBlank() && !it.startsWith("java.") }
                    ?.let { LoginRejectedException(it) } ?: NetworkTimeoutException()
            }
            if ((result.status == 403 || result.status == 422) && !csrfRefreshed &&
                (result.body.contains("BAD CSRF", ignoreCase = true) || result.body.contains("csrf", ignoreCase = true))
            ) {
                clearCachedCsrfToken()
                csrfRefreshed = true
                continue
            }
            if (result.status == 403 && !authRestored && isNotLoggedIn403(result.body)) {
                authRestored = true
                val healed = restoreWriteAuthentication(result, expectedUserId, expectedGeneration)
                if (healed) {
                    diagnostics.log("上传遇 403 未登录，已从本地备份补回会话凭据 _t 并重取 CSRF 重放")
                    clearCachedCsrfToken()
                    csrfRefreshed = true
                    continue
                }
                throw LoginRejectedException("登录状态已失效，请重新登录后再上传")
            }
            val payload = runCatching { json.parseToJsonElement(result.body).jsonObject }.getOrNull()
            if (result.status !in 200..299) {
                // 站方的拒绝原因(类型不允许/太大)在 errors 数组里,原样转给用户最有用。
                val serverMessage = (payload?.get("errors") as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.joinToString("\n")?.take(400)
                throw LoginRejectedException(
                    serverMessage?.takeIf { it.isNotBlank() } ?: "上传失败，请稍后重试",
                )
            }
            val root = payload ?: throw LoginRejectedException("上传响应格式不正确")
            val shortUrl = root.text("short_url").ifBlank { root.text("url") }
            if (shortUrl.isBlank()) throw LoginRejectedException("上传响应缺少文件地址")
            return UploadedFile(
                id = root.number("id"),
                shortUrl = shortUrl,
                fileName = root.text("original_filename").ifBlank { fileName },
                width = root.text("width").toIntOrNull() ?: 0,
                height = root.text("height").toIntOrNull() ?: 0,
                url = root.text("url").takeIf { it.isNotBlank() },
            )
        }
    }

    /** 取楼层原文。post_stream 下发的楼层只有 cooked,编辑前必须单独取一次 raw。 */
    suspend fun fetchPostRaw(postId: Long): String =
        objectRequest("/posts/$postId.json").text("raw")

    suspend fun fetchPostMarkdown(topicId: Long, postNumber: Int): String {
        require(topicId > 0 && postNumber > 0)
        return request("/raw/$topicId/$postNumber")
    }

    suspend fun fetchTopicMarkdownPage(topicId: Long, page: Int = 1): String {
        require(topicId > 0 && page > 0)
        return request("/raw/$topicId?page=$page")
    }

    suspend fun fetchPostRevision(postId: Long, revision: Int? = null): PostRevision {
        require(postId > 0 && (revision == null || revision > 0))
        val body = request("/posts/$postId/revisions/${revision?.toString() ?: "latest"}.json")
        return json.decodeFromString<PostRevision>(body)
    }

    suspend fun searchEditorSuggestions(query: EditorCompletionRequest): List<EditorSuggestion> {
        require(query.marker == '@' || query.marker == '#')
        // 逐字输入补全绝不阻塞主链路或强闯冷却：遇冷却、正在恢复安全凭据或区域等待 > 2.5s 时立刻退让回本地结果。
        if (isRateLimitCoolingDown() || isClearanceRecovering(sessionStore)) {
            throw RateLimitException(rateLimitRemainingMs().coerceAtLeast(1_000L))
        }
        val zoneWait = org.linuxdo.android.net.ZoneRequestLedger.nextZoneApiWaitMs(
            present = true,
            postOAuthActive = postOAuthQuietRemainingMs() > 0L,
            isSubsite = false,
        )
        if (zoneWait > 2_500L) {
            throw RateLimitException(zoneWait)
        }
        val path = if (query.marker == '@') buildString {
            append("/u/search/users.json?term=").append(encode(query.term))
            append("&include_groups=").append(query.includeGroups)
            append("&limit=8")
            query.topicId?.takeIf { it > 0 }?.let { append("&topic_id=").append(it) }
            query.categoryId?.takeIf { it > 0 }?.let { append("&category_id=").append(it) }
        } else "/hashtags/search.json?term=${encode(query.term)}&order%5B%5D=category&order%5B%5D=tag"
        // 对齐 fluxdo (`isSilent: true, priority: 'normal'`)：走正常前景读窗口避免被后台低优配额误杀，同时禁用重验绝不弹盾。
        val result = json.parseToJsonElement(request(path, present = true, retryAllowed = false)).jsonObject
        val identifierRegex = Regex("[A-Za-z0-9_.-]+")
        return if (query.marker == '@') {
            val users = result.objects("users").mapNotNull { user ->
                val username = user.text("username").takeIf { it.matches(identifierRegex) } ?: return@mapNotNull null
                val displayName = user.text("name").trim()
                    .takeIf { it.isNotEmpty() && !it.equals(username, ignoreCase = true) }
                    .orEmpty()
                EditorSuggestion(
                    insertion = "@$username",
                    label = "@$username",
                    description = displayName,
                    avatarUrl = user.text("avatar_template").takeIf { it.isNotBlank() }?.let { avatarUrlOf(it) },
                    isGroup = false,
                )
            }
            val groups = if (query.includeGroups) {
                result.objects("groups").mapNotNull { group ->
                    val name = group.text("name").takeIf { it.matches(identifierRegex) } ?: return@mapNotNull null
                    val fullName = group.text("full_name").trim()
                        .takeIf { it.isNotEmpty() && !it.equals(name, ignoreCase = true) }
                        .orEmpty()
                    EditorSuggestion(
                        insertion = "@$name",
                        label = "@$name",
                        description = fullName,
                        avatarUrl = null,
                        isGroup = true,
                    )
                }
            } else {
                emptyList()
            }
            users + groups
        } else result.objects("results").mapNotNull { item ->
            val ref = item.text("ref").takeIf { it.isNotBlank() && it.none(Char::isWhitespace) } ?: return@mapNotNull null
            EditorSuggestion("#$ref", item.text("text").ifBlank { ref },
                if (item.text("type") == "category") "分类 · $ref" else "标签 · $ref")
        }
    }

    suspend fun votePoll(postId: Long, pollName: String, optionIds: List<String>): DiscoursePoll {
        require(optionIds.isNotEmpty())
        val body = buildString {
            append("post_id=").append(encode(postId.toString()))
            append("&poll_name=").append(encode(pollName))
            optionIds.distinct().forEach { optionId ->
                append("&options%5B%5D=").append(encode(optionId))
            }
        }
        val response = json.parseToJsonElement(
            mutate("/polls/vote", "PUT", body, Transport.FORM_CONTENT_TYPE),
        ).jsonObject
        return json.decodeFromJsonElement(response["poll"] ?: error("投票响应缺少结果"))
    }
    suspend fun fetchUnreadSummary(scope: NotificationScope): UnreadSummary {
        // Discourse 的 /notifications.json 不支持 filter=unread 参数；不带 recent=true 时会返回账号
        // 自注册以来的全量历史分页，导致 while 循环把多年前未逐条点击的陈年记录累加为 99+ 且耗时十余秒。
        // 统一使用 recent=true&limit=50&silent=true，与网页端顶栏铃铛及后台 NotificationWorker 严格同源。
        return parseUnreadSummary(
            request(LOGIN_CF_GATE_PATH, present = false),
            scope,
        )
    }

    private fun parseUnreadSummary(payload: String, scope: NotificationScope): UnreadSummary {
        val page = json.decodeFromString<UnreadNotificationPage>(payload)
        val fresh = page.notifications.distinctBy { it.id }
        val count = fresh.count { it.countsAsUnread(scope) }
        val unreadByType = mutableMapOf<Int, Int>()
        fresh.filter { !it.read }.forEach { unreadByType[it.type] = (unreadByType[it.type] ?: 0) + 1 }
        // 按分类汇总。NotificationFilter.All.includes() 对所有类型都成立,所以 All 项
        // 拿到的是"全部类型的未读总数" —— 比铃铛口径的 count 更适合判断全部分类有没有变化。
        val byFilter = NotificationFilter.entries.associateWith { filter ->
            unreadByType.entries.filter { filter.includes(it.key) }.sumOf { it.value }
        }
        val recentEntries = runCatching {
            json.parseToJsonElement(payload).jsonObject.objects("notifications")
                .map(::toNotificationEntry)
        }.getOrDefault(emptyList())
        return UnreadSummary(
            count = count,
            unreadFilters = byFilter.filterValues { it > 0 }.keys,
            unreadByFilter = byFilter,
            recentEntries = recentEntries,
            hasMore = page.hasMore(0, 50),
        )
    }

    suspend fun unreadCount(scope: NotificationScope): Int = fetchUnreadSummary(scope).count


    suspend fun markNotificationRead(id: Long) {
        mutate("/notifications/mark-read.json", "PUT", JsonObject(mapOf("id" to JsonPrimitive(id))).toString())
    }

    suspend fun markAllNotificationsRead() {
        mutate("/notifications/mark-read.json", "PUT", "{}")
    }

    suspend fun setSolution(postId: Long, accepted: Boolean) {
        mutate("/solution/${if (accepted) "accept" else "unaccept"}.json", "POST",
            JsonObject(mapOf("id" to JsonPrimitive(postId))).toString())
    }

    /**
     * 发写请求。
     *
     * 被 CF 挑战时先静默重验证再重发一次,而不是直接把用户丢进全屏验证页 ——
     * 看了半小时帖子点个赞刚好撞上 cf_clearance 过期,是很常见的。
     *
     * 重放是安全的:CF 的挑战是在边缘拦下的(cf-mitigated: challenge),源站压根没收到这个请求,
     * 所以不存在"已经执行了又执行一次"。但**必须连 CSRF 一起重取** —— 重验证会在 WebView 里
     * 重新加载首页,Discourse 可能借机换掉 _forum_session,旧 token 就失效了。
     * 只重试一次,再挑战就交给用户出面。
     */
    private suspend fun mutate(
        path: String,
        method: String,
        body: String? = null,
        contentType: String = Transport.JSON_CONTENT_TYPE,
        beforeAttempt: () -> Unit = {},
        reactionToggle: Boolean = false,
        actionQuotaOnly: Boolean = false,
    ): String {
        ensureRequestAllowed()
        val expectedUserId = sessionStore?.currentUserId()
        val expectedGeneration = sessionStore?.sessionGeneration
        var revalidated = false
        var staleReplayed = false
        var csrfRefreshed = false
        var rateLimitRetried = false
        var authRestored = false
        while (true) {
            checkWriteSession(expectedUserId, expectedGeneration)
            beforeAttempt()
            val csrf = obtainCsrf(forceRefresh = csrfRefreshed)
            var roundSnapshot = currentRateLimitRound()
            val mainSite = requestHost(path) == Config.HOST
            val result = postGate.withLock {
                throttlePost(burst = true)
                checkWriteSession(expectedUserId, expectedGeneration)
                beforeAttempt()
                awaitZoneApiBudget(present = true, isSubsite = !mainSite)
                // 每次实际发送（含重试）都重新经过冷却/探针/恢复期闸门，缓存的 CSRF 不能绕过。
                val ticket = if (mainSite) acquireWriteTicket(sessionStore = sessionStore) { sessionStore?.sessionGeneration ?: -1L } else null
                var status = -1
                try {
                    checkWriteSession(expectedUserId, expectedGeneration)
                    roundSnapshot = ticket?.round ?: currentRateLimitRound()
                    val transport = transportProvider()
                    transport.write(path, method, body, csrf, contentType).also { status = it.status }
                } finally {
                    lastPostRequestAt = SystemClock.elapsedRealtime()
                    // 429 由下方冷却逻辑按轮次结算探针，其余结果在这里结算。
                    if (ticket != null) {
                        if (status == 429) releaseInFlight(ticket) else settleWriteTicket(ticket, status, sessionStore)
                    }
                }
            }
            val receivedAt = result.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
            try {
                checkWriteSession(expectedUserId, expectedGeneration)
                diagnostics.recordStatus(transportProvider().name, result.status, path)
                if (result.status == 429) {
                    val cfChallenge = ChallengeDetector.isChallenge429(result.status, result.cfMitigated, result.body) ||
                        isCfChallengeBody(result.body, result.contentType)
                    if (cfChallenge) {
                        // 速率型挑战：凭据仍有效。仅在携带过期值时换新值重放，或当前无凭据(sent=-)时静默补签一次，否则递增冷却。
                        // 服务端已给出等待时间时不换值重放、不补签，直接按截止时间冷却。
                        val serverWait = (result.retryAfterSeconds ?: 0L) > 0L
                        if (requestHost(path) == Config.HOST && !revalidated && !serverWait && sessionStore?.sessionChanging != true) {
                            if (!staleReplayed && isCarriedClearanceStale(result.sentClearanceFp)) {
                                clearCachedCsrfToken()
                                revalidated = true
                                csrfRefreshed = true
                                continue
                            }
                            if (result.sentClearanceFp == "-" &&
                                !isRateLimitCoolingDown() &&
                                SystemClock.elapsedRealtime() >= getRevalidateBlockedUntil &&
                                silentRevalidateForGet(path, result.sentClearanceFp, invalidateBeforeAcquire = false) != null
                            ) {
                                revalidated = true
                                csrfRefreshed = true
                                continue
                            }
                        }
                        throw enterChallenge429Cooldown(
                            path = path,
                            retryAfterSeconds = result.retryAfterSeconds,
                            sentClearanceFp = result.sentClearanceFp,
                            requestRound = roundSnapshot,
                            requestGeneration = expectedGeneration ?: -1L,
                            receivedAtElapsedMs = receivedAt,
                        )
                    }
                    // Discourse 的点赞额度与邀请冷却等单接口业务限流独立处理，避免误触发全站请求冷却。
                    if ((reactionToggle || actionQuotaOnly) && !result.challenged &&
                        result.cfMitigated?.contains("challenge", ignoreCase = true) != true
                    ) {
                        val error = parseErrorBody(result.body)
                        if ((error?.get("error_type") as? JsonPrimitive)?.contentOrNull == "rate_limit") {
                            val serverMsg = error.serverErrorMessage()
                            if (reactionToggle) {
                                throw ReactionRateLimitException(serverMsg ?: "回应次数已达上限，请稍后重试")
                            }
                            val extras = error["extras"] as? JsonObject
                            val waitSec = (extras?.get("wait_seconds") as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                                ?: (extras?.get("time_left") as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                                ?: result.retryAfterSeconds
                            throw HttpStatusException(429, serverMsg ?: "您执行此操作的次数过多，请稍后再试", waitSec)
                        }
                    }
                    val cooldownEx = enterRateLimitCooldown(
                        path = path,
                        retryAfterSeconds = result.retryAfterSeconds,
                        requestRound = roundSnapshot,
                        requestGeneration = expectedGeneration ?: -1L,
                        receivedAtElapsedMs = receivedAt,
                    )
                    val waitSec = result.retryAfterSeconds ?: 3L
                    if (!rateLimitRetried && waitSec in 1L..AUTO_RETRY_MAX_WAIT_SECONDS) {
                        rateLimitRetried = true
                        delay(waitSec * 1_000L)
                        continue
                    }
                    throw cooldownEx
                }
            } finally {
                if (result.status == 429 && mainSite) releaseGetProbeForRound(roundSnapshot)
            }
            if (result.challenged || (result.status == 403 && ChallengeDetector.isChallenge(result.status, "", result.body, result.contentType))) {
                if (requestHost(path) != Config.HOST) {
                    if (!result.clearanceChallengedNoted) {
                        noteRequestClearanceChallenged(result.sentClearanceFp, path, result.sentClearanceGeneration)
                    }
                    throw HttpStatusException(result.status, "子站安全验证未通过，请稍后重试", result.retryAfterSeconds)
                }
                clearCachedCsrfToken()
                // 换值重放与同代际 8s 边缘首次 403 缓冲重放只占自己一次机会，不占静默补签。
                val edgeGrace = !staleReplayed && !revalidated &&
                    sessionStore?.isInFreshClearanceEdgeGrace(result.sentClearanceFp, result.sentClearanceGeneration) == true
                if (!staleReplayed && !revalidated && (edgeGrace || isCarriedClearanceStale(result.sentClearanceFp))) {
                    staleReplayed = true
                    csrfRefreshed = true
                    if (edgeGrace) {
                        diagnostics.log("写请求新票同代际首次边缘 403 缓冲重放(sent=${result.sentClearanceFp}): $path")
                        delay(350L)
                    } else {
                        diagnostics.log("写请求携带过期 cf_clearance 撞盾(sent=${result.sentClearanceFp})，直接换新值并重取 CSRF 重放: $path")
                    }
                    continue
                }
                if (staleReplayed) {
                    noteRequestClearanceChallenged(
                        result.sentClearanceFp,
                        path,
                        result.sentClearanceGeneration,
                        bypassFreshGrace = true,
                    )
                } else if (!result.clearanceChallengedNoted) {
                    noteRequestClearanceChallenged(result.sentClearanceFp, path, result.sentClearanceGeneration)
                }
                // 对齐 v1.3.1：先静默过盾再连 CSRF 一起重发一次。CF 挑战在边缘拦截，源站没收到，重放安全。
                // 不能在这里删 cf_clearance：删了之后所有请求都必然撞盾，静默过盾也失去了可续的凭据。
                // clearChallenge 最长要等 30 秒，绝不能占着 postGate 等。
                if (!revalidated && sessionStore?.sessionChanging != true && !isRateLimitCoolingDown() &&
                    transportProvider().revalidate(path, result.sentClearanceFp, requestHost = requestHost(path))
                ) {
                    revalidated = true
                    csrfRefreshed = true
                    continue
                }
                notify403OrChallenged("mutate $path challenged")
                throw NeedsInteractiveVerification("安全验证已过期，请完成人机验证", failedClearanceFp = result.sentClearanceFp)
            }
            if (result.status == 0) throw NetworkTimeoutException()
            if ((result.status == 403 || result.status == 422) && !csrfRefreshed &&
                (result.body.contains("BAD CSRF", ignoreCase = true) || result.body.contains("csrf", ignoreCase = true))
            ) {
                clearCachedCsrfToken()
                csrfRefreshed = true
                continue
            }
            if (result.status == 403 && !authRestored && isNotLoggedIn403(result.body)) {
                authRestored = true
                val healed = restoreWriteAuthentication(result, expectedUserId, expectedGeneration)
                if (healed) {
                    diagnostics.log("写请求遇 403 未登录，已从本地备份补回会话凭据 _t 并重取 CSRF 重放: $path")
                    clearCachedCsrfToken()
                    csrfRefreshed = true
                    continue
                }
                throw LoginRejectedException("登录状态已失效，请重新登录后再提交，当前内容已保留")
            }
            if (result.status !in 200..299) {
                if (result.status == 403) {
                    notify403OrChallenged("mutate $path 403")
                }
                val message = if (result.status >= 500) "结果未确认，请刷新楼层后检查提交状态"
                    else parseErrorBody(result.body).serverErrorMessage() ?: "操作未提交，请稍后重试"
                throw HttpStatusException(result.status, message)
            }
            return result.body
        }
    }

    private class ReactionRateLimitException(message: String) : Exception(message)

    private fun parseErrorBody(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun JsonObject?.serverErrorMessage(): String? =
        (this?.get("errors") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.joinToString("\n")?.take(400)?.takeIf { it.isNotBlank() }

    private fun checkWriteSession(userId: Long?, generation: Long?) {
        val store = sessionStore ?: return
        if (store.sessionChanging || store.isSessionRecoveryPending() || store.currentUserId() != userId || store.sessionGeneration != generation) {
            throw CancellationException("账号已切换，已取消原账号的操作")
        }
    }

    private suspend fun restoreWriteAuthentication(result: TransportResult, userId: Long?, generation: Long?): Boolean {
        val store = sessionStore ?: return false
        if (userId == null || userId <= 0L || generation == null || result.sentSessionTokenHash == null) return false
        checkWriteSession(userId, generation)
        val healed = withContext(Dispatchers.Main) {
            store.tryHealMissingSessionInWebView(userId, generation, result.sentSessionTokenHash)
        }
        checkWriteSession(userId, generation)
        if (!healed) return false
        clearCachedCsrfToken()
        if (isRateLimitCoolingDown()) return false
        val response = try {
            getSemaphore.withPermit {
                var status = -1
                withMainSiteReadGate(
                    isMainSite = true,
                    present = false,
                    sessionStore = store,
                    statusOf = { status },
                ) { round ->
                    val res = transportProvider().getWithoutRevalidate("/session/current.json", present = false)
                    val recvAt = res.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
                    diagnostics.recordStatus(transportProvider().name, res.status, "/session/current")
                    if (res.status == 429) {
                        status = 429
                        val cf429 = ChallengeDetector.isChallenge429(res.status, res.cfMitigated, res.body) || isCfChallengeBody(res.body, res.contentType)
                        if (cf429) {
                            enterChallenge429Cooldown("/session/current.json", res.retryAfterSeconds, res.sentClearanceFp, round, generation, recvAt)
                        } else {
                            enterRateLimitCooldown("/session/current.json", res.retryAfterSeconds, requestRound = round, requestGeneration = generation, receivedAtElapsedMs = recvAt)
                        }
                    } else {
                        status = res.status
                    }
                    res
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RateLimitException) {
            return false
        }
        checkWriteSession(userId, generation)
        if (response.status != 200 || response.challenged) return false
        val actualUserId = runCatching {
            json.parseToJsonElement(response.body).jsonObject["current_user"]?.jsonObject
                ?.get("id")?.jsonPrimitive?.longOrNull
        }.getOrNull() ?: return false
        if (actualUserId != userId) {
            withContext(Dispatchers.Main) {
                checkWriteSession(userId, generation)
                store.clearSessionCookie("恢复的登录账号ID不一致(expected=$userId, actual=$actualUserId)")
            }
            throw LoginRejectedException("恢复的登录账号不一致，请重新登录")
        }
        return true
    }

    suspend fun search(query: String, page: Int, order: SearchOrder = SearchOrder.Relevance): SearchPage {
        val orderedQuery = if (order.key.isEmpty()) query else
            query.replace(Regex("(?:^|\\s)order:\\S+"), " ").trim() + " order:${order.key}"
        val response = json.decodeFromString<SearchResponse>(
            request("/search.json?q=${encode(orderedQuery)}&page=$page&type_filter=topic"),
        )
        val known = categories()
        val posts = response.posts.groupBy { it.topicId }
        val topicsById = response.topics.associateBy { it.id }
        val matches: List<Pair<Topic, Post?>> = response.posts.filter { it.postNumber > 0 }.mapNotNull { post ->
            topicsById[post.topicId]?.let { it to post }
        }
        val matchedTopics = matches.mapTo(hashSetOf()) { it.first.id }
        val entries = matches + response.topics.filterNot { it.id in matchedTopics }.map { it to null }
        return SearchPage(
            items = entries.map { (topic, author) ->
                val cachedLevel = sessionStore?.getTopicNotificationLevel(topic.id)
                val effectiveLevelCode = cachedLevel ?: topic.notificationLevel?.takeIf { it in 0..3 && it != 1 }
                val notificationLevel = effectiveLevelCode?.let { TopicNotificationLevel.fromCode(it) }
                TopicListItem(
                    topic = (reading?.mergeReadState(topic) ?: topic).copy(
                        excerpt = if (author != null) Jsoup.parseBodyFragment(author.blurb.ifBlank { author.cooked }).text() else topic.excerpt),
                    authorUsername = author?.username,
                    authorName = author?.name,
                    avatarUrl = avatarUrlOf(author?.avatarTemplate, author?.animatedAvatar, size = 64),
                    staticAvatarUrl = avatarUrlOf(author?.avatarTemplate, null, size = 64),
                    category = known[topic.categoryId],
                    notificationLevel = notificationLevel,
                    targetPostNumber = author?.postNumber?.takeIf { it > 0 },
                )
            },
            excerpts = posts.mapValues { (_, matches) -> Jsoup.parseBodyFragment(matches.first().blurb).text() },
            hasMore = response.grouped.more && response.topics.isNotEmpty(),
        )
    }

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    suspend fun searchInTopic(topicId: Long, query: String, page: Int, order: SearchOrder): TopicSearchPage {
        require(topicId > 0L)
        val clean = query.replace(Regex("(?i)(?:^|\\s)topic:\\S+"), " ")
            .replace(Regex("(?i)(?:^|\\s)order:\\S+"), " ").trim()
        if (clean.isBlank()) return TopicSearchPage(emptyList(), false)
        val scoped = "$clean topic:$topicId" + if (order.key.isBlank()) "" else " order:${order.key}"
        val response = json.decodeFromString<SearchResponse>(request("/search.json?q=${encode(scoped)}&page=$page&type_filter=topic"))
        val hits = response.posts.filter { it.topicId == topicId && it.postNumber > 0 }.distinctBy { it.id }.map {
            TopicSearchHit(it.id, it.postNumber, it.username, avatarUrlOf(it.avatarTemplate, it.animatedAvatar, size = 64),
                it.createdAt, Jsoup.parseBodyFragment(it.blurb.ifBlank { it.cooked }).text())
        }
        return TopicSearchPage(hits, response.grouped.more && response.posts.isNotEmpty())
    }

    suspend fun fetchTopicMetadata(topicId: Long): TopicMetadata {
        return parseTopicMetadata(objectRequest("/t/$topicId.json?track_visit=false"), topicId)
    }

    suspend fun fetchTopicEditRules(): TopicEditRules {
        val site = objectRequest("/site.json")
        val categories = site.objects("categories").map { json.decodeFromJsonElement(Category.serializer(), it) }
        val settings = try {
            val html = request("/", present = false, retryAllowed = false)
            val doc = Jsoup.parse(html)
            val element = doc.getElementById("data-preloaded") ?: doc.selectFirst("[data-preloaded]")
            val raw = if (element?.tagName() == "script") element.data() else element?.attr("data-preloaded")
            val preloaded = raw?.takeIf { it.isNotBlank() }?.let { json.parseToJsonElement(it) as? JsonObject }
            when (val value = preloaded?.get("siteSettings")) {
                is JsonObject -> value
                is JsonPrimitive -> json.parseToJsonElement(value.content) as? JsonObject
                else -> null
            }
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { null }
        return TopicEditRules(
            categories = flattenCategories(categories).distinctBy { it.id },
            canTagTopics = (site["can_tag_topics"] as? JsonPrimitive)?.booleanOrNull == true,
            minTitleLength = settings?.number("min_topic_title_length")?.toInt()?.takeIf { it > 0 } ?: 15,
            minPmTitleLength = settings?.number("min_personal_message_title_length")?.toInt()?.takeIf { it > 0 } ?: 2,
            uncategorizedId = settings?.number("uncategorized_category_id")?.toInt() ?: 1,
        )
    }

    suspend fun searchTopicEditTags(categoryId: Int?, query: String, selectedTags: List<String>): DiscourseTagSearchResult {
        val params = mutableListOf("q=${encode(query)}", "limit=8", "filterForInput=true")
        categoryId?.let { params += "categoryId=$it" }
        selectedTags.forEach { params += "selected_tags[]=${encode(it)}" }
        val root = objectRequest("/tags/filter/search?${params.joinToString("&")}")
        val group = root["required_tag_group"] as? JsonObject
        return DiscourseTagSearchResult(
            root.objects("results").mapNotNull { obj -> obj.text("name").takeIf { it.isNotBlank() }?.let {
                DiscourseTagInfo(it, obj.text("text").ifBlank { it }, obj.number("count")?.toInt() ?: 0)
            } }, group?.text("name"), group?.number("min_count")?.toInt() ?: 1,
        )
    }

    suspend fun updateTopicMetadata(original: TopicMetadata, rules: TopicEditRules, patch: TopicMetadataPatch, userId: Long, generation: Long): TopicMetadata {
        require(userId > 0L) { "请先登录账号" }
        require(patch.changed) { "话题信息没有变化" }
        validateTopicMetadata(original, rules, patch)?.let { throw IllegalArgumentException(it) }
        val guard = {
            val session = sessionStore ?: throw CancellationException("缺少账号状态")
            if (session.currentUserId() != userId || session.sessionGeneration != generation || session.sessionChanging) {
                throw CancellationException("账号已切换，已取消编辑")
            }
        }
        guard()
        mutate("/t/-/${original.topicId}.json", "PUT", patch.formBody(), Transport.FORM_CONTENT_TYPE, guard)
        guard()
        val confirmed = try { fetchTopicMetadata(original.topicId) }
            catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        guard()
        if (patch.tags?.isEmpty() == true && (confirmed == null || confirmed.tags.isNotEmpty())) {
            throw HttpStatusException(503, "保存请求已返回，但尚未确认标签清空，请核对后重试")
        }
        return confirmed ?: patch.applyTo(original)
    }

    suspend fun fetchProfile(
        username: String,
        section: ProfileSection,
        cursor: Int,
        notificationFilter: NotificationFilter = NotificationFilter.All,
        excludeIds: Set<String> = emptySet(),
        present: Boolean = true,
        nextPath: String? = null,
    ): ProfilePage {
        val userPath = encode(username)
        return when (section) {
            ProfileSection.Summary -> {
                val root = objectRequest("/u/$userPath/summary.json", present = present)
                val summary = root["user_summary"] as? JsonObject ?: JsonObject(emptyMap())
                val metrics = listOf("days_visited" to "访问天数", "time_read" to "阅读时长",
                    "topics_entered" to "浏览话题", "posts_read_count" to "已读帖子",
                    "likes_given" to "送出赞", "likes_received" to "收到赞",
                    "topic_count" to "创建话题", "post_count" to "回复数量",
                    "bookmark_count" to "我的收藏")
                ProfilePage(fields = metrics.map { (key, label) ->
                    val value = summary.text(key)
                    label to if (key == "time_read" && value.toLongOrNull() != null) "${value.toLong() / 60} 分钟" else value.ifBlank { "—" }
                })
            }
            ProfileSection.Account -> {
                val user = objectRequest("/u/$userPath.json", present = present)["user"] as? JsonObject ?: error("账号信息格式不正确")
                notifyUserTrustLevelFromJson(user, fallbackUsername = username)
                (user["gamification_score"] as? JsonPrimitive)?.intOrNull?.let { score ->
                    saveCachedGamificationScore(username, score)
                }
                // 固定只有这两个请求,第二个走突发间隔。并发没有意义 —— gate 是全局串行锁,
                // async 出去也只会卡在同一把锁上,真正的开销是锁后的节流等待。
                val emails = objectRequest("/u/$userPath/emails.json", burst = true, present = present)
                ProfilePage(fields = listOf(
                    "用户名" to user.text("username").ifBlank { username },
                    "显示名称" to user.text("name").ifBlank { "未设置" },
                    "信任等级" to user.text("trust_level").let { if (it.isBlank()) "—" else "Lv$it" },
                    "注册日期" to user.text("created_at").take(10).ifBlank { "—" },
                    "个人简介" to Jsoup.parseBodyFragment(user.text("bio_raw").ifBlank { user.text("bio_cooked") }).text().ifBlank { "未设置" },
                    "主邮箱" to emails.text("email").ifBlank { user.text("email") }.ifBlank { "服务端未返回" },
                    "备用邮箱" to (emails["secondary_emails"] as? JsonArray).orEmpty()
                        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString("\n").ifBlank { "未设置" },
                ))
            }
            ProfileSection.Activity -> {
                val actions = objectRequest("/user_actions.json?username=$userPath&offset=${cursor * 30}&limit=30", present = present).objects("user_actions")
                ProfilePage(entries = actions.mapIndexed { index, action ->
                    ProfileEntry("${cursor * 30 + index}:${action.text("post_id")}",
                        action.text("title").ifBlank { "社区活动" },
                        listOf(activityLabel(action.text("action_type")), Jsoup.parseBodyFragment(action.text("excerpt")).text(),
                            action.text("created_at").take(10)).filter { it.isNotBlank() }.joinToString(" · "),
                        action.number("topic_id"),
                        postNumber = action.text("post_number").toIntOrNull()?.takeIf { it > 0 })
                }, hasMore = actions.size >= 30, nextCursor = cursor + 1)
            }
            ProfileSection.Notifications -> fetchNotifications(cursor, nextPath, notificationFilter, excludeIds, present = present)
            ProfileSection.Messages -> {
                val result = toPage(json.decodeFromString(request("/topics/private-messages/$userPath.json?page=$cursor", present = present)))
                ProfilePage(entries = result.items.map { item -> ProfileEntry(item.topic.id.toString(), item.topic.title,
                    "${item.topic.replyCount} 回复 · ${item.topic.lastPostedAt?.take(10).orEmpty()}", item.topic.id,
                    unread = item.topic.unseen, avatarUrl = item.avatarUrl, actor = item.authorUsername) },
                    hasMore = result.hasMore, nextCursor = cursor + 1)
            }
        }
    }

    /** 获取用户在社区的回复历史列表 (filter=5 对应 Discourse user replies) */
    suspend fun fetchUserReplies(username: String, cursor: Int): Pair<List<UserReplyItem>, Boolean> {
        val userPath = URLEncoder.encode(username, "UTF-8")
        val allCategories = categories()
        val actions = objectRequest("/user_actions.json?username=$userPath&offset=${cursor * 30}&limit=30&filter=5")
            .objects("user_actions")
        val items = actions.mapIndexed { index, action ->
            val catId = action.number("category_id")?.toInt()
            val cat = catId?.let { allCategories[it] }
            val avatarTpl = action.text("acting_avatar_template").ifBlank { action.text("avatar_template") }
            val avatarUrl = if (avatarTpl.isNotBlank()) avatarUrlOf(avatarTpl) else null
            UserReplyItem(
                id = "${cursor * 30 + index}:${action.text("post_id")}",
                topicId = action.number("topic_id") ?: 0L,
                postNumber = action.text("post_number").toIntOrNull()?.takeIf { it > 0 },
                title = action.text("title").ifBlank { "无标题话题" },
                categoryId = catId?.toLong(),
                categoryName = cat?.name,
                categoryColor = cat?.color,
                createdAt = action.text("created_at").ifBlank { null },
                commentExcerpt = Jsoup.parseBodyFragment(action.text("excerpt")).text(),
                username = action.text("acting_username").ifBlank { action.text("username").ifBlank { username } },
                avatarUrl = avatarUrl,
            )
        }
        return items to (actions.size >= 30)
    }

    /** 通用获取用户各类动态动作列表 (filter: 4=话题, 5=回复, 1=点赞, 17=投票, 15=已解决, 等等) */
    suspend fun fetchUserActionItems(username: String, filter: String?, cursor: Int): Pair<List<UserReplyItem>, Boolean> {
        val userPath = URLEncoder.encode(username, "UTF-8")
        val allCategories = categories()
        val filterParam = if (!filter.isNullOrBlank()) "&filter=$filter" else ""
        val actions = objectRequest("/user_actions.json?username=$userPath&offset=${cursor * 30}&limit=30$filterParam")
            .objects("user_actions")
        val items = actions.mapIndexed { index, action ->
            val catId = action.number("category_id")?.toInt()
            val cat = catId?.let { allCategories[it] }
            val avatarTpl = action.text("acting_avatar_template").ifBlank { action.text("avatar_template") }
            val avatarUrl = if (avatarTpl.isNotBlank()) avatarUrlOf(avatarTpl) else null
            UserReplyItem(
                id = "${cursor * 30 + index}:${action.text("post_id")}",
                topicId = action.number("topic_id") ?: 0L,
                postNumber = action.text("post_number").toIntOrNull()?.takeIf { it > 0 },
                title = action.text("title").ifBlank { "无标题话题" },
                categoryId = catId?.toLong(),
                categoryName = cat?.name,
                categoryColor = cat?.color,
                createdAt = action.text("created_at").ifBlank { null },
                commentExcerpt = Jsoup.parseBodyFragment(action.text("excerpt")).text(),
                username = action.text("acting_username").ifBlank { action.text("username").ifBlank { username } },
                avatarUrl = avatarUrl,
            )
        }
        return items to (actions.size >= 30)
    }

    suspend fun fetchUserSummary(username: String): UserSummaryData {
        val userPath = URLEncoder.encode(username, "UTF-8")
        val raw = objectRequest("/u/$userPath/summary.json")
        val summary = raw["user_summary"] as? JsonObject ?: JsonObject(emptyMap())

        val topicsList = raw.objects("topics").map { t ->
            SummaryTopicItem(
                id = t.number("id") ?: 0L,
                title = t.text("title"),
                likeCount = t.number("like_count")?.toInt() ?: 0,
                createdAt = t.text("created_at").ifBlank { null },
                categoryId = t.number("category_id"),
            )
        }
        val topicMap = topicsList.associateBy { it.id }

        val repliesList = summary.objects("replies").map { r ->
            val topicId = r.number("topic_id") ?: 0L
            val topic = topicMap[topicId]
            val topicTitle = (r["topic"] as? JsonObject)?.text("title") ?: topic?.title ?: "#$topicId"
            SummaryReplyItem(
                topicId = topicId,
                postNumber = r.number("post_number")?.toInt() ?: 1,
                title = topicTitle,
                likeCount = r.number("like_count")?.toInt() ?: 0,
                createdAt = r.text("created_at").ifBlank { null },
            )
        }

        val linksList = summary.objects("links").map { l ->
            val topicId = l.number("topic_id")
            val topic = topicId?.let { topicMap[it] }
            val topicTitle = (l["topic"] as? JsonObject)?.text("title") ?: topic?.title
            SummaryLinkItem(
                url = l.text("url"),
                title = l.text("title").ifBlank { null },
                clicks = l.number("clicks")?.toInt() ?: 0,
                postNumber = l.number("post_number")?.toInt(),
                topicId = topicId,
                topicTitle = topicTitle,
            )
        }

        fun parseUserWithCount(list: List<JsonObject>): List<SummaryUserItem> = list.mapNotNull { u ->
            val uName = u.text("username")
            if (uName.isBlank()) null
            else SummaryUserItem(
                id = u.number("id") ?: 0L,
                username = uName,
                avatarTemplate = u.text("avatar_template").ifBlank { null },
                count = u.number("count")?.toInt() ?: 0,
            )
        }

        val mostReplied = parseUserWithCount(summary.objects("most_replied_to_users"))
        val mostLikedBy = parseUserWithCount(summary.objects("most_liked_by_users"))
        val mostLiked = parseUserWithCount(summary.objects("most_liked_users"))

        val topCategories = summary.objects("top_categories").map { c ->
            SummaryCategoryItem(
                id = c.number("id") ?: 0L,
                name = c.text("name"),
                color = c.text("color").ifBlank { null },
                topicCount = c.number("topic_count")?.toInt() ?: 0,
                postCount = c.number("post_count")?.toInt() ?: 0,
            )
        }

        val badgesList = raw.objects("badges").map { b ->
            SummaryBadgeItem(
                id = b.number("id") ?: 0L,
                name = b.text("name"),
                description = b.text("description").ifBlank { null },
                icon = b.text("icon").ifBlank { null },
                badgeTypeId = b.number("badge_type_id")?.toInt() ?: 0,
            )
        }

        return UserSummaryData(
            daysVisited = summary.number("days_visited")?.toInt() ?: 0,
            postsReadCount = summary.number("posts_read_count")?.toInt() ?: 0,
            likesReceived = summary.number("likes_received")?.toInt() ?: 0,
            likesGiven = summary.number("likes_given")?.toInt() ?: 0,
            topicCount = summary.number("topic_count")?.toInt() ?: 0,
            postCount = summary.number("post_count")?.toInt() ?: 0,
            timeRead = summary.number("time_read")?.toInt() ?: 0,
            bookmarkCount = summary.number("bookmark_count")?.toInt() ?: 0,
            topicsEntered = summary.number("topics_entered")?.toInt() ?: 0,
            topTopics = topicsList,
            topReplies = repliesList,
            topLinks = linksList,
            mostRepliedToUsers = mostReplied,
            mostLikedByUsers = mostLikedBy,
            mostLikedUsers = mostLiked,
            topCategories = topCategories,
            badges = badgesList,
        )
    }

    @Volatile private var cachedAllBadgesRaw: Pair<Long, JsonObject>? = null
    private val allBadgesGate = Mutex()

    private suspend fun getAllBadgesRaw(present: Boolean = false): JsonObject? {
        val now = SystemClock.elapsedRealtime()
        cachedAllBadgesRaw?.let { (time, data) ->
            if (now - time < 1_800_000L) return data
        }
        return allBadgesGate.withLock {
            val second = cachedAllBadgesRaw
            if (second != null && SystemClock.elapsedRealtime() - second.first < 1_800_000L) {
                return@withLock second.second
            }
            val fetched = try {
                objectRequest("/badges.json", present = present, retryAllowed = present).takeIf { it["badges"] is JsonArray }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (fetched != null) {
                cachedAllBadgesRaw = Pair(SystemClock.elapsedRealtime(), fetched)
            }
            fetched ?: second?.second
        }
    }

    private val userBadgesGates = ConcurrentHashMap<String, Mutex>()

    /**
     * 获取用户徽章数据：
     * 1. 按账号复用 10 分钟内的本地结果，串行更新同一账号；
     * 2. 请求官方接口 /user-badges/{username}.json?grouped=true 获取用户已获得的徽章；
     * 3. 请求全站徽章池 /badges.json (带 30m 内存缓存) 补全未获得的徽章；
     * 4. 严格使用官方名称、描述 (HTML 清洗) 与图标/图片；
     * 5. 优先排序已获取的徽章，后排未获取的徽章。
     */
    suspend fun fetchUserBadges(
        username: String,
        forceRefresh: Boolean = false,
        present: Boolean = false,
    ): List<UserBadgeItem> = withContext(Dispatchers.IO) {
        val key = username.lowercase().trim().removePrefix("@")
        userBadgesGates.computeIfAbsent(key) { Mutex() }.withLock {
            val cached = getCachedUserBadges(key)
            if (!forceRefresh && cached != null && cached.isFresh()) return@withLock cached.badges
            doFetchUserBadges(key, cached?.badges.orEmpty(), present = present)
        }
    }

    private suspend fun doFetchUserBadges(
        key: String,
        cachedBadges: List<UserBadgeItem>,
        present: Boolean = false,
    ): List<UserBadgeItem> {
        val userPath = encode(key)
        val userBadgesRaw = objectRequest("/user-badges/$userPath.json?grouped=true", present = present, retryAllowed = present)
        check(userBadgesRaw["user_badges"] is JsonArray) { "缺少用户徽章数据" }

        val allBadgesRaw = getAllBadgesRaw(present = present)

        val userBadgesList = userBadgesRaw.objects("user_badges")
        val earnedMap = mutableMapOf<Long, Pair<String?, Int>>() // badgeId -> (grantedAt, count)
        userBadgesList.forEach { ub ->
            val bId = ub.number("badge_id") ?: return@forEach
            val grantedAt = ub.text("granted_at").ifBlank { null }
            val count = ub.number("count")?.toInt() ?: 1
            earnedMap[bId] = Pair(grantedAt, count)
        }

        val badgeDefMap = mutableMapOf<Long, JsonObject>()
        userBadgesRaw.objects("badges").forEach { b ->
            val id = b.number("id") ?: return@forEach
            badgeDefMap[id] = b
        }
        allBadgesRaw?.objects("badges")?.forEach { b ->
            val id = b.number("id") ?: return@forEach
            if (!badgeDefMap.containsKey(id)) {
                badgeDefMap[id] = b
            }
        }

        val result = mutableListOf<UserBadgeItem>()
        badgeDefMap.values.forEach { b ->
            val id = b.number("id") ?: return@forEach
            val name = b.text("name")
            if (name.isBlank()) return@forEach
            val rawDesc = b.text("description").ifBlank { null }
            val cleanDesc = rawDesc?.let { org.jsoup.Jsoup.parseBodyFragment(it).text() } ?: rawDesc
            val icon = b.text("icon").ifBlank { null }
            val imageUrl = b.text("image_url").ifBlank { null }?.let { url ->
                if (url.startsWith("/")) "https://linux.do$url" else url
            }
            val badgeTypeId = b.number("badge_type_id")?.toInt() ?: 3
            val badgeGroupingId = b.number("badge_grouping_id")?.toInt() ?: 0
            val grantCount = b.number("grant_count")?.toInt() ?: 0

            val earnedInfo = earnedMap[id]
            val isEarned = earnedInfo != null

            result.add(
                UserBadgeItem(
                    id = id,
                    badgeId = id,
                    name = name,
                    description = cleanDesc,
                    icon = icon,
                    imageUrl = imageUrl,
                    badgeTypeId = badgeTypeId,
                    badgeGroupingId = badgeGroupingId,
                    grantCount = grantCount,
                    grantedAt = earnedInfo?.first,
                    count = earnedInfo?.second ?: 0,
                    isEarned = isEarned,
                )
            )
        }

        // 全站目录暂不可用时，用上次的徽章定义补齐，获得状态仍以本次用户接口为准。
        if (allBadgesRaw == null) {
            val knownIds = result.mapTo(mutableSetOf()) { it.badgeId }
            cachedBadges.filterNot { it.badgeId in knownIds }.forEach { badge ->
                val earned = earnedMap[badge.badgeId]
                result.add(badge.copy(isEarned = earned != null, grantedAt = earned?.first, count = earned?.second ?: 0))
            }
            check(result.isNotEmpty()) { "徽章目录暂不可用" }
        }

        // 优先已获得（按获得时间倒序），随后按未获得（按等级与获得人数排序）
        val sorted = result.sortedWith(
            compareByDescending<UserBadgeItem> { it.isEarned }
                .thenByDescending { it.grantedAt ?: "" }
                .thenBy { it.badgeTypeId }
                .thenByDescending { it.grantCount }
        )
        currentCoroutineContext().ensureActive()
        val completeCatalog = allBadgesRaw != null || result.any { !it.isEarned }
        saveCachedUserBadges(key, CachedUserBadges(sorted, if (completeCatalog) System.currentTimeMillis() else 0L))
        return sorted
    }

    suspend fun fetchUserBoosts(username: String, beforeBoostId: Long? = null): Pair<List<UserReplyItem>, Long?> {
        val userPath = URLEncoder.encode(username, "UTF-8")
        val query = if (beforeBoostId != null) "?before_boost_id=$beforeBoostId" else ""
        val raw = objectRequest("/discourse-boosts/users/$userPath/boosts-given.json$query")
        val boosts = raw.objects("boosts")
        val items = boosts.mapNotNull { b ->
            val id = b.number("id") ?: return@mapNotNull null
            val post = b["post"] as? JsonObject
            val cooked = b.text("cooked")
            val postUrl = post?.text("url").orEmpty()
            val parsedPostNumber = postUrl.trimEnd('/').split('/').lastOrNull()?.toIntOrNull()
            val postNumber = parsedPostNumber ?: post?.number("post_number")?.toInt() ?: 1
            val topicId = post?.number("topic_id") ?: 0L
            val topicTitle = post?.text("topic_title")?.ifBlank { "话题 #$topicId" } ?: "话题 #$topicId"
            val excerptText = Jsoup.parseBodyFragment(cooked.ifBlank { post?.text("excerpt").orEmpty() }).text()
            UserReplyItem(
                id = "boost_$id",
                topicId = topicId,
                postNumber = postNumber,
                title = topicTitle,
                categoryId = null,
                categoryName = "Boost",
                categoryColor = "F59E0B",
                createdAt = b.text("created_at").ifBlank { null },
                commentExcerpt = excerptText,
                username = username,
                avatarUrl = null,
            )
        }.distinctBy { it.id }
        val minId = boosts.mapNotNull { it.number("id") }.minOrNull()
        return items to (if (boosts.size >= 20) minId else null)
    }

    suspend fun fetchUserVotedTopics(username: String, page: Int = 0): Pair<List<UserReplyItem>, Boolean> {
        val userPath = URLEncoder.encode(username, "UTF-8")
        val query = if (page > 0) "?page=$page" else ""
        val raw = objectRequest("/topics/voted-by/$userPath.json$query")
        val allCategories = categories()
        val users = raw.objects("users").associate { u ->
            u.number("id") to (u.text("username") to u.text("avatar_template"))
        }
        val topicList = raw["topic_list"] as? JsonObject
        val topics = topicList?.objects("topics").orEmpty()
        val moreTopicsUrl = topicList?.text("more_topics_url")
        val hasMore = !moreTopicsUrl.isNullOrBlank()
        val items = topics.mapIndexedNotNull { index, t ->
            val id = t.number("id") ?: return@mapIndexedNotNull null
            val catId = t.number("category_id")?.toInt()
            val cat = catId?.let { allCategories[it] }
            val posters = t.objects("posters")
            val originalPosterId = posters.firstOrNull()?.number("user_id")
            val userInfo = originalPosterId?.let { users[it] }
            val authorName = userInfo?.first?.takeIf { it.isNotBlank() } ?: username
            val avatarTpl = userInfo?.second?.takeIf { it.isNotBlank() }
            val resolvedAvatar = avatarTpl?.let { avatarUrlOf(it, 48) }
            val replyCount = t.number("posts_count")?.minus(1)?.coerceAtLeast(0) ?: 0
            UserReplyItem(
                id = "vote_${page}_${index}_$id",
                topicId = id,
                postNumber = 1,
                title = t.text("title").ifBlank { "投票话题 #$id" },
                categoryId = catId?.toLong(),
                categoryName = cat?.name,
                categoryColor = cat?.color,
                createdAt = t.text("created_at").ifBlank { null },
                commentExcerpt = "已投票 · 获赞 ${t.number("like_count") ?: 0} · 回复 $replyCount",
                username = authorName,
                avatarUrl = resolvedAvatar,
            )
        }.distinctBy { it.topicId }
        return items to hasMore
    }

    suspend fun fetchUserSolvedPosts(username: String, offset: Int = 0): Pair<List<UserReplyItem>, Boolean> {
        val userPath = URLEncoder.encode(username, "UTF-8")
        val raw = objectRequest("/solution/by_user.json?username=$userPath&offset=$offset")
        val allCategories = categories()
        val solvedPosts = raw.objects("user_solved_posts")
        val items = solvedPosts.mapIndexedNotNull { index, s ->
            val postId = s.number("post_id") ?: s.number("id") ?: return@mapIndexedNotNull null
            val topicId = s.number("topic_id") ?: 0L
            val catId = s.number("category_id")?.toInt()
            val cat = catId?.let { allCategories[it] }
            UserReplyItem(
                id = "solved_${offset + index}_$postId",
                topicId = topicId,
                postNumber = s.number("post_number")?.toInt() ?: 1,
                title = s.text("title").ifBlank { s.text("topic_title").ifBlank { "已采纳回答" } },
                categoryId = catId?.toLong(),
                categoryName = cat?.name ?: "已采纳解答",
                categoryColor = cat?.color ?: "10B981",
                createdAt = s.text("created_at").ifBlank { null },
                commentExcerpt = Jsoup.parseBodyFragment(s.text("excerpt")).text(),
                username = username,
                avatarUrl = null,
            )
        }.distinctBy { it.id }
        return items to (solvedPosts.size >= 30)
    }

    suspend fun fetchUserReactions(username: String, beforeReactionId: Long? = null): Pair<List<UserReplyItem>, Long?> {
        val userPath = URLEncoder.encode(username, "UTF-8")
        val query = if (beforeReactionId != null) "?username=$userPath&before_reaction_user_id=$beforeReactionId" else "?username=$userPath"
        val rawStr = request("/discourse-reactions/posts/reactions.json$query")
        val jsonEl = json.parseToJsonElement(rawStr)
        val reactionList: List<JsonObject> = when (jsonEl) {
            is JsonArray -> jsonEl.filterIsInstance<JsonObject>()
            is JsonObject -> jsonEl.objects("reactions").ifEmpty { jsonEl.objects("posts") }
            else -> emptyList()
        }
        val items = reactionList.mapNotNull { item ->
            val id = item.number("id") ?: return@mapNotNull null
            val post = item["post"] as? JsonObject
            val reaction = item["reaction"] as? JsonObject
            val reactionValue = reaction?.text("reaction_value")?.ifBlank { reaction?.text("id") } ?: "heart"
            val topicId = post?.number("topic_id") ?: 0L
            val postNumber = post?.number("post_number")?.toInt() ?: 1
            val title = post?.text("topic_title")?.ifBlank { "回应动态" } ?: "回应动态"
            val excerpt = Jsoup.parseBodyFragment(post?.text("excerpt").orEmpty()).text()
            UserReplyItem(
                id = "reaction_$id",
                topicId = topicId,
                postNumber = postNumber,
                title = title,
                categoryId = null,
                categoryName = "回应 :$reactionValue:",
                categoryColor = "E11D48",
                createdAt = item.text("created_at").ifBlank { null },
                commentExcerpt = excerpt,
                username = username,
                avatarUrl = null,
            )
        }.distinctBy { it.id }
        val minId = reactionList.mapNotNull { it.number("id") }.minOrNull()
        return items to (if (reactionList.size >= 20) minId else null)
    }

    private fun normalizeNotificationsPath(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) } ?: return null
        val uri = android.net.Uri.parse(trimmed)
        val rawPath = uri.encodedPath?.takeIf { it.isNotBlank() } ?: return null
        val prefixedPath = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
        val jsonPath = if (prefixedPath.endsWith(".json", ignoreCase = true)) {
            prefixedPath
        } else {
            "$prefixedPath.json"
        }
        val queryPairs = uri.encodedQuery
            ?.split('&')
            ?.filter { part ->
                part.isNotBlank() && !part.substringBefore('=').equals("offset", ignoreCase = true)
            }
            .orEmpty()
        return if (queryPairs.isEmpty()) jsonPath else "$jsonPath?${queryPairs.joinToString("&")}"
    }

    /**
     * 按类型取通知。
     *
     * 首屏(cursor == 0 && nextPath == null)对齐 PC 端右上角通知菜单，优先请求 `recent=true&silent=true`：
     * Discourse 后端仅在 `recent=true` 时走 `Notification.prioritized_list`，将未读的高优通知与所有非点赞类未读通知
     * （包括关注的人发帖 801、关注的人回复 802、新增关注 800、徽章 12、回复/提及等）置顶排列，且仅在此时生效 `filter_by_types`；
     * 向下翻页时使用新版 Discourse `load_more_notifications` 游标分页（`before_created_at` + `before_id`，已彻底废弃 `offset`），并用 `seenIds` 去重。
     */
    private suspend fun fetchNotifications(
        cursor: Int,
        nextPath: String?,
        filter: NotificationFilter,
        excludeIds: Set<String> = emptySet(),
        present: Boolean = true,
    ): ProfilePage {
        val typeParam = filter.serverTypes.takeIf { it.isNotBlank() }
            ?.let { "&filter_by_types=${encode(it)}" }.orEmpty()
        val seenIds = excludeIds.toMutableSet()
        val collected = mutableListOf<ProfileEntry>()
        if (cursor == 0 && nextPath.isNullOrBlank()) {
            val recentPage = try {
                objectRequest(
                    "/notifications.json?recent=true&limit=$NOTIFICATION_SCAN_LIMIT&silent=true$typeParam",
                    burst = false,
                    present = present,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: NeedsInteractiveVerification) {
                throw error
            } catch (error: RateLimitException) {
                throw error
            } catch (error: Exception) {
                diagnostics.log("优先通知列表加载回退: ${error.message}")
                null
            }
            if (recentPage != null) {
                val recentNotices = recentPage.objects("notifications")
                collected += recentNotices.map(::toNotificationEntry)
                    .filter { filter.includes(it.notificationType) && seenIds.add(it.id) }
                if (collected.size >= PAGE_TARGET || recentNotices.size < NOTIFICATION_SCAN_LIMIT) {
                    return ProfilePage(
                        entries = collected,
                        hasMore = recentNotices.size >= PAGE_TARGET,
                        nextCursor = 1,
                        nextPath = null,
                    )
                }
            }
        }
        var requestPath: String? = normalizeNotificationsPath(nextPath)
            ?: "/notifications.json?limit=$NOTIFICATION_SCAN_LIMIT$typeParam"
        var nextCursorValue = cursor.coerceAtLeast(1)
        var hasMore = true
        var rounds = 0
        while (hasMore && collected.size < PAGE_TARGET && rounds < MAX_SCAN_ROUNDS && requestPath != null) {
            rounds++
            val currentPath = requestPath
            val page = objectRequest(
                currentPath,
                burst = false,
                present = present,
            )
            val notices = page.objects("notifications")
            val serverNextPath = normalizeNotificationsPath(page.text("load_more_notifications"))
            requestPath = serverNextPath?.takeIf { it != currentPath }
            hasMore = requestPath != null && notices.isNotEmpty()
            nextCursorValue++
            collected += notices.map(::toNotificationEntry)
                .filter { filter.includes(it.notificationType) && seenIds.add(it.id) }
        }
        return ProfilePage(
            entries = collected,
            hasMore = hasMore,
            nextCursor = nextCursorValue,
            nextPath = requestPath,
        )
    }

    private data class BadgeTopicCandidate(
        val topicId: Long,
        val title: String,
        val postNumber: Int?,
        val grantedAtMillis: Long?,
    )

    /**
     * 获赠徽章通知（notification_type == 12）的 Discourse 载荷不包含 topic_id / post_number，
     * 通过 `/user_badges.json?badge_id={id}&username={user}` 反查该用户获得此徽章的记录，
     * 并按通知时间与 `granted_at` 最接近原则定位对应的话题与楼层；若该徽章非帖子型（无 topic_id）则返回 null。
     */
    suspend fun resolveBadgeNotificationTopic(
        badgeId: Long,
        username: String,
        notificationCreatedAt: String? = null,
        present: Boolean = true,
    ): BadgeNotificationTarget? = withContext(Dispatchers.IO) {
        val cleanUser = username.trim()
        if (badgeId <= 0L || cleanUser.isBlank()) return@withContext null

        val targetMillis = parseIsoEpochMillis(notificationCreatedAt)
        val topicsById = mutableMapOf<Long, String>()
        val candidates = mutableListOf<BadgeTopicCandidate>()

        suspend fun fetchPage(offset: Int): Pair<Int, Long?> {
            val offsetPart = if (offset > 0) "&offset=$offset" else ""
            val root = objectRequest(
                "/user_badges.json?badge_id=$badgeId&username=${encode(cleanUser)}$offsetPart",
                burst = false,
                present = present,
                retryAllowed = true,
            )
            root.objects("topics").forEach { topicObj ->
                val tid = topicObj.number("id") ?: return@forEach
                val rawTitle = topicObj.text("fancy_title").ifBlank { topicObj.text("title") }
                if (rawTitle.isNotBlank()) {
                    topicsById[tid] = Jsoup.parseBodyFragment(rawTitle).text().trim()
                }
            }
            val badgeInfo = root["user_badge_info"] as? JsonObject
            val userBadges = badgeInfo?.objects("user_badges")?.takeIf { it.isNotEmpty() }
                ?: root.objects("user_badges")
            var oldestMillis: Long? = null
            userBadges.forEach { ub ->
                val grantedMillis = parseIsoEpochMillis(
                    ub.text("granted_at").ifBlank { ub.text("created_at") },
                )
                if (grantedMillis != null && (oldestMillis == null || grantedMillis < oldestMillis!!)) {
                    oldestMillis = grantedMillis
                }
                val topicId = ub.number("topic_id")
                    ?: (ub["topic"] as? JsonObject)?.number("id")
                    ?: return@forEach
                val postNumber = ub.number("post_number")?.toInt()
                    ?: ub.text("post_number").toIntOrNull()?.takeIf { it > 0 }
                val fallbackTitle = Jsoup.parseBodyFragment(ub.text("topic_title")).text().trim()
                candidates += BadgeTopicCandidate(
                    topicId = topicId,
                    title = topicsById[topicId].orEmpty().ifBlank { fallbackTitle },
                    postNumber = postNumber,
                    grantedAtMillis = grantedMillis,
                )
            }
            return userBadges.size to oldestMillis
        }

        val (firstCount, firstOldestMillis) = fetchPage(0)
        // 若单徽章获奖超单页上限(96)且目标通知早于首页最旧记录，最多补翻 1 页避免高频请求
        if (targetMillis != null && firstCount >= 96 && firstOldestMillis != null && targetMillis < firstOldestMillis) {
            fetchPage(firstCount)
        }

        if (candidates.isEmpty()) return@withContext null
        val chosen = if (targetMillis != null) {
            candidates
                .filter { it.grantedAtMillis != null }
                .minByOrNull { kotlin.math.abs(it.grantedAtMillis!! - targetMillis) }
                ?: candidates.first()
        } else {
            candidates.first()
        }
        BadgeNotificationTarget(
            topicId = chosen.topicId,
            title = chosen.title,
            postNumber = chosen.postNumber,
        )
    }

    private fun parseIsoEpochMillis(raw: String?): Long? {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return null
        return runCatching { Instant.parse(text).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .getOrNull()
    }

    private fun toNotificationEntry(notice: JsonObject): ProfileEntry {
        val data = notice["data"] as? JsonObject ?: JsonObject(emptyMap())
        val rawType = notice.text("notification_type").toIntOrNull() ?: 0
        val message = data.text("message")
        val resolvedType = when {
            rawType == 14 && message.contains("assigned", ignoreCase = true) -> 34
            else -> rawType
        }
        val resolvedPostNumber = notice.text("post_number").toIntOrNull()?.takeIf { it > 0 }
            ?: data.text("original_post_number").toIntOrNull()?.takeIf { it > 0 }
            ?: data.text("post_number").toIntOrNull()?.takeIf { it > 0 }
        val badgeName = data.text("badge_name")
        val topicTitle = notice.text("fancy_title").ifBlank { data.text("fancy_title") }.ifBlank { data.text("topic_title") }
        val rawTitle = when {
            resolvedType == 12 && badgeName.isNotBlank() -> "获得了 '$badgeName'"
            resolvedType == 800 && topicTitle.isBlank() -> "已开始关注您。"
            else -> topicTitle
        }
        val baseActor = data.text("display_username")
            .ifBlank { data.text("original_username") }
            .ifBlank { data.text("username") }
            .ifBlank { notice.text("acting_user_name") }
            .ifBlank { null }
        val count = data.text("count").toIntOrNull() ?: 0
        val resolvedActor = if (baseActor != null && count > 1) {
            "$baseActor 和其他 ${count - 1} 人"
        } else {
            baseActor
        }
        val label = notificationLabel(resolvedType.toString())
        return ProfileEntry(
            id = notice.text("id"),
            title = Jsoup.parseBodyFragment(rawTitle).text().ifBlank { label },
            subtitle = listOf(label, resolvedActor.orEmpty(), notice.text("created_at").take(10))
                .filter { it.isNotBlank() }
                .joinToString(" · "),
            topicId = notice.number("topic_id") ?: data.number("topic_id"),
            unread = notice.text("read") == "false",
            notificationType = resolvedType,
            avatarUrl = avatarUrlOf(
                notice.text("acting_user_avatar_template").ifBlank { data.text("avatar_template") },
                notice.text("acting_user_animated_avatar").ifBlank { data.text("animated_avatar") }.ifBlank { null },
                size = 64,
            ),
            actor = resolvedActor,
            postNumber = resolvedPostNumber,
            actorUsername = baseActor,
            createdAt = notice.text("created_at").takeIf { it.isNotBlank() },
            badgeId = data.number("badge_id"),
            badgeSlug = data.text("badge_slug").takeIf { it.isNotBlank() },
            badgeName = badgeName.takeIf { it.isNotBlank() },
            badgeUsername = data.text("username").ifBlank { baseActor },
        )
    }

    private suspend fun objectRequest(
        path: String,
        burst: Boolean = false,
        present: Boolean = true,
        retryAllowed: Boolean = true,
    ): JsonObject =
        json.parseToJsonElement(request(path, burst = burst, present = present, retryAllowed = retryAllowed)).jsonObject
    private fun JsonObject.text(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.number(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
    private fun JsonObject.objects(key: String): List<JsonObject> = (get(key) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.arrayObjects(key: String): List<JsonObject> =
        (get(key) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun activityLabel(type: String): String = when (type) {
        "1" -> "点赞"; "2" -> "收到赞"; "4" -> "发表话题"; "5" -> "回复"; "6" -> "收到回复"
        "7" -> "被提及"; "9" -> "引用"; "11", "12" -> "消息"; else -> "活动"
    }

    private fun notificationLabel(type: String): String = when (type) {
        "1", "15" -> "提及"; "2" -> "回复"; "3" -> "引用"; "4" -> "编辑"; "5", "19" -> "收到赞"
        "6", "7", "16" -> "私信"; "8" -> "接受邀请"; "9", "17" -> "发布话题"; "10" -> "移动话题"
        "11", "38" -> "链接"; "12" -> "获赠徽章"; "13" -> "话题邀请"; "14" -> "解决方案"
        "25" -> "表情回应"; "27" -> "活动提醒"; "28" -> "活动邀请"; "29", "32" -> "聊天提及"
        "30" -> "聊天消息"; "31" -> "聊天邀请"; "33" -> "聊天引用"; "34" -> "指派"; "43" -> "简评"
        "800" -> "关注"; "801" -> "关注的人发布话题"; "802" -> "关注的人回复"; else -> "社区通知"
    }

    @Volatile
    private var categoryPermissionsSyncedGeneration = -1L

    @Volatile
    private var lastCategoriesRefreshAt = 0L

    fun hasSyncedCategoryPermissions(): Boolean {
        val currentGen = sessionStore?.sessionGeneration ?: 0L
        return categoryPermissionsSyncedGeneration == currentGen
    }

    /**
     * 对齐 FluxDO（`getCategories()` 从 `/site.json` 获取分类列表）：
     * Discourse 的 `/site.json` 会通过 `Category.topic_create_allowed(guardian)` 计算每个分类及子分类的真实发帖权限
     * （可发帖分类下发 `permission <= 1`，只读/高信任等级/公告分类为 `null` 或 `> 1`），并包含完整的标签约束字段。
     * 将 `/site.json` 的分类权限与标签规则合并到分类树中，确保创建/编辑话题时的可选分类与服务端权限严格一致。
     */
    private suspend fun mergeSiteCategoryMetadata(categories: List<Category>, present: Boolean = true): List<Category> {
        val currentGen = sessionStore?.sessionGeneration ?: 0L
        val siteById = try {
            val site = objectRequest("/site.json", present = present)
            site.objects("categories")
                .map { json.decodeFromJsonElement(Category.serializer(), it) }
                .associateBy { it.id }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            emptyMap()
        }
        if (siteById.isEmpty()) return categories
        categoryPermissionsSyncedGeneration = currentGen
        lastCategoriesRefreshAt = SystemClock.elapsedRealtime()
        fun mergeOne(category: Category): Category {
            val siteCat = siteById[category.id]
            val mergedSubs = category.subcategoryList.map { sub ->
                mergeOne(if (sub.parentCategoryId == null) sub.copy(parentCategoryId = category.id) else sub)
            }
            return if (siteCat != null) {
                category.copy(
                    permission = siteCat.permission,
                    parentCategoryId = category.parentCategoryId ?: siteCat.parentCategoryId,
                    allowedTags = siteCat.allowedTags.ifEmpty { category.allowedTags },
                    minimumRequiredTags = siteCat.minimumRequiredTags,
                    requiredTagGroups = siteCat.requiredTagGroups.ifEmpty { category.requiredTagGroups },
                    allowedTagGroups = siteCat.allowedTagGroups.ifEmpty { category.allowedTagGroups },
                    allowGlobalTags = siteCat.allowGlobalTags,
                    readRestricted = siteCat.readRestricted,
                    subcategoryList = mergedSubs,
                )
            } else {
                category.copy(
                    permission = null,
                    subcategoryList = mergedSubs,
                )
            }
        }
        return categories.map(::mergeOne)
    }

    /** 冷启动从本地持久化 JSON 预热分类缓存（0ms 内存就绪，避免首屏阻塞等待网络）。 */
    fun seedCategoriesFromJson(rawJson: String) {
        if (rawJson.isBlank()) return
        runCatching {
            val list = json.decodeFromString<CategoryListResponse>(rawJson).categoryList.categories
            if (list.isNotEmpty()) {
                categoryListCache = list
                categoryCache = flattenCategories(list).associateBy { it.id }
            }
        }
    }

    fun cachedCategoryList(): List<Category>? = categoryListCache

    fun cachedCategoryMap(): Map<Int, Category> = categoryCache.orEmpty()

    fun encodeCachedCategoriesJson(): String? = categoryListCache?.takeIf { it.isNotEmpty() }?.let { list ->
        runCatching { json.encodeToString(CategoryListResponse(CategoryListPayload(list))) }.getOrNull()
    }

    /** 拉取轻量 /categories.json 时保留内存里已从 /site.json 或首页预加载同步过的发帖权限与标签规则。 */
    private fun preserveKnownCategoryPermissions(categories: List<Category>): List<Category> {
        val known = categoryCache ?: return categories
        fun mergeKnown(category: Category): Category {
            val prev = known[category.id]
            val mergedSubs = category.subcategoryList.map { sub ->
                mergeKnown(if (sub.parentCategoryId == null) sub.copy(parentCategoryId = category.id) else sub)
            }
            return if (prev != null) {
                category.copy(
                    permission = prev.permission ?: category.permission,
                    parentCategoryId = category.parentCategoryId ?: prev.parentCategoryId,
                    allowedTags = category.allowedTags.ifEmpty { prev.allowedTags },
                    minimumRequiredTags = maxOf(category.minimumRequiredTags, prev.minimumRequiredTags),
                    requiredTagGroups = category.requiredTagGroups.ifEmpty { prev.requiredTagGroups },
                    allowedTagGroups = category.allowedTagGroups.ifEmpty { prev.allowedTagGroups },
                    allowGlobalTags = category.allowGlobalTags || prev.allowGlobalTags,
                    subcategoryList = mergedSubs,
                )
            } else {
                category.copy(subcategoryList = mergedSubs)
            }
        }
        return categories.map(::mergeKnown)
    }

    /**
     * 向服务端探测最新分类树（Stale-While-Revalidate，仅拉轻量 /categories.json，不捆绑 /site.json）。
     * 发帖权限 / 标签规则由点开发帖或编辑页时通过 [ensureCategoryPermissionsFromSite] 按需拉取。
     */
    suspend fun refreshCategoriesFromServer(present: Boolean = true): Pair<List<Category>, String>? = categoryGate.withLock {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (categoryListCache != null &&
            lastCategoriesRefreshAt > 0L && nowElapsed - lastCategoriesRefreshAt < 5 * 60_000L
        ) {
            return@withLock null
        }
        val raw = request("/categories.json?include_subcategories=true", present = present)
        val decoded = json.decodeFromString<CategoryListResponse>(raw).categoryList.categories
        val freshList = preserveKnownCategoryPermissions(decoded)
        lastCategoriesRefreshAt = SystemClock.elapsedRealtime()
        val freshMap = flattenCategories(freshList).associateBy { it.id }
        val changed = categoryListCache != freshList || categoryCache != freshMap
        categoryListCache = freshList
        categoryCache = freshMap
        if (changed) {
            val mergedRaw = runCatching {
                json.encodeToString(CategoryListResponse(CategoryListPayload(freshList)))
            }.getOrDefault(raw)
            freshList to mergedRaw
        } else null
    }

    /** 若当前分类缓存尚未合并 `/site.json` 权限，则拉取并合并一次，返回更新后的分类树与序列化 JSON。 */
    suspend fun ensureCategoryPermissionsFromSite(): Pair<List<Category>, String>? = categoryGate.withLock {
        val current = categoryListCache ?: return@withLock null
        if (hasSyncedCategoryPermissions()) return@withLock null
        val merged = mergeSiteCategoryMetadata(current)
        if (!hasSyncedCategoryPermissions()) return@withLock null
        val freshMap = flattenCategories(merged).associateBy { it.id }
        val changed = categoryListCache != merged || categoryCache != freshMap
        categoryListCache = merged
        categoryCache = freshMap
        if (changed) {
            val mergedRaw = runCatching {
                json.encodeToString(CategoryListResponse(CategoryListPayload(merged)))
            }.getOrNull()
            merged to mergedRaw.orEmpty()
        } else null
    }

    suspend fun fetchCategories(): List<Category> = categoryGate.withLock {
        categoryListCache ?: run {
            val raw = request("/categories.json?include_subcategories=true")
            val decoded = json.decodeFromString<CategoryListResponse>(raw).categoryList.categories
            preserveKnownCategoryPermissions(decoded).also { freshList ->
                lastCategoriesRefreshAt = SystemClock.elapsedRealtime()
                categoryListCache = freshList
                categoryCache = flattenCategories(freshList).associateBy { it.id }
            }
        }
    }

    fun cachedTagList(): List<DiscourseTag>? = tagListCache

    fun seedTagsFromJson(rawJson: String) {
        try {
            val list = json.decodeFromString<DiscourseTagsResponse>(rawJson).allTagsSorted()
            if (list.isNotEmpty()) {
                tagListCache = list
            }
        } catch (error: Exception) {
            diagnostics.log("预填标签缓存失败: ${error.message}")
        }
    }

    suspend fun fetchTags(): List<DiscourseTag> = tagGate.withLock {
        tagListCache ?: json.decodeFromString<DiscourseTagsResponse>(
            request("/tags.json"),
        ).allTagsSorted().also { tagListCache = it }
    }

    suspend fun refreshTagsFromServer(present: Boolean = true): Pair<List<DiscourseTag>, String>? = tagGate.withLock {
        val raw = request("/tags.json", present = present)
        val freshList = json.decodeFromString<DiscourseTagsResponse>(raw).allTagsSorted()
        val changed = tagListCache != freshList
        tagListCache = freshList
        if (changed) freshList to raw else null
    }

    suspend fun fetchTagTopics(
        tag: String,
        page: Int,
        present: Boolean = true,
        order: String? = null,
        ascending: Boolean? = null,
    ): TopicPage {
        val params = mutableListOf<String>()
        if (page > 0) {
            params.add("page=$page")
        }
        if (!order.isNullOrBlank()) {
            params.add("order=$order")
            if (ascending != null) {
                params.add("ascending=$ascending")
            }
        }
        val querySuffix = if (params.isNotEmpty()) "?${params.joinToString("&")}" else ""
        val encodedTag = encode(tag).replace("+", "%20")
        val raw = try {
            request(
                "/tag/$encodedTag/l/latest.json$querySuffix",
                burst = page == 0,
                present = present,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: NeedsInteractiveVerification) {
            throw error
        } catch (_: Exception) {
            val fallbackQuery = if (params.isEmpty()) "?page=$page" else "?page=$page&${params.filterNot { it.startsWith("page=") }.joinToString("&")}".trimEnd('&')
            request(
                "/tag/$encodedTag.json$fallbackQuery",
                burst = page == 0,
                present = present,
            )
        }
        return withContext(Dispatchers.Default) {
            toPage(
                json.decodeFromString<TopicListResponse>(raw),
                awaitCategories = false,
            )
        }
    }

    /** 返回当前登录用户名;未登录(Discourse 返回 404)时为 null。这才是"登录态是否有效"的真实判断。 */
    suspend fun fetchCurrentUser(): String? {
        val user = fetchCurrentUserDetails()
        user?.id?.takeIf { it > 0L }?.let { sessionStore?.saveCurrentUserId(it) }
        return user?.username
    }

    suspend fun fetchCurrentUserDetails(present: Boolean = true): DiscourseUser? {
        val generation = sessionStore?.sessionGeneration
        val body = try {
            request("/session/current.json", present = present)
        } catch (error: HttpStatusException) {
            if (error.status == 404) return null
            throw error
        }
        val user = json.parseToJsonElement(body).jsonObject["current_user"]?.jsonObject ?: return null
        val id = user["id"]?.jsonPrimitive?.longOrNull ?: 0L
        val username = user["username"]?.jsonPrimitive?.contentOrNull ?: return null
        if (id <= 0L || username.isBlank()) throw IllegalStateException("会话响应格式不正确")
        val gamificationScore = user["gamification_score"]?.jsonPrimitive?.intOrNull?.also { score ->
            saveCachedGamificationScore(username, score)
        }
        if (generation != sessionStore?.sessionGeneration) throw CancellationException("会话已切换")
        if (generation != null) withContext(Dispatchers.Main) { sessionStore?.normalizeVerifiedAuthCookies(generation) }
        val customFields = user["custom_fields"] as? JsonObject
        val seeSignatures = parseBooleanField(user["see_signatures"])
            ?: parseBooleanField(customFields?.get("see_signatures"))
        if (seeSignatures != null) {
            sessionStore?.setSeeSignaturesEnabled(id, seeSignatures)
            onUserSeeSignaturesSynced?.invoke(id, seeSignatures)
        }
        val animatedFromSession = user["animated_avatar"]?.jsonPrimitive?.contentOrNull?.takeIf(::isAnimatedAvatarPath)
        val animated = animatedFromSession ?: AvatarCache.get(username)?.takeIf(::isAnimatedAvatarPath)
        if (!animated.isNullOrBlank()) {
            AvatarCache.record(username, animated)
        } else {
            AvatarCache.recordNonAnimated(username)
        }
        val trustLevel = user["trust_level"]?.jsonPrimitive?.intOrNull
        notifyUserTrustLevel(username, trustLevel, id)
        return DiscourseUser(
            id = id,
            username = username,
            name = user["name"]?.jsonPrimitive?.contentOrNull,
            avatarTemplate = user["avatar_template"]?.jsonPrimitive?.contentOrNull,
            animatedAvatar = animated,
            trustLevel = trustLevel,
            seeSignatures = seeSignatures,
            gamificationScore = gamificationScore,
        )
    }

    private fun parseBooleanField(element: JsonElement?): Boolean? {
        val primitive = element as? JsonPrimitive ?: return null
        primitive.booleanOrNull?.let { return it }
        return when (primitive.contentOrNull?.trim()?.lowercase()) {
            "true", "t", "1", "yes" -> true
            "false", "f", "0", "no" -> false
            else -> null
        }
    }

    private suspend fun humanGap(minMs: Long, maxMs: Long) {
        val duration = if (maxMs <= minMs) minMs else Random.nextLong(minMs, maxMs + 1L)
        if (duration > 0L) delay(duration)
    }

    suspend fun fetchTrustReport(
        present: Boolean = false,
        allowAuthorization: Boolean = false,
        expectSso: Boolean = false,
    ): TrustReport? {
        val userId = sessionStore?.currentUserId()
        val generation = sessionStore?.sessionGeneration
        val checkSession = { checkSiteSession(userId, generation) }
        checkSession()
        val hadConnectCookie = SessionStore.hasSubsiteAuthCookie("connect.linux.do")
        if (!allowAuthorization && !hadConnectCookie) {
            throw org.linuxdo.android.net.SiteAuthorizationRequiredException()
        }
        suspend fun runConnectSsoFlow(): String {
            diagnostics.log("开始 Connect SSO 授权握手...")
            return globalSubsiteOAuthMutex.withLock {
                awaitSubsiteOAuthTurn(Config.HOST, "Connect SSO", checkSession)
                subsiteAuthInProgress.incrementAndGet()
                var started = false
                try {
                    checkSession()
                    if (isRateLimitCoolingDown()) throw RateLimitException(rateLimitRemainingMs())
                    awaitZoneApiBudget(present = true, isSubsite = false)
                    started = true
                    request(
                        "https://connect.linux.do/",
                        present = true,
                        retryAllowed = false,
                        beforeDispatch = checkSession,
                        followRedirects = true,
                    )
                } finally {
                    subsiteAuthInProgress.decrementAndGet()
                    if (started) enterPostOAuthQuietWindow("Connect SSO")
                }
            }
        }
        var html = if (allowAuthorization && (!hadConnectCookie || expectSso)) {
            runConnectSsoFlow()
        } else {
            awaitZoneApiBudget(present = present)
            try {
                request(
                    "https://connect.linux.do/",
                    present = present,
                    beforeDispatch = checkSession,
                    followRedirects = false,
                )
            } catch (required: org.linuxdo.android.net.SiteAuthorizationRequiredException) {
                if (!allowAuthorization) throw required
                runConnectSsoFlow()
            }
        }
        checkSession()

        // 检查是否触发 Discourse Connect SSO 回调跳转
        if (html.contains("redirect_url") && html.contains("sso_callback")) {
            if (!allowAuthorization) throw org.linuxdo.android.net.SiteAuthorizationRequiredException()
            val redirectUrl = runCatching {
                json.parseToJsonElement(html).jsonObject["redirect_url"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            if (!redirectUrl.isNullOrBlank()) {
                val redirect = "https://connect.linux.do/".toHttpUrl().resolve(redirectUrl)
                require(redirect != null && isTrustedOAuthUrl(redirect, "connect.linux.do")) { "Connect SSO 跳转地址不受信任" }
                diagnostics.log("用户触发 Connect SSO 授权，开始握手")
                html = globalSubsiteOAuthMutex.withLock {
                    awaitSubsiteOAuthTurn(Config.HOST, "Connect SSO", checkSession)
                    var ssoHandshakeStarted = false
                    subsiteAuthInProgress.incrementAndGet()
                    try {
                        humanGap(1_100L, 1_700L)
                        checkSession()
                        if (isRateLimitCoolingDown()) throw RateLimitException(rateLimitRemainingMs())
                        awaitZoneApiBudget(present = true, isSubsite = false)
                        ssoHandshakeStarted = true
                        val ssoResp = request(redirect.toString(), present = present, retryAllowed = false, beforeDispatch = checkSession)
                        enterSubsiteAuthCriticalPhase()
                        checkSession()
                        if (ssoResp.isNotBlank() && ssoResp.contains("tl3-ring")) ssoResp
                        else {
                            awaitZoneApiBudget(present = present, isSubsite = true)
                            request("https://connect.linux.do/", present = present, beforeDispatch = checkSession)
                        }
                    } finally {
                        subsiteAuthInProgress.decrementAndGet()
                        if (ssoHandshakeStarted) enterPostOAuthQuietWindow("Connect SSO")
                    }
                }
            }
        }
        checkSession()
        val report = TrustReport.fromHtml(html)
        if (report == null) {
            diagnostics.log("Connect 页面解析失败, HTML 长度=${html.length}")
        }
        return report
    }

    /**
     * 获取主站用户的实时 gamification_score（用于计算今日凌晨结算后新增长的待结 LDC）。
     * 优先走轻量的 /u/{username}/card.json 接口并写入缓存。
     */
    suspend fun fetchGamificationScore(
        username: String,
        present: Boolean = false,
        fallbackToCache: Boolean = true,
    ): Int? {
        val cleanUser = username.trim().removePrefix("@")
        if (cleanUser.isBlank()) return null
        if (isRateLimitCoolingDown()) return if (fallbackToCache) getCachedGamificationScore(cleanUser) else null
        val fetchFromCard = try {
            val root = objectRequest("/u/${encode(cleanUser)}/card.json", burst = false, present = present, retryAllowed = false)
            val user = root["user"] as? JsonObject ?: root
            notifyUserTrustLevelFromJson(user, fallbackUsername = cleanUser)
            (user["gamification_score"] as? JsonPrimitive)?.intOrNull
        } catch (error: CancellationException) {
            throw error
        } catch (error: RateLimitException) {
            return if (fallbackToCache) getCachedGamificationScore(cleanUser) else null
        } catch (error: NeedsInteractiveVerification) {
            return if (fallbackToCache) getCachedGamificationScore(cleanUser) else null
        } catch (_: Exception) {
            null
        }
        val score = fetchFromCard ?: run {
            if (isRateLimitCoolingDown()) return if (fallbackToCache) getCachedGamificationScore(cleanUser) else null
            try {
                val root = objectRequest("/u/${encode(cleanUser)}.json", burst = false, present = present, retryAllowed = false)
                val user = root["user"] as? JsonObject ?: root
                notifyUserTrustLevelFromJson(user, fallbackUsername = cleanUser)
                (user["gamification_score"] as? JsonPrimitive)?.intOrNull
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
        if (score != null) {
            saveCachedGamificationScore(cleanUser, score)
            return score
        }
        return if (fallbackToCache) getCachedGamificationScore(cleanUser) else null
    }

    /**
     * 获取主站社区分数排行榜（Discourse Gamification 挂载在 `/leaderboard`，无 `/leaderboard.json` 路由）。
     * 未知榜单 ID 时请求 `/leaderboard`（配合 `Accept: application/json` + `X-Requested-With: XMLHttpRequest`），
     * 已知 ID 时请求 `/leaderboard/{id}.json`；严格按需前台调用，走主站现有 DoH / Cookie / 429 冷却保护链路。
     */
    suspend fun fetchLeaderboard(
        period: LeaderboardPeriod? = null,
        page: Int = 0,
        leaderboardId: Long? = null,
        present: Boolean = true,
    ): LeaderboardPageResult {
        val safePage = page.coerceAtLeast(0)
        val queryParts = buildList {
            if (period != null) add("period=${encode(period.apiValue)}")
            if (safePage > 0) add("page=$safePage")
        }
        val querySuffix = if (queryParts.isEmpty()) "" else "?${queryParts.joinToString("&")}"
        val root = if (leaderboardId != null && leaderboardId > 0L) {
            objectRequest(
                "/leaderboard/$leaderboardId.json$querySuffix",
                burst = false,
                present = present,
                retryAllowed = true,
            )
        } else {
            try {
                objectRequest(
                    "/leaderboard$querySuffix",
                    burst = false,
                    present = present,
                    retryAllowed = true,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val shouldFallbackToDefaultId = (error is HttpStatusException && error.status == 404) ||
                    error is kotlinx.serialization.SerializationException ||
                    error is IllegalArgumentException
                if (!shouldFallbackToDefaultId) throw error
                objectRequest(
                    "/leaderboard/1.json$querySuffix",
                    burst = false,
                    present = present,
                    retryAllowed = true,
                )
            }
        }

        val boardObj = root["leaderboard"] as? JsonObject ?: root
        val resolvedId = boardObj.number("id") ?: leaderboardId ?: 1L
        val resolvedName = boardObj.text("name").trim().ifBlank { "社区分数排行榜" }
        val periodFilterDisabled = (boardObj["period_filter_disabled"] as? JsonPrimitive)?.booleanOrNull ?: false
        val updatedAt = boardObj.text("updated_at").trim().takeIf { it.isNotEmpty() }
        val resolvedPeriod = period ?: LeaderboardPeriod.fromServer(
            (boardObj["default_period"] as? JsonPrimitive)?.contentOrNull,
        )
        val reason = root.text("reason").trim().takeIf { it.isNotEmpty() }

        fun parseUserEntry(obj: JsonObject, fallbackPosition: Int): LeaderboardEntry? {
            val username = obj.text("username").trim()
            if (username.isEmpty()) return null
            val id = (obj["id"] as? JsonPrimitive)?.longOrNull ?: 0L
            val name = obj.text("name").trim()
            val avatarTemplate = obj.text("avatar_template").trim().takeIf { it.isNotEmpty() }
            val avatarUrl = avatarUrlOf(avatarTemplate, 96, username)
            val totalScore = (obj["total_score"] as? JsonPrimitive)?.intOrNull
                ?: (obj["gamification_score"] as? JsonPrimitive)?.intOrNull
                ?: 0
            val position = (obj["position"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
                ?: fallbackPosition
            return LeaderboardEntry(
                id = id,
                username = username,
                name = name,
                avatarUrl = avatarUrl,
                totalScore = totalScore,
                position = position,
            )
        }

        val personalObj = root["personal"] as? JsonObject
        val personalUserObj = personalObj?.get("user") as? JsonObject
        val personalPos = (personalObj?.get("position") as? JsonPrimitive)?.intOrNull
            ?: (personalUserObj?.get("position") as? JsonPrimitive)?.intOrNull
            ?: 0
        val personal = personalUserObj?.let { userObj ->
            parseUserEntry(userObj, fallbackPosition = personalPos)
        }

        val pageSize = 100
        val rawUsers = root.objects("users")
        val users = rawUsers.mapIndexedNotNull { index, userObj ->
            parseUserEntry(userObj, fallbackPosition = safePage * pageSize + index + 1)
        }
        return LeaderboardPageResult(
            leaderboardId = resolvedId,
            leaderboardName = resolvedName,
            period = resolvedPeriod,
            periodFilterDisabled = periodFilterDisabled,
            updatedAt = updatedAt,
            personal = personal,
            users = users,
            page = safePage,
            hasMore = rawUsers.size >= pageSize,
            pendingNotice = reason,
        )
    }

    /**
     * 获取 LINUX DO Credit 今日已结算入账金额（来自 GET https://credit.linux.do/api/v1/dashboard/stats/daily?days=7）。
     * 按 Asia/Shanghai 当日日期精确匹配，避免 UTC 跨天把昨日记录误当今日；当接口返回成功但无当日流水时明确视为 0。
     */
    suspend fun fetchLdcTodayIncome(username: String, throwOnUnauthorized: Boolean = false, present: Boolean = false): String? {
        val cleanUser = username.trim().removePrefix("@")
        val today = currentCreditDateStr()
        val fetchedIncome = try {
            val raw = request("https://credit.linux.do/api/v1/dashboard/stats/daily?days=7",
                present = present, retryAllowed = false, followRedirects = false)
            val root = json.parseToJsonElement(raw).jsonObject
            val dataArr = root["data"] as? JsonArray
            if (dataArr != null) {
                var sum = java.math.BigDecimal.ZERO
                var hasMatchedIncome = false
                for (el in dataArr) {
                    val obj = el as? JsonObject ?: continue
                    val dateRaw = (obj["date"] as? JsonPrimitive)?.contentOrNull
                    if (normalizeCreditStatsDate(dateRaw, today) != today) continue
                    val incomeStr = (obj["income"] as? JsonPrimitive)?.contentOrNull?.trim()
                        ?.takeIf { it.isNotEmpty() } ?: continue
                    val bd = runCatching { java.math.BigDecimal(incomeStr) }.getOrNull() ?: continue
                    sum = sum.add(bd)
                    hasMatchedIncome = true
                }
                if (hasMatchedIncome) {
                    if (sum.compareTo(java.math.BigDecimal.ZERO) == 0) "0" else sum.stripTrailingZeros().toPlainString()
                } else {
                    "0"
                }
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpStatusException) {
            if (throwOnUnauthorized && e.status == 401) throw e
            null
        } catch (e: org.linuxdo.android.net.SiteAuthorizationRequiredException) {
            if (throwOnUnauthorized) throw e
            null
        } catch (_: Exception) {
            null
        }
        if (fetchedIncome != null) {
            saveCachedLdcTodayIncome(cleanUser, fetchedIncome, today)
            return fetchedIncome
        }
        return getCachedLdcTodayIncome(cleanUser)
    }

    /**
     * 获取 LINUX DO Credit 用户积分信息。
     * GET https://credit.linux.do/api/v1/oauth/user-info
     */
    suspend fun fetchLdcUserInfo(
        includeRemoteGamification: Boolean = false,
        present: Boolean = false,
        skipTodayIncomeFetch: Boolean = false,
    ): LdcUserInfo {
        val raw = request("https://credit.linux.do/api/v1/oauth/user-info", present = present, followRedirects = false)
        val root = json.parseToJsonElement(raw).jsonObject
        val dataElem = root["data"] as? JsonObject ?: throw IllegalStateException("LDC 响应缺少 data 字段")
        fun readStr(key: String): String = (dataElem[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
        fun readInt(key: String): Int = (dataElem[key] as? JsonPrimitive)?.intOrNull ?: (readStr(key).toIntOrNull() ?: 0)
        fun readLong(key: String): Long = (dataElem[key] as? JsonPrimitive)?.longOrNull ?: (readStr(key).toLongOrNull() ?: 0L)
        fun readBool(key: String): Boolean = (dataElem[key] as? JsonPrimitive)?.booleanOrNull ?: (readStr(key).toBooleanStrictOrNull() ?: false)
        val ldcUsername = readStr("username")
        val today = currentCreditDateStr()
        val fetchedAt = System.currentTimeMillis()
        val todayIncome = if (skipTodayIncomeFetch) {
            getCachedLdcTodayIncome(ldcUsername)
        } else {
            humanGap(500L, 900L)
            fetchLdcTodayIncome(ldcUsername, present = present)
        }
        val cachedScoreEntry = getCachedGamificationScoreEntry(ldcUsername)
        val remoteScore = if (includeRemoteGamification) {
            fetchGamificationScore(ldcUsername, present = present, fallbackToCache = false)
        } else {
            null
        }
        val effectiveScore = remoteScore ?: cachedScoreEntry?.first
        val effectiveScoreTime = if (remoteScore != null) System.currentTimeMillis() else (cachedScoreEntry?.second ?: 0L)
        return LdcUserInfo(
            id = readLong("id"),
            username = ldcUsername,
            nickname = readStr("nickname"),
            trustLevel = readInt("trust_level"),
            avatarUrl = readStr("avatar_url"),
            totalReceive = readStr("total_receive").ifBlank { "0" },
            totalPayment = readStr("total_payment").ifBlank { "0" },
            totalTransfer = readStr("total_transfer").ifBlank { "0" },
            totalCommunity = readStr("total_community").ifBlank { "0" },
            communityBalance = readStr("community_balance").ifBlank { "0" },
            availableBalance = readStr("available_balance").ifBlank { "0" },
            payScore = readInt("pay_score"),
            isPayKey = readBool("is_pay_key"),
            isAdmin = readBool("is_admin"),
            remainQuota = readStr("remain_quota").ifBlank { "0" },
            payLevel = readInt("pay_level"),
            dailyLimit = readInt("daily_limit"),
            gamificationScore = effectiveScore,
            gamificationScoreUpdatedAt = effectiveScoreTime,
            todayIncome = todayIncome,
            todayIncomeDate = if (todayIncome != null) today else null,
            userInfoFetchedAt = fetchedAt,
        )
    }

    /**
     * 获取 CDK 社区分(score,-100~100,由 CDK 服务端按徽章结算)。
     * GET https://cdk.linux.do/api/v1/oauth/user-info,依赖 CDK 自己的会话 Cookie,
     * 未授权时返回 401,由调用方走 [authorizeCdk] 后重试。
     */
    suspend fun fetchCdkScore(present: Boolean = false): Int {
        val raw = request("https://cdk.linux.do/api/v1/oauth/user-info", present = present, followRedirects = false)
        val root = json.parseToJsonElement(raw).jsonObject
        val data = root["data"] as? JsonObject ?: throw IllegalStateException("CDK 响应缺少 data 字段")
        val primitive = data["score"] as? JsonPrimitive ?: throw IllegalStateException("CDK 响应缺少 score 字段")
        return primitive.intOrNull ?: primitive.contentOrNull?.toIntOrNull()
            ?: throw IllegalStateException("CDK score 格式不正确")
    }

    /**
     * 在正式发往 *.linux.do 业务请求前校验全局区域级低频预算：
     * 接近 10s/30s 安全阈值时异步排队等待窗口滑出（UI 正常加载不报错），后台自动请求超阈时直接退让。
     */
    private suspend fun awaitZoneApiBudget(present: Boolean, isSubsite: Boolean = true) {
        while (true) {
            currentCoroutineContext().ensureActive()
            val waitMs = org.linuxdo.android.net.ZoneRequestLedger.nextZoneApiWaitMs(
                present = present,
                postOAuthActive = postOAuthQuietRemainingMs() > 0L,
                isSubsite = isSubsite,
            )
            if (waitMs <= 0L) return
            if (!present && waitMs > 5_000L) throw RateLimitException(waitMs)
            delay(minOf(waitMs, 1_000L))
        }
    }

    /**
     * LINUX DO Credit 应用内静默/快速 OAuth 授权流程。
     * 1. GET https://credit.linux.do/api/v1/oauth/login -> 获取 authUrl
     * 2. GET authUrl (不自动重定向) -> 若 302 直接提取 code/state; 若 200 解析 HTML 的 a[href*="/oauth2/approve/"] 并 GET 之
     * 3. 提取 302 重定向 Location 中的 code 与 state
     * 4. POST https://credit.linux.do/api/v1/oauth/callback (携带 code, state 及 X-Requested-With: XMLHttpRequest)
     */
    private data class LdcOAuthResponse(
        val status: Int,
        val location: String?,
        val body: String,
    )

    /**
     * OAuth 请求接入进程级双轨调度器：
     * GET 请求受 [getSemaphore] (3 并发) 与滑动窗口 (3次/3秒 + 全域 *.linux.do 水位) 约束；
     * POST 请求受 [postGate] (1 并发绝对串行) 约束。
     * 遇到 429 时按响应站点退让，子站限流不改写主站冷却。
     */
    private suspend fun executeLdcOAuthRequest(
        client: OkHttpClient,
        request: Request,
        label: String,
        targetHost: String,
        userId: Long,
        generation: Long,
        present: Boolean = true,
    ): LdcOAuthResponse {
        require(isTrustedOAuthUrl(request.url, targetHost)) { "OAuth 请求地址不受信任" }
        val isMainSite = request.url.host == Config.HOST
        if (isMainSite && sessionStore?.isClearanceRecoveryInProgress() == true) throw RateLimitException(5_000L)
        val isPost = request.method.equals("POST", ignoreCase = true)
        require(!isPost || (request.url.host == targetHost && request.url.encodedPath == "/api/v1/oauth/callback") ||
            (request.url.host == "connect.linux.do" && (request.url.encodedPath == "/oauth2/authorize" ||
                request.url.encodedPath.startsWith("/oauth2/approve/")))) { "OAuth 表单目标不受信任" }
        val executeCall: suspend (Long) -> LdcOAuthResponse = { requestRound ->
            currentCoroutineContext().ensureActive()
            checkSiteSession(userId, generation)
            if (isMainSite && sessionStore?.isClearanceRecoveryInProgress() == true) throw RateLimitException(5_000L)
            throwIfSiteCoolingDown(request.url.host)
            if (isMainSite) throwIfRateLimitCoolingDown()
            val taggedRequest = request.newBuilder()
                .tag(ActiveSessionRequest::class.java, ActiveSessionRequest(generation))
                .build()
            client.newCall(taggedRequest).execute().use { response ->
                val receivedAt = SystemClock.elapsedRealtime()
                currentCoroutineContext().ensureActive()
                checkSiteSession(userId, generation)
                val body = response.body?.string().orEmpty()
                val challenged = ChallengeDetector.isChallenge(
                    response.code,
                    response.header("cf-mitigated"),
                    body,
                    response.header("Content-Type"),
                ) ||
                    ChallengeDetector.isChallenge429(response.code, response.header("cf-mitigated"), body)
                if (response.code == 429) {
                    val retryAfter = HttpHeaderUtils.extractRetryAfterSeconds(
                        retryAfterHeader = response.header("Retry-After"),
                        resetHeader = response.header("x-ratelimit-reset") ?: response.header("ratelimit-reset"),
                        body = body,
                    )
                    val responsePath = response.request.url.newBuilder().query(null).fragment(null).build().toString()
                    throw enterRateLimitCooldown(
                        path = responsePath,
                        retryAfterSeconds = retryAfter,
                        cfChallenge = challenged,
                        requestRound = requestRound,
                        requestGeneration = generation,
                        receivedAtElapsedMs = receivedAt,
                    )
                }
                if (challenged) {
                    throw HttpStatusException(
                        response.code, "$label 遇到安全验证，请稍后重试",
                        HttpHeaderUtils.parseRetryAfter(response.header("Retry-After")),
                    )
                }
                if (response.code == 408 || response.code in 500..599) {
                    throw HttpStatusException(
                        response.code, "$label 暂时无法完成，请稍后重试",
                        HttpHeaderUtils.parseRetryAfter(response.header("Retry-After")),
                    )
                }
                LdcOAuthResponse(
                    status = response.code,
                    location = response.header("Location"),
                    body = body,
                )
            }
        }
        awaitZoneApiBudget(present = present, isSubsite = !isMainSite)
        return if (isPost) {
            postGate.withLock {
                throttlePost(burst = true)
                awaitZoneApiBudget(present = present, isSubsite = !isMainSite)
                var status = -1
                try {
                    if (isMainSite) {
                        withMainSiteWriteGate(sessionStore = sessionStore, statusOf = { status }) { round ->
                            try {
                                executeCall(round).also { status = it.status }
                            } catch (rateLimited: RateLimitException) {
                                if (rateLimited.alreadyRecorded) status = 429
                                throw rateLimited
                            }
                        }
                    } else {
                        executeCall(currentRateLimitRound())
                    }
                } finally {
                    markPostCompleted()
                }
            }
        } else {
            getSemaphore.withPermit {
                var status = -1
                withMainSiteReadGate(
                    isMainSite = isMainSite,
                    present = present,
                    sessionStore = sessionStore,
                    statusOf = { status },
                ) { round ->
                    try {
                        executeCall(round).also { status = it.status }
                    } catch (rateLimited: RateLimitException) {
                        if (rateLimited.alreadyRecorded) status = 429
                        throw rateLimited
                    }
                }
            }
        }
    }

    private fun isTrustedOAuthUrl(url: HttpUrl, targetHost: String): Boolean {
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        return when (url.host) {
            Config.HOST -> url.encodedPath == "/session/sso_provider"
            "connect.linux.do" -> url.encodedPath in setOf("/", "/discourse/sso_callback", "/oauth2/authorize") ||
                url.encodedPath.startsWith("/oauth2/approve/")
            targetHost -> url.encodedPath in setOf("/api/v1/oauth/login", "/api/v1/oauth/callback", oauthCallbackPath(targetHost))
            else -> false
        }
    }

    private fun oauthCallbackPath(targetHost: String): String = when (targetHost) {
        "credit.linux.do" -> "/login"
        "cdk.linux.do" -> "/callback"
        else -> throw IllegalArgumentException("未知 OAuth 目标站点")
    }

    private fun parseTrustedOAuthCallback(location: String?, targetHost: String, expectedState: String): Pair<String, String> {
        val url = location?.let { runCatching { it.toHttpUrl() }.getOrNull() }
        require(url != null && isTrustedOAuthUrl(url, targetHost) && url.host == targetHost &&
            url.encodedPath == oauthCallbackPath(targetHost)) { "OAuth 回调地址不受信任" }
        val code = url.queryParameter("code")
        val state = url.queryParameter("state")
        require(!code.isNullOrBlank() && !state.isNullOrBlank()) { "OAuth 回调缺少 code 或 state" }
        require(expectedState.isNotBlank() && state == expectedState) { "OAuth 回调状态不匹配" }
        return code to state
    }

    /** 所有重定向先验明下一跳；目标站 code/state 回调交给最后的 API POST，不再自动 GET。 */
    private suspend fun executeTrustedOAuthNavigation(
        client: OkHttpClient,
        initialRequest: Request,
        targetHost: String,
        label: String,
        userId: Long,
        generation: Long,
    ): LdcOAuthResponse {
        var request = initialRequest
        var resumedAuthorization = false
        repeat(10) {
            require(isTrustedOAuthUrl(request.url, targetHost)) { "OAuth 跳转地址不受信任" }
            if (request.url.host == targetHost) {
                require(request.url.encodedPath == oauthCallbackPath(targetHost) &&
                    !request.url.queryParameter("code").isNullOrBlank() && !request.url.queryParameter("state").isNullOrBlank()
                ) { "OAuth 回调缺少有效 code 或 state" }
                checkSiteSession(userId, generation)
                return LdcOAuthResponse(302, request.url.toString(), "")
            }
            val response = executeLdcOAuthRequest(client, request, label, targetHost, userId, generation)
            val redirect = if (response.status in 300..399) response.location else if (response.status == 200) {
                runCatching { json.parseToJsonElement(response.body).jsonObject["redirect_url"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            } else null
            if (!redirect.isNullOrBlank()) {
                val next = request.url.resolve(redirect)
                require(next != null && isTrustedOAuthUrl(next, targetHost)) { "OAuth 跳转地址不受信任" }
                humanGap(1_100L, 1_700L)
                checkSiteSession(userId, generation)
                throwIfSiteCoolingDown(next.host)
                if (next.host == Config.HOST) throwIfRateLimitCoolingDown()
                request = Request.Builder().url(next).header("Accept", "text/html,application/json").get().build()
            } else if (response.status == 200 && request.url.host == "connect.linux.do") {
                val document = Jsoup.parse(response.body)
                val approveLink = document.select("a[href*=/oauth2/approve/]").firstOrNull()?.attr("href")
                val form = document.select("form").firstOrNull()
                val csrf = form?.select("input[name=authenticity_token]")?.firstOrNull()?.attr("value")
                val nextRequest = when {
                    !approveLink.isNullOrBlank() -> {
                        val next = request.url.resolve(approveLink)
                        require(next != null && isTrustedOAuthUrl(next, targetHost)) { "OAuth 同意地址不受信任" }
                        Request.Builder().url(next).get().build()
                    }
                    form != null && !csrf.isNullOrBlank() -> {
                        val action = request.url.resolve(form.attr("action").ifBlank { request.url.toString() })
                        require(action != null && isTrustedOAuthUrl(action, targetHost)) { "OAuth 表单地址不受信任" }
                        val fields = FormBody.Builder().add("authenticity_token", csrf).add("commit", "Authorize")
                        form.select("input[type=hidden]").forEach { input ->
                            val name = input.attr("name")
                            if (name.isNotBlank() && name != "authenticity_token") fields.add(name, input.attr("value"))
                        }
                        Request.Builder().url(action).post(fields.build()).build()
                    }
                    request.url.encodedPath in setOf("/", "/discourse/sso_callback") && !resumedAuthorization -> {
                        resumedAuthorization = true
                        Request.Builder().url(initialRequest.url).get().build()
                    }
                    else -> null
                }
                if (nextRequest == null) return response
                if (!approveLink.isNullOrBlank() || (form != null && !csrf.isNullOrBlank())) {
                    humanGap(1_100L, 1_700L)
                    checkSiteSession(userId, generation)
                    throwIfSiteCoolingDown(nextRequest.url.host)
                    if (nextRequest.url.host == Config.HOST) throwIfRateLimitCoolingDown()
                }
                request = nextRequest.newBuilder().header("Accept", "text/html,application/json").build()
            } else {
                return response
            }
        }
        throw IOException("OAuth 重定向次数超过限制")
    }

    suspend fun authorizeLdc(): Boolean = authorizeOAuthSite("credit.linux.do", "LDC")

    /** CDK 与 LDC 是同一套 OAuth 握手(login -> connect approve -> callback),仅站点不同。 */
    suspend fun authorizeCdk(): Boolean = authorizeOAuthSite("cdk.linux.do", "CDK")

    private suspend fun authorizeOAuthSite(host: String, label: String): Boolean {
        val store = sessionStore ?: return false
        val userId = store.currentUserId()
        val generation = store.sessionGeneration
        if (userId <= 0L) return false
        checkSiteSession(userId, generation)
        val key = "$host:$userId:$generation"
        val (flight, owner) = synchronized(oauthFlights) {
            val succeededAt = oauthSucceededAt[key]
            if (succeededAt != null && SystemClock.elapsedRealtime() - succeededAt < 10_000L) return true
            oauthFlights[key]?.let { it to false } ?: (CompletableDeferred<Boolean>().also { oauthFlights[key] = it } to true)
        }
        if (!owner) return flight.await().also { checkSiteSession(userId, generation) }
        try {
            val result = globalSubsiteOAuthMutex.withLock {
                awaitSubsiteOAuthTurn(host, label) { checkSiteSession(userId, generation) }
                subsiteAuthInProgress.incrementAndGet()
                try {
                    performOAuthAuthorization(host, label, userId, generation)
                } finally {
                    subsiteAuthInProgress.decrementAndGet()
                    // 必须在释放互斥锁前写入静默窗口；否则已在锁上排队等待的下一个子站授权唤醒后会读到 0ms 直接连跑。
                    enterPostOAuthQuietWindow("$label OAuth")
                }
            }
            checkSiteSession(userId, generation)
            if (result) synchronized(oauthFlights) {
                val now = SystemClock.elapsedRealtime()
                oauthSucceededAt.entries.removeAll { now - it.value >= 10_000L }
                oauthSucceededAt[key] = now
            }
            flight.complete(result)
            return result
        } catch (error: Throwable) {
            flight.completeExceptionally(error)
            throw error
        } finally {
            synchronized(oauthFlights) { if (oauthFlights[key] === flight) oauthFlights.remove(key) }
        }
    }

    /**
     * 子站授权在全局互斥锁内排队：与上一个子站授权保持最小手势间隔（10s）及区域 30s 滑窗安全余量；
     * 仅按目标站点（以及必定经主站的 Connect SSO）拦截对应冷却，不因主站冷却误伤 connect 已登录的纯子站 OAuth。
     * 调用方必须持有 [globalSubsiteOAuthMutex]。
     */
    private suspend fun awaitSubsiteOAuthTurn(targetHost: String, label: String, checkSession: () -> Unit) {
        fun checkCoolingDown() {
            throwIfSiteCoolingDown(targetHost)
            if (targetHost != "connect.linux.do" && targetHost != Config.HOST) {
                throwIfSiteCoolingDown("connect.linux.do")
            }
            if (targetHost == Config.HOST) throwIfRateLimitCoolingDown()
        }
        checkCoolingDown()
        var logged = false
        while (true) {
            currentCoroutineContext().ensureActive()
            val waitMs = maxOf(
                subsiteOAuthTurnWaitMs(),
                org.linuxdo.android.net.ZoneRequestLedger.subsiteOAuthQueueWaitMs(),
            )
            if (waitMs <= 0L) break
            if (!logged) {
                logged = true
                diagnostics.log("子站授权排队($label)：等待安全窗口 ${(waitMs + 999L) / 1_000L}s 后开始")
            }
            delay(minOf(waitMs, 1_000L))
            checkSession()
            checkCoolingDown()
        }
    }

    private suspend fun performOAuthAuthorization(host: String, label: String, userId: Long, generation: Long): Boolean =
        withContext(Dispatchers.IO) {
            val client = httpClientProvider?.invoke()?.newBuilder()?.followRedirects(false)?.followSslRedirects(false)?.build() ?: run {
                diagnostics.log("authorize$label 失败: 未提供 httpClientProvider")
                return@withContext false
            }

            try {
                checkSiteSession(userId, generation)
                // 先同步 WebView Cookie 到 store
                sessionStore?.let { s ->
                    withContext(Dispatchers.Main) {
                        checkSiteSession(userId, generation)
                        s.syncFromWebView()
                    }
                }

                diagnostics.log("开始 $label OAuth 授权流程...")

                // 1. GET /api/v1/oauth/login
                val loginReq = Request.Builder()
                    .url("https://$host/api/v1/oauth/login")
                    .header("Accept", "application/json")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Dest", "empty")
                    .get()
                    .build()

                val loginResp = executeLdcOAuthRequest(client, loginReq, "$label OAuth login", host, userId, generation)
                if (loginResp.status !in 200..299) {
                    diagnostics.log("$label OAuth login 请求失败: HTTP ${loginResp.status}")
                    return@withContext false
                }
                val loginBody = loginResp.body
                val authUrl = runCatching {
                    val elem = json.parseToJsonElement(loginBody).jsonObject
                    (elem["data"] as? JsonPrimitive)?.contentOrNull
                }.getOrNull()

                if (authUrl.isNullOrBlank()) {
                    diagnostics.log("$label OAuth 获取 authUrl 失败，响应长度=${loginBody.length}")
                    return@withContext false
                }

                val parsedAuthUrl = runCatching { authUrl.toHttpUrl() }.getOrNull()
                require(parsedAuthUrl != null && parsedAuthUrl.host == "connect.linux.do" &&
                    parsedAuthUrl.encodedPath == "/oauth2/authorize" && isTrustedOAuthUrl(parsedAuthUrl, host)
                ) { "OAuth 授权入口不受信任" }
                val expectedState = parsedAuthUrl.queryParameter("state")
                require(!expectedState.isNullOrBlank()) { "OAuth 授权入口缺少 state" }
                diagnostics.log("$label OAuth 已取得受信任授权入口")
                checkSiteSession(userId, generation)
                throwIfSiteCoolingDown(host)
                throwIfSiteCoolingDown(parsedAuthUrl.host)
                humanGap(1_100L, 1_700L)
                checkSiteSession(userId, generation)

                // 2. GET authUrl
                val authReq = Request.Builder()
                    .url(authUrl)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .get()
                    .build()

                val authResp = executeTrustedOAuthNavigation(client, authReq, host, "$label OAuth authorize", userId, generation)
                require(authResp.status in 300..399) { "OAuth 未返回有效授权回调" }
                val (code, state) = parseTrustedOAuthCallback(authResp.location, host, expectedState)
                enterSubsiteAuthCriticalPhase()
                checkSiteSession(userId, generation)
                humanGap(1_100L, 1_700L)
                checkSiteSession(userId, generation)

                diagnostics.log("$label OAuth 提取到 code 与 state，正在提交 callback...")
                // 3. POST https://credit.linux.do/api/v1/oauth/callback
                // 注意：必须携带 X-Requested-With: XMLHttpRequest，否则 credit.linux.do 会触发 CSRF 校验失败 403
                val callbackJson = org.json.JSONObject().put("code", code).put("state", state).toString()
                val callbackReq = Request.Builder()
                    .url("https://$host/api/v1/oauth/callback")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Dest", "empty")
                    .post(callbackJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                val callbackResp = executeLdcOAuthRequest(client, callbackReq, "$label OAuth callback", host, userId, generation)
                val callbackBody = callbackResp.body
                if (callbackResp.status !in 200..299) {
                    diagnostics.log("$label OAuth callback 失败: HTTP ${callbackResp.status}")
                    return@withContext false
                }

                withContext(Dispatchers.Main) {
                    checkSiteSession(userId, generation)
                    runCatching {
                        android.webkit.CookieManager.getInstance().flush()
                    }
                }

                diagnostics.log("$label OAuth 授权握手成功")
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: RateLimitException) {
                throw e
            } catch (e: HttpStatusException) {
                throw e
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: java.io.IOException) {
                throw e
            } catch (e: Exception) {
                checkSiteSession(userId, generation)
                diagnostics.log("$label OAuth 流程发生异常: ${e.message}")
                false
            }
        }

    /**
     * 从服务端拉取自定义侧边栏分区（与 PC 端打通）。
     * 若用户在 PC 端配置了自定义侧边栏分区，拉取并将其中的 FontAwesome 图标还原为移动端高颜值 Emoji。
     */
    suspend fun fetchCustomSidebarSection(): CustomSection? {
        val raw = try {
            request("/sidebar_sections.json", present = false, retryAllowed = false)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            diagnostics.log("拉取自定义侧边栏分区失败: ${error.message}")
            return null
        }
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val sections = root.objects("sidebar_sections")
        // 查找属于用户的自定义版块：section_type != "community"，且 public != true
        val customSectionObj = sections.firstOrNull { sec ->
            val type = sec.text("section_type")
            val isPublic = (sec.get("public") as? JsonPrimitive)?.booleanOrNull == true
            type != "community" && !isPublic
        } ?: return null

        val serverId = customSectionObj.number("id")
        val title = customSectionObj.text("title").ifBlank { "自定义版块" }
        val linkObjs = customSectionObj.objects("links")
        val links = linkObjs.map { linkObj ->
            val linkServerId = linkObj.number("id")
            CustomSectionLink(
                id = linkServerId?.toString() ?: java.util.UUID.randomUUID().toString(),
                icon = CustomSectionIconMapper.toDisplayIcon(linkObj.text("icon")),
                name = linkObj.text("name"),
                url = linkObj.text("value"),
                serverId = linkServerId,
            )
        }
        return CustomSection(
            id = "custom_section_server_${serverId ?: "default"}",
            title = title,
            links = links,
            serverId = serverId,
        )
    }

    /**
     * 将自定义版块保存/同步至 Discourse 服务端（与 PC 端打通）。
     * [oldServerLinkIds] 用于在更新时告知后端已删除的 link 需要带上 _destroy: true。
     */
    suspend fun saveCustomSidebarSection(
        section: CustomSection,
        oldServerLinkIds: List<Long> = emptyList(),
    ): CustomSection {
        val serverId = section.serverId
        val linksArray = mutableListOf<JsonObject>()

        // 现存条目
        section.links.forEach { link ->
            val linkMap = mutableMapOf<String, JsonElement>(
                "name" to JsonPrimitive(link.name),
                "value" to JsonPrimitive(link.url),
                "icon" to JsonPrimitive(CustomSectionIconMapper.toFontAwesome(link.icon)),
            )
            if (link.serverId != null && link.serverId > 0L) {
                linkMap["id"] = JsonPrimitive(link.serverId)
            }
            linksArray.add(JsonObject(linkMap))
        }

        // 被删除的条目（通知 Rails 删除对应记录）
        val currentServerIds = section.links.mapNotNull { it.serverId }.toSet()
        oldServerLinkIds.filter { it !in currentServerIds }.forEach { removedId ->
            linksArray.add(
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive(removedId),
                        "_destroy" to JsonPrimitive(true),
                        "name" to JsonPrimitive(""),
                        "value" to JsonPrimitive(""),
                        "icon" to JsonPrimitive("link"),
                    ),
                ),
            )
        }

        val payload = JsonObject(
            mapOf(
                "title" to JsonPrimitive(section.title),
                "links" to JsonArray(linksArray),
            ),
        ).toString()

        val responseBody = if (serverId != null && serverId > 0L) {
            mutate("/sidebar_sections/$serverId.json", "PUT", payload)
        } else {
            mutate("/sidebar_sections.json", "POST", payload)
        }

        // 解析返回结果中的新 ID
        val returnedObj = runCatching {
            val element = json.parseToJsonElement(responseBody).jsonObject
            (element["sidebar_section"] as? JsonObject) ?: element
        }.getOrNull()

        val newServerId = returnedObj?.number("id") ?: serverId
        val returnedLinks = returnedObj?.objects("links").orEmpty()
        val mappedLinks = section.links.mapIndexed { index, link ->
            val matching = returnedLinks.getOrNull(index)
                ?: returnedLinks.firstOrNull { it.text("name") == link.name && it.text("value") == link.url }
            val linkServerId = matching?.number("id") ?: link.serverId
            link.copy(
                serverId = linkServerId,
                id = linkServerId?.toString() ?: link.id,
            )
        }

        return section.copy(
            id = "custom_section_server_${newServerId ?: "default"}",
            serverId = newServerId,
            links = mappedLinks,
        )
    }

    /**
     * 从服务端删除自定义侧边栏分区。
     */
    suspend fun deleteCustomSidebarSection(serverId: Long) {
        if (serverId <= 0L) return
        try {
            mutate("/sidebar_sections/$serverId.json", "DELETE")
        } catch (e: Exception) {
            diagnostics.log("删除服务端自定义侧边栏分区失败: ${e.message}")
        }
    }

    /**
     * 使用账号密码登录（支持两步验证 2FA：TOTP 动态口令与备用恢复码）。
     * 流程：GET /session/csrf → POST /session。
     * 成功返回 true，凭据错误返回 false，需要两步验证抛 SecondFactorRequiredException，
     * CF 挑战抛 NeedsInteractiveVerification，连不上服务器抛 NetworkTimeoutException。
     */
    suspend fun sessionLogin(
        login: String,
        password: String,
        secondFactorToken: String? = null,
        secondFactorMethod: Int = 1,
    ): Boolean {
        return postGate.withLock {
            throttlePost()
            val transport = transportProvider()
            val csrfDeadlineNs = System.nanoTime() + Config.LOGIN_CALL_TIMEOUT_MS * 1_000_000L
            val csrf = loginCsrf(transport, csrfDeadlineNs)

            throttlePost(burst = true)
            val loginDeadlineNs = System.nanoTime() + Config.LOGIN_CALL_TIMEOUT_MS * 1_000_000L
            val fields = mutableMapOf<String, JsonElement>(
                "login" to JsonPrimitive(login),
                "password" to JsonPrimitive(password),
            )
            val trimmedToken = secondFactorToken?.trim().orEmpty()
            if (trimmedToken.isNotEmpty()) {
                fields["second_factor_token"] = JsonPrimitive(trimmedToken)
                fields["second_factor_method"] = JsonPrimitive(secondFactorMethod)
            }
            val body = JsonObject(fields).toString()
            var postRound = currentRateLimitRound()
            val loginResult = try {
                var status = -1
                withMainSiteWriteGate(sessionStore = sessionStore, statusOf = { status }) { round ->
                    postRound = round
                    loginCall("/session.json", loginDeadlineNs) { transport.write("/session.json", "POST", body, csrf) }
                        .also { status = it.status }
                }
            } finally {
                markPostCompleted()
            }
            val receivedAt = loginResult.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
            diagnostics.recordStatus(transport.name, loginResult.status, "/session")
            if (loginResult.status == 429) {
                enterRateLimitCooldown(
                    path = "/session.json",
                    retryAfterSeconds = loginResult.retryAfterSeconds,
                    cfChallenge = isCfChallengeBody(loginResult.body, loginResult.contentType),
                    requestRound = postRound,
                    requestGeneration = sessionStore?.sessionGeneration ?: -1L,
                    receivedAtElapsedMs = receivedAt,
                )
                throw HttpStatusException(429, "登录尝试过于频繁，请稍后再试", loginResult.retryAfterSeconds)
            }
            if (loginResult.challenged) {
                throw NeedsInteractiveVerification("登录请求被 Cloudflare 拦截 (403 挑战)")
            }
            if (loginResult.status == 403) throw RiskControlException(403, "登录请求触发风控 (403)")
            if (loginResult.status == 0) throw NetworkTimeoutException()
            val responseObj = try {
                json.parseToJsonElement(loginResult.body).jsonObject
            } catch (e: Exception) {
                if (loginResult.status in 200..299) return@withLock true
                throw HttpStatusException(loginResult.status, "HTTP ${loginResult.status}: ${loginResult.body.take(150)}")
            }
            val error = responseObj["error"]?.jsonPrimitive?.contentOrNull
                ?: responseObj["message"]?.jsonPrimitive?.contentOrNull
            val reason = responseObj["reason"]?.jsonPrimitive?.contentOrNull
            val totpEnabled = responseObj["totp_enabled"]?.jsonPrimitive?.booleanOrNull == true
            val backupEnabled = responseObj["backup_enabled"]?.jsonPrimitive?.booleanOrNull == true
            val securityKeyEnabled = responseObj["security_key_enabled"]?.jsonPrimitive?.booleanOrNull == true
            val hasMulti2fa = responseObj["multiple_second_factor_methods"] != null
            val isSecondFactor = reason == "second_factor" ||
                reason == "invalid_second_factor" ||
                reason == "invalid_second_factor_method" ||
                reason?.contains("second_factor", ignoreCase = true) == true ||
                totpEnabled || backupEnabled || securityKeyEnabled || hasMulti2fa ||
                (trimmedToken.isEmpty() && !error.isNullOrBlank() && (
                    error.contains("双重身份验证") ||
                        error.contains("两步") ||
                        error.contains("二步") ||
                        error.contains("second factor", ignoreCase = true)
                ))
            if (isSecondFactor) {
                if (trimmedToken.isEmpty()) {
                    diagnostics.log("账号已开启 2FA，等待输入两步验证码")
                    throw SecondFactorRequiredException(
                        totpEnabled = totpEnabled || !backupEnabled,
                        backupEnabled = backupEnabled,
                        message = error?.takeIf { it.isNotBlank() } ?: "该账号已开启两步验证，请输入验证码",
                    )
                } else {
                    diagnostics.log("2FA 验证码错误: $error")
                    throw LoginRejectedException(error?.takeIf { it.isNotBlank() } ?: "两步验证码错误或已过期，请重试")
                }
            }
            if (!error.isNullOrBlank()) {
                diagnostics.log("登录失败: $error")
                throw LoginRejectedException(error)
            }
            if (loginResult.status !in 200..299) {
                throw HttpStatusException(loginResult.status, "HTTP ${loginResult.status}: ${loginResult.body.take(150)}")
            }
            if (responseObj["user"] == null) {
                throw LoginRejectedException("登录未返回有效用户凭据，响应: ${loginResult.body.take(150)}")
            }
            true
        }
    }

    /**
     * 向指定邮箱发送一次性登录链接邮件（Discourse magic link）。
     * 用户从邮件链接中复制 token，再交由 ViewModel.loginWithEmailCode 处理。
     */
    suspend fun sendEmailLogin(email: String) {
        postGate.withLock {
            throttlePost()
            val transport = transportProvider()
            val csrfDeadlineNs = System.nanoTime() + Config.LOGIN_CALL_TIMEOUT_MS * 1_000_000L
            val csrf = loginCsrf(transport, csrfDeadlineNs)
            throttlePost(burst = true)
            val sendDeadlineNs = System.nanoTime() + Config.LOGIN_CALL_TIMEOUT_MS * 1_000_000L
            val safeEmail = email.replace("\"", "\\\"")
            val body = "{\"login\":\"$safeEmail\"}"
            var postRound = currentRateLimitRound()
            val result = try {
                var status = -1
                withMainSiteWriteGate(sessionStore = sessionStore, statusOf = { status }) { round ->
                    postRound = round
                    loginCall("/u/email-login.json", sendDeadlineNs) { transport.write("/u/email-login.json", "POST", body, csrf) }
                        .also { status = it.status }
                }
            } finally {
                markPostCompleted()
            }
            val receivedAt = result.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
            diagnostics.recordStatus(transport.name, result.status, "/u/email-login")
            if (result.challenged) {
                throw NeedsInteractiveVerification("发邮件请求被 Cloudflare 拦截")
            }
            if (result.status == 429) {
                enterRateLimitCooldown(
                    path = "/u/email-login.json",
                    retryAfterSeconds = result.retryAfterSeconds,
                    cfChallenge = isCfChallengeBody(result.body, result.contentType),
                    requestRound = postRound,
                    requestGeneration = sessionStore?.sessionGeneration ?: -1L,
                    receivedAtElapsedMs = receivedAt,
                )
                throw HttpStatusException(429, "发送登录邮件过于频繁，请稍后再试", result.retryAfterSeconds)
            }
            if (result.status == 403) throw RiskControlException(403, "发送登录邮件触发风控 (403)")
            if (result.status == 0) throw NetworkTimeoutException()
            if (result.status !in 200..299) throw HttpStatusException(result.status, result.body.take(120))
        }
    }

    private suspend fun loginCsrf(transport: Transport, deadlineNs: Long = 0L): String {
        var csrfRound = currentRateLimitRound()
        val result = getSemaphore.withPermit {
            var status = -1
            withMainSiteReadGate(
                isMainSite = true,
                present = true,
                sessionStore = sessionStore,
                statusOf = { status },
            ) { round ->
                csrfRound = round
                loginCall("/session/csrf.json", deadlineNs) { transport.get("/session/csrf.json") }
                    .also { status = if (it.challenged) 403 else it.status }
            }
        }
        val receivedAt = result.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
        diagnostics.recordStatus(transport.name, result.status, "/session/csrf")
        if (result.challenged) {
            throw NeedsInteractiveVerification("CSRF 请求被 Cloudflare 拦截", readProbePath = "/session/csrf.json")
        }
        if (result.status == 429) {
            enterRateLimitCooldown(
                path = "/session/csrf.json",
                retryAfterSeconds = result.retryAfterSeconds,
                cfChallenge = isCfChallengeBody(result.body, result.contentType),
                requestRound = csrfRound,
                requestGeneration = sessionStore?.sessionGeneration ?: -1L,
                receivedAtElapsedMs = receivedAt,
            )
            throw HttpStatusException(429, "获取凭据过于频繁，请稍后再试", result.retryAfterSeconds)
        }
        if (result.status == 403) throw RiskControlException(403, "获取登录凭证触发风控 (403)")
        if (result.status == 0) throw NetworkTimeoutException()
        if (result.status !in 200..299) throw HttpStatusException(result.status, "无法获取 CSRF token")
        return json.parseToJsonElement(result.body).jsonObject["csrf"]
            ?.jsonPrimitive?.contentOrNull
            ?: throw IllegalStateException("CSRF 响应缺少 token 字段")
    }

    /**
     * 用邮件里的 token 完成登录（支持携带两步验证码）。
     */
    suspend fun emailLoginWithToken(
        token: String,
        secondFactorToken: String? = null,
        secondFactorMethod: Int = 1,
    ) {
        postGate.withLock {
            throttlePost()
            val transport = transportProvider()
            val csrfDeadlineNs = System.nanoTime() + Config.LOGIN_CALL_TIMEOUT_MS * 1_000_000L
            val csrf = loginCsrf(transport, csrfDeadlineNs)
            throttlePost(burst = true)
            val loginDeadlineNs = System.nanoTime() + Config.LOGIN_CALL_TIMEOUT_MS * 1_000_000L
            val path = "/session/email-login/${encode(token)}"
            val trimmed2fa = secondFactorToken?.trim().orEmpty()
            val reqBody = if (trimmed2fa.isNotEmpty()) {
                JsonObject(
                    mapOf(
                        "second_factor_token" to JsonPrimitive(trimmed2fa),
                        "second_factor_method" to JsonPrimitive(secondFactorMethod),
                    ),
                ).toString()
            } else {
                "{}"
            }
            var postRound = currentRateLimitRound()
            val result = try {
                var status = -1
                withMainSiteWriteGate(sessionStore = sessionStore, statusOf = { status }) { round ->
                    postRound = round
                    loginCall(path, loginDeadlineNs) { transport.write(path, "POST", reqBody, csrf) }
                        .also { status = it.status }
                }
            } finally {
                markPostCompleted()
            }
            val receivedAt = result.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
            diagnostics.recordStatus(transport.name, result.status, "/session/email-login")
            if (result.status == 429) {
                enterRateLimitCooldown(
                    path = path,
                    retryAfterSeconds = result.retryAfterSeconds,
                    cfChallenge = isCfChallengeBody(result.body, result.contentType),
                    requestRound = postRound,
                    requestGeneration = sessionStore?.sessionGeneration ?: -1L,
                    receivedAtElapsedMs = receivedAt,
                )
                throw HttpStatusException(429, "验证邮件令牌过于频繁，请稍后再试", result.retryAfterSeconds)
            }
            if (result.challenged) {
                throw NeedsInteractiveVerification("邮件登录请求被 Cloudflare 拦截")
            }
            if (result.status == 403) throw RiskControlException(403, "验证码登录触发风控 (403)")
            if (result.status == 0) throw NetworkTimeoutException()

        val body = runCatching { json.parseToJsonElement(result.body).jsonObject }.getOrNull()
        val serverError = body?.get("error")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val reason = body?.get("reason")?.jsonPrimitive?.contentOrNull
        val secondFactorRequired = body?.get("second_factor_required")?.jsonPrimitive?.booleanOrNull == true ||
            body?.get("totp_enabled")?.jsonPrimitive?.booleanOrNull == true ||
            body?.get("backup_enabled")?.jsonPrimitive?.booleanOrNull == true ||
            body?.get("security_key_enabled")?.jsonPrimitive?.booleanOrNull == true ||
            reason == "second_factor" ||
            reason == "invalid_second_factor" ||
            reason == "invalid_second_factor_method" ||
            reason?.contains("second_factor", ignoreCase = true) == true ||
            (trimmed2fa.isEmpty() && serverError != null && (
                serverError.contains("双重身份验证") ||
                    serverError.contains("两步") ||
                    serverError.contains("二步") ||
                    serverError.contains("验证") ||
                    serverError.contains("second factor", ignoreCase = true) ||
                    serverError.contains("authentication code", ignoreCase = true)
                ))
        if (secondFactorRequired && trimmed2fa.isEmpty()) {
            diagnostics.log("邮件登录要求 2FA: ${serverError ?: "second_factor_required"}")
            throw SecondFactorRequiredException(
                totpEnabled = true,
                backupEnabled = true,
                message = "该账号已开启两步验证，请输入两步验证码",
            )
        }
        if (serverError != null) {
            diagnostics.log("邮件登录被拒: $serverError")
            throw LoginRejectedException(serverError)
        }
        if (result.status !in 200..299) {
            throw LoginRejectedException("登录链接无效或已过期，请重新获取")
        }
    }
}

    /**
     * 登录链路的硬超时。
     * OkHttp 的 connectTimeout 只覆盖建连,DNS 解析卡住时不生效;同时把实际网络调用放在独立
     * SupervisorJob 异步协程中等待,即使底层发生不可中断的同步阻塞 I/O,withTimeout 也能在
     * 到达预算时立即脱离并取消底层请求,保证 6 秒总超时严格生效。
     */
    private suspend fun loginCall(
        path: String,
        deadlineNs: Long = 0L,
        call: suspend () -> TransportResult,
    ): TransportResult {
        val timeoutMs = if (deadlineNs > 0L) {
            ((deadlineNs - System.nanoTime()) / 1_000_000L).coerceAtMost(Config.LOGIN_CALL_TIMEOUT_MS)
        } else {
            Config.LOGIN_CALL_TIMEOUT_MS
        }
        if (timeoutMs <= 0L) {
            diagnostics.log("登录请求超时: $path")
            throw NetworkTimeoutException()
        }
        val deferred = CoroutineScope(Dispatchers.IO + SupervisorJob()).async { call() }
        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (timeout: TimeoutCancellationException) {
            deferred.cancel()
            diagnostics.log("登录请求超时: $path")
            throw NetworkTimeoutException()
        } finally {
            deferred.cancel()
            lastPostRequestAt = SystemClock.elapsedRealtime()
        }
    }

    /**
     * 列表行要显示真实分类名与颜色,所以第一次取列表时顺带把分类表拉下来。
     * 分类加载失败不应让列表失败 —— 退化为不显示分类标签。
     */
    private suspend fun categories(): Map<Int, Category> {
        categoryCache?.let { return it }
        return try {
            flattenCategories(fetchCategories()).associateBy { it.id }.also { categoryCache = it }
        } catch (error: CancellationException) {
            throw error
        } catch (error: NeedsInteractiveVerification) {
            throw error
        } catch (error: Exception) {
            diagnostics.log("分类表加载失败,列表将不显示分类: ${error.message}")
            emptyMap()
        }
    }

    private suspend fun toPage(
        response: TopicListResponse,
        awaitCategories: Boolean = true,
        excludeReadUnread: Boolean = false,
    ): TopicPage {
        val known = if (awaitCategories) categories() else categoryCache.orEmpty()
        val usersById = response.users.associateBy { it.id }
        response.users.forEach { u ->
            AvatarCache.record(u.username, u.animatedAvatar)
            if (u.trustLevel != null) {
                notifyUserTrustLevel(u.username, u.trustLevel, u.id.takeIf { it > 0L })
            }
        }
        // 开启同步只合并成功回执；关闭同步才用本地浏览记录覆盖未读状态。
        val filteredTopics = response.topicList.topics.distinctBy { it.id }.filterNot { topic ->
            excludeReadUnread && reading?.isUnreadExcluded(topic.id, topic.postsCount, topic.highestPostNumber) == true
        }
        val items = filteredTopics.map { topic ->
            // 对齐 fluxdo：优先取首个 Original Poster（兼容 user_id 映射顶层 users 表与 poster.user 内嵌对象两种形状），
            // 缺失时再按其余 poster 或 lastPosterUsername 匹配，确保人员图标绝不因序列化形状差异而漏取。
            val author = topic.posters.firstNotNullOfOrNull { p ->
                (p.user ?: p.userId?.let { usersById[it] })?.also { u ->
                    AvatarCache.record(u.username, u.animatedAvatar)
                }
            } ?: topic.lastPosterUsername?.let { uname ->
                response.users.firstOrNull { it.username.equals(uname, ignoreCase = true) }
            }
            val cachedLevel = sessionStore?.getTopicNotificationLevel(topic.id)
            val effectiveLevelCode = cachedLevel ?: topic.notificationLevel?.takeIf { it in 0..3 && it != 1 }
            val notificationLevel = effectiveLevelCode?.let { TopicNotificationLevel.fromCode(it) }
            TopicListItem(
                topic = reading?.mergeReadState(topic) ?: topic,
                authorUsername = author?.username ?: topic.lastPosterUsername,
                authorName = author?.name,
                avatarUrl = avatarUrlOf(author?.avatarTemplate, author?.animatedAvatar, size = 64, username = author?.username),
                staticAvatarUrl = avatarUrlOf(author?.avatarTemplate, null, size = 64),
                category = topic.categoryId?.let { known[it] },
                trustLevel = author?.trustLevel,
                notificationLevel = notificationLevel,
            )
        }
        return TopicPage(
            items = items,
            hasMore = response.topicList.moreTopicsUrl != null && response.topicList.topics.isNotEmpty(),
        )
    }

    private fun ensureRequestAllowed() {
        if (sessionStore?.sessionChanging == true) throw CancellationException("会话正在切换")
    }

    /**
     * P0-1 carriedIsStale 判定：
     * 检查本次请求发出时携带的 [sentClearanceFp] 是否已落后于 WebView 当前权威 cf_clearance 指纹。
     * 若在途期间另一条并发请求或 WebView 已刷新凭据（且新凭据未被判死），返回 true 触发免 WebView 换值重放。
     */
    private suspend fun isCarriedClearanceStale(sentClearanceFp: String): Boolean {
        val store = sessionStore ?: return false
        if (store.sessionChanging) return false
        val currentClearance = withContext(Dispatchers.Main) {
            store.syncFromWebView()[Config.CF_CLEARANCE_COOKIE]?.takeIf { it.isNotBlank() }
        } ?: return false
        val currentFp = NetDiagnostics.fingerprint(currentClearance)
        return currentFp != "-" &&
            currentFp != sentClearanceFp &&
            !store.isClearanceChallenged(currentClearance)
    }

    /** 前台 GET 若当前通道连续撞盾且内置 WebView 已就绪，切换浏览器网络栈做一次无重验兜底重放。 */
    private suspend fun tryFallbackGetWithoutRevalidate(path: String): String? {
        if (isRateLimitCoolingDown()) return null
        val primary = transportProvider()
        val fallback = fallbackTransportProvider?.invoke()?.takeIf { it.name != primary.name }
        if (fallback == null || !fallback.isReady()) return null
        diagnostics.log("前台 GET 尝试单次切换 ${fallback.name} 兜底重放: $path")
        val fbResult = getSemaphore.withPermit {
            var fbStatus = -1
            withMainSiteReadGate(
                isMainSite = true,
                present = true,
                sessionStore = sessionStore,
                statusOf = { fbStatus },
            ) { fbRound ->
                val res = fallback.getWithoutRevalidate(path, present = true)
                val recvAt = res.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
                diagnostics.recordStatus(fallback.name, res.status, path)
                if (res.status == 429) {
                    fbStatus = 429
                    val cf429 = ChallengeDetector.isChallenge429(res.status, res.cfMitigated, res.body) ||
                        isCfChallengeBody(res.body, res.contentType)
                    throw if (cf429) {
                        enterChallenge429Cooldown(
                            path = path,
                            retryAfterSeconds = res.retryAfterSeconds,
                            sentClearanceFp = res.sentClearanceFp,
                            requestRound = fbRound,
                            requestGeneration = sessionStore?.sessionGeneration ?: -1L,
                            receivedAtElapsedMs = recvAt,
                        )
                    } else {
                        enterRateLimitCooldown(
                            path = path,
                            retryAfterSeconds = res.retryAfterSeconds,
                            requestRound = fbRound,
                            requestGeneration = sessionStore?.sessionGeneration ?: -1L,
                            receivedAtElapsedMs = recvAt,
                        )
                    }
                }
                fbStatus = if (res.challenged) 403 else res.status
                res
            }
        }
        return fbResult.body.takeIf { fbResult.status in 200..299 && !fbResult.challenged }
    }

    private suspend fun request(
        path: String,
        burst: Boolean = false,
        present: Boolean = true,
        retryAllowed: Boolean = true,
        beforeDispatch: (() -> Unit)? = null,
        followRedirects: Boolean = true,
    ): String {
        try {
            return pacedGet(path, burst, present, allow429Challenge = retryAllowed, retryAllowed = retryAllowed,
                beforeDispatch = beforeDispatch, followRedirects = followRedirects)
        } catch (challenge: NeedsInteractiveVerification) {
            if (!retryAllowed || !present || requestHost(path) != Config.HOST) {
                if (challenge.isFrom429 && requestHost(path) == Config.HOST) {
                    // 不补签也要记录这次 429 的服务端等待要求，否则冷却会丢失。
                    throw enterChallenge429Cooldown(
                        path = path,
                        retryAfterSeconds = challenge.retryAfterSeconds,
                        sentClearanceFp = challenge.failedClearanceFp,
                        requestRound = challenge.requestRound,
                        requestGeneration = challenge.requestGeneration,
                        receivedAtElapsedMs = challenge.receivedAtElapsedMs,
                    )
                }
                releaseGetProbeForRound(challenge.requestRound)
                throw challenge
            }
            // 对齐 v1.3.1 & P0-1/P0-3：撞盾先在隐藏 WebView 里按当前出口静默重签 cf_clearance（带锁内去重合并），成功再重试一次。
            // 换代理/切直连后凭据与出口不一致时，这一步让第一个被挑战的请求就把凭据换掉，用户无感。
            // 必须在串行闸门外做：静默过盾最长 30 秒，占着闸门会把所有 GET 堵死。
            var probeHandedOff = false
            try {
                // 服务端已明确给出等待时间时，补签（同样会发请求）和重放都必须等到截止后，这里直接进入冷却。
                val serverWaitRequired = challenge.isFrom429 && (challenge.retryAfterSeconds ?: 0L) > 0L
                val cooldownEpoch = if (serverWaitRequired) null else silentRevalidateForGet(
                    path = path,
                    failedClearanceFp = challenge.failedClearanceFp,
                    invalidateBeforeAcquire = !challenge.isFrom429,
                )
                if (cooldownEpoch == null) {
                    if (challenge.isFrom429) {
                        if (!serverWaitRequired && challenge.failedClearanceFp != "-") {
                            releaseGetProbeForRound(challenge.requestRound)
                            probeHandedOff = true
                            tryFallbackGetWithoutRevalidate(path)?.let { return it }
                        }
                        if (serverWaitRequired || challenge.failedClearanceFp != "-") {
                            val cooldownEx = enterChallenge429Cooldown(
                                path = path,
                                retryAfterSeconds = challenge.retryAfterSeconds,
                                sentClearanceFp = challenge.failedClearanceFp,
                                requestRound = challenge.requestRound,
                                requestGeneration = challenge.requestGeneration,
                                receivedAtElapsedMs = challenge.receivedAtElapsedMs,
                            )
                            probeHandedOff = true
                            throw cooldownEx
                        }
                    }
                    throw challenge
                }
                releaseGetProbeForRound(challenge.requestRound)
                probeHandedOff = true
                // 以实际取得凭据的那次补签所在网络为准，换网重试成功后重放仍失败时熔断才能生效
                return try {
                    pacedGet(path, burst, present, allow429Challenge = false, beforeDispatch = beforeDispatch)
                } catch (rateLimitAfterRevalidate: RateLimitException) {
                    if (challenge.isFrom429) {
                        blockGetRevalidate(90_000L, cooldownEpoch)
                    }
                    throw rateLimitAfterRevalidate
                } catch (retryChallenge: NeedsInteractiveVerification) {
                    releaseGetProbeForRound(retryChallenge.requestRound)
                    // P0-4: CLEARED 后重放立撞 403/503 交互挑战 -> 判定为 cf_clearance 对 OkHttp 通道无效（典型：分应用代理/双栈出口不一致）
                    // 静默过盾进入 60s 熔断，避免后续请求反复空转重载 WebView；仅对前台 GET (present=true) 尝试单次切浏览器栈重放。
                    if (blockGetRevalidate(CLEARANCE_MISMATCH_COOLDOWN_MS, cooldownEpoch)) {
                        diagnostics.log(
                            "静默过盾后重放仍被挑战(sent=${retryChallenge.failedClearanceFp})，判定凭据与 OkHttp 出口不匹配，" +
                                "熔断静默过盾 ${CLEARANCE_MISMATCH_COOLDOWN_MS / 1_000L}s: $path",
                        )
                    }
                    tryFallbackGetWithoutRevalidate(path)?.let { return it }
                    throw retryChallenge
                }
            } finally {
                if (!probeHandedOff) {
                    releaseGetProbeForRound(challenge.requestRound)
                }
            }
        }
    }

    /**
     * 前台 GET 直接走读轨道（多账号测试分支实测又快又稳，不额外加间隔）。
     * 后台静默 GET（摘要预取、新话题探测、静默未读）全进程串行、相邻至少 1 秒：
     * 后台批量吃满读轨道会出现秒级连拉 /t/{id}/1.json，被 CF 判为爬取而挑战。
     */
    private suspend fun pacedGet(
        path: String,
        burst: Boolean,
        present: Boolean,
        allow429Challenge: Boolean = true,
        retryAllowed: Boolean = true,
        beforeDispatch: (() -> Unit)? = null,
        followRedirects: Boolean = true,
    ): String {
        if (present) return dispatchGet(path, burst, present, allow429Challenge, retryAllowed, beforeDispatch, followRedirects)
        return backgroundGetGate.withLock {
            val wait = Config.MIN_REQUEST_INTERVAL_MS - (SystemClock.elapsedRealtime() - lastBackgroundGetAt)
            if (wait > 0) delay(wait)
            try {
                dispatchGet(path, burst, present, allow429Challenge, retryAllowed, beforeDispatch, followRedirects)
            } finally {
                lastBackgroundGetAt = SystemClock.elapsedRealtime()
            }
        }
    }

    /**
     * GET 撞盾后的静默过盾；失败后 [GET_REVALIDATE_FAILURE_COOLDOWN_MS] 内不再拉起，避免直连过不了盾时反复空等。
     * 仅真实业务 429 限流时阻断静默补签；若冷却仅由 CF 质询型 429 引起（如后台探测刚因缺凭据撞上 429 challenge），
     * 允许执行一次后台静默补签，避免把本可无感过盾的请求直接短路进全屏验证页。
     */
    private suspend fun silentRevalidateForGet(
        path: String,
        failedClearanceFp: String = "-",
        invalidateBeforeAcquire: Boolean = true,
    ): Long? {
        if (requestHost(path) != Config.HOST) return null
        if (sessionStore?.sessionChanging == true || isRateLimitCoolingDown()) return null
        if (SystemClock.elapsedRealtime() < getRevalidateBlockedUntil) {
            diagnostics.logThrottled("get-revalidate", "GET 撞盾: 静默过盾冷却中，直接交由上层处理")
            return null
        }
        val generation = sessionStore?.sessionGeneration
        var existingFlight: CompletableDeferred<Long?>? = null
        var ownedFlight: CompletableDeferred<Long?>? = null
        synchronized(silentRevalidateFlightLock) {
            val active = inFlightSilentRevalidate
            if (active != null && !active.isCompleted) {
                existingFlight = active
            } else {
                ownedFlight = CompletableDeferred<Long?>().also { inFlightSilentRevalidate = it }
            }
        }
        if (existingFlight != null) {
            val sharedEpoch = existingFlight!!.await()
            if (generation != null && generation != sessionStore?.sessionGeneration) {
                throw CancellationException("会话已切换")
            }
            if (sharedEpoch == null) {
                diagnostics.logThrottled("get-revalidate", "GET 撞盾: 复用并发静默补签失败结果")
            }
            return sharedEpoch
        }
        val deferred = ownedFlight!!
        return try {
            val clearedEpoch = silentRevalidateMutex.withLock {
                val nowLocked = SystemClock.elapsedRealtime()
                when {
                    sessionStore?.sessionChanging == true || isRateLimitCoolingDown() -> null
                    nowLocked < getRevalidateBlockedUntil -> {
                        diagnostics.logThrottled("get-revalidate", "GET 撞盾: 静默过盾冷却中，直接交由上层处理")
                        null
                    }
                    else -> {
                        var cooldownEpoch = currentGetRevalidateCooldownEpoch()
                        var revalidated = transportProvider().revalidate(
                            path,
                            failedClearanceFp,
                            requestHost = requestHost(path),
                            invalidateBeforeAcquire = invalidateBeforeAcquire,
                        )
                        if (generation != null && generation != sessionStore?.sessionGeneration) {
                            throw CancellationException("会话已切换")
                        }
                        val latestEpoch = currentGetRevalidateCooldownEpoch()
                        if (!revalidated && latestEpoch != cooldownEpoch &&
                            sessionStore?.sessionChanging != true && !isRateLimitCoolingDown()
                        ) {
                            // 失败属于旧网络：在新网络上只重试一次，共用本次结果的请求也等这次结论。
                            // 旧票是在旧网络被挑战的，不在新网络上重复判废。
                            diagnostics.log("静默补签期间网络已切换，在新网络上重试一次: $path")
                            cooldownEpoch = latestEpoch
                            revalidated = transportProvider().revalidate(
                                path,
                                failedClearanceFp,
                                requestHost = requestHost(path),
                                invalidateBeforeAcquire = false,
                            )
                            if (generation != null && generation != sessionStore?.sessionGeneration) {
                                throw CancellationException("会话已切换")
                            }
                        }
                        if (revalidated) {
                            // 重验证会重新加载首页，Discourse 可能借机换掉 _forum_session
                            clearCachedCsrfToken()
                        } else if (blockGetRevalidate(GET_REVALIDATE_FAILURE_COOLDOWN_MS, cooldownEpoch)) {
                            diagnostics.log("GET 撞盾静默过盾未通过，${GET_REVALIDATE_FAILURE_COOLDOWN_MS / 60_000L} 分钟内不再静默重试: $path")
                        }
                        if (revalidated) cooldownEpoch else null
                    }
                }
            }
            deferred.complete(clearedEpoch)
            clearedEpoch
        } catch (t: Throwable) {
            deferred.complete(null)
            throw t
        } finally {
            synchronized(silentRevalidateFlightLock) {
                if (inFlightSilentRevalidate === deferred) {
                    inFlightSilentRevalidate = null
                }
            }
        }
    }

    private suspend fun dispatchGet(
        path: String,
        burst: Boolean,
        present: Boolean,
        allow429Challenge: Boolean = true,
        retryAllowed: Boolean = true,
        beforeDispatch: (() -> Unit)? = null,
        followRedirects: Boolean = true,
    ): String {
        val host = requestHost(path)
        val isMainSite = host == Config.HOST
        ensureRequestAllowed()
        throwIfSiteCoolingDown(host)
        throwIfSubsiteAutoReadBlockedByChallenge(isMainSite = isMainSite, present = present, host = host)
        awaitGetCooldownOrProbeGate(isMainSite = isMainSite, present = present, sessionStore = sessionStore)
        return getSemaphore.withPermit(highPriority = present) {
            ensureRequestAllowed()
            throwIfSiteCoolingDown(host)
            throwIfSubsiteAutoReadBlockedByChallenge(isMainSite = isMainSite, present = present, host = host)
            awaitGetCooldownOrProbeGate(isMainSite = isMainSite, present = present, sessionStore = sessionStore)
            var attempt = 0
            var staleReplayed = false
            while (true) {
                val ticket = acquireGetSlot(isMainSite = isMainSite, present = present, sessionStore = sessionStore) {
                    sessionStore?.sessionGeneration ?: -1L
                }
                var probeSettled = false
                try {
                    currentCoroutineContext().ensureActive()
                    throwIfSiteCoolingDown(host)
                    throwIfSubsiteAutoReadBlockedByChallenge(isMainSite = isMainSite, present = present, host = host)
                    // 前台请求发出后，后台计量池在静默窗口内让行，避免与用户操作贴脸叠加
                    if (present) ApiQuotaPool.markForeground()
                    val transport = transportProvider()
                    beforeDispatch?.invoke()
                    val result = try {
                        if (!followRedirects) transport.getWithoutRedirects(path, present = present)
                        else if (retryAllowed && isMainSite) transport.get(path, present = present)
                        else transport.getWithoutRevalidate(path, present = present)
                    } finally {
                        // 时间戳已在 acquireGetSlot 记录
                    }
                    val receivedAt = result.receivedAtElapsedMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
                    diagnostics.recordStatus(transport.name, result.status, path)
                    if (!followRedirects && result.status in setOf(301, 302, 303, 307, 308)) {
                        throw org.linuxdo.android.net.SiteAuthorizationRequiredException()
                    }
                    if (!isMainSite && result.status == 429) {
                        val challenged = result.challenged || ChallengeDetector.isChallenge429(result.status, result.cfMitigated, result.body)
                        probeSettled = true
                        throw enterRateLimitCooldown(
                            path = path,
                            retryAfterSeconds = result.retryAfterSeconds,
                            cfChallenge = challenged,
                            requestRound = ticket.round,
                            requestGeneration = ticket.sessionGeneration,
                            receivedAtElapsedMs = receivedAt,
                        )
                    }
                    if (!isMainSite && result.challenged) {
                        if (!result.clearanceChallengedNoted) {
                            noteRequestClearanceChallenged(result.sentClearanceFp, path, result.sentClearanceGeneration)
                        }
                        throw HttpStatusException(result.status, "子站安全验证未通过，请稍后重试", result.retryAfterSeconds)
                    }
                    when {
                        result.challenged -> {
                            val edgeGrace = retryAllowed && !staleReplayed &&
                                sessionStore?.isInFreshClearanceEdgeGrace(
                                    result.sentClearanceFp,
                                    result.sentClearanceGeneration,
                                ) == true
                            if (retryAllowed && !staleReplayed && (edgeGrace || isCarriedClearanceStale(result.sentClearanceFp))) {
                                staleReplayed = true
                                if (edgeGrace) {
                                    diagnostics.log("新票据同代际保护窗内首次 403 边缘缓冲重放(sent=${result.sentClearanceFp}): $path")
                                    delay(350L)
                                } else {
                                    diagnostics.log("检测到携带过期 cf_clearance 撞盾(sent=${result.sentClearanceFp})，跳过 WebView 直接换新值重放: $path")
                                }
                                continue
                            }
                            if (staleReplayed) {
                                noteRequestClearanceChallenged(
                                    result.sentClearanceFp,
                                    path,
                                    result.sentClearanceGeneration,
                                    bypassFreshGrace = true,
                                )
                            } else if (!result.clearanceChallengedNoted) {
                                noteRequestClearanceChallenged(result.sentClearanceFp, path, result.sentClearanceGeneration)
                            }
                            notify403OrChallenged("request $path challenged")
                            if (ticket.isProbe) probeSettled = true
                            throw NeedsInteractiveVerification(
                                "请求 $path 被 Cloudflare 挑战拦截",
                                failedClearanceFp = result.sentClearanceFp,
                                readProbePath = path,
                                requestRound = ticket.round,
                                requestGeneration = ticket.sessionGeneration,
                                receivedAtElapsedMs = receivedAt,
                            )
                        }
                        result.status == 429 -> {
                            val cfChallenge = ChallengeDetector.isChallenge429(result.status, result.cfMitigated, result.body) ||
                                isCfChallengeBody(result.body, result.contentType)
                            if (cfChallenge) {
                                if (retryAllowed && !staleReplayed && isCarriedClearanceStale(result.sentClearanceFp)) {
                                    staleReplayed = true
                                    diagnostics.log("429 CF 挑战携带过期凭据(sent=${result.sentClearanceFp})，换新值直接重放: $path")
                                    continue
                                }
                                val serverWait = (result.retryAfterSeconds ?: 0L) > 0L
                                if (allow429Challenge && retryAllowed && present && !serverWait &&
                                    result.sentClearanceFp == "-" &&
                                    SystemClock.elapsedRealtime() >= getRevalidateBlockedUntil
                                ) {
                                    diagnostics.log("429 CF 挑战尝试静默过盾无感恢复(sent=${result.sentClearanceFp}): $path")
                                    if (ticket.isProbe) probeSettled = true
                                    throw NeedsInteractiveVerification(
                                        "请求 $path 遇到 Cloudflare 速率验证",
                                        failedClearanceFp = result.sentClearanceFp,
                                        isFrom429 = true,
                                        readProbePath = path,
                                        requestRound = ticket.round,
                                        requestGeneration = ticket.sessionGeneration,
                                        receivedAtElapsedMs = receivedAt,
                                        retryAfterSeconds = result.retryAfterSeconds,
                                    )
                                }
                                // 速率型挑战：进入递增冷却（必要时熔断）。挑战期间带同一凭据立即重放预期仍被拦，
                                // 还会继续累加 CF 计数，所以前台请求也不再自动重试，交由用户在冷却结束后手动重试。
                                probeSettled = true
                                throw enterChallenge429Cooldown(
                                    path = path,
                                    retryAfterSeconds = result.retryAfterSeconds,
                                    sentClearanceFp = result.sentClearanceFp,
                                    requestRound = ticket.round,
                                    requestGeneration = ticket.sessionGeneration,
                                    receivedAtElapsedMs = receivedAt,
                                )
                            }
                            probeSettled = true
                            val cooldownEx = enterRateLimitCooldown(
                                path = path,
                                retryAfterSeconds = result.retryAfterSeconds,
                                requestRound = ticket.round,
                                requestGeneration = ticket.sessionGeneration,
                                receivedAtElapsedMs = receivedAt,
                            )
                            val waitSec = result.retryAfterSeconds ?: ((attempt + 1) * 2L)
                            if (retryAllowed && present && attempt < MAX_RETRIES && waitSec in 1L..AUTO_RETRY_MAX_WAIT_SECONDS) {
                                val jitterMs = (200L..800L).random()
                                val totalWaitMs = (waitSec * 1_000L) + jitterMs
                                diagnostics.log("前台请求 429 自动等待 ${totalWaitMs}ms (含抖动 ${jitterMs}ms) 后重试(${attempt + 1}/$MAX_RETRIES): $path")
                                delay(totalWaitMs)
                                attempt++
                            } else {
                                throw cooldownEx
                            }
                        }
                        result.status == 403 -> {
                            if (isMainSite) notify403OrChallenged("request $path 403")
                            throw HttpStatusException(result.status, result.body.take(120))
                        }
                        result.status in 200..299 -> {
                            if (isMainSite) onMainSiteGetSucceeded(ticket, sessionStore)
                            probeSettled = true
                            return@withPermit result.body
                        }
                        // 连不上服务器时重试只是让用户多等十几秒,直接报错;5xx 才是值得重试的服务端抖动。
                        result.status == 0 -> throw NetworkTimeoutException()
                        retryAllowed && result.status >= 500 && attempt < MAX_RETRIES -> {
                            delay(BACKOFF_BASE_MS shl attempt)
                            attempt++
                        }
                        else -> throw HttpStatusException(result.status, result.body.take(120), result.retryAfterSeconds)
                    }
                } finally {
                    if (!probeSettled) {
                        releaseGetProbeIfAborted(ticket)
                    }
                    releaseInFlight(ticket)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }
    }

    /** 切换「俺也一样」(discourse-solved shared_issue) 状态，单次显式写操作。 */
    suspend fun toggleSharedIssue(topicId: Long): SharedIssueResult {
        val responseText = mutate(
            path = "/solution/shared_issue",
            method = "POST",
            body = "topic_id=$topicId",
            contentType = "application/x-www-form-urlencoded; charset=UTF-8",
        )
        val root = json.parseToJsonElement(responseText) as? JsonObject
            ?: error("共鸣状态解析失败")
        val count = (root["count"] as? JsonPrimitive)?.intOrNull ?: 0
        val marked = (root["user_created_shared_issue"] as? JsonPrimitive)?.booleanOrNull == true
        return SharedIssueResult(count = count, userCreatedSharedIssue = marked)
    }

    /** 手动查看当前用户的待审核内容列表（GET /posts/{username}/pending.json）。 */
    suspend fun fetchPendingPosts(username: String, burst: Boolean = false): List<PendingPostItem> {
        val cleanUser = username.trim()
        require(cleanUser.isNotBlank()) { "请先登录后查看待审核内容" }
        val encodedUser = android.net.Uri.encode(cleanUser)
        val root = objectRequest("/posts/$encodedUser/pending.json", burst = burst, present = true, retryAllowed = false)
        return root.objects("pending_posts").mapNotNull { obj ->
            val id = obj.number("id") ?: return@mapNotNull null
            val rawText = obj.text("raw_text").ifBlank { obj.text("raw") }
            val title = obj.text("title")
            val topicId = obj.number("topic_id")
            val categoryId = obj.number("category_id")?.toInt()
            val createdAt = obj.text("created_at").takeIf { it.isNotBlank() }
            val rawTags = (obj["tags"] as? JsonArray)
                ?: ((obj["payload"] as? JsonObject)?.get("tags") as? JsonArray)
            val parsedTags = rawTags.orEmpty().mapNotNull { el ->
                when (el) {
                    is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    is JsonObject -> el.text("name").ifBlank { el.text("id") }.trim().takeIf { it.isNotEmpty() }
                    else -> null
                }
            }.distinct().ifEmpty { pendingTopicTags[id].orEmpty() }
            val (targetKnown, replyTo) = lookupPendingReplyTarget(id)
            PendingPostItem(
                id = id,
                raw = rawText,
                title = title,
                topicId = topicId,
                categoryId = categoryId,
                createdAt = createdAt,
                tags = parsedTags,
                replyToPostNumber = replyTo,
                replyTargetKnown = targetKnown,
            )
        }
    }

    /** 撤回本人待审核内容（DELETE /review/{id}）；404 视为已被审核或已撤回。 */
    suspend fun withdrawPendingPost(reviewableId: Long) {
        try {
            mutate("/review/$reviewableId", "DELETE", null)
        } catch (error: HttpStatusException) {
            if (error.status != 404) throw error
        } finally {
            pendingReplyTargets.remove(reviewableId)
            pendingTopicTags.remove(reviewableId)
        }
    }

    /** 手动获取待使用的邀请链接列表（GET /u/{username}/invited/pending.json）。 */
    suspend fun fetchPendingInvites(username: String, burst: Boolean = false): List<InviteItem> {
        val cleanUser = username.trim()
        require(cleanUser.isNotBlank()) { "请先登录" }
        val encodedUser = android.net.Uri.encode(cleanUser)
        val body = request("/u/$encodedUser/invited/pending.json", burst = burst, present = true, retryAllowed = false)
        val rootEl = json.parseToJsonElement(body)
        val items = mutableListOf<JsonObject>()
        when (rootEl) {
            is JsonArray -> rootEl.mapNotNullTo(items) { it as? JsonObject }
            is JsonObject -> {
                val arr = (rootEl["invites"] as? JsonArray)
                    ?: (rootEl["pending_invites"] as? JsonArray)
                    ?: (rootEl["invited"] as? JsonArray)
                    ?: (rootEl["pending"] as? JsonArray)
                if (arr != null) {
                    arr.mapNotNullTo(items) { it as? JsonObject }
                } else if (rootEl.containsKey("invite") || rootEl.containsKey("invite_link") || rootEl.containsKey("invite_key")) {
                    items += rootEl
                }
            }
            else -> Unit
        }
        return items.map { parseInviteItem(it) }
    }

    /** 手动生成邀请链接（POST /invites.json）。 */
    suspend fun createInviteLink(
        maxRedemptionsAllowed: Int = 1,
        expiresAtIso: String? = null,
        description: String? = null,
        email: String? = null,
    ): InviteItem {
        val fields = mutableMapOf<String, JsonElement>(
            "max_redemptions_allowed" to JsonPrimitive(1),
        )
        expiresAtIso?.takeIf { it.isNotBlank() }?.let { fields["expires_at"] = JsonPrimitive(it) }
        description?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["description"] = JsonPrimitive(it) }
        email?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["email"] = JsonPrimitive(it) }
        val responseText = mutate("/invites.json", "POST", JsonObject(fields).toString(), actionQuotaOnly = true)
        val obj = json.parseToJsonElement(responseText) as? JsonObject
            ?: error("邀请链接返回格式异常")
        return parseInviteItem(obj)
    }

    /** 销毁/撤回待用邀请链接（DELETE /invites.json?id={id}）。 */
    suspend fun revokeInviteLink(inviteId: Long) {
        if (inviteId <= 0L) return
        mutate("/invites.json?id=$inviteId", "DELETE", null)
    }

    private fun parseInviteItem(obj: JsonObject): InviteItem {
        val nested = (obj["invite"] as? JsonObject) ?: obj
        val rawLink = obj.text("invite_link")
            .ifBlank { obj.text("invite_url") }
            .ifBlank { obj.text("url") }
            .ifBlank { obj.text("link") }
            .ifBlank { nested.text("invite_link") }
            .ifBlank { nested.text("link") }
        val key = nested.text("invite_key").ifBlank { obj.text("invite_key") }
        val link = rawLink.ifBlank {
            if (key.isNotBlank()) "${Config.BASE_URL}/invites/$key" else ""
        }
        return InviteItem(
            id = nested.number("id") ?: obj.number("id") ?: 0L,
            inviteKey = key,
            inviteLink = link,
            maxRedemptionsAllowed = (nested["max_redemptions_allowed"] as? JsonPrimitive)?.intOrNull ?: 1,
            redemptionCount = (nested["redemption_count"] as? JsonPrimitive)?.intOrNull ?: 0,
            expired = (nested["expired"] as? JsonPrimitive)?.booleanOrNull == true,
            createdAt = nested.text("created_at").takeIf { it.isNotBlank() },
            expiresAt = nested.text("expires_at").takeIf { it.isNotBlank() },
            description = nested.text("description").takeIf { it.isNotBlank() },
            email = nested.text("email").takeIf { it.isNotBlank() },
        )
    }

    companion object {
        /** 会话期待审评论的目标楼层补记：0 = 已知直接回复话题，>0 = 已知回复指定楼层，不存在 = 冷启动未知。 */
        private val pendingReplyTargets = ConcurrentHashMap<Long, Int>()
        /** 会话期待审新话题的标签补记（reviewableId -> tags）。 */
        private val pendingTopicTags = ConcurrentHashMap<Long, List<String>>()

        fun lookupPendingReplyTarget(reviewableId: Long): Pair<Boolean, Int?> {
            val recorded = pendingReplyTargets[reviewableId] ?: return false to null
            return true to recorded.takeIf { it > 0 }
        }
        /** 策略二：读请求 (GET) 3 秒滑动窗口上限 3 次、相邻间隔 350ms，并叠加全域 *.linux.do 10s/30s 配速。 */
        const val GET_WINDOW_MS = 3_000L
        const val GET_WINDOW_MAX_REQUESTS = 3
        const val MIN_GET_SPACING_MS = 350L

        // ── 进程级读写双轨调度器 (策略二核心) ──
        // 1. 读轨道 (GET)：全应用进程共享，maxConcurrent = 3（对齐 fluxdo），支持前后台优先级排队，滑动窗口限速 3次/3秒
        internal val getSemaphore = PriorityCoroutineSemaphore(3)
        private val priorityGetGate = PriorityCoroutineSemaphore(1)
        val getRateLimiterLock = Mutex()
        val getRequestTimestamps = ArrayDeque<Long>(4)

        // 2. 写轨道 (POST/PUT/DELETE)：全应用进程共享，maxConcurrent = 1 绝对串行
        val postGate = Mutex()
        @Volatile var lastPostRequestAt = 0L

        /** 阅读进度已上报楼层缓存的最大容量（话题数），超出时按 LRU 自动淘汰，避免内存膨胀。 */
        private const val MAX_REPORTED_TOPICS_CACHE = 200
        private const val MAX_REPORTED_PV_CACHE = 500
        private const val PV_INITIAL_DELAY_MS = 1_200L
        private const val PV_SESSION_ID_LENGTH = 32
        private const val PV_SESSION_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        private val PV_BACKOFF_STEPS_MS = longArrayOf(60_000L, 5 * 60_000L, 30 * 60_000L)

        // 3. Timings 阅读进度全进程共享上报跟踪与去重缓存（按 (userId, topicId) 隔离，LRU 淘汰）
        val inFlightTimingsTopics = ConcurrentHashMap<Long, Any>()
        private val reportedPostsLock = Any()
        private val reportedPostsMap = object : LinkedHashMap<Pair<Long, Long>, MutableSet<Int>>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Long, Long>, MutableSet<Int>>?): Boolean {
                return size > MAX_REPORTED_TOPICS_CACHE
            }
        }

        // 4. Discourse v2026.12.0+ /srv/pv 话题浏览信标异步投递、同日同用户去重缓存及局部退避状态
        private val pageviewBeaconScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val inFlightPvTopics = ConcurrentHashMap<String, Boolean>()
        private val reportedPvLock = Any()
        private val reportedPvSet = object : LinkedHashMap<String, Boolean>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
                return size > MAX_REPORTED_PV_CACHE
            }
        }
        private val pvSessionRandom = java.security.SecureRandom()
        private val pvSessionLock = Any()
        private var cachedPvSessionKey: Pair<Long, Long>? = null
        private var cachedPvSessionId: String? = null
        @Volatile private var pvCooldownUntilElapsed = 0L
        @Volatile private var pvFailureStreak = 0

        private fun obtainPvSessionId(userId: Long, generation: Long): String = synchronized(pvSessionLock) {
            val key = userId to generation
            val existing = cachedPvSessionId
            if (cachedPvSessionKey == key && existing != null) {
                return@synchronized existing
            }
            val generated = buildString(PV_SESSION_ID_LENGTH) {
                repeat(PV_SESSION_ID_LENGTH) {
                    append(PV_SESSION_ALPHABET[pvSessionRandom.nextInt(PV_SESSION_ALPHABET.length)])
                }
            }
            cachedPvSessionKey = key
            cachedPvSessionId = generated
            generated
        }

        private fun isTopicPageviewReported(dedupKey: String): Boolean = synchronized(reportedPvLock) {
            reportedPvSet.containsKey(dedupKey)
        }

        private fun recordTopicPageviewReported(dedupKey: String) {
            synchronized(reportedPvLock) {
                reportedPvSet[dedupKey] = true
            }
        }

        fun isTopicPostsReported(userId: Long, topicId: Long, numbers: List<Int>): Boolean {
            synchronized(reportedPostsLock) {
                val set = reportedPostsMap[userId to topicId] ?: return false
                return numbers.all { it in set }
            }
        }

        fun recordTopicPostsReported(userId: Long, topicId: Long, numbers: List<Int>) {
            synchronized(reportedPostsLock) {
                val key = userId to topicId
                val set = reportedPostsMap.getOrPut(key) { HashSet() }
                set.addAll(numbers)
            }
        }

        fun clearTimingsCache(userId: Long? = null) {
            synchronized(reportedPostsLock) {
                if (userId == null) {
                    reportedPostsMap.clear()
                } else {
                    reportedPostsMap.keys.removeAll { it.first == userId }
                }
            }
            inFlightTimingsTopics.clear()
            synchronized(reportedPvLock) {
                if (userId == null) {
                    reportedPvSet.clear()
                } else {
                    val prefix = "$userId:"
                    reportedPvSet.keys.removeAll { it.startsWith(prefix) }
                }
            }
            if (userId == null) {
                inFlightPvTopics.clear()
                pvCooldownUntilElapsed = 0L
                pvFailureStreak = 0
                synchronized(pvSessionLock) {
                    cachedPvSessionKey = null
                    cachedPvSessionId = null
                }
            } else {
                val prefix = "$userId:"
                inFlightPvTopics.keys.removeAll { it.startsWith(prefix) }
                synchronized(pvSessionLock) {
                    if (cachedPvSessionKey?.first == userId) {
                        cachedPvSessionKey = null
                        cachedPvSessionId = null
                    }
                }
            }
        }

        /** 后台静默 GET 的全进程串行闸门与上一次完成时间。 */
        val backgroundGetGate = Mutex()
        private val topicPollGate = Mutex()
        private val globalPollGate = Mutex()
        private const val CSRF_FAILURE_COOLDOWN_MS = 30_000L
        @Volatile var lastBackgroundGetAt = 0L

        /** GET 静默过盾失败后的冷却截止时间（elapsedRealtime）。 */
        @Volatile var getRevalidateBlockedUntil = 0L
            private set
        private val getRevalidateCooldownLock = Any()
        /** 外部网络变化的代次：变化前发起的补签失败，不得把冷却写回新网络。 */
        private var getRevalidateCooldownEpoch = 0L
        const val GET_REVALIDATE_FAILURE_COOLDOWN_MS = 2 * 60_000L
        /** P0-4: 静默过盾成功但新 cf_clearance 对 OkHttp 仍立撞 403（出口/栈不一致）时的熔断时长。 */
        const val CLEARANCE_MISMATCH_COOLDOWN_MS = 60_000L

        /** GET 撞盾静默补签并发合并：同一时刻仅允许一条隐藏 WebView 补签，排队请求共享其结果。 */
        private val silentRevalidateMutex = Mutex()
        private val silentRevalidateFlightLock = Any()
        private var inFlightSilentRevalidate: CompletableDeferred<Long?>? = null

        /** 后台静默预取撞盾后的全进程退避截止时间（elapsedRealtime）。 */
        @Volatile var silentPrefetchBackoffUntil = 0L
        const val SILENT_PREFETCH_BACKOFF_MS = 2 * 60_000L

        /** 最近一次主站 429 / CF 挑战（含子站授权跳转经过主站时被挑战）的时间，用于子站自动授权避让。 */
        @Volatile private var lastMainSiteChallengeAtElapsed = 0L

        fun noteMainSiteChallengeSignal() {
            lastMainSiteChallengeAtElapsed = SystemClock.elapsedRealtime()
        }

        fun hasMainSiteChallengeWithin(withinMs: Long): Boolean {
            val last = lastMainSiteChallengeAtElapsed
            return last > 0L && SystemClock.elapsedRealtime() - last < withinMs
        }

        /** 同一应用进程内的所有仓库实例共用一段 429 冷却期。 */
        val rateLimitLock = Any()
        private var persistedCooldownRestored = false
        private var cooldownSessionStore: SessionStore? = null
        @Volatile private var lastMainSiteSuccessAtElapsed = 0L

        fun hasRecentMainSiteSuccess(withinMs: Long): Boolean {
            val last = lastMainSiteSuccessAtElapsed
            return last > 0L && SystemClock.elapsedRealtime() - last in 0L..withinMs
        }

        /**
         * 子站 OAuth（credit / cdk 经 connect 的 /oauth2/authorize → approve）完成后的主站静默窗口。
         * 实测 4 次主站挑战型 429 全部出现在一次子站 OAuth 完成后 4~14 秒内；12-16 又见回调当刻发出的主站请求被挑战。
         * 窗口从拿到 code 起算（[enterSubsiteAuthCriticalPhase]），到完成后 [POST_OAUTH_QUIET_MS] 结束：主站自动请求直接退让；
         * 前台请求剩余不超过 [FOREGROUND_GATE_MAX_WAIT_MS] 就原地等到点再发，超过则直接提示稍后再试，不发请求。
         * 子站自身请求不受影响。以下字段受 [rateLimitLock] 保护。
         */
        private var postOAuthQuietUntil = 0L
        private var subsiteAuthCriticalSince = 0L
        private var lastOAuthCompletedAt = 0L
        private var postOAuthOutcomeLogged = true
        /** timings 等非锁死前台的可丢弃请求遇 CF 速率挑战后的后台静默窗口，阻止 card.json / 子站回补继续补刀。 */
        private var backgroundChallengeQuietUntil = 0L

        fun enterBackgroundChallengeQuietWindow(durationMs: Long) {
            if (durationMs <= 0L) return
            val now = SystemClock.elapsedRealtime()
            noteMainSiteChallengeSignal()
            synchronized(rateLimitLock) {
                backgroundChallengeQuietUntil = maxOf(backgroundChallengeQuietUntil, now + durationMs)
            }
        }

        fun backgroundChallengeQuietRemainingMs(): Long = synchronized(rateLimitLock) {
            backgroundChallengeQuietRemainingLocked(SystemClock.elapsedRealtime())
        }

        private fun backgroundChallengeQuietRemainingLocked(now: Long): Long =
            (backgroundChallengeQuietUntil - now).coerceAtLeast(0L)

        /** 子站 OAuth 拿到 code、即将提交回调时调用：从这一刻起主站即进入静默，直到 [enterPostOAuthQuietWindow] 结算。 */
        fun enterSubsiteAuthCriticalPhase() {
            synchronized(rateLimitLock) { subsiteAuthCriticalSince = SystemClock.elapsedRealtime() }
        }

        fun enterPostOAuthQuietWindow(reason: String) {
            val now = SystemClock.elapsedRealtime()
            synchronized(rateLimitLock) {
                postOAuthQuietUntil = maxOf(postOAuthQuietUntil, now + POST_OAUTH_QUIET_MS)
                subsiteAuthCriticalSince = 0L
                lastOAuthCompletedAt = now
                postOAuthOutcomeLogged = false
            }
            org.linuxdo.android.net.NetDiagnostics.log(
                "子站授权完成($reason)：后台自动请求静默 ${POST_OAUTH_QUIET_MS / 1_000L}s，" +
                    "前台浏览不受影响 | linux.do 区域近30秒请求 ${org.linuxdo.android.net.ZoneRequestLedger.summary(30_000L)}",
            )
        }

        fun subsiteOAuthTurnWaitMs(): Long = synchronized(rateLimitLock) {
            if (lastOAuthCompletedAt <= 0L) 0L
            else (lastOAuthCompletedAt + SUBSITE_OAUTH_TURN_GAP_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }

        fun postOAuthQuietRemainingMs(): Long = synchronized(rateLimitLock) {
            postOAuthQuietRemainingLocked(SystemClock.elapsedRealtime())
        }

        /** 子站授权进行中及完成后静默期内供后台自动请求退让；收尾阶段超过上限视为残留。 */
        private fun postOAuthQuietRemainingLocked(now: Long): Long {
            if (subsiteAuthInProgress.get() > 0) return POST_OAUTH_QUIET_MS
            val critical = subsiteAuthCriticalSince > 0L && now - subsiteAuthCriticalSince in 0L until SUBSITE_AUTH_CRITICAL_MAX_MS
            return if (critical) POST_OAUTH_QUIET_MS else (postOAuthQuietUntil - now).coerceAtLeast(0L)
        }

        /** 前台等待超过上限时的提示：子站授权窗口占主导就说明原因，不混同为服务端限流。 */
        private fun foregroundGateLimit(remainingMs: Long, oauthQuietMs: Long): RateLimitException =
            if (oauthQuietMs > 0L && oauthQuietMs >= remainingMs) {
                RateLimitException(remainingMs, detail = "子站授权冷却中，请约 ${(remainingMs + 999L) / 1_000L} 秒后再试")
            } else {
                RateLimitException(remainingMs)
            }

        /** 授权后首个主站结果（成功或被挑战）只取一次，写进诊断用来校准静默窗口长度。调用方必须持有 [rateLimitLock]。 */
        private fun takePostOAuthOutcomeLocked(now: Long): Long? {
            if (postOAuthOutcomeLogged || lastOAuthCompletedAt <= 0L) return null
            postOAuthOutcomeLogged = true
            val since = now - lastOAuthCompletedAt
            return since.takeIf { it in 0L..POST_OAUTH_OUTCOME_TRACK_MS }
        }

        fun hasUnresolvedMainSiteChallengeWithin(withinMs: Long): Boolean = synchronized(rateLimitLock) {
            val challenge = lastMainSiteChallengeAtElapsed
            challenge > 0L && SystemClock.elapsedRealtime() - challenge in 0L..withinMs &&
                lastMainSiteSuccessAtElapsed <= challenge
        }

        /** 在后台请求准入前恢复一次；重启不恢复临时放行，但保留熔断类型与手动复核间隔。 */
        fun restoreRateLimitCooldown(store: SessionStore, diagnostics: Diagnostics? = null) {
            val remainingMs = synchronized(rateLimitLock) {
                cooldownSessionStore = store
                if (persistedCooldownRestored) return
                val saved = store.getRateLimitCooldownState()
                val nowElapsed = SystemClock.elapsedRealtime()
                val nowWall = System.currentTimeMillis()
                val serverRemaining = (saved.serverUntilWallMs - nowWall).coerceIn(0L, MAX_PERSISTED_COOLDOWN_MS)
                val circuitRemaining = (saved.challengeCircuitUntilWallMs - nowWall).coerceIn(0L, CHALLENGE_CIRCUIT_OPEN_MS)
                val remaining = maxOf(
                    (saved.untilWallMs - nowWall).coerceIn(0L, MAX_PERSISTED_COOLDOWN_MS),
                    serverRemaining,
                    circuitRemaining,
                )
                if (remaining > 0L) {
                    rateLimitedByCfChallenge = if (rateLimitedUntil > nowElapsed) {
                        rateLimitedByCfChallenge && saved.cfChallenge
                    } else {
                        saved.cfChallenge
                    }
                    rateLimitedUntil = maxOf(rateLimitedUntil, nowElapsed + remaining)
                    if (saved.cfChallenge && lastChallenge429At == 0L) {
                        lastChallenge429At = nowElapsed - (CHALLENGE_429_STEPS_MS[0] - remaining).coerceIn(0L, CHALLENGE_429_STEPS_MS[0])
                    }
                }
                if (serverRemaining > 0L) {
                    serverRateLimitedUntil = maxOf(serverRateLimitedUntil, nowElapsed + serverRemaining)
                }
                if (circuitRemaining > 0L) {
                    challengeCircuitOpenUntil = maxOf(challengeCircuitOpenUntil, nowElapsed + circuitRemaining)
                    challengeCircuitUntilFlow.value = challengeCircuitOpenUntil
                }
                if (saved.lastManualProbeWallMs > 0L) {
                    val sinceManualProbe = (nowWall - saved.lastManualProbeWallMs)
                        .coerceIn(0L, CHALLENGE_CIRCUIT_MANUAL_PROBE_INTERVAL_MS)
                    if (sinceManualProbe < CHALLENGE_CIRCUIT_MANUAL_PROBE_INTERVAL_MS) {
                        challengeCircuitNextManualProbeAt = nowElapsed + CHALLENGE_CIRCUIT_MANUAL_PROBE_INTERVAL_MS - sinceManualProbe
                    }
                }
                rateLimitProbeRequired = rateLimitProbeRequired || saved.probeRequired || remaining > 0L
                persistedCooldownRestored = true
                remaining
            }
            if (remainingMs > 0L) {
                diagnostics?.log("已恢复上次 429 冷却 ${remainingMs / 1_000L}s，到期后仅放行单个业务探针")
            }
        }
        var rateLimitedUntil = 0L
        /** 服务端明确的 Retry-After 硬截止，不因客户端手动复核而缩短。 */
        private var serverRateLimitedUntil = 0L
        /** 当前活跃的 429 冷却是否纯由 Cloudflare 质询型 429（cf-mitigated=challenge）触发。 */
        var rateLimitedByCfChallenge = false
        /** 冷却轮次（开启后阻塞同轮叠加，到期放行一条探针并递增轮次以隔离迟到旧响应）。 */
        private var rateLimitRound = 1L
        /** 已经记录过冷却的轮次编号（-1 表示当前轮次尚未进入冷却）。 */
        private var activeCooldownRound = -1L
        /** 当前冷却轮次对应的连续 429 档位快照。 */
        private var activeCooldownStreak = -1
        /** 冷却到期后是否必须先放行并验证一条主站业务 GET，确认通过后再放开并发。 */
        private var rateLimitProbeRequired = false
        /**
         * 当前到期探针的所有者标识（取探针领取时的轮次号，0 表示无探针在途）。只有持有者本身才能释放或结算探针；
         * 迟到响应延长冷却时只改截止时间，不得清掉在途探针，否则会并发放出第二条探针。
         */
        private var rateLimitProbeOwner = 0L
        /** 挑战冷却期满 15s 后放行的无惩罚提前探测票据轮次（-1 表示无提前探测在途）。 */
        private var manualCooldownProbeRound = -1L
        /** 本轮挑战冷却内上次发起提前探测的时间，用于强制 15s 手动重试节流。 */
        private var lastManualCooldownProbeAt = 0L

        internal data class Challenge429CooldownResult(
            val remainingMs: Long,
            val streak: Int,
            val tripCircuit: Boolean,
            val earlyProbeRetry: Boolean = false,
        )

        /** 消费提前手动探测票据并刷新节流时间戳；调用方必须持有 [rateLimitLock]。 */
        private fun consumeEarlyManualProbeAttemptLocked(requestRound: Long, nowElapsed: Long): Boolean {
            if (requestRound <= 0L || requestRound != manualCooldownProbeRound) return false
            manualCooldownProbeRound = -1L
            lastManualCooldownProbeAt = nowElapsed
            return true
        }

        /**
         * 实测冷却未满时提前向 Cloudflare 发送探针会在服务端直接重置 60s 惩罚计时，
         * 导致用户等满 60s 再操作时必撞第二轮并被升档至 90s，因此冷却期满前严禁提前发送任何探针。
         */
        private fun canClaimEarlyChallengeManualProbeLocked(
            isMainSite: Boolean,
            present: Boolean,
            now: Long,
            allowClaimProbe: Boolean,
        ): Boolean = false

        private fun isEarlyManualProbeInFlightLocked(isMainSite: Boolean): Boolean =
            isMainSite && manualCooldownProbeRound > 0L && rateLimitProbeOwner == manualCooldownProbeRound
        /** 探针成功后的低速恢复期截止时间：期间主站请求单并发、放大间隔，避免积压请求集中发出。 */
        private var rateLimitRecoveryUntil = 0L
        /** 计入恢复期并发统计的主站业务请求在途数。 */
        private var mainSiteInFlight = 0
        private var lastRecoveryClaimAt = 0L
        /** 每次写入新的冷却截止时间都递增；探针只有在领取后版本未变时，成功才能解除探针要求。 */
        private var rateLimitDeadlineVersion = 0L
        private val siteRateLimitedUntil = mutableMapOf<String, Long>()
        private val oauthFlights = mutableMapOf<String, CompletableDeferred<Boolean>>()
        private val oauthSucceededAt = mutableMapOf<String, Long>()
        /** 全进程唯一子站授权互斥锁，确保 connect / credit / cdk 任意时刻绝不并发执行 SSO/OAuth 握手。 */
        private val globalSubsiteOAuthMutex = Mutex()
        private val subsiteAuthInProgress = java.util.concurrent.atomic.AtomicInteger(0)

        fun isSubsiteAuthInProgress(): Boolean = subsiteAuthInProgress.get() > 0

        private data class GetSlotTicket(
            val round: Long,
            val sessionGeneration: Long,
            val isProbe: Boolean,
            /** 探针领取时的冷却截止版本。 */
            val deadlineVersion: Long = -1L,
            /** 是否占用了恢复期在途计数，结束时必须归还。 */
            val countsInFlight: Boolean = false,
        )

        private sealed interface CooldownSlotDecision {
            /** 旧轮次或旧会话的迟到响应：不再递增客户端档位，但服务端明确给出的等待时间仍须遵守。 */
            data object StaleRound : CooldownSlotDecision
            data object SameRoundActiveOrLate : CooldownSlotDecision
            data object NewRound : CooldownSlotDecision
        }

        /** 仅当 [round] 正是当前探针持有者时释放；其他请求（包括迟到的旧轮次响应）无权清除探针。 */
        private fun releaseProbeOwnerLocked(round: Long) {
            if (round > 0L && rateLimitProbeOwner == round) {
                rateLimitProbeOwner = 0L
            }
        }

        private fun persistRateLimitCooldownLocked(
            sessionStore: SessionStore? = cooldownSessionStore,
            nowElapsed: Long = SystemClock.elapsedRealtime(),
            nowWall: Long = System.currentTimeMillis(),
        ) {
            val store = sessionStore ?: cooldownSessionStore ?: return
            cooldownSessionStore = store
            fun toWallTime(deadline: Long): Long = if (deadline > 0L) nowWall + deadline - nowElapsed else 0L
            // 临时手动许可不能在重启后变成无限放行；持久化仍保留完整的客户端熔断截止。
            val persistedUntil = if (challengeCircuitManualProbeArmed) {
                maxOf(rateLimitedUntil, challengeCircuitOpenUntil)
            } else {
                rateLimitedUntil
            }
            store.setRateLimitCooldownState(SessionStore.RateLimitCooldownState(
                untilWallMs = toWallTime(persistedUntil),
                serverUntilWallMs = toWallTime(serverRateLimitedUntil),
                challengeCircuitUntilWallMs = toWallTime(challengeCircuitOpenUntil),
                lastManualProbeWallMs = if (challengeCircuitNextManualProbeAt > 0L) {
                    toWallTime(challengeCircuitNextManualProbeAt) - CHALLENGE_CIRCUIT_MANUAL_PROBE_INTERVAL_MS
                } else {
                    0L
                },
                cfChallenge = rateLimitedByCfChallenge,
                probeRequired = rateLimitProbeRequired,
            ))
        }

        /**
         * 服务端截止时间与客户端轮次分开处理：只要 Retry-After 指向未来且晚于现有截止时间，就延长冷却。
         * 只更新截止时间并要求到期探针，不触碰在途探针的所有权。
         */
        private fun extendServerDeadlineLocked(
            serverUntil: Long,
            nowElapsed: Long,
            nowWall: Long,
            cfChallenge: Boolean,
            sessionStore: SessionStore?,
        ): Boolean {
            if (serverUntil <= nowElapsed || serverUntil <= serverRateLimitedUntil) return false
            val wasActive = rateLimitedUntil > nowElapsed
            serverRateLimitedUntil = serverUntil
            rateLimitedByCfChallenge = if (wasActive) rateLimitedByCfChallenge && cfChallenge else cfChallenge
            rateLimitedUntil = maxOf(rateLimitedUntil, serverUntil)
            rateLimitProbeRequired = true
            rateLimitRecoveryUntil = 0L
            rateLimitDeadlineVersion++
            if (activeCooldownRound < 0L) activeCooldownRound = rateLimitRound
            persistRateLimitCooldownLocked(sessionStore, nowElapsed, nowWall)
            return true
        }

        private fun classifyCooldownDecisionLocked(
            nowElapsed: Long,
            requestRound: Long,
            requestGeneration: Long,
            sessionStore: SessionStore?,
        ): CooldownSlotDecision {
            val currentGen = sessionStore?.sessionGeneration ?: -1L
            // 跨会话或旧轮次的迟到响应不再推高客户端档位，但其 Retry-After 仍代表服务端真实要求，交由 StaleRound 只更新截止时间。
            if (sessionStore != null && requestGeneration >= 0L && requestGeneration != currentGen) {
                return CooldownSlotDecision.StaleRound
            }
            if (requestRound >= 0L) {
                if (requestRound == activeCooldownRound) {
                    return CooldownSlotDecision.SameRoundActiveOrLate
                }
                if (requestRound < rateLimitRound) {
                    return CooldownSlotDecision.StaleRound
                }
                if (nowElapsed < rateLimitedUntil && activeCooldownRound >= 0L) {
                    return CooldownSlotDecision.SameRoundActiveOrLate
                }
                return CooldownSlotDecision.NewRound
            }
            return if (nowElapsed < rateLimitedUntil) {
                CooldownSlotDecision.SameRoundActiveOrLate
            } else {
                CooldownSlotDecision.NewRound
            }
        }

        fun currentRateLimitRound(): Long = synchronized(rateLimitLock) { rateLimitRound }

        fun isSilentRevalidating(): Boolean = synchronized(silentRevalidateFlightLock) {
            inFlightSilentRevalidate?.isCompleted == false
        }

        fun isClearanceRecovering(sessionStore: SessionStore? = null): Boolean =
            isSilentRevalidating() || sessionStore?.isClearanceRecoveryInProgress() == true

        internal fun currentGetRevalidateCooldownEpoch(): Long =
            synchronized(getRevalidateCooldownLock) { getRevalidateCooldownEpoch }

        private fun blockGetRevalidate(durationMs: Long, startedEpoch: Long): Boolean {
            val written = synchronized(getRevalidateCooldownLock) {
                if (startedEpoch != getRevalidateCooldownEpoch) return@synchronized false
                getRevalidateBlockedUntil =
                    maxOf(getRevalidateBlockedUntil, SystemClock.elapsedRealtime() + durationMs)
                true
            }
            if (!written) {
                org.linuxdo.android.net.NetDiagnostics.log("静默补签失败发生在网络切换前，不写入冷却")
            }
            return written
        }

        /**
         * [networkChanged] 仅在外部网络或用户网络设置变化时为 true。
         * 补签自身换 DoH、票据换新只清零：否则补签换线后仍失败时写不进冷却，会反复重试。
         */
        fun clearGetRevalidateCooldown(reason: String? = null, networkChanged: Boolean = false) {
            val prev = synchronized(getRevalidateCooldownLock) {
                if (networkChanged) getRevalidateCooldownEpoch++
                getRevalidateBlockedUntil.also { getRevalidateBlockedUntil = 0L }
            }
            if (reason != null && prev > SystemClock.elapsedRealtime()) {
                org.linuxdo.android.net.NetDiagnostics.log("已重置 GET 静默补签冷却 ($reason)")
            }
        }

        fun isRateLimitCoolingDown(): Boolean = rateLimitRemainingMs() > 0L

        /** 是否处于源站/非挑战类的真实业务 429 限流冷却中。 */
        fun isNonChallengeRateLimitCoolingDown(): Boolean = synchronized(rateLimitLock) {
            (rateLimitedUntil - SystemClock.elapsedRealtime()) > 0L && !rateLimitedByCfChallenge
        }

        /** 当前是否仅处于 CF 质询型 429 冷却中；补签不会提前解除后台冷却。 */
        fun isChallengeOnlyRateLimitCoolingDown(): Boolean = synchronized(rateLimitLock) {
            (rateLimitedUntil - SystemClock.elapsedRealtime()) > 0L && rateLimitedByCfChallenge
        }

        fun challengeOnlyRateLimitRemainingMs(): Long = synchronized(rateLimitLock) {
            val now = SystemClock.elapsedRealtime()
            expireManualProbeLocked(now)
            if (rateLimitedByCfChallenge) (rateLimitedUntil - now).coerceAtLeast(0L) else 0L
        }

        fun rateLimitRemainingMs(): Long = synchronized(rateLimitLock) {
            val now = SystemClock.elapsedRealtime()
            expireManualProbeLocked(now)
            (rateLimitedUntil - now).coerceAtLeast(0L)
        }

        fun enterRateLimitCooldown(
            path: String,
            retryAfterSeconds: Long? = null,
            sessionStore: SessionStore? = null,
            cfChallenge: Boolean = false,
            requestRound: Long = -1L,
            requestGeneration: Long = -1L,
            receivedAtElapsedMs: Long = 0L,
        ): Long {
            val nowElapsed = SystemClock.elapsedRealtime()
            lastMainSiteChallengeAtElapsed = nowElapsed
            val originElapsed = if (receivedAtElapsedMs in 1L..nowElapsed) receivedAtElapsedMs else nowElapsed
            val nowWall = System.currentTimeMillis()
            val retryAfterMs = retryAfterSeconds?.takeIf { it > 0L }?.coerceIn(1L, 86_400L)?.times(1_000L) ?: 0L
            var shouldNotifyQuota = false
            val remaining = synchronized(rateLimitLock) {
                val serverUntil = if (retryAfterMs > 0L) originElapsed + retryAfterMs else 0L
                when (classifyCooldownDecisionLocked(nowElapsed, requestRound, requestGeneration, sessionStore)) {
                    CooldownSlotDecision.StaleRound,
                    CooldownSlotDecision.SameRoundActiveOrLate -> {
                        consumeEarlyManualProbeAttemptLocked(requestRound, nowElapsed)
                        if (nowElapsed < rateLimitedUntil) {
                            rateLimitedByCfChallenge = rateLimitedByCfChallenge && cfChallenge
                        }
                        if (extendServerDeadlineLocked(serverUntil, nowElapsed, nowWall, cfChallenge, sessionStore)) {
                            shouldNotifyQuota = true
                        }
                        val wasOwner = requestRound > 0L && rateLimitProbeOwner == requestRound
                        releaseProbeOwnerLocked(requestRound)
                        // 仅当本次正是熔断手动探针自身（或无轮次外部 429）遇非挑战 429 时撤销放行；迟到旧轮次响应不得干扰在途手动探针。
                        if (wasOwner || requestRound < 0L) {
                            disarmManualProbeLocked(nowElapsed)
                        }
                        (rateLimitedUntil - nowElapsed).coerceAtLeast(0L)
                    }
                    CooldownSlotDecision.NewRound -> {
                        manualCooldownProbeRound = -1L
                        lastManualCooldownProbeAt = 0L
                        val wasActive = rateLimitedUntil > nowElapsed
                        rateLimitedByCfChallenge = if (wasActive) {
                            rateLimitedByCfChallenge && cfChallenge
                        } else {
                            cfChallenge
                        }
                        val targetUntil = if (retryAfterMs > 0L) {
                            maxOf(nowElapsed, originElapsed + retryAfterMs)
                        } else {
                            nowElapsed + RATE_LIMIT_COOLDOWN_MS
                        }
                        serverRateLimitedUntil = maxOf(serverRateLimitedUntil, serverUntil)
                        rateLimitedUntil = maxOf(rateLimitedUntil, targetUntil)
                        activeCooldownRound = if (requestRound >= 0L) requestRound else rateLimitRound
                        rateLimitProbeRequired = true
                        rateLimitRecoveryUntil = 0L
                        rateLimitDeadlineVersion++
                        // 只有探针自己的 429 才能交还探针；无轮次的外部 429 保留在途探针，由版本号阻止它解除新冷却。
                        releaseProbeOwnerLocked(requestRound)
                        disarmManualProbeLocked(nowElapsed)
                        val rem = (rateLimitedUntil - nowElapsed).coerceAtLeast(0L)
                        persistRateLimitCooldownLocked(sessionStore, nowElapsed, nowWall)
                        shouldNotifyQuota = rem > 0L
                        rem
                    }
                }
            }
            if (shouldNotifyQuota && remaining > 0L) {
                ApiQuotaPool.onServerRateLimited(remaining, cfChallenge)
            }
            return remaining
        }

        /** 主站 429 + cf-mitigated=challenge 的连续命中档位；2xx 逐步恢复或长时间无命中后清零。 */
        private var challenge429Streak = 0
        private var lastChallenge429At = 0L
        private var lastChallenge429StepDownAt = 0L
        /** 最近一次冷却被到期探针证实已恢复的时间。 */
        private var lastChallengeRecoveredAt = 0L
        /** 当前连续 429 周期内是否已经历过一次未恢复重试（首次重撞不计入熔断，连续多次完整冷却仍未恢复才触发熔断兜底）。 */
        private var tailExtensionUsed = false

        /**
         * 挑战型 429 熔断：[CHALLENGE_CIRCUIT_WINDOW_MS] 内命中 [CHALLENGE_CIRCUIT_THRESHOLD] 次即熔断
         * [CHALLENGE_CIRCUIT_OPEN_MS]。熔断期间全部自动请求停发，只有用户手动重试（每分钟一次）能放行单个前台探针；
         * 探针成功才解除熔断，并进入更长的低速恢复期。以下字段均受 [rateLimitLock] 保护。
         */
        private val challengeHitTimes = ArrayDeque<Long>()
        private var challengeCircuitOpenUntil = 0L
        private var challengeCircuitNextManualProbeAt = 0L
        private var challengeCircuitManualProbeArmed = false
        /** 手动放行的有效期：到期仍没有探针在途（如列表加载被去重跳过）则撤销放行，恢复熔断冷却。 */
        private var challengeCircuitManualProbeArmedUntil = 0L
        private val challengeCircuitUntilFlow = kotlinx.coroutines.flow.MutableStateFlow(0L)

        /** 熔断截止时间（elapsedRealtime，0 表示未熔断），供界面横幅订阅。 */
        val challengeCircuitUntil: kotlinx.coroutines.flow.StateFlow<Long> get() = challengeCircuitUntilFlow

        /**
         * 速率型 429 挑战进入递增冷却（60s → 90s → 180s → 300s），不判废凭据、不弹验证页，也不换线。
         * 同轮次并发/重复处理合并计为一次且不重算倒计时；返回冷却毫秒、当前档位与本次是否刚触发熔断。
         */
        internal fun enterChallenge429Cooldown(
            path: String,
            retryAfterSeconds: Long?,
            sessionStore: SessionStore?,
            requestRound: Long = -1L,
            requestGeneration: Long = -1L,
            receivedAtElapsedMs: Long = 0L,
        ): Challenge429CooldownResult {
            val nowElapsed = SystemClock.elapsedRealtime()
            lastMainSiteChallengeAtElapsed = nowElapsed
            val originElapsed = if (receivedAtElapsedMs in 1L..nowElapsed) receivedAtElapsedMs else nowElapsed
            val nowWall = System.currentTimeMillis()
            val retryAfterMs = retryAfterSeconds?.takeIf { it > 0L }?.coerceAtMost(86_400L)?.times(1_000L) ?: 0L
            var shouldNotifyQuota = false
            var postOAuthChallengeSince: Long? = null
            val outcome = synchronized(rateLimitLock) {
                val serverUntil = if (retryAfterMs > 0L) originElapsed + retryAfterMs else 0L
                when (classifyCooldownDecisionLocked(nowElapsed, requestRound, requestGeneration, sessionStore)) {
                    CooldownSlotDecision.StaleRound,
                    CooldownSlotDecision.SameRoundActiveOrLate -> {
                        val wasEarlyProbe = consumeEarlyManualProbeAttemptLocked(requestRound, nowElapsed)
                        if (extendServerDeadlineLocked(serverUntil, nowElapsed, nowWall, cfChallenge = true, sessionStore)) {
                            shouldNotifyQuota = true
                        }
                        releaseProbeOwnerLocked(requestRound)
                        Challenge429CooldownResult(
                            remainingMs = (rateLimitedUntil - nowElapsed).coerceAtLeast(0L),
                            streak = activeCooldownStreak.coerceAtLeast(1),
                            tripCircuit = false,
                            earlyProbeRetry = wasEarlyProbe && nowElapsed < rateLimitedUntil,
                        )
                    }
                    CooldownSlotDecision.NewRound -> {
                        manualCooldownProbeRound = -1L
                        lastManualCooldownProbeAt = 0L
                        // 上一轮冷却已被探针证实恢复、且平稳度过恢复期：这次是新的独立触发（例如又一次子站授权），
                        // 档位与熔断计数从头算，不能沿用上一轮直接拉长到 60 秒以上；恢复期内再撞才说明冷却不够，继续升档。
                        val recoveredSinceLastHit = lastChallengeRecoveredAt > lastChallenge429At &&
                            nowElapsed - lastChallengeRecoveredAt >= RATE_LIMIT_RECOVERY_MS
                        if (nowElapsed - lastChallenge429At > CHALLENGE_429_STREAK_RESET_MS || recoveredSinceLastHit) {
                            challenge429Streak = 0
                            tailExtensionUsed = false
                            if (challengeCircuitOpenUntil <= 0L) challengeHitTimes.clear()
                        }
                        val unrecoveredSinceLastHit = challenge429Streak > 0 && lastChallengeRecoveredAt <= lastChallenge429At
                        postOAuthChallengeSince = takePostOAuthOutcomeLocked(nowElapsed)
                        lastChallenge429At = nowElapsed
                        var recordHitForCircuit = true
                        val step = if (unrecoveredSinceLastHit) {
                            // 上一轮冷却后仍未通过 2xx 探针证实恢复：保持当前档位继续整段静默（例如维持 60s），绝不误升档到 90s/180s。
                            // 首次未恢复重撞不计熔断；若连续多次完整冷却仍撞墙，再计入熔断以防真 IP 长期封禁无限撞击。
                            recordHitForCircuit = tailExtensionUsed
                            tailExtensionUsed = true
                            CHALLENGE_429_STEPS_MS[(challenge429Streak - 1).coerceIn(0, CHALLENGE_429_STEPS_MS.lastIndex)]
                        } else {
                            tailExtensionUsed = false
                            val picked = CHALLENGE_429_STEPS_MS[challenge429Streak.coerceAtMost(CHALLENGE_429_STEPS_MS.lastIndex)]
                            challenge429Streak = (challenge429Streak + 1).coerceAtMost(CHALLENGE_429_STEPS_MS.size)
                            picked
                        }
                        activeCooldownRound = if (requestRound >= 0L) requestRound else rateLimitRound
                        activeCooldownStreak = challenge429Streak

                        var tripCircuit = false
                        if (recordHitForCircuit) {
                            // 熔断判定：窗口内多次命中，或熔断尚未被成功探针解除（含手动探针再次被挑战）时，重新熔断整段时长。
                            challengeHitTimes.addLast(nowElapsed)
                            while (challengeHitTimes.isNotEmpty() && nowElapsed - challengeHitTimes.first() > CHALLENGE_CIRCUIT_WINDOW_MS) {
                                challengeHitTimes.removeFirst()
                            }
                            val circuitWasOpen = challengeCircuitOpenUntil > 0L &&
                                nowElapsed - challengeCircuitOpenUntil < CHALLENGE_429_STREAK_RESET_MS
                            tripCircuit = circuitWasOpen || challengeHitTimes.size >= CHALLENGE_CIRCUIT_THRESHOLD
                            challengeCircuitManualProbeArmed = false
                            challengeCircuitManualProbeArmedUntil = 0L
                            if (tripCircuit) {
                                challengeCircuitOpenUntil = nowElapsed + CHALLENGE_CIRCUIT_OPEN_MS
                                challengeCircuitUntilFlow.value = challengeCircuitOpenUntil
                            }
                        } else {
                            challengeCircuitManualProbeArmed = false
                            challengeCircuitManualProbeArmedUntil = 0L
                        }

                        val wasActive = rateLimitedUntil > nowElapsed
                        rateLimitedByCfChallenge = if (wasActive) rateLimitedByCfChallenge else true
                        serverRateLimitedUntil = maxOf(serverRateLimitedUntil, serverUntil)
                        val targetUntil = maxOf(nowElapsed + step, serverUntil, if (tripCircuit) challengeCircuitOpenUntil else 0L)
                        rateLimitedUntil = maxOf(rateLimitedUntil, targetUntil)
                        rateLimitProbeRequired = true
                        rateLimitRecoveryUntil = 0L
                        rateLimitDeadlineVersion++
                        releaseProbeOwnerLocked(requestRound)
                        val rem = (rateLimitedUntil - nowElapsed).coerceAtLeast(0L)
                        persistRateLimitCooldownLocked(sessionStore, nowElapsed, nowWall)
                        shouldNotifyQuota = rem > 0L
                        Challenge429CooldownResult(rem, activeCooldownStreak, tripCircuit)
                    }
                }
            }
            if (shouldNotifyQuota && outcome.remainingMs > 0L) {
                ApiQuotaPool.onServerRateLimited(outcome.remainingMs, cfChallenge = true)
            }
            postOAuthChallengeSince?.let {
                org.linuxdo.android.net.NetDiagnostics.log("[授权后校准] 子站授权完成后第 ${it / 1_000L}s 的首个主站结果: 被挑战 ($path)")
            }
            return outcome
        }

        private fun onMainSiteGetSucceeded(ticket: GetSlotTicket, sessionStore: SessionStore?) {
            val now = SystemClock.elapsedRealtime()
            synchronized(rateLimitLock) {
                val currentGen = sessionStore?.sessionGeneration ?: -1L
                val isStaleGeneration = sessionStore != null &&
                    ticket.sessionGeneration >= 0L &&
                    ticket.sessionGeneration != currentGen
                if (!isStaleGeneration) {
                    lastMainSiteSuccessAtElapsed = now
                    backgroundChallengeQuietUntil = 0L
                    takePostOAuthOutcomeLocked(now)?.let {
                        org.linuxdo.android.net.NetDiagnostics.log("[授权后校准] 子站授权完成后第 ${it / 1_000L}s 的首个主站结果: 成功")
                    }
                }
                if (ticket.isProbe && rateLimitProbeOwner == ticket.round) {
                    val isEarlyManualProbe = ticket.round > 0L && ticket.round == manualCooldownProbeRound
                    manualCooldownProbeRound = -1L
                    releaseProbeOwnerLocked(ticket.round)
                    // 跨账号/旧会话探针完成时必须先归还探针锁，再保留当前会话的探针验证要求。
                    if (isStaleGeneration) {
                        disarmManualProbeLocked(now)
                        return
                    }
                    // 探针在途期间若有迟到 429 延长了截止时间，本次成功只交还探针，不解除新一段冷却后的探针要求。
                    val blockedByDeadline = ticket.deadlineVersion != rateLimitDeadlineVersion ||
                        if (isEarlyManualProbe) now < serverRateLimitedUntil
                        else now < maxOf(rateLimitedUntil, serverRateLimitedUntil)
                    if (blockedByDeadline) {
                        disarmManualProbeLocked(now)
                        return
                    }
                    rateLimitedUntil = 0L
                    serverRateLimitedUntil = 0L
                    rateLimitedByCfChallenge = false
                    lastManualCooldownProbeAt = 0L
                    rateLimitProbeRequired = false
                    activeCooldownRound = -1L
                    activeCooldownStreak = -1
                    rateLimitRound++
                    lastChallengeRecoveredAt = now
                    val circuitWasOpen = challengeCircuitOpenUntil > 0L
                    if (circuitWasOpen) {
                        challengeCircuitOpenUntil = 0L
                        challengeCircuitManualProbeArmed = false
                        challengeCircuitManualProbeArmedUntil = 0L
                        challengeHitTimes.clear()
                        challengeCircuitUntilFlow.value = 0L
                        ApiQuotaPool.onMainSiteCircuitRecovered(CHALLENGE_CIRCUIT_RECOVERY_MS)
                    }
                    rateLimitRecoveryUntil = now + if (circuitWasOpen) CHALLENGE_CIRCUIT_RECOVERY_MS else RATE_LIMIT_RECOVERY_MS
                    // 探针刚通过时不立即降档 challenge429Streak，防止低速恢复期内再撞 429 时又从最低档(30s)起步；
                    // 待恢复期平稳结束后，再按 CHALLENGE_429_STEP_DOWN_INTERVAL_MS 逐级退档。
                    lastChallenge429StepDownAt = now
                    persistRateLimitCooldownLocked(sessionStore)
                } else if (
                    !isStaleGeneration &&
                    !ticket.isProbe &&
                    activeCooldownRound < 0L &&
                    now >= rateLimitedUntil &&
                    now >= rateLimitRecoveryUntil &&
                    ticket.round == rateLimitRound &&
                    challenge429Streak > 0 &&
                    now - lastChallenge429StepDownAt >= CHALLENGE_429_STEP_DOWN_INTERVAL_MS &&
                    now - lastChallenge429At >= CHALLENGE_429_STEP_DOWN_INTERVAL_MS
                ) {
                    challenge429Streak = (challenge429Streak - 1).coerceAtLeast(0)
                    lastChallenge429StepDownAt = now
                }
            }
        }

        private fun releaseGetProbeIfAborted(ticket: GetSlotTicket) {
            if (!ticket.isProbe) return
            releaseGetProbeForRound(ticket.round)
        }

        /** 探针未成功结算（中止、超时、403/5xx、取消）时交还；若它是熔断期的手动探针，一并撤销放行并恢复熔断冷却。 */
        fun releaseGetProbeForRound(round: Long) {
            val disarmed = synchronized(rateLimitLock) {
                val wasOwner = round > 0L && rateLimitProbeOwner == round
                if (wasOwner && round == manualCooldownProbeRound) {
                    manualCooldownProbeRound = -1L
                }
                releaseProbeOwnerLocked(round)
                wasOwner && disarmManualProbeLocked(SystemClock.elapsedRealtime())
            }
            if (disarmed) {
                org.linuxdo.android.net.NetDiagnostics.log("熔断期手动探测未成功完成，已撤销放行并恢复熔断冷却")
            }
        }

        /** 归还恢复期在途计数；每张票据只在请求真正结束时调用一次。 */
        private fun releaseInFlight(ticket: GetSlotTicket) {
            if (!ticket.countsInFlight) return
            synchronized(rateLimitLock) { mainSiteInFlight = (mainSiteInFlight - 1).coerceAtLeast(0) }
        }

        fun stepDownChallenge429Streak() {
            val now = SystemClock.elapsedRealtime()
            synchronized(rateLimitLock) {
                if (
                    activeCooldownRound < 0L &&
                    now >= rateLimitedUntil &&
                    now >= rateLimitRecoveryUntil &&
                    challenge429Streak > 0 &&
                    now - lastChallenge429StepDownAt >= CHALLENGE_429_STEP_DOWN_INTERVAL_MS &&
                    now - lastChallenge429At >= CHALLENGE_429_STEP_DOWN_INTERVAL_MS
                ) {
                    challenge429Streak = (challenge429Streak - 1).coerceAtLeast(0)
                    lastChallenge429StepDownAt = now
                }
            }
        }

        fun resetChallenge429Streak() {
            synchronized(rateLimitLock) {
                challenge429Streak = 0
                activeCooldownStreak = -1
            }
        }

        fun clearRateLimitCooldown(sessionStore: SessionStore? = null) {
            synchronized(rateLimitLock) {
                val now = SystemClock.elapsedRealtime()
                val hadCircuit = challengeCircuitOpenUntil > 0L
                backgroundChallengeQuietUntil = 0L
                serverRateLimitedUntil = serverRateLimitedUntil.takeIf { it > now } ?: 0L
                rateLimitedUntil = serverRateLimitedUntil
                rateLimitedByCfChallenge = false
                activeCooldownRound = -1L
                activeCooldownStreak = -1
                rateLimitProbeRequired = serverRateLimitedUntil > 0L
                rateLimitProbeOwner = 0L
                manualCooldownProbeRound = -1L
                lastManualCooldownProbeAt = 0L
                rateLimitRecoveryUntil = if (hadCircuit) maxOf(now, serverRateLimitedUntil) + RATE_LIMIT_RECOVERY_MS else 0L
                rateLimitDeadlineVersion++
                rateLimitRound++
                challengeHitTimes.clear()
                challengeCircuitOpenUntil = 0L
                challengeCircuitNextManualProbeAt = 0L
                challengeCircuitManualProbeArmed = false
                challengeCircuitManualProbeArmedUntil = 0L
                challengeCircuitUntilFlow.value = 0L
                if (hadCircuit) ApiQuotaPool.onMainSiteCircuitRecovered(rateLimitRecoveryUntil - now)
                persistRateLimitCooldownLocked(sessionStore)
            }
        }

        /**
         * 撤销熔断期的手动放行：熔断仍在有效期内时把冷却恢复到熔断截止，并保留单探针要求。
         * 返回是否确有放行被撤销。调用方必须持有 [rateLimitLock]。
         */
        private fun disarmManualProbeLocked(now: Long): Boolean {
            if (!challengeCircuitManualProbeArmed) return false
            challengeCircuitManualProbeArmed = false
            challengeCircuitManualProbeArmedUntil = 0L
            val enforcedUntil = maxOf(challengeCircuitOpenUntil, serverRateLimitedUntil)
            if (enforcedUntil > now) {
                rateLimitedUntil = maxOf(rateLimitedUntil, enforcedUntil)
                rateLimitProbeRequired = true
                rateLimitRecoveryUntil = 0L
                rateLimitDeadlineVersion++
            }
            persistRateLimitCooldownLocked()
            return true
        }

        /** 放行到期仍没有探针在途时自动撤销（惰性检查，挂在各冷却查询入口）。调用方必须持有 [rateLimitLock]。 */
        private fun expireManualProbeLocked(now: Long) {
            if (challengeCircuitManualProbeArmed && rateLimitProbeOwner == 0L && now >= challengeCircuitManualProbeArmedUntil) {
                disarmManualProbeLocked(now)
            }
        }

        fun challengeCircuitRemainingMs(): Long = synchronized(rateLimitLock) {
            if (challengeCircuitOpenUntil <= 0L) 0L
            else (challengeCircuitOpenUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        }

        /**
         * 熔断期内的用户手动重试：每 [CHALLENGE_CIRCUIT_MANUAL_PROBE_INTERVAL_MS] 最多放行一次。
         * 放行时解除当前冷却但保留单探针要求，且探针只允许前台请求领取（后台任务不能抢走这次放行）。
         * 返回 0 表示已放行或当前未熔断；大于 0 为还需等待的毫秒数。
         */
        fun armChallengeCircuitManualProbe(): Long = synchronized(rateLimitLock) {
            val now = SystemClock.elapsedRealtime()
            expireManualProbeLocked(now)
            if (challengeCircuitOpenUntil <= 0L || now >= challengeCircuitOpenUntil) return@synchronized 0L
            val serverWait = (serverRateLimitedUntil - now).coerceAtLeast(0L)
            if (serverWait > 0L) return@synchronized serverWait
            val wait = challengeCircuitNextManualProbeAt - now
            if (wait > 0L) return@synchronized wait
            // 极少数场景下超过 60 秒仍有上一条探针在途：让用户稍候，避免重复放行或漏弹提示。
            if (challengeCircuitManualProbeArmed) return@synchronized 1_000L
            challengeCircuitNextManualProbeAt = now + CHALLENGE_CIRCUIT_MANUAL_PROBE_INTERVAL_MS
            challengeCircuitManualProbeArmed = true
            challengeCircuitManualProbeArmedUntil = now + CHALLENGE_CIRCUIT_MANUAL_PROBE_ARM_MS
            rateLimitedUntil = now
            rateLimitProbeRequired = true
            rateLimitRecoveryUntil = 0L
            rateLimitDeadlineVersion++
            persistRateLimitCooldownLocked()
            0L
        }

        /** 429 响应体是 CF 质询页（Just a moment）而非 Discourse 的 JSON 限流提示。 */
        fun isCfChallengeBody(body: String, contentType: String? = null): Boolean =
            ChallengeDetector.hasChallengeMarkers(body, contentType)

        /** Discourse 源站明确返回业务未登录（而非权限不足或风控）。 */
        private fun isNotLoggedIn403(body: String): Boolean {
            val payload = runCatching { org.json.JSONObject(body) }.getOrNull() ?: return false
            if (payload.optString("error_type").equals("not_logged_in", ignoreCase = true)) return true
            val errors = payload.optJSONArray("errors") ?: return false
            return (0 until errors.length()).any { index ->
                val message = errors.optString(index)
                message.contains("您需要登录才能执行此操作") ||
                    message.contains("You need to be logged in", ignoreCase = true)
            }
        }
        const val MAX_RETRIES = 2
        const val BACKOFF_BASE_MS = 1_000L
        /** 无明确只读触发路径时（如写请求或阅读同步触发验证）回退使用的轻量会话接口。 */
        const val DEFAULT_VERIFY_PROBE_PATH = "/session/current.json"
        private const val VERIFY_PROBE_TIMEOUT_MS = 5_000L
        /** 登录前 CF 闸门复用启动后本就要刷新的通知读取请求。 */
        const val LOGIN_CF_GATE_PATH = "/notifications.json?recent=true&limit=50&silent=true"
        /** 前台请求遇到 429 时允许静默自动等待重放的最大秒数（对齐 fluxdo）。 */
        const val AUTO_RETRY_MAX_WAIT_SECONDS = 15L
        /** 前台请求在冷却 / 授权后静默窗口内最多原地等待的时长：不超过就显示加载中、到点再发，超过才快速提示冷却。 */
        private const val FOREGROUND_GATE_MAX_WAIT_MS = 15_000L
        /** 子站 OAuth 完成后主站后台自动轮询退让时长（前台浏览不受影响，与 FluxDO 一致按 Host 解耦）。 */
        private const val POST_OAUTH_QUIET_MS = 30_000L
        /** 连续两次手动子站授权间的最小安全间隔（配合全局区域预算限速）。 */
        private const val SUBSITE_OAUTH_TURN_GAP_MS = 10_000L
        /** 拿到 code 后回调收尾的最长计时；正常几秒内就会结算，超过视为残留，防止主站被永久静默。 */
        private const val SUBSITE_AUTH_CRITICAL_MAX_MS = 60_000L
        /** 授权后多久内的首个主站结果计入校准诊断。 */
        private const val POST_OAUTH_OUTCOME_TRACK_MS = 3 * 60_000L
        /** 429 后后台任务默认静默退让时长（无 Retry-After 提示时的兜底值）。 */
        const val RATE_LIMIT_COOLDOWN_MS = 10_000L
        /** 进程重启后恢复已持久化的服务端 Retry-After 冷却上限（24 小时），避免截断长冷却。 */
        private const val MAX_PERSISTED_COOLDOWN_MS = 86_400_000L
        /** 速率型 429 挑战的递增冷却档位；首档对齐 CF 60s 惩罚窗，挑战期间不发提前探针，满 45s 后前台点击直接转圈等到点发出。 */
        private val CHALLENGE_429_STEPS_MS = longArrayOf(60_000L, 90_000L, 180_000L, 300_000L)
        /** 挑战型 429 普通冷却期（非熔断）允许前台每 15s 发起一次无惩罚提前探测。 */
        private const val CHALLENGE_429_MANUAL_PROBE_INTERVAL_MS = 15_000L
        /** 超过该时长无新的 429 挑战，档位从头计。 */
        private const val CHALLENGE_429_STREAK_RESET_MS = 10 * 60_000L
        /** 连续 429 档位成功恢复时，每级至少间隔该时长后再向下退档，避免并发 2xx 瞬间清零。 */
        private const val CHALLENGE_429_STEP_DOWN_INTERVAL_MS = 60_000L
        /** 挑战型 429 熔断：统计窗口、触发次数、熔断时长、手动重试最小间隔与解除后的低速恢复期。 */
        const val CHALLENGE_CIRCUIT_WINDOW_MS = 5 * 60_000L
        const val CHALLENGE_CIRCUIT_THRESHOLD = 3
        const val CHALLENGE_CIRCUIT_OPEN_MS = 10 * 60_000L
        const val CHALLENGE_CIRCUIT_MANUAL_PROBE_INTERVAL_MS = 60_000L
        private const val CHALLENGE_CIRCUIT_MANUAL_PROBE_ARM_MS = 30_000L
        private const val CHALLENGE_CIRCUIT_RECOVERY_MS = 60_000L
        /** 探针通过后的低速恢复期时长、并发上限与相邻放行间隔。 */
        private const val RATE_LIMIT_RECOVERY_MS = 20_000L
        private const val RATE_LIMIT_RECOVERY_MAX_IN_FLIGHT = 1
        private const val RATE_LIMIT_RECOVERY_SPACING_MS = 1_000L
        /** 到期探针或静默补签在途时，前台请求让行轮询间隔。 */
        private const val PROBE_WAIT_POLL_MS = 150L
        /** 到期探针或静默补签在途时，后台请求的轻退避提示。 */
        private const val PROBE_WAIT_BACKOFF_MS = 2_000L
        /** timings 遇 429 挑战时仅自身熔断的时长（不写主站全局冷却）。 */
        private const val TIMINGS_CHALLENGE_429_FUSE_MS = 60_000L
        /** timings 遇普通 429 且无 Retry-After 时的自身熔断时长。 */
        private const val TIMINGS_RATE_LIMIT_FUSE_MS = 30_000L

        const val KEY_BLOCKED_USERS = "local_blocked_users_json"

        /** 通知分区一次加载的目标条数。 */
        const val PAGE_TARGET = 20

        /** 单次扫描服务端通知流的条数。取大一些,低频类型才不至于每页只命中一两条。 */
        const val NOTIFICATION_SCAN_LIMIT = 60

        /** 单次加载最多往前扫几轮,避免某一类通知很久没有时无限翻页。 */
        const val MAX_SCAN_ROUNDS = 5

        /** 阅读进度上报的时长边界(毫秒)。服务端会按批次封顶,客户端先规整一遍免得被整条丢弃。 */
        const val MAX_POST_TIME_MS = 60_000L
        const val MAX_TOPIC_TIME_MS = 30 * 60 * 1_000L

        private fun nextCooldownOrProbeWaitMsLocked(
            isMainSite: Boolean,
            present: Boolean,
            allowClaimProbe: Boolean = true,
            sessionStore: SessionStore? = null,
        ): Long {
            val now = SystemClock.elapsedRealtime()
            var oauthQuiet = 0L
            val remaining = synchronized(rateLimitLock) {
                expireManualProbeLocked(now)
                val earlyManualReady = canClaimEarlyChallengeManualProbeLocked(isMainSite, present, now, allowClaimProbe)
                val earlyManualInFlight = isEarlyManualProbeInFlightLocked(isMainSite)
                oauthQuiet = if (isMainSite && !present) postOAuthQuietRemainingLocked(now) else 0L
                val rem = maxOf(
                    if (isMainSite) (rateLimitedUntil - now).coerceAtLeast(0L) else 0L,
                    // 子站授权窗口只让后台自动请求礼让，前台浏览不受影响；挑战后台静默窗口同样只拦后台
                    oauthQuiet,
                    if (isMainSite && !present) backgroundChallengeQuietRemainingLocked(now) else 0L,
                )
                when {
                    rem > 0L && !earlyManualReady -> if (earlyManualInFlight && present) -1L else rem
                    isMainSite && rateLimitProbeRequired && (rateLimitProbeOwner != 0L || !allowClaimProbe) -> -1L // 已有单条到期探针在途
                    isMainSite && recoveryWaitMsLocked(now) > 0L -> -1L // 低速恢复期：单并发 + 放大间隔
                    else -> 0L
                }
            }
            if (remaining > 0L) {
                if (!present) {
                    throw RateLimitException(remaining)
                }
                if (!isMainSite) return 0L
                // 不超过上限就原地等待（界面显示加载中），到点作为首个请求发出；超过才提示用户稍后重试。
                if (remaining > FOREGROUND_GATE_MAX_WAIT_MS) {
                    throw foregroundGateLimit(remaining, oauthQuiet)
                }
                return minOf(remaining, 500L)
            }
            if (remaining < 0L) {
                if (!present) throw RateLimitException(PROBE_WAIT_BACKOFF_MS)
                return PROBE_WAIT_POLL_MS
            }
            if (isMainSite && isClearanceRecovering(sessionStore)) {
                if (!present) throw RateLimitException(PROBE_WAIT_BACKOFF_MS)
                return PROBE_WAIT_POLL_MS
            }
            return 0L
        }

        private fun checkVerificationFreezeTimeout(
            startedAt: Long,
            sessionStore: SessionStore?,
        ): Long {
            val recoveryBlocking = sessionStore?.isClearanceRecoveryInProgress() == true &&
                !isSilentRevalidating() &&
                !isRateLimitCoolingDown()
            if (!recoveryBlocking) return 0L
            val now = SystemClock.elapsedRealtime()
            if (startedAt <= 0L) return now
            if (now - startedAt >= FOREGROUND_GATE_MAX_WAIT_MS) {
                throw RateLimitException(
                    PROBE_WAIT_BACKOFF_MS,
                    detail = if (sessionStore?.verificationRequired == true) {
                        "安全验证进行中，请完成验证后重试"
                    } else {
                        "安全凭据恢复中，请稍后重试"
                    },
                )
            }
            return startedAt
        }

        private suspend fun awaitGetCooldownOrProbeGate(
            isMainSite: Boolean,
            present: Boolean,
            allowClaimProbe: Boolean = true,
            sessionStore: SessionStore? = null,
        ) {
            var verifyWaitStartedAt = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val waitMs = nextCooldownOrProbeWaitMsLocked(isMainSite, present, allowClaimProbe, sessionStore)
                if (waitMs <= 0L) return
                if (isMainSite && present) {
                    verifyWaitStartedAt = checkVerificationFreezeTimeout(verifyWaitStartedAt, sessionStore)
                }
                delay(waitMs)
            }
        }

        private fun tryClaimGetSlotLocked(
            isMainSite: Boolean,
            present: Boolean,
            now: Long,
            allowClaimProbe: Boolean = true,
            sessionStore: SessionStore? = null,
            sessionGenerationProvider: () -> Long,
        ): GetSlotTicket? {
            if (isMainSite && isClearanceRecovering(sessionStore)) {
                if (!present) throw RateLimitException(PROBE_WAIT_BACKOFF_MS)
                return null
            }
            return synchronized(rateLimitLock) {
                expireManualProbeLocked(now)
                val earlyManualReady = canClaimEarlyChallengeManualProbeLocked(isMainSite, present, now, allowClaimProbe)
                val earlyManualInFlight = isEarlyManualProbeInFlightLocked(isMainSite)
                val oauthQuiet = if (isMainSite && !present) postOAuthQuietRemainingLocked(now) else 0L
                val remaining = maxOf(
                    if (isMainSite) (rateLimitedUntil - now).coerceAtLeast(0L) else 0L,
                    // 子站授权窗口只让后台自动请求礼让，前台浏览不受影响；挑战后台静默窗口同样只拦后台
                    oauthQuiet,
                    if (isMainSite && !present) backgroundChallengeQuietRemainingLocked(now) else 0L,
                )
                if (remaining > 0L && !earlyManualReady) {
                    if (!present) throw RateLimitException(remaining)
                    if (isMainSite && earlyManualInFlight) return@synchronized null
                    if (isMainSite && remaining > FOREGROUND_GATE_MAX_WAIT_MS) {
                        throw foregroundGateLimit(remaining, oauthQuiet)
                    }
                    if (isMainSite) return@synchronized null
                }
                claimMainSiteTicketLocked(isMainSite, present, now, allowClaimProbe, sessionGenerationProvider)?.also { ticket ->
                    if (ticket.isProbe && earlyManualReady) {
                        manualCooldownProbeRound = ticket.round
                        lastManualCooldownProbeAt = now
                    }
                }
            }
        }

        /** 恢复期内距离下一次可放行的等待毫秒；0 表示可立即放行。 */
        private fun recoveryWaitMsLocked(now: Long): Long {
            if (now >= rateLimitRecoveryUntil) return 0L
            if (mainSiteInFlight >= RATE_LIMIT_RECOVERY_MAX_IN_FLIGHT) return PROBE_WAIT_POLL_MS
            return (RATE_LIMIT_RECOVERY_SPACING_MS - (now - lastRecoveryClaimAt)).coerceAtLeast(0L)
        }

        /**
         * 冷却已到期后为主站请求发放票据：必要时领取唯一探针，恢复期内执行单并发与间隔，
         * 返回 null 表示需要稍后重试。调用方必须持有 [rateLimitLock]。
         */
        private fun claimMainSiteTicketLocked(
            isMainSite: Boolean,
            present: Boolean,
            now: Long,
            allowClaimProbe: Boolean,
            sessionGenerationProvider: () -> Long,
        ): GetSlotTicket? {
            if (isMainSite && rateLimitProbeRequired) {
                // 熔断期内的手动放行只允许前台请求领取探针。
                if (rateLimitProbeOwner != 0L || !allowClaimProbe || (challengeCircuitManualProbeArmed && !present)) {
                    if (!present) throw RateLimitException(PROBE_WAIT_BACKOFF_MS)
                    return null
                }
                val generation = sessionGenerationProvider()
                rateLimitRound++
                rateLimitProbeOwner = rateLimitRound
                mainSiteInFlight++
                lastRecoveryClaimAt = now
                return GetSlotTicket(
                    round = rateLimitRound,
                    sessionGeneration = generation,
                    isProbe = true,
                    deadlineVersion = rateLimitDeadlineVersion,
                    countsInFlight = true,
                )
            }
            if (isMainSite && now < rateLimitRecoveryUntil) {
                if (recoveryWaitMsLocked(now) > 0L) {
                    if (!present) throw RateLimitException(PROBE_WAIT_BACKOFF_MS)
                    return null
                }
                val generation = sessionGenerationProvider()
                mainSiteInFlight++
                lastRecoveryClaimAt = now
                return GetSlotTicket(
                    round = rateLimitRound,
                    sessionGeneration = generation,
                    isProbe = false,
                    countsInFlight = true,
                )
            }
            return GetSlotTicket(
                round = rateLimitRound,
                sessionGeneration = sessionGenerationProvider(),
                isProbe = false,
            )
        }

        /** 冷却、待探针或低速恢复期内，非关键写请求（如阅读进度）应直接让行。 */
        fun isMainSiteGateBusy(): Boolean = synchronized(rateLimitLock) {
            val now = SystemClock.elapsedRealtime()
            expireManualProbeLocked(now)
            now < rateLimitedUntil || rateLimitProbeRequired || now < rateLimitRecoveryUntil ||
                postOAuthQuietRemainingLocked(now) > 0L || now < backgroundChallengeQuietUntil ||
                subsiteAuthInProgress.get() > 0
        }

        /** 阅读同步专用闸门：子站授权及 30s 尾窗不再整窗锁死阅读消点，改由 5 槽位区域滑窗平滑控速。 */
        fun isTimingsGateBusy(sessionStore: SessionStore? = null): Boolean =
            isClearanceRecovering(sessionStore) || synchronized(rateLimitLock) {
                val now = SystemClock.elapsedRealtime()
                expireManualProbeLocked(now)
                now < rateLimitedUntil || rateLimitProbeRequired || now < rateLimitRecoveryUntil ||
                    now < backgroundChallengeQuietUntil
            }

        /** 到期后允许必要业务读取确认恢复；后台不能抢走用户的手动复核许可。 */
        fun isMainSiteAutomaticProbeReady(): Boolean = synchronized(rateLimitLock) {
            val now = SystemClock.elapsedRealtime()
            expireManualProbeLocked(now)
            now >= maxOf(rateLimitedUntil, serverRateLimitedUntil) && rateLimitProbeRequired &&
                rateLimitProbeOwner == 0L && !challengeCircuitManualProbeArmed
        }

        /** 站内图片仅跟随真实主站 429 冷却、恢复期与到期探针等待，不受子站授权静默窗牵连。 */
        fun mainSiteImageHoldMs(): Long = synchronized(rateLimitLock) {
            val now = SystemClock.elapsedRealtime()
            expireManualProbeLocked(now)
            maxOf(
                (rateLimitedUntil - now).coerceAtLeast(0L),
                (rateLimitRecoveryUntil - now).coerceAtLeast(0L),
                if (rateLimitProbeRequired) PROBE_WAIT_BACKOFF_MS else 0L,
            )
        }

        /** 图片等被动请求只等待业务探针和恢复期结束，不领取探针票据。 */
        fun mainSiteGateWaitMs(): Long = synchronized(rateLimitLock) {
            val now = SystemClock.elapsedRealtime()
            expireManualProbeLocked(now)
            maxOf(
                (rateLimitedUntil - now).coerceAtLeast(0L),
                (rateLimitRecoveryUntil - now).coerceAtLeast(0L),
                postOAuthQuietRemainingLocked(now),
                backgroundChallengeQuietRemainingLocked(now),
                if (rateLimitProbeRequired) PROBE_WAIT_BACKOFF_MS else 0L,
            )
        }

        /**
         * 主站写请求/上传的冷却与探针闸门。每次实际发送前（含重试）都必须调用：
         * 冷却中短等或抛出 [RateLimitException]，到期后写请求本身可作为唯一探针放行，恢复期内服从单并发与间隔。
         */
        private suspend fun acquireWriteTicket(
            sessionStore: SessionStore? = null,
            sessionGenerationProvider: () -> Long,
        ): GetSlotTicket {
            var verifyWaitStartedAt = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val waitMs = nextCooldownOrProbeWaitMsLocked(
                    isMainSite = true,
                    present = true,
                    sessionStore = sessionStore,
                )
                if (waitMs > 0L) {
                    verifyWaitStartedAt = checkVerificationFreezeTimeout(verifyWaitStartedAt, sessionStore)
                    delay(waitMs)
                    continue
                }
                val ticket = if (isClearanceRecovering(sessionStore)) {
                    null
                } else synchronized(rateLimitLock) {
                    val now = SystemClock.elapsedRealtime()
                    expireManualProbeLocked(now)
                    val earlyManualReady = canClaimEarlyChallengeManualProbeLocked(true, present = true, now, allowClaimProbe = true)
                    val earlyManualInFlight = isEarlyManualProbeInFlightLocked(true)
                    // 子站授权窗口已在上方等待或提示；这里只看服务端冷却
                    val remaining = (rateLimitedUntil - now).coerceAtLeast(0L)
                    if (remaining > 0L && !earlyManualReady) {
                        if (!earlyManualInFlight && remaining > FOREGROUND_GATE_MAX_WAIT_MS) {
                            throw RateLimitException(remaining)
                        }
                        null
                    } else {
                        claimMainSiteTicketLocked(
                            true,
                            present = true,
                            now,
                            allowClaimProbe = true,
                            sessionGenerationProvider,
                        )?.also { claimed ->
                            if (claimed.isProbe && earlyManualReady) {
                                manualCooldownProbeRound = claimed.round
                                lastManualCooldownProbeAt = now
                            }
                        }
                    }
                }
                if (ticket != null) return ticket
                verifyWaitStartedAt = checkVerificationFreezeTimeout(verifyWaitStartedAt, sessionStore)
                delay(PROBE_WAIT_POLL_MS)
            }
        }

        /** 写请求结束后统一结算票据：2xx 视为探针通过，其余未进入冷却的结果交还探针。 */
        private fun settleWriteTicket(ticket: GetSlotTicket, status: Int, sessionStore: SessionStore?) {
            if (status in 200..299) onMainSiteGetSucceeded(ticket, sessionStore)
            else releaseGetProbeIfAborted(ticket)
            releaseInFlight(ticket)
        }

        /** 统一的主站写闸门（含冷却等待/拒发、唯一探针领取与恢复期单并发间隔），供外部登录/授权写请求复用。 */
        internal suspend fun <T> withMainSiteWriteGate(
            sessionStore: SessionStore?,
            statusOf: () -> Int,
            block: suspend (round: Long) -> T,
        ): T {
            val ticket = acquireWriteTicket(sessionStore = sessionStore) { sessionStore?.sessionGeneration ?: -1L }
            var responseReturned = false
            return try {
                block(ticket.round).also { responseReturned = true }
            } finally {
                val st = statusOf()
                // 只有正常返回的 429 才将所有权交给调用方继续记录冷却；异常/取消必须在此兜底归还。
                if (st == 429 && responseReturned) releaseInFlight(ticket)
                else settleWriteTicket(ticket, if (responseReturned) st else -1, sessionStore)
            }
        }

        /** 统一的读轨道闸门（含冷却/单探针/恢复期与滑动窗口），供登录/授权/兜底读取复用。 */
        internal suspend fun <T> withMainSiteReadGate(
            isMainSite: Boolean,
            present: Boolean,
            sessionStore: SessionStore?,
            statusOf: () -> Int,
            block: suspend (round: Long) -> T,
        ): T {
            val ticket = acquireGetSlot(
                isMainSite = isMainSite,
                present = present,
                allowClaimProbe = true,
                sessionStore = sessionStore,
            ) { sessionStore?.sessionGeneration ?: -1L }
            var responseReturned = false
            return try {
                block(ticket.round).also { responseReturned = true }
            } finally {
                val st = statusOf()
                if (isMainSite) {
                    if (st == 429 && responseReturned) {
                        // 正常返回的 429 由调用方按轮次记录冷却；异常退出则走下面的兜底释放。
                    } else if (st in 200..299 && responseReturned) {
                        onMainSiteGetSucceeded(ticket, sessionStore)
                    } else {
                        releaseGetProbeIfAborted(ticket)
                    }
                }
                releaseInFlight(ticket)
            }
        }

        private suspend fun <T> acquireGetPacedSlot(
            highPriority: Boolean = true,
            isSubsite: Boolean = false,
            awaitPreGate: suspend () -> Unit,
            tryClaimOnWindowReady: (now: Long) -> T?,
        ): T {
            while (true) {
                awaitPreGate()
                val (claimed, waitMs, retryAfterGate) = priorityGetGate.withPermit(highPriority) {
                    currentCoroutineContext().ensureActive()
                    awaitPreGate()
                    var localWaitMs = 0L
                    var localClaimed: T? = null
                    var localRetry = false
                    getRateLimiterLock.withLock {
                        currentCoroutineContext().ensureActive()
                        val now = SystemClock.elapsedRealtime()
                        while (getRequestTimestamps.isNotEmpty() && now - getRequestTimestamps.first() >= GET_WINDOW_MS) {
                            getRequestTimestamps.removeFirst()
                        }
                        val zoneWait = org.linuxdo.android.net.ZoneRequestLedger.nextZoneApiWaitMs(
                            present = highPriority,
                            postOAuthActive = postOAuthQuietRemainingMs() > 0L,
                            isSubsite = isSubsite,
                        )
                        if (!highPriority && zoneWait > 5_000L) {
                            throw RateLimitException(zoneWait)
                        }
                        if (getRequestTimestamps.size >= GET_WINDOW_MAX_REQUESTS) {
                            val oldest = getRequestTimestamps.first()
                            localWaitMs = maxOf(GET_WINDOW_MS - (now - oldest) + 10L, minOf(zoneWait, 1_000L))
                        } else {
                            val lastReq = getRequestTimestamps.lastOrNull() ?: 0L
                            val elapsedSinceLast = now - lastReq
                            if (elapsedSinceLast < MIN_GET_SPACING_MS) {
                                localWaitMs = maxOf(MIN_GET_SPACING_MS - elapsedSinceLast, minOf(zoneWait, 1_000L))
                            } else if (zoneWait > 0L) {
                                localWaitMs = minOf(zoneWait, 1_000L)
                            } else {
                                val token = tryClaimOnWindowReady(now)
                                if (token != null) {
                                    currentCoroutineContext().ensureActive()
                                    getRequestTimestamps.addLast(now)
                                    localClaimed = token
                                } else {
                                    localRetry = true
                                }
                            }
                        }
                    }
                    Triple(localClaimed, localWaitMs, localRetry)
                }
                if (claimed != null) return claimed
                if (waitMs > 0L) {
                    delay(waitMs)
                } else if (retryAfterGate) {
                    delay(PROBE_WAIT_POLL_MS)
                }
            }
        }

        /** 申请读轨道 (GET) 令牌（供显式登录/授权等仅需滑动窗口限频或自定义冷却判定的调用方使用）。 */
        suspend fun acquireGetSlot(isCoolingDown: () -> Boolean) {
            acquireGetPacedSlot(
                highPriority = true,
                awaitPreGate = {
                    if (isCoolingDown()) {
                        val remaining = synchronized(rateLimitLock) {
                            (rateLimitedUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                        }
                        throw RateLimitException(remaining)
                    }
                },
                tryClaimOnWindowReady = { Unit },
            )
        }

        /** 申请读轨道 (GET) 令牌，强制执行冷却/单探针闸门、滑动窗口限频与防尖峰错峰 */
        private suspend fun acquireGetSlot(
            isMainSite: Boolean,
            present: Boolean,
            allowClaimProbe: Boolean = true,
            sessionStore: SessionStore? = null,
            sessionGenerationProvider: () -> Long,
        ): GetSlotTicket = acquireGetPacedSlot(
            highPriority = present,
            isSubsite = !isMainSite,
            awaitPreGate = {
                awaitGetCooldownOrProbeGate(
                    isMainSite = isMainSite,
                    present = present,
                    allowClaimProbe = allowClaimProbe,
                    sessionStore = sessionStore,
                )
            },
            tryClaimOnWindowReady = { now ->
                tryClaimGetSlotLocked(
                    isMainSite = isMainSite,
                    present = present,
                    now = now,
                    allowClaimProbe = allowClaimProbe,
                    sessionStore = sessionStore,
                    sessionGenerationProvider = sessionGenerationProvider,
                )
            },
        )

        suspend fun tryAcquireBackgroundGetSlot(sessionStore: SessionStore?): Boolean {
            if (mainSiteGateWaitMs() > 0L || isClearanceRecovering(sessionStore)) return false
            return getRateLimiterLock.withLock {
                val now = SystemClock.elapsedRealtime()
                while (getRequestTimestamps.isNotEmpty() && now - getRequestTimestamps.first() >= GET_WINDOW_MS) {
                    getRequestTimestamps.removeFirst()
                }
                if (getRequestTimestamps.size >= GET_WINDOW_MAX_REQUESTS) return@withLock false
                val lastReq = getRequestTimestamps.lastOrNull() ?: 0L
                if (now - lastReq < MIN_GET_SPACING_MS) return@withLock false
                val ticket = runCatching {
                    tryClaimGetSlotLocked(
                        isMainSite = true,
                        present = false,
                        now = now,
                        allowClaimProbe = false,
                        sessionStore = sessionStore,
                    ) { sessionStore?.sessionGeneration ?: -1L }
                }.getOrNull() ?: return@withLock false
                getRequestTimestamps.addLast(now)
                releaseInFlight(ticket)
                true
            }
        }

        fun onBackgroundMainSiteGetSucceeded(sessionStore: SessionStore?) {
            val currentRound = synchronized(rateLimitLock) { rateLimitRound }
            onMainSiteGetSucceeded(
                GetSlotTicket(
                    round = currentRound,
                    sessionGeneration = sessionStore?.sessionGeneration ?: -1L,
                    isProbe = false,
                ),
                sessionStore,
            )
        }

        /** 写轨道 (POST) 串行安全节流 */
        suspend fun throttlePost(burst: Boolean = false) {
            val interval = if (burst) Config.BURST_REQUEST_INTERVAL_MS else Config.MIN_REQUEST_INTERVAL_MS
            val wait = interval - (SystemClock.elapsedRealtime() - lastPostRequestAt)
            if (wait > 0) delay(wait)
        }

        fun markPostCompleted() {
            lastPostRequestAt = SystemClock.elapsedRealtime()
        }
    }
}

/** 邮件使用独立 TLS Socket，不携带论坛 Cookie，也不进入 Cloudflare HTTP 通道。 */
class NativeMailRepository(
    context: android.content.Context,
    private val accountId: Long,
    private val accountGeneration: Long,
) : java.io.Closeable {
    private val appContext = context.applicationContext
    private val container = (appContext as org.linuxdo.android.App).container
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    private val sockets = ConcurrentHashMap.newKeySet<java.net.Socket>()
    private val services = ConcurrentHashMap.newKeySet<jakarta.mail.Service>()
    private val operationLock = Mutex()

    companion object {
        const val HOST = "mail.linux.do"
        const val IMAP_PORT = 993
        const val SMTP_PORT = 465
        private const val PAGE_SIZE = 40
        internal const val IO_TIMEOUT_MS = 15_000
    }

    private fun ensureOwner() {
        val store = container.sessionStore
        if (closed.get() || store.currentUserId() != accountId || store.sessionGeneration != accountGeneration) {
            throw CancellationException("邮箱所属账号已切换或页面已关闭")
        }
    }

    private fun socketFactory(port: Int): javax.net.SocketFactory {
        ensureOwner()
        val store = container.sessionStore
        val forceOverProxy = store.isDohForceOverProxyEnabled()
        val network = container.networkMonitor.detect()
        val yieldToSystem = network.shouldYieldToSystem(forceOverProxy)
        val bypassNetwork = container.networkMonitor.activePhysicalNetwork(forceOverProxy)
        val useDoh = store.isDohEnabled() && !yieldToSystem
        val dns = if (useDoh) {
            org.linuxdo.android.net.AdaptiveDohDns(
                servers = org.linuxdo.android.net.loadDohServers(store),
                bootstrapClient = org.linuxdo.android.net.buildBootstrapClient(bypassNetwork),
                autoFailover = store.isDohAutoFailoverEnabled(),
                fallbackDns = bypassNetwork?.let { org.linuxdo.android.net.networkBoundDns(it) } ?: okhttp3.Dns.SYSTEM,
            ).apply { primaryServerId = store.getDohServerUrl() ?: org.linuxdo.android.net.DohPresets.DEFAULT.id }
        } else okhttp3.Dns.SYSTEM
        val useSystemProxy = yieldToSystem && network.isProxy
        val route = when {
            bypassNetwork != null -> "物理网络绕过VPN+邮件TLS"
            useSystemProxy -> "系统代理"
            useDoh -> "DoH解析+邮件TLS"
            else -> "系统网络+邮件TLS"
        }
        val proxy = if (useSystemProxy) java.net.ProxySelector.getDefault()
            ?.select(URI("https://$HOST:$port"))?.firstOrNull() ?: throw IOException("系统代理无法提供邮件连接") else null
        NetDiagnostics.log("邮箱连接准备 route=$route server=$HOST port=$port")
        return object : javax.net.SocketFactory() {
            override fun createSocket(): java.net.Socket {
                ensureOwner()
                val socket = NativeMailSocket(dns, proxy, bypassNetwork, port) { sockets.remove(it) }
                sockets.add(socket)
                if (closed.get()) {
                    socket.close()
                    ensureOwner()
                }
                return socket
            }
            override fun createSocket(host: String, port: Int): java.net.Socket = createSocket().apply {
                require(host == HOST)
                connect(java.net.InetSocketAddress.createUnresolved(host, port), IO_TIMEOUT_MS)
            }
            override fun createSocket(host: java.net.InetAddress, port: Int): java.net.Socket = createSocket(HOST, port)
            override fun createSocket(host: String, port: Int, local: java.net.InetAddress, localPort: Int): java.net.Socket =
                throw java.net.SocketException("邮件连接不支持指定本地地址")
            override fun createSocket(host: java.net.InetAddress, port: Int, local: java.net.InetAddress, localPort: Int): java.net.Socket =
                throw java.net.SocketException("邮件连接不支持指定本地地址")
        }
    }

    private fun session(): jakarta.mail.Session {
        val properties = java.util.Properties()
        for (protocol in listOf("imaps", "smtps")) {
            properties["mail.$protocol.socketFactory"] = socketFactory(if (protocol == "imaps") IMAP_PORT else SMTP_PORT)
            properties.setProperty("mail.$protocol.socketFactory.fallback", "false")
            properties.setProperty("mail.$protocol.ssl.enable", "true")
            properties.setProperty("mail.$protocol.ssl.checkserveridentity", "true")
            properties.setProperty("mail.$protocol.connectiontimeout", IO_TIMEOUT_MS.toString())
            properties.setProperty("mail.$protocol.timeout", IO_TIMEOUT_MS.toString())
            properties.setProperty("mail.$protocol.writetimeout", IO_TIMEOUT_MS.toString())
            val tlsProtocols = javax.net.ssl.SSLContext.getDefault().supportedSSLParameters.protocols
                .filter { it == "TLSv1.3" || it == "TLSv1.2" }.joinToString(" ")
            properties.setProperty("mail.$protocol.ssl.protocols", tlsProtocols)
        }
        properties.setProperty("mail.imaps.peek", "true")
        properties.setProperty("mail.imaps.fetchsize", "16384")
        properties.setProperty("mail.smtps.auth", "true")
        properties.setProperty("mail.smtps.quitwait", "false")
        properties.setProperty("mail.smtps.sendpartial", "false")
        return jakarta.mail.Session.getInstance(properties).apply { debug = false }
    }

    private fun <T> withStore(credentials: NativeMailCredentials, block: (jakarta.mail.Store) -> T): T {
        ensureOwner()
        val mailStore = session().getStore("imaps")
        services.add(mailStore)
        try {
            ensureOwner()
            mailStore.connect(HOST, IMAP_PORT, credentials.username, credentials.password)
            ensureOwner()
            return block(mailStore)
        } finally {
            runCatching { mailStore.close() }
            services.remove(mailStore)
        }
    }

    suspend fun inbox(
        credentials: NativeMailCredentials,
        beforeSequence: Int = 0,
        expectedUidValidity: Long = 0L,
    ): NativeMailPage = operationLock.withLock {
        withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            withStore(credentials) { mailStore ->
                val folder = mailStore.getFolder("INBOX")
                folder.open(jakarta.mail.Folder.READ_ONLY)
                try {
                    val uidFolder = folder as jakarta.mail.UIDFolder
                    val validity = uidFolder.uidValidity
                    if (expectedUidValidity != 0L && validity != expectedUidValidity) {
                        throw IOException("邮箱目录已更新，请重新刷新收件箱")
                    }
                    val total = folder.messageCount
                    val last = if (beforeSequence > 0) beforeSequence.coerceAtMost(total) else total
                    val first = (last - PAGE_SIZE + 1).coerceAtLeast(1)
                    val messages = if (last < 1) emptyList() else {
                        val batch = folder.getMessages(first, last)
                        folder.fetch(batch, jakarta.mail.FetchProfile().apply {
                            add(jakarta.mail.FetchProfile.Item.ENVELOPE)
                            add(jakarta.mail.FetchProfile.Item.FLAGS)
                            add(jakarta.mail.UIDFolder.FetchProfileItem.UID)
                        })
                        batch.reversed().filterNot { it.isExpunged }.map {
                            NativeMailMime.summary(it, uidFolder.getUID(it), validity)
                        }
                    }
                    ensureOwner()
                    NativeMailPage(messages, total, if (last > 0) first - 1 else 0, validity)
                } finally {
                    runCatching { folder.close(false) }
                }
            }
        }
    }

    suspend fun read(credentials: NativeMailCredentials, summary: NativeMailSummary): NativeMailBody = operationLock.withLock {
        withContext(Dispatchers.IO) {
            currentCoroutineContext().ensureActive()
            withStore(credentials) { mailStore ->
                val folder = mailStore.getFolder("INBOX")
                folder.open(jakarta.mail.Folder.READ_WRITE)
                try {
                    val uidFolder = folder as jakarta.mail.UIDFolder
                    if (uidFolder.uidValidity != summary.uidValidity) throw IOException("邮箱目录已更新，请刷新后再打开邮件")
                    val message = uidFolder.getMessageByUID(summary.uid) ?: throw IOException("这封邮件已移走，请刷新收件箱")
                    val body = NativeMailMime.body(message, summary)
                    ensureOwner()
                    message.setFlag(jakarta.mail.Flags.Flag.SEEN, true)
                    body.copy(summary = summary.copy(seen = true))
                } finally {
                    runCatching { folder.close(false) }
                }
            }
        }
    }

    /** 返回已发送副本的提示；SMTP 成功后副本失败绝不重发邮件。 */
    suspend fun send(credentials: NativeMailCredentials, draft: NativeMailDraft): String? = operationLock.withLock {
        withContext(Dispatchers.IO) {
            ensureOwner()
            currentCoroutineContext().ensureActive()
            val mailSession = session()
            val message = NativeMailMime.outgoing(mailSession, credentials, draft)
            val transport = mailSession.getTransport("smtps")
            services.add(transport)
            try {
                transport.connect(HOST, SMTP_PORT, credentials.username, credentials.password)
                ensureOwner()
                transport.sendMessage(message, message.allRecipients)
                NetDiagnostics.log("邮箱 SMTP 已接受发送")
            } finally {
                runCatching { transport.close() }
                services.remove(transport)
            }
            try {
                withStore(credentials) { mailStore ->
                    val folders = mailStore.defaultFolder.list("*")
                    val sent = folders.firstOrNull {
                        it is org.eclipse.angus.mail.imap.IMAPFolder && it.attributes.contains("\\Sent")
                    } ?: folders.firstOrNull { it.name.lowercase() in setOf("sent", "sent messages", "sent items", "已发送") }
                    if (sent == null) "邮件已发送，未找到已发送文件夹；可到网页邮箱查看" else {
                        message.setFlag(jakarta.mail.Flags.Flag.SEEN, true)
                        sent.appendMessages(arrayOf(message))
                        null
                    }
                }
            } catch (error: Exception) {
                NetDiagnostics.log("邮箱已发送副本保存失败 type=${error.javaClass.simpleName}")
                "邮件已发送，已发送副本未保存；请勿重复发送"
            }
        }
    }

    suspend fun probe(): String = operationLock.withLock {
        withContext(Dispatchers.IO) {
            listOf("收信" to IMAP_PORT, "发信" to SMTP_PORT).joinToString("\n") { (label, port) ->
                ensureOwner()
                try {
                    socketFactory(port).createSocket(HOST, port).use { raw ->
                        val tlsFactory = javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory
                        (tlsFactory.createSocket(raw, HOST, port, true) as javax.net.ssl.SSLSocket).use { tls ->
                            tls.soTimeout = IO_TIMEOUT_MS
                            tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                            tls.startHandshake()
                            "$label $port：${tls.session.protocol} 连接正常"
                        }
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    "$label $port：${describeNativeMailError(error)}"
                }
            }.also { ensureOwner(); NetDiagnostics.log("邮箱无凭据连接检测：$it") }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        sockets.toList().forEach { runCatching { it.close() } }
        services.toList().forEach { runCatching { it.close() } }
        sockets.clear()
        services.clear()
    }
}

private class NativeMailSocket(
    private val dns: okhttp3.Dns,
    private val proxy: java.net.Proxy?,
    private val bypassNetwork: android.net.Network?,
    private val expectedPort: Int,
    private val onClose: (java.net.Socket) -> Unit,
) : java.net.Socket(proxy?.takeIf { it.type() == java.net.Proxy.Type.SOCKS } ?: java.net.Proxy.NO_PROXY) {
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        soTimeout = NativeMailRepository.IO_TIMEOUT_MS
    }

    override fun connect(endpoint: java.net.SocketAddress, timeout: Int) {
        try {
            connectMail(endpoint, timeout)
        } catch (failure: Exception) {
            runCatching { close() }
            throw failure
        }
    }

    private fun connectMail(endpoint: java.net.SocketAddress, timeout: Int) {
        val target = endpoint as? java.net.InetSocketAddress ?: throw java.net.SocketException("邮件连接地址无效")
        require(target.port == expectedPort)
        if (closed.get()) throw java.net.SocketException("邮件连接已关闭")
        if (proxy != null && proxy.type() == java.net.Proxy.Type.SOCKS) {
            super.connect(java.net.InetSocketAddress.createUnresolved(NativeMailRepository.HOST, target.port), timeout)
            return
        }
        val proxyAddress = proxy?.takeIf { it.type() == java.net.Proxy.Type.HTTP }?.address() as? java.net.InetSocketAddress
        val addresses = if (proxyAddress != null) okhttp3.Dns.SYSTEM.lookup(proxyAddress.hostString)
            else dns.lookup(NativeMailRepository.HOST)
        val address = addresses.sortedBy { if (it is java.net.Inet4Address) 0 else 1 }.firstOrNull()
            ?: throw java.net.UnknownHostException(NativeMailRepository.HOST)
        if (proxyAddress == null && bypassNetwork != null) {
            bypassNetwork.bindSocket(this)
        }
        // 保留真实 SocketImpl，Android TLS 包装需要从该 Socket 获取底层文件描述符。
        super.connect(java.net.InetSocketAddress(address, proxyAddress?.port ?: target.port), timeout)
        if (proxyAddress != null) {
            val authority = "${NativeMailRepository.HOST}:${target.port}"
            getOutputStream().write("CONNECT $authority HTTP/1.1\r\nHost: $authority\r\n\r\n".toByteArray(Charsets.UTF_8))
            getOutputStream().flush()
            val header = java.io.ByteArrayOutputStream()
            var suffix = 0
            while (header.size() < 8192 && suffix != 0x0d0a0d0a) {
                val value = getInputStream().read()
                if (value < 0) throw IOException("邮件代理连接提前结束")
                header.write(value)
                suffix = (suffix shl 8) or value
            }
            val status = header.toString(Charsets.UTF_8.name()).lineSequence().firstOrNull().orEmpty()
            if (suffix != 0x0d0a0d0a || !Regex("^HTTP/\\d(?:\\.\\d)? 200(?: |$)").containsMatchIn(status)) {
                throw IOException("系统代理未允许邮件端口 CONNECT")
            }
        }
    }

    override fun connect(endpoint: java.net.SocketAddress) = connect(endpoint, NativeMailRepository.IO_TIMEOUT_MS)
    override fun close() {
        if (closed.compareAndSet(false, true)) {
            try { super.close() } finally { onClose(this) }
        }
    }
}

internal object NativeMailMime {
    private const val MAX_BODY_BYTES = 1024 * 1024
    private const val MAX_PARTS = 80

    fun summary(message: jakarta.mail.Message, uid: Long, validity: Long): NativeMailSummary = NativeMailSummary(
        uid, validity, message.subject?.take(500)?.ifBlank { "（无主题）" } ?: "（无主题）",
        readableAddresses { message.from }.joinToString { addressLabel(it) }.take(500).ifBlank { "未知发件人" },
        (message.sentDate ?: message.receivedDate)?.time ?: 0L,
        message.isSet(jakarta.mail.Flags.Flag.SEEN),
    )

    private fun addressLabel(address: jakarta.mail.Address): String = if (address is jakarta.mail.internet.InternetAddress)
        address.toUnicodeString() else address.toString()

    private fun readableAddresses(read: () -> Array<out jakarta.mail.Address>?): List<jakarta.mail.Address> =
        try { read()?.toList().orEmpty() } catch (_: jakarta.mail.internet.AddressException) { emptyList() }

    fun body(message: jakarta.mail.Message, summary: NativeMailSummary): NativeMailBody {
        var plain: String? = null
        var html: String? = null
        var truncated = false
        var visited = 0
        var remaining = MAX_BODY_BYTES
        val attachments = mutableListOf<String>()
        fun visit(part: jakarta.mail.Part, depth: Int) {
            if (++visited > MAX_PARTS || depth > 12 || remaining <= 0) { truncated = true; return }
            if (part.disposition.equals(jakarta.mail.Part.ATTACHMENT, true) || !part.fileName.isNullOrBlank()) {
                attachments += runCatching { jakarta.mail.internet.MimeUtility.decodeText(part.fileName ?: "附件") }
                    .getOrDefault("附件").take(200)
                return
            }
            if (part.isMimeType("multipart/*")) {
                val multipart = part.content as? jakarta.mail.Multipart ?: return
                if (multipart.count > MAX_PARTS) truncated = true
                for (index in 0 until minOf(multipart.count, MAX_PARTS)) visit(multipart.getBodyPart(index), depth + 1)
            } else if (part.isMimeType("text/plain") || part.isMimeType("text/html")) {
                val bytes = part.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (output.size() < remaining) {
                        val count = input.read(buffer, 0, minOf(buffer.size, remaining - output.size()))
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    if (output.size() == remaining) truncated = true
                    output.toByteArray()
                }
                remaining -= bytes.size
                val charsetName = runCatching { jakarta.mail.internet.ContentType(part.contentType).getParameter("charset") }
                    .getOrNull() ?: "UTF-8"
                val charset = runCatching { java.nio.charset.Charset.forName(jakarta.mail.internet.MimeUtility.javaCharset(charsetName)) }
                    .getOrDefault(Charsets.UTF_8)
                val text = String(bytes, charset)
                if (part.isMimeType("text/plain") && plain == null) plain = text
                if (part.isMimeType("text/html") && html == null) html = sanitizeHtml(text)
            }
        }
        visit(message, 0)
        val text = plain ?: html?.let {
            Jsoup.parse(it).apply { select("br").append("\\n"); select("p,div,li,tr").prepend("\\n") }
                .text().replace("\\n", "\n")
        } ?: "这封邮件没有可显示的正文"
        return NativeMailBody(
            summary, readableAddresses { message.getRecipients(jakarta.mail.Message.RecipientType.TO) }.joinToString { addressLabel(it) },
            readableAddresses { message.replyTo }.filterIsInstance<jakarta.mail.internet.InternetAddress>().joinToString { it.address },
            message.getHeader("Message-ID")?.firstOrNull()?.take(998),
            message.getHeader("References")?.firstOrNull()?.takeLast(2000), text, html, attachments, truncated,
        )
    }

    fun sanitizeHtml(raw: String): String {
        val document = Jsoup.parse(raw)
        document.select("script,style,iframe,object,embed,form,input,button,svg,math,link,meta,base,img,audio,video,source").remove()
        val allowed = org.jsoup.safety.Safelist.basic().removeTags("img")
        return Jsoup.clean(document.body().html(), allowed)
    }

    fun outgoing(
        session: jakarta.mail.Session,
        credentials: NativeMailCredentials,
        draft: NativeMailDraft,
    ): jakarta.mail.internet.MimeMessage {
        require(draft.recipients.isNotBlank() && draft.recipients.none { it == '\r' || it == '\n' }) { "请输入有效的收件人地址" }
        require(draft.subject.none { it == '\r' || it == '\n' }) { "主题不能包含换行" }
        require(draft.text.isNotBlank() && draft.text.toByteArray(Charsets.UTF_8).size <= MAX_BODY_BYTES) { "正文不能为空且不能超过 1 MB" }
        val recipients = jakarta.mail.internet.InternetAddress.parse(draft.recipients, true)
        require(recipients.isNotEmpty() && recipients.size <= 30) { "收件人最多 30 个" }
        recipients.forEach { it.validate() }
        val sender = jakarta.mail.internet.InternetAddress(credentials.address, true).apply { validate() }
        return jakarta.mail.internet.MimeMessage(session).apply {
            setFrom(sender)
            setRecipients(jakarta.mail.Message.RecipientType.TO, recipients)
            setSubject(draft.subject.ifBlank { "（无主题）" }, "UTF-8")
            setText(draft.text, "UTF-8")
            sentDate = java.util.Date()
            draft.inReplyTo?.takeIf { it.none { char -> char == '\r' || char == '\n' } }?.let { setHeader("In-Reply-To", it) }
            draft.references?.takeIf { it.none { char -> char == '\r' || char == '\n' } }?.let { setHeader("References", it) }
            saveChanges()
        }
    }
}

fun describeNativeMailError(error: Throwable): String {
    val causes = generateSequence(error) { it.cause?.takeIf { cause -> cause !== it } }.take(8).toList()
    return when {
        causes.any { it is jakarta.mail.AuthenticationFailedException } -> "邮箱认证失败，请检查独立邮箱密码和登录名"
        causes.any { it is java.net.UnknownHostException } -> "域名解析失败，请检查应用 DoH 设置"
        causes.any { it is java.net.SocketTimeoutException } -> "连接超时，请重试或切换网络"
        causes.any { it is javax.net.ssl.SSLException } -> "TLS 连接或证书校验失败，请切换网络后重试"
        causes.any { it.message?.startsWith("系统代理") == true } -> "系统代理无法建立邮件 CONNECT 通道（993/465）"
        error is IllegalArgumentException -> error.message ?: "邮箱配置或邮件内容无效"
        error is jakarta.mail.internet.AddressException -> "邮箱地址格式不正确"
        causes.any { it is IOException } -> "邮件服务器连接失败，请刷新或切换网络"
        else -> "邮箱操作失败（${error.javaClass.simpleName}），请重试"
    }
}

/**
 * 纯本地 Markdown 导出转换器（零额外论坛请求）：
 * 复用详情页内存中已加载的楼层，结构化提取标题、代码块、引用、列表、超链接与真实图片地址。
 */
object TopicMarkdownExporter {
    fun buildTopicMarkdown(
        topic: TopicDetail,
        posts: List<Post>,
        firstPostOnly: Boolean,
        firstPostRawOverride: String? = null,
    ): String {
        val selected = if (firstPostOnly) {
            posts.filter { it.postNumber == 1 }.ifEmpty { posts.take(1) }
        } else {
            posts.sortedBy { it.postNumber }
        }
        val slugSegment = topic.slug.trim().takeIf { it.isNotEmpty() } ?: "topic"
        val sourceUrl = "${Config.BASE_URL}/t/$slugSegment/${topic.id}"
        return buildString {
            append("# ").appendLine(topic.title.trim())
            appendLine()
            append("> ").appendLine(sourceUrl)
            appendLine()
            appendLine("---")
            appendLine()
            selected.forEach { post ->
                val author = post.username.ifBlank { post.name.orEmpty().ifBlank { "匿名" } }
                append("## #").append(post.postNumber).append(" @").appendLine(author)
                appendLine()
                val body = if (post.postNumber == 1 && !firstPostRawOverride.isNullOrBlank()) {
                    resolveUploadShortUrls(firstPostRawOverride.trim(), post.cooked)
                } else {
                    cookedToMarkdown(post.cooked)
                }
                appendLine(body.ifBlank { "（无文本内容）" })
                appendLine()
                appendLine("---")
                appendLine()
            }
        }.trimEnd() + "\n"
    }

    private val RAW_PAGE_DIVIDER = Regex("""\r?\n-{20,}\r?\n""")
    private val RAW_POST_HEADER = Regex("""^([^|\r\n]+)\s*\|\s*([^|\r\n]+)\s*\|\s*#(\d+)\s*$""")

    fun buildTopicMarkdownFromRawPages(
        topic: TopicDetail,
        rawPages: List<String>,
        loadedPostsByNumber: Map<Int, Post>,
    ): Pair<String, Int> {
        data class ParsedRawPost(val postNumber: Int, val author: String, val body: String)
        val parsedByNum = linkedMapOf<Int, ParsedRawPost>()
        rawPages.forEach { pageText ->
            if (pageText.isBlank()) return@forEach
            pageText.split(RAW_PAGE_DIVIDER).forEach { chunk ->
                val trimmed = chunk.trim()
                if (trimmed.isEmpty()) return@forEach
                val firstNewline = trimmed.indexOf('\n')
                val headerLine = (if (firstNewline >= 0) trimmed.substring(0, firstNewline) else trimmed).trim()
                val match = RAW_POST_HEADER.matchEntire(headerLine)
                if (match != null) {
                    val author = match.groupValues[1].trim().ifBlank { "匿名" }
                    val postNum = match.groupValues[3].toIntOrNull() ?: return@forEach
                    val rawBody = if (firstNewline >= 0) trimmed.substring(firstNewline + 1).trim() else ""
                    val cooked = loadedPostsByNumber[postNum]?.cooked
                    val resolvedBody = if (!cooked.isNullOrBlank() && rawBody.isNotEmpty()) {
                        resolveUploadShortUrls(rawBody, cooked)
                    } else {
                        rawBody
                    }
                    parsedByNum[postNum] = ParsedRawPost(postNum, author, resolvedBody)
                }
            }
        }
        if (parsedByNum.isEmpty()) {
            val fallbackPosts = loadedPostsByNumber.values.sortedBy { it.postNumber }
            return buildTopicMarkdown(topic, fallbackPosts, firstPostOnly = false) to fallbackPosts.size.coerceAtLeast(1)
        }
        val ordered = parsedByNum.values.sortedBy { it.postNumber }
        val slugSegment = topic.slug.trim().takeIf { it.isNotEmpty() } ?: "topic"
        val sourceUrl = "${Config.BASE_URL}/t/$slugSegment/${topic.id}"
        val md = buildString {
            append("# ").appendLine(topic.title.trim())
            appendLine()
            append("> ").appendLine(sourceUrl)
            appendLine()
            appendLine("---")
            appendLine()
            ordered.forEach { post ->
                append("## #").append(post.postNumber).append(" @").appendLine(post.author)
                appendLine()
                appendLine(post.body.ifBlank { "（无文本内容）" })
                appendLine()
                appendLine("---")
                appendLine()
            }
        }.trimEnd() + "\n"
        return md to ordered.size
    }

    /** 将 Discourse 原始 Markdown 中的 upload:// 短链按 cooked 中已渲染的真实图片链接补全。 */
    private fun resolveUploadShortUrls(raw: String, cooked: String): String {
        val renderedImgs = Jsoup.parseBodyFragment(cooked)
            .select("a.lightbox[href], img")
            .mapNotNull { el ->
                val url = when {
                    el.normalName() == "a" -> el.attr("href")
                    else -> el.attr("src")
                }.trim()
                if (url.isBlank() || url.contains("/images/emoji/") || url.contains("/user_avatar/")) null
                else resolveAbsoluteUrl(url)
            }.distinct()
        if (renderedImgs.isEmpty()) return raw
        var idx = 0
        return Regex("""!\[([^\]]*)]\(upload://[^)\s]+(?:\|[^)]*)?\)""").replace(raw) { match ->
            val resolved = renderedImgs.getOrNull(idx++)
            if (resolved != null) "![${match.groupValues[1]}]($resolved)" else match.value
        }
    }

    fun cookedToMarkdown(cooked: String): String {
        if (cooked.isBlank()) return ""
        val doc = Jsoup.parseBodyFragment(cooked)
        doc.select("script, style, .quote-controls, .meta, .informations, .filename").remove()
        val out = StringBuilder()
        fun appendNode(node: org.jsoup.nodes.Node, inPre: Boolean = false) {
            when (node) {
                is org.jsoup.nodes.TextNode -> {
                    val text = if (inPre) node.wholeText else node.text()
                    out.append(text)
                }
                is org.jsoup.nodes.Element -> {
                    val tag = node.normalName()
                    when (tag) {
                        "br" -> out.append('\n')
                        "hr" -> out.append("\n---\n\n")
                        "h1", "h2", "h3", "h4", "h5", "h6" -> {
                            val level = tag.drop(1).toIntOrNull()?.coerceIn(1, 6) ?: 3
                            out.append("\n").append("#".repeat(level)).append(' ')
                            node.childNodes().forEach { appendNode(it, inPre) }
                            out.append("\n\n")
                        }
                        "p" -> {
                            node.childNodes().forEach { appendNode(it, inPre) }
                            out.append("\n\n")
                        }
                        "pre" -> {
                            val codeEl = node.selectFirst("code")
                            val lang = codeEl?.classNames()
                                ?.firstOrNull { it.startsWith("lang-") || it.startsWith("language-") }
                                ?.removePrefix("language-")
                                ?.removePrefix("lang-")
                                ?.takeIf { it != "auto" && it != "plaintext" }
                                .orEmpty()
                            val codeText = (codeEl ?: node).wholeText().trimEnd('\n')
                            out.append("\n```").append(lang).append('\n')
                                .append(codeText).append("\n```\n\n")
                        }
                        "code" -> {
                            if (node.parent()?.normalName() == "pre") {
                                out.append(node.wholeText())
                            } else {
                                out.append('`').append(node.text()).append('`')
                            }
                        }
                        "strong", "b" -> {
                            out.append("**")
                            node.childNodes().forEach { appendNode(it, inPre) }
                            out.append("**")
                        }
                        "em", "i" -> {
                            out.append('*')
                            node.childNodes().forEach { appendNode(it, inPre) }
                            out.append('*')
                        }
                        "del", "s" -> {
                            out.append("~~")
                            node.childNodes().forEach { appendNode(it, inPre) }
                            out.append("~~")
                        }
                        "blockquote", "aside" -> {
                            val inner = buildString {
                                val sub = cookedToMarkdown(node.html())
                                sub.lines().forEach { line ->
                                    append("> ").appendLine(line)
                                }
                            }.trimEnd()
                            out.append('\n').append(inner).append("\n\n")
                        }
                        "details" -> {
                            val summary = node.selectFirst("summary")?.text()?.trim().orEmpty()
                            val clone = node.clone().apply { selectFirst("summary")?.remove() }
                            if (summary.isNotEmpty()) out.append("\n**").append(summary).append("**\n\n")
                            out.append(cookedToMarkdown(clone.html())).append("\n\n")
                        }
                        "ul" -> {
                            out.append('\n')
                            node.children().filter { it.normalName() == "li" }.forEach { li ->
                                out.append("- ").append(cookedToMarkdown(li.html()).trim().replace("\n", "\n  ")).append('\n')
                            }
                            out.append('\n')
                        }
                        "ol" -> {
                            out.append('\n')
                            node.children().filter { it.normalName() == "li" }.forEachIndexed { idx, li ->
                                out.append("${idx + 1}. ").append(cookedToMarkdown(li.html()).trim().replace("\n", "\n   ")).append('\n')
                            }
                            out.append('\n')
                        }
                        "a" -> {
                            val href = node.attr("href").trim()
                            val hasImg = node.selectFirst("img") != null
                            if (node.hasClass("lightbox") && hasImg) {
                                val img = node.selectFirst("img")
                                val alt = img?.attr("alt").orEmpty().ifBlank { "image" }
                                val url = resolveAbsoluteUrl(href.ifBlank { img?.attr("src").orEmpty() })
                                if (url.isNotEmpty()) out.append("\n![").append(alt).append("](").append(url).append(")\n")
                            } else {
                                val label = node.text().trim().ifEmpty { href }
                                val url = resolveAbsoluteUrl(href)
                                if (url.isNotEmpty()) out.append('[').append(label).append("](").append(url).append(')')
                                else out.append(label)
                            }
                        }
                        "img" -> {
                            if (node.hasClass("emoji") || node.attr("src").contains("/images/emoji/")) {
                                out.append(node.attr("alt"))
                            } else if (!node.hasClass("avatar") && !node.hasClass("site-icon") && !node.hasClass("d-icon")) {
                                val url = resolveAbsoluteUrl(node.attr("src"))
                                if (url.isNotEmpty()) {
                                    val alt = node.attr("alt").trim().ifEmpty { "image" }
                                    out.append("\n![").append(alt).append("](").append(url).append(")\n")
                                }
                            }
                        }
                        else -> node.childNodes().forEach { appendNode(it, inPre) }
                    }
                }
            }
        }
        doc.body().childNodes().forEach { appendNode(it, inPre = false) }
        return out.toString()
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    private fun resolveAbsoluteUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val abs = when {
            trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "${Config.BASE_URL}$trimmed"
            else -> return ""
        }
        return Config.resolveUrlWithCdn(abs)
    }
}

data class NotionSyncResult(
    val pageId: String,
    val pageUrl: String,
    val blockCount: Int,
)

/**
 * 独立纯净 Notion API 客户端（仅请求 api.notion.com，绝不携带论坛 Cookie，0 次 linux.do 请求）。
 */
object NotionSyncClient {
    private const val BASE_URL = "https://api.notion.com/v1/"
    private const val NOTION_VERSION = "2022-06-28"
    private const val BLOCKS_PER_REQUEST = 100
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    suspend fun testConnection(token: String, databaseId: String): String = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        val cleanDbId = SessionStore.extractNotionDatabaseId(databaseId)
        require(cleanToken.isNotBlank()) { "请填写 Notion Integration Token" }
        require(cleanDbId.isNotBlank()) { "请填写 Notion Database ID" }
        val db = requestJson("GET", "databases/$cleanDbId", cleanToken, null)
        val titleArr = db.optJSONArray("title")
        val dbTitle = buildString {
            if (titleArr != null) {
                for (i in 0 until titleArr.length()) {
                    append(titleArr.optJSONObject(i)?.optString("plain_text").orEmpty())
                }
            }
        }.trim()
        dbTitle.ifEmpty { "连接成功（未命名数据库）" }
    }

    suspend fun syncTopicMarkdown(
        token: String,
        databaseId: String,
        topicId: Long,
        title: String,
        topicUrl: String,
        author: String?,
        markdown: String,
    ): NotionSyncResult = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        val cleanDbId = SessionStore.extractNotionDatabaseId(databaseId)
        require(cleanToken.isNotBlank()) { "请先配置 Notion Integration Token" }
        require(cleanDbId.isNotBlank()) { "请先配置 Notion Database ID" }

        val dbMeta = requestJson("GET", "databases/$cleanDbId", cleanToken, null)
        val schemaProps = dbMeta.optJSONObject("properties") ?: org.json.JSONObject()
        val properties = buildCompatibleProperties(
            schemaProps = schemaProps,
            title = title,
            topicUrl = topicUrl,
            topicId = topicId,
            author = author,
        )
        val allBlocks = markdownToNotionBlocks(markdown)
        val firstBatch = org.json.JSONArray()
        allBlocks.take(BLOCKS_PER_REQUEST).forEach { firstBatch.put(it) }

        val createBody = org.json.JSONObject()
            .put("parent", org.json.JSONObject().put("database_id", cleanDbId))
            .put("properties", properties)
            .apply {
                if (firstBatch.length() > 0) put("children", firstBatch)
            }

        val created = requestJson("POST", "pages", cleanToken, createBody)
        val pageId = created.optString("id").trim()
        require(pageId.isNotEmpty()) { "Notion 创建页面返回缺少 id" }
        val pageUrl = created.optString("url").trim().ifEmpty {
            "https://www.notion.so/${pageId.replace("-", "")}"
        }

        val remaining = allBlocks.drop(BLOCKS_PER_REQUEST)
        remaining.chunked(BLOCKS_PER_REQUEST).forEachIndexed { idx, chunk ->
            if (idx > 0) delay(350L)
            val arr = org.json.JSONArray()
            chunk.forEach { arr.put(it) }
            val patchBody = org.json.JSONObject().put("children", arr)
            requestJson("PATCH", "blocks/$pageId/children", cleanToken, patchBody)
        }
        NotionSyncResult(pageId = pageId, pageUrl = pageUrl, blockCount = allBlocks.size)
    }

    private fun buildCompatibleProperties(
        schemaProps: org.json.JSONObject,
        title: String,
        topicUrl: String,
        topicId: Long,
        author: String?,
    ): org.json.JSONObject {
        val out = org.json.JSONObject()
        var titlePropName: String? = null
        val keys = schemaProps.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val prop = schemaProps.optJSONObject(key) ?: continue
            val type = prop.optString("type")
            if (type == "title" && titlePropName == null) {
                titlePropName = key
            } else when {
                type == "url" && key.equals("URL", ignoreCase = true) -> {
                    out.put(key, org.json.JSONObject().put("url", topicUrl))
                }
                type == "number" && key.equals("Topic ID", ignoreCase = true) -> {
                    out.put(key, org.json.JSONObject().put("number", topicId))
                }
                type == "rich_text" && key.equals("Author", ignoreCase = true) && !author.isNullOrBlank() -> {
                    out.put(key, org.json.JSONObject().put("rich_text", richTextArray(author.take(200))))
                }
                type == "date" && key.equals("Synced", ignoreCase = true) -> {
                    val nowIso = java.time.Instant.now().toString()
                    out.put(key, org.json.JSONObject().put("date", org.json.JSONObject().put("start", nowIso)))
                }
            }
        }
        val effectiveTitleKey = titlePropName ?: "Name"
        out.put(effectiveTitleKey, org.json.JSONObject().put("title", richTextArray(title.take(1900).ifBlank { "Untitled" })))
        return out
    }

    private fun markdownToNotionBlocks(markdown: String): List<org.json.JSONObject> {
        val blocks = mutableListOf<org.json.JSONObject>()
        val lines = markdown.replace("\r\n", "\n").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                i++
                continue
            }
            if (trimmed.startsWith("```")) {
                val lang = trimmed.removePrefix("```").trim().lowercase()
                val buf = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    buf.add(lines[i])
                    i++
                }
                if (i < lines.size) i++
                val codeContent = buf.joinToString("\n")
                val safeLang = mapNotionLanguage(lang)
                splitTextChunks(codeContent.ifEmpty { " " }, 1800).forEach { chunk ->
                    blocks += org.json.JSONObject()
                        .put("object", "block")
                        .put("type", "code")
                        .put(
                            "code",
                            org.json.JSONObject()
                                .put("rich_text", richTextArray(chunk))
                                .put("language", safeLang),
                        )
                }
                continue
            }
            if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
                blocks += org.json.JSONObject().put("object", "block").put("type", "divider").put("divider", org.json.JSONObject())
                i++
                continue
            }
            val imgMatch = Regex("""^!\[[^\]]*]\((https?://[^)\s]+)\)$""").matchEntire(trimmed)
            if (imgMatch != null) {
                val url = imgMatch.groupValues[1]
                if (url.length <= 2000) {
                    blocks += org.json.JSONObject()
                        .put("object", "block")
                        .put("type", "image")
                        .put(
                            "image",
                            org.json.JSONObject()
                                .put("type", "external")
                                .put("external", org.json.JSONObject().put("url", url)),
                        )
                }
                i++
                continue
            }
            val headingMatch = Regex("""^(#{1,6})\s+(.+)$""").matchEntire(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val type = when (level) {
                    1 -> "heading_1"
                    2 -> "heading_2"
                    else -> "heading_3"
                }
                blocks += org.json.JSONObject()
                    .put("object", "block")
                    .put("type", type)
                    .put(type, org.json.JSONObject().put("rich_text", richTextArray(headingMatch.groupValues[2].take(1800))))
                i++
                continue
            }
            if (trimmed.startsWith("> ")) {
                val quoteBuf = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteBuf += lines[i].trim().removePrefix(">").trimStart()
                    i++
                }
                splitTextChunks(quoteBuf.joinToString("\n").ifEmpty { " " }, 1800).forEach { chunk ->
                    blocks += org.json.JSONObject()
                        .put("object", "block")
                        .put("type", "quote")
                        .put("quote", org.json.JSONObject().put("rich_text", richTextArray(chunk)))
                }
                continue
            }
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                splitTextChunks(trimmed.drop(2).trim().ifEmpty { " " }, 1800).forEach { chunk ->
                    blocks += org.json.JSONObject()
                        .put("object", "block")
                        .put("type", "bulleted_list_item")
                        .put("bulleted_list_item", org.json.JSONObject().put("rich_text", richTextArray(chunk)))
                }
                i++
                continue
            }
            val numMatch = Regex("""^\d+\.\s+(.+)$""").matchEntire(trimmed)
            if (numMatch != null) {
                splitTextChunks(numMatch.groupValues[1].trim().ifEmpty { " " }, 1800).forEach { chunk ->
                    blocks += org.json.JSONObject()
                        .put("object", "block")
                        .put("type", "numbered_list_item")
                        .put("numbered_list_item", org.json.JSONObject().put("rich_text", richTextArray(chunk)))
                }
                i++
                continue
            }
            val paraBuf = mutableListOf<String>()
            while (i < lines.size) {
                val t = lines[i].trim()
                if (t.isEmpty() || t.startsWith("```") || t.startsWith("#") || t.startsWith(">") ||
                    t.startsWith("- ") || t.startsWith("* ") || t == "---" ||
                    Regex("""^!\[[^\]]*]\((https?://[^)\s]+)\)$""").matches(t) ||
                    Regex("""^\d+\.\s+.+$""").matches(t)
                ) break
                paraBuf += t
                i++
            }
            splitTextChunks(paraBuf.joinToString(" ").ifEmpty { trimmed }, 1800).forEach { chunk ->
                blocks += org.json.JSONObject()
                    .put("object", "block")
                    .put("type", "paragraph")
                    .put("paragraph", org.json.JSONObject().put("rich_text", richTextArray(chunk)))
            }
        }
        return blocks
    }

    private fun richTextArray(text: String): org.json.JSONArray {
        val arr = org.json.JSONArray()
        splitTextChunks(text, 1800).forEach { chunk ->
            arr.put(
                org.json.JSONObject()
                    .put("type", "text")
                    .put("text", org.json.JSONObject().put("content", chunk)),
            )
        }
        return arr
    }

    private fun splitTextChunks(text: String, maxLen: Int): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val res = mutableListOf<String>()
        var idx = 0
        while (idx < text.length) {
            res += text.substring(idx, minOf(idx + maxLen, text.length))
            idx += maxLen
        }
        return res
    }

    private fun mapNotionLanguage(lang: String): String = when (lang) {
        "kotlin", "kt" -> "kotlin"
        "java" -> "java"
        "python", "py" -> "python"
        "javascript", "js" -> "javascript"
        "typescript", "ts" -> "typescript"
        "json" -> "json"
        "bash", "sh", "zsh", "shell" -> "shell"
        "rust", "rs" -> "rust"
        "go", "golang" -> "go"
        "c" -> "c"
        "cpp", "c++" -> "c++"
        "csharp", "cs" -> "c#"
        "sql" -> "sql"
        "yaml", "yml" -> "yaml"
        "xml" -> "xml"
        "html" -> "html"
        "css" -> "css"
        "markdown", "md" -> "markdown"
        "dart" -> "dart"
        "swift" -> "swift"
        else -> "plain text"
    }

    private suspend fun requestJson(
        method: String,
        path: String,
        token: String,
        body: org.json.JSONObject?,
    ): org.json.JSONObject {
        val bodyBytes = body?.toString()?.toRequestBody(JSON_MEDIA)
        for (attempt in 0 until 3) {
            val req = Request.Builder()
                .url("$BASE_URL$path")
                .header("Authorization", "Bearer $token")
                .header("Notion-Version", NOTION_VERSION)
                .method(method, bodyBytes)
                .build()
            val resp = client.newCall(req).execute()
            var retryWaitMs = 0L
            resp.use { r ->
                val rawBody = r.body?.string().orEmpty()
                if (r.code == 429 && attempt < 2) {
                    val waitSec = r.header("Retry-After")?.toLongOrNull()?.coerceIn(1L, 10L) ?: 2L
                    retryWaitMs = waitSec * 1_000L
                    return@use
                }
                val parsed = runCatching { org.json.JSONObject(rawBody) }.getOrNull() ?: org.json.JSONObject()
                if (r.code in 200..299) {
                    return parsed
                }
                val msg = parsed.optString("message").takeIf { it.isNotBlank() } ?: "Notion 请求失败 (HTTP ${r.code})"
                throw IllegalStateException(msg)
            }
            if (retryWaitMs > 0L) delay(retryWaitMs)
        }
        throw IllegalStateException("Notion 请求频繁限流，请稍后重试")
    }
}
