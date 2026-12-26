package org.linuxdo.android.net

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Button
import android.util.TypedValue
import android.graphics.drawable.GradientDrawable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.linuxdo.android.BuildConfig
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import org.linuxdo.android.Config
import org.linuxdo.android.data.Diagnostics
import org.linuxdo.android.data.SessionStore
import org.linuxdo.android.data.TopicRepository
import org.linuxdo.android.net.gecko.GeckoAuthBridge
import org.linuxdo.android.net.gecko.GeckoManager
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebRequestError
import kotlinx.coroutines.SupervisorJob
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

/** 附件链接经后台 Headless Gecko 预热过盾与重定向解析后的结果。 */
data class AttachmentPrewarmResult(
    val cleared: Boolean,
    val resolvedUrl: String? = null,
    val tempFile: java.io.File? = null,
    val contentType: String? = null,
    val contentDisposition: String? = null,
)

/** 自动触发入口的失败退避；调用方只结算实际尝试，取消和已有凭据直接跳过不结算失败。 */
internal class AutomaticPrewarmBackoff(private val cooldownMs: Long) {
    private var generation = Long.MIN_VALUE
    private var retryAfterElapsed = 0L

    init { require(cooldownMs > 0L) }

    @Synchronized
    fun remainingMs(currentGeneration: Long, nowElapsed: Long): Long {
        if (generation != currentGeneration) {
            generation = currentGeneration
            retryAfterElapsed = 0L
        }
        return (retryAfterElapsed - nowElapsed).coerceAtLeast(0L)
    }

    @Synchronized
    fun recordResult(expectedGeneration: Long, currentGeneration: Long, nowElapsed: Long, succeeded: Boolean): Boolean {
        if (expectedGeneration != currentGeneration) return false
        generation = currentGeneration
        retryAfterElapsed = if (succeeded) 0L else nowElapsed + cooldownMs
        return true
    }
}

@Suppress("DEPRECATION")
internal fun Dialog.showVerificationSheet(content: View, dark: Boolean) {
    val container = FrameLayout(context)
    container.addView(content, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM,
    ))
    ViewCompat.setOnApplyWindowInsetsListener(container) { view, insets ->
        val safeInsets = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
        )
        view.setPadding(safeInsets.left, safeInsets.top, safeInsets.right, safeInsets.bottom)
        insets
    }
    container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        // 使用弹窗当前可用高度，分屏、旋转和键盘变化时都重新测量。
        val availableHeight = (container.height - container.paddingTop - container.paddingBottom).coerceAtLeast(0)
        val sheetHeight = (availableHeight * 0.92f).roundToInt()
        if (content.layoutParams.height != sheetHeight) {
            content.layoutParams = content.layoutParams.apply { height = sheetHeight }
        }
    }
    setContentView(container)
    window?.apply {
        WindowCompat.setDecorFitsSystemWindows(this, false)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        statusBarColor = Color.TRANSPARENT
        navigationBarColor = Color.TRANSPARENT
        attributes = attributes.apply {
            dimAmount = 0.5f
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }
    show()
    window?.apply {
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        WindowCompat.getInsetsController(this, decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    ViewCompat.requestApplyInsets(container)
}

/**
 * 全应用唯一的 WebView 会话:
 * - 登录/交互验证时被界面显示出来;
 * - 其余时间躺在界面下层,用于静默通过 Cloudflare 挑战,或作为路径 B 的网络层。
 * 同一个 WebView 与同一个固定 UA,才能保证 cf_clearance 与后续请求的特征一致。
 */
class BrowserSession(
    private val appContext: Context,
    val userAgent: String,
    private val store: SessionStore,
    private val diagnostics: Diagnostics,
    private val httpClientProvider: (() -> OkHttpClient)? = null,
    private val isProxyOrVpnActiveProvider: (() -> Boolean)? = null,
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var webViewInstance: WebView? = null
    private var authWebView: WebView? = null
    private var pendingAuthHtml: String? = null
    private var authHtmlInjected: Boolean = false
    private var cfCompletionProbing: Boolean = false
    private var cfQuietRounds: Int = 0
    private val pending = ConcurrentHashMap<String, CompletableDeferred<TransportResult>>()
    private val probeRequests = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val solveMutex = Mutex()

    @Volatile
    private var finishedCount = 0
    @Volatile
    private var hasMainFrameError = false

    /**
     * 全屏验证页的阶段。验证页只由可见的 [mainGeckoView] 完成，状态也只看它；
     * 隐藏的系统 WebView 没有 ECH，直连时连不上 /challenge，不能再拿它的加载结果驱动界面。
     */
    private enum class VerifyPhase { IDLE, RUNNING, DONE }

    @Volatile private var verifyPhase = VerifyPhase.IDLE
    private var verificationStartedAt = 0L

    /** 本轮验证的 Gecko 页面是否已加载完一页站内文档。 */
    @Volatile private var verificationPageLoaded = false

    /** 本轮验证的 Gecko 主框架加载失败（连不上、证书错误），显示 Gecko 自己的错误页。 */
    @Volatile private var verifyLoadFailed = false

    /** 本轮验证页超时未加载完成的诊断是否已记录，避免界面每 150ms 轮询时重复写日志。 */
    @Volatile private var verifyStallLogged = false
    @Volatile private var verifyStallReason: String? = null
    @Volatile private var lastVerifyEgressTraceAt: Long = 0L

    /** 静默安全验证阶段：静默验证中保持无感状态，仅确认过不了时转为 NEEDS_MANUAL 提示手工点选。 */
    enum class SilentVerifyPhase { IDLE, VERIFYING, NEEDS_MANUAL }

    data class SilentVerifyUiState(
        val phase: SilentVerifyPhase = SilentVerifyPhase.IDLE,
        val startedAtElapsed: Long = 0L,
        val promotableReady: Boolean = false,
        val reason: String = "",
    )

    private val _silentVerifyUiState = MutableStateFlow(SilentVerifyUiState())
    val silentVerifyUiState: StateFlow<SilentVerifyUiState> = _silentVerifyUiState.asStateFlow()

    /** 本轮验证页首次到达源站（Discourse 404）的时间，0 表示尚未到达。 */
    @Volatile private var verifyOriginReachedAt = 0L
    @Volatile private var lastAuthenticatedUser: org.linuxdo.android.data.DiscourseUser? = null

    /** 离屏真实视口 mainGeckoView 静默补签与超时保活预热态（供原地升格零重载复用）。 */
    @Volatile private var silentMainActive = false
    @Volatile private var lightweightTurnstileActive = false
    @Volatile private var silentMainLoadFailed = false
    @Volatile private var silentMainLoadErrorCategory = 0
    @Volatile private var silentMainLoadErrorCode = 0
    @Volatile private var silentMainPageLoaded = false
    @Volatile private var silentMainUnsuccessfulStopAt = 0L
    @Volatile private var silentMainLastPageStartAt = 0L
    @Volatile private var silentMainInChallengeTitle = false
    @Volatile private var silentMainSawChallenge = false
    @Volatile private var silentMainOriginReachedAt = 0L
    @Volatile private var silentMainTitleShownAt = 0L
    @Volatile private var silentMainStaleClearances: Set<String> = emptySet()
    @Volatile private var silentMainTurnstileSignal: String? = null
    @Volatile private var silentMainTurnstileSignalAt = 0L

    enum class PreclearanceWaitOutcome { NONE, REFRESHED, FAILED_OR_TIMEOUT }

    private var networkSwitchTurnstileJob: Job? = null
    private var clearanceRenewalJob: Job? = null
    @Volatile private var activeSwitchPreclearanceFlight: kotlinx.coroutines.CompletableDeferred<Boolean>? = null
    @Volatile private var lastLightweightTurnstileAtElapsed = 0L
    @Volatile private var lastLightweightTurnstileNetGen = -1L
    private val switchRouteEpochCounter = java.util.concurrent.atomic.AtomicLong(1L)

    @Volatile private var promotableChallengeActive = false
    @Volatile private var promotableChallengeExpiresAt = 0L
    @Volatile private var promotableChallengeNetworkGeneration = -1L
    @Volatile private var promotableChallengeRouteEpoch = -1L
    @Volatile private var promotableChallengeSessionGeneration = -1L
    @Volatile private var promotableChallengeStaleClearances: Set<String> = emptySet()
    @Volatile private var promotableChallengeSawChallenge = false
    @Volatile private var promotableChallengeLoaded = false
    @Volatile private var promotableChallengeTitleShownAt = 0L
    private var promotableCleanupJob: Job? = null

    private enum class PreclearanceState { IDLE, PENDING, RENDERED, TOKEN, STOPPED }
    @Volatile private var preclearanceState = PreclearanceState.IDLE
    @Volatile private var preclearanceInjections = 0
    @Volatile private var preclearanceAttemptedInCurrentDoc = false
    @Volatile private var preclearanceDocRetries = 0
    @Volatile private var preclearanceTokenReceivedAt = 0L
    @Volatile private var preclearanceStartedAt = 0L
    @Volatile private var preclearanceDocSeq = 0
    @Volatile private var preclearanceInteractiveRequested = false
    @Volatile private var preclearanceTransientError = false

    fun consumeAuthenticatedUser(): org.linuxdo.android.data.DiscourseUser? =
        lastAuthenticatedUser.also { lastAuthenticatedUser = null }

    private fun parseAuthenticatedUser(userObj: JSONObject?): org.linuxdo.android.data.DiscourseUser? {
        if (userObj == null) return null
        val id = userObj.optLong("id", 0L)
        val username = userObj.optString("username").trim()
        if (id <= 0L || username.isBlank()) return null
        val anim = userObj.optString("animated_avatar").takeIf { it.isNotBlank() }
        val seeSignatures = if (userObj.has("see_signatures") && !userObj.isNull("see_signatures")) {
            userObj.optBoolean("see_signatures")
        } else null
        val gamificationScore = if (userObj.has("gamification_score") && !userObj.isNull("gamification_score")) {
            userObj.optInt("gamification_score")
        } else null
        return org.linuxdo.android.data.DiscourseUser(
            id = id,
            username = username,
            name = userObj.optString("name").takeIf { it.isNotBlank() },
            avatarTemplate = userObj.optString("avatar_template").takeIf { it.isNotBlank() },
            animatedAvatar = anim,
            trustLevel = if (userObj.has("trust_level") && !userObj.isNull("trust_level")) userObj.optInt("trust_level") else null,
            seeSignatures = seeSignatures,
            gamificationScore = gamificationScore,
        )
    }

    /** 进入本轮验证前已存在的 cf_clearance，再次读到它们不算新签发。 */
    private var verifyStaleClearances: Set<String> = emptySet()
    private var verifyProbeJob: Job? = null
    private var prewarmJob: Job? = null
    private val automaticPrewarmBackoff = AutomaticPrewarmBackoff(2 * 60_000L)
    private var mainGeckoInitJob: Job? = null
    @Volatile private var mainGeckoBridgeAutoStartVerify = false

    /** 系统 WebView 的 /challenge 导航是否已穿过 Cloudflare 到达 Discourse 源站（返回源站 404），供路径 B 判断就绪。 */
    @Volatile private var challengeOriginReached = false

    /** 验证页是否已确认存在需要人工交互的挑战组件（如 Turnstile），仅在为 true 时揭开遮罩露出验证页。 */
    @Volatile private var verificationNeedsInteraction = false

    /** 本轮验证是否曾见到 Cloudflare 挑战标记，用于判断后续跳回裸 /challenge 是否为验证完成跳转。 */
    @Volatile private var verificationSawChallenge = false

    /** 首次探测到活跃挑战元素的时间戳，给自动过盾留出短暂窗口，避免非交互挑战一闪而过。 */
    @Volatile private var activeChallengeDetectedAt = 0L

    /**
     * 识别「点选后又被重新挑战」：当前这一页出现挑战标题的时间、出现后用户是否点过页面、
     * 上一页是否「出过挑战且被点过」。上一页满足而新一页又是挑战页，就是 Cloudflare 拒收了这次点选。
     */
    @Volatile private var verifyLoadChallengeShownAt = 0L
    @Volatile private var verifyTouchedSinceChallenge = false
    @Volatile private var verifyTouchedInSession = false
    @Volatile private var verifyLastTouchAt = 0L
    @Volatile private var verifyPrevLoadChallengedAfterTouch = false
    /** 本轮前台验证页的转圈自愈阶段：0=未触发，1=已首次换用 DoH，2=已二次换用 DoH，3=已临时回退至活跃代理/VPN 或耗尽自动恢复。 */
    @Volatile private var verifySpinRecoveryStage = 0
    @Volatile private var manualVerifyRetryCount = 0
    @Volatile private var silentTimedOutNeedsDohSwitch = false
    /** 每轮验证最多自动换一次 DoH，避免在多个节点间来回重载。 */
    @Volatile private var verifyDohSwitchUsed = false
    /** 单轮验证页遇连接重置/超时等网络错误时已自动切换 DoH 的次数。 */
    @Volatile private var verifyLoadErrorDohSwitchCount = 0
    @Volatile private var verifyLoadErrorProxyFallbackTried = false
    /** 上一次前台验证页加载失败是否属于可尝试换 DoH 节点恢复的网络错误。 */
    @Volatile private var lastVerifyLoadErrorDohSwitchable = false
    private var verifyLoopReloadJob: Job? = null
    private var verifyProxyRetryJob: Job? = null
    @Volatile private var verifyProxyErrorRetried = false
    @Volatile private var verifyProcessCrashRetried = false
    @Volatile private var verifyDohSwitchInProgress = false
    @Volatile private var verifyAutoSwitchedGeneration = -1L

    /** 当前活跃 DoH 节点的边缘 IP 是否已处于高延迟/回源失败劣化状态。 */
    var isDohEdgeDegradedProvider: (() -> Boolean)? = null

    /** 验证页点选后反复被重新挑战时换一个 DoH 节点；返回新节点名称及代次，无法切换时返回 null。 */
    var onVerifyChallengeLoop: (suspend () -> Pair<String, Long>?)? = null

    /** 验证页或离屏静默遇连接重置/DNS 等网络错误时尝试切换 DoH 节点；返回新节点名称及代次，无法切换返回 null。 */
    var onVerifyLoadErrorSwitchDoh: (suspend (reason: String) -> Pair<String, Long>?)? = null

    /** 开启「代理环境保持 DoH」且直连/换线过盾仍卡死时，临时回退至活跃系统代理或 VPN 通道；返回目标标签及代次。 */
    var onVerifyFallbackToSystemProxyOrVpn: (suspend (reason: String) -> Pair<String, Long>?)? = null

    /** 离屏静默或预热保活页自动过盾拿到新 cf_clearance 时通知上层静默收口（如收起手工验证卡片、恢复阅读上报）。 */
    var onSilentChallengeCleared: (() -> Unit)? = null

    /** 新票据完成同步落盘后重置底层旧复用连接（在 IO 线程执行，避免主线程关闭 Socket）。 */
    var onClearanceRotatedResetConnections: (() -> Unit)? = null

    /** 发现公开 sitekey 缺失、软过期或命中明确配置错误时触发后台隔离重采。 */
    var onPublicSitekeyInvalidatedOrMissing: ((reason: String) -> Unit)? = null

    /** 当前是否有正在进行的切网轻量 Preclearance（含 1.5s 延迟起飞窗）。 */
    fun hasActiveNetworkSwitchPreclearance(): Boolean {
        val cur = activeSwitchPreclearanceFlight
        return cur != null && !cur.isCompleted
    }

    private suspend fun awaitSwitchFlight(flight: CompletableDeferred<Boolean>): Boolean = try {
        flight.await()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }

    /** 等待正在进行的切网轻量 Preclearance（含 1.5s 延迟起飞窗）完成，返回 REFRESHED / FAILED_OR_TIMEOUT / NONE。 */
    suspend fun awaitActiveNetworkSwitchPreclearance(timeoutMs: Long = 10_000L): PreclearanceWaitOutcome {
        if (timeoutMs <= 0L) {
            val cur = activeSwitchPreclearanceFlight
            return if (cur == null || cur.isCompleted) PreclearanceWaitOutcome.NONE else PreclearanceWaitOutcome.FAILED_OR_TIMEOUT
        }
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var waitedAny = false
        while (true) {
            val flight = activeSwitchPreclearanceFlight
                ?: return if (waitedAny) PreclearanceWaitOutcome.FAILED_OR_TIMEOUT else PreclearanceWaitOutcome.NONE
            if (flight.isCompleted) {
                val activeNow = activeSwitchPreclearanceFlight
                if (activeNow == null || activeNow === flight) {
                    return if (!waitedAny) {
                        PreclearanceWaitOutcome.NONE
                    } else if (awaitSwitchFlight(flight)) {
                        PreclearanceWaitOutcome.REFRESHED
                    } else {
                        PreclearanceWaitOutcome.FAILED_OR_TIMEOUT
                    }
                }
                continue
            }
            waitedAny = true
            val remain = deadline - SystemClock.elapsedRealtime()
            if (remain <= 0L) return PreclearanceWaitOutcome.FAILED_OR_TIMEOUT
            val result = withTimeoutOrNull(remain) { awaitSwitchFlight(flight) }
                ?: return PreclearanceWaitOutcome.FAILED_OR_TIMEOUT
            if (result) return PreclearanceWaitOutcome.REFRESHED
            val nextFlight = activeSwitchPreclearanceFlight
            if (nextFlight == null || nextFlight === flight || nextFlight.isCompleted) {
                return PreclearanceWaitOutcome.FAILED_OR_TIMEOUT
            }
        }
    }

    fun isVerifyDohSwitchInProgress(): Boolean = verifyDohSwitchInProgress

    fun consumeAutoDohSwitchedGeneration(generation: Long): Boolean {
        if (verifyAutoSwitchedGeneration != generation) return false
        verifyAutoSwitchedGeneration = -1L
        return true
    }

    /**
     * 后台过盾停在需要点选的挑战页而超时的时间与当时的网络代次。同一代次 5 分钟内不再重复静默补签，
     * 直接交给验证提示：再跑一次也只会再等 14 秒、再多打一次 /challenge。
     */
    @Volatile private var interactiveChallengeSeenAt = 0L
    @Volatile private var interactiveChallengeNetworkGeneration = -1L
    /** 由宿主提供当前网络代次（DoH 节点、线路或网络变化都会推进），用于判断上面的记录是否还适用。 */
    var networkGenerationProvider: (() -> Long)? = null

    fun isChallengeOriginReached(): Boolean = challengeOriginReached

    /** 最近一次静默重验证的结论；TIMEOUT 仅表示等待内未取得凭据，不证明需要人工交互。 */
    enum class SilentOutcome { CLEARED, CHALLENGE, UNREACHABLE, TIMEOUT }

    @Volatile var lastSilentOutcome: SilentOutcome? = null
        private set
    /** 最近一次成功完成 CF 验证/重验证的时间戳（elapsedRealtime）及所属网络代次，用于同网络去重而不误锁跨网切换。 */
    @Volatile private var lastClearedAtElapsed: Long = 0L
    @Volatile private var lastClearedNetGen: Long = -1L
    @Volatile private var lastClearedRouteEpoch: Long = -1L

    fun clearInteractiveChallengeSkip() {
        interactiveChallengeSeenAt = 0L
        interactiveChallengeNetworkGeneration = -1L
    }

    private var verificationClearance: String? = null
    private var verificationClearanceUserAgent: String? = null
    private var verificationClearanceExpiresAtMs: Long = 0L

    private var onAuthCallback: ((success: Boolean, errorMsg: String?, need2FA: Boolean) -> Unit)? = null
    private var cachedLogin: String = ""
    private var cachedPassword: String = ""
    /** 非空表示当前内联页处于"发送登录邮件"模式，值为目标邮箱。 */
    private var cachedEmailSend: String? = null
    /** 非空表示当前内联页处于"邮件链接/验证码登录兑换"模式，值为提取出的 token。 */
    private var cachedEmailLoginToken: String? = null
    /** 非空表示认证 WebView 正在整页打开邮件登录链接（Fluxdo 同款兑换方式）。 */
    private var pendingEmailLink: String? = null
    private var emailLinkCompleting: Boolean = false
    @Volatile private var emailLinkAttemptId: Long = 0L
    private var emailLinkPollJob: Job? = null
    @Volatile private var emailLinkInitialTokenHash: String = ""
    private var cachedSecondFactor: String? = null
    private var isDarkCached: Boolean = false
    private var authSubmitJob: Job? = null
    @Volatile
    private var authSubmitCompletion: CompletableDeferred<AuthSubmitResult>? = null
    @Volatile
    private var authAbortAcknowledgement: CompletableDeferred<Unit>? = null
    @Volatile
    private var authAbortSubmissionId: String? = null
    private var authAbortJob: Job? = null
    @Volatile
    private var cancelledSubmissionId: String? = null
    @Volatile
    private var authSubmissionGeneration: Long = 0L
    @Volatile
    private var currentSubmissionId: String? = null
    @Volatile
    private var currentSubmissionCallback: ((Boolean, String?, Boolean) -> Unit)? = null
    private var isInCfMode: Boolean = false
    private var loginCfRecoveryId: Long? = null
    private var cfRetryUsed: Boolean = false
    private var cfProbeScheduled: Boolean = false
    private var cfClearanceBeforeChallenge: String? = null
    private var cfStaleClearances: Set<String> = emptySet()

    /** 本次 CF 弹窗是否见过挑战标记；见过之后跳回裸 /challenge 才是完成跳转，需要先盖住回源 404。 */
    private var cfSawChallenge: Boolean = false
    private var pendingHcaptchaToken: String? = null
    private var hcaptchaTempReady: Boolean = false
    private var retryingLoginWithHcaptchaToken: Boolean = false
    private var awaitingSecondFactorLogin: Boolean = false
    private var attachedActivityContext: Context? = null
    private var cfDialog: Dialog? = null
    private var cfWebView: WebView? = null
    private var cfGeckoView: org.mozilla.geckoview.GeckoView? = null
    private var cfGeckoSession: org.mozilla.geckoview.GeckoSession? = null
    private var cfDialogDohSwitches = 0
    private var cfDialogProxyFallbackTried = false
    private var cfDialogProxyErrRetried = false
    private var cfDialogSwitchJob: Job? = null
    private var cfDialogPreclearanceInjected = false
    @Volatile private var cfDialogPreclearanceTokenAt = 0L
    private var cfDialogChallengeSeenAt = 0L
    private var cfDialogLastTouchAt = 0L
    private var authGeckoView: org.mozilla.geckoview.GeckoView? = null
    private var authGeckoSession: org.mozilla.geckoview.GeckoSession? = null
    private var mainGeckoView: org.mozilla.geckoview.GeckoView? = null
    private var mainGeckoSession: org.mozilla.geckoview.GeckoSession? = null
    private var mainGeckoUserAgent: String? = null
    private val geckoBridges = mutableMapOf<View, GeckoAuthBridge>()
    private var authGeckoInitJob: Job? = null
    private var cfGeckoInitJob: Job? = null
    private var authGeckoCookiesPrepared = false
    private var authGeckoPreparing = false

    private fun currentAuthView(): View? = authGeckoView ?: authWebView

    private fun currentCfView(): View? = cfGeckoView ?: cfWebView

    private fun evaluateBrowserScript(view: View, script: String, callback: ((String?) -> Unit)? = null) {
        if (view is WebView) {
            view.evaluateJavascript(script) { callback?.invoke(it) }
        } else {
            val bridge = geckoBridges[view]
            if (bridge == null) callback?.invoke(null)
            else bridge.evaluateJavascript(script) { callback?.invoke(it) }
        }
    }

    private fun stopBrowserLoading(view: View) {
        if (view is WebView) view.stopLoading()
        else (view as? GeckoView)?.session?.stop()
    }

    private suspend fun syncBrowserCookies(
        view: View,
        authoritativeAuth: Boolean = false,
        authorityStillValid: (() -> Boolean)? = null,
    ): Map<String, String> {
        val bridge = geckoBridges[view]
        val generation = store.sessionGeneration
        val emailAttemptId = emailLinkAttemptId
        val activeEmailLogin = isCurrentEmailLinkAttempt(view, emailAttemptId)
        fun checkSyncCurrent() {
            if (store.sessionChanging || generation != store.sessionGeneration || authorityStillValid?.invoke() == false ||
                (activeEmailLogin && !isCurrentEmailLinkAttempt(view, emailAttemptId))) {
                throw CancellationException("浏览器会话已变更")
            }
        }
        checkSyncCurrent()
        val previousCookies = store.syncFromWebView()
        val staleForSync = if (isInCfMode) {
            cfStaleClearances + setOfNotNull(cfClearanceBeforeChallenge).filter { it.isNotBlank() }
        } else {
            setOfNotNull(cfClearanceBeforeChallenge).filter { it.isNotBlank() }.toSet()
        }
        var bridgeClearance: String? = null
        var bridgeClearanceExpiresAtMs = 0L
        val nowMs = System.currentTimeMillis()
        val stickyActive = !isInCfMode && store.isActiveClearanceSticky(nowMs)
        val currentIncumbent = previousCookies[CF_CLEARANCE_COOKIE]
        if (bridge != null) {
            val snapshot = bridge.readCookies()
            checkSyncCurrent()
            val cookies = (0 until snapshot.length()).mapNotNull { index ->
                val cookie = snapshot.getJSONObject(index)
                val domain = cookie.optString("domain").removePrefix(".")
                if (domain != Config.HOST) return@mapNotNull null
                val name = cookie.getString("name")
                // 普通挑战快照可能已落后于 HTTP 会话，不能当作新的登录响应回写。
                if (!authoritativeAuth && !activeEmailLogin &&
                    (name.equals(Config.SESSION_COOKIE, ignoreCase = true) || name.equals("_forum_session", ignoreCase = true))) {
                    return@mapNotNull null
                }
                val value = cookie.getString("value")
                val expMs = if (cookie.has("expirationDate")) {
                    (cookie.getDouble("expirationDate") * 1000).toLong()
                } else {
                    0L
                }
                if (name.equals(CF_CLEARANCE_COOKIE, ignoreCase = true)) {
                    if (expMs in 1L..nowMs) return@mapNotNull null
                    if (stickyActive && !currentIncumbent.isNullOrBlank() && value != currentIncumbent) {
                        return@mapNotNull null
                    }
                    if (value.isNotBlank()) {
                        val isCandidateFresh = value !in staleForSync && !store.isClearanceChallenged(value)
                        if (isCandidateFresh || bridgeClearance == null) {
                            val candidateExpMs = expMs.coerceAtLeast(0L)
                            bridgeClearanceExpiresAtMs = if (bridgeClearance == value) {
                                maxOf(bridgeClearanceExpiresAtMs, candidateExpMs)
                            } else {
                                candidateExpMs
                            }
                            bridgeClearance = value
                        } else if (bridgeClearance == value && expMs > bridgeClearanceExpiresAtMs) {
                            bridgeClearanceExpiresAtMs = expMs
                        }
                        if (!isCandidateFresh && bridgeClearance != null && bridgeClearance != value) {
                            return@mapNotNull null
                        }
                    }
                }
                Cookie.Builder().apply {
                    name(name)
                    value(value)
                    if (cookie.optBoolean("hostOnly")) hostOnlyDomain(domain) else domain(domain)
                    path(cookie.optString("path", "/"))
                    if (cookie.optBoolean("secure")) secure()
                    if (cookie.optBoolean("httpOnly")) httpOnly()
                    if (expMs > 0L) expiresAt(expMs)
                }.build()
            }
            if (authoritativeAuth) {
                val tokens = cookies.filter {
                    it.name == Config.SESSION_COOKIE && it.domain == Config.HOST && it.path == "/" &&
                        it.value.isNotBlank() && it.expiresAt > System.currentTimeMillis()
                }.map { it.value }.distinct()
                check(tokens.size == 1) { "登录凭据缺失或存在冲突，无法确认登录" }
            }
            store.applyResponseCookies(
                cookies,
                requestGeneration = generation,
                sentCookies = previousCookies,
                authoritativeAuth = authoritativeAuth,
                authorityStillValid = { checkSyncCurrent(); true },
                authBrowserSnapshot = view === currentAuthView(),
            )
        }
        checkSyncCurrent()
        val dbExpiries = if (view is GeckoView) {
            val context = attachedActivityContext ?: appContext
            withContext(Dispatchers.IO) { GeckoManager.cfClearanceExpiriesFromDb(context) }
        } else {
            emptyMap()
        }
        val geckoClearance = bridgeClearance?.takeIf { it !in staleForSync && !store.isClearanceChallenged(it) }
            ?: if (view is GeckoView) selectFreshCfClearance(dbExpiries.keys, staleForSync) else bridgeClearance
        val geckoClearanceExpiresAtMs = when {
            geckoClearance.isNullOrBlank() -> 0L
            geckoClearance == bridgeClearance && bridgeClearanceExpiresAtMs > 0L ->
                maxOf(bridgeClearanceExpiresAtMs, dbExpiries[geckoClearance] ?: 0L)
            else -> dbExpiries[geckoClearance] ?: 0L
        }
        checkSyncCurrent()
        if (
            !geckoClearance.isNullOrBlank() &&
            !store.isClearanceChallenged(geckoClearance) &&
            (isInCfMode || !store.isActiveClearanceSticky()) &&
            (!isInCfMode || isFreshCfClearance(geckoClearance))
        ) {
            adoptGeckoClearance(geckoClearance, expiresAtMs = geckoClearanceExpiresAtMs.takeIf { it > 0L })
        }
        return store.syncFromWebView()
    }

    private fun cookieSyncGuard(view: View): () -> Boolean {
        val generation = store.sessionGeneration
        val submissionGeneration = authSubmissionGeneration
        val authView = view === currentAuthView()
        val challengeView = view === currentCfView()
        return {
            !store.sessionChanging && generation == store.sessionGeneration &&
                submissionGeneration == authSubmissionGeneration &&
                ((authView && view === currentAuthView()) || (challengeView && view === currentCfView()))
        }
    }

    private fun refreshBrowserCookies(view: View, authorityStillValid: (() -> Boolean)? = null, onComplete: () -> Unit) {
        val cookieStillCurrent = cookieSyncGuard(view)
        val stillCurrent = { cookieStillCurrent() && authorityStillValid?.invoke() != false }
        scope.launch(Dispatchers.Main) {
            try {
                syncBrowserCookies(view, authorityStillValid = stillCurrent)
                if (stillCurrent()) onComplete()
            } catch (_: CancellationException) {
            } catch (error: Exception) {
                diagnostics.log("浏览器 Cookie 同步失败: ${error.message}")
                if (isInCfMode && currentCfView() === view) scheduleCfCompletionProbe(view)
            }
        }
    }

    private fun onGeckoAuthCallback(view: View, name: String, payload: String) {
        if (name == "onTurnstileProbe") {
            logTurnstileProbe(payload)
            return
        }
        if (view === mainGeckoView) {
            onVerifyGeckoCallback(view, name, payload)
            return
        }
        if (name == "onAuthAborted" && geckoBridges.containsKey(view)) {
            Bridge().onAuthAborted(payload)
            return
        }
        if (currentAuthView() !== view && currentCfView() !== view) return
        val bridge = Bridge()
        when (name) {
            "onAuthResult" -> {
                val result = runCatching { JSONObject(payload) }.getOrElse {
                    diagnostics.log("忽略无法解析的登录回执")
                    return
                }
                val submissionId = result.optString("submissionId")
                val completion = authSubmitCompletion
                val generation = store.sessionGeneration
                val submissionGeneration = authSubmissionGeneration
                fun stillCurrent(): Boolean =
                    currentAuthView() === view && !store.sessionChanging && generation == store.sessionGeneration &&
                        submissionGeneration == authSubmissionGeneration && submissionId.isNotBlank() &&
                        submissionId == currentSubmissionId && cancelledSubmissionId != submissionId &&
                        completion != null && authSubmitCompletion === completion && !completion.isCompleted
                if (!stillCurrent()) {
                    diagnostics.log("忽略已过期或已取消的登录回执，未同步 Cookie")
                    return
                }
                val authoritativeAuth = isSuccessfulSessionAuthResult(result, !cachedSecondFactor.isNullOrBlank())
                scope.launch(Dispatchers.Main) {
                    try {
                        syncBrowserCookies(view, authoritativeAuth, ::stillCurrent)
                        if (stillCurrent()) bridge.onAuthResult(payload)
                    } catch (error: Exception) {
                        ensureActive()
                        // 桥接超时与端口切换也抛 CancellationException，提交仍有效时必须回执，否则会空等到总超时
                        if (error is CancellationException && !stillCurrent()) return@launch
                        diagnostics.log("登录 Cookie 同步失败: ${error.javaClass.simpleName}")
                        if (stillCurrent()) {
                            bridge.onAuthResult(result.put("phase", "exception")
                                .put("body", "登录凭据保存失败，请稍后重试").toString())
                        }
                    }
                }
            }
            "onHcaptchaPass" -> bridge.onHcaptchaPass(payload)
            "onAuthAborted" -> bridge.onAuthAborted(payload)
            "onDiagnostic" -> {
                if (payload == "Gecko认证桥就绪") Log.d("GeckoAuthBridge", "认证页面与 Native 双向回调已验证")
                bridge.onDiagnostic(payload)
            }
            "onChallengeOriginReached" -> if (currentCfView() === view) awaitFreshClearanceThen(view, payload)
            "onChallengeNavigating" -> if (currentCfView() === view) view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            "onPreclearanceEvent" -> if (currentCfView() === view) {
                val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return
                val event = obj.optString("event").trim()
                when (event) {
                    "token" -> {
                        cfDialogPreclearanceTokenAt = SystemClock.elapsedRealtime()
                        store.touchPublicTurnstileSitekey("登录CF弹窗Preclearance")
                        diagnostics.log("[Preclearance] 登录CF弹窗预签获发 token，等待新凭据稳定")
                    }
                    "error" -> {
                        val err = obj.optString("error").trim()
                        if (store.invalidatePublicTurnstileSitekeyIfConfigError(err, "登录CF弹窗")) {
                            onPublicSitekeyInvalidatedOrMissing?.invoke("config_error:$err")
                        }
                    }
                }
            }
        }
    }

    private enum class AuthSubmitResult {
        RESPONSE,
        ABORTED,
        SCRIPT_MISSING,
    }

    fun cancelCaptchaLogin() {
        authSubmissionGeneration += 1L
        emailLinkAttemptId += 1L
        authGeckoInitJob?.cancel()
        val submissionId = currentSubmissionId
        val completion = authSubmitCompletion
        val view = currentAuthView()
        val hasActiveSubmission = submissionId != null && completion != null && !completion.isCompleted
        if (submissionId != null && completion != null && !completion.isCompleted) {
            cancelledSubmissionId = submissionId
            currentSubmissionCallback = null
            if (view != null) {
                abortActiveAuthSubmission(submissionId, view, completion)
            } else {
                if (authAbortSubmissionId != submissionId || authAbortJob?.isActive != true) {
                    currentSubmissionId = null
                    currentSubmissionCallback = null
                    completion.complete(AuthSubmitResult.ABORTED)
                }
            }
        } else {
            currentSubmissionId = null
            currentSubmissionCallback = null
            authSubmitJob?.cancel()
            authSubmitJob = null
            completion?.complete(AuthSubmitResult.ABORTED)
            authSubmitCompletion = null
        }
        isInCfMode = false
        cfRetryUsed = false
        cfProbeScheduled = false
        cfCompletionProbing = false
        cfQuietRounds = 0
        cfClearanceBeforeChallenge = null
        cfStaleClearances = emptySet()
        cfSawChallenge = false
        cfDialogDohSwitches = 0
        cfDialogProxyFallbackTried = false
        cfDialogProxyErrRetried = false
        cfDialogSwitchJob?.cancel()
        cfDialogSwitchJob = null
        cfDialogPreclearanceInjected = false
        cfDialogPreclearanceTokenAt = 0L
        cfDialogChallengeSeenAt = 0L
        cfDialogLastTouchAt = 0L
        pendingHcaptchaToken = null
        hcaptchaTempReady = false
        retryingLoginWithHcaptchaToken = false
        awaitingSecondFactorLogin = false
        pendingAuthHtml = null
        authHtmlInjected = false
        cachedEmailSend = null
        cachedEmailLoginToken = null
        dismissCfDialog()
        onAuthCallback = null
        pendingEmailLink = null
        emailLinkCompleting = false
        emailLinkPollJob?.cancel()
        emailLinkPollJob = null
        emailLinkInitialTokenHash = ""
        if (!hasActiveSubmission) {
            currentAuthView()?.let { authView ->
                evaluateBrowserScript(authView, "if (typeof window.__linuxdoAbortLogin === 'function') window.__linuxdoAbortLogin();")
                destroyAuthBrowser(authView)
            }
        }
    }

    fun hasPendingSecondFactorLogin(): Boolean = awaitingSecondFactorLogin

    /**
     * Fluxdo 的 2FA 重试继续使用已有 WebView 的 h_captcha_temp_id；不要退回 OkHttp，
     * 否则 Cloudflare 指纹与登录临时会话都会断开。
     */
    fun resumeSecondFactorLogin(
        secondFactorToken: String,
        secondFactorMethod: Int,
        onResult: (success: Boolean, errorMsg: String?, need2FA: Boolean) -> Unit,
    ): Boolean {
        if (!awaitingSecondFactorLogin || secondFactorToken.isBlank()) return false
        onAuthCallback = onResult
        cachedSecondFactor = secondFactorToken
        cachedSecondFactorMethod = secondFactorMethod
        isInCfMode = false
        val view = currentAuthView() ?: return false
        view.post {
            executeWebLogin(view, null, cachedSecondFactor, cachedSecondFactorMethod)
        }
        return true
    }

    fun discardPendingSecondFactorLogin() {
        awaitingSecondFactorLogin = false
        cachedSecondFactor = null
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onResult(id: String, status: Int, mitigated: String, body: String) {
            onResult(id, status, mitigated, body, "", "")
        }

        @JavascriptInterface
        fun onResult(id: String, status: Int, mitigated: String, body: String, retryAfter: String, contentType: String) {
            val retryAfterSeconds = if (status == 429 || status == 503) {
                HttpHeaderUtils.extractRetryAfterSeconds(retryAfter, body = body)
            } else {
                HttpHeaderUtils.parseRetryAfter(retryAfter)
            }
            pending.remove(id)?.complete(
                TransportResult(
                    status = status,
                    body = body,
                    challenged = ChallengeDetector.isChallenge(status, mitigated, body, contentType),
                    retryAfterSeconds = retryAfterSeconds,
                    cfMitigated = mitigated,
                    contentType = contentType,
                ),
            )
        }

        @JavascriptInterface
        fun onProbeComplete(reqId: String, payloadJson: String) {
            probeRequests.remove(reqId)?.complete(payloadJson)
        }

        @JavascriptInterface
        fun onChallengeNavigating(reason: String) {
            cfWebView?.post {
                if (isInCfMode) {
                    cfWebView?.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                }
            }
        }

        @JavascriptInterface
        fun onChallengeOriginReached(reason: String) {
            challengeOriginReached = true
            cfWebView?.post {
                val view = cfWebView
                if (isInCfMode && view != null) {
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                    awaitFreshClearanceThen(view, "源站 404 页面($reason)")
                }
            }
        }

        @JavascriptInterface
        fun onAuthResult(jsonStr: String) {
            var resultSubmissionId = ""
            try {
                val obj = JSONObject(jsonStr)
                val submissionId = obj.optString("submissionId")
                resultSubmissionId = submissionId
                val completion = authSubmitCompletion
                if (submissionId.isBlank() || submissionId != currentSubmissionId || completion == null || completion.isCompleted) {
                    diagnostics.log("忽略已过期或已取消的登录结果: subId=$submissionId, current=$currentSubmissionId")
                    return
                }
                val phase = obj.optString("phase")
                val status = obj.optInt("status")
                diagnostics.log("安全验证响应: phase=$phase HTTP=$status")
                val body = obj.optString("body")
                val retryAfterStr = obj.optString("retryAfter")
                val retryAfterSeconds = HttpHeaderUtils.parseRetryAfter(retryAfterStr)
                val callback = currentSubmissionCallback?.takeIf { cancelledSubmissionId != submissionId }

                if (status == 429) {
                    TopicRepository.enterRateLimitCooldown("WebView 登录流程($phase)", retryAfterSeconds, sessionStore = store)
                }
                currentSubmissionId = null
                currentSubmissionCallback = null
                completion.complete(AuthSubmitResult.RESPONSE)
                if (authSubmitCompletion === completion) authSubmitCompletion = null

                if (cancelledSubmissionId == submissionId) return
                val cb = callback ?: return
                if (status == 429) {
                    awaitingSecondFactorLogin = false
                    cb(false, "操作过于频繁，请稍后再试", false)
                    return
                }

                when (phase) {
                    "session" -> {
                        if (!pendingHcaptchaToken.isNullOrBlank()) hcaptchaTempReady = true
                        retryingLoginWithHcaptchaToken = false
                        pendingHcaptchaToken = null
                        val resObj = try { JSONObject(body) } catch (_: Exception) { null }
                        val reason = resObj?.optString("reason")?.takeIf { it.isNotBlank() && it != "null" }
                        val error = resObj?.optString("error")?.takeIf { it.isNotBlank() && it != "null" }
                            ?: resObj?.optString("errors")?.takeIf { it.isNotBlank() && it != "[]" && it != "null" }
                        val user = resObj?.optJSONObject("user")?.optString("username")

                        val has2faToken = !cachedSecondFactor.isNullOrBlank()
                        val is2FA = isSecondFactorResponse(resObj, has2faToken)

                        if (is2FA) {
                            awaitingSecondFactorLogin = true
                            val msg = extractSecondFactorMessage(resObj, has2faToken)
                            diagnostics.log(
                                "安全验证响应[session] 需二次验证: reason=${reason ?: "-"} error=${error?.take(120) ?: "-"}",
                            )
                            cb(false, msg, true)
                        } else if (!error.isNullOrBlank() && user.isNullOrBlank()) {
                            awaitingSecondFactorLogin = false
                            diagnostics.log(
                                "安全验证响应[session] 站点拒绝(HTTP $status): reason=${reason ?: "-"} error=${error.take(160)}",
                            )
                            cb(false, error, false)
                        } else if (isSuccessfulSessionAuthResult(obj, has2faToken)) {
                            lastAuthenticatedUser = parseAuthenticatedUser(resObj?.optJSONObject("user"))
                            awaitingSecondFactorLogin = false
                            cb(true, null, false)
                        } else {
                            awaitingSecondFactorLogin = false
                            diagnostics.log(
                                "安全验证响应[session] 未识别响应(HTTP $status, json=${resObj != null}, len=${body.length})",
                            )
                            cb(false, "登录失败: HTTP $status", false)
                        }
                    }
                    "cf_needed", "csrf" -> {
                        if (obj.optBoolean("captchaAccepted")) {
                            hcaptchaTempReady = true
                            pendingHcaptchaToken = null
                        } else {
                            obj.optString("hcaptchaToken")
                                .takeIf { it.isNotBlank() }
                                ?.let { pendingHcaptchaToken = it }
                        }
                        if (!cfRetryUsed) {
                            cfRetryUsed = true
                            diagnostics.log("CSRF 遇到 Cloudflare 盾 ($status)，正在安全弹窗内启动 /challenge 验证...")
                            launchCfChallenge()
                        } else {
                            cb(false, "Cloudflare 验证已失效，请重试 (CSRF $status)", false)
                        }
                    }
                    "hcaptcha" -> {
                        hcaptchaTempReady = false
                        if (retryingLoginWithHcaptchaToken || cachedEmailSend != null || cachedEmailLoginToken != null) {
                            // 令牌可能在用户完成 CF 的过程中到期；回退到可见 hCaptcha，
                            // 不能把已经通过的 CF 也当作失败。
                            retryingLoginWithHcaptchaToken = false
                            pendingHcaptchaToken = null
                            diagnostics.log("hCaptcha 令牌已过期，重新展示图形验证")
                            currentAuthView()?.post {
                                loadCaptchaLogin(
                                    login = cachedLogin,
                                    password = cachedPassword,
                                    secondFactorToken = cachedSecondFactor,
                                    secondFactorMethod = cachedSecondFactorMethod,
                                    isDark = isDarkCached,
                                    resetCfRetry = false,
                                    emailSendTo = cachedEmailSend,
                                    emailLoginToken = cachedEmailLoginToken,
                                    onResult = cb,
                                )
                            }
                        } else {
                            awaitingSecondFactorLogin = false
                            cb(false, "人机验证未通过，请重试", false)
                        }
                    }
                    "email_sent" -> {
                        diagnostics.log("登录邮件已通过内联安全验证发送")
                        awaitingSecondFactorLogin = false
                        cb(true, null, false)
                    }
                    "exception" -> cb(false, "网络请求异常: $body", false)
                    else -> cb(false, "未知异常 ($phase)", false)
                }
            } catch (e: Exception) {
                diagnostics.log("解析登录结果失败: ${e.message}")
                if (resultSubmissionId.isNotBlank() && resultSubmissionId == currentSubmissionId) {
                    val callback = currentSubmissionCallback?.takeIf { cancelledSubmissionId != resultSubmissionId }
                    currentSubmissionId = null
                    currentSubmissionCallback = null
                    authSubmitCompletion?.complete(AuthSubmitResult.RESPONSE)
                    authSubmitCompletion = null
                    callback?.invoke(false, "响应解析失败: ${e.message}", false)
                }
            }
        }

        @JavascriptInterface
        fun onAuthAborted(submissionId: String) {
            if (submissionId.isBlank() || submissionId != currentSubmissionId || submissionId != authAbortSubmissionId) {
                diagnostics.log("忽略过期登录中止回执: subId=$submissionId, current=$currentSubmissionId")
                return
            }
            authAbortAcknowledgement?.complete(Unit)
        }

        @JavascriptInterface
        fun onHcaptchaPass(token: String) {
            if (token.isBlank()) return
            val view = currentAuthView() ?: return
            view.postDelayed(
                {
                    if (currentAuthView() !== view || onAuthCallback == null) return@postDelayed
                    diagnostics.log("hCaptcha 验证通过，在原浏览器会话中提交登录")
                    pendingHcaptchaToken = token
                    hcaptchaTempReady = false
                    retryingLoginWithHcaptchaToken = false
                    if (view is WebView) {
                        store.restoreMissingToWebView(exclude = setOf(Config.SESSION_COOKIE))
                        CookieManager.getInstance().flush()
                    }
                    executeWebLogin(view, token, cachedSecondFactor, cachedSecondFactorMethod)
                },
                HCAPTCHA_CALLBACK_SETTLE_DELAY_MS,
            )
        }

        /** 登录页在关键节点回传的现场快照，只写诊断日志，不参与流程判定。 */
        @JavascriptInterface
        fun onDiagnostic(message: String) {
            if (message.isBlank()) return
            diagnostics.log("登录页诊断: $message")
        }
    }

    /**
     * Fluxdo 把 CF 验证放在独立 WebView 中，登录页保持存活，以便验证后直接复用
     * hCaptcha token / h_captcha_temp_id 继续提交 session。Android 也必须保持这个边界。
     */
    private fun launchCfChallenge() {
        if (loginCfRecoveryId != null) return
        val loginView = currentAuthView() ?: return
        val stillCurrent = cookieSyncGuard(loginView)
        isInCfMode = true
        cfProbeScheduled = false
        cfCompletionProbing = false
        cfQuietRounds = 0
        cfSawChallenge = false
        cfDialogDohSwitches = 0
        cfDialogProxyFallbackTried = false
        cfDialogProxyErrRetried = false
        cfDialogSwitchJob?.cancel()
        cfDialogSwitchJob = null
        cfDialogPreclearanceInjected = false
        cfDialogPreclearanceTokenAt = 0L
        cfDialogChallengeSeenAt = 0L
        cfDialogLastTouchAt = 0L
        scope.launch(Dispatchers.Main) {
            if (!isInCfMode || !stillCurrent() || loginCfRecoveryId != null) return@launch
            val recoveryId = store.beginClearanceRecovery()
            loginCfRecoveryId = recoveryId
            var dialogOwnsRecovery = false
            try {
                if (!isInCfMode || !stillCurrent()) return@launch
                syncBrowserCookies(loginView, authorityStillValid = stillCurrent)
                val context = attachedActivityContext ?: appContext
                val geckoStale = withContext(Dispatchers.IO) { GeckoManager.cfClearancesFromDb(context) }
                if (!isInCfMode || !stillCurrent()) return@launch
                cfClearanceBeforeChallenge = currentCfClearance()
                cfStaleClearances = store.cfClearancesForVerification() + geckoStale + setOfNotNull(cfClearanceBeforeChallenge)
                geckoBridges[loginView]?.clearCfClearance()
                if (!isInCfMode || !stillCurrent()) return@launch
                store.clearCookie(CF_CLEARANCE_COOKIE)
                CookieManager.getInstance().flush()
                if (!isInCfMode || !stillCurrent()) return@launch
                diagnostics.log("保留原 hCaptcha 会话，打开独立 Cloudflare 验证窗口 (排除旧凭据 ${cfStaleClearances.size} 枚)")
                showCfChallengeDialog()
                dialogOwnsRecovery = cfDialog?.isShowing == true
            } catch (_: CancellationException) {
            } catch (error: Exception) {
                if (!stillCurrent()) return@launch
                isInCfMode = false
                diagnostics.log("CF 验证会话初始化失败: ${error.message}")
                dismissCfDialog()
                onAuthCallback?.invoke(false, "无法初始化安全验证，请重试", false)
            } finally {
                if (!dialogOwnsRecovery || !stillCurrent()) endLoginClearanceRecovery(recoveryId)
            }
        }
    }

    private fun maybeInjectCfDialogPreclearance(view: GeckoView) {
        if (!isInCfMode || cfGeckoView !== view) return
        if (cfDialogPreclearanceInjected || cfDialogLastTouchAt != 0L) return
        val sitekey = store.getPublicTurnstileSitekey() ?: return
        val bridge = geckoBridges[view]?.takeIf { it.isConnected() } ?: return
        cfDialogPreclearanceInjected = true
        scope.launch(Dispatchers.Main) {
            val result = runCatching {
                withTimeoutOrNull(2_000L) { bridge.injectPreclearanceAssist(sitekey) }
            }.getOrNull()
            if (isInCfMode && cfGeckoView === view) {
                when (result) {
                    "loading", "rendered" -> diagnostics.log("[Preclearance] 登录CF弹窗已挂载辅助预签 ($result)")
                    "not_challenge", null -> cfDialogPreclearanceInjected = false
                }
            }
        }
    }

    private fun tryRecoverCfDialogRoute(
        view: GeckoView,
        session: GeckoSession,
        reason: String,
        errorCode: Int? = null,
        onUnrecoverable: (() -> Unit)? = null,
    ): Boolean {
        if (!isInCfMode || cfGeckoView !== view || cfDialogSwitchJob?.isActive == true) return false
        val context = attachedActivityContext ?: appContext
        if (errorCode == WebRequestError.ERROR_PROXY_CONNECTION_REFUSED && !cfDialogProxyErrRetried) {
            cfDialogProxyErrRetried = true
            view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            diagnostics.log("登录CF弹窗遇代理端口切换 [6/38]，等待 1.2s 刷新网络配置后自动重试")
            cfDialogSwitchJob = scope.launch(Dispatchers.Main) {
                delay(1_200L)
                if (!isInCfMode || cfGeckoView !== view || cfDialog?.isShowing != true) return@launch
                GeckoManager.refreshNetworkSettings(context)
                cfDialogPreclearanceInjected = false
                cfDialogChallengeSeenAt = 0L
                cfDialogLastTouchAt = 0L
                if (session.isOpen()) {
                    session.stop()
                    session.loadUri("${Config.BASE_URL}$CF_CHALLENGE_PATH")
                } else {
                    view.alpha = 1f
                }
            }
            return true
        }
        val canSwitchDoh = (errorCode == null || isDohSwitchableLoadError(errorCode)) &&
            cfDialogDohSwitches < VERIFY_MAX_LOAD_ERROR_DOH_SWITCHES &&
            onVerifyLoadErrorSwitchDoh != null
        val canFallbackProxy = (errorCode == null || isDohSwitchableLoadError(errorCode)) &&
            !cfDialogProxyFallbackTried &&
            onVerifyFallbackToSystemProxyOrVpn != null
        if (!canSwitchDoh && !canFallbackProxy) return false

        // 仅加载失败时先遮住错误页；挑战页仍可操作，确认换线成功后再隐藏
        if (errorCode != null) view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
        cfDialogSwitchJob = scope.launch(Dispatchers.Main) {
            val switched = withContext(Dispatchers.IO) {
                val dohSwitched = if (canSwitchDoh) {
                    cfDialogDohSwitches++
                    onVerifyLoadErrorSwitchDoh?.invoke("登录CF窗口:$reason")
                } else {
                    null
                }
                dohSwitched ?: if (!cfDialogProxyFallbackTried) {
                    cfDialogProxyFallbackTried = true
                    onVerifyFallbackToSystemProxyOrVpn?.invoke("登录CF窗口:$reason")
                } else {
                    null
                }
            }
            if (!isInCfMode || cfGeckoView !== view || cfDialog?.isShowing != true) return@launch
            if (switched == null) {
                view.alpha = 1f
                onUnrecoverable?.invoke()
                return@launch
            }
            view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            diagnostics.log("登录CF弹窗自愈($reason): 已切换至「${switched.first}」，稍后重载验证页")
            cfDialogPreclearanceInjected = false
            cfDialogChallengeSeenAt = 0L
            cfDialogLastTouchAt = 0L
            delay(VERIFY_RETRY_DOH_SWITCH_DELAY_MS)
            if (!isInCfMode || cfGeckoView !== view || cfDialog?.isShowing != true) return@launch
            if (session.isOpen()) {
                session.stop()
                session.loadUri("${Config.BASE_URL}$CF_CHALLENGE_PATH")
            } else {
                view.alpha = 1f
            }
        }
        return true
    }

    private fun showCfChallengeDialog() {
        if (!isInCfMode || cfDialog?.isShowing == true) return
        val context = attachedActivityContext ?: run {
            isInCfMode = false
            onAuthCallback?.invoke(false, "无法打开 Cloudflare 验证窗口", false)
            return
        }

        diagnostics.log(
            "正在使用 Mozilla GeckoView 打开 Cloudflare 安全验证窗口 (${GeckoManager.runtimeNetworkSummary(context)})...",
        )

        var timeoutBannerRef: LinearLayout? = null
        val geckoView = org.linuxdo.android.net.gecko.GeckoManager.createGeckoView(
            context,
            onUserTouchDown = {
                if (isInCfMode && (cfDialogChallengeSeenAt != 0L || cfSawChallenge)) {
                    val firstTouch = cfDialogLastTouchAt == 0L
                    cfDialogLastTouchAt = SystemClock.elapsedRealtime()
                    if (firstTouch && cfDialogPreclearanceInjected && cfDialogPreclearanceTokenAt == 0L) {
                        cfGeckoView?.let { geckoBridges[it] }?.let { bridge ->
                            scope.launch(Dispatchers.Main) { runCatching { bridge.stopPreclearanceAssist() } }
                        }
                    }
                }
            },
        )
        val geckoSession = org.linuxdo.android.net.gecko.GeckoManager.createChallengeSession(
            context = context,
            onLocationChanged = { url ->
                diagnostics.log("CF GeckoView 导航至: ${GeckoManager.diagnosticUrl(url)}")
                // 挑战完成后跳回裸 /challenge 即将回源 404，先盖住；不依赖页面里的卸载钩子（CSP 下可能装不上）
                if (cfSawChallenge && isBareChallengeUrl(url) && cfGeckoView === geckoView) geckoView.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            },
            onPageFinished = { url ->
                diagnostics.log("CF GeckoView 页面加载完成: ${GeckoManager.diagnosticUrl(url)}")
                detectCfChallengeCompletion(geckoView, url)
            },
            onPageError = { url, error ->
                diagnostics.log("CF GeckoView 加载失败 [${error.category}/${error.code}]: ${GeckoManager.diagnosticUrl(url)}")
                val activeSession = cfGeckoSession
                val handled = activeSession != null && tryRecoverCfDialogRoute(
                    view = geckoView,
                    session = activeSession,
                    reason = "加载失败[${error.category}/${error.code}]",
                    errorCode = error.code,
                    onUnrecoverable = {
                        geckoView.alpha = 1f
                        timeoutBannerRef?.visibility = View.VISIBLE
                    },
                )
                if (!handled) {
                    geckoView.alpha = 1f
                    timeoutBannerRef?.visibility = View.VISIBLE
                }
            },
            onDiagnostic = { message ->
                if (isInCfMode && cfGeckoView === geckoView) {
                    diagnostics.log("登录CF窗口 Gecko $message")
                }
            },
        )
        geckoView.setSession(geckoSession)

        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val isDark = isDarkCached
        val surfaceColor = if (isDark) Color.rgb(28, 28, 30) else Color.WHITE
        val labelColor = if (isDark) Color.rgb(245, 245, 247) else Color.rgb(28, 28, 30)
        val secondaryColor = if (isDark) Color.rgb(142, 142, 147) else Color.rgb(142, 142, 147)
        val dividerColor = if (isDark) Color.rgb(56, 56, 58) else Color.rgb(229, 229, 234)
        val warnBg = if (isDark) Color.rgb(58, 46, 18) else Color.rgb(254, 243, 199)
        val warnText = if (isDark) Color.rgb(253, 230, 138) else Color.rgb(146, 64, 14)
        val warnBtn = if (isDark) Color.rgb(245, 158, 11) else Color.rgb(180, 83, 9)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(surfaceColor)
                cornerRadii = floatArrayOf(
                    dp(20).toFloat(), dp(20).toFloat(),
                    dp(20).toFloat(), dp(20).toFloat(),
                    0f, 0f, 0f, 0f,
                )
            }
        }
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(16), 0)
        }
        val icon = TextView(context).apply {
            text = "🛡️"
            gravity = Gravity.CENTER_VERTICAL
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        }
        val title = TextView(context).apply {
            text = "安全验证"
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(labelColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(8), 0, 0, 0)
        }
        val close = TextView(context).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(secondaryColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isDark) Color.rgb(44, 44, 46) else Color.rgb(242, 242, 247))
            }
        }
        header.addView(icon, LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.MATCH_PARENT))
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        header.addView(close, LinearLayout.LayoutParams(dp(28), dp(28)))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
        root.addView(View(context).apply { setBackgroundColor(dividerColor) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

        val timeoutBanner = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(warnBg)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            visibility = View.GONE
        }
        timeoutBannerRef = timeoutBanner
        val warnMsg = TextView(context).apply {
            text = "验证尚未完成，请完成页面验证或点击刷新重试"
            setTextColor(warnText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setLineSpacing(0f, 1.2f)
        }
        val retryBtn = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = "刷新"
            setTextColor(warnBtn)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setOnClickListener {
                val reloadPage: () -> Unit = {
                    cfDialogPreclearanceInjected = false
                    cfDialogChallengeSeenAt = 0L
                    cfDialogLastTouchAt = 0L
                    if (geckoSession.isOpen()) geckoSession.reload()
                }
                if (!tryRecoverCfDialogRoute(geckoView, geckoSession, "用户手动刷新", onUnrecoverable = reloadPage)) {
                    reloadPage()
                }
            }
        }
        timeoutBanner.addView(warnMsg, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        timeoutBanner.addView(retryBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)))
        root.addView(timeoutBanner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(geckoView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val dialog = Dialog(context).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCanceledOnTouchOutside(false)
            close.setOnClickListener { dismiss() }
            setOnDismissListener {
                if (cfDialog === this && isInCfMode) {
                    endLoginClearanceRecovery()
                    cfDialogSwitchJob?.cancel()
                    cfDialogSwitchJob = null
                    cfDialogPreclearanceInjected = false
                    cfDialogPreclearanceTokenAt = 0L
                    cfDialogChallengeSeenAt = 0L
                    cfDialogLastTouchAt = 0L
                    val dismissedSession = cfGeckoSession
                    val dismissedView = cfGeckoView
                    cfDialog = null
                    cfGeckoView = null
                    cfGeckoSession = null
                    isInCfMode = false
                    cfGeckoInitJob?.cancel()
                    dismissedView?.let { geckoBridges.remove(it)?.close() }
                    dismissedView?.releaseSession()
                    dismissedSession?.close()
                    onAuthCallback?.invoke(false, "Cloudflare 验证已取消，请重试", false)
                }
            }
        }
        cfDialog = dialog
        cfGeckoView = geckoView
        cfGeckoSession = geckoSession
        val stillCurrent = cookieSyncGuard(geckoView)
        dialog.showVerificationSheet(root, isDark)
        geckoView.requestFocus()
        geckoView.postDelayed({
            if (isInCfMode && cfDialog?.isShowing == true && !isFreshCfClearance(currentCfClearance())) {
                timeoutBanner.visibility = View.VISIBLE
            }
        }, 5_000L)
        cfGeckoInitJob = scope.launch(Dispatchers.Main) {
            try {
                if (!stillCurrent()) return@launch
                synchronizeGeckoUserAgent(geckoSession, "登录安全验证", stillCurrent)
                val bridge = GeckoAuthBridge.create(
                    context,
                    geckoSession,
                    onReady = { onCfGeckoReady(geckoView) },
                    onCallback = { name, payload -> onGeckoAuthCallback(geckoView, name, payload) },
                )
                if (!isInCfMode || !stillCurrent()) {
                    bridge.close()
                    return@launch
                }
                geckoBridges[geckoView] = bridge
                geckoSession.loadUri("${Config.BASE_URL}$CF_CHALLENGE_PATH")
            } catch (_: CancellationException) {
                if (stillCurrent()) {
                    isInCfMode = false
                    dismissCfDialog()
                    onAuthCallback?.invoke(false, "安全验证初始化已取消，请重试", false)
                }
            } catch (error: Exception) {
                diagnostics.log("CF 认证桥初始化失败: ${error.message}")
                if (stillCurrent()) {
                    isInCfMode = false
                    dismissCfDialog()
                    onAuthCallback?.invoke(false, "安全验证组件初始化失败，请重试", false)
                }
            }
        }
    }

    private fun onCfGeckoReady(view: GeckoView) {
        if (!isInCfMode || cfGeckoView !== view) return
        installOriginFallbackMask(view)
        scope.launch(Dispatchers.Main) {
            val markers = probeGeckoMarkers(view)
            if (!isInCfMode || cfGeckoView !== view) return@launch
            if (markers?.get(MARKER_ORIGIN_NOT_FOUND) == true && markers[MARKER_CHALLENGE] != true) {
                awaitFreshClearanceThen(view, "已到达源站，等待新的安全凭据")
            } else {
                if (markers?.get(MARKER_CHALLENGE) == true) {
                    cfSawChallenge = true
                    if (cfDialogChallengeSeenAt == 0L) cfDialogChallengeSeenAt = SystemClock.elapsedRealtime()
                    maybeInjectCfDialogPreclearance(view)
                }
                view.alpha = 1f
                hideOriginFallbackMask(view)
                scheduleCfCompletionProbe(view)
            }
        }
    }

    /** CF 弹窗当前页是否仍有挑战标记：GeckoView 走隔离环境探测，系统 WebView 沿用页面脚本。null 表示本轮没读到。 */
    private fun probeCfActiveChallenge(view: View, onResult: (Boolean?) -> Unit) {
        if (view is GeckoView) {
            scope.launch(Dispatchers.Main) { onResult(probeGeckoMarkers(view)?.get(MARKER_CHALLENGE)) }
        } else {
            evaluateBrowserScript(view, ACTIVE_CHALLENGE_PROBE_JS) { raw ->
                onResult(when (decodeJsValue(raw)) { "false" -> false; "true" -> true; else -> null })
            }
        }
    }

    /** 把 Gecko 签发的 cf_clearance 写进系统 CookieManager 并同步到加密存储，OkHttp 从那里取。只搬 cf_clearance，不动会话 Cookie。 */
    private fun adoptGeckoClearance(
        clearance: String,
        expiresAtMs: Long? = null,
        clearedRouteEpoch: Long = switchRouteEpochCounter.get(),
    ) {
        val nowMs = System.currentTimeMillis()
        if (expiresAtMs != null && expiresAtMs in 1L..nowMs) {
            diagnostics.log("拒绝采纳已过期 cf_clearance: ${clearanceFingerprint(clearance)}")
            return
        }
        val maxAgeSec = if (expiresAtMs != null && expiresAtMs > nowMs) {
            ((expiresAtMs - nowMs + 999L) / 1_000L).coerceIn(1L, MAX_CF_CLEARANCE_MAX_AGE_SEC)
        } else {
            FALLBACK_CF_CLEARANCE_MAX_AGE_SEC
        }
        val effectiveExpiresAtMs = nowMs + maxAgeSec * 1_000L
        val manager = CookieManager.getInstance()
        val oldValues = cfClearanceValues(manager.getCookie(Config.BASE_URL)).filter { it != clearance }
        oldValues.forEach { old ->
            store.noteClearanceChallenged(
                old,
                host = Config.HOST,
                source = "adoptGeckoClearance替换",
                bypassFreshGrace = true,
            )
        }
        if (oldValues.isNotEmpty()) {
            store.clearCookie(CF_CLEARANCE_COOKIE)
        }
        manager.setCookie(
            Config.BASE_URL,
            "$CF_CLEARANCE_COOKIE=$clearance; Path=/; Domain=${Config.HOST}; Max-Age=0; Secure; HttpOnly",
        )
        manager.setCookie(
            Config.BASE_URL,
            "$CF_CLEARANCE_COOKIE=$clearance; Path=/; Domain=.${Config.HOST}; Max-Age=$maxAgeSec; Secure; HttpOnly; SameSite=None",
        )
        manager.flush()
        interactiveChallengeSeenAt = 0L
        interactiveChallengeNetworkGeneration = -1L
        lastClearedNetGen = networkGenerationProvider?.invoke() ?: -1L
        lastClearedRouteEpoch = clearedRouteEpoch
        if (oldValues.isNotEmpty()) {
            // 被新值覆盖掉的旧值已不存在；覆盖后仍残留的是删不掉的僵尸副本，必须永久作废，否则切网清判废记录后会复活。
            val survivors = cfClearanceValues(manager.getCookie(Config.BASE_URL)).toSet()
            oldValues.filter { it in survivors }.forEach { old ->
                store.revokeClearancePermanently(old, source = "adoptGeckoClearance替换后残留")
            }
        }
        store.onClearanceRotated(clearance, source = "Gecko过盾换新", expiresAtMs = effectiveExpiresAtMs)
        store.syncFromWebView()
        scope.launch(Dispatchers.IO) {
            runCatching { onClearanceRotatedResetConnections?.invoke() }
        }
    }

    /** 原始 Cookie 头里所有 cf_clearance 值（含根域/子域/分区副本），去重保序。 */
    private fun cfClearanceValues(rawHeader: String?): List<String> =
        rawHeader.orEmpty().split(';')
            .map { it.trim() }
            .filter { it.substringBefore('=').trim().equals(CF_CLEARANCE_COOKIE, ignoreCase = true) }
            .map { it.substringAfter('=').trim() }
            .filter { it.isNotBlank() }
            .distinct()

    /**
     * 内置同域网页 / 帖内预览页面完成时，若 Gecko 持有未判废的新 cf_clearance，同步回 SessionStore。
     * 只搬未判废的 cf_clearance，不动 _t / _forum_session，防止挑战页或匿名页冲掉主站登录态。
     */
    fun syncFreshClearanceFromInAppGecko(
        candidates: Collection<String>,
        source: String,
        session: GeckoSession? = null,
        expiriesMs: Map<String, Long> = emptyMap(),
    ) {
        val nowMs = System.currentTimeMillis()
        val fresh = candidates.lastOrNull { value ->
            val exp = expiriesMs[value] ?: 0L
            value.isNotBlank() && !store.isClearanceChallenged(value) && (exp <= 0L || exp > nowMs)
        } ?: return
        val current = currentCfClearance()
        if (fresh == current) return
        if (store.isActiveClearanceSticky(nowMs)) {
            diagnostics.logThrottled(
                "inapp-sticky-skip",
                "[票据粘性] 在位 cf_clearance 健康未临期，忽略内置页面异值回写 ($source): ${clearanceFingerprint(fresh)}",
            )
            return
        }
        val freshExpiresAtMs = expiriesMs[fresh]?.takeIf { it > nowMs }
        val generation = store.sessionGeneration
        val knownGeckoUa = mainGeckoUserAgent
        if (!knownGeckoUa.isNullOrBlank()) {
            if (store.userAgentOrNull() != knownGeckoUa) {
                store.saveUserAgent(knownGeckoUa)
                webViewInstance?.settings?.userAgentString = knownGeckoUa
                authWebView?.settings?.userAgentString = knownGeckoUa
                diagnostics.log("内置 Gecko 页面同步凭据前已对齐缓存 UA ($source)")
            }
            adoptGeckoClearance(fresh, expiresAtMs = freshExpiresAtMs)
            diagnostics.log("内置 Gecko 页面同步新 cf_clearance ($source): ${clearanceFingerprint(fresh)}")
            return
        }
        if (session == null) {
            adoptGeckoClearance(fresh, expiresAtMs = freshExpiresAtMs)
            diagnostics.log("内置 Gecko 页面同步新 cf_clearance ($source): ${clearanceFingerprint(fresh)}")
            return
        }
        scope.launch(Dispatchers.Main) {
            val stillCurrent = { !store.sessionChanging && store.sessionGeneration == generation }
            runCatching { synchronizeGeckoUserAgent(session, source, stillCurrent) }
            if (stillCurrent() &&
                !store.isClearanceChallenged(fresh) &&
                fresh != currentCfClearance() &&
                !store.isActiveClearanceSticky()
            ) {
                adoptGeckoClearance(fresh, expiresAtMs = freshExpiresAtMs)
                diagnostics.log("内置 Gecko 页面同步新 cf_clearance ($source): ${clearanceFingerprint(fresh)}")
            }
        }
    }

    private fun detectCfChallengeCompletion(challengeView: View, url: String?) {
        if (!isInCfMode) return
        diagnostics.log("Cloudflare 页面已完成一次加载: ${url.orEmpty()}")
        scheduleCfCompletionProbe(challengeView, 250L)
    }

    /** CF 成功时不保证会再触发导航回调，因此持续观察新的 cf_clearance Cookie。 */
    private fun scheduleCfCompletionProbe(challengeView: View, delayMs: Long = CF_PROBE_INTERVAL_MS) {
        if (
            !isInCfMode ||
            cfProbeScheduled ||
            cfCompletionProbing ||
            currentCfView() !== challengeView ||
            cfDialog?.isShowing != true
        ) return
        cfProbeScheduled = true
        challengeView.postDelayed(
            {
                cfProbeScheduled = false
                if (!isInCfMode || currentCfView() !== challengeView || cfDialog?.isShowing != true) return@postDelayed
                if (cfCompletionProbing) return@postDelayed
                refreshBrowserCookies(challengeView) {
                    if (!isInCfMode || currentCfView() !== challengeView || cfCompletionProbing) return@refreshBrowserCookies
                    val freshClearance = currentCfClearance()
                    if (!isFreshCfClearance(freshClearance)) {
                        probeCfActiveChallenge(challengeView) { active ->
                            if (!isInCfMode || currentCfView() !== challengeView || cfDialog?.isShowing != true) {
                                return@probeCfActiveChallenge
                            }
                            if (active == true) {
                                cfSawChallenge = true
                                val nowElapsed = SystemClock.elapsedRealtime()
                                if (cfDialogChallengeSeenAt == 0L) cfDialogChallengeSeenAt = nowElapsed
                                if (challengeView is GeckoView) {
                                    maybeInjectCfDialogPreclearance(challengeView)
                                    val activeSession = cfGeckoSession
                                    val userInteracting = cfDialogLastTouchAt > 0L &&
                                        nowElapsed - cfDialogLastTouchAt < VERIFY_SPIN_AFTER_TOUCH_RECOVER_MS
                                    if (activeSession != null && !userInteracting &&
                                        nowElapsed - cfDialogChallengeSeenAt >= VERIFY_SPIN_NO_TOUCH_RECOVER_MS
                                    ) {
                                        tryRecoverCfDialogRoute(challengeView, activeSession, "挑战组件持续转圈")
                                    }
                                }
                            } else if (active == false) {
                                cfDialogChallengeSeenAt = 0L
                            }
                            scheduleCfCompletionProbe(challengeView)
                        }
                        return@refreshBrowserCookies
                    }
                    probeCfActiveChallenge(challengeView) { active ->
                        if (!isInCfMode || currentCfView() !== challengeView || cfDialog?.isShowing != true) {
                            return@probeCfActiveChallenge
                        }
                        if (active == true) {
                            cfSawChallenge = true
                            val preclearanceReady = cfDialogPreclearanceTokenAt > 0L &&
                                SystemClock.elapsedRealtime() - cfDialogPreclearanceTokenAt in 0L..30_000L
                            if (preclearanceReady) {
                                cfQuietRounds++
                                if (cfQuietRounds >= CF_QUIET_ROUNDS_REQUIRED) {
                                    completeCfChallenge(challengeView, "登录弹窗 Preclearance 预签通过且稳定")
                                } else {
                                    scheduleCfCompletionProbe(challengeView)
                                }
                                return@probeCfActiveChallenge
                            }
                        }
                        // 沿用 master：新凭据出现后仍需连续确认挑战已结束；没读到标记不算确认。
                        if (active != false) {
                            cfQuietRounds = 0
                            scheduleCfCompletionProbe(challengeView)
                            return@probeCfActiveChallenge
                        }
                        cfQuietRounds++
                        if (cfQuietRounds >= CF_QUIET_ROUNDS_REQUIRED) {
                            completeCfChallenge(challengeView, "新 cf_clearance 且页面连续 $cfQuietRounds 轮无挑战标记")
                        } else {
                            scheduleCfCompletionProbe(challengeView)
                        }
                    }
                }
            },
            delayMs,
        )
    }

    /**
     * "没被 CF 接管"不等于"本轮签发了新凭据"。
     *
     * 源站 404 只说明这次请求回了源,而旧 clearance 残留时 CF 同样会直接放行回源。
     * 此前在这两种情况下都直接收口,于是拿着一枚已被判废的旧 clearance 去重放登录,
     * 必然再撞一次 403,最后以"Cloudflare 验证已失效"收场。改为先确认新 clearance
     * 真的出现;等不到就如实报失败,而不是让用户再看一遍同样的错误。
     */
    private fun awaitFreshClearanceThen(view: View, reason: String) {
        if (!isInCfMode || cfCompletionProbing) return
        val stillCurrent = cookieSyncGuard(view)
        // 已回源：等新凭据期间不露出 Discourse 的 404 页
        view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
        cfCompletionProbing = true
        cfProbeScheduled = false
        diagnostics.log("$reason，开始确认是否签发了新 cf_clearance")
        val deadline = SystemClock.elapsedRealtime() + CF_COMPLETION_PROBE_TIMEOUT_MS

        scope.launch(Dispatchers.Main) {
            delay(CF_COOKIE_SETTLE_DELAY_MS)
            while (isInCfMode && stillCurrent() && cfDialog?.isShowing == true) {
                try {
                    syncBrowserCookies(view, authorityStillValid = stillCurrent)
                } catch (_: CancellationException) {
                    return@launch
                } catch (error: Exception) {
                    diagnostics.log("等待 CF 凭据同步: ${error.message}")
                }
                if (!isInCfMode || !stillCurrent()) return@launch
                if (isFreshCfClearance(currentCfClearance())) {
                    cfCompletionProbing = false
                    completeCfChallenge(view, reason)
                    return@launch
                }
                if (SystemClock.elapsedRealtime() >= deadline) {
                    cfCompletionProbing = false
                    isInCfMode = false
                    diagnostics.log("$reason，但未签发新 cf_clearance，验证未完成")
                    dismissCfDialog()
                    onAuthCallback?.invoke(false, "Cloudflare 未签发新的验证凭据，请重试", false)
                    return@launch
                }
                delay(CF_PROBE_INTERVAL_MS)
            }
        }
    }

    /**
     * 与 Fluxdo 一致：新 clearance 出现即收口。不要在这里再请求 /session/csrf，
     * 否则验证后的短暂限流会把成功的 CF 流程误判为失败。
     */
    private fun completeCfChallenge(probeView: View, reason: String) {
        if (!isInCfMode) return
        val loginView = currentAuthView() ?: run {
            isInCfMode = false
            dismissCfDialog()
            return
        }
        diagnostics.log(
            "Cloudflare 验证完成($reason)，clearance=${clearanceFingerprint(currentCfClearance())}，" +
                "关闭验证窗口并恢复原认证请求",
        )
        isInCfMode = false
        cfProbeScheduled = false
        cfCompletionProbing = false
        cfDialogSwitchJob?.cancel()
        cfDialogSwitchJob = null
        cfDialogPreclearanceInjected = false
        cfDialogPreclearanceTokenAt = 0L
        cfDialogChallengeSeenAt = 0L
        cfDialogLastTouchAt = 0L
        cfGeckoView?.let { geckoBridges[it] }?.let { bridge ->
            scope.launch(Dispatchers.Main) { runCatching { bridge.stopPreclearanceAssist() } }
        }
        try {
            CookieManager.getInstance().flush()
            store.syncFromWebView()
        } finally {
            dismissCfDialog()
        }
        // 对齐 Fluxdo：底层网络栈沉淀后直接重放，绝不手动回灌以破坏原生 Cookie
        loginView.postDelayed(
            {
                if (currentAuthView() !== loginView || onAuthCallback == null) return@postDelayed
                CookieManager.getInstance().flush()
                resumePendingWebLogin(loginView)
            },
            CF_SETTLE_DELAY_MS,
        )
    }

    private fun currentCfClearance(): String? {
        if (!store.sessionChanging && Looper.myLooper() == Looper.getMainLooper()) {
            return store.syncFromWebView()[CF_CLEARANCE_COOKIE]?.takeIf { it.isNotBlank() }
        }
        val cm = CookieManager.getInstance()
        val header1 = cm.getCookie(Config.BASE_URL)
        val header2 = cm.getCookie("${Config.BASE_URL}/")
        return (SessionStore.parseCookieHeader(header1)[CF_CLEARANCE_COOKIE]
            ?: SessionStore.parseCookieHeader(header2)[CF_CLEARANCE_COOKIE])
            ?.takeIf { it.isNotBlank() && !store.isClearanceChallenged(it) }
    }

    private fun currentHealthyCfClearance(): String? =
        currentCfClearance()?.takeUnless { store.isClearanceChallenged(it) }

    private fun logTurnstileProbe(payload: String) {
        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return
        val path = obj.optString("path", "/")
        val pageType = obj.optString("pageType", "unknown")
        val managed = obj.optBoolean("managedChallenge", false)
        val hasScript = obj.optBoolean("hasTurnstileScript", false)
        val arr = obj.optJSONArray("publicSitekeys")
        val keys = if (arr == null || arr.length() == 0) {
            "无"
        } else {
            (0 until arr.length()).joinToString(",") { arr.optString(it) }
        }
        diagnostics.logThrottled(
            "turnstile-probe-$pageType-$keys",
            "[Turnstile探测] page=$pageType path=$path script=$hasScript managed=$managed sitekeys=[$keys]",
        )
        if (!managed && arr != null && arr.length() == 1) {
            store.savePublicTurnstileSitekey(arr.optString(0), "Gecko页面($pageType)")
        }
    }

    private fun resetPreclearanceState() {
        preclearanceDocSeq++
        preclearanceState = PreclearanceState.IDLE
        preclearanceInjections = 0
        preclearanceAttemptedInCurrentDoc = false
        preclearanceDocRetries = 0
        preclearanceTokenReceivedAt = 0L
        preclearanceStartedAt = 0L
        preclearanceInteractiveRequested = false
        preclearanceTransientError = false
    }

    private fun resetPreclearanceForNewDocument() {
        preclearanceDocSeq++
        preclearanceAttemptedInCurrentDoc = false
        preclearanceDocRetries = 0
        if (preclearanceState != PreclearanceState.TOKEN) {
            preclearanceState = PreclearanceState.IDLE
            preclearanceStartedAt = 0L
            preclearanceInteractiveRequested = false
            preclearanceTransientError = false
        }
    }

    private suspend fun maybeInjectPreclearanceAssist(view: GeckoView, stage: String) {
        val sitekey = store.getPublicTurnstileSitekey() ?: return
        val injection = withContext(Dispatchers.Main) {
            if (mainGeckoView !== view ||
                preclearanceInjections >= MAX_PRECLEARANCE_INJECTIONS ||
                preclearanceAttemptedInCurrentDoc ||
                preclearanceState != PreclearanceState.IDLE
            ) {
                return@withContext null
            }
            val currentBridge = geckoBridges[view]?.takeIf { it.isConnected() } ?: return@withContext null
            preclearanceAttemptedInCurrentDoc = true
            currentBridge to preclearanceDocSeq
        } ?: return
        val bridge = injection.first
        val targetDocSeq = injection.second

        val result = runCatching {
            withTimeoutOrNull(2_000L) { bridge.injectPreclearanceAssist(sitekey) }
        }.getOrNull()

        withContext(Dispatchers.Main) {
            if (preclearanceDocSeq != targetDocSeq || mainGeckoView !== view) return@withContext
            when (result) {
                "loading", "rendered" -> {
                    preclearanceInjections++
                    preclearanceStartedAt = SystemClock.elapsedRealtime()
                    if (preclearanceState == PreclearanceState.IDLE) {
                        preclearanceState = if (result == "rendered") PreclearanceState.RENDERED else PreclearanceState.PENDING
                    }
                    diagnostics.log(
                        "[Preclearance] $stage 已注入站方 Turnstile 辅助($result, 第${preclearanceInjections}次, key=${sitekey.take(10)}…)",
                    )
                }
                "already" -> {
                    preclearanceAttemptedInCurrentDoc = true
                }
                "not_challenge", null -> {
                    if (++preclearanceDocRetries < MAX_PRECLEARANCE_DOC_RETRIES) {
                        preclearanceAttemptedInCurrentDoc = false
                    }
                }
                else -> Unit
            }
        }
    }

    private fun handlePreclearanceEvent(payload: String) {
        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return
        val event = obj.optString("event").trim()
        when (event) {
            "rendered" -> {
                if (!preclearanceAttemptedInCurrentDoc || preclearanceState == PreclearanceState.STOPPED) return
                if (preclearanceState == PreclearanceState.IDLE || preclearanceState == PreclearanceState.PENDING) {
                    preclearanceState = PreclearanceState.RENDERED
                    if (preclearanceStartedAt == 0L) {
                        preclearanceStartedAt = SystemClock.elapsedRealtime()
                    }
                }
                diagnostics.log("[Preclearance] Turnstile 辅助组件已渲染，等待预签结果")
            }
            "token" -> {
                preclearanceState = PreclearanceState.TOKEN
                preclearanceTokenReceivedAt = SystemClock.elapsedRealtime()
                store.getPublicTurnstileSitekey()?.let { store.savePublicTurnstileSitekey(it, "Preclearance获发token") }
                val length = obj.optInt("length", 0)
                val touchTag = if (verifyPhase == VerifyPhase.RUNNING && verifyTouchedInSession) "，点击后" else ""
                diagnostics.log("[Preclearance] 静默预签获发 token (len=$length$touchTag)，等待 cf_clearance 稳定定稿")
            }
            "interactive", "error" -> {
                if (!preclearanceAttemptedInCurrentDoc && preclearanceState == PreclearanceState.IDLE) return
                if (event == "interactive") {
                    preclearanceInteractiveRequested = true
                    preclearanceTransientError = false
                }
                preclearanceState = PreclearanceState.STOPPED
                val err = obj.optString("error").trim()
                val isConfigError = event == "error" && store.invalidatePublicTurnstileSitekeyIfConfigError(err, "Preclearance回调")
                if (isConfigError) {
                    preclearanceTransientError = false
                    onPublicSitekeyInvalidatedOrMissing?.invoke("config_error:$err")
                } else if (event == "error") {
                    preclearanceTransientError = true
                }
                diagnostics.log(
                    "[Preclearance] 辅助已退出: $event${if (err.isNotBlank()) " ($err)" else ""}，交由原挑战页处理",
                )
            }
        }
    }

    /** 关闭静默验证胶囊或预热待点选状态，若无前台验证进行则回收离屏页面。 */
    fun dismissSilentVerifyUi() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch(Dispatchers.Main) { dismissSilentVerifyUi() }
            return
        }
        clearPromotableChallenge(unloadSession = true)
        if (!silentMainActive && _silentVerifyUiState.value.phase != SilentVerifyPhase.IDLE) {
            _silentVerifyUiState.value = SilentVerifyUiState()
        }
    }

    private fun resetSilentMainFlags() {
        silentMainLoadFailed = false
        silentMainLoadErrorCategory = 0
        silentMainLoadErrorCode = 0
        silentMainPageLoaded = false
        silentMainUnsuccessfulStopAt = 0L
        silentMainLastPageStartAt = 0L
        silentMainInChallengeTitle = false
        silentMainSawChallenge = false
        silentMainOriginReachedAt = 0L
        silentMainTitleShownAt = 0L
        silentMainStaleClearances = emptySet()
        silentMainTurnstileSignal = null
        silentMainTurnstileSignalAt = 0L
    }

    private fun clearPromotableChallenge(unloadSession: Boolean) {
        promotableCleanupJob?.cancel()
        promotableCleanupJob = null
        val wasActive = promotableChallengeActive
        promotableChallengeActive = false
        promotableChallengeExpiresAt = 0L
        promotableChallengeNetworkGeneration = -1L
        promotableChallengeRouteEpoch = -1L
        promotableChallengeSessionGeneration = -1L
        promotableChallengeStaleClearances = emptySet()
        promotableChallengeSawChallenge = false
        promotableChallengeLoaded = false
        promotableChallengeTitleShownAt = 0L
        if (unloadSession && wasActive && verifyPhase != VerifyPhase.RUNNING && !silentMainActive) {
            resetPreclearanceState()
            scope.launch(Dispatchers.Main) {
                if (verifyPhase != VerifyPhase.RUNNING && !silentMainActive && !promotableChallengeActive) {
                    runCatching {
                        mainGeckoView?.let { geckoBridges[it] }?.stopPreclearanceAssist()
                        mainGeckoSession?.takeIf { it.isOpen() }?.apply {
                            stop()
                            loadUri("about:blank")
                        }
                    }
                }
            }
        }
    }

    private fun canPromoteInFlightSilent(view: GeckoView): Boolean {
        if (lightweightTurnstileActive || !silentMainActive || mainGeckoView !== view || silentMainLoadFailed || verifyPhase == VerifyPhase.RUNNING) {
            return false
        }
        if (view.session?.isOpen() != true) return false
        if (isDohEdgeDegradedProvider?.invoke() == true) return false
        val startedAt = _silentVerifyUiState.value.startedAtElapsed
        return startedAt == 0L || SystemClock.elapsedRealtime() - startedAt < VERIFY_SPIN_NO_TOUCH_RECOVER_MS
    }

    private fun canPromoteWarmChallenge(view: GeckoView): Boolean {
        if (!promotableChallengeActive || mainGeckoView !== view || silentMainLoadFailed) return false
        if (silentMainTurnstileSignal == "interactiveTimeout") return false
        if (view.session?.isOpen() != true) return false
        if (isDohEdgeDegradedProvider?.invoke() == true) return false
        if (SystemClock.elapsedRealtime() >= promotableChallengeExpiresAt) return false
        if (store.sessionChanging || store.sessionGeneration != promotableChallengeSessionGeneration) return false
        val currentNet = networkGenerationProvider?.invoke() ?: -1L
        return currentNet == promotableChallengeNetworkGeneration
    }

    private fun armPromotableChallenge(
        staleClearances: Set<String>,
        sawChallenge: Boolean,
        pageLoaded: Boolean,
        titleShownAt: Long,
        startedAt: Long,
        reason: String,
        startedRouteEpoch: Long = switchRouteEpochCounter.get(),
    ) {
        promotableCleanupJob?.cancel()
        val netGen = networkGenerationProvider?.invoke() ?: -1L
        val sessionGen = store.sessionGeneration
        promotableChallengeStaleClearances = staleClearances
        promotableChallengeSawChallenge = sawChallenge
        promotableChallengeLoaded = pageLoaded
        promotableChallengeTitleShownAt = titleShownAt
        promotableChallengeNetworkGeneration = netGen
        promotableChallengeRouteEpoch = startedRouteEpoch
        promotableChallengeSessionGeneration = sessionGen
        promotableChallengeExpiresAt = SystemClock.elapsedRealtime() + PROMOTABLE_CHALLENGE_TTL_MS
        promotableChallengeActive = true
        _silentVerifyUiState.value = SilentVerifyUiState(
            phase = SilentVerifyPhase.NEEDS_MANUAL,
            startedAtElapsed = startedAt,
            promotableReady = true,
            reason = reason,
        )
        promotableCleanupJob = scope.launch(Dispatchers.Main) {
            while (promotableChallengeActive && verifyPhase != VerifyPhase.RUNNING && !silentMainActive) {
                delay(500L)
                if (!promotableChallengeActive || verifyPhase == VerifyPhase.RUNNING || silentMainActive) break
                val now = SystemClock.elapsedRealtime()
                val currentNet = networkGenerationProvider?.invoke() ?: -1L
                if (now >= promotableChallengeExpiresAt ||
                    store.sessionGeneration != promotableChallengeSessionGeneration ||
                    currentNet != promotableChallengeNetworkGeneration ||
                    store.sessionChanging ||
                    silentMainLoadFailed ||
                    silentMainTurnstileSignal == "interactiveTimeout"
                ) {
                    clearPromotableChallenge(unloadSession = true)
                    if (_silentVerifyUiState.value.phase == SilentVerifyPhase.NEEDS_MANUAL) {
                        _silentVerifyUiState.value = SilentVerifyUiState()
                    }
                    break
                }
                val view = mainGeckoView ?: continue
                val context = attachedActivityContext ?: appContext
                val snapshot = GeckoManager.liveChallengeSnapshot(context)
                val fresh = selectFreshCfClearance(snapshot.clearances, promotableChallengeStaleClearances)
                if (fresh != null && !store.isClearanceChallenged(fresh)) {
                    val freshExpiresAtMs = snapshot.clearanceExpiriesMs[fresh]?.takeIf { it > 0L }
                    val markers = probeGeckoMarkers(view)
                    val originNotFound = markers?.get(MARKER_ORIGIN_NOT_FOUND) == true
                    val activeChallenge = markers?.get(MARKER_CHALLENGE) == true && !originNotFound
                    val preclearanceHint = preclearanceTokenReceivedAt > 0L &&
                        now - preclearanceTokenReceivedAt in 0L..30_000L
                    if (preclearanceHint || (!activeChallenge && (markers != null || silentMainOriginReachedAt > 0L || !silentMainInChallengeTitle))) {
                        adoptGeckoClearance(
                            fresh,
                            expiresAtMs = freshExpiresAtMs,
                            clearedRouteEpoch = promotableChallengeRouteEpoch,
                        )
                        if (currentCfClearance() == fresh) {
                            lastClearedAtElapsed = now
                            interactiveChallengeSeenAt = 0L
                            resetPreclearanceState()
                            diagnostics.log("离屏预热验证页延后完成过盾，已静默收取 cf_clearance: ${clearanceFingerprint(fresh)}")
                            clearPromotableChallenge(unloadSession = true)
                            _silentVerifyUiState.value = SilentVerifyUiState()
                            onSilentChallengeCleared?.invoke()
                            break
                        }
                    }
                }
            }
        }
    }

    /** 当前是否持有未判废的 cf_clearance。需在主线程调用。 */
    fun hasHealthyCfClearance(): Boolean = currentHealthyCfClearance() != null

    /**
     * 自动预热或静默补签是否仍在进行。可见验证页一打开，进行中的静默过盾会立即让行中止，
     * 主动拉起验证页前要先等它收口，否则可能打断一次本可成功的无感过盾。需在主线程调用。
     */
    fun isSilentClearanceWorkActive(): Boolean =
        prewarmJob?.isActive == true || solveMutex.isLocked || silentMainActive ||
            (verifyPhase != VerifyPhase.RUNNING && verifyProbeJob?.isActive == true)

    private fun isFreshCfClearance(value: String?): Boolean =
        !value.isNullOrBlank() &&
            value != cfClearanceBeforeChallenge &&
            value !in cfStaleClearances &&
            !store.isClearanceChallenged(value)

    /**
     * 只认不带查询串的 /challenge。
     *
     * CF 在挑战过程中会带上 __cf_chl_* 查询串反复请求同一路径，那些响应不能当作
     * "已回源"的判据；对齐 Fluxdo 的 _isBareVerifyUrl。
     */
    private fun isBareChallengeUrl(url: String): Boolean {
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        return parsed.host == Config.HOST &&
            parsed.path == CF_CHALLENGE_PATH &&
            parsed.query.isNullOrEmpty()
    }

    private fun isChallengePathUrl(url: String): Boolean {
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        return parsed.host == Config.HOST && parsed.path == CF_CHALLENGE_PATH
    }

    /**
     * 对齐 Fluxdo：在 /challenge 页面注入防 404 闪现遮罩与卸载/DOM 404 监听器。
     * 一旦 CF 挑战完成触发页面卸载（beforeunload/pagehide），或 DOM 出现源站 404 特征，
     * 立即在当前 JS 帧塞入全屏纯色遮罩并通知原生层隐藏 WebView。
     */
    private fun installOriginFallbackMask(view: View) {
        val nightMode = (appContext.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val maskColor = if (isDarkCached || nightMode) "#1c1c1e" else "#f2f2f7"
        evaluateBrowserScript(view, buildOriginFallbackMaskScript(maskColor))
    }

    private fun hideOriginFallbackMask(view: View) {
        evaluateBrowserScript(view, "if (typeof window.__linuxdoHideCfMask === 'function') window.__linuxdoHideCfMask();")
    }

    /** 带 `cf-mitigated: challenge` 的响应是 CF 自己接管的挑战，不能算放行。 */
    private fun isCfMitigatedChallenge(response: WebResourceResponse?): Boolean =
        response?.responseHeaders
            ?.entries
            ?.any { it.key.equals("cf-mitigated", ignoreCase = true) && it.value.orEmpty().contains("challenge", true) }
            ?: false

    private fun cfMitigatedSuffix(response: WebResourceResponse?): String {
        val headers = response?.responseHeaders ?: return ""
        val interesting = headers.entries
            .filter { it.key.equals("cf-mitigated", true) || it.key.equals("cf-ray", true) }
            .joinToString(" ") { "${it.key.lowercase()}=${it.value}" }
        return if (interesting.isEmpty()) "" else " [$interesting]"
    }

    private fun resumePendingWebLogin(loginView: View) {
        when {
            awaitingSecondFactorLogin && !cachedSecondFactor.isNullOrBlank() -> {
                executeWebLogin(loginView, null, cachedSecondFactor, cachedSecondFactorMethod)
            }
            hcaptchaTempReady -> {
                retryingLoginWithHcaptchaToken = true
                executeWebLogin(loginView, null, cachedSecondFactor, cachedSecondFactorMethod)
            }
            !pendingHcaptchaToken.isNullOrBlank() -> {
                val hcaptchaToken = pendingHcaptchaToken
                retryingLoginWithHcaptchaToken = true
                executeWebLogin(loginView, hcaptchaToken, cachedSecondFactor, cachedSecondFactorMethod)
            }
            else -> {
                diagnostics.log("CF 通过后未保留 hCaptcha token，重新展示图形验证")
                loadCaptchaLogin(
                    login = cachedLogin,
                    password = cachedPassword,
                    secondFactorToken = cachedSecondFactor,
                    secondFactorMethod = cachedSecondFactorMethod,
                    isDark = isDarkCached,
                    resetCfRetry = false,
                    emailSendTo = cachedEmailSend,
                    emailLoginToken = cachedEmailLoginToken,
                    onResult = onAuthCallback ?: { _, _, _ -> },
                )
            }
        }
    }

    private fun executeWebLogin(
        view: View,
        hcaptchaToken: String?,
        secondFactorToken: String? = null,
        secondFactorMethod: Int = 1,
    ) {
        val submissionCallback = onAuthCallback ?: return
        val submissionId = UUID.randomUUID().toString()
        val submissionGeneration = authSubmissionGeneration
        val hcaptchaJson = hcaptchaToken?.let(JSONObject::quote) ?: "null"
        val secondFactorJson = secondFactorToken?.let(JSONObject::quote) ?: "null"
        val secondFactorMethodJson = JSONObject.quote(secondFactorMethod.toString())
        val submissionIdJson = JSONObject.quote(submissionId)
        val previousJob = authSubmitJob
        authSubmitJob = scope.launch(Dispatchers.Main) {
            previousJob?.join()
            if (submissionGeneration != authSubmissionGeneration) return@launch
            TopicRepository.postGate.withLock {
                if (submissionGeneration != authSubmissionGeneration) return@withLock
                if (TopicRepository.isRateLimitCoolingDown()) {
                    val remainingSec = ((TopicRepository.rateLimitRemainingMs() + 999L) / 1000L).coerceAtLeast(1L)
                    submissionCallback(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
                    return@withLock
                }
                TopicRepository.throttlePost(burst = true)
                if (submissionGeneration != authSubmissionGeneration) return@withLock
                if (TopicRepository.isRateLimitCoolingDown()) {
                    val remainingSec = ((TopicRepository.rateLimitRemainingMs() + 999L) / 1000L).coerceAtLeast(1L)
                    submissionCallback(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
                    return@withLock
                }

                currentSubmissionId = submissionId
                currentSubmissionCallback = submissionCallback
                val completion = CompletableDeferred<AuthSubmitResult>()
                authSubmitCompletion = completion
                try {
                    evaluateBrowserScript(view,
                        """
                            (function () {
                              if (typeof window.__linuxdoRunLogin !== 'function') return false;
                              if (typeof window.__linuxdoShowSubmitting === 'function') {
                                window.__linuxdoShowSubmitting();
                              }
                              window.__linuxdoRunLogin($submissionIdJson, $hcaptchaJson, $secondFactorJson, $secondFactorMethodJson);
                              return true;
                            })();
                        """.trimIndent(),
                    ) { raw ->
                        if (decodeJsValue(raw) == "true") return@evaluateBrowserScript
                        retryingLoginWithHcaptchaToken = false
                        diagnostics.log("网页登录脚本已丢失，重新展示图形验证")
                        if (currentSubmissionId == submissionId) {
                            currentSubmissionId = null
                            currentSubmissionCallback = null
                            completion.complete(AuthSubmitResult.SCRIPT_MISSING)
                            loadCaptchaLogin(
                                login = cachedLogin,
                                password = cachedPassword,
                                secondFactorToken = cachedSecondFactor,
                                secondFactorMethod = cachedSecondFactorMethod,
                                isDark = isDarkCached,
                                resetCfRetry = false,
                                emailSendTo = cachedEmailSend,
                                emailLoginToken = cachedEmailLoginToken,
                                onResult = submissionCallback,
                            )
                        }
                    }
                    val result = withTimeoutOrNull(25_000L) {
                        completion.await()
                    }

                    if (result == null && currentSubmissionId == submissionId) {
                        diagnostics.log("WebView 登录等待超时(25s)，主动中断底层网络请求")
                        abortActiveAuthSubmission(submissionId, view, completion)
                        val abortResult = completion.await()
                        if (abortResult == AuthSubmitResult.ABORTED && cancelledSubmissionId != submissionId) {
                            submissionCallback(false, "登录超时，请重试", false)
                        }
                    }
                } finally {
                    if (currentSubmissionId == submissionId) {
                        currentSubmissionId = null
                        currentSubmissionCallback = null
                    }
                    if (authSubmitCompletion === completion) authSubmitCompletion = null
                    if (cancelledSubmissionId == submissionId) cancelledSubmissionId = null
                    TopicRepository.markPostCompleted()
                }
            }
        }
    }

    private fun executeNativeLogin(
        hcaptchaToken: String?,
        secondFactorToken: String? = null,
        secondFactorMethod: Int = 1,
    ) {
        val client = httpClientProvider?.invoke()
        if (client == null) {
            diagnostics.log("Native 登录失败: HTTP 客户端未就绪")
            onAuthCallback?.invoke(false, "网络通道未就绪，请稍后重试", false)
            return
        }

        val submissionCallback = onAuthCallback ?: return
        val isEmailMode = !cachedEmailSend.isNullOrBlank()
        val isEmailTokenMode = !cachedEmailLoginToken.isNullOrBlank()

        authWebView?.post {
            authWebView?.evaluateJavascript(
                "(function(){ if (typeof window.__linuxdoShowSubmitting === 'function') window.__linuxdoShowSubmitting(); })()",
                null,
            )
        }

        val previousJob = authSubmitJob
        authSubmitJob = scope.launch(Dispatchers.IO) {
            previousJob?.join()
            TopicRepository.postGate.withLock {
                suspend fun abortIfCoolingDown(): Boolean {
                    if (!TopicRepository.isRateLimitCoolingDown()) return false
                    val remainingSec = ((TopicRepository.rateLimitRemainingMs() + 999L) / 1000L).coerceAtLeast(1L)
                    withContext(Dispatchers.Main) {
                        submissionCallback(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
                    }
                    return true
                }
                if (abortIfCoolingDown()) return@withLock
                TopicRepository.throttlePost(burst = true)
                if (abortIfCoolingDown()) return@withLock
                try {
                    // 1. 获取 CSRF Token
                    diagnostics.log("Native 登录第 1 步: 请求 /session/csrf...")
                    val csrfReq = Request.Builder()
                        .url("${Config.BASE_URL}/session/csrf")
                        .header("X-Requested-With", "XMLHttpRequest")
                        .header("Accept", "application/json")
                        .build()

                    var csrfToken: String? = null
                    client.newCall(csrfReq).execute().use { resp ->
                        val cookies = Cookie.parseAll(resp.request.url, resp.headers)
                        if (cookies.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                store.applyResponseCookies(cookies)
                                CookieManager.getInstance().flush()
                            }
                        }
                        if (resp.code == 429) {
                            val retryAfter = HttpHeaderUtils.parseRetryAfter(resp.header("Retry-After"))
                            TopicRepository.enterRateLimitCooldown("/session/csrf", retryAfter, sessionStore = store)
                        }
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            diagnostics.log("CSRF 请求失败: HTTP ${resp.code}")
                            val isCf = ChallengeDetector.isChallenge(
                                resp.code,
                                resp.header("cf-mitigated"),
                                body,
                                resp.header("Content-Type"),
                            )
                            withContext(Dispatchers.Main) {
                                if (isCf) {
                                    if (!cfRetryUsed) {
                                        cfRetryUsed = true
                                        diagnostics.log("CSRF 遇到 Cloudflare 盾 (HTTP ${resp.code})，正在安全弹窗内启动 /challenge 验证...")
                                        launchCfChallenge()
                                    } else {
                                        submissionCallback(false, "安全防护拦截 (HTTP ${resp.code})，请重试或开启网络加速", false)
                                    }
                                } else if (resp.code == 429) {
                                    val remainingSec = (TopicRepository.rateLimitRemainingMs() / 1000L).coerceAtLeast(1L)
                                    submissionCallback(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
                                } else {
                                    submissionCallback(false, "CSRF 获取失败: HTTP ${resp.code}", false)
                                }
                            }
                            return@launch
                        }
                        csrfToken = try {
                            JSONObject(body).optString("csrf")
                        } catch (_: Exception) {
                            null
                        }
                    }

                    if (csrfToken.isNullOrBlank()) {
                        diagnostics.log("CSRF Token 解析为空")
                        withContext(Dispatchers.Main) {
                            submissionCallback(false, "CSRF Token 解析失败", false)
                        }
                        return@launch
                    }
                    diagnostics.log("Native 登录: 获取 CSRF 成功")

                    // 2. 兑换 hCaptcha token (若有)
                    if (!hcaptchaToken.isNullOrBlank()) {
                        if (abortIfCoolingDown()) return@launch
                        diagnostics.log("Native 登录第 2 步: 兑换 hCaptcha token...")
                        val endpoints = listOf("/captcha/hcaptcha/create.json", "/hcaptcha/create.json")
                        var hOk = false
                        var lastCode = 0
                        var isCfEncountered = false

                        for (ep in endpoints) {
                            if (abortIfCoolingDown()) return@launch
                            val hBody = FormBody.Builder()
                                .add("token", hcaptchaToken)
                                .build()
                            val hReq = Request.Builder()
                                .url("${Config.BASE_URL}$ep")
                                .post(hBody)
                                .header("X-CSRF-Token", csrfToken)
                                .header("X-Requested-With", "XMLHttpRequest")
                                .header("Accept", "application/json")
                                .build()

                            client.newCall(hReq).execute().use { resp ->
                                lastCode = resp.code
                                val cookies = Cookie.parseAll(resp.request.url, resp.headers)
                                if (cookies.isNotEmpty()) {
                                    withContext(Dispatchers.Main) {
                                        store.applyResponseCookies(cookies)
                                        CookieManager.getInstance().flush()
                                    }
                                }
                                if (resp.code == 429) {
                                    val retryAfter = HttpHeaderUtils.parseRetryAfter(resp.header("Retry-After"))
                                    TopicRepository.enterRateLimitCooldown(ep, retryAfter, sessionStore = store)
                                }
                                if (resp.isSuccessful) {
                                    hOk = true
                                } else if (resp.code == 403 || resp.code == 503 || resp.header("cf-mitigated") != null) {
                                    val errBody = resp.body?.string().orEmpty()
                                    if (ChallengeDetector.isChallenge(
                                            resp.code,
                                            resp.header("cf-mitigated"),
                                            errBody,
                                            resp.header("Content-Type"),
                                        )
                                    ) {
                                        isCfEncountered = true
                                    }
                                }
                            }
                            if (hOk || isCfEncountered || lastCode != 404) break
                        }

                        if (!hOk) {
                            diagnostics.log("hCaptcha Token 兑换失败: HTTP $lastCode")
                            withContext(Dispatchers.Main) {
                                if (isCfEncountered && !cfRetryUsed) {
                                    cfRetryUsed = true
                                    diagnostics.log("hCaptcha 兑换遇到 Cloudflare 盾 (403)，正在安全弹窗内启动 /challenge 验证...")
                                    launchCfChallenge()
                                } else if (lastCode == 429) {
                                    val remainingSec = (TopicRepository.rateLimitRemainingMs() / 1000L).coerceAtLeast(1L)
                                    submissionCallback(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
                                } else {
                                    submissionCallback(false, "人机验证令牌兑换失败 (HTTP $lastCode)，请重试", false)
                                }
                            }
                            return@launch
                        }
                        diagnostics.log("Native 登录: hCaptcha Token 兑换成功")
                    }

                    // 3. 提交登录 /session.json 或 发送邮件 /u/email-login.json
                    if (abortIfCoolingDown()) return@launch
                    if (isEmailMode) {
                        val email = cachedEmailSend.orEmpty()
                        diagnostics.log("Native 登录第 3 步: 提交发送登录邮件 $email (/u/email-login.json)...")
                        val jsonPayload = JSONObject().put("login", email).toString()
                        val emailReq = Request.Builder()
                            .url("${Config.BASE_URL}/u/email-login.json")
                            .post(jsonPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                            .header("X-CSRF-Token", csrfToken)
                            .header("X-Requested-With", "XMLHttpRequest")
                            .header("Referer", "${Config.BASE_URL}/login")
                            .header("Accept", "application/json")
                            .build()

                        client.newCall(emailReq).execute().use { resp ->
                            val cookies = Cookie.parseAll(resp.request.url, resp.headers)
                            if (cookies.isNotEmpty()) {
                                withContext(Dispatchers.Main) {
                                    store.applyResponseCookies(cookies)
                                    CookieManager.getInstance().flush()
                                }
                            }
                            if (resp.code == 429) {
                                val retryAfter = HttpHeaderUtils.parseRetryAfter(resp.header("Retry-After"))
                                TopicRepository.enterRateLimitCooldown("/u/email-login.json", retryAfter, sessionStore = store)
                            }
                            val bodyStr = resp.body?.string().orEmpty()
                            diagnostics.log("邮箱登录响应 HTTP ${resp.code}: ${bodyStr.take(200)}")

                            val resObj = try { JSONObject(bodyStr) } catch (_: Exception) { null }
                            val success = resp.isSuccessful && (resObj?.optString("success") == "OK")
                            val msg = if (success) {
                                "登录邮件已发送至 $email，请查收邮件并点击其中的链接登录"
                            } else {
                                val err = resObj?.optString("errors") ?: resObj?.optString("error")
                                err?.takeIf { it.isNotBlank() } ?: "发送失败: HTTP ${resp.code}"
                            }
                            val isCf = !success && ChallengeDetector.isChallenge(
                                resp.code,
                                resp.header("cf-mitigated"),
                                bodyStr,
                                resp.header("Content-Type"),
                            )
                            withContext(Dispatchers.Main) {
                                if (isCf) {
                                    if (!cfRetryUsed) {
                                        cfRetryUsed = true
                                        diagnostics.log("邮箱登录遇到 Cloudflare 盾 (HTTP ${resp.code})，正在安全弹窗内启动 /challenge 验证...")
                                        launchCfChallenge()
                                    } else {
                                        submissionCallback(false, "安全防护拦截 (HTTP ${resp.code})，请重试或开启网络加速", false)
                                    }
                                } else if (!success && resp.code == 429) {
                                    val remainingSec = (TopicRepository.rateLimitRemainingMs() / 1000L).coerceAtLeast(1L)
                                    submissionCallback(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
                                } else {
                                    submissionCallback(success, msg, false)
                                }
                            }
                        }
                    } else if (isEmailTokenMode) {
                        val token = cachedEmailLoginToken.orEmpty().trim()
                        val path = "/session/email-login/${Uri.encode(token)}"
                        diagnostics.log("Native 登录第 3 步: 提交邮件登录令牌兑换 $path...")
                        val payloadObj = JSONObject()
                        if (!secondFactorToken.isNullOrBlank()) {
                            payloadObj.put("second_factor_token", secondFactorToken.trim())
                            payloadObj.put("second_factor_method", secondFactorMethod)
                        }
                        val tokenReq = Request.Builder()
                            .url("${Config.BASE_URL}$path")
                            .post(payloadObj.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                            .header("X-CSRF-Token", csrfToken)
                            .header("X-Requested-With", "XMLHttpRequest")
                            .header("Referer", "${Config.BASE_URL}$path")
                            .header("Accept", "application/json")
                            .build()

                        client.newCall(tokenReq).execute().use { resp ->
                            val cookies = Cookie.parseAll(resp.request.url, resp.headers)
                            if (cookies.isNotEmpty()) {
                                withContext(Dispatchers.Main) {
                                    store.applyResponseCookies(cookies)
                                    CookieManager.getInstance().flush()
                                }
                            }
                            if (resp.code == 429) {
                                val retryAfter = HttpHeaderUtils.parseRetryAfter(resp.header("Retry-After"))
                                TopicRepository.enterRateLimitCooldown(path, retryAfter, sessionStore = store)
                            }
                            val bodyStr = resp.body?.string().orEmpty()
                            diagnostics.log("邮件令牌兑换响应 HTTP ${resp.code}: ${bodyStr.take(200)}")

                            val resObj = try { JSONObject(bodyStr) } catch (_: Exception) { null }
                            val error = resObj?.optString("error")?.takeIf { it.isNotBlank() }
                                ?: resObj?.optString("errors")?.takeIf { it.isNotBlank() }
                            val has2faToken = !secondFactorToken.isNullOrBlank()
                            val secondFactorRequired = isSecondFactorResponse(resObj, has2faToken)

                            withContext(Dispatchers.Main) {
                                if (secondFactorRequired) {
                                    awaitingSecondFactorLogin = true
                                    val msg = extractSecondFactorMessage(resObj, has2faToken)
                                    submissionCallback(false, msg, true)
                                } else if (!error.isNullOrBlank()) {
                                    awaitingSecondFactorLogin = false
                                    submissionCallback(false, error, false)
                                } else if (resp.isSuccessful) {
                                    awaitingSecondFactorLogin = false
                                    CookieManager.getInstance().flush()
                                    diagnostics.log("Native 邮件令牌兑换登录成功！")
                                    submissionCallback(true, null, false)
                                } else {
                                    awaitingSecondFactorLogin = false
                                    val isCf = ChallengeDetector.isChallenge(
                                        resp.code,
                                        resp.header("cf-mitigated"),
                                        bodyStr,
                                        resp.header("Content-Type"),
                                    )
                                    if (isCf) {
                                        if (!cfRetryUsed) {
                                            cfRetryUsed = true
                                            diagnostics.log("邮件令牌兑换遇到 Cloudflare 盾 (HTTP ${resp.code})，正在安全弹窗内启动 /challenge 验证...")
                                            launchCfChallenge()
                                        } else {
                                            submissionCallback(false, "安全防护拦截 (HTTP ${resp.code})，请重试或开启网络加速", false)
                                        }
                                    } else if (resp.code == 429) {
                                        val remainingSec = (TopicRepository.rateLimitRemainingMs() / 1000L).coerceAtLeast(1L)
                                        submissionCallback(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
                                    } else {
                                        submissionCallback(false, "登录链接无效或已过期 (HTTP ${resp.code})", false)
                                    }
                                }
                            }
                        }
                    } else {
                        diagnostics.log("Native 登录第 3 步: 提交登录凭据 session.json...")
                        val sessionBodyBuilder = FormBody.Builder()
                            .add("login", cachedLogin)
                            .add("password", cachedPassword)

                        if (!secondFactorToken.isNullOrBlank()) {
                            sessionBodyBuilder
                                .add("second_factor_token", secondFactorToken)
                                .add("second_factor_method", secondFactorMethod.toString())
                        }

                        val sessionReq = Request.Builder()
                            .url("${Config.BASE_URL}/session.json")
                            .post(sessionBodyBuilder.build())
                            .header("X-CSRF-Token", csrfToken)
                            .header("X-Requested-With", "XMLHttpRequest")
                            .header("Referer", "${Config.BASE_URL}/login")
                            .header("Accept", "application/json")
                            .build()

                        client.newCall(sessionReq).execute().use { resp ->
                            val cookies = Cookie.parseAll(resp.request.url, resp.headers)
                            if (cookies.isNotEmpty()) {
                                withContext(Dispatchers.Main) {
                                    store.applyResponseCookies(cookies)
                                    CookieManager.getInstance().flush()
                                }
                            }
                            if (resp.code == 429) {
                                val retryAfter = HttpHeaderUtils.parseRetryAfter(resp.header("Retry-After"))
                                TopicRepository.enterRateLimitCooldown("/session.json", retryAfter, sessionStore = store)
                            }

                            val bodyStr = resp.body?.string().orEmpty()
                            diagnostics.log("登录响应 HTTP ${resp.code}: ${bodyStr.take(200)}")

                            val resObj = try { JSONObject(bodyStr) } catch (_: Exception) { null }
                            val error = resObj?.optString("error")
                            val user = resObj?.optJSONObject("user")?.optString("username")

                            val has2faToken = !secondFactorToken.isNullOrBlank()
                            val is2FA = isSecondFactorResponse(resObj, has2faToken)

                            withContext(Dispatchers.Main) {
                                if (is2FA) {
                                    awaitingSecondFactorLogin = true
                                    val msg = extractSecondFactorMessage(resObj, has2faToken)
                                    submissionCallback(false, msg, true)
                                } else if (!error.isNullOrBlank() && user.isNullOrBlank()) {
                                    awaitingSecondFactorLogin = false
                                    submissionCallback(false, error, false)
                                } else if (resp.isSuccessful || !user.isNullOrBlank()) {
                                    lastAuthenticatedUser = parseAuthenticatedUser(resObj?.optJSONObject("user"))
                                    awaitingSecondFactorLogin = false
                                    CookieManager.getInstance().flush()
                                    diagnostics.log("Native 登录成功！用户: ${user ?: cachedLogin}")
                                    submissionCallback(true, null, false)
                                } else {
                                    awaitingSecondFactorLogin = false
                                    val isCf = ChallengeDetector.isChallenge(
                                        resp.code,
                                        resp.header("cf-mitigated"),
                                        bodyStr,
                                        resp.header("Content-Type"),
                                    )
                                    if (isCf) {
                                        if (!cfRetryUsed) {
                                            cfRetryUsed = true
                                            diagnostics.log("Native 登录遇到 Cloudflare 盾 (HTTP ${resp.code})，正在安全弹窗内启动 /challenge 验证...")
                                            launchCfChallenge()
                                        } else {
                                            submissionCallback(false, "登录安全防护校验拦截 (HTTP ${resp.code})，可开启网络加速完成登录", false)
                                        }
                                    } else if (resp.code == 429) {
                                        val remainingSec = (TopicRepository.rateLimitRemainingMs() / 1000L).coerceAtLeast(1L)
                                        submissionCallback(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
                                    } else {
                                        submissionCallback(false, "登录失败: HTTP ${resp.code}", false)
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    diagnostics.log("Native 登录异常: ${e.message}")
                    withContext(Dispatchers.Main) {
                        submissionCallback(false, "登录网络异常: ${e.message ?: "连接失败"}", false)
                    }
                } finally {
                    TopicRepository.markPostCompleted()
                }
            }
        }
    }

    private fun abortActiveAuthSubmission(
        submissionId: String,
        view: View,
        completion: CompletableDeferred<AuthSubmitResult>,
    ) {
        if (authAbortSubmissionId == submissionId && authAbortJob?.isActive == true) return

        val acknowledgement = CompletableDeferred<Unit>()
        authAbortSubmissionId = submissionId
        authAbortAcknowledgement = acknowledgement
        if (authWebView === view) authWebView = null
        if (authGeckoView === view) {
            authGeckoView = null
            authGeckoSession = null
        }
        pendingAuthHtml = null
        authHtmlInjected = false
        val submissionIdJson = JSONObject.quote(submissionId)
        runCatching {
            evaluateBrowserScript(view,
                """
                    (function () {
                      if (typeof window.__linuxdoAbortLogin !== 'function') return false;
                      return window.__linuxdoAbortLogin($submissionIdJson) !== false;
                    })();
                """.trimIndent(),
            ) { raw ->
                if (decodeJsValue(raw) != "true") acknowledgement.complete(Unit)
                runCatching { stopBrowserLoading(view) }
            }
        }.onFailure { acknowledgement.complete(Unit) }

        authAbortJob = CoroutineScope(Dispatchers.Main).launch {
            withTimeoutOrNull(AUTH_ABORT_ACK_TIMEOUT_MS) { acknowledgement.await() }
            destroyAuthBrowser(view)
            if (currentSubmissionId == submissionId) {
                currentSubmissionId = null
                currentSubmissionCallback = null
            }
            if (authSubmitCompletion === completion) authSubmitCompletion = null
            if (cancelledSubmissionId == submissionId) cancelledSubmissionId = null
            if (authAbortSubmissionId == submissionId) {
                authAbortSubmissionId = null
                authAbortAcknowledgement = null
                authAbortJob = null
            }
            completion.complete(AuthSubmitResult.ABORTED)
        }
    }

    private fun destroyAuthBrowser(view: View) {
        if (authWebView === view || authGeckoView === view) {
            emailLinkPollJob?.cancel()
            emailLinkPollJob = null
            emailLinkInitialTokenHash = ""
        }
        if (authWebView === view) authWebView = null
        if (authGeckoView === view) {
            authGeckoView = null
            authGeckoSession = null
        }
        geckoBridges.remove(view)?.close()
        runCatching { (view.context as? MutableContextWrapper)?.baseContext = appContext }
        runCatching { stopBrowserLoading(view) }
        if (view is WebView) {
            runCatching { view.removeJavascriptInterface(BRIDGE_NAME) }
            runCatching { view.destroy() }
        } else if (view is GeckoView) {
            val session = view.session
            view.releaseSession()
            session?.close()
        }
    }

    private fun endLoginClearanceRecovery(recoveryId: Long? = loginCfRecoveryId) {
        if (recoveryId == null) return
        if (loginCfRecoveryId == recoveryId) loginCfRecoveryId = null
        store.endClearanceRecovery(recoveryId)
    }

    private fun dismissCfDialog() {
        endLoginClearanceRecovery()
        val dialog = cfDialog ?: return
        val view = cfWebView
        val gView = cfGeckoView
        val gSession = cfGeckoSession
        cfDialog = null
        cfWebView = null
        cfGeckoView = null
        cfGeckoSession = null
        cfProbeScheduled = false
        cfCompletionProbing = false
        cfQuietRounds = 0
        cfDialogSwitchJob?.cancel()
        cfDialogSwitchJob = null
        cfDialogPreclearanceInjected = false
        cfDialogPreclearanceTokenAt = 0L
        cfDialogChallengeSeenAt = 0L
        cfDialogLastTouchAt = 0L
        cfGeckoInitJob?.cancel()
        gView?.let { geckoBridges.remove(it)?.close() }
        dialog.setOnDismissListener(null)
        dialog.dismiss()
        view?.destroy()
        gView?.releaseSession()
        gSession?.close()
    }

    /**
     * 借鉴 Fluxdo 的安全认证机制：
     * 不加载臃肿的 Discourse Ember 单页应用，而是用 BaseURL=https://linux.do 加载极简的
     * 内联 HTML。在没有任何 CSS 污染的标准容器里渲染 hCaptcha，并在验证通过后直接在
     * WebView 内核中同源 fetch 完成 CSRF -> hCaptcha Token 兑换 -> session.json 登录。
     * 若 CSRF 被 CF 拦截，保留本页 hCaptcha/2FA 会话，交由独立 CF 窗口完成后自动重放。
     */
    private var cachedSecondFactorMethod: Int = 1

    fun loadCaptchaLogin(
        login: String,
        password: String,
        secondFactorToken: String? = null,
        secondFactorMethod: Int = 1,
        isDark: Boolean = false,
        resetCfRetry: Boolean = true,
        /** 非空时切换为"发送登录邮件"模式：同一套 hCaptcha/CF 机制，提交的是 /u/email-login.json。 */
        emailSendTo: String? = null,
        /** 非空时切换为"邮件链接/验证码兑换"模式：提交 POST /session/email-login/:token。 */
        emailLoginToken: String? = null,
        onResult: (success: Boolean, errorMsg: String?, need2FA: Boolean) -> Unit,
    ) {
        if (TopicRepository.isRateLimitCoolingDown()) {
            val remainingSec = (TopicRepository.rateLimitRemainingMs() / 1000L).coerceAtLeast(1L)
            onResult(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
            return
        }
        onAuthCallback = onResult
        emailLinkPollJob?.cancel()
        emailLinkPollJob = null
        pendingEmailLink = null
        emailLinkCompleting = false
        emailLinkInitialTokenHash = ""
        cachedLogin = login
        cachedPassword = password
        cachedSecondFactor = secondFactorToken
        cachedSecondFactorMethod = secondFactorMethod
        cachedEmailSend = emailSendTo
        cachedEmailLoginToken = emailLoginToken
        isDarkCached = isDark
        isInCfMode = false
        hcaptchaTempReady = false
        if (resetCfRetry) {
            cfRetryUsed = false
            pendingHcaptchaToken = null
            retryingLoginWithHcaptchaToken = false
            awaitingSecondFactorLogin = false
        }

        val uJson = JSONObject.quote(login)
        val pJson = JSONObject.quote(password)
        val emailJson = JSONObject.quote(emailSendTo.orEmpty())
        val emailLoginTokenJson = JSONObject.quote(emailLoginToken.orEmpty())
        val emailMode = !emailSendTo.isNullOrBlank()
        val sfJson = if (!secondFactorToken.isNullOrBlank()) JSONObject.quote(secondFactorToken) else "null"
        val sfMethodJson = JSONObject.quote(secondFactorMethod.toString())
        val bgBadge = if (isDark) "rgba(10, 132, 255, 0.22)" else "rgba(0, 122, 255, 0.12)"
        val tipColor = if (isDark) "#f5f5f7" else "#1c1c1e"
        val statusColor = if (isDark) "#0a84ff" else "#007aff"
        val hTheme = if (isDark) "dark" else "light"

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1, user-scalable=no">
              <style>
                * { box-sizing: border-box; }
                html, body {
                  margin: 0; padding: 0; width: 100%; height: 100%;
                  background: ${if (isDark) "#1c1c1e" else "#ffffff"};
                  color-scheme: $hTheme;
                  overflow-x: hidden;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                  -webkit-text-size-adjust: 100%;
                }
                .wrap {
                  width: 100%; min-height: 100%;
                  display: flex; flex-direction: column; align-items: center; justify-content: flex-start;
                  gap: 16px; padding: 24px 16px 20px 16px; text-align: center;
                }
                .badge {
                  width: 48px; height: 48px; border-radius: 50%; display: flex;
                  align-items: center; justify-content: center;
                  background: $bgBadge; font-size: 24px;
                }
                .tip {
                  font-size: 14px; line-height: 1.5; color: $tipColor; margin: 0; max-width: 300px;
                  text-align: center; font-weight: 500;
                }
                .h-captcha { min-height: 78px; margin-top: 4px; pointer-events: auto; touch-action: manipulation; }
                .spinner {
                  width: 30px; height: 30px; border: 3px solid rgba(0, 122, 255, 0.25);
                  border-radius: 50%; border-top-color: $statusColor;
                  animation: spin 0.8s linear infinite; display: inline-block;
                }
                .submitting {
                  position: fixed; inset: 0; z-index: 10; display: none;
                  flex-direction: column; align-items: center; justify-content: center; gap: 16px;
                  padding: 32px 16px; background: ${if (isDark) "rgba(28, 28, 30, 0.94)" else "rgba(255, 255, 255, 0.94)"};
                  color: $tipColor; font-size: 15px; font-weight: 500;
                }
                @keyframes spin { to { transform: rotate(360deg); } }
              </style>
            </head>
            <body>
              <div id="main-content" class="wrap">
                <div class="badge">🛡️</div>
                <p class="tip">${if (emailMode) "勾选下方方框，确认你不是机器人即可发送登录邮件" else "勾选下方方框，确认你不是机器人即可继续登录"}</p>
                <div id="cap" class="h-captcha"
                  data-sitekey="a776b4ac-8c4c-441e-986a-c6ee9ed8cf08"
                  data-callback="onPass"
                  data-theme="$hTheme"
                  data-size="normal"></div>
              </div>
              <div id="submitting" class="submitting">
                <div class="spinner"></div>
                <div>正在验证登录…</div>
              </div>
              <script>
                function callBridge(name, payload) {
                  try {
                    if (window.__ldb && window.__ldb[name]) {
                      window.__ldb[name](payload);
                    }
                  } catch (e) {}
                }

                function onPass(token) {
                  callBridge('onHcaptchaPass', token);
                }

                function showSubmitting() {
                  var overlay = document.getElementById('submitting');
                  if (overlay) overlay.style.display = 'flex';
                }

                var currentAbortController = null;
                var currentLoginSubmissionId = null;
                function abortCurrentLogin(subId) {
                  if (!subId || currentLoginSubmissionId !== subId || !currentAbortController) return false;
                  try {
                    currentAbortController.abort();
                    return true;
                  } catch (e) {
                    return false;
                  }
                }
                window.__linuxdoAbortLogin = abortCurrentLogin;
                function reportLoginAbort(subId) {
                  callBridge('onAuthAborted', subId);
                }

                async function fetchCsrfOnce(signal) {
                  var attempt = new AbortController();
                  var timedOut = false;
                  var onAbort = function () { attempt.abort(); };
                  signal.addEventListener('abort', onAbort);
                  if (signal.aborted) attempt.abort();
                  var timer = setTimeout(function () { timedOut = true; attempt.abort(); }, $LOGIN_CSRF_TIMEOUT_MS);
                  try {
                    var response = await fetch('/session/csrf', {
                      method: 'GET',
                      headers: { 'X-Requested-With': 'XMLHttpRequest', 'Accept': 'application/json' },
                      credentials: 'include',
                      cache: 'no-store',
                      signal: attempt.signal
                    });
                    return { response: response, text: await response.text() };
                  } catch (e) {
                    if (timedOut && !signal.aborted) throw new Error('csrf 请求超时');
                    throw e;
                  } finally {
                    clearTimeout(timer);
                    signal.removeEventListener('abort', onAbort);
                  }
                }

                // 只在没拿到 HTTP 响应时重试一次；403/429 等响应原样返回，避免挑战或限流时重复请求。
                async function fetchCsrf(signal) {
                  try {
                    return await fetchCsrfOnce(signal);
                  } catch (e) {
                    if (signal.aborted) throw e;
                    callBridge('onDiagnostic', 'csrf 首次请求失败，重试一次: ' + String(e));
                    return await fetchCsrfOnce(signal);
                  }
                }

                async function runLogin(subId, hcaptchaToken, secondFactorOverride, secondFactorMethodOverride) {
                  if (typeof AbortController === 'undefined') {
                    callBridge('onAuthResult', JSON.stringify({
                      submissionId: subId,
                      phase: 'exception',
                      status: 0,
                      retryAfter: '',
                      body: 'AbortController is unavailable'
                    }));
                    return;
                  }
                  currentLoginSubmissionId = subId;
                  currentAbortController = new AbortController();
                  var signal = currentAbortController.signal;
                  var identifier = $uJson;
                  var password = $pJson;
                  var emailLoginToken = $emailLoginTokenJson;
                  var secondFactor = arguments.length > 2 ? secondFactorOverride : $sfJson;
                  var secondFactorMethod = arguments.length > 3 ? secondFactorMethodOverride : $sfMethodJson;

                  function isCloudflareChallenge(response, text) {
                    var mitigated = (response.headers.get('cf-mitigated') || '').toLowerCase();
                    var body = (text || '').toLowerCase();
                    return (response.status === 403 || response.status === 429) && (
                      mitigated === 'challenge' ||
                      body.indexOf('just a moment') !== -1 ||
                      body.indexOf('challenge-platform') !== -1 ||
                      body.indexOf('cf-chl-') !== -1 ||
                      body.indexOf('cf-mitigated') !== -1
                    );
                  }

                  // 把 CF 的权威判定头原样带回宿主。403 到底是 CF 拦的还是 Discourse 自己
                  // 返的，只看状态码分不出来，cf-ray 还能让站方按请求定位。
                  function reportResponse(label, response) {
                    try {
                      var names = [];
                      var raw = document.cookie || '';
                      raw.split(';').forEach(function (part) {
                        var i = part.indexOf('=');
                        if (i > 0) names.push(part.substring(0, i).trim());
                      });
                      callBridge('onDiagnostic',
                        label + ' status=' + response.status +
                        ' cf-mitigated=' + (response.headers.get('cf-mitigated') || '-') +
                        ' cf-ray=' + (response.headers.get('cf-ray') || '-') +
                        ' 页面可见Cookie=[' + names.join(',') + ']');
                    } catch (e) {}
                  }

                  try {
                    callBridge('onDiagnostic',
                      'fetch 前上下文 href=' + window.location.href +
                      ' origin=' + window.location.origin +
                      ' hasToken=' + (hcaptchaToken ? 'yes' : 'no'));
                  } catch (e) {}

                  var stageStartedAt = Date.now();
                  function reportStage(stage, status) {
                    var now = Date.now();
                    callBridge('onDiagnostic', '登录阶段 ' + stage + ' HTTP=' + status + ' 耗时=' + (now - stageStartedAt) + 'ms');
                    stageStartedAt = now;
                  }

                  try {
                    // 1. 获取 CSRF Token (与内核会话一致)
                    var csrfResult = await fetchCsrf(signal);
                    var c = csrfResult.response;
                    var cBody = csrfResult.text;
                    reportStage('csrf', c.status);
                    if (c.status !== 200) {
                      reportResponse('csrf 失败', c);
                      var isCf = isCloudflareChallenge(c, cBody);
                      callBridge('onAuthResult', JSON.stringify({
                        submissionId: subId,
                        phase: isCf ? 'cf_needed' : 'csrf',
                        status: c.status,
                        retryAfter: c.headers.get('retry-after') || '',
                        body: cBody,
                        hcaptchaToken: isCf ? hcaptchaToken : null
                      }));
                      return;
                    }
                    var csrf = JSON.parse(cBody).csrf;

                    // 2. 首次登录兑换 hCaptcha token；2FA 重试沿用 h_captcha_temp_id。
                    if (hcaptchaToken) {
                      var endpoints = ['/captcha/hcaptcha/create.json', '/hcaptcha/create.json'];
                      var hOk = false;
                      var hLast = null;
                      for (var i = 0; i < endpoints.length; i++) {
                        var ep = endpoints[i];
                        try {
                          var h = await fetch(ep, {
                            method: 'POST',
                            credentials: 'include',
                            headers: {
                              'Content-Type': 'application/x-www-form-urlencoded',
                              'X-CSRF-Token': csrf,
                              'X-Requested-With': 'XMLHttpRequest'
                            },
                            body: 'token=' + encodeURIComponent(hcaptchaToken),
                            signal: signal
                          });
                          var hText = await h.text();
                          reportStage('hcaptcha', h.status);
                          if (isCloudflareChallenge(h, hText)) {
                            callBridge('onAuthResult', JSON.stringify({
                              submissionId: subId,
                              phase: 'cf_needed',
                              status: h.status,
                              retryAfter: h.headers.get('retry-after') || '',
                              body: hText,
                              hcaptchaToken: hcaptchaToken,
                              captchaAccepted: false
                            }));
                            return;
                          }
                          hLast = { endpoint: ep, status: h.status, retryAfter: h.headers.get('retry-after') || '', body: hText };
                          if (h.status === 200) { hOk = true; break; }
                          if (h.status !== 404) break;
                        } catch (e) {
                          if (e && e.name === 'AbortError') {
                            reportLoginAbort(subId);
                            return;
                          }
                          hLast = { endpoint: ep, status: 0, retryAfter: '', body: String(e) };
                        }
                      }
                      if (!hOk) {
                        callBridge('onAuthResult', JSON.stringify({
                          submissionId: subId,
                          phase: 'hcaptcha',
                          status: hLast ? hLast.status : 0,
                          retryAfter: hLast ? hLast.retryAfter : '',
                          body: JSON.stringify(hLast)
                        }));
                        return;
                      }
                    }

                    // 3. 在同一浏览器会话中提交账号密码或邮件令牌。
                    var form = 'login=' + encodeURIComponent(identifier) + '&password=' + encodeURIComponent(password);
                    if (secondFactor) {
                      form += '&second_factor_token=' + encodeURIComponent(secondFactor) + '&second_factor_method=' + encodeURIComponent(secondFactorMethod);
                    }
                    var loginPath = '/session.json';
                    var loginContentType = 'application/x-www-form-urlencoded';
                    if (emailLoginToken) {
                      loginPath = '/session/email-login/' + encodeURIComponent(emailLoginToken);
                      loginContentType = 'application/json; charset=utf-8';
                      var tokenPayload = {};
                      if (secondFactor) {
                        tokenPayload.second_factor_token = secondFactor;
                        tokenPayload.second_factor_method = Number(secondFactorMethod);
                      }
                      form = JSON.stringify(tokenPayload);
                    }
                    var s = await fetch(loginPath, {
                      method: 'POST',
                      credentials: 'include',
                      headers: {
                        'Content-Type': loginContentType,
                        'X-CSRF-Token': csrf,
                        'X-Requested-With': 'XMLHttpRequest',
                        'Accept': 'application/json'
                      },
                      body: form,
                      signal: signal
                    });
                    var sText = await s.text();
                    reportStage('session', s.status);
                    if (s.status !== 200) reportResponse('session 非 200', s);
                    if (isCloudflareChallenge(s, sText)) {
                      callBridge('onAuthResult', JSON.stringify({
                        submissionId: subId,
                        phase: 'cf_needed',
                        status: s.status,
                        retryAfter: s.headers.get('retry-after') || '',
                        body: sText,
                        captchaAccepted: !!hcaptchaToken
                      }));
                      return;
                    }
                    callBridge('onAuthResult', JSON.stringify({
                      submissionId: subId,
                      phase: 'session',
                      status: s.status,
                      retryAfter: s.headers.get('retry-after') || '',
                      body: sText
                    }));
                  } catch (e) {
                    if (e && e.name === 'AbortError') {
                      reportLoginAbort(subId);
                      return;
                    }
                    callBridge('onAuthResult', JSON.stringify({
                      submissionId: subId,
                      phase: 'exception',
                      status: 0,
                      retryAfter: '',
                      body: String(e)
                    }));
                  } finally {
                    if (currentLoginSubmissionId === subId) {
                      currentLoginSubmissionId = null;
                      currentAbortController = null;
                    }
                  }
                }
                /**
                 * 发信模式：与 runLogin 共用同一套 CSRF / hCaptcha 兑换 / CF 挑战时序，
                 * 只把最后一步换成 POST /u/email-login.json。
                 * 站点的邮件接口在触发人机验证时返回 403 invalid_access ——
                 * 换到 h_captcha_temp_id 后再提交才会被放行。
                 */
                async function runEmailSend(subId, hcaptchaToken) {
                  if (typeof AbortController === 'undefined') {
                    callBridge('onAuthResult', JSON.stringify({
                      submissionId: subId,
                      phase: 'exception',
                      status: 0,
                      retryAfter: '',
                      body: 'AbortController is unavailable'
                    }));
                    return;
                  }
                  currentLoginSubmissionId = subId;
                  currentAbortController = new AbortController();
                  var signal = currentAbortController.signal;
                  var email = $emailJson;

                  function isCloudflareChallenge(response, text) {
                    var mitigated = (response.headers.get('cf-mitigated') || '').toLowerCase();
                    var body = (text || '').toLowerCase();
                    return (response.status === 403 || response.status === 429) && (
                      mitigated === 'challenge' ||
                      body.indexOf('just a moment') !== -1 ||
                      body.indexOf('challenge-platform') !== -1 ||
                      body.indexOf('cf-chl-') !== -1 ||
                      body.indexOf('cf-mitigated') !== -1
                    );
                  }

                  try {
                    var c = await fetch('/session/csrf', {
                      method: 'GET',
                      headers: { 'X-Requested-With': 'XMLHttpRequest', 'Accept': 'application/json' },
                      credentials: 'include',
                      cache: 'no-store',
                      signal: signal
                    });
                    if (c.status !== 200) {
                      var cBody = await c.text();
                      var isCf = isCloudflareChallenge(c, cBody);
                      callBridge('onAuthResult', JSON.stringify({
                        submissionId: subId,
                        phase: isCf ? 'cf_needed' : 'csrf',
                        status: c.status,
                        retryAfter: c.headers.get('retry-after') || '',
                        body: cBody,
                        hcaptchaToken: isCf ? hcaptchaToken : null
                      }));
                      return;
                    }
                    var csrf = (await c.json()).csrf;

                    // 勾选后先换 h_captcha_temp_id（cookie 由内核自动带上）。
                    if (hcaptchaToken) {
                      var endpoints = ['/captcha/hcaptcha/create.json', '/hcaptcha/create.json'];
                      var hOk = false;
                      var hLast = null;
                      for (var i = 0; i < endpoints.length; i++) {
                        var ep = endpoints[i];
                        try {
                          var h = await fetch(ep, {
                            method: 'POST',
                            credentials: 'include',
                            headers: {
                              'Content-Type': 'application/x-www-form-urlencoded',
                              'X-CSRF-Token': csrf,
                              'X-Requested-With': 'XMLHttpRequest'
                            },
                            body: 'token=' + encodeURIComponent(hcaptchaToken),
                            signal: signal
                          });
                          var hText = await h.text();
                          if (isCloudflareChallenge(h, hText)) {
                            callBridge('onAuthResult', JSON.stringify({
                              submissionId: subId,
                              phase: 'cf_needed',
                              status: h.status,
                              retryAfter: h.headers.get('retry-after') || '',
                              body: hText,
                              hcaptchaToken: hcaptchaToken,
                              captchaAccepted: false
                            }));
                            return;
                          }
                          hLast = { endpoint: ep, status: h.status, retryAfter: h.headers.get('retry-after') || '', body: hText };
                          if (h.status === 200) { hOk = true; break; }
                          if (h.status !== 404) break;
                        } catch (e) {
                          if (e && e.name === 'AbortError') {
                            reportLoginAbort(subId);
                            return;
                          }
                          hLast = { endpoint: ep, status: 0, retryAfter: '', body: String(e) };
                        }
                      }
                      if (!hOk) {
                        callBridge('onAuthResult', JSON.stringify({
                          submissionId: subId,
                          phase: 'hcaptcha',
                          status: hLast ? hLast.status : 0,
                          retryAfter: hLast ? hLast.retryAfter : '',
                          body: JSON.stringify(hLast)
                        }));
                        return;
                      }
                    }

                    // 最后一个参数不传时站点默认发"登录链接"邮件。
                    var r = await fetch('/u/email-login.json', {
                      method: 'POST',
                      credentials: 'include',
                      headers: {
                        'Content-Type': 'application/json',
                        'X-CSRF-Token': csrf,
                        'X-Requested-With': 'XMLHttpRequest',
                        'Accept': 'application/json'
                      },
                      body: JSON.stringify({ login: email }),
                      signal: signal
                    });
                    var rText = await r.text();
                    if (isCloudflareChallenge(r, rText)) {
                      callBridge('onAuthResult', JSON.stringify({
                        submissionId: subId,
                        phase: 'cf_needed',
                        status: r.status,
                        retryAfter: r.headers.get('retry-after') || '',
                        body: rText,
                        hcaptchaToken: hcaptchaToken,
                        captchaAccepted: false
                      }));
                      return;
                    }
                    if (r.status === 403) {
                      callBridge('onAuthResult', JSON.stringify({
                        submissionId: subId,
                        phase: 'hcaptcha',
                        status: r.status,
                        retryAfter: r.headers.get('retry-after') || '',
                        body: rText
                      }));
                      return;
                    }
                    if (r.status !== 200) {
                      callBridge('onAuthResult', JSON.stringify({
                        submissionId: subId,
                        phase: 'exception',
                        status: r.status,
                        retryAfter: r.headers.get('retry-after') || '',
                        body: rText
                      }));
                      return;
                    }
                    callBridge('onAuthResult', JSON.stringify({
                      submissionId: subId,
                      phase: 'email_sent',
                      status: r.status,
                      retryAfter: r.headers.get('retry-after') || '',
                      body: rText
                    }));
                  } catch (e) {
                    if (e && e.name === 'AbortError') {
                      reportLoginAbort(subId);
                      return;
                    }
                    callBridge('onAuthResult', JSON.stringify({
                      submissionId: subId,
                      phase: 'exception',
                      status: 0,
                      retryAfter: '',
                      body: String(e)
                    }));
                  } finally {
                    if (currentLoginSubmissionId === subId) {
                      currentLoginSubmissionId = null;
                      currentAbortController = null;
                    }
                  }
                }
                window.__linuxdoRunLogin = ${if (emailMode) "runEmailSend" else "runLogin"};
                window.__linuxdoShowSubmitting = showSubmitting;
              </script>
              <script src="https://js.hcaptcha.com/1/api.js" async defer></script>
            </body>
            </html>
        """.trimIndent()

        // 调用时 WebView 已长期挂在 AppShell 中且处于主线程。直接导航能避开弹窗
        // 切换期间 View.post 回调被旧父容器丢弃的问题。
        pendingAuthHtml = html
        pendingEmailLink = null
        currentAuthView()?.let { loadAuthHtml(it, html) }
    }

    /**
     * 邮件链接兑换：对齐 Fluxdo 的 WebViewLoginPage —— 不再在原生端额外套一层 hCaptcha，
     * 而是直接让认证浏览器打开官方链接，由站点页面自行完成确认、CF/人机或 2FA 并种下 `_t`。
     */
    fun loadEmailLinkLogin(
        url: String,
        isDark: Boolean = false,
        onResult: (success: Boolean, errorMsg: String?, need2FA: Boolean) -> Unit,
    ) {
        if (TopicRepository.isRateLimitCoolingDown()) {
            val remainingSec = (TopicRepository.rateLimitRemainingMs() / 1000L).coerceAtLeast(1L)
            onResult(false, "操作过于频繁，请等待 ${remainingSec} 秒后再试", false)
            return
        }
        emailLinkPollJob?.cancel()
        emailLinkPollJob = null
        emailLinkAttemptId += 1L
        val attemptId = emailLinkAttemptId
        onAuthCallback = onResult
        cachedEmailSend = null
        cachedEmailLoginToken = null
        isDarkCached = isDark
        isInCfMode = false
        pendingAuthHtml = null
        authHtmlInjected = false
        pendingEmailLink = url
        emailLinkCompleting = true
        emailLinkInitialTokenHash = SessionStore.authTokenHash(store.storedCookies()[Config.SESSION_COOKIE])
        diagnostics.log("在认证浏览器中直接打开官方邮件登录链接")
        authWebView?.let { view ->
            view.alpha = 1f
            view.loadUrl(url)
            startEmailLinkCookiePolling(view, attemptId)
        }
        authGeckoView?.let { view ->
            authGeckoCookiesPrepared = false
            view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            view.session?.loadUri("${Config.BASE_URL}$AUTH_BOOTSTRAP_PATH")
        }
    }

    private fun isCurrentEmailLinkAttempt(view: View, attemptId: Long): Boolean =
        emailLinkCompleting && pendingEmailLink != null && emailLinkAttemptId == attemptId &&
            currentAuthView() === view && !isInCfMode

    private suspend fun hasFreshEmailLinkSessionCookie(view: View): Boolean {
        val now = System.currentTimeMillis()
        if (view is GeckoView) {
            val snapshot = geckoBridges[view]?.readCookies() ?: return false
            for (index in 0 until snapshot.length()) {
                val cookie = snapshot.optJSONObject(index) ?: continue
                val domain = cookie.optString("domain").removePrefix(".")
                if (domain != Config.HOST) continue
                if (cookie.optString("name") != Config.SESSION_COOKIE) continue
                val value = cookie.optString("value")
                if (value.isBlank()) continue
                if (cookie.has("expirationDate") && cookie.optDouble("expirationDate", 0.0) * 1000.0 <= now) {
                    continue
                }
                if (emailLinkInitialTokenHash.isBlank() || SessionStore.authTokenHash(value) != emailLinkInitialTokenHash) {
                    return true
                }
            }
            return false
        }
        val token = SessionStore.parseCookieHeader(
            CookieManager.getInstance().getCookie(Config.BASE_URL).orEmpty(),
        )[Config.SESSION_COOKIE].orEmpty()
        return token.isNotBlank() &&
            (emailLinkInitialTokenHash.isBlank() || SessionStore.authTokenHash(token) != emailLinkInitialTokenHash)
    }

    /**
     * 轻量轮询认证浏览器内的 `_t` Cookie（仅内存查询、不写盘、不设误杀超时）：
     * 用户在 L 站官方确认页点击登录（含可选 2FA / CF）后一旦种下新 `_t`，立即权威同步并收起弹窗。
     */
    private fun startEmailLinkCookiePolling(view: View, attemptId: Long) {
        emailLinkPollJob?.cancel()
        emailLinkPollJob = scope.launch(Dispatchers.Main) {
            while (isCurrentEmailLinkAttempt(view, attemptId)) {
                delay(EMAIL_LINK_RECHECK_INTERVAL_MS)
                if (!isCurrentEmailLinkAttempt(view, attemptId)) break
                val hasNewToken = try {
                    hasFreshEmailLinkSessionCookie(view)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (!hasNewToken) continue

                try {
                    syncBrowserCookies(
                        view = view,
                        authoritativeAuth = true,
                        authorityStillValid = { isCurrentEmailLinkAttempt(view, attemptId) },
                    )
                    if (!isCurrentEmailLinkAttempt(view, attemptId)) break
                    val syncedToken = store.storedCookies()[Config.SESSION_COOKIE].orEmpty()
                    val syncedFresh = syncedToken.isNotBlank() &&
                        (emailLinkInitialTokenHash.isBlank() ||
                            SessionStore.authTokenHash(syncedToken) != emailLinkInitialTokenHash)
                    if (syncedFresh) {
                        emailLinkCompleting = false
                        pendingEmailLink = null
                        emailLinkInitialTokenHash = ""
                        diagnostics.log("邮件链接已在认证浏览器内完成登录，会话 Cookie 已权威同步")
                        val cb = onAuthCallback
                        onAuthCallback = null
                        cb?.invoke(true, null, false)
                        break
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    diagnostics.log("邮件链接 Cookie 同步重试中: ${error.javaClass.simpleName}")
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(false)
            userAgentString = store.userAgentOrNull() ?: userAgent
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
    }

    /**
     * 先对站点做一次真实导航,再把内联登录页 document.write 进这个第一方文档。
     *
     * 不能直接 loadDataWithBaseURL:那样文档从未真正访问过站点,它发出的 fetch 在
     * Cloudflare 眼里与真实页面不是同一个主体(Sec-Fetch-Site / Origin / Referer 都不同,
     * opaque 上下文下 Origin 可能是 null),于是出现过"真实导航 /challenge 被直接放行、
     * 同一个 CookieManager 下的 fetch 却 403"的分裂。先导航再注入之后,
     * 登录用的三个 fetch 与签发 cf_clearance 的那次导航共享同一个第一方上下文。
     *
     * 附带收益:这次导航本身要过 Cloudflare。需要出盾时盾就落在登录窗口里,
     * 用户先过盾再见九宫格 —— 与 Fluxdo 先 CF 后 hCaptcha 的主路径同形,
     * 且不必改动登录入口。
     */
    private fun loadAuthHtml(view: View, html: String) {
        pendingAuthHtml = html
        authHtmlInjected = false
        diagnostics.log("认证浏览器正在对 $AUTH_BOOTSTRAP_PATH 做第一方导航，随后加载原有 hCaptcha 页面")
        if (view is WebView) {
            view.setBackgroundColor(Color.TRANSPARENT)
            view.loadUrl("${Config.BASE_URL}$AUTH_BOOTSTRAP_PATH")
        } else if (view is GeckoView && geckoBridges.containsKey(view)) {
            view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA // 导航前先透明，避免 /robots.txt 文本闪现
            view.session?.loadUri("${Config.BASE_URL}$AUTH_BOOTSTRAP_PATH")
        }
    }

    /** 退回旧的 data URL 方式。bootstrap 导航失败时宁可降级,也不能让登录整体不可用。 */
    private fun loadAuthHtmlInline(view: View, reason: String) {
        val html = pendingAuthHtml ?: return
        if (authHtmlInjected) return
        if (view !is WebView) {
            diagnostics.log("Gecko 认证同源上下文不可用: $reason")
            onAuthCallback?.invoke(false, "认证页面加载失败，请重试", false)
            return
        }
        authHtmlInjected = true
        diagnostics.log("bootstrap 导航不可用($reason),回退到 data URL 方式加载内联登录页")
        view.setBackgroundColor(Color.TRANSPARENT)
        view.loadDataWithBaseURL(Config.BASE_URL, html, "text/html", "utf-8", "${Config.BASE_URL}/login")
    }

    /**
     * bootstrap 导航完成后决定是否注入内联登录页。
     *
     * 探测结果同时写进诊断日志:origin 能直接证实/证伪"opaque 上下文"的猜测,
     * document.cookie 与宿主侧 CookieManager 的对照能区分"根本没有 clearance"
     * 和"有 clearance 但页面上下文带不上"这两种完全不同的根因。
     */
    private fun maybeInjectAuthHtml(view: View, url: String?) {
        val html = pendingAuthHtml ?: return
        if (authHtmlInjected) return
        val target = Uri.parse(url.orEmpty())
        if (target.scheme != "https" || target.host != Config.HOST) return
        if (view is GeckoView && (!authGeckoCookiesPrepared || !geckoBridges.containsKey(view))) return

        evaluateBrowserScript(view, AUTH_CONTEXT_PROBE_JS) { raw ->
            if (currentAuthView() !== view || authHtmlInjected) return@evaluateBrowserScript
            val probe = runCatching { JSONObject(decodeJsValue(raw)) }.getOrNull()
            val origin = probe?.optString("origin").orEmpty()
            val cookie = probe?.optString("cookie").orEmpty()
            val isChallenge = probe?.optBoolean("challenge") == true
            val hostCookie = CookieManager.getInstance().getCookie(Config.BASE_URL).orEmpty()
            diagnostics.log(
                "登录上下文探测: origin=$origin challenge=$isChallenge " +
                    "宿主侧Cookie=[${cookieNamesOf(hostCookie)}] " +
                    "clearance=${clearanceFingerprint(currentCfClearance())} " +
                    // cf_clearance 与 _forum_session 都是 HttpOnly,JS 永远读不到它们,
                    // 这一项只用来确认脚本确实跑在站点上下文里,不能当作"带不上 Cookie"的判据。
                    "页面非HttpOnly可见=[${cookieNamesOf(cookie)}]",
            )

            when {
                // 盾就在这个窗口里,此刻注入会把挑战页冲掉。按兵不动,
                // 等 CF 自己放行后重新导航回 bootstrap 页,下一次 onPageFinished 再注入。
                isChallenge -> {
                    diagnostics.log("bootstrap 导航遇到 Cloudflare 挑战,等待用户在登录窗口内完成验证")
                    view.post { view.alpha = 1f }
                }
                origin == Config.BASE_URL -> {
                    authHtmlInjected = true
                    diagnostics.log("已取得站点第一方上下文,注入内联 hCaptcha 登录页")
                    refreshBrowserCookies(view) {}
                    evaluateBrowserScript(view,
                        "(function(){document.open();document.write(${JSONObject.quote(html)});document.close();})();",
                    ) {
                        view.post { view.alpha = 1f }
                        if (view is GeckoView && currentAuthView() === view) {
                            evaluateBrowserScript(view, """
                                (function () {
                                  if (!window.__ldb || typeof window.__ldb.onDiagnostic !== 'function' ||
                                      typeof window.__linuxdoRunLogin !== 'function') return false;
                                  window.__ldb.onDiagnostic('Gecko认证桥就绪');
                                  return true;
                                })();
                            """.trimIndent()) { result ->
                                if (currentAuthView() === view && decodeJsValue(result) != "true") {
                                    diagnostics.log("Gecko 认证页面脚本未就绪")
                                    onAuthCallback?.invoke(false, "认证页面初始化失败，请重试", false)
                                }
                            }
                        }
                    }
                }
                else -> {
                    view.post { view.alpha = 1f }
                    loadAuthHtmlInline(view, "origin=$origin")
                }
            }
        }
    }

    private fun cookieNamesOf(header: String): String =
        SessionStore.parseCookieHeader(header).keys.joinToString(",")

    /**
     * clearance 的值指纹。
     * 日志里需要能区分"同一枚旧凭据"和"CF 刚换发的新凭据",但不该把完整凭据写进文件。
     */
    private fun clearanceFingerprint(value: String?): String =
        if (value.isNullOrBlank()) "无" else "${value.take(8)}…(${value.length}字符)"

    private suspend fun synchronizeGeckoUserAgent(
        session: GeckoSession,
        source: String,
        stillCurrent: () -> Boolean,
    ): String = withContext(Dispatchers.Main) {
        if (!stillCurrent()) throw CancellationException("验证会话已切换")
        val browserUserAgent = withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<String?> { continuation ->
                session.userAgent.accept(
                    { value -> if (continuation.isActive) continuation.resume(value) },
                    { _ -> if (continuation.isActive) continuation.resume(null) },
                )
            }
        }?.takeIf { it.isNotBlank() } ?: error("无法读取验证浏览器标识")
        if (!stillCurrent()) throw CancellationException("验证会话已切换")
        val previousUserAgent = store.userAgentOrNull()
        if (previousUserAgent != browserUserAgent) {
            store.saveUserAgent(browserUserAgent)
            webViewInstance?.settings?.userAgentString = browserUserAgent
            authWebView?.settings?.userAgentString = browserUserAgent
        }
        if (session === mainGeckoSession) mainGeckoUserAgent = browserUserAgent
        diagnostics.log(
            "验证浏览器身份同步[$source]: AppUA=${NetDiagnostics.fingerprint(store.userAgentOrNull())} " +
                "GeckoUA=${NetDiagnostics.fingerprint(browserUserAgent)} 更新=${previousUserAgent != browserUserAgent}",
        )
        browserUserAgent
    }

    fun logVerifyClientIdentity(stage: String) {
        val appUserAgent = store.userAgentOrNull()
        val context = attachedActivityContext ?: appContext
        diagnostics.log(
            "验证身份对照[$stage]: AppUA=${NetDiagnostics.fingerprint(appUserAgent)} " +
                "GeckoUA=${NetDiagnostics.fingerprint(mainGeckoUserAgent)} " +
                "一致=${mainGeckoUserAgent?.let { it == appUserAgent } ?: "未读取"} " +
                "clearance=${store.currentCfClearanceFp()} " +
                GeckoManager.runtimeNetworkSummary(context),
        )
    }


    /**
     * 认证/登录视图：使用独立的可见 GeckoView (Firefox Necko+NSS，支持 DoH+ECH)，
     * 复用 master 的同源 bootstrap、内联 hCaptcha 和登录脚本。
     */
    fun attachAuth(activityContext: Context): View {
        check(Looper.myLooper() == Looper.getMainLooper()) { "只能在主线程访问" }
        attachedActivityContext = activityContext
        if (verifyPhase != VerifyPhase.RUNNING) {
            verifyProbeJob?.cancel()
            verifyProbeJob = null
        }
        authGeckoView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            return view
        }

        val geckoView = org.linuxdo.android.net.gecko.GeckoManager.createGeckoView(activityContext).apply {
            alpha = HIDDEN_ACTIVE_VIEW_ALPHA // 初始完全透明，避免在加载 /robots.txt bootstrap 期间闪烁纯文本源码
        }
        val geckoSession = org.linuxdo.android.net.gecko.GeckoManager.createChallengeSession(
            context = activityContext,
            onLocationChanged = { url ->
                diagnostics.log("Auth GeckoView 导航至: ${GeckoManager.diagnosticUrl(url)}")
                if (authGeckoView === geckoView && authGeckoCookiesPrepared && pendingEmailLink != null &&
                    !url.endsWith(AUTH_BOOTSTRAP_PATH)
                ) {
                    geckoView.post { geckoView.alpha = 1f }
                }
            },
            onPageFinished = { url ->
                diagnostics.log("Auth GeckoView 页面完成: ${GeckoManager.diagnosticUrl(url)}")
                if (authGeckoView === geckoView) {
                    maybeInjectAuthHtml(geckoView, url)
                    if (authGeckoCookiesPrepared && pendingEmailLink != null && !url.endsWith(AUTH_BOOTSTRAP_PATH)) {
                        geckoView.post { geckoView.alpha = 1f }
                        if (emailLinkPollJob?.isActive != true) {
                            startEmailLinkCookiePolling(geckoView, emailLinkAttemptId)
                        }
                    }
                }
            },
            onPageError = { _, _ -> geckoView.post { geckoView.alpha = 1f } },
        )
        geckoView.setSession(geckoSession)
        authGeckoView = geckoView
        authGeckoSession = geckoSession
        authGeckoCookiesPrepared = false
        authGeckoPreparing = false
        val stillCurrent = cookieSyncGuard(geckoView)
        authGeckoInitJob = scope.launch(Dispatchers.Main) {
            try {
                if (!stillCurrent()) return@launch
                synchronizeGeckoUserAgent(geckoSession, "密码登录", stillCurrent)
                Log.d("GeckoAuthBridge", "认证会话 User-Agent 已对齐")
                val bridge = GeckoAuthBridge.create(
                    activityContext,
                    geckoSession,
                    onReady = { url -> onAuthGeckoReady(geckoView, url) },
                    onCallback = { name, payload -> onGeckoAuthCallback(geckoView, name, payload) },
                )
                if (!stillCurrent()) {
                    bridge.close()
                    return@launch
                }
                geckoBridges[geckoView] = bridge
                diagnostics.log("Gecko 认证桥已初始化，开始同源 bootstrap → hCaptcha 登录链路")
                geckoSession.loadUri("${Config.BASE_URL}$AUTH_BOOTSTRAP_PATH")
            } catch (_: CancellationException) {
            } catch (error: Exception) {
                diagnostics.log("Gecko 认证桥初始化失败: ${error.message}")
                if (stillCurrent()) onAuthCallback?.invoke(false, "认证组件初始化失败，请重试", false)
            }
        }
        return geckoView
    }

    private fun onAuthGeckoReady(view: GeckoView, url: String) {
        if (authGeckoView !== view) return
        val bridge = geckoBridges[view] ?: return
        if (authGeckoCookiesPrepared) {
            maybeInjectAuthHtml(view, url)
            if (pendingEmailLink != null && !url.endsWith(AUTH_BOOTSTRAP_PATH)) {
                view.post { view.alpha = 1f }
                if (emailLinkPollJob?.isActive != true) {
                    startEmailLinkCookiePolling(view, emailLinkAttemptId)
                }
            }
            return
        }
        if (authGeckoPreparing) return
        authGeckoPreparing = true
        val stillCurrent = cookieSyncGuard(view)
        scope.launch(Dispatchers.Main) {
            try {
                if (!stillCurrent()) return@launch
                bridge.prepareAuthCookies(store.syncFromWebView())
                if (!stillCurrent()) return@launch
                authGeckoCookiesPrepared = true
                val link = pendingEmailLink
                if (link != null) {
                    view.post { view.alpha = 1f }
                    view.session?.loadUri(link)
                    startEmailLinkCookiePolling(view, emailLinkAttemptId)
                } else {
                    maybeInjectAuthHtml(view, url)
                }
            } catch (_: CancellationException) {
            } catch (error: Exception) {
                diagnostics.log("Gecko 认证会话准备失败: ${error.message}")
                if (stillCurrent()) onAuthCallback?.invoke(false, "认证会话准备失败，请重试", false)
            } finally {
                if (stillCurrent()) authGeckoPreparing = false
            }
        }
    }

    fun detachAuth(view: View) {
        if (authGeckoView !== view) return
        if (awaitingSecondFactorLogin) return
        authGeckoInitJob?.cancel()
        val submissionId = currentSubmissionId
        val completion = authSubmitCompletion
        if (submissionId != null && completion != null && !completion.isCompleted) {
            cancelledSubmissionId = submissionId
            abortActiveAuthSubmission(submissionId, view, completion)
            return
        }
        pendingAuthHtml = null
        authHtmlInjected = false
        destroyAuthBrowser(view)
    }

    fun loadUrlInAuthGecko(url: String) {
        authGeckoSession?.loadUri(url)
    }

    private fun createLoggingChromeClient(scope: String): WebChromeClient = object : WebChromeClient() {
        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            val msg = consoleMessage?.message().orEmpty()
            val source = consoleMessage?.sourceId().orEmpty()
            val line = consoleMessage?.lineNumber() ?: 0
            val level = consoleMessage?.messageLevel()
            
            // 过滤掉常见的非关键浏览器警告，避免日志刷屏
            if (shouldFilterConsoleMessage(msg, level)) {
                return true
            }
            
            diagnostics.log("$scope WebView Console [$level] ($source:$line): $msg")
            return true
        }
        
        private fun shouldFilterConsoleMessage(msg: String, level: ConsoleMessage.MessageLevel?): Boolean {
            // 仅过滤 WARNING 级别的已知噪音，保留 ERROR 以便排障
            if (level != ConsoleMessage.MessageLevel.WARNING) {
                return false
            }
            
            val lowerMsg = msg.lowercase()
            return when {
                // Permissions-Policy 未识别特性警告（浏览器兼容性问题，非应用错误）
                lowerMsg.contains("permissions-policy") && lowerMsg.contains("unrecognized feature") -> true
                // OTS 字体解析警告（第三方字体问题，不影响功能）
                lowerMsg.contains("ots parsing error") -> true
                // 字体压缩尺寸警告（性能优化提示，非功能错误）
                lowerMsg.contains("decompressed") && lowerMsg.contains("compressed size") -> true
                else -> false
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun webView(): WebView {
        check(Looper.myLooper() == Looper.getMainLooper()) { "WebView 只能在主线程访问" }
        webViewInstance?.let { return it }

        // 开启 Chrome 开发者工具远程调试支持（可通过电脑 chrome://inspect 深入审查页面与控制台）
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        val webView = WebViewSafety.createSafeWebView(
            attachedActivityContext ?: appContext,
            "BrowserSession",
            wrapMutable = true,
        ) ?: WebView(MutableContextWrapper(appContext))
        configureWebView(webView)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                hasMainFrameError = false
                val currentUrl = url.orEmpty()
                if (view != null && isChallengePathUrl(currentUrl)) {
                    installOriginFallbackMask(view)
                }
                Log.d(TAG, "onPageStarted: $url")
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                val currentUrl = url.orEmpty()
                if (view != null && isChallengePathUrl(currentUrl)) {
                    installOriginFallbackMask(view)
                    if (challengeOriginReached) view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                finishedCount++
                CookieManager.getInstance().flush()
                val currentUrl = url.orEmpty()
                if (view != null && isChallengePathUrl(currentUrl)) {
                    installOriginFallbackMask(view)
                }
                Log.d(TAG, "onPageFinished: $url")
            }

            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: android.net.http.SslError?,
            ) {
                // 安全规范：正式构建必须严格校验 SSL 证书，杜绝放行所有 SSL 错误带来的中间人攻击安全隐患。
                val errUrl = error?.url.orEmpty()
                val primaryErr = error?.primaryError ?: -1
                diagnostics.log("WebView SSL 错误 [$primaryErr]: $errUrl")
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "SSL 错误已忽略(DEBUG): $primaryErr")
                    handler?.proceed()
                } else {
                    hasMainFrameError = true
                    handler?.cancel()
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                val url = request?.url?.toString().orEmpty()
                val status = errorResponse?.statusCode ?: 0
                val reason = errorResponse?.reasonPhrase.orEmpty()
                // Cloudflare PAT (Private Access Token) 硬件探测在移动端 WebView 必然返回 401，由 Turnstile 自动降级，忽略不报障
                if (url.contains("/pat/") && status == 401) {
                    return
                }
                diagnostics.log("WebView HTTP 错误 [$status $reason]: $url" + cfMitigatedSuffix(errorResponse))
                if (request?.isForMainFrame == true) {
                    if (status == 404 && isBareChallengeUrl(url) && !isCfMitigatedChallenge(errorResponse)) {
                        // 对齐 Fluxdo：/challenge 是站点专用的 CF 验证入口，回源 404 本身就是已通过 CF 的完成信号，
                        // 绝不能当成主框架错误，且立即隐藏 WebView 避免露出 Discourse 404 页面。
                        challengeOriginReached = true
                        if (view != null) installOriginFallbackMask(view)
                        diagnostics.log("WebView 主框架 /challenge 返回源站 404，判定已通过 Cloudflare")
                        return
                    }
                    if (status !in listOf(403, 503)) {
                        hasMainFrameError = true
                    }
                }
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    hasMainFrameError = true
                }
                val url = request?.url?.toString().orEmpty()
                val code = error?.errorCode ?: 0
                val desc = error?.description?.toString().orEmpty()
                diagnostics.log("WebView 资源错误 [$code: $desc]: $url")
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                diagnostics.log("后台 WebView 渲染进程退出(didCrash=${detail?.didCrash()})，已释放实例等待按需重建")
                if (webViewInstance === view) {
                    webViewInstance = null
                }
                hasMainFrameError = true
                if (view != null && WebViewSafety.tryClaimRelease(view)) {
                    val mainHandler = android.os.Handler(Looper.getMainLooper())
                    runCatching {
                        view.stopLoading()
                        view.onPause()
                        view.removeJavascriptInterface(BRIDGE_NAME)
                    }
                    mainHandler.post {
                        runCatching {
                            (view.parent as? ViewGroup)?.removeView(view)
                            view.removeAllViews()
                            view.destroy()
                        }
                    }
                }
                return true
            }
        }
        webView.webChromeClient = createLoggingChromeClient("登录")
        webView.addJavascriptInterface(Bridge(), BRIDGE_NAME)
        webViewInstance = webView
        return webView
    }

    /**
     * 全屏验证页挂载 GeckoView（DoH+ECH 免梯直连）。只准备视图、会话和脚本桥，不加载任何页面：
     * 验证页只在 [beginInteractiveVerification] 时打开，开机就后台跑 /challenge 会拿 Gecko 签发的凭据覆盖 OkHttp 正在用的那枚。
     */
    fun attach(activityContext: Context): View {
        check(Looper.myLooper() == Looper.getMainLooper()) { "只能在主线程访问" }
        attachedActivityContext = activityContext

        mainGeckoView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            return view
        }

        val geckoView = org.linuxdo.android.net.gecko.GeckoManager.createGeckoView(
            activityContext,
            onUserTouchDown = {
                if (verifyPhase == VerifyPhase.RUNNING && (verifyLoadChallengeShownAt != 0L || verificationSawChallenge)) {
                    verifyTouchedSinceChallenge = true
                    verifyLastTouchAt = SystemClock.elapsedRealtime()
                    if (!verifyTouchedInSession) {
                        verifyTouchedInSession = true
                        diagnostics.log("验证页收到用户点击操作")
                    }
                    if (preclearanceState == PreclearanceState.PENDING || preclearanceState == PreclearanceState.RENDERED) {
                        preclearanceState = PreclearanceState.STOPPED
                        mainGeckoView?.let { geckoBridges[it] }?.let { bridge ->
                            scope.launch(Dispatchers.Main) { runCatching { bridge.stopPreclearanceAssist() } }
                        }
                    }
                }
            },
        )
        val geckoSession = createMainGeckoSession(activityContext, geckoView)
        geckoView.setSession(geckoSession)
        mainGeckoView = geckoView
        mainGeckoSession = geckoSession
        mainGeckoInitJob = bindMainGeckoBridge(activityContext, geckoView, geckoSession, autoStartVerifyOnFinish = true)
        return geckoView
    }

    private fun createMainGeckoSession(
        context: Context,
        geckoView: GeckoView,
    ): org.mozilla.geckoview.GeckoSession {
        var createdSession: org.mozilla.geckoview.GeckoSession? = null
        val session = org.linuxdo.android.net.gecko.GeckoManager.createChallengeSession(
            context = context,
            onLocationChanged = { url -> onVerifyGeckoLocation(geckoView, url) },
            onPageStarted = { _ -> onVerifyGeckoPageStarted(geckoView) },
            onTitleChanged = { title -> onVerifyGeckoTitle(geckoView, title) },
            onPageFinished = { url -> onVerifyGeckoPageFinished(geckoView, url) },
            onPageError = { url, error -> onVerifyGeckoLoadError(geckoView, url, error) },
            onPageStoppedUnsuccessfully = { url ->
                if (mainGeckoView === geckoView && verifyPhase != VerifyPhase.RUNNING && silentMainActive &&
                    runCatching { Uri.parse(url).host }.getOrNull() == Config.HOST
                ) {
                    silentMainUnsuccessfulStopAt = SystemClock.elapsedRealtime()
                }
            },
            onDiagnostic = { message ->
                if (mainGeckoView === geckoView) {
                    when {
                        verifyPhase == VerifyPhase.RUNNING -> diagnostics.log("验证页 Gecko $message")
                        silentMainActive && (
                            message.startsWith("开始加载") ||
                                message.startsWith("加载结束") ||
                                message.startsWith("页面标题")
                            ) -> diagnostics.log("离屏验证 Gecko $message")
                    }
                }
            },
            onContentProcessGone = { isCrash ->
                createdSession?.let { onMainGeckoContentProcessGone(geckoView, it, isCrash) }
            },
        )
        createdSession = session
        return session
    }

    private fun bindMainGeckoBridge(
        context: Context,
        geckoView: GeckoView,
        geckoSession: org.mozilla.geckoview.GeckoSession,
        autoStartVerifyOnFinish: Boolean,
    ): Job {
        mainGeckoBridgeAutoStartVerify = autoStartVerifyOnFinish
        return scope.launch(Dispatchers.Main) {
            try {
                val bridge = GeckoAuthBridge.create(
                    context,
                    geckoSession,
                    onReady = { onVerifyGeckoReady(geckoView) },
                    onCallback = { name, payload -> onGeckoAuthCallback(geckoView, name, payload) },
                )
                if (mainGeckoView !== geckoView || mainGeckoSession !== geckoSession) {
                    bridge.close()
                    return@launch
                }
                geckoBridges[geckoView] = bridge
            } catch (_: CancellationException) {
                return@launch
            } catch (error: Exception) {
                // 桥只用于读 Cookie 和探测页面标记，失败时退回读 cookies.sqlite，验证仍可进行
                diagnostics.log("验证页脚本桥初始化失败，退回数据库读取凭据: ${error.message}")
            }
            if (autoStartVerifyOnFinish &&
                mainGeckoView === geckoView &&
                mainGeckoSession === geckoSession &&
                verifyPhase == VerifyPhase.RUNNING
            ) {
                startVerifyLoad(geckoView)
            }
        }
    }

    private fun onMainGeckoContentProcessGone(
        view: GeckoView,
        session: org.mozilla.geckoview.GeckoSession,
        isCrash: Boolean,
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch(Dispatchers.Main) { onMainGeckoContentProcessGone(view, session, isCrash) }
            return
        }
        if (mainGeckoView !== view || mainGeckoSession !== session) return
        diagnostics.log("[诊断] 验证 Gecko 内容进程退出(crash=$isCrash, verifyPhase=$verifyPhase, silent=$silentMainActive)，待按需重建")
        geckoBridges.remove(view)?.close()
        if (promotableChallengeActive) {
            clearPromotableChallenge(unloadSession = false)
        }
        if (silentMainActive) {
            silentMainLoadFailed = true
        }
        if (verifyPhase == VerifyPhase.RUNNING) {
            if (!verifyProcessCrashRetried) {
                verifyProcessCrashRetried = true
                diagnostics.log("验证页 Gecko 内容进程退出，正在自动重建会话并重新加载")
                startVerifyLoad(view)
            } else {
                verifyLoadFailed = true
                verifyStallReason = "验证组件进程被系统回收，请点击重试"
                activeChallengeDetectedAt = 0L
                verificationNeedsInteraction = false
                view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            }
        }
    }

    /**
     * 确保验证主视图挂载的是存活且已打开的 [GeckoSession]；
     * 若后台子进程曾被系统回收导致原 Session 自动关闭，则就地重建 Session 与脚本桥，避免 getUserAgent/loadUri 挂死。
     */
    private suspend fun ensureMainGeckoSessionAlive(
        view: GeckoView,
        context: Context,
    ): org.mozilla.geckoview.GeckoSession? = withContext(Dispatchers.Main) {
        if (mainGeckoView !== view) return@withContext null
        val existing = view.session
        if (existing != null && existing === mainGeckoSession && existing.isOpen()) {
            existing.setActive(true)
            if (geckoBridges[view] == null && mainGeckoInitJob?.isActive != true) {
                mainGeckoInitJob = bindMainGeckoBridge(context, view, existing, autoStartVerifyOnFinish = false)
            }
            if (mainGeckoInitJob?.isActive == true) {
                withTimeoutOrNull(2_500L) { mainGeckoInitJob?.join() }
            }
            if (mainGeckoView === view && mainGeckoSession === existing && existing.isOpen()) {
                return@withContext existing
            }
        }
        if (mainGeckoView !== view) return@withContext null
        val currentSession = view.session
        diagnostics.log("[诊断] 检测到验证 GeckoSession 已关闭(isOpen=${currentSession?.isOpen() == true})，自动重建会话与脚本桥")
        mainGeckoInitJob?.cancel()
        geckoBridges.remove(view)?.close()
        runCatching { currentSession?.close() }
        val freshSession = createMainGeckoSession(context, view)
        view.setSession(freshSession)
        freshSession.setActive(true)
        mainGeckoSession = freshSession
        val initJob = bindMainGeckoBridge(context, view, freshSession, autoStartVerifyOnFinish = false)
        mainGeckoInitJob = initJob
        withTimeoutOrNull(2_500L) { initJob.join() }
        if (mainGeckoView === view && mainGeckoSession === freshSession && freshSession.isOpen()) {
            freshSession
        } else {
            null
        }
    }

    /**
     * 当应用未持有有效 cf_clearance 且未处于交互验证/登录弹窗时，
     * 优先利用已挂载的 [mainGeckoView]，若未挂载则复用无头 [ensureCfClearance] 静默访问 /challenge 获取 cf_clearance。
     * 若当前已有有效 cf_clearance 则直接跳过，绝不覆盖正在使用的凭据。
     */
    fun prewarmCfClearanceIfNeeded(reason: String = "后台凭据预热") {
        if (!AUTOMATIC_CHALLENGE_PREWARM_ENABLED) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch(Dispatchers.Main) { prewarmCfClearanceIfNeeded(reason) }
            return
        }
        if (verifyPhase == VerifyPhase.RUNNING || silentMainActive || promotableChallengeActive ||
            verifyProbeJob?.isActive == true || prewarmJob?.isActive == true) return
        if (authGeckoView != null || isInCfMode || awaitingSecondFactorLogin) return
        val generation = store.sessionGeneration
        val now = SystemClock.elapsedRealtime()
        val clearance = currentHealthyCfClearance()
        if (clearance != null && !store.isClearanceChallenged(clearance)) {
            automaticPrewarmBackoff.recordResult(generation, generation, now, succeeded = true)
            return
        }
        if (store.sessionChanging || org.linuxdo.android.data.TopicRepository.isMainSiteGateBusy()) return
        recentInteractiveChallengeElapsedMs()?.let { elapsed ->
            diagnostics.logThrottled(
                "automatic-cf-prewarm-interactive",
                "后台过盾 ${elapsed / 1_000L}s 前已确认需要手动点选，跳过后台预热 ($reason)",
            )
            return
        }
        val remaining = automaticPrewarmBackoff.remainingMs(generation, now)
        if (remaining > 0L) {
            diagnostics.logThrottled("automatic-cf-prewarm-backoff", "自动凭据预热退避中，还剩 ${remaining / 1_000L}s ($reason)")
            return
        }
        val view = mainGeckoView
        if (view != null) {
            if (mainGeckoInitJob?.isActive == true) return
            startSilentPrewarmLoad(view, reason)
        } else {
            if (solveMutex.isLocked) return
            prewarmJob = scope.launch {
                try {
                    finishAutomaticPrewarm(generation, ensureCfClearance(reason), reason)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    diagnostics.log("自动凭据预热准备失败: ${error.javaClass.simpleName}")
                    finishAutomaticPrewarm(generation, succeeded = false, reason = reason)
                }
            }
        }
    }

    /** 最近 5 分钟内且网络代次未变时，若后台无头过盾已确认需要人工点选，返回距今毫秒数；否则返回 null。 */
    private fun recentInteractiveChallengeElapsedMs(): Long? {
        val seenAt = interactiveChallengeSeenAt
        if (seenAt <= 0L) return null
        val elapsed = SystemClock.elapsedRealtime() - seenAt
        if (elapsed >= INTERACTIVE_CHALLENGE_SKIP_MS) return null
        if (interactiveChallengeNetworkGeneration != (networkGenerationProvider?.invoke() ?: -1L)) return null
        return elapsed
    }

    private fun finishAutomaticPrewarm(generation: Long, succeeded: Boolean, reason: String) {
        if (store.sessionChanging || generation != store.sessionGeneration) return
        val clearance = currentCfClearance()
        val hasHealthyClearance = clearance != null && !store.isClearanceChallenged(clearance)
        val passed = hasHealthyClearance || (succeeded && challengeOriginReached)
        if (automaticPrewarmBackoff.recordResult(generation, store.sessionGeneration, SystemClock.elapsedRealtime(), passed) && !passed) {
            diagnostics.log("自动凭据预热未取得可用凭据，退避 2 分钟 ($reason)")
        }
    }

    private fun startSilentPrewarmLoad(view: GeckoView, reason: String) {
        verifyProbeJob?.cancel()
        verifyProbeJob = scope.launch(Dispatchers.Main) {
            val generation = store.sessionGeneration
            val recoveryId = store.beginClearanceRecovery()
            var attempted = false
            var wasCancelled = false
            var obtainedClearance = false
            try {
                val context = attachedActivityContext ?: appContext
                val session = ensureMainGeckoSessionAlive(view, context) ?: return@launch
                val stillCurrent = {
                    !store.sessionChanging && generation == store.sessionGeneration &&
                        mainGeckoView === view && mainGeckoSession === session &&
                        verifyPhase != VerifyPhase.RUNNING && authGeckoView == null &&
                        !isInCfMode && !awaitingSecondFactorLogin && currentHealthyCfClearance() == null
                }
                if (!stillCurrent()) return@launch
                attempted = true
                synchronizeGeckoUserAgent(session, "后台预热", stillCurrent)
                val geckoStale = withContext(Dispatchers.IO) {
                    GeckoManager.cfClearancesFromDb(context)
                }
                if (!stillCurrent()) return@launch
                val staleSet = (geckoStale + store.cfClearancesForVerification()).toMutableSet()
                if (
                    mainGeckoView !== view ||
                    verifyPhase == VerifyPhase.RUNNING ||
                    authGeckoView != null ||
                    isInCfMode ||
                    awaitingSecondFactorLogin ||
                    currentHealthyCfClearance() != null
                ) return@launch
                val clearedTargeted = org.linuxdo.android.net.gecko.GeckoManager.clearCfClearanceOnly(context, stripAuthCookies = true)
                if (!clearedTargeted) {
                    runCatching { geckoBridges[view]?.clearCfClearance() }
                    diagnostics.log("后台预热定点清理 Gecko 旧 cf_clearance 失败，按旧值基线判定 ($reason)")
                }
                if (
                    mainGeckoView !== view ||
                    verifyPhase == VerifyPhase.RUNNING ||
                    authGeckoView != null ||
                    isInCfMode ||
                    awaitingSecondFactorLogin ||
                    currentHealthyCfClearance() != null
                ) return@launch
                diagnostics.log(
                    "GeckoView 后台静默预热 cf_clearance 开始: $reason (排除旧凭据 ${staleSet.size} 枚, " +
                        "定点清旧cf_clearance=${if (clearedTargeted) "成功(保留信誉Cookie)" else "回退基线"}, " +
                        "${GeckoManager.runtimeNetworkSummary(context)})",
                )
                view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                session.setActive(true)
                view.session?.stop()
                view.session?.loadUri("${Config.BASE_URL}$CF_CHALLENGE_PATH")

                val deadline = SystemClock.elapsedRealtime() + Config.CHALLENGE_TIMEOUT_MS
                var lastAdopted: String? = null
                var stableFresh: String? = null
                var quietRounds = 0
                while (
                    SystemClock.elapsedRealtime() < deadline &&
                    verifyPhase != VerifyPhase.RUNNING &&
                    mainGeckoView === view &&
                    authGeckoView == null &&
                    !isInCfMode &&
                    !awaitingSecondFactorLogin
                ) {
                    delay(VERIFY_PROBE_INTERVAL_MS)
                    if (
                        verifyPhase == VerifyPhase.RUNNING ||
                        mainGeckoView !== view ||
                        authGeckoView != null ||
                        isInCfMode ||
                        awaitingSecondFactorLogin
                    ) return@launch
                    val freshEntry = readVerifyGeckoClearanceWithExpiry(view, staleSet)
                    var fresh = freshEntry?.first
                    if (!fresh.isNullOrBlank() && fresh != lastAdopted) {
                        adoptGeckoClearance(fresh, expiresAtMs = freshEntry?.second?.takeIf { it > 0L })
                        val active = currentCfClearance()
                        if (active == fresh) {
                            lastAdopted = fresh
                            obtainedClearance = true
                            lastClearedAtElapsed = SystemClock.elapsedRealtime()
                            diagnostics.log("GeckoView 后台静默预热取得新 cf_clearance ($reason): ${clearanceFingerprint(fresh)}")
                        } else {
                            staleSet.add(fresh)
                            diagnostics.logThrottled(
                                "prewarm-adopt-shadowed",
                                "后台预热候选凭据 ${clearanceFingerprint(fresh)} 未成为当前权威值(当前=${clearanceFingerprint(active)})",
                            )
                            fresh = null
                        }
                    }
                    val markers = probeGeckoMarkers(view)
                    if (markers?.get(MARKER_CHALLENGE) == true) {
                        quietRounds = 0
                        continue
                    }
                    val bridgeUnavailable = geckoBridges[view] == null && mainGeckoInitJob?.isActive != true
                    val markersKnown = markers != null || bridgeUnavailable
                    quietRounds = when {
                        fresh == null || (!markersKnown && fresh != stableFresh) -> 0
                        !markersKnown -> quietRounds
                        fresh == stableFresh -> quietRounds + 1
                        else -> 1
                    }
                    stableFresh = fresh
                    if (fresh != null && quietRounds >= CF_QUIET_ROUNDS_REQUIRED) {
                        return@launch
                    }
                }
            } catch (cancelled: CancellationException) {
                wasCancelled = true
                throw cancelled
            } catch (error: Exception) {
                diagnostics.log("Gecko 后台预热准备失败: ${error.javaClass.simpleName}")
            } finally {
                store.endClearanceRecovery(recoveryId)
                if (attempted && !wasCancelled && mainGeckoView === view && verifyPhase != VerifyPhase.RUNNING &&
                    authGeckoView == null && !isInCfMode && !awaitingSecondFactorLogin) {
                    finishAutomaticPrewarm(generation, obtainedClearance, reason)
                }
            }
        }
    }

    /** 从界面卸下时释放 Session。验证若仍在进行，重新挂载后由 [attach] 重新加载。 */
    fun detach() {
        mainGeckoInitJob?.cancel()
        mainGeckoInitJob = null
        verifyProbeJob?.cancel()
        verifyProbeJob = null
        verifyLoopReloadJob?.cancel()
        verifyLoopReloadJob = null
        verifyProxyRetryJob?.cancel()
        verifyProxyRetryJob = null
        promotableCleanupJob?.cancel()
        promotableCleanupJob = null
        silentMainActive = false
        resetSilentMainFlags()
        resetPreclearanceState()
        clearPromotableChallenge(unloadSession = false)
        _silentVerifyUiState.value = SilentVerifyUiState()
        verifyDohSwitchInProgress = false
        mainGeckoView?.let { geckoBridges.remove(it)?.close() }
        mainGeckoView?.releaseSession()
        mainGeckoSession?.close()
        mainGeckoSession = null
        mainGeckoUserAgent = null
        mainGeckoView = null
    }

    /**
     * 清掉 Gecko 侧旧凭据后打开 /challenge，并启动完成探测。
     * 进入前已有的 cf_clearance 记为旧值：清理是异步落库的，数据库里可能还能读到它们。
     */
    private fun startVerifyLoad(view: GeckoView) {
        verifyProbeJob?.cancel()
        resetVerifyPageFlags()
        resetPreclearanceState()
        verificationStartedAt = SystemClock.elapsedRealtime()
        verifyProbeJob = scope.launch(Dispatchers.Main) {
            val generation = store.sessionGeneration
            val context = attachedActivityContext ?: appContext
            var stillCurrent = {
                !store.sessionChanging && generation == store.sessionGeneration &&
                    mainGeckoView === view && verifyPhase == VerifyPhase.RUNNING
            }
            try {
                val session = ensureMainGeckoSessionAlive(view, context) ?: throw IllegalStateException("mainGeckoSession unavailable")
                stillCurrent = {
                    !store.sessionChanging && generation == store.sessionGeneration &&
                        mainGeckoView === view && mainGeckoSession === session && verifyPhase == VerifyPhase.RUNNING
                }
                if (!stillCurrent()) return@launch
                synchronizeGeckoUserAgent(session, "常规安全验证", stillCurrent)
                GeckoManager.getOrCreateRuntime(context)
                runCatching { geckoBridges[view]?.stopPreclearanceAssist() }
                session.stop()
                val geckoStale = withContext(Dispatchers.IO) {
                    GeckoManager.cfClearancesFromDb(context)
                }
                if (!stillCurrent()) return@launch
                verifyStaleClearances = verifyStaleClearances + geckoStale + setOfNotNull(verificationClearance)
                withContext(Dispatchers.Main) { store.clearCookie(CF_CLEARANCE_COOKIE) }
                val clearedTargeted = GeckoManager.clearCfClearanceOnly(context, stripAuthCookies = true)
                if (!clearedTargeted) {
                    runCatching { geckoBridges[view]?.clearCfClearance() }
                    diagnostics.log("验证页定点清理 Gecko 旧 cf_clearance 失败，继续以旧值为基线判定新签发")
                }
                if (!stillCurrent()) return@launch
                diagnostics.log(
                    "正在用 GeckoView 打开安全验证页 (排除旧凭据 ${verifyStaleClearances.size} 枚, " +
                        "定点清旧cf_clearance=${if (clearedTargeted) "成功(保留信誉Cookie)" else "回退基线"}, " +
                        "${GeckoManager.runtimeNetworkSummary(context)})",
                )
                session.setActive(true)
                session.loadUri("${Config.BASE_URL}$CF_CHALLENGE_PATH")
                runVerifyProbe(view)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (stillCurrent()) {
                    verifyLoadFailed = true
                    verifyStallReason = "验证组件初始化异常 (${error.javaClass.simpleName})，请重试"
                    activeChallengeDetectedAt = 0L
                    verificationNeedsInteraction = false
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                    diagnostics.log("安全验证准备失败: ${error.javaClass.simpleName}")
                }
            }
        }
    }

    private fun resetVerifyPageFlags() {
        verificationPageLoaded = false
        verifyLoadFailed = false
        verifyStallLogged = false
        verifyStallReason = null
        verifyOriginReachedAt = 0L
        verificationNeedsInteraction = false
        verificationSawChallenge = false
        activeChallengeDetectedAt = 0L
        verifyLoadChallengeShownAt = 0L
        verifyTouchedSinceChallenge = false
        verifyTouchedInSession = false
        verifyLastTouchAt = 0L
        verifyPrevLoadChallengedAfterTouch = false
    }

    private fun onVerifyGeckoPageStarted(view: GeckoView) {
        if (mainGeckoView !== view) return
        if (verifyPhase == VerifyPhase.RUNNING) {
            verifyPrevLoadChallengedAfterTouch = verifyLoadChallengeShownAt != 0L && verifyTouchedSinceChallenge
            verifyLoadChallengeShownAt = 0L
            verifyTouchedSinceChallenge = false
            verifyLastTouchAt = 0L
            resetPreclearanceForNewDocument()
        } else if (silentMainActive || promotableChallengeActive) {
            silentMainLastPageStartAt = SystemClock.elapsedRealtime()
            silentMainUnsuccessfulStopAt = 0L
            silentMainTitleShownAt = 0L
            if (!(lightweightTurnstileActive && preclearanceAttemptedInCurrentDoc)) {
                resetPreclearanceForNewDocument()
            }
        }
    }

    private fun onVerifyGeckoTitle(view: GeckoView, title: String) {
        if (mainGeckoView !== view) return
        if (verifyPhase != VerifyPhase.RUNNING) {
            if (silentMainActive || promotableChallengeActive) {
                val trimmed = title.trim()
                if (HEADLESS_CHALLENGE_TITLE_REGEX.containsMatchIn(trimmed)) {
                    silentMainInChallengeTitle = true
                    if (silentMainTitleShownAt == 0L) {
                        silentMainTitleShownAt = SystemClock.elapsedRealtime()
                    }
                    if (promotableChallengeActive && promotableChallengeTitleShownAt == 0L) {
                        promotableChallengeTitleShownAt = silentMainTitleShownAt
                    }
                } else if (trimmed.isNotBlank()) {
                    silentMainInChallengeTitle = false
                }
            }
            return
        }
        // 同一页内「Just a moment...」变成「请稍候…」只算一次
        if (verifyLoadChallengeShownAt != 0L || !HEADLESS_CHALLENGE_TITLE_REGEX.containsMatchIn(title.trim())) return
        verifyLoadChallengeShownAt = SystemClock.elapsedRealtime()
        if (!verifyPrevLoadChallengedAfterTouch) return
        verifyPrevLoadChallengedAfterTouch = false
        if (verifyDohSwitchUsed) {
            diagnostics.log("验证页点选后再次出现挑战，本轮已换过 DoH，不再自动切换")
            return
        }
        verifyDohSwitchUsed = true
        launchVerifyDohReload(
            view = view,
            delayMs = VERIFY_LOOP_RELOAD_DELAY_MS,
            switchAction = { onVerifyChallengeLoop?.invoke() },
            onSwitched = { serverName ->
                diagnostics.log("验证页点选后再次出现挑战，已自动换用 DoH「$serverName」，稍后重新加载验证页")
                verificationNeedsInteraction = false
                verificationStartedAt = SystemClock.elapsedRealtime()
                view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            },
            onNotSwitched = {
                diagnostics.log("验证页点选后再次出现挑战，当前网络未走 DoH 或没有可换的节点，未自动切换")
            },
        )
    }

    private fun launchVerifyDohReload(
        view: GeckoView,
        delayMs: Long,
        switchAction: suspend () -> Pair<String, Long>?,
        onSwitched: (serverName: String) -> Unit,
        onNotSwitched: (() -> Unit)? = null,
        reloadIfNotSwitched: Boolean = false,
    ) {
        verifyDohSwitchInProgress = true
        verifyLoopReloadJob?.cancel()
        verifyLoopReloadJob = scope.launch(Dispatchers.Main) {
            val switched = try {
                withContext(Dispatchers.IO) {
                    switchAction()?.also { verifyAutoSwitchedGeneration = it.second }
                }
            } finally {
                verifyDohSwitchInProgress = false
            }
            if (mainGeckoView !== view || verifyPhase != VerifyPhase.RUNNING) return@launch
            if (switched == null) {
                onNotSwitched?.invoke()
                if (reloadIfNotSwitched && mainGeckoView === view && verifyPhase == VerifyPhase.RUNNING) {
                    startVerifyLoad(view)
                }
                return@launch
            }
            onSwitched(switched.first)
            if (delayMs > 0L) {
                delay(delayMs)
            }
            if (mainGeckoView === view && verifyPhase == VerifyPhase.RUNNING) {
                verificationStartedAt = SystemClock.elapsedRealtime()
                startVerifyLoad(view)
            }
        }
    }

    private fun onVerifyGeckoLocation(view: GeckoView, url: String) {
        if (mainGeckoView !== view) return
        val challenging = url.contains("__cf_chl")
        if (verifyPhase != VerifyPhase.RUNNING) {
            if (silentMainActive || promotableChallengeActive) {
                if (challenging) silentMainSawChallenge = true
                diagnostics.log("离屏验证 Gecko 导航: ${GeckoManager.diagnosticUrl(url)}${if (challenging) " (挑战中)" else ""}")
            }
            return
        }
        diagnostics.log("验证页 Gecko 导航: ${GeckoManager.diagnosticUrl(url)}${if (challenging) " (挑战中)" else ""}")
        // 对齐 Fluxdo：挑战完成后跳回裸 /challenge，回源 404 出现前先盖上遮罩
        if (verificationSawChallenge && isBareChallengeUrl(url)) {
            verificationNeedsInteraction = false
            view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
        }
    }

    private fun onVerifyGeckoPageFinished(view: GeckoView, url: String) {
        if (mainGeckoView !== view) return
        if (verifyPhase != VerifyPhase.RUNNING) {
            if ((silentMainActive || promotableChallengeActive) && runCatching { Uri.parse(url).host }.getOrNull() == Config.HOST) {
                silentMainPageLoaded = true
                silentMainLoadFailed = false
                silentMainUnsuccessfulStopAt = 0L
                if (promotableChallengeActive) promotableChallengeLoaded = true
                diagnostics.log("离屏验证 Gecko 加载完成: ${GeckoManager.diagnosticUrl(url)}")
            }
            return
        }
        if (runCatching { Uri.parse(url).host }.getOrNull() == Config.HOST) {
            verificationPageLoaded = true
            verifyLoadFailed = false
            verifyStallReason = null
            lastVerifyLoadErrorDohSwitchable = false
            diagnostics.log("验证页 Gecko 加载完成: ${GeckoManager.diagnosticUrl(url)}")
        }
    }

    private fun isDohSwitchableLoadError(errorCode: Int): Boolean =
        errorCode == org.mozilla.geckoview.WebRequestError.ERROR_NET_RESET ||
            errorCode == org.mozilla.geckoview.WebRequestError.ERROR_NET_INTERRUPT ||
            errorCode == org.mozilla.geckoview.WebRequestError.ERROR_NET_TIMEOUT ||
            errorCode == org.mozilla.geckoview.WebRequestError.ERROR_CONNECTION_REFUSED ||
            errorCode == org.mozilla.geckoview.WebRequestError.ERROR_UNKNOWN_HOST

    private fun verifyLoadErrorMessage(error: org.mozilla.geckoview.WebRequestError): String = when (error.code) {
        org.mozilla.geckoview.WebRequestError.ERROR_UNKNOWN_HOST ->
            "无法解析验证服务地址 (DNS 失败)，请检查网络或 DoH 设置后重试"
        org.mozilla.geckoview.WebRequestError.ERROR_NET_RESET ->
            "验证连接被网络重置，请重试或切换网络/DoH 节点"
        org.mozilla.geckoview.WebRequestError.ERROR_NET_INTERRUPT ->
            "验证连接意外中断，请检查网络后重试"
        org.mozilla.geckoview.WebRequestError.ERROR_CONNECTION_REFUSED ->
            "验证连接被拒绝，请检查网络或切换 DoH 节点后重试"
        org.mozilla.geckoview.WebRequestError.ERROR_NET_TIMEOUT ->
            "连接验证服务超时，请检查网络或代理设置后重试"
        org.mozilla.geckoview.WebRequestError.ERROR_OFFLINE ->
            "当前网络已断开，请连接网络后重试"
        org.mozilla.geckoview.WebRequestError.ERROR_PROXY_CONNECTION_REFUSED ->
            "代理连接被拒绝，切换代理或网络时可能短暂出现，请重试"
        org.mozilla.geckoview.WebRequestError.ERROR_UNKNOWN_PROXY_HOST ->
            "无法连接代理服务器，请检查代理设置后重试"
        org.mozilla.geckoview.WebRequestError.ERROR_SECURITY_SSL,
        org.mozilla.geckoview.WebRequestError.ERROR_SECURITY_BAD_CERT,
        org.mozilla.geckoview.WebRequestError.ERROR_BAD_HSTS_CERT ->
            "安全连接握手失败 (SSL/TLS 异常)，请检查网络环境或设备时间后重试"
        else ->
            "验证页面加载失败 (错误码 ${error.category}/${error.code})，请检查网络后重试"
    }

    private fun onVerifyGeckoLoadError(view: GeckoView, url: String, error: org.mozilla.geckoview.WebRequestError) {
        if (mainGeckoView !== view) return
        if (verifyPhase != VerifyPhase.RUNNING) {
            if (silentMainActive || promotableChallengeActive) {
                silentMainLoadErrorCategory = error.category
                silentMainLoadErrorCode = error.code
                silentMainLoadFailed = true
                diagnostics.log("离屏验证 Gecko 加载失败 [${error.category}/${error.code}]: ${GeckoManager.diagnosticUrl(url)}")
            }
            return
        }
        if (error.code == org.mozilla.geckoview.WebRequestError.ERROR_PROXY_CONNECTION_REFUSED && !verifyProxyErrorRetried) {
            verifyProxyErrorRetried = true
            activeChallengeDetectedAt = 0L
            verificationNeedsInteraction = false
            verificationStartedAt = SystemClock.elapsedRealtime()
            view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            diagnostics.log("验证页遇代理端口切换 [6/38]，等待 1.2s 刷新网络配置后自动重试: ${GeckoManager.diagnosticUrl(url)}")
            verifyProxyRetryJob?.cancel()
            verifyProxyRetryJob = scope.launch(Dispatchers.Main) {
                delay(1_200L)
                if (verifyPhase != VerifyPhase.RUNNING || mainGeckoView !== view) return@launch
                val context = attachedActivityContext ?: appContext
                GeckoManager.refreshNetworkSettings(context)
                resetVerifyPageFlags()
                verificationStartedAt = SystemClock.elapsedRealtime()
                val session = ensureMainGeckoSessionAlive(view, context) ?: return@launch
                if (verifyPhase != VerifyPhase.RUNNING || mainGeckoView !== view) return@launch
                session.stop()
                session.loadUri("${Config.BASE_URL}$CF_CHALLENGE_PATH")
            }
            return
        }
        if (isDohSwitchableLoadError(error.code) &&
            verifyLoadErrorDohSwitchCount < VERIFY_MAX_LOAD_ERROR_DOH_SWITCHES &&
            onVerifyLoadErrorSwitchDoh != null
        ) {
            verifyLoadErrorDohSwitchCount++
            verifyProxyRetryJob?.cancel()
            verifyProxyRetryJob = null
            verifyLoadFailed = false
            verifyStallReason = null
            lastVerifyLoadErrorDohSwitchable = false
            activeChallengeDetectedAt = 0L
            verificationNeedsInteraction = false
            verificationStartedAt = SystemClock.elapsedRealtime()
            view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            launchVerifyDohReload(
                view = view,
                delayMs = VERIFY_LOOP_RELOAD_DELAY_MS,
                switchAction = {
                    onVerifyLoadErrorSwitchDoh?.invoke("验证页加载失败 [${error.category}/${error.code}]")
                        ?: if (!verifyLoadErrorProxyFallbackTried) {
                            verifyLoadErrorProxyFallbackTried = true
                            onVerifyFallbackToSystemProxyOrVpn?.invoke("验证页加载失败且无其他可用 DoH [${error.category}/${error.code}]")
                        } else {
                            null
                        }
                },
                onSwitched = { serverName ->
                    diagnostics.log("验证页遇连接异常 [${error.category}/${error.code}]，已自动换用「$serverName」，稍后重新加载")
                    verificationStartedAt = SystemClock.elapsedRealtime()
                },
                onNotSwitched = {
                    lastVerifyLoadErrorDohSwitchable = false
                    verifyLoadFailed = true
                    verifyStallReason = verifyLoadErrorMessage(error)
                    activeChallengeDetectedAt = 0L
                    verificationNeedsInteraction = false
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                    diagnostics.log("验证页 Gecko 加载失败 [${error.category}/${error.code}]: ${GeckoManager.diagnosticUrl(url)} (当前未走 DoH 或无可切换节点)")
                },
            )
            return
        }
        if (!verifyLoadErrorProxyFallbackTried &&
            isDohSwitchableLoadError(error.code) &&
            onVerifyFallbackToSystemProxyOrVpn != null
        ) {
            verifyLoadErrorProxyFallbackTried = true
            verifyProxyRetryJob?.cancel()
            verifyProxyRetryJob = null
            verifyLoadFailed = false
            verifyStallReason = null
            lastVerifyLoadErrorDohSwitchable = false
            activeChallengeDetectedAt = 0L
            verificationNeedsInteraction = false
            verificationStartedAt = SystemClock.elapsedRealtime()
            view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            launchVerifyDohReload(
                view = view,
                delayMs = VERIFY_LOOP_RELOAD_DELAY_MS,
                switchAction = {
                    onVerifyFallbackToSystemProxyOrVpn?.invoke("验证页 DoH 切换耗尽后加载失败 [${error.category}/${error.code}]")
                },
                onSwitched = { targetLabel ->
                    diagnostics.log("验证页遇连接异常 [${error.category}/${error.code}]，已自动回退至 $targetLabel，稍后重新加载")
                    verificationStartedAt = SystemClock.elapsedRealtime()
                },
                onNotSwitched = {
                    lastVerifyLoadErrorDohSwitchable = false
                    verifyLoadFailed = true
                    verifyStallReason = verifyLoadErrorMessage(error)
                    activeChallengeDetectedAt = 0L
                    verificationNeedsInteraction = false
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                    diagnostics.log("验证页 Gecko 加载失败 [${error.category}/${error.code}]: ${GeckoManager.diagnosticUrl(url)} (无可用代理/VPN 退路)")
                },
            )
            return
        }
        verifyProxyRetryJob?.cancel()
        verifyProxyRetryJob = null
        lastVerifyLoadErrorDohSwitchable = isDohSwitchableLoadError(error.code)
        verifyLoadFailed = true
        verifyStallReason = verifyLoadErrorMessage(error)
        activeChallengeDetectedAt = 0L
        verificationNeedsInteraction = false
        view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
        diagnostics.log("验证页 Gecko 加载失败 [${error.category}/${error.code}]: ${GeckoManager.diagnosticUrl(url)}")
    }

    private fun onVerifyGeckoReady(view: GeckoView) {
        if (mainGeckoView !== view) return
        if (verifyPhase == VerifyPhase.RUNNING || (!lightweightTurnstileActive && (silentMainActive || promotableChallengeActive))) {
            installOriginFallbackMask(view)
        }
    }

    private fun onVerifyGeckoCallback(view: View, name: String, payload: String) {
        when (name) {
            "onTurnstileProbe" -> logTurnstileProbe(payload)
            "onPreclearanceEvent" -> handlePreclearanceEvent(payload)
            "onTurnstileChallengeSignal" -> {
                val obj = runCatching { JSONObject(payload) }.getOrNull()
                val ev = obj?.optString("event")?.trim().orEmpty()
                if ((silentMainActive || promotableChallengeActive) &&
                    !lightweightTurnstileActive &&
                    (ev == "interactiveBegin" || ev == "interactiveTimeout")
                ) {
                    silentMainTurnstileSignal = ev
                    silentMainTurnstileSignalAt = SystemClock.elapsedRealtime()
                    diagnostics.log("[Turnstile信号] 离屏挑战收到官方交互信号: $ev")
                }
            }
            "onChallengeOriginReached" -> {
                if (verifyPhase == VerifyPhase.RUNNING) {
                    activeChallengeDetectedAt = 0L
                    verificationNeedsInteraction = false
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                    if (verifyOriginReachedAt == 0L) {
                        verifyOriginReachedAt = SystemClock.elapsedRealtime()
                        diagnostics.log("验证页已回源($payload)，等待新的 cf_clearance")
                    }
                } else if (silentMainActive || promotableChallengeActive) {
                    if (silentMainOriginReachedAt == 0L) {
                        silentMainOriginReachedAt = SystemClock.elapsedRealtime()
                        diagnostics.log("离屏验证页已回源($payload)，等待 cf_clearance 落盘确认")
                    }
                }
            }
            "onChallengeNavigating" -> if (verifyPhase == VerifyPhase.RUNNING) {
                verificationNeedsInteraction = false
                view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
            }
        }
    }

    /**
     * 验证页完成探测：结合 1.5s 凭据稳定窗口、挑战完成信号与连续无挑战标记才收口；
     * 只有看到挑战组件才露出页面；回源 404 但等不到新凭据，如实收口交给上层用 OkHttp 复核。
     */
    private suspend fun runVerifyProbe(view: GeckoView) {
        val context = attachedActivityContext ?: appContext
        val sessionStartedEpochMs = System.currentTimeMillis() - 1_500L
        var stableFresh: String? = null
        var stableFreshExpiresAtMs: Long? = null
        var candidateStableSince = 0L
        var quietRounds = 0
        while (verifyPhase == VerifyPhase.RUNNING && mainGeckoView === view) {
            delay(VERIFY_PROBE_INTERVAL_MS)
            if (verifyPhase != VerifyPhase.RUNNING || mainGeckoView !== view) return
            if (verifyLoadFailed) {
                activeChallengeDetectedAt = 0L
                verificationNeedsInteraction = false
                continue
            }
            val now = SystemClock.elapsedRealtime()
            val bridgeEntry = readVerifyGeckoClearanceWithExpiry(view, verifyStaleClearances)
                ?.takeIf { it.first !in verifyStaleClearances }
            val liveSnapshot = GeckoManager.liveChallengeSnapshot(context)
            val fresh = bridgeEntry?.first ?: selectFreshCfClearance(liveSnapshot.clearances, verifyStaleClearances)
            val freshExpiresAtMs = if (fresh != null) {
                val fromBridge = bridgeEntry?.takeIf { it.first == fresh }?.second ?: 0L
                val fromSnapshot = liveSnapshot.clearanceExpiriesMs[fresh] ?: 0L
                maxOf(fromBridge, fromSnapshot).takeIf { it > 0L }
            } else {
                null
            }
            // markers 为 null：页面切换中桥暂未重连，或桥初始化失败。此时不改动遮罩状态。
            val markers = probeGeckoMarkers(view)
            if (verifyPhase != VerifyPhase.RUNNING || mainGeckoView !== view) return
            if (verifyLoadFailed) continue
            if (markers == null) {
                val bridge = geckoBridges[view]
                diagnostics.logThrottled(
                    "verify-markers-unavailable",
                    "验证页标记暂不可读: 脚本桥=${bridge != null} 桥已连接=${bridge?.isConnected() == true} " +
                        "已加载完成=$verificationPageLoaded 已见挑战=$verificationSawChallenge",
                )
            }

            val originNotFound = markers?.get(MARKER_ORIGIN_NOT_FOUND) == true
            if (markers?.get(MARKER_CHALLENGE) == true && !originNotFound) {
                val preclearanceHint = preclearanceTokenReceivedAt > 0L &&
                    now - preclearanceTokenReceivedAt in 0L..30_000L
                if (fresh != null) {
                    if (fresh != stableFresh) {
                        stableFresh = fresh
                        stableFreshExpiresAtMs = freshExpiresAtMs
                        candidateStableSince = now
                        quietRounds = if (preclearanceHint) 1 else 0
                    } else {
                        if (freshExpiresAtMs != null && (stableFreshExpiresAtMs == null || freshExpiresAtMs > stableFreshExpiresAtMs!!)) {
                            stableFreshExpiresAtMs = freshExpiresAtMs
                        }
                        if (preclearanceHint) {
                            quietRounds++
                        } else {
                            quietRounds = 0
                        }
                    }
                    val settledMs = now - candidateStableSince
                    val requiredSettleMs = if (preclearanceHint) {
                        CF_SETTLE_DELAY_MS
                    } else {
                        CF_ACTIVE_CHALLENGE_FALLBACK_SETTLE_MS
                    }
                    if (settledMs >= requiredSettleMs) {
                        val finishReason = when {
                            preclearanceHint && verifyTouchedInSession ->
                                "人工点选过盾取得 cf_clearance (稳定 ${settledMs}ms，伴随 Preclearance token)"
                            preclearanceHint ->
                                "Preclearance 预签 cf_clearance 且稳定 ${settledMs}ms"
                            verifyTouchedInSession ->
                                "人工点选过盾取得 cf_clearance (DOM 标记未消，兜底稳定 ${settledMs}ms)"
                            else ->
                                "取得新 cf_clearance (DOM 标记未消，兜底稳定 ${settledMs}ms)"
                        }
                        if (finishVerify(fresh, finishReason, stableFreshExpiresAtMs)) return
                    }
                    if (preclearanceHint) continue
                } else {
                    quietRounds = 0
                    candidateStableSince = 0L
                    stableFresh = null
                    stableFreshExpiresAtMs = null
                }
                verifyOriginReachedAt = 0L
                verificationSawChallenge = true
                if (activeChallengeDetectedAt == 0L) {
                    activeChallengeDetectedAt = now
                } else if (!verificationNeedsInteraction && now - activeChallengeDetectedAt >= VERIFY_REVEAL_DELAY_MS) {
                    revealVerifyPage(view)
                }
                if (fresh == null && !verifyDohSwitchInProgress && verifySpinRecoveryStage < 3) {
                    val edgeDegradedStall = verifySpinRecoveryStage == 0 &&
                        isDohEdgeDegradedProvider?.invoke() == true &&
                        activeChallengeDetectedAt > 0L &&
                        now - activeChallengeDetectedAt >= 3_500L
                    val postTapStall = verifyTouchedSinceChallenge &&
                        verifyLastTouchAt > 0L &&
                        now - verifyLastTouchAt >= VERIFY_SPIN_AFTER_TOUCH_RECOVER_MS
                    val noTapSpinStall = !verifyTouchedSinceChallenge &&
                        activeChallengeDetectedAt > 0L &&
                        now - activeChallengeDetectedAt >= VERIFY_SPIN_NO_TOUCH_RECOVER_MS
                    if (edgeDegradedStall || postTapStall || noTapSpinStall) {
                        val healReason = when {
                            edgeDegradedStall -> "当前 DoH 边缘节点高延迟/未对齐"
                            postTapStall -> "点击后 ${VERIFY_SPIN_AFTER_TOUCH_RECOVER_MS / 1000L}s 验证组件仍无响应"
                            else -> "验证组件持续转圈超过 ${VERIFY_SPIN_NO_TOUCH_RECOVER_MS / 1000L}s 未签发"
                        }
                        triggerVerifySpinSelfHeal(view, healReason)
                        continue
                    }
                }
                continue
            }
            if (markers != null) {
                if (activeChallengeDetectedAt != 0L && verificationNeedsInteraction) {
                    // 对齐 Fluxdo：原本有挑战的页面挑战标记消失，立即盖回遮罩等待收口
                    verificationNeedsInteraction = false
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                }
                activeChallengeDetectedAt = 0L
                if (originNotFound && verifyOriginReachedAt == 0L) {
                    verifyOriginReachedAt = now
                    verificationNeedsInteraction = false
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                    diagnostics.log("验证页 DOM 检测到源站 404，挑战字样=${markers[MARKER_CHALLENGE]}，由 App 通道复核")
                }
            }

            val bridgeUnavailable = geckoBridges[view] == null && mainGeckoInitJob?.isActive != true
            val markersKnown = markers != null || bridgeUnavailable
            if (fresh != null) {
                if (fresh != stableFresh) {
                    stableFresh = fresh
                    stableFreshExpiresAtMs = freshExpiresAtMs
                    candidateStableSince = now
                    quietRounds = if (markersKnown) 1 else 0
                } else {
                    if (freshExpiresAtMs != null && (stableFreshExpiresAtMs == null || freshExpiresAtMs > stableFreshExpiresAtMs!!)) {
                        stableFreshExpiresAtMs = freshExpiresAtMs
                    }
                    if (markersKnown) quietRounds++
                }
                val settledMs = now - candidateStableSince
                val hasCompletionHint = liveSnapshot.challengeCompletedAtMs >= sessionStartedEpochMs ||
                    originNotFound || verifyOriginReachedAt > 0L
                val settled = if (hasCompletionHint) {
                    settledMs >= CF_SETTLE_DELAY_MS && (markersKnown && quietRounds >= CF_QUIET_ROUNDS_REQUIRED || verifyOriginReachedAt > 0L)
                } else {
                    markersKnown && quietRounds >= CF_QUIET_ROUNDS_REQUIRED && settledMs >= CF_SETTLE_DELAY_MS
                }
                if (settled) {
                    if (finishVerify(fresh, "新 cf_clearance 且稳定 ${settledMs}ms (连续 $quietRounds 轮无挑战标记)", stableFreshExpiresAtMs)) return
                }
                continue
            }
            stableFresh = null
            stableFreshExpiresAtMs = null
            candidateStableSince = 0L
            quietRounds = 0
            if (verifyOriginReachedAt != 0L) {
                if (now - verifyOriginReachedAt >= CF_COMPLETION_PROBE_TIMEOUT_MS) {
                    finishVerify(null, "已回源但 Gecko 未签发新的 cf_clearance")
                    return
                }
                continue
            }
            // 既无挑战组件也未回源（如 CF 拦截页），超时后露出页面，不让用户对着加载圈干等
            if (markersKnown && verificationPageLoaded &&
                !verificationNeedsInteraction && !verificationSawChallenge &&
                now - verificationStartedAt >= VERIFY_FALLBACK_REVEAL_MS
            ) {
                diagnostics.log("验证页兜底露出: 脚本桥=${geckoBridges[view] != null} 标记=${markers ?: "未读到"}")
                revealVerifyPage(view)
            }
        }
    }

    private fun triggerVerifySpinSelfHeal(view: GeckoView, reason: String) {
        if (verifyDohSwitchInProgress || verifyPhase != VerifyPhase.RUNNING || mainGeckoView !== view) return
        if (verifySpinRecoveryStage == 0) {
            verifySpinRecoveryStage = 1
            launchVerifyDohReload(
                view = view,
                delayMs = VERIFY_RETRY_DOH_SWITCH_DELAY_MS,
                switchAction = {
                    val switchedDoh = onVerifyLoadErrorSwitchDoh?.invoke("验证页卡转圈自愈($reason)")
                    if (switchedDoh != null) {
                        "DoH「${switchedDoh.first}」" to switchedDoh.second
                    } else {
                        verifySpinRecoveryStage = 3
                        onVerifyFallbackToSystemProxyOrVpn?.invoke("验证页卡转圈且无其他可用 DoH($reason)")
                    }
                },
                onSwitched = { targetLabel ->
                    diagnostics.log("验证页自愈($reason): 已自动切换至 $targetLabel 并重新加载验证页")
                    verificationNeedsInteraction = false
                    activeChallengeDetectedAt = 0L
                    verifyLastTouchAt = 0L
                    verificationStartedAt = SystemClock.elapsedRealtime()
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                },
                onNotSwitched = {
                    verifySpinRecoveryStage = 3
                    diagnostics.log("验证页卡转圈($reason)，当前无其他可用 DoH 或代理/VPN 退路，保留当前页等待操作或手动重试")
                },
            )
        } else if (verifySpinRecoveryStage == 1) {
            verifySpinRecoveryStage = 2
            if (onVerifyLoadErrorSwitchDoh == null && onVerifyFallbackToSystemProxyOrVpn == null) {
                verifySpinRecoveryStage = 3
                return
            }
            launchVerifyDohReload(
                view = view,
                delayMs = VERIFY_RETRY_DOH_SWITCH_DELAY_MS,
                switchAction = {
                    val switchedDoh = onVerifyLoadErrorSwitchDoh?.invoke("验证页二次卡转圈自愈($reason)")
                    if (switchedDoh != null) {
                        "DoH「${switchedDoh.first}」" to switchedDoh.second
                    } else {
                        verifySpinRecoveryStage = 3
                        onVerifyFallbackToSystemProxyOrVpn?.invoke("验证页换 DoH 后仍卡住($reason)")
                    }
                },
                onSwitched = { targetLabel ->
                    diagnostics.log("验证页二次自愈($reason): 已自动切换至 $targetLabel 并重新加载验证页")
                    verificationNeedsInteraction = false
                    activeChallengeDetectedAt = 0L
                    verifyLastTouchAt = 0L
                    verificationStartedAt = SystemClock.elapsedRealtime()
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                },
                onNotSwitched = {
                    verifySpinRecoveryStage = 3
                    diagnostics.log("验证页二次自愈($reason): 当前无其他可用 DoH 或代理/VPN 退路，保留当前页等待操作或手动重试")
                },
            )
        } else if (verifySpinRecoveryStage == 2) {
            verifySpinRecoveryStage = 3
            val fallbackProvider = onVerifyFallbackToSystemProxyOrVpn ?: run {
                diagnostics.log("验证页最终自愈($reason): 未配置代理/VPN 退路，保留当前页等待操作或手动重试")
                return
            }
            launchVerifyDohReload(
                view = view,
                delayMs = VERIFY_RETRY_DOH_SWITCH_DELAY_MS,
                switchAction = { fallbackProvider.invoke("验证页 DoH 轮换后仍卡住($reason)") },
                onSwitched = { targetLabel ->
                    diagnostics.log("验证页最终自愈($reason): 直连 DoH 均受阻，已自动切换至 $targetLabel 并重新加载验证页")
                    verificationNeedsInteraction = false
                    activeChallengeDetectedAt = 0L
                    verifyLastTouchAt = 0L
                    verificationStartedAt = SystemClock.elapsedRealtime()
                    view.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
                },
                onNotSwitched = {
                    diagnostics.log("验证页最终自愈($reason): 当前无可用代理/VPN 退路，保留当前页等待操作或手动重试")
                },
            )
        }
    }

    private fun revealVerifyPage(view: GeckoView) {
        verificationNeedsInteraction = true
        hideOriginFallbackMask(view)
        view.alpha = 1f
    }

    /** [clearance] 为空表示 Gecko 没换到新凭据，store 保持原样；是否真能用由上层以 OkHttp 复核。 */
    private fun finishVerify(clearance: String?, reason: String, expiresAtMs: Long? = null): Boolean {
        if (clearance != null && store.isClearanceChallenged(clearance)) {
            diagnostics.logThrottled("verify-rejected-clearance", "验证页候选凭据已判废，继续等待新凭据")
            return false
        }
        if (clearance != null) {
            adoptGeckoClearance(clearance, expiresAtMs = expiresAtMs)
            lastClearedAtElapsed = SystemClock.elapsedRealtime()
            verificationClearance = null
            verificationClearanceUserAgent = null
            verificationClearanceExpiresAtMs = 0L
        }
        verifyLoopReloadJob?.cancel()
        verifyLoopReloadJob = null
        verifyProxyRetryJob?.cancel()
        verifyProxyRetryJob = null
        verifySpinRecoveryStage = 0
        manualVerifyRetryCount = 0
        silentTimedOutNeedsDohSwitch = false
        verifyPhase = VerifyPhase.DONE
        verificationNeedsInteraction = false
        mainGeckoView?.alpha = HIDDEN_ACTIVE_VIEW_ALPHA
        resetPreclearanceState()
        scope.launch(Dispatchers.Main) {
            runCatching { mainGeckoView?.let { geckoBridges[it] }?.stopPreclearanceAssist() }
        }
        diagnostics.log("验证页面完成，等待 App 通道确认: $reason，clearance=${clearanceFingerprint(clearance)}")
        return true
    }

    /**
     * 优先经脚本桥读 Gecko 内存中的 Cookie；桥不可用或没读到时再查 cookies.sqlite（扩展接口可能看不到分区 Cookie）。
     * 数据库里清理前的旧值已记入 [verifyStaleClearances]，不会被误当新签发。
     */
    private suspend fun readVerifyGeckoClearanceWithExpiry(
        view: GeckoView,
        excludeClearances: Set<String> = verifyStaleClearances,
    ): Pair<String, Long>? {
        val bridge = geckoBridges[view]?.takeIf { it.isConnected() }
        if (bridge != null) {
            val bridgeExpiries = try {
                withTimeoutOrNull(VERIFY_BRIDGE_TIMEOUT_MS) { bridge.readCfClearanceExpiries() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (bridgeExpiries != null) {
                val selected = selectFreshCfClearance(bridgeExpiries.keys, excludeClearances)
                if (selected != null) {
                    return selected to (bridgeExpiries[selected] ?: 0L)
                }
            }
        }
        val context = attachedActivityContext ?: appContext
        return withContext(Dispatchers.IO) {
            val dbExpiries = GeckoManager.cfClearanceExpiriesFromDb(context)
            selectFreshCfClearance(dbExpiries.keys, excludeClearances)?.let { value ->
                value to (dbExpiries[value] ?: 0L)
            }
        }
    }

    private suspend fun readVerifyGeckoClearance(
        view: GeckoView,
        excludeClearances: Set<String> = verifyStaleClearances,
    ): String? = readVerifyGeckoClearanceWithExpiry(view, excludeClearances)?.first

    private fun selectFreshCfClearance(values: Iterable<String>, staleClearances: Set<String>): String? =
        values.lastOrNull { it.isNotBlank() && it !in staleClearances && !store.isClearanceChallenged(it) }

    /**
     * 在扩展隔离环境里探测挑战组件与源站 404 标记；拿不到结果返回 null，不当作"无挑战"。
     * 不走 page.eval：页面 CSP 不允许 eval 时它只会返回 null，按"仍有挑战"处理就永远收不了口。
     */
    private suspend fun probeGeckoMarkers(view: View): Map<String, Boolean>? {
        val bridge = geckoBridges[view]?.takeIf { it.isConnected() } ?: return null
        return try {
            withTimeoutOrNull(VERIFY_BRIDGE_TIMEOUT_MS) { bridge.probeMarkers(VERIFY_MARKER_GROUPS) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /** 记录 Gecko 网络栈的出口摘要，用于和 OkHttp 的同名记录对照凭据为何不通用。 */
    suspend fun logVerifyGeckoEgress() = withContext(Dispatchers.Main) {
        if (TopicRepository.isRateLimitCoolingDown()) return@withContext
        val now = SystemClock.elapsedRealtime()
        if (lastVerifyEgressTraceAt != 0L && now - lastVerifyEgressTraceAt < 60_000L) return@withContext
        lastVerifyEgressTraceAt = now
        val view = mainGeckoView
        val generation = store.sessionGeneration
        val bridge = view?.let { geckoBridges[it] }
        val summary = if (bridge == null) {
            "验证页脚本桥不可用"
        } else {
            try {
                withTimeoutOrNull(5_000L) { bridge.readEgressTrace() }?.let(NetDiagnostics::egressTraceSummary) ?: "读取超时"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                "读取失败: ${error.message.orEmpty().take(60)}"
            }
        }
        if (generation == store.sessionGeneration && mainGeckoView === view && !store.sessionChanging) {
            diagnostics.log("[诊断] 出口对照 Gecko验证页: $summary")
        }
    }

    suspend fun openUrl(url: String) = withContext(Dispatchers.Main) {
        val view = webView()
        awaitFirstLayout(view)
        view.loadUrl(url)
    }

    /**
     * 等 WebView 完成首次布局再加载页面。
     *
     * AndroidView 的 factory 刚创建出 WebView 时还没测量,宽高是 0。此时 loadUrl,
     * 像 Cloudflare 挑战页那种用 `100vh` + flex 垂直居中的静态页面会按 0 高度算出
     * "中心",把内容全堆在顶部;等 WebView 测量完成变大,页面不监听 resize 也就不会重排,
     * 于是看到的就是内容偏上、顶部元素被切掉半截。
     */
    private suspend fun awaitFirstLayout(view: WebView) {
        if (view.width > 0 && view.height > 0) return
        withTimeoutOrNull(LAYOUT_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(
                        v: View?, left: Int, top: Int, right: Int, bottom: Int,
                        oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
                    ) {
                        if (right - left <= 0 || bottom - top <= 0) return
                        view.removeOnLayoutChangeListener(this)
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
                view.addOnLayoutChangeListener(listener)
                continuation.invokeOnCancellation { view.removeOnLayoutChangeListener(listener) }
            }
        }
    }

    suspend fun currentUrl(): String? = withContext(Dispatchers.Main) { webViewInstance?.url }

    data class ProbeResult(
        val status: String,
        val csrf: String = "",
        val error: String = "",
    )

    /**
     * 通过 JS Bridge 异步探测当前 WebView 会话状态与 CSRF 可用性。
     * 解决 evaluateJavascript 无法 await Promise（导致立即返回 "{}" 误判为超时）的问题。
     */
    suspend fun runProbe(timeoutMs: Long = 4_000L): ProbeResult? {
        if (withContext(Dispatchers.Main) { webViewInstance } == null) return null
        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<String>()
        probeRequests[reqId] = deferred
        val script = """
            (async function(reqId) {
              try {
                if (location.href === 'about:blank') {
                  window.$BRIDGE_NAME.onProbeComplete(reqId, JSON.stringify({ status: 'ABOUT_BLANK', origin: location.origin }));
                  return;
                }
                if (location.protocol !== 'https:' || location.host !== ${JSONObject.quote(Config.HOST)}) {
                  window.$BRIDGE_NAME.onProbeComplete(reqId, JSON.stringify({ status: 'WRONG_ORIGIN', origin: location.origin }));
                  return;
                }
                const hasChallenge = (document.title || '').includes('Just a moment') ||
                  Boolean(document.querySelector('#challenge-running, #challenge-stage, form#challenge-form, #cf-wrapper, .cf-turnstile'));
                if (hasChallenge) {
                  window.$BRIDGE_NAME.onProbeComplete(reqId, JSON.stringify({ status: 'CF_CHALLENGE' }));
                  return;
                }
                const res = await fetch('/session/csrf.json', {
                  method: 'GET',
                  credentials: 'include',
                  headers: { 'X-Requested-With': 'XMLHttpRequest', 'Accept': 'application/json' }
                });
                if (res.status === 200) {
                  const data = await res.json();
                  window.$BRIDGE_NAME.onProbeComplete(reqId, JSON.stringify({ status: 'CLEARED', csrf: data.csrf || '' }));
                } else {
                  window.$BRIDGE_NAME.onProbeComplete(reqId, JSON.stringify({ status: 'HTTP_' + res.status }));
                }
              } catch (e) {
                window.$BRIDGE_NAME.onProbeComplete(reqId, JSON.stringify({ status: 'ERROR', msg: String(e) }));
              }
            })(${JSONObject.quote(reqId)});
        """.trimIndent()

        return try {
            withContext(Dispatchers.Main) {
                webView().evaluateJavascript(script, null)
            }
            val raw = withTimeoutOrNull(timeoutMs) { deferred.await() } ?: return null
            val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            ProbeResult(
                status = json.optString("status"),
                csrf = json.optString("csrf"),
                error = json.optString("msg"),
            )
        } catch (_: Exception) {
            null
        } finally {
            probeRequests.remove(reqId)
        }
    }

    suspend fun currentTitle(): String = evalString("document.title")

    /** 当前页已在站内且不再是 Cloudflare 挑战页，并严格排除 Chromium 错误页与非法源。 */
    suspend fun isPageCleared(): Boolean {
        if (hasMainFrameError) return false
        if (withContext(Dispatchers.Main) { webViewInstance } == null) return false
        val url = currentUrl() ?: return false
        val uri = Uri.parse(url)
        if (uri.scheme != "https" || uri.host != Config.HOST) return false

        val title = currentTitle()
        if (title.isNotBlank() && ChallengeDetector.isChallengeTitle(title)) return false

        val jsEnvCheck = evalString(
            """
            (function() {
                try {
                    if (window.location.protocol !== 'https:' || window.location.host !== ${JSONObject.quote(Config.HOST)}) {
                        return 'invalid_origin';
                    }
                    if (document.title.includes('Just a moment') || document.querySelector('#challenge-running, #challenge-stage, form#challenge-form, #cf-wrapper, .cf-turnstile')) {
                        return 'challenge_running';
                    }
                    var metaToken = document.querySelector('meta[name="csrf-token"]')?.content;
                    if (metaToken && metaToken.length > 5) return 'cleared';
                    var hasDiscourse = Boolean(document.querySelector('#main-outlet, .d-header, header, #site-logo, .topic-list'));
                    if (hasDiscourse) return 'cleared';
                    return 'loading';
                } catch (e) {
                    return 'error:' + e;
                }
            })()
            """.trimIndent()
        )
        if (jsEnvCheck == "cleared") return true
        if (challengeOriginReached && jsEnvCheck == "loading") return true
        return false
    }

    /** 获取当前 WebView 站内页面真实绑定的 CSRF Token */
    suspend fun currentCsrfToken(): String? {
        val metaToken = evalString("document.querySelector('meta[name=\"csrf-token\"]')?.content || ''")
        if (metaToken.isNotBlank()) return metaToken
        val probe = runProbe(timeoutMs = 4_000L)
        return probe?.csrf?.takeIf { it.isNotBlank() }
    }

    /**
     * 确保 WebView 传输层处于真实有效的站内同源环境。
     * 若当前未就绪或处于错误页，尝试重新导航首页并等待加载/过盾。
     */
    suspend fun ensureReady(): Boolean {
        if (isPageCleared()) return true
        return clearChallenge("就绪检查")
    }

    /**
     * 打开全屏验证页（重试或无预热复用时加载，支持复用离屏已加载/已预热的 [mainGeckoView] 原地升格）。
     */
    suspend fun beginInteractiveVerification(forceReload: Boolean = false) = withContext(Dispatchers.Main) {
        prewarmJob?.cancel()
        prewarmJob = null
        networkSwitchTurnstileJob?.cancel()
        networkSwitchTurnstileJob = null
        // 重试时现场已无 clearance，保留首次进入时记下的那枚，供放弃验证时回填；
        // 基线里混有已判废/永久作废的死值，不能拿来当备份，否则取消验证会把死值写回去再撞一次。
        val existingClearances = store.cfClearancesForVerification()
        val view = mainGeckoView
        val promoteInFlight = !forceReload && view != null && canPromoteInFlightSilent(view)
        val promoteWarm = !forceReload && view != null && !promoteInFlight && canPromoteWarmChallenge(view)

        val inheritedStale = when {
            promoteInFlight -> silentMainStaleClearances
            promoteWarm -> promotableChallengeStaleClearances
            else -> emptySet()
        }
        verifyStaleClearances = existingClearances + inheritedStale
        val backupClearance = store.syncFromWebView()[Config.CF_CLEARANCE_COOKIE]?.takeIf { it.isNotBlank() }
            ?: existingClearances.lastOrNull { it.isNotBlank() && !store.isClearanceChallenged(it) }
        backupClearance?.let {
            verificationClearance = it
            verificationClearanceUserAgent = store.userAgentOrNull()
            verificationClearanceExpiresAtMs = store.currentCfClearanceExpiryMs()
        }
        val inheritedSawChallenge = when {
            promoteInFlight -> silentMainSawChallenge
            promoteWarm -> promotableChallengeSawChallenge
            else -> false
        }
        val inheritedLoaded = when {
            promoteInFlight -> silentMainPageLoaded
            promoteWarm -> promotableChallengeLoaded
            else -> false
        }
        val inheritedTitleAt = when {
            promoteInFlight -> silentMainTitleShownAt
            promoteWarm -> promotableChallengeTitleShownAt
            else -> 0L
        }
        val inheritedOriginAt = if (promoteInFlight || promoteWarm) silentMainOriginReachedAt else 0L

        promotableCleanupJob?.cancel()
        promotableCleanupJob = null
        clearPromotableChallenge(unloadSession = false)
        _silentVerifyUiState.value = SilentVerifyUiState()

        val prevRetrySwitchEligible = verificationSawChallenge || verifyLoadChallengeShownAt != 0L ||
            lastVerifyLoadErrorDohSwitchable || verifyLoadFailed || verifyStallLogged
        if (!forceReload) {
            verifySpinRecoveryStage = 0
            manualVerifyRetryCount = 0
        } else {
            manualVerifyRetryCount++
        }
        verifyPhase = VerifyPhase.RUNNING
        verificationStartedAt = SystemClock.elapsedRealtime()
        resetVerifyPageFlags()
        lastVerifyLoadErrorDohSwitchable = false
        if (!promoteInFlight && !promoteWarm) {
            resetPreclearanceState()
        }
        verifyLoopReloadJob?.cancel()
        verifyLoopReloadJob = null
        verifyProxyRetryJob?.cancel()
        verifyProxyRetryJob = null
        verifyDohSwitchInProgress = false
        verifyAutoSwitchedGeneration = -1L
        verifyDohSwitchUsed = false
        verifyLoadErrorDohSwitchCount = 0
        verifyLoadErrorProxyFallbackTried = false
        verifyProxyErrorRetried = false
        verifyProcessCrashRetried = false
        store.clearCookie(Config.CF_CLEARANCE_COOKIE)
        mainGeckoSession?.takeIf { it.isOpen() }?.setActive(true)

        if (view == null) {
            // 验证页视图尚未挂载，attach() 完成后会自动加载
            diagnostics.log("验证页视图尚未挂载，等待挂载后加载")
        } else if (promoteInFlight || promoteWarm) {
            verificationPageLoaded = inheritedLoaded || inheritedSawChallenge
            verificationSawChallenge = inheritedSawChallenge
            verifyLoadChallengeShownAt = inheritedTitleAt
            verifyOriginReachedAt = inheritedOriginAt
            val promotionMode = if (promoteInFlight) "在途静默" else "超时预热"
            diagnostics.log("验证页原地升格复用已加载的 /challenge ($promotionMode)，跳过二次请求")
            if (inheritedSawChallenge || inheritedTitleAt != 0L) {
                revealVerifyPage(view)
            }
            if (mainGeckoInitJob?.isActive != true) {
                verifyProbeJob?.cancel()
                verifyProbeJob = scope.launch(Dispatchers.Main) { runVerifyProbe(view) }
            }
        } else if (!(mainGeckoInitJob?.isActive == true && mainGeckoBridgeAutoStartVerify)) {
            val edgeDegraded = isDohEdgeDegradedProvider?.invoke() == true
            val shouldSwitchOnManualRetry = forceReload && (prevRetrySwitchEligible || edgeDegraded)
            val shouldSwitchAfterSilentTimeout = !forceReload && (silentTimedOutNeedsDohSwitch || edgeDegraded)
            silentTimedOutNeedsDohSwitch = false
            when {
                shouldSwitchOnManualRetry -> {
                    val preferFallback = manualVerifyRetryCount >= 2 && onVerifyFallbackToSystemProxyOrVpn != null
                    launchVerifyDohReload(
                        view = view,
                        delayMs = VERIFY_RETRY_DOH_SWITCH_DELAY_MS,
                        switchAction = {
                            if (preferFallback) {
                                verifySpinRecoveryStage = 3
                                onVerifyFallbackToSystemProxyOrVpn?.invoke("手动重试验证页第${manualVerifyRetryCount}次")
                                    ?: onVerifyLoadErrorSwitchDoh?.invoke("验证页手动重试")?.let {
                                        verifySpinRecoveryStage = 1
                                        "DoH「${it.first}」" to it.second
                                    }
                            } else {
                                val switchedDoh = onVerifyLoadErrorSwitchDoh?.invoke("验证页手动重试")
                                if (switchedDoh != null) {
                                    verifySpinRecoveryStage = 1
                                    "DoH「${switchedDoh.first}」" to switchedDoh.second
                                } else {
                                    verifySpinRecoveryStage = 3
                                    onVerifyFallbackToSystemProxyOrVpn?.invoke("验证页手动重试(无其他可用 DoH)")
                                }
                            }
                        },
                        onSwitched = { targetLabel ->
                            diagnostics.log("手动重试验证页，已换用 $targetLabel 重新加载")
                        },
                        reloadIfNotSwitched = true,
                    )
                }
                shouldSwitchAfterSilentTimeout -> {
                    launchVerifyDohReload(
                        view = view,
                        delayMs = VERIFY_RETRY_DOH_SWITCH_DELAY_MS,
                        switchAction = {
                            val switchedDoh = onVerifyLoadErrorSwitchDoh?.invoke("后台静默过盾超时自动换线")
                            if (switchedDoh != null) {
                                verifySpinRecoveryStage = 1
                                "DoH「${switchedDoh.first}」" to switchedDoh.second
                            } else {
                                verifySpinRecoveryStage = 3
                                onVerifyFallbackToSystemProxyOrVpn?.invoke("后台静默过盾超时且无其他可用 DoH")
                            }
                        },
                        onSwitched = { targetLabel ->
                            diagnostics.log("后台静默过盾超时淘汰旧页，进入验证页时已自动切换 $targetLabel 重新加载")
                        },
                        reloadIfNotSwitched = true,
                    )
                }
                else -> startVerifyLoad(view)
            }
        }
    }

    enum class VerifyPageState { LOADING, READY, CONFIRMING, STALLED, MISMATCH }

    /**
     * 验证页当前状态，供界面决定显示原生加载/异常层还是露出 Gecko 页面。
     * 对齐 Fluxdo：默认由原生加载遮罩覆盖，只有探测到需要人工交互的 CF 挑战组件时才露出；
     * 非交互挑战自动通过或直接回源 404 时全程保持 LOADING，不露一帧 404 页面。
     * 未开始（IDLE）也返回 LOADING：进入验证页到 [beginInteractiveVerification] 生效之间不能露出上一轮的页面。
     */
    fun verifyPageState(): VerifyPageState = when {
        verifyPhase == VerifyPhase.DONE -> VerifyPageState.CONFIRMING
        verifyPhase != VerifyPhase.RUNNING -> VerifyPageState.LOADING
        verifyLoadFailed -> VerifyPageState.STALLED
        verifyOriginReachedAt != 0L -> VerifyPageState.LOADING
        // 挑战组件已在 DOM 里出现就可以让用户操作：CF 页面的第三方子资源（Turnstile 等）卡住时 onPageStop 迟迟不来，
        // 以前这里要求整页加载完成，结果挑战明明在却被判成"验证页面加载失败"。
        verificationNeedsInteraction && (verificationPageLoaded || verificationSawChallenge) -> VerifyPageState.READY
        !verificationPageLoaded && SystemClock.elapsedRealtime() - verificationStartedAt > VERIFY_STALL_MS -> {
            if (!verifyStallLogged) {
                verifyStallLogged = true
                if (verifyStallReason == null) {
                    verifyStallReason = "验证页面超过 ${VERIFY_STALL_MS / 1_000L} 秒仍未加载完成，请检查网络或切换代理后重试"
                }
                val view = mainGeckoView
                val bridge = view?.let { geckoBridges[it] }
                diagnostics.log(
                    "验证页 ${VERIFY_STALL_MS / 1_000L}s 内未加载完成: 脚本桥=${bridge != null} " +
                        "桥已连接=${bridge?.isConnected() == true} 已见挑战=$verificationSawChallenge " +
                        "需交互=$verificationNeedsInteraction",
                )
            }
            VerifyPageState.STALLED
        }
        else -> VerifyPageState.LOADING
    }

    /** Gecko 页面此刻是否正显示活跃的 CF 挑战组件（用户可能正在操作），此时不对 CF 发旁路探测。 */
    fun isVerifyChallengeActive(): Boolean =
        verifyPhase == VerifyPhase.RUNNING && !verifyLoadFailed && verifyOriginReachedAt == 0L && activeChallengeDetectedAt != 0L

    /**
     * App 自己的请求通道已不再被挑战（开了代理、换了网络）时直接收口验证。
     * 此时 Gecko 页面可能停在回源 404 或加载失败上，既等不到新凭据也看不到挑战标记。
     */
    fun finishVerifyForAppPath(): Boolean {
        if (verifyPhase != VerifyPhase.RUNNING || isVerifyChallengeActive() || TopicRepository.isRateLimitCoolingDown()) return false
        verifyProbeJob?.cancel()
        verificationClearance = null
        verificationClearanceUserAgent = null
        verificationClearanceExpiresAtMs = 0L
        return finishVerify(null, "App 请求通道已不被 Cloudflare 挑战")
    }

    /** 验证通过离开验证页后复位状态并清理残留 /challenge DOM，保持离屏 Gecko 会话干净待命。 */
    fun onInteractiveVerificationExited() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch(Dispatchers.Main) { onInteractiveVerificationExited() }
            return
        }
        if (verifyPhase == VerifyPhase.RUNNING) return
        verifyLoopReloadJob?.cancel()
        verifyLoopReloadJob = null
        verifyProxyRetryJob?.cancel()
        verifyProxyRetryJob = null
        verifyProbeJob?.cancel()
        verifyProbeJob = null
        verifyPhase = VerifyPhase.IDLE
        verificationClearance = null
        verificationClearanceUserAgent = null
        verificationClearanceExpiresAtMs = 0L
        verifyLoadErrorDohSwitchCount = 0
        verifyLoadErrorProxyFallbackTried = false
        resetVerifyPageFlags()
        resetPreclearanceState()
        mainGeckoView?.let { view ->
            view.alpha = 1f
            geckoBridges[view]?.let { bridge ->
                scope.launch(Dispatchers.Main) { runCatching { bridge.stopPreclearanceAssist() } }
            }
        }
        mainGeckoSession?.takeIf { it.isOpen() }?.let { session ->
            runCatching {
                session.stop()
                session.loadUri("about:blank")
            }
        }
    }

    /** 验证页加载异常：Gecko 主框架报错，或打开后 [VERIFY_STALL_MS] 内一页都没加载完。 */
    fun isVerificationPageStalled(): Boolean = verifyPageState() == VerifyPageState.STALLED

    fun verifyStallReason(): String? = verifyStallReason

    /** 验证页已收口（取得新凭据，或已回源但等不到新凭据）。凭据是否真能用由上层用 OkHttp 复核。 */
    fun interactiveVerificationComplete(): Boolean = verifyPhase == VerifyPhase.DONE

    fun canReconfirmVerification(): Boolean =
        verifyPhase == VerifyPhase.DONE && mainGeckoUserAgent != null &&
            mainGeckoUserAgent == store.userAgentOrNull() && currentCfClearance() != null

    /**
     * 用户放弃验证时：若没拿到新 clearance，就把进入验证前的那枚回填。
     * beginInteractiveVerification 为检测换发会先删掉旧 clearance，验证页又打不开（DoH 直连）时
     * 直接返回会让后续 GET 也失去凭据。
     */
    suspend fun restoreClearanceIfVerificationAbandoned() = withContext(Dispatchers.Main) {
        val previous = verificationClearance?.takeIf { it.isNotBlank() } ?: return@withContext
        val previousUserAgent = verificationClearanceUserAgent
        val previousExpiresAtMs = verificationClearanceExpiresAtMs
        verificationClearance = null
        verificationClearanceUserAgent = null
        verificationClearanceExpiresAtMs = 0L
        val nowMs = System.currentTimeMillis()
        if (previousExpiresAtMs in 1L..nowMs) {
            diagnostics.log("验证已取消，进入验证前的 cf_clearance(指纹 ${NetDiagnostics.fingerprint(previous)}) 已自然过期，不回填")
            return@withContext
        }
        val current = store.syncFromWebView()[Config.CF_CLEARANCE_COOKIE]
        if (!current.isNullOrBlank()) return@withContext
        // 只回填仍然可用的值：已在当前网络撞过挑战或已永久作废的不回填（也不洗白判废记录），
        // CookieManager 里还留着同值时也不再写第二份副本。
        if (store.isClearanceChallenged(previous)) {
            diagnostics.log("验证已取消，进入验证前的 cf_clearance(指纹 ${NetDiagnostics.fingerprint(previous)}) 已判废，不回填")
            return@withContext
        }
        val manager = CookieManager.getInstance()
        if (previous in cfClearanceValues(manager.getCookie(Config.BASE_URL))) return@withContext
        if (previousUserAgent != store.userAgentOrNull()) {
            diagnostics.log("验证已取消，旧 cf_clearance 的浏览器标识已变化，不回填不匹配的安全凭据")
            return@withContext
        }
        val maxAgeSec = if (previousExpiresAtMs > nowMs) {
            ((previousExpiresAtMs - nowMs + 999L) / 1_000L).coerceIn(1L, MAX_CF_CLEARANCE_MAX_AGE_SEC)
        } else {
            FALLBACK_CF_CLEARANCE_MAX_AGE_SEC
        }
        manager.setCookie(
            Config.BASE_URL,
            "${Config.CF_CLEARANCE_COOKIE}=$previous; Domain=.${Config.HOST}; Path=/; Secure; HttpOnly; SameSite=None; Max-Age=$maxAgeSec",
        )
        manager.flush()
        diagnostics.log("验证已取消，回填进入验证前的 cf_clearance(指纹 ${NetDiagnostics.fingerprint(previous)}, ttl=${maxAgeSec}s)")
    }

    /** [completeVerification] 为 false 时由调用方在回填旧票后自行解除主站冻结。 */
    suspend fun stopSessionRequests(completeVerification: Boolean = true) = withContext(Dispatchers.Main) {
        try {
            cancelCaptchaLogin()
            pending.values.forEach { it.cancel(CancellationException("会话已切换")) }
            pending.clear()
            probeRequests.values.forEach { it.cancel(CancellationException("会话已切换")) }
            probeRequests.clear()
            verifyPhase = VerifyPhase.IDLE
            verifyProbeJob?.cancel()
            verifyProbeJob = null
            verifyLoopReloadJob?.cancel()
            verifyLoopReloadJob = null
            verifyProxyRetryJob?.cancel()
            verifyProxyRetryJob = null
            promotableCleanupJob?.cancel()
            promotableCleanupJob = null
            networkSwitchTurnstileJob?.cancel()
            networkSwitchTurnstileJob = null
            silentMainActive = false
            lightweightTurnstileActive = false
            resetSilentMainFlags()
            resetPreclearanceState()
            clearPromotableChallenge(unloadSession = false)
            _silentVerifyUiState.value = SilentVerifyUiState()
            verifyDohSwitchInProgress = false
            verifyAutoSwitchedGeneration = -1L
            verifyLoadErrorDohSwitchCount = 0
            verifyLoadErrorProxyFallbackTried = false
            lastVerifyLoadErrorDohSwitchable = false
            prewarmJob?.cancel()
            prewarmJob = null
            resetVerifyPageFlags()
            mainGeckoSession?.let { session ->
                session.stop()
                session.loadUri("about:blank")
            }
            challengeOriginReached = false
            webViewInstance?.let { view ->
                view.alpha = 1f
                view.stopLoading()
                view.loadUrl("about:blank")
            }
        } finally {
            verifyPhase = VerifyPhase.IDLE
            endLoginClearanceRecovery()
            if (completeVerification) store.completeVerification()
        }
    }

    /**
     * 静默重验证:在 WebView 里重新加载首页,等待挑战自动通过,并把最新 Cookie 同步回加密存储。
     * 超时返回 false,由调用方决定是否转入可见的交互验证。
     */
    /** 当前 WebView 里是否已有 cf_clearance。 */
    suspend fun hasCfClearance(): Boolean = withContext(Dispatchers.Main) { currentHealthyCfClearance() != null }

    /**
     * 没有 cf_clearance 时，在隐藏 WebView 里静默打开 /challenge 换取一枚。已有则直接返回 true。
     *
     * cf_clearance 只在真正通过一次挑战后签发。网页授权在外部浏览器完成，凭据带不进 App，
     * 兑换阶段的几个 GET 又不会被挑战，于是登录成功却始终没有 cf_clearance，第一个 POST 必然撞写规则。
     * 首页通常不被挑战，加载首页拿不到凭据；/challenge 是站点专用验证入口，必定触发挑战，
     * 非交互挑战会在这里自动通过并签发凭据。
     */
    suspend fun ensureCfClearance(reason: String, timeoutMs: Long = Config.CHALLENGE_TIMEOUT_MS): Boolean =
        solveMutex.withLock {
            if (hasCfClearance() || challengeOriginReached) return@withLock true
            acquireCfClearanceLocked(reason, timeoutMs)
        }

    /** 调用方必须已持有 [solveMutex]。 */
    private suspend fun acquireCfClearanceLocked(
        reason: String,
        timeoutMs: Long = Config.CHALLENGE_TIMEOUT_MS,
        targetUrl: String? = null,
    ): Boolean {
        val recoveryId = store.beginClearanceRecovery()
        return try {
            acquireCfClearanceInRecoveryInternal(
                reason = reason,
                timeoutMs = timeoutMs,
                targetUrl = targetUrl,
                captureExternalStream = false,
            ).cleared
        } finally {
            store.endClearanceRecovery(recoveryId)
        }
    }

    private suspend fun acquireCfClearanceInRecoveryInternal(
        reason: String,
        timeoutMs: Long,
        targetUrl: String? = null,
        captureExternalStream: Boolean = false,
        onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
        onClearanceSettled: (() -> Unit)? = null,
    ): AttachmentPrewarmResult {
        if (verifyPhase == VerifyPhase.RUNNING) {
            // 与验证页共用 Gecko Cookie 库，这里清 Cookie 会把用户正在过的挑战清掉
            diagnostics.log("静默补签让位: 验证页正在进行 ($reason)")
            lastSilentOutcome = SilentOutcome.CHALLENGE
            return AttachmentPrewarmResult(cleared = false)
        }
        withContext(Dispatchers.Main) {
            verifyProbeJob?.cancel()
            verifyProbeJob = null
        }
        val startedAt = SystemClock.elapsedRealtime()
        val startedRouteEpoch = switchRouteEpochCounter.get()
        val context = attachedActivityContext ?: appContext
        val loadTargetUrl = targetUrl?.takeIf {
            val parsed = runCatching { Uri.parse(it) }.getOrNull()
            val host = parsed?.host?.lowercase()?.trimEnd('.').orEmpty()
            parsed?.scheme == "https" && (
                host == Config.HOST || host.endsWith(".${Config.HOST}") ||
                    host == "ldstatic.com" || host.endsWith(".ldstatic.com")
                )
        } ?: "${Config.BASE_URL}$CF_CHALLENGE_PATH"
        val isTargetSpecific = loadTargetUrl != "${Config.BASE_URL}$CF_CHALLENGE_PATH"
        diagnostics.log(
            "静默补签 cf_clearance 开始: $reason target=${GeckoManager.diagnosticUrl(loadTargetUrl)} (${GeckoManager.runtimeNetworkSummary(context)})",
        )
        val generation = store.sessionGeneration

        val staleClearances = withContext(Dispatchers.Main) { store.cfClearancesForVerification() }.toMutableSet()
        staleClearances.addAll(GeckoManager.liveCfClearances(context))
        diagnostics.log("静默补签基线: 排除 ${staleClearances.size} 枚旧凭据，其中已判废 ${staleClearances.count(store::isClearanceChallenged)} 枚")
        if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
        if (verifyPhase == VerifyPhase.RUNNING) {
            lastSilentOutcome = SilentOutcome.CHALLENGE
            return AttachmentPrewarmResult(cleared = false)
        }
        val authInProgress = withContext(Dispatchers.Main) { authGeckoView != null }
        val inAppGeckoActive = org.linuxdo.android.data.ApiQuotaPool.sinceInAppBrowserClosedMs() == 0L
        if (authInProgress) {
            // 登录 Gecko 正在用同一 Cookie 库，整站清理会打断登录会话，仅通过认证桥定点清除 cf_clearance
            diagnostics.log("静默补签: 登录页正在进行，仅定点清理 cf_clearance 并按旧值基线判定")
            withContext(Dispatchers.Main) {
                runCatching { authGeckoView?.let { geckoBridges[it] }?.clearCfClearance() }
            }
        } else if (isTargetSpecific) {
            // 访问附件等受保护目标 URL 时保留主站会话 Cookie，仅清旧 cf_clearance 触发该 URL 的质询。
            val sessionCookies = withContext(Dispatchers.Main) { store.syncFromWebView() }
            if (GeckoAuthBridge.prepareTargetChallengeCookies(context, sessionCookies)) {
                diagnostics.log("静默补签: 已同步主站会话 Cookie 并定点清理旧 cf_clearance（保留信誉 Cookie）")
            } else {
                val fallbackCleared = GeckoManager.clearCfClearanceOnly(context)
                diagnostics.log(
                    "静默补签: 定点准备目标会话 Cookie 失败，回退定点清理 cf_clearance=${if (fallbackCleared) "成功" else "失败(按旧值基线判定)"}",
                )
            }
        } else if (inAppGeckoActive) {
            if (GeckoManager.clearCfClearanceOnly(context, stripAuthCookies = false)) {
                diagnostics.log("静默补签: 内置网页活动期间仅定点清理 Gecko 旧 cf_clearance（保留内置网页登录态与信誉 Cookie）")
            } else {
                diagnostics.log("静默补签: 内置网页活动期间定点清理 Gecko 旧 cf_clearance 失败，仅按旧值基线判定")
            }
        } else if (GeckoManager.clearCfClearanceOnly(context, stripAuthCookies = true)) {
            diagnostics.log("静默补签: 已定点清理 Gecko 旧 cf_clearance 并隔离登录态（保留 __cf_bm/_cfuvid 信誉 Cookie）")
        } else {
            diagnostics.log("静默补签: 定点清理 Gecko 旧 cf_clearance 失败，仅按旧值基线判定")
        }

        val attachedMainView = withContext(Dispatchers.Main) {
            if (!isTargetSpecific && !captureExternalStream && authGeckoView == null) mainGeckoView else null
        }
        if (attachedMainView != null) {
            mainGeckoInitJob?.let { initJob ->
                withTimeoutOrNull(2_500L) { initJob.join() }
            }
            val confirmedView = withContext(Dispatchers.Main) {
                if (!isTargetSpecific && !captureExternalStream && authGeckoView == null &&
                    verifyPhase != VerifyPhase.RUNNING && mainGeckoView === attachedMainView
                ) attachedMainView else null
            }
            if (confirmedView != null) {
                return acquireCfClearanceOnMainGeckoViewLocked(
                    view = confirmedView,
                    context = context,
                    reason = reason,
                    timeoutMs = timeoutMs,
                    loadTargetUrl = loadTargetUrl,
                    staleClearances = staleClearances,
                    startedAt = startedAt,
                    generation = generation,
                    startedRouteEpoch = startedRouteEpoch,
                )
            }
        }

        var headlessLoadFailed = false
        var headlessInChallengePage = false
        var headlessFinishedAt = 0L
        var externalResponseReceived = false
        var externalResolvedUrl: String? = null
        var externalContentType: String? = null
        var externalContentDisposition: String? = null
        var externalTempFile: java.io.File? = null
        var externalDownloadJob: Job? = null
        val headlessSession = withContext(Dispatchers.Main) {
            if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
            if (verifyPhase == VerifyPhase.RUNNING) return@withContext null
            org.linuxdo.android.net.gecko.GeckoManager.createChallengeSession(
                context = context,
                onLocationChanged = { url ->
                    headlessFinishedAt = 0L
                    diagnostics.log("Headless GeckoSession 导航: ${GeckoManager.diagnosticUrl(url)}")
                },
                onPageStarted = { _ ->
                    headlessFinishedAt = 0L
                },
                onTitleChanged = { title ->
                    val trimmed = title.trim()
                    if (HEADLESS_CHALLENGE_TITLE_REGEX.containsMatchIn(trimmed)) {
                        headlessInChallengePage = true
                        headlessFinishedAt = 0L
                    } else if (trimmed.isNotBlank()) {
                        headlessInChallengePage = false
                    }
                },
                onPageFinished = { url ->
                    if (!headlessInChallengePage && headlessFinishedAt == 0L) {
                        headlessFinishedAt = SystemClock.elapsedRealtime()
                    }
                    diagnostics.log("Headless GeckoSession 完成: ${GeckoManager.diagnosticUrl(url)}")
                },
                onExternalResponse = { response ->
                    val respStatus = response.statusCode
                    val respUri = response.uri?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    val headerType = response.headers.entries
                        .firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value
                    val headerDisp = response.headers.entries
                        .firstOrNull { it.key.equals("content-disposition", ignoreCase = true) }?.value
                    if (respStatus in 200..399) {
                        externalResponseReceived = true
                        headlessLoadFailed = false
                        headlessInChallengePage = false
                        if (headlessFinishedAt == 0L) headlessFinishedAt = SystemClock.elapsedRealtime()
                        if (!respUri.isNullOrBlank()) externalResolvedUrl = respUri
                        externalContentType = headerType
                        externalContentDisposition = headerDisp
                        val stream = if (captureExternalStream && respStatus in 200..299) response.body else null
                        val headerLen = response.headers.entries
                            .firstOrNull { it.key.equals("content-length", ignoreCase = true) }
                            ?.value?.trim()?.toLongOrNull() ?: -1L
                        if (stream != null && externalDownloadJob == null) {
                            runCatching { response.setReadTimeoutMillis(30_000L) }
                            externalDownloadJob = scope.launch(Dispatchers.IO) {
                                var tmp: java.io.File? = null
                                try {
                                    tmp = java.io.File.createTempFile("gecko_attachment_", ".tmp", context.cacheDir)
                                    val buffer = ByteArray(32 * 1024)
                                    var copied = 0L
                                    var lastNotifyAt = 0L
                                    onProgress?.invoke(0L, headerLen)
                                    stream.use { input ->
                                        tmp.outputStream().use { out ->
                                            while (true) {
                                                currentCoroutineContext().ensureActive()
                                                val read = input.read(buffer)
                                                if (read < 0) break
                                                if (read == 0) continue
                                                out.write(buffer, 0, read)
                                                copied += read
                                                val now = SystemClock.elapsedRealtime()
                                                if (now - lastNotifyAt >= 80L) {
                                                    lastNotifyAt = now
                                                    onProgress?.invoke(copied, headerLen)
                                                }
                                            }
                                            out.flush()
                                        }
                                    }
                                    onProgress?.invoke(copied, if (headerLen > 0L) headerLen else copied)
                                    externalTempFile = tmp
                                    diagnostics.log("Headless GeckoSession 已流式接收附件: ${tmp.length()} bytes")
                                } catch (cancelled: CancellationException) {
                                    runCatching { tmp?.delete() }
                                    throw cancelled
                                } catch (error: Exception) {
                                    runCatching { tmp?.delete() }
                                    diagnostics.log("Headless GeckoSession 流式读取附件失败: ${error.message}")
                                }
                            }
                        } else {
                            runCatching { response.body?.close() }
                        }
                    } else {
                        runCatching { response.body?.close() }
                    }
                },
                onPageError = { url, error ->
                    if (!externalResponseReceived) {
                        headlessLoadFailed = true
                    }
                    diagnostics.log("Headless GeckoSession 加载失败 [${error.category}/${error.code}]: ${GeckoManager.diagnosticUrl(url)}")
                },
                onDiagnostic = { message ->
                    diagnostics.log("Headless GeckoSession $message")
                },
            )
        } ?: run {
            lastSilentOutcome = SilentOutcome.CHALLENGE
            return AttachmentPrewarmResult(cleared = false)
        }

        // 静默等待使用有限预算，主框架失败立即返回；挑战页 JS 验证期间保持 active 并避免 5.5s 提前掐断。
        val effectiveTimeoutMs = if (isTargetSpecific) {
            maxOf(timeoutMs, 15_000L)
        } else {
            timeoutMs.coerceAtMost(HEADLESS_REVALIDATE_MAX_MS)
        }
        val deadline = startedAt + effectiveTimeoutMs
        var candidateClearance: String? = null
        var candidateStableSince = 0L
        var clearanceAdoptedAt = 0L
        var outcome = SilentOutcome.TIMEOUT
        val startedNetworkEpoch = TopicRepository.currentGetRevalidateCooldownEpoch()
        try {
            withContext(Dispatchers.Main) {
                headlessSession.setActive(true)
                synchronizeGeckoUserAgent(headlessSession, "静默补签") {
                    generation == store.sessionGeneration && !store.sessionChanging && verifyPhase != VerifyPhase.RUNNING
                }
                if (SystemClock.elapsedRealtime() < deadline) {
                    headlessSession.loadUri(loadTargetUrl)
                }
            }
            val headlessStartedEpochMs = System.currentTimeMillis() - 1_000L
            while (SystemClock.elapsedRealtime() < deadline) {
                delay(POLL_INTERVAL_MS)
                if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
                if (verifyPhase == VerifyPhase.RUNNING) {
                    outcome = SilentOutcome.CHALLENGE
                    break
                }
                if (clearanceAdoptedAt == 0L) {
                    val snapshot = GeckoManager.liveChallengeSnapshot(context)
                    val candidates = snapshot.clearances
                    val rejected = candidates.filter(store::isClearanceChallenged)
                    if (staleClearances.addAll(rejected)) {
                        diagnostics.logThrottled("silent-rejected-clearance", "静默补签忽略已判废凭据，继续等待新值")
                    }
                    val clearance = selectFreshCfClearance(candidates, staleClearances)
                    val now = SystemClock.elapsedRealtime()
                    if (clearance != null) {
                        if (clearance != candidateClearance) {
                            candidateClearance = clearance
                            candidateStableSince = now
                        }
                        val settledMs = now - candidateStableSince
                        val hasHint = snapshot.challengeCompletedAtMs >= headlessStartedEpochMs || !headlessInChallengePage
                        val settled = captureExternalStream || (hasHint && settledMs >= CF_SETTLE_DELAY_MS)
                        if (settled) {
                            val adopted = withContext(Dispatchers.Main) {
                                if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
                                if (verifyPhase == VerifyPhase.RUNNING || store.isClearanceChallenged(clearance)) {
                                    false
                                } else {
                                    val clearanceExpiresAtMs = snapshot.clearanceExpiriesMs[clearance]?.takeIf { it > 0L }
                                    adoptGeckoClearance(
                                        clearance,
                                        expiresAtMs = clearanceExpiresAtMs,
                                        clearedRouteEpoch = startedRouteEpoch,
                                    )
                                    val active = currentCfClearance()
                                    if (active == clearance) {
                                        true
                                    } else {
                                        staleClearances.add(clearance)
                                        diagnostics.logThrottled(
                                            "silent-adopt-shadowed",
                                            "静默补签候选凭据 ${clearanceFingerprint(clearance)} 未成为当前权威值(当前=${clearanceFingerprint(active)})",
                                        )
                                        false
                                    }
                                }
                            }
                            if (adopted) {
                                onClearanceSettled?.invoke()
                                diagnostics.log("Headless GeckoSession 静默补签成功取得 cf_clearance (稳定 ${settledMs}ms): ${clearanceFingerprint(clearance)}")
                                if (!captureExternalStream || externalResponseReceived) {
                                    outcome = SilentOutcome.CLEARED
                                    break
                                }
                                clearanceAdoptedAt = SystemClock.elapsedRealtime()
                            }
                        }
                    } else {
                        candidateClearance = null
                        candidateStableSince = 0L
                    }
                }
                if (captureExternalStream && externalResponseReceived) {
                    diagnostics.log("Headless GeckoSession 已直连取得附件响应，结束等待并完成下载流")
                    outcome = SilentOutcome.CLEARED
                    break
                }
                if (clearanceAdoptedAt > 0L && SystemClock.elapsedRealtime() - clearanceAdoptedAt >= 4_000L) {
                    diagnostics.log("Headless GeckoSession 已取得 cf_clearance 且附件重定向等待结束，交由上层继续下载")
                    outcome = SilentOutcome.CLEARED
                    break
                }
                if (headlessLoadFailed) {
                    if (clearanceAdoptedAt > 0L) {
                        outcome = SilentOutcome.CLEARED
                    } else {
                        outcome = SilentOutcome.UNREACHABLE
                    }
                    break
                }
                val finishedAt = headlessFinishedAt
                if (clearanceAdoptedAt == 0L && !headlessInChallengePage && finishedAt > 0L &&
                    SystemClock.elapsedRealtime() - finishedAt >= HEADLESS_LOADED_WAIT_MS
                ) {
                    diagnostics.log("静默补签页面加载后的等待预算耗尽，尚未取得新凭据，未确认是否需要交互；交由可见验证页继续处理")
                    outcome = SilentOutcome.TIMEOUT
                    break
                }
            }
            if (outcome != SilentOutcome.CLEARED && clearanceAdoptedAt > 0L) {
                outcome = SilentOutcome.CLEARED
            }
            if (outcome == SilentOutcome.TIMEOUT && headlessInChallengePage && !isTargetSpecific &&
                startedNetworkEpoch == TopicRepository.currentGetRevalidateCooldownEpoch()
            ) {
                // 超时时仍停在挑战页：Cloudflare 要求人工点选，同一网络代次内再静默跑也是白等
                interactiveChallengeSeenAt = SystemClock.elapsedRealtime()
                interactiveChallengeNetworkGeneration = networkGenerationProvider?.invoke() ?: -1L
            }
            if (outcome == SilentOutcome.CLEARED && captureExternalStream) {
                // 若在刚收割到 cf_clearance 后还未来得及记录 Cookie 或流尚在写入，补做一次同步与等待
                val extraSnapshot = runCatching { GeckoManager.liveChallengeSnapshot(context) }
                    .getOrDefault(GeckoManager.LiveChallengeSnapshot(emptySet()))
                selectFreshCfClearance(extraSnapshot.clearances, staleClearances)?.let { fresh ->
                    val freshExp = extraSnapshot.clearanceExpiriesMs[fresh]?.takeIf { it > 0L }
                    withContext(Dispatchers.Main) {
                        if (generation == store.sessionGeneration && !store.sessionChanging && !store.isClearanceChallenged(fresh)) {
                            adoptGeckoClearance(
                                fresh,
                                expiresAtMs = freshExp,
                                clearedRouteEpoch = startedRouteEpoch,
                            )
                        }
                    }
                }
                onClearanceSettled?.invoke()
                withTimeoutOrNull(60_000L) {
                    externalDownloadJob?.join()
                }
            }
        } catch (cancelled: CancellationException) {
            diagnostics.log("[诊断] 静默补签 cf_clearance 被取消(+${SystemClock.elapsedRealtime() - startedAt}ms)")
            throw cancelled
        } catch (error: Exception) {
            diagnostics.log("静默安全验证准备失败: ${error.javaClass.simpleName}")
            outcome = SilentOutcome.UNREACHABLE
        } finally {
            if (outcome != SilentOutcome.CLEARED) {
                externalDownloadJob?.cancel()
                runCatching { externalTempFile?.delete() }
                externalTempFile = null
            }
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                runCatching { headlessSession.setActive(false) }
                headlessSession.close()
            }
        }
        lastSilentOutcome = outcome
        val cleared = outcome == SilentOutcome.CLEARED
        if (cleared) {
            lastClearedAtElapsed = SystemClock.elapsedRealtime()
            lastClearedNetGen = networkGenerationProvider?.invoke() ?: -1L
            lastClearedRouteEpoch = startedRouteEpoch
        }
        diagnostics.log(
            "静默补签 cf_clearance ${if (cleared) "成功" else "未通过(${outcome.name})"}" +
                " 耗时=${SystemClock.elapsedRealtime() - startedAt}ms",
        )
        return AttachmentPrewarmResult(
            cleared = cleared,
            resolvedUrl = externalResolvedUrl,
            tempFile = externalTempFile,
            contentType = externalContentType,
            contentDisposition = externalContentDisposition,
        )
    }

    /**
     * 复用已挂载真实视口的离屏 [mainGeckoView] 静默加载 `/challenge`：
     * 1. 通过真实视口与扩展桥提供完整 DOM / XHR 完成信号与 1.5s 凭据稳定窗口；
     * 2. 若确认需要人工点选或遇在途升格，直接保留实时页面供 [beginInteractiveVerification] 原地切到前台，避免发第二次 `/challenge`。
     */
    private suspend fun acquireCfClearanceOnMainGeckoViewLocked(
        view: GeckoView,
        context: Context,
        reason: String,
        timeoutMs: Long,
        loadTargetUrl: String,
        staleClearances: MutableSet<String>,
        startedAt: Long,
        generation: Long,
        startedRouteEpoch: Long = switchRouteEpochCounter.get(),
    ): AttachmentPrewarmResult {
        val hasPublicSitekey = store.getPublicTurnstileSitekey() != null
        val maxSilentMs = if (hasPublicSitekey) PRECLEARANCE_SILENT_MAX_MS else OFFSCREEN_SILENT_MAX_MS
        var deadline = startedAt + timeoutMs.coerceAtMost(maxSilentMs)
        var hardDeadline = startedAt + PRECLEARANCE_SILENT_MAX_MS + PRECLEARANCE_TOKEN_GRACE_MS + 500L
        val loadStartedEpochMs = System.currentTimeMillis() - 500L
        var promotedInFlight = false
        var parkedForManualPromotion = false
        var timedOutDiscardForFreshRetry = false
        var interactiveDetectedEarly = false
        var outcome = SilentOutcome.TIMEOUT
        var challengeFirstSeenAt = 0L
        var candidateClearance: String? = null
        var candidateStableSince = 0L
        var quietRounds = 0
        var silentDohRetried = false
        var attemptStartedAt = startedAt
        val startedNetworkEpoch = TopicRepository.currentGetRevalidateCooldownEpoch()

        try {
            val aliveSession = ensureMainGeckoSessionAlive(view, context)
                ?: throw IllegalStateException("mainGeckoSession unavailable")
            val earlyPromoted = withContext(Dispatchers.Main) {
                if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
                if (verifyPhase == VerifyPhase.RUNNING) return@withContext true
                clearPromotableChallenge(unloadSession = false)
                resetSilentMainFlags()
                resetPreclearanceState()
                silentMainStaleClearances = staleClearances.toSet()
                lightweightTurnstileActive = false
                silentMainActive = true
                view.alpha = 1f
                _silentVerifyUiState.value = SilentVerifyUiState(
                    phase = SilentVerifyPhase.VERIFYING,
                    startedAtElapsed = startedAt,
                    promotableReady = true,
                    reason = reason,
                )
                val session = view.session?.takeIf { it === aliveSession && it.isOpen() }
                    ?: throw IllegalStateException("mainGeckoSession unavailable")
                session.setActive(true)
                synchronizeGeckoUserAgent(session, "静默补签(离屏真实视口)") {
                    generation == store.sessionGeneration && !store.sessionChanging && verifyPhase != VerifyPhase.RUNNING
                }
                if (verifyPhase == VerifyPhase.RUNNING) return@withContext true
                if (SystemClock.elapsedRealtime() < deadline) {
                    diagnostics.log(
                        "离屏 GeckoView 静默补签开始: $reason target=${GeckoManager.diagnosticUrl(loadTargetUrl)} " +
                            "(${GeckoManager.runtimeNetworkSummary(context)})",
                    )
                    attemptStartedAt = SystemClock.elapsedRealtime()
                    session.stop()
                    session.loadUri(loadTargetUrl)
                }
                false
            }
            if (earlyPromoted) {
                promotedInFlight = true
                outcome = SilentOutcome.CHALLENGE
            } else while (SystemClock.elapsedRealtime() < deadline) {
                delay(VERIFY_PROBE_INTERVAL_MS)
                if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
                if (verifyPhase == VerifyPhase.RUNNING) {
                    promotedInFlight = true
                    outcome = SilentOutcome.CHALLENGE
                    break
                }
                if (mainGeckoView !== view) {
                    outcome = SilentOutcome.UNREACHABLE
                    break
                }
                if (silentMainLoadFailed) {
                    if (!silentDohRetried &&
                        isDohSwitchableLoadError(silentMainLoadErrorCode) &&
                        onVerifyLoadErrorSwitchDoh != null
                    ) {
                        silentDohRetried = true
                        val errCat = silentMainLoadErrorCategory
                        val errCode = silentMainLoadErrorCode
                        val switched = withContext(Dispatchers.IO) {
                            onVerifyLoadErrorSwitchDoh?.invoke("离屏静默加载失败 [$errCat/$errCode]")
                        }
                        if (switched != null) {
                            diagnostics.log("离屏静默遇连接异常 [$errCat/$errCode]，已切换 DoH「${switched.first}」重试")
                            val nowAfterSwitch = SystemClock.elapsedRealtime()
                            deadline = maxOf(deadline + OFFSCREEN_DOH_RETRY_EXTEND_MS, nowAfterSwitch + 14_000L)
                            hardDeadline = maxOf(hardDeadline, deadline + PRECLEARANCE_TOKEN_GRACE_MS + 500L)
                            delay(VERIFY_RETRY_DOH_SWITCH_DELAY_MS)
                            val retrySession = ensureMainGeckoSessionAlive(view, context)
                            val relaunched = withContext(Dispatchers.Main) {
                                if (generation != store.sessionGeneration || store.sessionChanging) {
                                    throw CancellationException("会话已切换")
                                }
                                if (verifyPhase == VerifyPhase.RUNNING) {
                                    promotedInFlight = true
                                    false
                                } else if (mainGeckoView !== view || retrySession == null || !retrySession.isOpen()) {
                                    false
                                } else {
                                    runCatching { geckoBridges[view]?.stopPreclearanceAssist() }
                                    resetSilentMainFlags()
                                    resetPreclearanceState()
                                    silentMainStaleClearances = staleClearances.toSet()
                                    lightweightTurnstileActive = false
                                    silentMainActive = true
                                    challengeFirstSeenAt = 0L
                                    candidateClearance = null
                                    candidateStableSince = 0L
                                    quietRounds = 0
                                    attemptStartedAt = SystemClock.elapsedRealtime()
                                    retrySession.setActive(true)
                                    retrySession.stop()
                                    retrySession.loadUri(loadTargetUrl)
                                    true
                                }
                            }
                            if (promotedInFlight) {
                                outcome = SilentOutcome.CHALLENGE
                                break
                            }
                            if (!relaunched) {
                                outcome = SilentOutcome.UNREACHABLE
                                break
                            }
                            continue
                        }
                    }
                    outcome = SilentOutcome.UNREACHABLE
                    break
                }

                val now = SystemClock.elapsedRealtime()
                val bridgeEntry = withContext(Dispatchers.Main) {
                    if (mainGeckoView === view && verifyPhase != VerifyPhase.RUNNING) {
                        readVerifyGeckoClearanceWithExpiry(view, staleClearances)?.takeIf { it.first !in staleClearances }
                    } else null
                }
                val liveSnapshot = GeckoManager.liveChallengeSnapshot(context)
                val rejected = liveSnapshot.clearances.filter(store::isClearanceChallenged)
                if (staleClearances.addAll(rejected)) {
                    silentMainStaleClearances = staleClearances.toSet()
                    diagnostics.logThrottled("silent-rejected-clearance", "离屏静默补签忽略已判废凭据，继续等待新值")
                }
                val fresh = bridgeEntry?.first ?: selectFreshCfClearance(liveSnapshot.clearances, staleClearances)
                val freshExpiresAtMs = if (fresh != null) {
                    val fromBridge = bridgeEntry?.takeIf { it.first == fresh }?.second ?: 0L
                    val fromSnapshot = liveSnapshot.clearanceExpiriesMs[fresh] ?: 0L
                    maxOf(fromBridge, fromSnapshot).takeIf { it > 0L }
                } else {
                    null
                }
                val markers = withContext(Dispatchers.Main) {
                    if (mainGeckoView === view && verifyPhase != VerifyPhase.RUNNING) probeGeckoMarkers(view) else null
                }
                if (verifyPhase == VerifyPhase.RUNNING) {
                    promotedInFlight = true
                    outcome = SilentOutcome.CHALLENGE
                    break
                }

                val originNotFound = markers?.get(MARKER_ORIGIN_NOT_FOUND) == true
                val challengeActive = (markers?.get(MARKER_CHALLENGE) == true && !originNotFound) ||
                    (markers == null && silentMainInChallengeTitle)
                if (challengeActive) {
                    silentMainSawChallenge = true
                    if (challengeFirstSeenAt == 0L) challengeFirstSeenAt = now
                    quietRounds = 0
                    if (markers != null &&
                        markers[MARKER_PRECLEARANCE_MOUNTED] == false &&
                        (preclearanceState == PreclearanceState.PENDING || preclearanceState == PreclearanceState.RENDERED) &&
                        preclearanceStartedAt > 0L &&
                        now - preclearanceStartedAt >= 1_500L &&
                        preclearanceInjections < MAX_PRECLEARANCE_INJECTIONS
                    ) {
                        withContext(Dispatchers.Main) {
                            if (preclearanceState == PreclearanceState.PENDING || preclearanceState == PreclearanceState.RENDERED) {
                                preclearanceAttemptedInCurrentDoc = false
                                preclearanceState = PreclearanceState.IDLE
                                preclearanceStartedAt = 0L
                                diagnostics.log("[Preclearance] 检测到挑战页 DOM 重绘丢失辅助组件，自动补注")
                            }
                        }
                    }
                    maybeInjectPreclearanceAssist(view, "离屏静默")
                } else if (markers != null || silentMainOriginReachedAt > 0L) {
                    quietRounds++
                }

                if ((preclearanceState == PreclearanceState.PENDING || preclearanceState == PreclearanceState.RENDERED) &&
                    preclearanceStartedAt > 0L
                ) {
                    val minPreclearanceDeadline = minOf(hardDeadline, preclearanceStartedAt + PRECLEARANCE_MIN_RENDER_BUDGET_MS)
                    if (deadline < minPreclearanceDeadline) {
                        deadline = minPreclearanceDeadline
                    }
                }

                val preclearanceHint = preclearanceTokenReceivedAt in startedAt..now
                if (preclearanceHint && deadline < now + PRECLEARANCE_TOKEN_GRACE_MS) {
                    deadline = minOf(hardDeadline, now + PRECLEARANCE_TOKEN_GRACE_MS)
                }

                if (fresh != null) {
                    if (fresh != candidateClearance) {
                        candidateClearance = fresh
                        candidateStableSince = now
                    }
                    val settledMs = now - candidateStableSince
                    val hasCompletionHint = liveSnapshot.challengeCompletedAtMs >= loadStartedEpochMs ||
                        originNotFound || silentMainOriginReachedAt > 0L ||
                        (markers != null && !challengeActive && quietRounds >= CF_QUIET_ROUNDS_REQUIRED)
                    val settled = if (preclearanceHint) {
                        settledMs >= CF_SETTLE_DELAY_MS
                    } else {
                        settledMs >= CF_ACTIVE_CHALLENGE_FALLBACK_SETTLE_MS || (
                            !challengeActive && (
                                (hasCompletionHint && settledMs >= CF_SETTLE_DELAY_MS) ||
                                    (markers != null && settledMs >= CF_UNCONFIRMED_SETTLE_MS)
                                )
                            )
                    }
                    if (settled) {
                        val adopted = withContext(Dispatchers.Main) {
                            if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
                            if (verifyPhase == VerifyPhase.RUNNING) {
                                promotedInFlight = true
                                false
                            } else if (store.isClearanceChallenged(fresh)) {
                                false
                            } else {
                                adoptGeckoClearance(
                                    fresh,
                                    expiresAtMs = freshExpiresAtMs,
                                    clearedRouteEpoch = startedRouteEpoch,
                                )
                                val active = currentCfClearance()
                                if (active == fresh) {
                                    true
                                } else {
                                    staleClearances.add(fresh)
                                    silentMainStaleClearances = staleClearances.toSet()
                                    false
                                }
                            }
                        }
                        if (promotedInFlight) {
                            outcome = SilentOutcome.CHALLENGE
                            break
                        }
                        if (adopted) {
                            diagnostics.log(
                                "离屏 GeckoView 静默补签成功取得 cf_clearance (稳定 ${settledMs}ms${if (preclearanceHint) ", Preclearance" else ""}): " +
                                    clearanceFingerprint(fresh),
                            )
                            outcome = SilentOutcome.CLEARED
                            break
                        }
                    }
                } else {
                    candidateClearance = null
                    candidateStableSince = 0L
                }

                val preclearanceRunning = preclearanceState == PreclearanceState.PENDING ||
                    preclearanceState == PreclearanceState.RENDERED ||
                    preclearanceState == PreclearanceState.TOKEN
                val interactiveGraceMs = if (preclearanceState == PreclearanceState.STOPPED) {
                    SILENT_INTERACTIVE_AFTER_PRECLEARANCE_STOP_MS
                } else {
                    SILENT_INTERACTIVE_GRACE_MS
                }
                if (fresh == null &&
                    !silentDohRetried &&
                    onVerifyLoadErrorSwitchDoh != null &&
                    preclearanceTokenReceivedAt == 0L &&
                    !preclearanceInteractiveRequested &&
                    silentMainTurnstileSignal != "interactiveBegin"
                ) {
                    val silentStallReason = when {
                        silentMainUnsuccessfulStopAt >= attemptStartedAt + 1_500L &&
                            now - silentMainUnsuccessfulStopAt >= 1_500L &&
                            !originNotFound && silentMainOriginReachedAt == 0L ->
                            "加载异常中断(success=false)"
                        preclearanceTransientError ->
                            "Turnstile组件加载或执行异常"
                        (preclearanceState == PreclearanceState.PENDING || preclearanceState == PreclearanceState.RENDERED) &&
                            preclearanceStartedAt > 0L &&
                            now - preclearanceStartedAt >= OFFSCREEN_TURNSTILE_STALL_MS ->
                            "Turnstile挂载超${OFFSCREEN_TURNSTILE_STALL_MS / 1000L}s无回调"
                        preclearanceStartedAt == 0L && preclearanceState == PreclearanceState.IDLE &&
                            !originNotFound && silentMainOriginReachedAt == 0L &&
                            now - attemptStartedAt >= OFFSCREEN_TURNSTILE_STALL_MS &&
                            ((silentMainLastPageStartAt == 0L || now - silentMainLastPageStartAt >= 3_500L) ||
                                now - attemptStartedAt >= OFFSCREEN_TURNSTILE_STALL_MS + 6_000L) ->
                            "挑战页加载超${OFFSCREEN_TURNSTILE_STALL_MS / 1000L}s无进展"
                        challengeActive && !preclearanceRunning &&
                            challengeFirstSeenAt > 0L &&
                            now - challengeFirstSeenAt >= interactiveGraceMs ->
                            "挑战页超${interactiveGraceMs / 1000L}s未触发交互且未过盾"
                        else -> null
                    }
                    if (silentStallReason != null) {
                        silentDohRetried = true
                        val switched = withContext(Dispatchers.IO) {
                            onVerifyLoadErrorSwitchDoh?.invoke("离屏静默:$silentStallReason")
                        }
                        if (switched != null) {
                            diagnostics.log("离屏静默遇 $silentStallReason，已自动切换 DoH「${switched.first}」重载")
                            val nowAfterSwitch = SystemClock.elapsedRealtime()
                            deadline = maxOf(deadline + OFFSCREEN_DOH_RETRY_EXTEND_MS, nowAfterSwitch + 14_000L)
                            hardDeadline = maxOf(hardDeadline, deadline + PRECLEARANCE_TOKEN_GRACE_MS + 500L)
                            delay(VERIFY_RETRY_DOH_SWITCH_DELAY_MS)
                            val retrySession = ensureMainGeckoSessionAlive(view, context)
                            val relaunched = withContext(Dispatchers.Main) {
                                if (generation != store.sessionGeneration || store.sessionChanging) {
                                    throw CancellationException("会话已切换")
                                }
                                if (verifyPhase == VerifyPhase.RUNNING) {
                                    promotedInFlight = true
                                    false
                                } else if (mainGeckoView !== view || retrySession == null || !retrySession.isOpen()) {
                                    false
                                } else {
                                    runCatching { geckoBridges[view]?.stopPreclearanceAssist() }
                                    resetSilentMainFlags()
                                    resetPreclearanceState()
                                    silentMainStaleClearances = staleClearances.toSet()
                                    lightweightTurnstileActive = false
                                    silentMainActive = true
                                    challengeFirstSeenAt = 0L
                                    candidateClearance = null
                                    candidateStableSince = 0L
                                    quietRounds = 0
                                    attemptStartedAt = SystemClock.elapsedRealtime()
                                    retrySession.setActive(true)
                                    retrySession.stop()
                                    retrySession.loadUri(loadTargetUrl)
                                    true
                                }
                            }
                            if (promotedInFlight) {
                                outcome = SilentOutcome.CHALLENGE
                                break
                            }
                            if (!relaunched) {
                                outcome = SilentOutcome.UNREACHABLE
                                break
                            }
                            continue
                        }
                    }
                }

                val signal = silentMainTurnstileSignal
                val signalReady = (signal == "interactiveBegin" || signal == "interactiveTimeout") &&
                    silentMainTurnstileSignalAt > 0L &&
                    now - silentMainTurnstileSignalAt >= 350L
                val fallbackTimedOut = challengeFirstSeenAt > 0L && now - challengeFirstSeenAt >= interactiveGraceMs
                if (fresh == null && challengeActive && !preclearanceRunning && (signalReady || fallbackTimedOut)) {
                    interactiveDetectedEarly = true
                    val elapsedSec = if (challengeFirstSeenAt > 0L) (now - challengeFirstSeenAt) / 1000L else 0L
                    val willPark = (signal == "interactiveBegin" || preclearanceInteractiveRequested) &&
                        signal != "interactiveTimeout"
                    diagnostics.log(
                        "离屏 GeckoView 检测到需人工点选挑战(" +
                            "${if (signalReady) "官方信号=$signal, " else "兜底超时, "}${elapsedSec}s)，" +
                            if (willPark) "保留实时页面待原地升格" else "重置超时页面待人工重开",
                    )
                    outcome = SilentOutcome.TIMEOUT
                    break
                }
            }
        } catch (cancelled: CancellationException) {
            diagnostics.log("[诊断] 离屏静默补签 cf_clearance 被取消(+${SystemClock.elapsedRealtime() - startedAt}ms)")
            throw cancelled
        } catch (error: Exception) {
            diagnostics.log("离屏静默安全验证异常: ${error.javaClass.simpleName}")
            outcome = SilentOutcome.UNREACHABLE
        } finally {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                if (verifyPhase == VerifyPhase.RUNNING) {
                    promotedInFlight = true
                }
                silentMainActive = false
                lightweightTurnstileActive = false
                val nowFinally = SystemClock.elapsedRealtime()
                val preclearanceHung = !interactiveDetectedEarly &&
                    (preclearanceState == PreclearanceState.PENDING || preclearanceState == PreclearanceState.RENDERED) &&
                    preclearanceStartedAt > 0L &&
                    nowFinally - preclearanceStartedAt >= 15_000L &&
                    preclearanceTokenReceivedAt == 0L
                // 补签途中换了网络：旧网络的挑战页和「需手动点选」结论都不能带到新网络
                val networkChanged = startedNetworkEpoch != TopicRepository.currentGetRevalidateCooldownEpoch()
                val hasExplicitInteractiveSignal =
                    silentMainTurnstileSignal == "interactiveBegin" || preclearanceInteractiveRequested
                val canParkHealthyChallenge = outcome == SilentOutcome.TIMEOUT &&
                    hasExplicitInteractiveSignal &&
                    !networkChanged &&
                    (silentMainInChallengeTitle || silentMainSawChallenge) &&
                    !silentMainLoadFailed &&
                    !preclearanceHung &&
                    silentMainTurnstileSignal != "interactiveTimeout" &&
                    isDohEdgeDegradedProvider?.invoke() != true
                when {
                    promotedInFlight -> {
                        if (_silentVerifyUiState.value.phase == SilentVerifyPhase.VERIFYING) {
                            _silentVerifyUiState.value = SilentVerifyUiState()
                        }
                    }
                    outcome == SilentOutcome.CLEARED -> {
                        lastClearedAtElapsed = SystemClock.elapsedRealtime()
                        lastClearedNetGen = networkGenerationProvider?.invoke() ?: -1L
                        lastClearedRouteEpoch = startedRouteEpoch
                        interactiveChallengeSeenAt = 0L
                        resetPreclearanceState()
                        clearPromotableChallenge(unloadSession = false)
                        runCatching {
                            geckoBridges[view]?.stopPreclearanceAssist()
                            view.session?.takeIf { it.isOpen() }?.apply {
                                stop()
                                loadUri("about:blank")
                            }
                        }
                        _silentVerifyUiState.value = SilentVerifyUiState()
                        onSilentChallengeCleared?.invoke()
                    }
                    canParkHealthyChallenge -> {
                        parkedForManualPromotion = true
                        silentTimedOutNeedsDohSwitch = false
                        interactiveChallengeSeenAt = SystemClock.elapsedRealtime()
                        interactiveChallengeNetworkGeneration = networkGenerationProvider?.invoke() ?: -1L
                        armPromotableChallenge(
                            staleClearances = silentMainStaleClearances + staleClearances,
                            sawChallenge = silentMainSawChallenge || silentMainInChallengeTitle,
                            pageLoaded = silentMainPageLoaded,
                            titleShownAt = silentMainTitleShownAt,
                            startedAt = startedAt,
                            reason = reason,
                            startedRouteEpoch = startedRouteEpoch,
                        )
                    }
                    (outcome == SilentOutcome.TIMEOUT && !silentMainLoadFailed && !networkChanged) -> {
                        // 满超时或当前 DoH 边缘节点已劣化时，不再保留卡在「正在验证…」的死页面给前台原地升格，
                        // 直接卸载旧页并标记进入验证页时自动换健康 DoH / 回退代理重新加载。
                        timedOutDiscardForFreshRetry = true
                        silentTimedOutNeedsDohSwitch = true
                        interactiveChallengeSeenAt = SystemClock.elapsedRealtime()
                        interactiveChallengeNetworkGeneration = networkGenerationProvider?.invoke() ?: -1L
                        resetPreclearanceState()
                        clearPromotableChallenge(unloadSession = false)
                        runCatching {
                            geckoBridges[view]?.stopPreclearanceAssist()
                            view.session?.takeIf { it.isOpen() }?.apply {
                                stop()
                                loadUri("about:blank")
                            }
                        }
                        _silentVerifyUiState.value = SilentVerifyUiState(
                            phase = SilentVerifyPhase.NEEDS_MANUAL,
                            startedAtElapsed = startedAt,
                            promotableReady = false,
                            reason = reason,
                        )
                    }
                    else -> {
                        silentTimedOutNeedsDohSwitch = false
                        resetPreclearanceState()
                        clearPromotableChallenge(unloadSession = false)
                        runCatching {
                            geckoBridges[view]?.stopPreclearanceAssist()
                            view.session?.takeIf { it.isOpen() }?.apply {
                                stop()
                                loadUri("about:blank")
                            }
                        }
                        if (_silentVerifyUiState.value.phase != SilentVerifyPhase.NEEDS_MANUAL) {
                            _silentVerifyUiState.value = SilentVerifyUiState()
                        }
                    }
                }
            }
        }

        lastSilentOutcome = outcome
        val cleared = outcome == SilentOutcome.CLEARED
        diagnostics.log(
            "离屏 GeckoView 静默补签 ${if (cleared) "成功" else if (promotedInFlight) "已原地升格至前台" else if (parkedForManualPromotion) "转人工并保留预热态" else if (timedOutDiscardForFreshRetry) "超时淘汰旧页并转人工换线重载" else "未通过(${outcome.name})"}" +
                " 耗时=${SystemClock.elapsedRealtime() - startedAt}ms",
        )
        return AttachmentPrewarmResult(cleared = cleared)
    }

    private fun isLightweightTurnstileCoolingDown(nowElapsed: Long, currentRouteEpoch: Long): Boolean {
        val sameRouteEpoch = currentRouteEpoch > 0L && currentRouteEpoch == lastLightweightTurnstileNetGen
        val cooldownMs = if (sameRouteEpoch) {
            LIGHTWEIGHT_TURNSTILE_COOLDOWN_MS
        } else {
            LIGHTWEIGHT_TURNSTILE_CROSS_NET_MIN_GAP_MS
        }
        if (lastLightweightTurnstileAtElapsed > 0L && nowElapsed - lastLightweightTurnstileAtElapsed < cooldownMs) {
            return true
        }
        val sameClearedRouteEpoch = currentRouteEpoch > 0L && currentRouteEpoch == lastClearedRouteEpoch
        if (sameClearedRouteEpoch && lastClearedAtElapsed > 0L && nowElapsed - lastClearedAtElapsed < 10_000L) {
            return true
        }
        return false
    }

    /**
     * 真实默认网络切换稳定后，在满足前置安全条件时，利用离屏 [mainGeckoView] 加载轻量的 `/robots.txt`
     * 同源文档，挂载站点公开 Turnstile widget (`appearance: "interaction-only"`) 执行单次 Pre-Clearance 静默换票：
     * - 绝不主动打 `/challenge`，不额外触发 WAF 挑战；
     * - 绝不预删 `SessionStore` / 系统 `CookieManager` 现存 `cf_clearance`；
     * - 一旦 Turnstile 要求人工交互 (`interactive`) 或异常即静默退场回 `about:blank`，绝不弹窗打扰用户。
     */
    fun schedulePostNetworkSwitchTurnstileRefresh(
        reason: String = "默认网络切换",
        routeSwitched: Boolean = true,
        holdWrites: Boolean = true,
    ) {
        if (routeSwitched) {
            switchRouteEpochCounter.incrementAndGet()
        }
        val flight = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val prevFlight = activeSwitchPreclearanceFlight
        // 旧票仍有效的到期前续期不登记航班，避免写请求白等或被丢弃
        activeSwitchPreclearanceFlight = flight.takeIf { holdWrites }
        val prevJob = networkSwitchTurnstileJob
        prevJob?.cancel()
        prevFlight?.complete(false)
        if (store.needsPublicTurnstileSitekeyRefresh()) {
            onPublicSitekeyInvalidatedOrMissing?.invoke("switch_refresh:$reason")
        }
        networkSwitchTurnstileJob = scope.launch {
            var refreshed = false
            try {
                delay(LIGHTWEIGHT_TURNSTILE_SWITCH_DELAY_MS)
                if (prevJob?.isActive == true) {
                    withTimeoutOrNull(2_500L) {
                        prevJob.join()
                    }
                }
                if (!store.isAppInForeground() ||
                    store.sessionChanging ||
                    TopicRepository.isRateLimitCoolingDown() ||
                    org.linuxdo.android.data.ApiQuotaPool.sinceInAppBrowserClosedMs() == 0L
                ) {
                    return@launch
                }
                val sitekey = store.getPublicTurnstileSitekey() ?: return@launch
                val preCheckView = withContext(Dispatchers.Main) {
                    if (verifyPhase == VerifyPhase.RUNNING || authGeckoView != null || isInCfMode ||
                        awaitingSecondFactorLogin || silentMainActive || promotableChallengeActive
                    ) {
                        return@withContext null
                    }
                    val view = mainGeckoView ?: return@withContext null
                    val cookies = store.syncFromWebView()
                    if (!cookies.containsKey(Config.SESSION_COOKIE)) return@withContext null
                    val existingClearances = store.cfClearancesForVerification()
                    if (existingClearances.isEmpty()) return@withContext null
                    view
                } ?: return@launch

                val currentRouteEpochBeforeLock = switchRouteEpochCounter.get()
                if (isLightweightTurnstileCoolingDown(SystemClock.elapsedRealtime(), currentRouteEpochBeforeLock) ||
                    solveMutex.isLocked
                ) {
                    return@launch
                }

                solveMutex.withLock {
                    if (!store.isAppInForeground() ||
                        store.sessionChanging ||
                        TopicRepository.isRateLimitCoolingDown() ||
                        org.linuxdo.android.data.ApiQuotaPool.sinceInAppBrowserClosedMs() == 0L
                    ) {
                        return@withLock
                    }
                    val generation = store.sessionGeneration
                    val context = attachedActivityContext ?: appContext
                    val runRouteEpoch = switchRouteEpochCounter.get()
                    val nowLocked = SystemClock.elapsedRealtime()
                    if (isLightweightTurnstileCoolingDown(nowLocked, runRouteEpoch)) {
                        return@withLock
                    }

                    val view = withContext(Dispatchers.Main) {
                        if (verifyPhase == VerifyPhase.RUNNING || authGeckoView != null || isInCfMode ||
                            awaitingSecondFactorLogin || silentMainActive || promotableChallengeActive
                        ) {
                            return@withContext null
                        }
                        val currentView = mainGeckoView ?: return@withContext null
                        if (currentView !== preCheckView) return@withContext null
                        if (!store.syncFromWebView().containsKey(Config.SESSION_COOKIE)) return@withContext null
                        currentView
                    } ?: return@withLock

                    val session = ensureMainGeckoSessionAlive(view, context) ?: return@withLock
                    val startedAt = nowLocked
                    val staleClearances = withContext(Dispatchers.Main) { store.cfClearancesForVerification() }.toMutableSet()
                    staleClearances.addAll(GeckoManager.liveCfClearances(context))
                    GeckoManager.clearCfClearanceOnly(context, stripAuthCookies = true)

                    val bootstrapUrl = "${Config.BASE_URL}$AUTH_BOOTSTRAP_PATH"
                    var candidateClearance: String? = null
                    var candidateStableSince = 0L
                    var freshAdopted: String? = null
                    val prevLightweightAt = lastLightweightTurnstileAtElapsed
                    val prevLightweightNetGen = lastLightweightTurnstileNetGen
                    var lightweightTimestampStamped = false
                    try {
                        val prepared = withContext(Dispatchers.Main) {
                            if (generation != store.sessionGeneration || store.sessionChanging ||
                                verifyPhase == VerifyPhase.RUNNING || mainGeckoView !== view ||
                                view.session !== session || !session.isOpen()
                            ) {
                                return@withContext false
                            }
                            clearPromotableChallenge(unloadSession = false)
                            resetSilentMainFlags()
                            resetPreclearanceState()
                            silentMainStaleClearances = staleClearances.toSet()
                            lightweightTurnstileActive = true
                            silentMainActive = true
                            view.alpha = 1f
                            session.setActive(true)
                            synchronizeGeckoUserAgent(session, "切网轻量预签") {
                                generation == store.sessionGeneration && !store.sessionChanging && verifyPhase != VerifyPhase.RUNNING
                            }
                            if (verifyPhase == VerifyPhase.RUNNING || mainGeckoView !== view || !session.isOpen()) {
                                false
                            } else {
                                lightweightTimestampStamped = true
                                lastLightweightTurnstileAtElapsed = SystemClock.elapsedRealtime()
                                lastLightweightTurnstileNetGen = runRouteEpoch
                                diagnostics.log(
                                    "[Preclearance] $reason 开始轻量同源预签 ($AUTH_BOOTSTRAP_PATH, 排除旧凭据 ${staleClearances.size} 枚, " +
                                        "${GeckoManager.runtimeNetworkSummary(context)})",
                                )
                                session.stop()
                                session.loadUri(bootstrapUrl)
                                true
                            }
                        }
                        if (!prepared) return@withLock

                        var deadline = startedAt + LIGHTWEIGHT_TURNSTILE_MAX_MS
                        var hardDeadline = startedAt + LIGHTWEIGHT_TURNSTILE_MAX_MS + PRECLEARANCE_TOKEN_GRACE_MS + 500L
                        var attemptStartedAt = SystemClock.elapsedRealtime()
                        var lightweightDohRetried = false
                        while (SystemClock.elapsedRealtime() < deadline) {
                            delay(400L)
                            if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
                            if (verifyPhase == VerifyPhase.RUNNING || authGeckoView != null || isInCfMode ||
                                awaitingSecondFactorLogin || mainGeckoView !== view
                            ) {
                                break
                            }
                            val nowCheck = SystemClock.elapsedRealtime()
                            if (!lightweightDohRetried &&
                                onVerifyLoadErrorSwitchDoh != null &&
                                freshAdopted == null &&
                                candidateClearance == null &&
                                preclearanceTokenReceivedAt == 0L &&
                                !preclearanceInteractiveRequested &&
                                (preclearanceState != PreclearanceState.STOPPED || preclearanceTransientError) &&
                                switchRouteEpochCounter.get() == runRouteEpoch
                            ) {
                                val stallReason = when {
                                    silentMainLoadFailed && isDohSwitchableLoadError(silentMainLoadErrorCode) ->
                                        "加载失败[$silentMainLoadErrorCategory/$silentMainLoadErrorCode]"
                                    silentMainUnsuccessfulStopAt >= attemptStartedAt + 1_500L &&
                                        nowCheck - silentMainUnsuccessfulStopAt >= 1_500L && !silentMainPageLoaded ->
                                        "导航异常中断(success=false)"
                                    preclearanceTransientError ->
                                        "Turnstile脚本或组件加载异常"
                                    !silentMainPageLoaded && !silentMainInChallengeTitle &&
                                        nowCheck - attemptStartedAt >= LIGHTWEIGHT_BOOTSTRAP_STALL_MS ->
                                        "引导页加载超${LIGHTWEIGHT_BOOTSTRAP_STALL_MS / 1000L}s未完成"
                                    (preclearanceState == PreclearanceState.PENDING || preclearanceState == PreclearanceState.RENDERED) &&
                                        preclearanceStartedAt > 0L &&
                                        nowCheck - preclearanceStartedAt >= OFFSCREEN_TURNSTILE_STALL_MS ->
                                        "Turnstile挂载超${OFFSCREEN_TURNSTILE_STALL_MS / 1000L}s无回调"
                                    silentMainPageLoaded && preclearanceState == PreclearanceState.IDLE &&
                                        preclearanceStartedAt == 0L &&
                                        nowCheck - attemptStartedAt >= OFFSCREEN_TURNSTILE_STALL_MS ->
                                        "引导页就绪超${OFFSCREEN_TURNSTILE_STALL_MS / 1000L}s未完成挂载"
                                    else -> null
                                }
                                if (stallReason != null) {
                                    lightweightDohRetried = true
                                    val switched = withContext(Dispatchers.IO) {
                                        onVerifyLoadErrorSwitchDoh?.invoke("切网轻量预签:$stallReason")
                                    }
                                    if (switched != null) {
                                        diagnostics.log(
                                            "[Preclearance] 切网轻量预签遇 $stallReason，已自动切换 DoH「${switched.first}」重试",
                                        )
                                        val nowAfterSwitch = SystemClock.elapsedRealtime()
                                        deadline = maxOf(deadline + OFFSCREEN_DOH_RETRY_EXTEND_MS, nowAfterSwitch + 15_000L)
                                        hardDeadline = maxOf(hardDeadline, deadline + PRECLEARANCE_TOKEN_GRACE_MS + 500L)
                                        delay(VERIFY_RETRY_DOH_SWITCH_DELAY_MS)
                                        val retrySession = ensureMainGeckoSessionAlive(view, context)
                                        val relaunched = withContext(Dispatchers.Main) {
                                            if (generation != store.sessionGeneration || store.sessionChanging) {
                                                throw CancellationException("会话已切换")
                                            }
                                            if (verifyPhase == VerifyPhase.RUNNING || authGeckoView != null || isInCfMode ||
                                                awaitingSecondFactorLogin || mainGeckoView !== view ||
                                                retrySession == null || !retrySession.isOpen() ||
                                                switchRouteEpochCounter.get() != runRouteEpoch
                                            ) {
                                                false
                                            } else {
                                                runCatching { geckoBridges[view]?.stopPreclearanceAssist() }
                                                resetSilentMainFlags()
                                                resetPreclearanceState()
                                                silentMainStaleClearances = staleClearances.toSet()
                                                lightweightTurnstileActive = true
                                                silentMainActive = true
                                                candidateClearance = null
                                                candidateStableSince = 0L
                                                attemptStartedAt = SystemClock.elapsedRealtime()
                                                retrySession.setActive(true)
                                                retrySession.stop()
                                                retrySession.loadUri(bootstrapUrl)
                                                true
                                            }
                                        }
                                        if (relaunched) continue else break
                                    }
                                }
                            }
                            if (silentMainLoadFailed) {
                                diagnostics.log("[Preclearance] 切网轻量预签加载失败，保持静默退场")
                                break
                            }
                            val bridgeReady = withContext(Dispatchers.Main) {
                                geckoBridges[view]?.takeIf { it.isConnected() }
                            }
                            if (bridgeReady != null &&
                                (silentMainPageLoaded || silentMainInChallengeTitle) &&
                                preclearanceState == PreclearanceState.IDLE &&
                                !preclearanceAttemptedInCurrentDoc &&
                                preclearanceInjections < MAX_PRECLEARANCE_INJECTIONS
                            ) {
                                preclearanceAttemptedInCurrentDoc = true
                                val docSeqSnapshot = preclearanceDocSeq
                                val result = runCatching {
                                    withTimeoutOrNull(2_000L) { bridgeReady.injectStandalonePreclearance(sitekey) }
                                }.getOrNull()
                                withContext(Dispatchers.Main) {
                                    if (preclearanceDocSeq == docSeqSnapshot && mainGeckoView === view) {
                                        when (result) {
                                            "loading", "rendered" -> {
                                                preclearanceInjections++
                                                preclearanceStartedAt = SystemClock.elapsedRealtime()
                                                if (preclearanceState == PreclearanceState.IDLE) {
                                                    preclearanceState = if (result == "rendered") {
                                                        PreclearanceState.RENDERED
                                                    } else {
                                                        PreclearanceState.PENDING
                                                    }
                                                }
                                                diagnostics.log(
                                                    "[Preclearance] 切网轻量预签 已挂载同源 Turnstile ($result, key=${sitekey.take(10)}…)",
                                                )
                                            }
                                            "already" -> preclearanceAttemptedInCurrentDoc = true
                                            "not_bootstrap", "not_challenge", null -> {
                                                if (++preclearanceDocRetries < MAX_PRECLEARANCE_DOC_RETRIES) {
                                                    preclearanceAttemptedInCurrentDoc = false
                                                }
                                            }
                                            else -> Unit
                                        }
                                    }
                                }
                            }

                            if (preclearanceState == PreclearanceState.STOPPED) {
                                diagnostics.log("[Preclearance] 切网轻量预签需交互或异常退出，保持静默不打扰")
                                break
                            }

                            val now = SystemClock.elapsedRealtime()
                            val preclearanceHint = preclearanceTokenReceivedAt in startedAt..now
                            if (preclearanceHint && deadline < now + PRECLEARANCE_TOKEN_GRACE_MS) {
                                deadline = minOf(hardDeadline, now + PRECLEARANCE_TOKEN_GRACE_MS)
                            }
                            val bridgeEntry = withContext(Dispatchers.Main) {
                                if (mainGeckoView === view && verifyPhase != VerifyPhase.RUNNING) {
                                    readVerifyGeckoClearanceWithExpiry(view, staleClearances)?.takeIf { it.first !in staleClearances }
                                } else null
                            }
                            val liveSnapshot = GeckoManager.liveChallengeSnapshot(context)
                            val rejected = liveSnapshot.clearances.filter(store::isClearanceChallenged)
                            staleClearances.addAll(rejected)
                            val fresh = bridgeEntry?.first ?: selectFreshCfClearance(liveSnapshot.clearances, staleClearances)
                            val freshExpiresAtMs = if (fresh != null) {
                                val fromBridge = bridgeEntry?.takeIf { it.first == fresh }?.second ?: 0L
                                val fromSnapshot = liveSnapshot.clearanceExpiriesMs[fresh] ?: 0L
                                maxOf(fromBridge, fromSnapshot).takeIf { it > 0L }
                            } else {
                                null
                            }
                            if (fresh != null) {
                                if (fresh != candidateClearance) {
                                    candidateClearance = fresh
                                    candidateStableSince = now
                                }
                                val settledMs = now - candidateStableSince
                                val tokenReady = preclearanceTokenReceivedAt in startedAt..now && settledMs >= CF_SETTLE_DELAY_MS
                                val fallbackReady = !silentMainInChallengeTitle &&
                                    silentMainPageLoaded &&
                                    settledMs >= CF_UNCONFIRMED_SETTLE_MS
                                if (tokenReady || fallbackReady) {
                                    val adopted = withContext(Dispatchers.Main) {
                                        if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
                                        if (verifyPhase == VerifyPhase.RUNNING ||
                                            store.isClearanceChallenged(fresh) ||
                                            switchRouteEpochCounter.get() != runRouteEpoch
                                        ) {
                                            false
                                        } else {
                                            adoptGeckoClearance(
                                                fresh,
                                                expiresAtMs = freshExpiresAtMs,
                                                clearedRouteEpoch = runRouteEpoch,
                                            )
                                            val active = currentCfClearance()
                                            if (active == fresh) {
                                                true
                                            } else {
                                                staleClearances.add(fresh)
                                                false
                                            }
                                        }
                                    }
                                    if (adopted) {
                                        freshAdopted = fresh
                                        lastClearedAtElapsed = SystemClock.elapsedRealtime()
                                        interactiveChallengeSeenAt = 0L
                                        // 放行等待中的写请求前确保底层网络池已完成旧连接排空。
                                        withContext(Dispatchers.IO) {
                                            runCatching { onClearanceRotatedResetConnections?.invoke() }
                                        }
                                        refreshed = true
                                        flight.complete(true)
                                        diagnostics.log(
                                            "[Preclearance] 切网轻量预签成功换发 cf_clearance (耗时=${lastClearedAtElapsed - startedAt}ms): " +
                                                clearanceFingerprint(fresh),
                                        )
                                        break
                                    } else if (switchRouteEpochCounter.get() != runRouteEpoch) {
                                        diagnostics.log("[Preclearance] 切网轻量预签落盘时路由已切至新代次，放弃旧网凭据")
                                        break
                                    }
                                }
                            } else {
                                candidateClearance = null
                                candidateStableSince = 0L
                            }
                        }
                        if (freshAdopted == null && verifyPhase != VerifyPhase.RUNNING && preclearanceState != PreclearanceState.STOPPED) {
                            diagnostics.log(
                                "[Preclearance] 切网轻量预签结束未换发 (耗时=${SystemClock.elapsedRealtime() - startedAt}ms)，维持现存凭据",
                            )
                        }
                    } catch (cancelled: CancellationException) {
                        if (lightweightTimestampStamped && freshAdopted == null) {
                            lastLightweightTurnstileAtElapsed = prevLightweightAt
                            lastLightweightTurnstileNetGen = prevLightweightNetGen
                        }
                        throw cancelled
                    } catch (error: Exception) {
                        diagnostics.log("[Preclearance] 切网轻量预签异常: ${error.javaClass.simpleName}")
                    } finally {
                        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                            silentMainActive = false
                            lightweightTurnstileActive = false
                            if (verifyPhase != VerifyPhase.RUNNING && mainGeckoView === view) {
                                resetPreclearanceState()
                                clearPromotableChallenge(unloadSession = false)
                                runCatching {
                                    geckoBridges[view]?.stopPreclearanceAssist()
                                    mainGeckoSession?.takeIf { it.isOpen() }?.apply {
                                        stop()
                                        loadUri("about:blank")
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                flight.complete(refreshed)
                if (activeSwitchPreclearanceFlight === flight) {
                    activeSwitchPreclearanceFlight = null
                }
            }
        }
    }

    /** 附件下载专用预热：利用 Headless Gecko 对目标 URL 过盾并直接捕获重定向直链或外部下载流。 */
    suspend fun prewarmAttachmentDownload(
        url: String,
        failedClearanceFp: String = "-",
        requestHost: String = Config.HOST,
        onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): AttachmentPrewarmResult = solveMutex.withLock {
        val normalizedHost = requestHost.lowercase().trimEnd('.')
        val allowedHost = normalizedHost == Config.HOST || normalizedHost.endsWith(".${Config.HOST}") ||
            normalizedHost == "ldstatic.com" || normalizedHost.endsWith(".ldstatic.com")
        if (!allowedHost) {
            diagnostics.log("子站/外站挑战不触发主站凭据重签: $requestHost")
            return@withLock AttachmentPrewarmResult(cleared = false)
        }
        // /uploads/* 属于路径级 WAF 拦截，不能据此判废主站健康 cf_clearance，避免下载完附件后主站 0 凭据裸奔。
        val recoveryId = store.beginClearanceRecovery()
        return@withLock try {
            acquireCfClearanceInRecoveryInternal(
                reason = "download-attachment",
                timeoutMs = 15_000L,
                targetUrl = url,
                captureExternalStream = true,
                onProgress = onProgress,
                // 凭据就绪后只剩附件流下载，提前解除主站请求冻结；finally 中重复结束是幂等的
                onClearanceSettled = { store.endClearanceRecovery(recoveryId) },
            )
        } finally {
            store.endClearanceRecovery(recoveryId)
        }
    }

    suspend fun clearChallenge(
        reason: String,
        failedClearanceFp: String = "-",
        requestHost: String = Config.HOST,
        targetUrl: String? = null,
        invalidateBeforeAcquire: Boolean = true,
    ): Boolean = solveMutex.withLock {
        if (!requestHost.equals(Config.HOST, ignoreCase = true)) {
            diagnostics.log("子站挑战不触发主站凭据重签: $requestHost")
            return@withLock false
        }
        val currentClearance = withContext(Dispatchers.Main) {
            CookieManager.getInstance().flush()
            currentCfClearance()
        }
        val currentFp = NetDiagnostics.fingerprint(currentClearance)
        val effectiveFailedFp = if (failedClearanceFp != "-") {
            failedClearanceFp
        } else if (!targetUrl.isNullOrBlank() && currentFp != "-") {
            currentFp
        } else {
            "-"
        }
        val now = SystemClock.elapsedRealtime()
        val sinceLastClear = if (lastClearedAtElapsed > 0L) now - lastClearedAtElapsed else Long.MAX_VALUE
        // P0-1 锁内 Double-Check：
        // a. 请求携带的 effectiveFailedFp 与当前 WebView 权威 currentFp 已不同（且当前值未被判死）；
        // b. 起飞时无凭据(effectiveFailedFp == "-")，但距上次 CLEARED < 8s 且当前已持有未判死的 cf_clearance。
        val currentHealthy = currentFp != "-" && !store.isClearanceChallenged(currentClearance)
        val clearanceRotated = effectiveFailedFp != "-" &&
            currentHealthy &&
            currentFp != effectiveFailedFp
        val recentlyCleared = effectiveFailedFp == "-" &&
            currentHealthy &&
            sinceLastClear in 0L..COALESCE_CLEAR_WINDOW_MS
        if (clearanceRotated || recentlyCleared) {
            withContext(Dispatchers.Main) { store.syncFromWebView() }
            lastSilentOutcome = SilentOutcome.CLEARED
            diagnostics.log(
                "静默重验证合并跳过(凭据已就绪): $reason | failedFp=$effectiveFailedFp currentFp=$currentFp" +
                    " sinceLast=${if (sinceLastClear == Long.MAX_VALUE) -1L else sinceLastClear}ms",
            )
            return@withLock true
        }
        if (invalidateBeforeAcquire && effectiveFailedFp != "-") {
            store.noteClearanceChallenged(effectiveFailedFp, host = Config.HOST)
        }
        if (targetUrl.isNullOrBlank()) {
            recentInteractiveChallengeElapsedMs()?.let { elapsed ->
                lastSilentOutcome = SilentOutcome.CHALLENGE
                diagnostics.log("后台过盾 ${elapsed / 1_000L}s 前已确认需要手动点选，本次跳过静默补签，直接提示验证: $reason")
                return@withLock false
            }
        }
        // 在免梯环境下，系统 WebView 无法走 ECH，统一委派给 GeckoSession 静默补签
        return@withLock acquireCfClearanceLocked(reason, targetUrl = targetUrl)
    }

    /** 403 诊断：主站与 credit 子站的 CF/会话 Cookie 作用域与指纹。 */
    suspend fun logCookieInventory(stage: String) {
        val inventory = withContext(Dispatchers.Main) { runCatching { store.cookieInventory() }.getOrElse { "读取失败: ${it.javaClass.simpleName}" } }
        diagnostics.log("[诊断] Cookie清单($stage): $inventory")
    }

    /** 回前台时若验证 GeckoSession 仍存活则恢复活跃优先级；若已因后台回收关闭，保持惰性等待按需重建。 */
    fun onAppForeground() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch(Dispatchers.Main) { onAppForeground() }
            return
        }
        mainGeckoSession?.takeIf { it.isOpen() }?.let { session ->
            runCatching { session.setActive(true) }
        }
        startClearanceRenewalLoop()
    }

    /** 服务端放行约 8 小时失效且不体现在 Cookie 过期时间里，前台期间按票龄提前静默换票。 */
    private fun startClearanceRenewalLoop() {
        if (clearanceRenewalJob?.isActive == true) return
        clearanceRenewalJob = scope.launch(Dispatchers.Main) {
            delay(CLEARANCE_RENEWAL_FIRST_CHECK_MS)
            while (true) {
                renewAgedClearanceIfNeeded()
                delay(CLEARANCE_RENEWAL_CHECK_INTERVAL_MS)
            }
        }
    }

    private fun renewAgedClearanceIfNeeded() {
        if (mainGeckoView == null || networkSwitchTurnstileJob?.isActive == true ||
            !store.isAppInForeground() || store.sessionChanging ||
            store.isClearanceRecoveryInProgress() || TopicRepository.isRateLimitCoolingDown() ||
            org.linuxdo.android.data.ApiQuotaPool.sinceInAppBrowserClosedMs() == 0L ||
            verifyPhase == VerifyPhase.RUNNING || authGeckoView != null || isInCfMode ||
            awaitingSecondFactorLogin || silentMainActive || promotableChallengeActive ||
            solveMutex.isLocked || store.getPublicTurnstileSitekey() == null
        ) {
            return
        }
        val lastAttemptAt = lastLightweightTurnstileAtElapsed
        if (lastAttemptAt > 0L && SystemClock.elapsedRealtime() - lastAttemptAt < CLEARANCE_RENEWAL_RETRY_MS) return
        val cookies = store.syncFromWebView()
        if (!cookies.containsKey(Config.SESSION_COOKIE)) return
        val ageMs = store.activeClearanceAgeMs() ?: return
        if (ageMs < CLEARANCE_RENEWAL_AGE_MS) return
        val ageKnown = ageMs != Long.MAX_VALUE
        schedulePostNetworkSwitchTurnstileRefresh(
            reason = if (ageKnown) "凭据临期续期(票龄${ageMs / 60_000L}分钟)" else "凭据临期续期(票龄未知)",
            routeSwitched = false,
            holdWrites = ageKnown && ageMs >= CLEARANCE_PASSAGE_MS,
        )
    }

    /** 退后台时停用空闲验证 GeckoSession，减少后台进程唤醒与内存占用。 */
    fun onAppBackground() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch(Dispatchers.Main) { onAppBackground() }
            return
        }
        clearanceRenewalJob?.cancel()
        clearanceRenewalJob = null
        if (verifyPhase != VerifyPhase.RUNNING && !silentMainActive && !promotableChallengeActive && authGeckoView == null) {
            runCatching { mainGeckoSession?.takeIf { it.isOpen() }?.setActive(false) }
        }
    }

    /** 系统内存告警时清理停泊的非活跃挑战页并停用空闲 GeckoSession，避免后台被 LOW_MEMORY 连带回收。 */
    fun onTrimMemory(level: Int) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch(Dispatchers.Main) { onTrimMemory(level) }
            return
        }
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN &&
            verifyPhase != VerifyPhase.RUNNING && !silentMainActive
        ) {
            clearPromotableChallenge(unloadSession = true)
            if (authGeckoView == null) {
                runCatching { mainGeckoSession?.takeIf { it.isOpen() }?.setActive(false) }
            }
        }
    }

    @Volatile private var environmentLogged = false

    /** 每个进程记录一次：存储 UA、WebView 实际 UA、系统默认 UA 与 Client Hints 品牌版本是否一致。 */
    suspend fun logEnvironmentOnce() {
        if (environmentLogged) return
        environmentLogged = true
        val systemUa = runCatching { android.webkit.WebSettings.getDefaultUserAgent(appContext) }.getOrDefault("")
        val pageUa = evalString("navigator.userAgent")
        val brands = evalString(
            "(navigator.userAgentData && navigator.userAgentData.brands) ? navigator.userAgentData.brands.map(function(b){return b.brand+'/'+b.version}).join(',') : 'none'",
        )
        val effectiveUa = store.userAgentOrNull() ?: userAgent
        val chromeVersion = { ua: String -> Regex("Chrome/([\\d.]+)").find(ua)?.groupValues?.get(1) ?: "-" }
        diagnostics.log(
            "[诊断] 环境: 固定UA Chrome=${chromeVersion(effectiveUa)} 页面UA Chrome=${chromeVersion(pageUa)}" +
                " 系统WebView Chrome=${chromeVersion(systemUa)} 页面UA与固定UA一致=${pageUa == effectiveUa}" +
                " ClientHints=$brands uaFp=${NetDiagnostics.fingerprint(effectiveUa)}",
        )
    }

    /** 路径 B:在已通过挑战的页面内用 fetch() 请求,走真实 Chrome 网络栈。 */
    suspend fun fetchJson(
        path: String,
        csrf: String? = null,
        method: String = "GET",
        body: String? = null,
        contentType: String = "application/json; charset=utf-8",
        present: Boolean = true,
        allowRevalidate: Boolean = true,
    ): TransportResult {
        val generation = store.sessionGeneration
        val requestHost = Uri.parse(path).host ?: Config.HOST
        if (!isPageCleared()) {
            if (!allowRevalidate) {
                diagnostics.log("[B: WebView fetch] 前置检查未通过(禁止循环重验)，放弃请求: $path")
                return TransportResult(0, "WebView 前置检查未通过(页面未就绪)", false)
            }
            val cleared = clearChallenge("fetch 前置检查", requestHost = requestHost)
            if (!cleared || !isPageCleared()) {
                diagnostics.log("[B: WebView fetch] 前置检查未通过，放弃请求: $path (cleared=$cleared mainFrameError=$hasMainFrameError)")
                return TransportResult(0, "WebView 前置检查未通过(页面未就绪或无法连接)", false)
            }
        }
        val id = UUID.randomUUID().toString()
        val result = dispatchFetchScript(id, generation, buildFetchScript(id, path, csrf, method, body, contentType, present))
        if (result == null || method != "GET" || result.status >= 400 || result.status == 0) {
            diagnostics.log(
                "[诊断] B $method $path -> ${result?.status ?: "超时"} challenged=${result?.challenged}" +
                    " body=${result?.let { NetDiagnostics.bodyFeatures(it.body) } ?: "-"} hasCsrf=${!csrf.isNullOrBlank()}",
            )
        }
        return result ?: TransportResult(0, "WebView fetch 超时", false)
    }

    /** 路径 B 可丢弃浏览信标（`POST /srv/pv`）：仅在当前页面已就绪时发出，绝不触发静默重验或携带 XHR/CSRF 头。 */
    suspend fun fetchBeacon(path: String, jsonBody: String): TransportResult {
        val generation = store.sessionGeneration
        if (!isPageCleared()) {
            return TransportResult(0, "WebView 前置检查未通过(页面未就绪)", false)
        }
        val id = UUID.randomUUID().toString()
        val result = dispatchFetchScript(id, generation, buildBeaconFetchScript(id, path, jsonBody))
        if (result == null || result.status >= 400 || result.status == 0) {
            diagnostics.logThrottled(
                "webview-beacon-$path",
                "[诊断] B 信标 POST $path -> ${result?.status ?: "超时"} challenged=${result?.challenged}" +
                    " body=${result?.let { NetDiagnostics.bodyFeatures(it.body) } ?: "-"}",
            )
        }
        return result ?: TransportResult(0, "WebView fetch 超时", false)
    }

    private suspend fun dispatchFetchScript(id: String, generation: Long, script: String): TransportResult? {
        val deferred = CompletableDeferred<TransportResult>()
        pending[id] = deferred
        try {
            withContext(Dispatchers.Main) {
                if (generation != store.sessionGeneration || store.sessionChanging) throw CancellationException("会话已切换")
                webView().evaluateJavascript(script, null)
            }
            val result = withTimeoutOrNull(Config.FETCH_TIMEOUT_MS) { deferred.await() }
            if (generation != store.sessionGeneration) throw CancellationException("会话已切换")
            return result
        } finally {
            pending.remove(id)
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                webViewInstance?.evaluateJavascript("window.__requestAbort?.[${JSONObject.quote(id)}]?.abort()", null)
            }
        }
    }

    suspend fun reset() = withContext(Dispatchers.Main) {
        stopSessionRequests()
        webViewInstance?.let { webView ->
            webView.loadUrl("about:blank")
            webView.clearCache(true)
            webView.clearHistory()
        }
    }

    suspend fun clearResourceCache() = withContext(Dispatchers.Main) {
        webViewInstance?.clearCache(true)
    }

    private fun resolveTargetUrl(path: String): String =
        if (path.startsWith("http://") || path.startsWith("https://")) {
            path
        } else {
            "${Config.BASE_URL}${if (path.startsWith("/")) "" else "/"}$path"
        }

    private fun buildFetchScript(
        id: String,
        path: String,
        csrf: String?,
        method: String,
        body: String?,
        contentType: String,
        present: Boolean = true,
    ): String {
        val targetUrl = resolveTargetUrl(path)
        return """
        (function () {
          var id = ${JSONObject.quote(id)};
          window.__requestAbort = window.__requestAbort || {};
          var controller = new AbortController();
          window.__requestAbort[id] = controller;
          var csrfToken = ${JSONObject.quote(csrf.orEmpty())};
          if (!csrfToken) {
            var meta = document.querySelector('meta[name="csrf-token"]');
            if (meta && meta.content) csrfToken = meta.content;
          }
          var headers = {
            'Accept': 'application/json',
            'X-Requested-With': 'XMLHttpRequest'
            ${if (present) ", 'Discourse-Present': 'true'" else ""}
            ${if (path.startsWith("/topics/timings")) ", 'Discourse-Background': 'true', 'X-SILENCE-LOGGER': 'true'" else ""}
            ${if (body == null) "" else ", 'Content-Type': " + JSONObject.quote(contentType)}
          };
          if (csrfToken) {
            headers['X-CSRF-Token'] = csrfToken;
          }
          fetch(${JSONObject.quote(targetUrl)}, {
            signal: controller.signal,
            method: ${JSONObject.quote(method)},
            ${if (body == null) "" else "body: ${JSONObject.quote(body)},"}
            credentials: 'include',
            headers: headers
          }).then(function (r) {
            return r.text().then(function (t) {
              $BRIDGE_NAME.onResult(id, r.status, r.headers.get('cf-mitigated') || '', t, r.headers.get('retry-after') || '', r.headers.get('content-type') || '');
            });
          }).catch(function (e) {
            $BRIDGE_NAME.onResult(id, 0, '', String(e), '', '');
          }).finally(function () {
            delete window.__requestAbort[id];
          });
        })();
        """.trimIndent()
    }

    private fun buildBeaconFetchScript(id: String, path: String, jsonBody: String): String {
        val targetUrl = resolveTargetUrl(path)
        return """
        (function () {
          var id = ${JSONObject.quote(id)};
          window.__requestAbort = window.__requestAbort || {};
          var controller = new AbortController();
          window.__requestAbort[id] = controller;
          fetch(${JSONObject.quote(targetUrl)}, {
            signal: controller.signal,
            method: 'POST',
            keepalive: true,
            body: ${JSONObject.quote(jsonBody)},
            credentials: 'include',
            headers: {
              'Content-Type': 'application/json'
            }
          }).then(function (r) {
            return r.text().then(function (t) {
              $BRIDGE_NAME.onResult(id, r.status, r.headers.get('cf-mitigated') || '', t, r.headers.get('retry-after') || '', r.headers.get('content-type') || '');
            });
          }).catch(function (e) {
            $BRIDGE_NAME.onResult(id, 0, '', String(e), '', '');
          }).finally(function () {
            delete window.__requestAbort[id];
          });
        })();
        """.trimIndent()
    }

    private suspend fun evalString(script: String): String = withContext(Dispatchers.Main) {
        val view = webViewInstance ?: return@withContext ""
        suspendCancellableCoroutine { continuation ->
            view.evaluateJavascript(script) { raw -> if (continuation.isActive) continuation.resume(decodeJsValue(raw)) }
        }
    }

    private fun decodeJsValue(raw: String?): String {
        if (raw == null || raw == "null") return ""
        return try {
            JSONTokener(raw).nextValue()?.toString().orEmpty()
        } catch (error: JSONException) {
            raw
        }
    }

    companion object {
        /** 活跃但待遮罩的验证/引导视图透明度，防止 Android HWUI 因 0f 完全剔除帧渲染导致 Turnstile rAF 停摆超时。 */
        const val HIDDEN_ACTIVE_VIEW_ALPHA = 0.01f
        /** 停用无条件主动 /challenge 预热，仅在真实业务撞盾或验证时按需拉起，减少额外指纹暴露。 */
        private const val AUTOMATIC_CHALLENGE_PREWARM_ENABLED = false
        private const val TAG = "BrowserSession"
        const val BRIDGE_NAME = "__ldb"
        const val CF_CLEARANCE_COOKIE = "cf_clearance"
        private const val FALLBACK_CF_CLEARANCE_MAX_AGE_SEC = 1_800L
        /** Cookie 标称有效期可长达一年，远超边缘实际放行时长，落盘时封顶。 */
        private const val MAX_CF_CLEARANCE_MAX_AGE_SEC = 86_400L
        const val CF_CHALLENGE_PATH = "/challenge"
        const val UNREACHABLE_GRACE_MS = 3_000L
        /** Gecko 首次打开要冷启动、走 DoH 并取 ECH 配置，3.5 秒会把正常加载误报成连不上。 */
        const val VERIFY_STALL_MS = 8_000L
        const val VERIFY_REVEAL_DELAY_MS = 600L
        const val VERIFY_LOOP_RELOAD_DELAY_MS = 1_500L
        const val VERIFY_MAX_LOAD_ERROR_DOH_SWITCHES = 2
        const val VERIFY_RETRY_DOH_SWITCH_DELAY_MS = 600L
        /** 后台过盾确认需要点选后，同一网络代次内跳过重复静默补签的时长 */
        const val INTERACTIVE_CHALLENGE_SKIP_MS = 5 * 60 * 1000L
        const val VERIFY_FALLBACK_REVEAL_MS = 1_800L
        /** 验证页点击后组件无响应、或未点击持续转圈触发自动换线/退回 VPN 的阈值。 */
        const val VERIFY_SPIN_AFTER_TOUCH_RECOVER_MS = 8_500L
        const val VERIFY_SPIN_NO_TOUCH_RECOVER_MS = 15_000L
        const val VERIFY_PROBE_INTERVAL_MS = 500L
        const val VERIFY_BRIDGE_TIMEOUT_MS = 1_500L

        const val MARKER_CHALLENGE = "challenge"
        const val MARKER_ORIGIN_NOT_FOUND = "originNotFound"
        const val MARKER_PRECLEARANCE_MOUNTED = "__preclearanceMounted"

        /** 与 [ACTIVE_CHALLENGE_PROBE_JS]、[ORIGIN_NOT_FOUND_PROBE_JS] 的标记词保持一致，供 Gecko 验证页在扩展隔离环境里匹配。 */
        val VERIFY_MARKER_GROUPS = mapOf(
            MARKER_CHALLENGE to listOf("cf-turnstile", "challenge-running", "challenge-stage", "cf_chl_opt"),
            MARKER_ORIGIN_NOT_FOUND to listOf(
                "page-not-found", "discourse-no-results", "\"errortype\":\"notfound\"", "404-body",
                "exist or is private", "page you requested", "该页面不存在",
            ),
            MARKER_PRECLEARANCE_MOUNTED to emptyList(),
        )

        /**
         * 登录页的第一方 bootstrap 路径。
         * 取站点上最轻的静态资源:只是为了拿到真实的 linux.do 文档上下文,不需要它的内容。
         */
        const val AUTH_BOOTSTRAP_PATH = "/robots.txt"

        const val CF_SETTLE_DELAY_MS = 1_500L
        const val CF_ACTIVE_CHALLENGE_FALLBACK_SETTLE_MS = 6_000L
        const val CF_PROBE_INTERVAL_MS = 750L
        const val AUTH_ABORT_ACK_TIMEOUT_MS = 2_000L

        // 两次尝试合计须明显小于 25s 登录总超时，给 hCaptcha 兑换与会话提交留出时间
        const val LOGIN_CSRF_TIMEOUT_MS = 8_000L

        /** 邮件链接兑换时，认证浏览器 `_t` Cookie 轻量轮询间隔。 */
        const val EMAIL_LINK_RECHECK_INTERVAL_MS = 600L

        /** 等 Chromium 把 Set-Cookie 落到 CookieManager 的时间。 */
        const val CF_COOKIE_SETTLE_DELAY_MS = 300L

        /** 判定"已回源"后，等待新 cf_clearance 出现的上限，对齐 Fluxdo 的完成探测窗口。 */
        const val CF_COMPLETION_PROBE_TIMEOUT_MS = 8_000L

        /** 收口前要求连续多少轮查不到挑战标记，用来挡掉 CF 完成跳转瞬间的空窗。 */
        const val CF_QUIET_ROUNDS_REQUIRED = 2

        const val HCAPTCHA_CALLBACK_SETTLE_DELAY_MS = 300L
        const val POLL_INTERVAL_MS = 700L
        /** 无头静默补签总等待预算，耗尽后交由可见验证页处理。 */
        const val HEADLESS_REVALIDATE_MAX_MS = 14_000L
        /** 无公开 sitekey 时，离屏真实视口静默过盾等待预算。 */
        const val OFFSCREEN_SILENT_MAX_MS = 18_000L
        /** 已缓存站点公开 Turnstile sitekey 时，离屏静默预签等待预算（覆盖慢网 10~18s 自动签发 + 1.5s 稳定期）。 */
        const val PRECLEARANCE_SILENT_MAX_MS = 24_000L
        /** Preclearance 注入渲染后最少保证等待的签发时间，避免首屏加载耗尽整轮预算。 */
        const val PRECLEARANCE_MIN_RENDER_BUDGET_MS = 16_500L
        /** 切网稳定后单次轻量 /robots.txt Turnstile Pre-Clearance 静默换票预算与最小触发间隔。 */
        const val LIGHTWEIGHT_TURNSTILE_MAX_MS = 22_000L
        const val LIGHTWEIGHT_TURNSTILE_COOLDOWN_MS = 30_000L
        /** 切网 /robots.txt 引导页导航卡死触发自动换 DoH 的阈值。 */
        const val LIGHTWEIGHT_BOOTSTRAP_STALL_MS = 8_000L
        /** 离屏预签或离屏静默补签挂载 Turnstile / 加载挑战无响应触发自动换 DoH 的阈值。 */
        const val OFFSCREEN_TURNSTILE_STALL_MS = 12_000L
        /** 离屏预签或静默补签触发自动换 DoH 后追加的单次等待窗口。 */
        const val OFFSCREEN_DOH_RETRY_EXTEND_MS = 12_000L
        /** 实测同网络同票恰在签发后 8 小时撞盾，提前 1 小时续期。 */
        const val CLEARANCE_PASSAGE_MS = 8 * 3_600_000L
        const val CLEARANCE_RENEWAL_AGE_MS = 7 * 3_600_000L
        const val CLEARANCE_RENEWAL_FIRST_CHECK_MS = 3_000L
        const val CLEARANCE_RENEWAL_CHECK_INTERVAL_MS = 60_000L
        const val CLEARANCE_RENEWAL_RETRY_MS = 30 * 60_000L
        /** 跨网络代次（如亮屏后重连 Wi-Fi 或快速往返切网）时的最小物理防洪间隔，避免旧代次 30s 冷却锁死新网络预签。 */
        const val LIGHTWEIGHT_TURNSTILE_CROSS_NET_MIN_GAP_MS = 2_500L
        const val LIGHTWEIGHT_TURNSTILE_SWITCH_DELAY_MS = 1_500L
        /** Preclearance 获发 token 后预留的 Cookie 落盘与稳定定稿窗口。 */
        const val PRECLEARANCE_TOKEN_GRACE_MS = 3_500L
        /** 离屏真实视口确认停在交互式挑战组件后，转为待点选原地升格态的兜底静默宽限期（未收交互信号时避免 6.5s 误杀）。 */
        const val SILENT_INTERACTIVE_GRACE_MS = 9_500L
        /** Preclearance 辅助退出后，提前转为待点选原地升格态的静默宽限期。 */
        const val SILENT_INTERACTIVE_AFTER_PRECLEARANCE_STOP_MS = 6_000L
        const val MAX_PRECLEARANCE_INJECTIONS = 2
        const val MAX_PRECLEARANCE_DOC_RETRIES = 3
        /** 未捕获到 challenge-platform 完成信号时的最小凭据稳定窗口。 */
        const val CF_UNCONFIRMED_SETTLE_MS = 4_500L
        /** 预热待升格挑战页的最大保活时长（超时自动卸载回 about:blank）。 */
        const val PROMOTABLE_CHALLENGE_TTL_MS = 90_000L
        /** 页面加载完成后的无凭据等待预算；耗尽仅表示验证结果未确认。 */
        const val HEADLESS_LOADED_WAIT_MS = 5_500L
        val HEADLESS_CHALLENGE_TITLE_REGEX = Regex(
            "^(just a moment|checking your browser|verifying you are human|请稍候|请稍等|正在验证)",
            RegexOption.IGNORE_CASE,
        )
        const val LAYOUT_TIMEOUT_MS = 1_500L
        /** 同批并发请求在锁内合并跳过重验证的时间窗口（8 秒，覆盖单轮重载耗时）。 */
        const val COALESCE_CLEAR_WINDOW_MS = 8_000L

        /** 探测登录 WebView 的真实执行上下文,顺带回报是否正停在 CF 挑战页。 */
        const val AUTH_CONTEXT_PROBE_JS = """
            (function () {
              var html = '';
              try { html = (document.documentElement ? document.documentElement.innerHTML : '').toLowerCase(); } catch (e) {}
              var title = (document.title || '').toLowerCase();
              var challenge = html.indexOf('cf_chl_opt') !== -1 ||
                html.indexOf('challenge-platform') !== -1 ||
                title.indexOf('just a moment') !== -1;
              return JSON.stringify({
                origin: window.location.origin,
                href: window.location.href,
                challenge: challenge,
                cookie: document.cookie || ''
              });
            })();
        """

        /**
         * 页面上是否还有活跃的 Cloudflare 挑战,对齐 Fluxdo 的 hasActiveCfChallenge。
         * 新 clearance 可能在 JS challenge 跑完之前就落下来,只有这些标记都消失才算真的过了。
         */
        const val ACTIVE_CHALLENGE_PROBE_JS = """
            (function () {
              var html = '';
              try { html = document.documentElement ? document.documentElement.innerHTML : ''; } catch (e) {}
              return html.indexOf('cf-turnstile') !== -1 ||
                html.indexOf('challenge-running') !== -1 ||
                html.indexOf('challenge-stage') !== -1 ||
                html.indexOf('cf_chl_opt') !== -1;
            })();
        """

        /**
         * 源站 404 的特征集,对齐 Fluxdo 的 isOriginNotFound。
         * 刻意不匹配裸 "404" —— 论坛标题、帖子内容里出现这三个字符太常见,会把
         * 仍在验证中的页面误判成已回源。
         */
        const val ORIGIN_NOT_FOUND_PROBE_JS = """
            (function () {
              var html = '';
              try { html = (document.documentElement ? document.documentElement.innerHTML : '') + ' ' + (document.title || ''); } catch (e) {}
              html = html.toLowerCase();
              return html.indexOf('page-not-found') !== -1 ||
                html.indexOf('discourse-no-results') !== -1 ||
                html.indexOf('"errortype":"notfound"') !== -1 ||
                html.indexOf('404-body') !== -1 ||
                html.indexOf('exist or is private') !== -1 ||
                html.indexOf('page you requested') !== -1 ||
                html.indexOf('该页面不存在') !== -1;
            })();
        """

        /**
         * 对齐 Fluxdo 的 _documentStartMaskScript：
         * 1. 在页面卸载（beforeunload/pagehide）瞬间立即在 DOM 顶层铺满纯色遮罩并通知原生层隐藏 WebView；
         * 2. 通过 MutationObserver 实时监听源站 404 DOM 特征，一旦命中同一帧内立刻遮罩并通知收口。
         */
        fun buildOriginFallbackMaskScript(maskColorHex: String): String = """
            (function () {
              window.__linuxdoCfMaskColor = ${JSONObject.quote(maskColorHex)};
              function root() {
                return document.body || document.documentElement;
              }
              function ensureMask() {
                var r = root();
                if (!r) return null;
                var mask = document.getElementById('__linuxdoCfMask');
                if (!mask) {
                  mask = document.createElement('div');
                  mask.id = '__linuxdoCfMask';
                  mask.style.cssText = 'position:fixed!important;top:0!important;left:0!important;right:0!important;bottom:0!important;width:100vw!important;height:100vh!important;margin:0!important;padding:0!important;background:' +
                    (window.__linuxdoCfMaskColor || '#f2f2f7') +
                    '!important;z-index:2147483647!important;pointer-events:auto!important;';
                  r.appendChild(mask);
                }
                return mask;
              }
              window.__linuxdoShowCfMask = function (force) {
                if (window.__linuxdoCfMaskSuppressed && !force) return;
                window.__linuxdoCfMaskSuppressed = false;
                var mask = ensureMask();
                if (mask) mask.style.display = 'block';
              };
              window.__linuxdoHideCfMask = function () {
                window.__linuxdoCfMaskSuppressed = true;
                var mask = document.getElementById('__linuxdoCfMask');
                if (mask) mask.style.display = 'none';
              };
              function looksLikeOrigin404() {
                try {
                  var html = document.documentElement ? document.documentElement.innerHTML : '';
                  var title = document.title || '';
                  var haystack = (html + ' ' + title).toLowerCase();
                  return haystack.indexOf('page-not-found') !== -1 ||
                    haystack.indexOf('discourse-no-results') !== -1 ||
                    haystack.indexOf('"errortype":"notfound"') !== -1 ||
                    haystack.indexOf('404-body') !== -1 ||
                    haystack.indexOf('exist or is private') !== -1 ||
                    haystack.indexOf('page you requested') !== -1 ||
                    haystack.indexOf('该页面不存在') !== -1;
                } catch (e) {
                  return false;
                }
              }
              function probeOrigin404() {
                if (window.__linuxdoOrigin404Notified || !looksLikeOrigin404()) return;
                window.__linuxdoOrigin404Notified = true;
                window.__linuxdoShowCfMask(true);
                try {
                  window.$BRIDGE_NAME.onChallengeOriginReached('dom-observer');
                } catch (e) {}
              }
              probeOrigin404();
              if (!window.__linuxdoCfObserverInstalled) {
                window.__linuxdoCfObserverInstalled = true;
                try {
                  var observer = new MutationObserver(probeOrigin404);
                  observer.observe(document.documentElement || document, {
                    childList: true,
                    subtree: true,
                    characterData: true
                  });
                } catch (e) {}
                function notifyNav(reason) {
                  window.__linuxdoShowCfMask(true);
                  try {
                    window.$BRIDGE_NAME.onChallengeNavigating(reason);
                  } catch (e) {}
                }
                window.addEventListener('beforeunload', function () { notifyNav('beforeunload'); });
                window.addEventListener('pagehide', function () { notifyNav('pagehide'); });
              }
            })();
        """.trimIndent()

        internal fun isSuccessfulSessionAuthResult(result: JSONObject, hasSecondFactorToken: Boolean): Boolean {
            if (result.optString("phase") != "session" || result.optInt("status") != 200) return false
            val body = runCatching { JSONObject(result.optString("body")) }.getOrNull() ?: return false
            val hasError = listOf("error", "errors").any { key ->
                body.optString(key).let { it.isNotBlank() && it != "[]" && it != "null" }
            }
            return !hasError && !isSecondFactorResponse(body, hasSecondFactorToken)
        }

        /**
         * 判断 Discourse 登录响应是否要求提供/重试二步验证（2FA）。
         * 对齐 Fluxdo 与 Discourse 3.1+ 契约：
         * 1. reason 为 second_factor、invalid_second_factor、invalid_second_factor_method 或包含 second_factor；
         * 2. totp_enabled / backup_enabled / security_key_enabled / second_factor_required 标志位为 true；
         * 3. 首次未带 2FA 时，错误文案包含"双重身份验证"（如"所选双重身份验证方法无效。"）、"两步"、"二步"等。
         */
        fun isSecondFactorResponse(resObj: JSONObject?, hasSecondFactorToken: Boolean): Boolean {
            if (resObj == null) return false
            val reason = resObj.optString("reason")
            val error = resObj.optString("error").takeIf { it.isNotBlank() }
                ?: resObj.optString("errors").takeIf { it.isNotBlank() }
            val totpEnabled = resObj.optBoolean("totp_enabled")
            val backupEnabled = resObj.optBoolean("backup_enabled")
            val securityKeyEnabled = resObj.optBoolean("security_key_enabled")
            val secondFactorRequired = resObj.optBoolean("second_factor_required")
            val hasMulti2fa = resObj.has("multiple_second_factor_methods")

            val isReason2fa = reason == "second_factor" ||
                reason == "invalid_second_factor" ||
                reason == "invalid_second_factor_method" ||
                reason.contains("second_factor", ignoreCase = true)
            val isFlag2fa = totpEnabled || backupEnabled || securityKeyEnabled || secondFactorRequired || hasMulti2fa
            val isError2fa = !hasSecondFactorToken && !error.isNullOrBlank() && (
                error.contains("双重身份验证") ||
                    error.contains("两步") ||
                    error.contains("二步") ||
                    error.contains("second factor", ignoreCase = true) ||
                    error.contains("authentication code", ignoreCase = true)
            )
            return isReason2fa || isFlag2fa || isError2fa
        }

        fun extractSecondFactorMessage(resObj: JSONObject?, hasSecondFactorToken: Boolean): String {
            val error = resObj?.optString("error")?.takeIf { it.isNotBlank() }
                ?: resObj?.optString("errors")?.takeIf { it.isNotBlank() }
            return if (hasSecondFactorToken) {
                error ?: "二次验证码错误或已过期，请重新输入"
            } else {
                "需要进行二次验证 (2FA)"
            }
        }
    }
}

/**
 * Android 高版本（Android 16/17 / HyperOS 等）系统 WebView 安全创建、幂等释放与 Compose 焦点异常防护。
 */
object WebViewSafety {
    private val releasedWebViews: MutableSet<WebView> =
        java.util.Collections.newSetFromMap(java.util.WeakHashMap())

    fun tryClaimRelease(view: WebView?): Boolean {
        if (view == null) return false
        return synchronized(releasedWebViews) { releasedWebViews.add(view) }
    }

    fun isReleased(view: WebView?): Boolean {
        if (view == null) return true
        return synchronized(releasedWebViews) { releasedWebViews.contains(view) }
    }

    fun <T> createWithContextFallback(
        context: Context,
        tag: String,
        factory: (Context) -> T,
    ): T? {
        try {
            return factory(context)
        } catch (primaryErr: Throwable) {
            val appCtx = runCatching { context.applicationContext }.getOrNull()
            if (appCtx == null || appCtx === context) {
                NetDiagnostics.log("[$tag] WebView 初始化失败(${primaryErr.javaClass.simpleName}: ${primaryErr.message?.take(100)})")
                return null
            }
            return try {
                factory(appCtx).also {
                    NetDiagnostics.log("[$tag] WebView Activity 上下文初始化异常(${primaryErr.javaClass.simpleName})，已降级 applicationContext 恢复")
                }
            } catch (fallbackErr: Throwable) {
                NetDiagnostics.log("[$tag] WebView 降级初始化仍失败(${fallbackErr.javaClass.simpleName}: ${fallbackErr.message?.take(100)})")
                null
            }
        }
    }

    fun createSafeWebView(context: Context, tag: String, wrapMutable: Boolean = false): WebView? =
        createWithContextFallback(context, tag) { ctx ->
            WebView(if (wrapMutable) MutableContextWrapper(ctx) else ctx)
        }

    /**
     * 识别 Compose + AndroidView(WebView/GeckoView) 按键焦点节点失步导致的崩溃：
     * `IllegalStateException: KeyEvent can't be processed because this key input node is not active`
     */
    fun isComposeWebViewKeyDispatchCrash(err: Throwable): Boolean {
        if (err !is IllegalStateException) return false
        val msg = err.message.orEmpty()
        if (msg.contains("KeyEvent", ignoreCase = true) ||
            msg.contains("key input node", ignoreCase = true) ||
            msg.contains("FocusTarget", ignoreCase = true)
        ) {
            return true
        }
        return err.stackTrace.any { frame ->
            frame.className.startsWith("androidx.compose.ui.input.key.") ||
                frame.className.startsWith("androidx.compose.ui.focus.")
        }
    }
}
