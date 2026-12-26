package org.linuxdo.android.net.gecko

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.linuxdo.android.Config
import org.linuxdo.android.data.SessionStore
import org.linuxdo.android.net.NetDiagnostics
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val LINKED_H5_CONTEXT_PREFIX = "linuxdo-h5-"

internal enum class GeckoProxyMode(val wireValue: String) {
    SYSTEM_DEFAULT("off"),
    DIRECT_BYPASS("direct"),
    HTTP_RELAY("http"),
}

/** 为现有认证 HTML 提供 Gecko 的脚本调用和 Native 回调，不改变登录协议。 */
class GeckoAuthBridge private constructor(
    private val session: GeckoSession,
    private val extension: WebExtension,
    private val onReady: (String) -> Unit,
    private val onCallback: (String, String) -> Unit,
    private val sessionGeneration: Long?,
) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val pending = mutableMapOf<String, CompletableDeferred<String>>()
    private var connection = CompletableDeferred<WebExtension.Port>()
    private var activePort: WebExtension.Port? = null
    private var closed = false

    init {
        session.webExtensionController.setMessageDelegate(
            extension,
            object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    val sender = port.sender
                    val origin = Uri.parse(sender.url)
                    val host = origin.host
                    val isAllowedHost = host == Config.HOST || host?.endsWith(".${Config.HOST}") == true
                    if (closed || sender.session !== session || !sender.isTopLevel ||
                        origin.scheme != "https" || !isAllowedHost
                    ) {
                        // 此时尚未调用 setDelegate 注册断开监听；仅发关闭指令交由 JS 侧单向断连，
                        // 绝不在 Java 侧调用 port.disconnect()，避免与 GeckoView 异步 Disconnect 竞态二次 shutdownNative 崩溃。
                        runCatching { port.postMessage(JSONObject().put("command", "disconnect")) }
                        return
                    }
                    if (activePort === port) return
                    activePort?.let { oldPort ->
                        disconnect(oldPort)
                        retirePort(oldPort)
                    }
                    activePort = port
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            if (closed || activePort !== port) return
                            val payload = message as? JSONObject ?: return
                            when (payload.optString("type")) {
                                "ready" -> onReady(payload.optString("url").ifBlank { sender.url })
                                "callback" -> onCallback(payload.optString("name"), payload.optString("payload"))
                                "response" -> {
                                    val result = pending.remove(payload.optString("id")) ?: return
                                    if (payload.has("error")) {
                                        result.completeExceptionally(IllegalStateException(payload.optString("error")))
                                    } else {
                                        result.complete(payload.optString("value", "null"))
                                    }
                                }
                            }
                        }

                        override fun onDisconnect(port: WebExtension.Port) {
                            disconnect(port)
                        }
                    })
                    if (!connection.isCompleted) connection.complete(port)
                }
            },
            NATIVE_APP,
        )
    }

    private fun disconnect(port: WebExtension.Port) {
        if (activePort !== port) return
        activePort = null
        val waiting = pending.values.toList()
        pending.clear()
        val oldConnection = connection
        if (!closed) connection = CompletableDeferred()
        oldConnection.cancel(CancellationException("认证页面已切换"))
        waiting.forEach { it.completeExceptionally(IllegalStateException("认证页面已切换")) }
    }

    private suspend fun request(command: String, arguments: JSONObject = JSONObject()): String =
        withContext(Dispatchers.Main.immediate) {
            check(!closed) { "认证会话已关闭" }
            withTimeout(10_000L) {
                val port = connection.await()
                check(!closed && activePort === port) { "认证页面已切换或关闭" }
                val requestId = UUID.randomUUID().toString()
                val result = CompletableDeferred<String>()
                pending[requestId] = result
                try {
                    port.postMessage(arguments.put("id", requestId).put("command", command))
                    result.await()
                } finally {
                    pending.remove(requestId)
                }
            }
        }

    fun evaluateJavascript(script: String, callback: (String?) -> Unit = {}) {
        scope.launch {
            try {
                callback(request("evaluate", JSONObject().put("script", script)))
            } catch (_: CancellationException) {
                if (!closed) callback(null)
            } catch (error: Exception) {
                Log.w(TAG, "认证脚本执行失败: ${error.message}")
                if (!closed) callback(null)
            }
        }
    }

    suspend fun readCookies(): JSONArray {
        check(session.settings.contextId?.startsWith(LINKED_H5_CONTEXT_PREFIX) != true) { "隔离 H5 不允许回读主站 Cookie" }
        return JSONArray(request("cookies"))
    }

    suspend fun observeInAppPage(): JSONObject = JSONObject(request("observeInAppPage"))

    suspend fun prepareAuthCookies(cookies: Map<String, String>) {
        check(session.settings.contextId?.startsWith(LINKED_H5_CONTEXT_PREFIX) != true) { "隔离 H5 不允许清理主站 Cookie" }
        request("prepareAuth", JSONObject().put("cookies", JSONObject(cookies)))
    }

    suspend fun prepareInAppSessionCookies(
        cookies: Map<String, String>,
        challengedClearances: Set<String>,
        cfClearanceExpiresAtMs: Long = 0L,
    ) {
        val payload = JSONObject()
            .put("cookies", JSONObject(cookies))
            .put("challengedClearances", JSONArray(challengedClearances.toList()))
            .put("generation", sessionGeneration?.toString() ?: JSONObject.NULL)
        if (cfClearanceExpiresAtMs > 0L) {
            payload.put("cfClearanceExpiresAtMs", cfClearanceExpiresAtMs)
        }
        val contextId = session.settings.contextId
        if (contextId?.startsWith(LINKED_H5_CONTEXT_PREFIX) == true) {
            request("prepareIsolatedInAppSession", payload.put("contextId", contextId))
        } else {
            request("prepareInAppSession", payload)
        }
    }

    suspend fun readCfClearanceExpiries(): Map<String, Long> {
        val array = readCookies()
        val nowMs = System.currentTimeMillis()
        val result = linkedMapOf<String, Long>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (!item.optString("name").equals("cf_clearance", ignoreCase = true)) continue
            val value = item.optString("value").trim()
            if (value.isEmpty()) continue
            val expMs = if (item.has("expirationDate")) {
                (item.optDouble("expirationDate", 0.0) * 1_000.0).toLong()
            } else {
                0L
            }
            if (expMs in 1L..nowMs) continue
            val normalizedExp = expMs.coerceAtLeast(0L)
            result[value] = maxOf(result[value] ?: 0L, normalizedExp)
        }
        return result
    }

    suspend fun clearCfClearance() {
        request("clearCf")
    }

    /** 当前文档是否命中各组标记词，返回 组名 -> 是否命中。 */
    suspend fun probeMarkers(groups: Map<String, List<String>>): Map<String, Boolean> {
        val payload = JSONObject()
        groups.forEach { (name, words) -> payload.put(name, JSONArray(words)) }
        val raw = request("markers", JSONObject().put("groups", payload))
        val result = JSONObject(raw)
        return groups.keys.associateWith { result.optBoolean(it) }
    }

    /** 在当前同源 CF 挑战页挂载站点公开 Turnstile widget 尝试 Preclearance 静默预签，不走 page.eval。 */
    suspend fun injectPreclearanceAssist(sitekey: String): String =
        JSONTokener(
            request("injectPreclearanceAssist", JSONObject().put("sitekey", sitekey)),
        ).nextValue()?.toString().orEmpty()

    /** 在轻量同源 bootstrap 页面（如 /robots.txt）挂载公开 Turnstile widget 执行 Preclearance 预签。 */
    suspend fun injectStandalonePreclearance(sitekey: String): String =
        JSONTokener(
            request("injectStandalonePreclearance", JSONObject().put("sitekey", sitekey)),
        ).nextValue()?.toString().orEmpty()

    /** 安全卸载当前挑战页已挂载的 Preclearance Assist widget。 */
    suspend fun stopPreclearanceAssist() {
        if (!isConnected()) return
        runCatching {
            withTimeoutOrNull(1_500L) { request("stopPreclearanceAssist") }
        }
    }

    /** 用 Gecko 自己的网络栈请求 /cdn-cgi/trace，供与 OkHttp 出口对照。 */
    suspend fun readEgressTrace(): String = JSONTokener(request("trace")).nextValue()?.toString().orEmpty()

    data class WebmailFillResult(val filled: Boolean, val submitted: Boolean)

    suspend fun fillWebmailLogin(address: String, password: String, autoSubmit: Boolean): WebmailFillResult {
        val raw = request(
            "fillWebmailLogin",
            JSONObject()
                .put("address", address)
                .put("password", password)
                .put("autoSubmit", autoSubmit),
        )
        return runCatching {
            val json = JSONObject(raw)
            WebmailFillResult(
                filled = json.optBoolean("filled"),
                submitted = json.optBoolean("submitted"),
            )
        }.getOrDefault(WebmailFillResult(filled = false, submitted = false))
    }

    /** WebExtension 内容脚本端口是否已与当前同源文档建立连接。 */
    fun isConnected(): Boolean = !closed && activePort != null

    fun close() {
        if (closed) return
        closed = true
        val port = activePort
        activePort = null
        val waiting = pending.values.toList()
        pending.clear()
        connection.cancel()
        waiting.forEach { it.cancel() }
        scope.cancel()
        session.webExtensionController.setMessageDelegate(extension, null, NATIVE_APP)
        port?.let(::retirePort)
    }

    data class MainSiteChallengeSnapshot(
        val clearances: List<String> = emptyList(),
        val clearanceExpiriesMs: Map<String, Long> = emptyMap(),
        val challengeCompletedAtMs: Long = 0L,
        val headerClearanceAtMs: Long = 0L,
    )

    companion object {
        private const val TAG = "GeckoAuthBridge"
        private const val NATIVE_APP = "linuxdoAuth"
        private const val EXTENSION_ID = "linuxdo-auth@linuxdo.android"
        private const val COOKIE_CONTROL_APP = "linuxdoCookieControl"
        private var extensionResult: GeckoResult<WebExtension>? = null
        private var cookieExtension: WebExtension? = null
        private var cookiePort: WebExtension.Port? = null
        private var cookieConnection = CompletableDeferred<WebExtension.Port>()
        private val cookieRequests = mutableMapOf<String, CompletableDeferred<JSONObject>>()
        private val cookieScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
        private var boundSessionStore: SessionStore? = null
        @Volatile private var desiredProxyMode: GeckoProxyMode = GeckoProxyMode.SYSTEM_DEFAULT
        @Volatile private var desiredBypassProxyPort: Int = 0
        @Volatile private var lastSyncedProxyConfig: Pair<GeckoProxyMode, Int>? = null

        internal fun bindSessionStore(store: SessionStore) {
            boundSessionStore = store
        }

        private fun handleObservedTurnstileSitekey(payload: JSONObject) {
            val store = boundSessionStore ?: return
            val sitekey = payload.optString("sitekey").trim()
            if (sitekey.isEmpty()) return
            val rawPath = payload.optString("hostPath", "/").trim().ifBlank { "/" }
            val safePath = rawPath.substringBefore('?').substringBefore('#').take(64).ifBlank { "/" }
            val pageStatus = payload.optInt("pageStatus", 200)
            val saved = store.savePublicTurnstileSitekey(sitekey, "Gecko网络观测($safePath)")
            NetDiagnostics.logThrottled(
                key = "turnstile-net-observe-$sitekey-$safePath",
                windowMs = 30_000L,
                message = "[Turnstile探测] 网络观测命中 path=$safePath status=$pageStatus key=${sitekey.take(10)}… accepted=$saved",
            )
        }

        private fun isAuthCookieIdentityChange(url: HttpUrl, method: String): Boolean {
            val path = url.encodedPath.removeSuffix(".json")
            if (Regex("^/(login|logout|auth)(/|$)").containsMatchIn(path) ||
                Regex("^/u/(admin-login|activate-account|email-login|password-reset)(/|$)").containsMatchIn(path) ||
                Regex("^/admin/users/[^/]+/impersonate(/|$)").containsMatchIn(path)
            ) return true
            return (path == "/session" || path.startsWith("/session/")) &&
                !(method in setOf("GET", "HEAD") && path in setOf("/session/current", "/session/csrf", "/session/sso_provider"))
        }

        private suspend fun handleAuthCookieRequest(request: JSONObject): JSONObject {
            val store = boundSessionStore ?: return JSONObject().put("value", false)
            val generationText = request.optString("generation").takeUnless { it.isBlank() || it == "null" }
            val requestedGeneration = generationText?.toLongOrNull()
            val generation = store.sessionGeneration
            if ((generationText != null && requestedGeneration == null) ||
                (requestedGeneration != null && requestedGeneration != generation) ||
                store.sessionChanging || store.isSessionRecoveryPending()
            ) return JSONObject().put("value", false)
            var accepted = true
            var cookieHeader: String? = null
            when (request.optString("command")) {
                "readAuthCookies" -> {
                    if (requestedGeneration == null) {
                        if (request.optString("mode") != "shared") return JSONObject().put("value", false)
                        val currentToken = store.storedCookies()[Config.SESSION_COOKIE]
                        val presentTokens = request.optJSONArray("presentTokens")
                        val alreadyAuthorized = currentToken != null && presentTokens != null &&
                            presentTokens.length() in 1..8 &&
                            (0 until presentTokens.length()).any { presentTokens.optString(it) == currentToken }
                        if (!alreadyAuthorized) {
                            return JSONObject().put("value", true).put("bound", false)
                                .put("generation", generation.toString()).put("cookies", JSONObject())
                        }
                    }
                }
                "applyAuthCookieResponse" -> {
                    if (requestedGeneration == null || request.optString("mode") != "shared" || request.optBoolean("challenged")) {
                        return JSONObject().put("value", false)
                    }
                    val url = request.optString("url").toHttpUrlOrNull()
                        ?.takeIf { it.isHttps && it.host == Config.HOST && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() }
                        ?: return JSONObject().put("value", false)
                    val method = request.optString("method")
                    if (method.isBlank() || isAuthCookieIdentityChange(url, method)) return JSONObject().put("value", false)
                    val sentToken = request.optString("sentToken").takeIf(String::isNotBlank)
                        ?: return JSONObject().put("value", false)
                    val headers = request.optJSONArray("headers") ?: return JSONObject().put("value", false)
                    if (headers.length() !in 1..8) return JSONObject().put("value", false)
                    val now = System.currentTimeMillis()
                    val candidates = (0 until headers.length()).map { index -> Cookie.parse(url, headers.optString(index)) }
                    if (candidates.any {
                            it == null || it.name != Config.SESSION_COOKIE || it.domain != Config.HOST || it.path != "/" ||
                                (it.expiresAt > now && it.value.isNotBlank() && (!it.secure || !it.httpOnly))
                        }) return JSONObject().put("value", false)
                    val cookie = candidates.filterNotNull().distinctBy { it.toString() }.singleOrNull()
                        ?: return JSONObject().put("value", false)
                    cookieHeader = headers.optString(0).trim().replace(Regex(";\\s*domain\\s*=[^;]+", RegexOption.IGNORE_CASE), "")
                    store.applyResponseCookies(
                        listOf(cookie),
                        requestUrl = url.toString(),
                        requestGeneration = generation,
                        sentCookies = mapOf(Config.SESSION_COOKIE to sentToken),
                        source = "Gecko HTTP ${request.optInt("status")}",
                        deferAuthTokenDeletion = true,
                    )
                    if (store.sessionChanging || store.sessionGeneration != generation) return JSONObject().put("value", false)
                    val expectedToken = cookie.value.takeIf { it.isNotBlank() && cookie.expiresAt > System.currentTimeMillis() }
                    val storedToken = store.storedCookies()[Config.SESSION_COOKIE]
                    // _t 删除已暂缓待二次核验时，Gecko 侧同步不写删 Cookie 头，待确认未登录后由主存储清除并经 readAuthCookies 同步。
                    val deletionDeferred = expectedToken == null && !storedToken.isNullOrBlank() && storedToken == sentToken
                    if (deletionDeferred) {
                        cookieHeader = null
                    }
                    accepted = storedToken == expectedToken || deletionDeferred
                }
                else -> return JSONObject().put("value", false)
            }
            return JSONObject()
                .put("value", accepted)
                .put("bound", true)
                .put("generation", generation.toString())
                .put("cookieHeader", cookieHeader ?: JSONObject.NULL)
                .put("cookies", JSONObject(store.storedCookies().filterKeys { it == Config.SESSION_COOKIE }))
        }

        /**
         * GeckoView 135 缺陷兜底：WebExtension.Port.disconnectFromExtension() 未判空 delegate、也未检查 disconnected，
         * 若 Java 侧主动调 port.disconnect() 先执行了一次 EventDispatcher.shutdown() + dispose(false)，
         * 主线程 Looper 中已排队的 GeckoView:WebExtension:Disconnect 再次触发 shutdownNative() 会直接 NullHandle() 闪退。
         * 因此退役旧端口时仅切换为空回调释放引用并通知 JS 侧单向断连，确保 shutdown() 仅执行一次。
         */
        private val NOOP_PORT_DELEGATE = object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, port: WebExtension.Port) = Unit
            override fun onDisconnect(port: WebExtension.Port) = Unit
        }

        private fun retirePort(port: WebExtension.Port) {
            runCatching { port.setDelegate(NOOP_PORT_DELEGATE) }
            runCatching { port.postMessage(JSONObject().put("command", "disconnect")) }
        }

        private fun ensureExtensionResult(runtime: GeckoRuntime): GeckoResult<WebExtension> {
            extensionResult?.let { return it }
            val result = runtime.webExtensionController.ensureBuiltIn("resource://android/assets/gecko-auth/", EXTENSION_ID)
            extensionResult = result
            result.accept(
                { value ->
                    if (value != null) {
                        bindCookieControl(value)
                    } else if (extensionResult === result) {
                        extensionResult = null
                    }
                },
                {
                    if (extensionResult === result) {
                        extensionResult = null
                    }
                },
            )
            return result
        }

        /** GeckoRuntime 刚创建时尽早安装并绑定 Cookie 控制桥，避免 background.js 冷启动空窗期反复建连/断连。 */
        internal fun warmUpExtension(runtime: GeckoRuntime) {
            runCatching { ensureExtensionResult(runtime) }
        }

        private suspend fun installedExtension(context: Context): WebExtension {
            val result = ensureExtensionResult(GeckoManager.getOrCreateRuntime(context))
            val extension = suspendCancellableCoroutine<WebExtension> { continuation ->
                result.accept(
                    { value ->
                        if (continuation.isActive) {
                            if (value != null) continuation.resume(value)
                            else {
                                if (extensionResult === result) extensionResult = null
                                continuation.resumeWithException(IllegalStateException("认证扩展未安装"))
                            }
                        }
                    },
                    { error ->
                        if (extensionResult === result) extensionResult = null
                        if (continuation.isActive) continuation.resumeWithException(error ?: IllegalStateException("认证扩展安装失败"))
                    },
                )
            }
            bindCookieControl(extension)
            return extension
        }

        private fun disconnectCookieControl(port: WebExtension.Port) {
            if (cookiePort !== port) return
            cookiePort = null
            lastSyncedProxyConfig = null
            cookieConnection = CompletableDeferred()
            val waiting = cookieRequests.values.toList()
            cookieRequests.clear()
            waiting.forEach { it.complete(JSONObject().put("value", false)) }
        }

        private fun bindCookieControl(extension: WebExtension) {
            if (cookieExtension === extension) return
            cookiePort?.let { old ->
                disconnectCookieControl(old)
                retirePort(old)
            }
            cookieExtension = extension
            extension.setMessageDelegate(object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    val sender = port.sender
                    if (sender.webExtension.id != EXTENSION_ID || sender.session != null ||
                        sender.environmentType != WebExtension.MessageSender.ENV_TYPE_EXTENSION) {
                        runCatching { port.postMessage(JSONObject().put("command", "disconnect")) }
                        return
                    }
                    if (cookiePort === port) return
                    cookiePort?.let { old ->
                        disconnectCookieControl(old)
                        retirePort(old)
                    }
                    cookiePort = port
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            if (cookiePort !== port) return
                            val response = message as? JSONObject ?: return
                            if (response.optString("type") == "authCookieRequest") {
                                cookieScope.launch {
                                    val result = try {
                                        handleAuthCookieRequest(response)
                                    } catch (error: Exception) {
                                        NetDiagnostics.log("Gecko 会话Cookie同步未完成: ${error.javaClass.simpleName}")
                                        JSONObject().put("value", false)
                                    }
                                    if (cookiePort === port) {
                                        runCatching {
                                            port.postMessage(result.put("id", response.optString("id")).put("command", "authCookieResult"))
                                        }
                                    }
                                }
                                return
                            }
                            if (response.optString("type") == "turnstileSitekeyObserved") {
                                handleObservedTurnstileSitekey(response)
                                return
                            }
                            cookieRequests.remove(response.optString("id"))?.complete(response)
                        }

                        override fun onDisconnect(port: WebExtension.Port) = disconnectCookieControl(port)
                    })
                    val pendingMode = desiredProxyMode
                    val pendingBypassPort = desiredBypassProxyPort
                    val sent = runCatching {
                        port.postMessage(
                            JSONObject()
                                .put("id", "sync-bypass-${UUID.randomUUID()}")
                                .put("command", "setBypassProxy")
                                .put("mode", pendingMode.wireValue)
                                .put("port", pendingBypassPort),
                        )
                    }.isSuccess
                    if (sent) {
                        lastSyncedProxyConfig = pendingMode to pendingBypassPort
                    }
                    if (!cookieConnection.isCompleted) cookieConnection.complete(port)
                }
            }, COOKIE_CONTROL_APP)
        }

        private suspend fun sendCookieControlCommand(
            context: Context,
            payload: JSONObject,
            timeoutMs: Long = 5_000L,
        ): JSONObject? = withContext(Dispatchers.Main.immediate) {
            try {
                withTimeoutOrNull(timeoutMs) {
                    installedExtension(context)
                    val port = cookieConnection.await()
                    val id = UUID.randomUUID().toString()
                    val response = CompletableDeferred<JSONObject>()
                    cookieRequests[id] = response
                    try {
                        port.postMessage(JSONObject(payload.toString()).put("id", id))
                        response.await()
                    } finally {
                        cookieRequests.remove(id)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Gecko Cookie 控制命令失败 (${payload.optString("command")}): ${error.message}")
                null
            }
        }

        suspend fun clearMainSiteCookies(context: Context): Boolean =
            sendCookieControlCommand(context, JSONObject().put("command", "clearSiteCookies"))
                ?.optBoolean("value", false) == true

        /** 仅定点清除主站默认容器中的 cf_clearance（可选顺带剥离 _t/_forum_session），保留 __cf_bm / _cfuvid 等信誉 Cookie。 */
        suspend fun clearMainSiteCfClearance(
            context: Context,
            onlyValues: Collection<String> = emptyList(),
            stripAuthCookies: Boolean = false,
        ): Boolean {
            val payload = JSONObject().put("command", "clearCfClearance")
            if (onlyValues.isNotEmpty()) {
                payload.put("onlyValues", JSONArray(onlyValues.toList()))
            }
            if (stripAuthCookies) {
                payload.put("stripAuthCookies", true)
            }
            return sendCookieControlCommand(context, payload)?.optBoolean("value", false) == true
        }

        /** 清理主站默认容器里的旧 cf_clearance 并注入会话 Cookie，供具体目标 URL 静默补签携带登录态。 */
        suspend fun prepareTargetChallengeCookies(
            context: Context,
            cookies: Map<String, String>,
        ): Boolean = sendCookieControlCommand(
            context,
            JSONObject()
                .put("command", "prepareTargetChallenge")
                .put("cookies", JSONObject(cookies)),
        )?.optBoolean("value", false) == true

        /** 优先从 Gecko 内存 Cookie 与响应头实时拦截记录中读取主站 cf_clearance 及挑战完成时间戳。 */
        suspend fun readMainSiteChallengeSnapshot(context: Context): MainSiteChallengeSnapshot {
            val response = sendCookieControlCommand(
                context,
                JSONObject().put("command", "readCfClearances"),
                timeoutMs = 2_500L,
            ) ?: return MainSiteChallengeSnapshot()
            val nowMs = System.currentTimeMillis()
            val array = response.optJSONArray("clearances")
            val values = if (array == null) emptyList() else buildList {
                for (index in 0 until array.length()) {
                    array.optString(index).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
            val expiriesObj = response.optJSONObject("clearanceExpiriesMs")
            val expiries = linkedMapOf<String, Long>()
            if (expiriesObj != null) {
                val keys = expiriesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next().trim()
                    if (key.isEmpty()) continue
                    val expMs = expiriesObj.optLong(key, 0L)
                    if (expMs > nowMs) {
                        expiries[key] = expMs
                    }
                }
            }
            return MainSiteChallengeSnapshot(
                clearances = values,
                clearanceExpiriesMs = expiries,
                challengeCompletedAtMs = response.optLong("challengeCompletedAt", 0L),
                headerClearanceAtMs = response.optLong("headerClearanceAt", 0L),
            )
        }

        /** 优先从 Gecko 内存 Cookie 与响应头实时拦截记录中读取主站 cf_clearance，避免苦等 SQLite 异步落盘。 */
        suspend fun readMainSiteCfClearances(context: Context): List<String> =
            readMainSiteChallengeSnapshot(context).clearances

        /**
         * 同步 GeckoView 代理模式（系统默认 / 剥离系统代理直连物理网卡 / 本地物理中继兜底）。
         * 仅记录期望配置并在已建立的扩展控制端口上直接投递，严禁反调 GeckoManager 触发重入死循环。
         */
        internal fun syncProxyConfig(mode: GeckoProxyMode, port: Int = 0) {
            val normalizedPort = if (mode == GeckoProxyMode.HTTP_RELAY && port > 0) port else 0
            val normalizedMode = if (mode == GeckoProxyMode.HTTP_RELAY && normalizedPort <= 0) {
                GeckoProxyMode.SYSTEM_DEFAULT
            } else {
                mode
            }
            desiredProxyMode = normalizedMode
            desiredBypassProxyPort = normalizedPort
            val targetConfig = normalizedMode to normalizedPort
            val activePort = cookiePort ?: return
            if (lastSyncedProxyConfig == targetConfig) return
            val sent = runCatching {
                activePort.postMessage(
                    JSONObject()
                        .put("id", "sync-bypass-${UUID.randomUUID()}")
                        .put("command", "setBypassProxy")
                        .put("mode", normalizedMode.wireValue)
                        .put("port", normalizedPort),
                )
            }.isSuccess
            if (sent) {
                lastSyncedProxyConfig = targetConfig
            }
        }

        suspend fun create(
            context: Context,
            session: GeckoSession,
            onReady: (String) -> Unit,
            onCallback: (String, String) -> Unit,
        ): GeckoAuthBridge {
            val generation = boundSessionStore?.sessionGeneration
            return withContext(Dispatchers.Main.immediate) {
                GeckoAuthBridge(session, installedExtension(context), onReady, onCallback, generation)
            }
        }
    }
}
