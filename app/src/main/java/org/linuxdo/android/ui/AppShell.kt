package org.linuxdo.android.ui

import android.app.Dialog
import android.content.Context
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.roundToInt
import org.linuxdo.android.ui.screen.AttachmentDownloadManager
import org.linuxdo.android.ui.screen.AttachmentDownloadStage
import org.linuxdo.android.ui.screen.AttachmentDownloadUiState
import org.linuxdo.android.data.InternalTopicLink
import org.linuxdo.android.data.TopicRepository
import org.linuxdo.android.data.parseTopicLinkFromText
import android.graphics.Color as AndroidColor
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView as AndroidTextView
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Text
import org.linuxdo.android.ui.screen.PostAction
import org.linuxdo.android.ui.screen.PostActionIcon
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.linuxdo.android.ui.screen.openExternal
import org.linuxdo.android.net.BrowserSession
import org.linuxdo.android.net.showVerificationSheet
import org.linuxdo.android.Config
import org.linuxdo.android.data.HomeFeedType
import org.linuxdo.android.data.LauncherShortcutAction
import org.linuxdo.android.data.NotificationPollInterval
import org.linuxdo.android.data.compactCategoryGroups
import org.linuxdo.android.ui.design.IosActivityIndicator
import org.linuxdo.android.ui.design.IosMetrics
import org.linuxdo.android.ui.design.IosNavBar
import org.linuxdo.android.ui.design.IosTheme
import dev.chrisbanes.haze.HazeState
import org.linuxdo.android.ui.design.LocalFloatingBallIdleAlpha
import org.linuxdo.android.ui.design.LocalTopOverlayBottomDp
import org.linuxdo.android.ui.design.appFloatingGlassEffect
import org.linuxdo.android.ui.design.appGlassEffect
import org.linuxdo.android.ui.design.appGlassSource
import org.linuxdo.android.ui.nav.IosNavHost
import org.linuxdo.android.ui.nav.Pane
import org.linuxdo.android.ui.nav.PaneNavigator
import org.linuxdo.android.ui.nav.SPLIT_LAYOUT_MIN_WIDTH_DP
import org.linuxdo.android.ui.nav.NavStack
import org.linuxdo.android.ui.nav.Route
import org.linuxdo.android.ui.screen.TopicListScreen
import org.linuxdo.android.ui.screen.TopicDetailScreen
import org.linuxdo.android.ui.screen.CategoryListScreen
import org.linuxdo.android.ui.screen.SearchScreen
import org.linuxdo.android.ui.screen.TopicListUiState
import org.linuxdo.android.ui.screen.LoginScreen
import org.linuxdo.android.ui.screen.categoryLevelOf
import org.linuxdo.android.ui.screen.HistoryScreen
import org.linuxdo.android.ui.screen.ConnectWebSheet
import org.linuxdo.android.ui.screen.InAppBrowserSheet
import org.linuxdo.android.ui.screen.openExternal
import org.linuxdo.android.ui.screen.ChatListScreen
import org.linuxdo.android.ui.screen.ChatRoomScreen
import org.linuxdo.android.ui.screen.FollowListScreen
import org.linuxdo.android.ui.screen.BlacklistScreen
import org.linuxdo.android.ui.screen.UserCardBottomSheet
import org.linuxdo.android.ui.screen.UserProfileScreen
import org.linuxdo.android.ui.screen.PrivateMessageComposeSheet
import org.linuxdo.android.ui.nav.MainTab
import org.linuxdo.android.ui.nav.TabBar

/**
 * 应用外壳。
 *
 * 分层顺序是硬约束:全局单例 WebView 必须留在导航之外的最外层,靠 zIndex 切换显隐。
 * Login 屏使用原生 Compose，安全验证只在独立对话框中显示轻量 WebView。
 */
@Composable
fun AppShell(viewModel: MainViewModel, browser: BrowserSession) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val loginUiState by viewModel.loginUiState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    // 全局 WebView 在 CF 验证时显示；登录人机验证使用独立对话框。
    val showWeb = state.screen == Screen.Verify
    BackHandler(enabled = showWeb) { viewModel.cancelVerification() }
    val showWebLoginModal = state.screen == Screen.Login && loginUiState.showWebLoginDialog
    val accountsState by viewModel.accounts.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val fontScale by viewModel.fontScale.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val notificationPollInterval by viewModel.notificationPollInterval.collectAsStateWithLifecycle()
    val customRealtimeSeconds by viewModel.customRealtimeSeconds.collectAsStateWithLifecycle()

    LaunchedEffect(lifecycle, state.screen, state.latest.initialLoading, notificationPollInterval, customRealtimeSeconds) {
        if (state.screen == Screen.List && !state.latest.initialLoading) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.refreshUnread(force = true)
            // 前台未读角标与后台通知设置解耦：可见时按 Config.UNREAD_POLL_INTERVAL_MS（20 秒）基线轮询，
            // 只有“实时”且自定义间隔更短时才加快，下限 5 秒避免触发限频。
            val pollDelayMs = when (notificationPollInterval) {
                NotificationPollInterval.REALTIME ->
                    (customRealtimeSeconds * 1000L).coerceIn(5_000L, Config.UNREAD_POLL_INTERVAL_MS)
                else -> Config.UNREAD_POLL_INTERVAL_MS
            }
            while (true) {
                // 限流冷却期间直接睡到解封，避免按基线间隔空转
                delay(viewModel.nextUnreadPollDelayMs(pollDelayMs))
                viewModel.refreshUnread()
            }
        }
    }

    var verifyPageState by remember(showWeb) {
        mutableStateOf(if (showWeb) viewModel.verifyPageState() else BrowserSession.VerifyPageState.LOADING)
    }
    var verifyRetryAllowed by remember(showWeb) { mutableStateOf(true) }
    var verifyRetryRemainingSec by remember(showWeb) { mutableStateOf(0L) }
    var verifyStallReason by remember(showWeb) { mutableStateOf<String?>(null) }
    val verificationProbeFeedback by viewModel.verificationProbeFeedback.collectAsStateWithLifecycle()
    LaunchedEffect(showWeb) {
        if (showWeb) {
            verifyPageState = viewModel.verifyPageState()
            launch {
                // 验证页未确认需要人工交互前用原生加载层遮住 WebView；主框架报错（DoH 直连下连不上）
                // 或数秒仍未加载完则换成异常提示。
                while (showWeb) {
                    verifyPageState = viewModel.verifyPageState()
                    verifyRetryAllowed = viewModel.canRetryVerification()
                    verifyRetryRemainingSec = viewModel.verificationRetryRemainingSeconds()
                    verifyStallReason = viewModel.verifyStallReason()
                    delay(150)
                }
            }
            while (true) {
                delay(300)
                viewModel.pollVerification()
                verifyPageState = viewModel.verifyPageState()
            }
        }
    }
    val readSyncVerifyBanner by viewModel.readSyncVerifyBanner.collectAsStateWithLifecycle()
    val silentVerifyUiState by viewModel.silentVerifyUiState.collectAsStateWithLifecycle()
    var silentPillDelayElapsed by remember { mutableStateOf(false) }
    LaunchedEffect(silentVerifyUiState.phase, silentVerifyUiState.startedAtElapsed) {
        when (silentVerifyUiState.phase) {
            BrowserSession.SilentVerifyPhase.VERIFYING -> {
                silentPillDelayElapsed = false
                delay(1_800L)
                silentPillDelayElapsed = true
            }
            BrowserSession.SilentVerifyPhase.NEEDS_MANUAL,
            BrowserSession.SilentVerifyPhase.SUCCEEDED -> silentPillDelayElapsed = true
            BrowserSession.SilentVerifyPhase.IDLE -> silentPillDelayElapsed = false
        }
    }
    val challengeCircuitUntil by viewModel.challengeCircuitUntil.collectAsStateWithLifecycle()
    var challengeCircuitRemainingSec by remember { mutableStateOf(0L) }
    LaunchedEffect(challengeCircuitUntil) {
        while (true) {
            val remainingMs = if (challengeCircuitUntil <= 0L) 0L
                else challengeCircuitUntil - android.os.SystemClock.elapsedRealtime()
            challengeCircuitRemainingSec = ((remainingMs + 999L) / 1_000L).coerceAtLeast(0L)
            if (remainingMs <= 0L) break
            delay(1_000L)
        }
    }
    val attachmentDownload by AttachmentDownloadManager.state.collectAsStateWithLifecycle()

    val skinPreset by viewModel.skinPreset.collectAsStateWithLifecycle()
    val dark = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

    val glassEffectEnabled by viewModel.glassEffectEnabled.collectAsStateWithLifecycle()
    SideEffect { org.linuxdo.android.ui.design.AppGlass.userEnabled = glassEffectEnabled }
    val floatingBallIdleAlpha by viewModel.floatingBallIdleAlpha.collectAsStateWithLifecycle()

    // 桌面快捷方式：清缓存与导出日志不依赖登录和导航，启动判定结束即执行；
    // 其余入口交给 MainNavigation 在可浏览时消费，停在登录页时直接提示先登录。
    val pendingLauncherShortcut by viewModel.pendingLauncherShortcut.collectAsStateWithLifecycle()
    var showShortcutDiagnosticsExport by remember { mutableStateOf(false) }
    val shortcutContext = LocalContext.current
    LaunchedEffect(pendingLauncherShortcut, state.screen) {
        val action = pendingLauncherShortcut ?: return@LaunchedEffect
        if (state.screen == Screen.Boot) return@LaunchedEffect
        when {
            action == LauncherShortcutAction.ClearCache -> {
                viewModel.consumeLauncherShortcut(action)
                viewModel.clearLocalCachesFromShortcut()
            }
            action == LauncherShortcutAction.ExportDiagnostics -> {
                viewModel.consumeLauncherShortcut(action)
                showShortcutDiagnosticsExport = true
            }
            state.screen == Screen.Login -> {
                viewModel.consumeLauncherShortcut(action)
                Toast.makeText(shortcutContext, "请先登录账号后再使用「${action.title}」", Toast.LENGTH_SHORT).show()
            }
        }
    }

    IosTheme(dark = dark, skinPreset = skinPreset, fontScale = fontScale) {
        if (showShortcutDiagnosticsExport) {
            org.linuxdo.android.ui.screen.DiagnosticsExportDialog(
                exportBundle = viewModel::buildDiagnosticsExport,
                onDismiss = { showShortcutDiagnosticsExport = false },
            )
        }
        val mainHaze = remember(state.username) { HazeState() }
        Box(
            Modifier
                .fillMaxSize()
                .background(IosTheme.colors.groupedBackground)
                .systemBarsPadding()
                .displayCutoutPadding()
                .imePadding()
                .clipToBounds(),
        ) {
            // 顶部单槽位互斥提示区：429 熔断 > 静默验证灵动胶囊（VERIFYING 满 1.8s / SUCCEEDED） > 手动验证融合卡片
            val showCircuitBanner = challengeCircuitRemainingSec > 0L && state.screen == Screen.List
            val showSilentCapsule = state.screen == Screen.List &&
                challengeCircuitRemainingSec <= 0L &&
                silentPillDelayElapsed &&
                (silentVerifyUiState.phase == BrowserSession.SilentVerifyPhase.VERIFYING ||
                    silentVerifyUiState.phase == BrowserSession.SilentVerifyPhase.SUCCEEDED)
            val showVerifyPrompt = state.screen == Screen.List &&
                challengeCircuitRemainingSec <= 0L &&
                !showSilentCapsule &&
                (readSyncVerifyBanner || (silentPillDelayElapsed && silentVerifyUiState.phase == BrowserSession.SilentVerifyPhase.NEEDS_MANUAL))
            val activeTopOverlayKind = when {
                showCircuitBanner -> 1
                showSilentCapsule -> 2
                showVerifyPrompt -> 3
                else -> 0
            }
            var topOverlayHeightDp by remember(activeTopOverlayKind) { mutableStateOf(0.dp) }
            val density = LocalDensity.current
            val topOverlayFallbackHeight = when (activeTopOverlayKind) {
                1, 3 -> 60.dp
                2 -> 40.dp
                else -> 0.dp
            }
            val topOverlayBottomDp = if (activeTopOverlayKind != 0) {
                IosMetrics.navBarHeight + 8.dp + (if (topOverlayHeightDp > 0.dp) topOverlayHeightDp else topOverlayFallbackHeight)
            } else {
                0.dp
            }

            // 验证期间保留导航的组合身份，返回后恢复原页面与滚动位置。
            if (state.username != null || state.screen == Screen.List) {
                CompositionLocalProvider(
                    LocalFloatingBallIdleAlpha provides floatingBallIdleAlpha,
                    LocalTopOverlayBottomDp provides topOverlayBottomDp,
                ) {
                    key(state.username) { MainNavigation(state, viewModel, lifecycle, mainHaze) }
                }
            }

            if (state.screen == Screen.Boot) BootScreen()

            if (showCircuitBanner) {
                ChallengeCircuitBanner(
                    remainingSec = challengeCircuitRemainingSec,
                    onRetry = viewModel::retryAfterChallengeCircuit,
                    dark = dark,
                    hazeState = mainHaze,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = IosMetrics.navBarHeight + 8.dp, start = 14.dp, end = 14.dp)
                        .widthIn(max = 460.dp)
                        .onSizeChanged { if (activeTopOverlayKind == 1 && it.height > 0) topOverlayHeightDp = with(density) { it.height.toDp() } }
                        .zIndex(6f),
                )
            }

            AnimatedVisibility(
                visible = showSilentCapsule,
                enter = slideInVertically(
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    initialOffsetY = { -it - 24 },
                ) + fadeIn(animationSpec = tween(durationMillis = 220)),
                exit = slideOutVertically(
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                    targetOffsetY = { -it - 24 },
                ) + fadeOut(animationSpec = tween(durationMillis = 160)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = IosMetrics.navBarHeight + 8.dp, start = 16.dp, end = 16.dp)
                    .zIndex(6f),
            ) {
                SilentVerifyCapsule(
                    uiState = silentVerifyUiState,
                    onPromote = { viewModel.promoteSilentVerification(fromReadSync = readSyncVerifyBanner) },
                    hazeState = mainHaze,
                    modifier = Modifier.onSizeChanged {
                        if (activeTopOverlayKind == 2 && it.height > 0) {
                            topOverlayHeightDp = with(density) { it.height.toDp() }
                        }
                    },
                )
            }

            AnimatedVisibility(
                visible = showVerifyPrompt,
                enter = slideInVertically(
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    initialOffsetY = { -it - 24 },
                ) + fadeIn(animationSpec = tween(durationMillis = 220)),
                exit = slideOutVertically(
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                    targetOffsetY = { -it - 24 },
                ) + fadeOut(animationSpec = tween(durationMillis = 160)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = IosMetrics.navBarHeight + 8.dp, start = 14.dp, end = 14.dp)
                    .widthIn(max = 460.dp)
                    .zIndex(6f),
            ) {
                ReadSyncVerifyBanner(
                    promotableReady = silentVerifyUiState.phase == BrowserSession.SilentVerifyPhase.NEEDS_MANUAL && silentVerifyUiState.promotableReady,
                    onVerify = {
                        if (silentVerifyUiState.phase == BrowserSession.SilentVerifyPhase.NEEDS_MANUAL) {
                            viewModel.promoteSilentVerification(fromReadSync = true)
                        } else {
                            viewModel.openReadSyncVerification()
                        }
                    },
                    onDismiss = viewModel::dismissSilentVerifyCapsule,
                    dark = dark,
                    hazeState = mainHaze,
                    modifier = Modifier.onSizeChanged {
                        if (activeTopOverlayKind == 3 && it.height > 0) {
                            topOverlayHeightDp = with(density) { it.height.toDp() }
                        }
                    },
                )
            }

            // 原生登录页面。
            if (state.screen == Screen.Login) {
                LoginScreen(
                    state = loginUiState,
                    onPasswordLogin = viewModel::loginWithPassword,
                    onSendEmailCode = viewModel::sendLoginEmail,
                    onEmailCodeLogin = viewModel::loginWithEmailCode,
                    onDismissError = viewModel::dismissLoginError,
                    onResetSecondFactor = viewModel::resetSecondFactor,
                    onOpenWebLogin = viewModel::openWebLoginModal,
                    onStartWebAuth = viewModel::startWebAuth,
                    onDismissRiskControl = viewModel::dismissRiskControlDialog,
                    onCancelWebAuth = viewModel::cancelWebAuth,
                    onCancel = if (viewModel.canCancelAddAccount()) viewModel::cancelAddAccount else null,
                    onQrLogin = viewModel::loginWithQrPayload,
                    exportDiagnosticsBundle = viewModel::buildDiagnosticsExport,
                )
            }

            // CF 的全屏验证和后台 WebView 使用全局页面内 AndroidView；登录人机验证在弹框中。
            if (!showWebLoginModal) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(if (showWeb) 2f else -1f)
                        .then(if (showWeb) Modifier.background(IosTheme.colors.groupedBackground) else Modifier),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = if (showWeb) {
                            Modifier
                                .fillMaxSize()
                                .padding(top = IosMetrics.navBarHeight)
                        } else {
                            Modifier.fillMaxSize()
                        },
                    ) {
                        val context = LocalContext.current
                        if (showWeb) {
                            WebTopBar(
                                screen = state.screen,
                                onCancel = viewModel::cancelVerification,
                                onRetry = viewModel::retryVerification,
                                retryEnabled = verifyRetryAllowed,
                                retryRemainingSeconds = verifyRetryRemainingSec,
                            )
                        }
                        val webReady = !showWeb || verifyPageState == BrowserSession.VerifyPageState.READY
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clipToBounds(),
                        ) {
                            AndroidView(
                                factory = { browser.attach(context) },
                                onRelease = { browser.detach() },
                                // 保持 View.VISIBLE 让 Chromium/Turnstile 正常跑帧，未就绪或已回源 404 时用 alpha=0f + 原生遮罩层挡住画面
                                update = { view ->
                                    if (view.visibility != android.view.View.VISIBLE) {
                                        view.visibility = android.view.View.VISIBLE
                                    }
                                    val targetAlpha = if (webReady) 1f else 0f
                                    if (view.alpha != targetAlpha) view.alpha = targetAlpha
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (!webReady) {
                                VerifyLoadingLayer(
                                    state = verifyPageState,
                                    feedback = verificationProbeFeedback,
                                    stallReason = verifyStallReason,
                                    retryEnabled = verifyRetryAllowed,
                                    retryRemainingSeconds = verifyRetryRemainingSec,
                                    onRetry = viewModel::retryVerification,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(IosTheme.colors.groupedBackground)
                                        .pointerInput(Unit) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    awaitPointerEvent()
                                                }
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
            }
            else {
                NativeWebLoginDialog(browser, viewModel::closeWebLoginModal, dark)
            }

            val downloadContext = LocalContext.current
            var lastShownDownload by remember { mutableStateOf<AttachmentDownloadUiState?>(null) }
            if (attachmentDownload != null) {
                lastShownDownload = attachmentDownload
            }
            AnimatedVisibility(
                visible = attachmentDownload != null,
                enter = slideInVertically(
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    initialOffsetY = { -it - 32 },
                ) + fadeIn(animationSpec = tween(durationMillis = 220)),
                exit = slideOutVertically(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                    targetOffsetY = { -it - 32 },
                ) + fadeOut(animationSpec = tween(durationMillis = 180)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp, start = 14.dp, end = 14.dp)
                    .widthIn(max = 420.dp)
                    .zIndex(8f),
            ) {
                val cardState = attachmentDownload ?: lastShownDownload
                if (cardState != null) {
                    AttachmentDownloadOverlayCard(
                        state = cardState,
                        dark = dark,
                        onCancel = { AttachmentDownloadManager.cancelCurrent(downloadContext) },
                        onRetry = { AttachmentDownloadManager.retryLast(downloadContext) },
                        onOpen = { uri, mime -> openDownloadedAttachment(downloadContext, uri, mime) },
                        onDismiss = { AttachmentDownloadManager.dismiss() },
                    )
                }
            }

            val updateInfo = updateState.updateInfo
            if (updateState.showDialog && updateInfo != null) {
                UpdateDialog(
                    currentVersion = updateState.currentVersion,
                    info = updateInfo,
                    stage = updateState.apkStage,
                    downloadedBytes = updateState.apkDownloadedBytes,
                    totalBytes = updateState.apkTotalBytes,
                    errorMessage = updateState.apkError,
                    pendingConfirmIntent = updateState.pendingInstallConfirmIntent,
                    onConfirmIntentLaunched = viewModel::consumeInstallConfirmIntent,
                    onConfirmIntentLaunchFailed = viewModel::onInstallConfirmLaunchFailed,
                    onStartDownload = viewModel::startApkUpdate,
                    onRetryInstall = viewModel::retryApkInstallOrDownload,
                    onRetryAfterPermission = viewModel::retryApkUpdateAfterPermission,
                    onCancelDownload = viewModel::cancelApkUpdate,
                    onDismiss = viewModel::dismissUpdateDialog,
                )
            }
        }
    }
}

/** 挑战型 429 熔断期间的磨玻璃提示条：自动请求已全部暂停，「重试」每分钟最多放行一次前台探测。 */
@Composable
private fun ChallengeCircuitBanner(
    remainingSec: Long,
    onRetry: () -> Unit,
    dark: Boolean,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier,
) {
    val warnAccent = if (dark) Color(0xFFF59E0B) else Color(0xFFD97706)
    val minutes = remainingSec / 60L
    val seconds = remainingSec % 60L
    val countdown = if (minutes > 0L) "${minutes}分${seconds}秒" else "${seconds}秒"
    val cardShape = RoundedCornerShape(16.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(10.dp, cardShape, ambientColor = warnAccent.copy(alpha = 0.16f))
            .appFloatingGlassEffect(hazeState, cardShape)
            .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(warnAccent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            VerifyShieldCanvasIcon(color = warnAccent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = "站点暂时限制访问，约 $countdown 后恢复，可重试或切换网络",
            color = IosTheme.colors.label,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(warnAccent.copy(alpha = 0.16f))
                .clickable(onClick = onRetry)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("重试", fontSize = 12.5.sp, color = warnAccent, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 离屏静默过盾灵动悬浮胶囊：仅在静默校验耗时 > 1.8s 或通过瞬时反馈时现身，不遮挡主列表。 */
@Composable
private fun SilentVerifyCapsule(
    uiState: BrowserSession.SilentVerifyUiState,
    onPromote: () -> Unit,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier,
) {
    val accent = IosTheme.colors.accent
    val successGreen = if (IosTheme.colors.isDark) Color(0xFF30D158) else Color(0xFF2E7D32)
    val pillShape = RoundedCornerShape(50)
    val infiniteTransition = rememberInfiniteTransition(label = "silent-verify-ring")
    val ringAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
        label = "ringAngle",
    )

    Box(
        modifier = modifier
            .shadow(12.dp, pillShape, ambientColor = accent.copy(alpha = 0.22f))
            .appFloatingGlassEffect(hazeState, pillShape)
            .clickable(enabled = uiState.phase == BrowserSession.SilentVerifyPhase.VERIFYING, onClick = onPromote)
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
    ) {
        AnimatedContent(
            targetState = uiState.phase,
            transitionSpec = {
                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
            },
            label = "silentVerifyCapsulePhase",
        ) { phase ->
            when (phase) {
                BrowserSession.SilentVerifyPhase.SUCCEEDED -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(successGreen.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.size(13.dp)) {
                                drawPath(
                                    path = Path().apply {
                                        moveTo(size.width * 0.18f, size.height * 0.52f)
                                        lineTo(size.width * 0.42f, size.height * 0.76f)
                                        lineTo(size.width * 0.84f, size.height * 0.26f)
                                    },
                                    color = successGreen,
                                    style = Stroke(width = 2.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "安全验证已通过",
                            style = IosTheme.type.footnote.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                            color = IosTheme.colors.label,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.size(22.dp)) {
                                drawArc(
                                    color = accent.copy(alpha = 0.20f),
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = 1.6f * density),
                                )
                                drawArc(
                                    color = accent,
                                    startAngle = ringAngle,
                                    sweepAngle = 110f,
                                    useCenter = false,
                                    style = Stroke(width = 1.8f * density, cap = StrokeCap.Round),
                                )
                            }
                            VerifyShieldCanvasIcon(color = accent, modifier = Modifier.size(12.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "正在自动安全验证…",
                            style = IosTheme.type.footnote.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                            color = IosTheme.colors.label,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accent.copy(alpha = 0.13f))
                                .clickable(onClick = onPromote)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "查看",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 自绘盾牌矢量徽标，确保深浅色与六套皮肤下边缘清晰锐利。 */
@Composable
internal fun VerifyShieldCanvasIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.08f)
            lineTo(w * 0.86f, h * 0.23f)
            lineTo(w * 0.86f, h * 0.51f)
            cubicTo(w * 0.86f, h * 0.74f, w * 0.69f, h * 0.88f, w * 0.50f, h * 0.94f)
            cubicTo(w * 0.31f, h * 0.88f, w * 0.14f, h * 0.74f, w * 0.14f, h * 0.51f)
            lineTo(w * 0.14f, h * 0.23f)
            close()
        }
        drawPath(
            path = shield,
            color = color,
            style = Stroke(width = 1.8f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** 阅读同步或离屏预热待交互验证的磨玻璃浮卡：支持直接零重载原地升格验证。 */
@Composable
private fun ReadSyncVerifyBanner(
    promotableReady: Boolean = false,
    onVerify: () -> Unit,
    onDismiss: () -> Unit,
    dark: Boolean,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier,
) {
    val accent = IosTheme.colors.accent
    val badgeAmber = if (dark) Color(0xFFF59E0B) else Color(0xFFD97706)
    val cardShape = RoundedCornerShape(16.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(12.dp, cardShape, ambientColor = badgeAmber.copy(alpha = 0.14f))
            .appFloatingGlassEffect(hazeState, cardShape)
            .clickable(onClickLabel = "进行安全验证", onClick = onVerify)
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(badgeAmber.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            VerifyShieldCanvasIcon(color = badgeAmber, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = if (promotableReady) "安全验证已就绪" else "需要完成安全验证",
                style = IosTheme.type.footnote.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                color = IosTheme.colors.label,
                maxLines = 1,
            )
            Text(
                text = if (promotableReady) "点击即刻点选完成，无需重新加载" else "阅读进度同步触发 Cloudflare 防护",
                style = IosTheme.type.caption.copy(fontSize = 11.5.sp),
                color = IosTheme.colors.secondaryLabel,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(accent)
                .clickable(onClick = onVerify)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("去验证", fontSize = 12.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "忽略",
                tint = IosTheme.colors.secondaryLabel,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

/** 验证页加载层：居中质感卡片呈现；验证页打不开，或验证通过但 App 请求仍被拦截时提供清晰诊断与重试。 */
@Composable
private fun VerifyLoadingLayer(
    state: BrowserSession.VerifyPageState,
    feedback: TopicRepository.VerificationProbeResult?,
    stallReason: String?,
    retryEnabled: Boolean,
    retryRemainingSeconds: Long,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = IosTheme.colors.accent
    val warnColor = if (IosTheme.colors.isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
    val cardShape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier.padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        val failure = when (state) {
            BrowserSession.VerifyPageState.STALLED -> "验证未完成" to (stallReason ?: "验证页面或组件尚未准备好，请检查网络后重试")
            BrowserSession.VerifyPageState.MISMATCH -> when (feedback?.outcome) {
                TopicRepository.VerificationProbeOutcome.CHALLENGED ->
                    "App 请求仍被安全验证拦截" to
                        "网页验证已通过（${feedback.detail ?: "复核被拦截"}），但 App 数据通道仍被 Cloudflare 拦截。\n" +
                        "原因多为验证页与 App 通道的网络出口、代理分流或 DoH/直连节点不一致。\n" +
                        "请点击「重试」；若持续出现，请切换网络、关闭冲突代理或调整 DoH 设置。"
                TopicRepository.VerificationProbeOutcome.RATE_LIMITED ->
                    "触发请求速率限制" to buildString {
                        append(feedback.detail ?: "站点暂时限流")
                        if (retryRemainingSeconds > 0L) {
                            append("，请等待约 ")
                            append(retryRemainingSeconds)
                            append(" 秒冷却结束后重试，避免连续点击加重风控。")
                        } else {
                            append("，冷却已结束，现在可点击「重试」。")
                        }
                    }
                TopicRepository.VerificationProbeOutcome.INCONCLUSIVE -> if ((feedback.status ?: 0) >= 500) {
                    "站点服务暂不可用 (HTTP ${feedback.status})" to
                        "网页验证已通过，但复核时${feedback.detail ?: "收到服务端异常"}。\n" +
                        "已保留当前验证凭据，请稍后点击「重试」直接重新确认连接。"
                } else {
                    "连接尚未确认恢复" to
                        "网页验证已通过，但复核时${feedback.detail ?: "请求超时或网络中断"}。\n" +
                        "已保留当前验证凭据，点击「重试」将直接重新检查连接（无需重过验证码）。"
                }
                else -> "App 连接尚未恢复" to "尚未确认 App 连接恢复（${feedback?.detail ?: "请稍后重试"}）。"
            }
            else -> null
        }

        Column(
            modifier = Modifier
                .widthIn(max = 336.dp)
                .fillMaxWidth()
                .shadow(14.dp, cardShape, ambientColor = Color.Black.copy(alpha = 0.08f))
                .clip(cardShape)
                .background(IosTheme.colors.card)
                .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.45f), cardShape)
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (failure != null) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(warnColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    VerifyShieldCanvasIcon(color = warnColor, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = failure.first,
                    style = IosTheme.type.navTitle,
                    color = IosTheme.colors.label,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Text(
                    text = failure.second,
                    color = IosTheme.colors.secondaryLabel,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(18.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (retryEnabled) accent else IosTheme.colors.fieldBackground)
                        .clickable(enabled = retryEnabled, onClick = onRetry)
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (retryEnabled) "立即重试" else if (retryRemainingSeconds > 0L) "等待后重试 (${retryRemainingSeconds}s)" else "等待后重试",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (retryEnabled) Color.White else IosTheme.colors.secondaryLabel,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) {
                    IosActivityIndicator(diameter = 24.dp)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (state == BrowserSession.VerifyPageState.CONFIRMING) "正在确认连接" else "安全验证准备中",
                    style = IosTheme.type.navTitle,
                    color = IosTheme.colors.label,
                )
                Text(
                    text = if (state == BrowserSession.VerifyPageState.CONFIRMING) {
                        when (feedback?.outcome) {
                            TopicRepository.VerificationProbeOutcome.RATE_LIMITED ->
                                if (retryRemainingSeconds > 0L) "触发请求速率限制，约 ${retryRemainingSeconds} 秒后自动重探连接。"
                                else "站点暂时限流，正在等待后再检查连接。"
                            TopicRepository.VerificationProbeOutcome.INCONCLUSIVE ->
                                "连接复核暂未成功（${feedback.detail ?: "网络波动或超时"}），稍后会自动再试。"
                            TopicRepository.VerificationProbeOutcome.CHALLENGED ->
                                "App 请求仍被拦截（${feedback.detail ?: "需安全验证"}），正在换连重试确认。"
                            else -> "正在确认 App 数据通道恢复，遇到限流时会自动等待复核。"
                        }
                    } else "正在通过加密直连通道加载安全验证组件…",
                    color = IosTheme.colors.secondaryLabel,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun NativeWebLoginDialog(
    browser: BrowserSession,
    onClose: () -> Unit,
    dark: Boolean,
) {
    val context = LocalContext.current
    DisposableEffect(browser, context, dark) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val surfaceColor = if (dark) AndroidColor.rgb(28, 28, 30) else AndroidColor.WHITE
        val labelColor = if (dark) AndroidColor.rgb(245, 245, 247) else AndroidColor.rgb(28, 28, 30)
        val secondaryColor = if (dark) AndroidColor.rgb(142, 142, 147) else AndroidColor.rgb(142, 142, 147)
        val dividerColor = if (dark) AndroidColor.rgb(56, 56, 58) else AndroidColor.rgb(229, 229, 234)
        val dialog = Dialog(context)
        var dismissedByComposition = false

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
        val icon = AndroidTextView(context).apply {
            text = "🛡️"
            gravity = Gravity.CENTER_VERTICAL
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        }
        val title = AndroidTextView(context).apply {
            text = "安全验证"
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(labelColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(8), 0, 0, 0)
        }
        val close = AndroidTextView(context).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(secondaryColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (dark) AndroidColor.rgb(44, 44, 46) else AndroidColor.rgb(242, 242, 247))
            }
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(icon, LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.MATCH_PARENT))
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        header.addView(close, LinearLayout.LayoutParams(dp(30), dp(30)))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)))
        root.addView(View(context).apply { setBackgroundColor(dividerColor) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

        val webView = browser.attachAuth(context)
        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnDismissListener {
            if (!dismissedByComposition) onClose()
        }
        dialog.showVerificationSheet(root, dark)
        webView.requestFocus()

        onDispose {
            dismissedByComposition = true
            dialog.setOnDismissListener(null)
            root.removeView(webView)
            dialog.dismiss()
            browser.detachAuth(webView)
        }
    }
}

@Composable
private fun MainNavigation(
    state: UiState,
    viewModel: MainViewModel,
    lifecycle: Lifecycle,
    mainHaze: HazeState,
) {
    val stacks = MainTab.entries.associateWith { tab ->
        key(tab) { rememberSaveable(saver = NavStack.Saver) { NavStack(tab.root) } }
    }
    val scrollRequests = MainTab.entries.associateWith { tab ->
        key(tab) { rememberSaveable { mutableIntStateOf(0) } }
    }
    var selected by rememberSaveable { mutableStateOf(MainTab.Latest) }
    var messageSubTab by rememberSaveable { mutableIntStateOf(0) } // 0: 通知(默认), 1: 聊天
    val holder = rememberSaveableStateHolder()
    val stack = stacks.getValue(selected)
    // ── 平板 / 折叠屏左右分栏：窗口宽度 >= 680dp 且开关开启时，话题详情放进右栏 ──
    val splitLayoutEnabled by viewModel.splitLayoutEnabled.collectAsStateWithLifecycle()
    val splitPaneFraction by viewModel.splitPaneFraction.collectAsStateWithLifecycle()
    val wideWindow = LocalConfiguration.current.screenWidthDp >= SPLIT_LAYOUT_MIN_WIDTH_DP
    var splitTemporarilySingle by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(wideWindow) { if (!wideWindow) splitTemporarilySingle = false }
    val splitActive = splitLayoutEnabled && wideWindow && !splitTemporarilySingle
    /** 页面之外（通知、剪贴板、快捷方式、弹层）发起的导航统一走左栏导航器：话题进右栏，其他页面留在左栏。 */
    fun primaryNavigatorOf(tab: MainTab) = PaneNavigator(stacks.getValue(tab), Pane.Primary, splitActive)
    val primaryNav = primaryNavigatorOf(selected)
    val splitDetailOpen = splitActive && PaneNavigator.splitIndexOf(stack.entries, true) < stack.entries.size
    val scrollToTopRequest = scrollRequests.getValue(selected).intValue
    val feedStates by viewModel.feedStates.collectAsStateWithLifecycle()
    val details by viewModel.details.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val categorySubTab by viewModel.categorySubTab.collectAsStateWithLifecycle()
    val tagsState by viewModel.tags.collectAsStateWithLifecycle()
    val tagSearchQuery by viewModel.tagSearchQuery.collectAsStateWithLifecycle()
    val tagTopics by viewModel.tagTopics.collectAsStateWithLifecycle()
    val categoryTopics by viewModel.categoryTopics.collectAsStateWithLifecycle()
    val userTopicStates by viewModel.userTopicStates.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val topicSearch by viewModel.topicSearch.collectAsStateWithLifecycle()
    val metadataEditor by viewModel.metadataEditor.collectAsStateWithLifecycle()
    val metadataUpdated by viewModel.metadataUpdated.collectAsStateWithLifecycle()
    LaunchedEffect(metadataUpdated) {
        metadataUpdated?.let { value -> stacks.values.forEach { it.updateTopicTitle(value.topicId, value.title) } }
    }
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val userBadges by viewModel.userBadges.collectAsStateWithLifecycle()
    val isUserBadgesLoading by viewModel.isUserBadgesLoading.collectAsStateWithLifecycle()
    val notificationFilter by viewModel.notificationFilter.collectAsStateWithLifecycle()
    val composer by viewModel.composer.collectAsStateWithLifecycle()
    val topicCreator by viewModel.topicCreator.collectAsStateWithLifecycle()
    val drafts by viewModel.drafts.collectAsStateWithLifecycle()
    val pendingPosts by viewModel.pendingPosts.collectAsStateWithLifecycle()
    val inviteLinks by viewModel.inviteLinks.collectAsStateWithLifecycle()
    val exportSheetState by viewModel.exportSheetState.collectAsStateWithLifecycle()
    val accountState by viewModel.accounts.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val userCard by viewModel.userCard.collectAsStateWithLifecycle()
    val followList by viewModel.followList.collectAsStateWithLifecycle()
    val trustReport by viewModel.trustReport.collectAsStateWithLifecycle()
    val ldcState by viewModel.ldcState.collectAsStateWithLifecycle()
    val cdkScoreState by viewModel.cdkScore.collectAsStateWithLifecycle()
    val chat by viewModel.chat.collectAsStateWithLifecycle()
    val chatUnread = remember(chat.channels) {
        chat.channels.filter { it.membership?.muted != true }.sumOf { it.unreadCount }
    }
    val skinPreset by viewModel.skinPreset.collectAsStateWithLifecycle()
    val userRepliesStates by viewModel.userRepliesStates.collectAsStateWithLifecycle()
    val topicSortOrder by viewModel.topicSortOrder.collectAsStateWithLifecycle()
    val topicSortAscending by viewModel.topicSortAscending.collectAsStateWithLifecycle()
    val floatingBallEnabled by viewModel.floatingBallEnabled.collectAsStateWithLifecycle()
    val floatingBallActions by viewModel.floatingBallActions.collectAsStateWithLifecycle()
    val launcherShortcutActions by viewModel.launcherShortcutActions.collectAsStateWithLifecycle()
    val floatingBallXRatio by viewModel.floatingBallXRatio.collectAsStateWithLifecycle()
    val floatingBallYRatio by viewModel.floatingBallYRatio.collectAsStateWithLifecycle()
    val floatingBallOnRight by viewModel.floatingBallOnRight.collectAsStateWithLifecycle()
    val treeView by viewModel.treeView.collectAsStateWithLifecycle()
    val fontScale by viewModel.fontScale.collectAsStateWithLifecycle()
    val showTopicScrollbar by viewModel.showTopicScrollbar.collectAsStateWithLifecycle()
    val glassEffectEnabled by viewModel.glassEffectEnabled.collectAsStateWithLifecycle()
    val syncReadProgress by viewModel.syncReadProgress.collectAsStateWithLifecycle()
    val showUnreadDot by viewModel.showUnreadDot.collectAsStateWithLifecycle()
    val unreadDotPosition by viewModel.unreadDotPosition.collectAsStateWithLifecycle()
    val seeSignatures by viewModel.seeSignatures.collectAsStateWithLifecycle()
    val signatureSyncBusy by viewModel.signatureSyncBusy.collectAsStateWithLifecycle()
    val signatureSyncNotice by viewModel.signatureSyncNotice.collectAsStateWithLifecycle()
    val showTopicUnreadDot by viewModel.showTopicUnreadDot.collectAsStateWithLifecycle()
    val topicUnreadDotPosition by viewModel.topicUnreadDotPosition.collectAsStateWithLifecycle()
    val isBottomBarVisible by viewModel.isBottomBarVisible.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val autoRefreshIncoming by viewModel.autoRefreshIncoming.collectAsStateWithLifecycle()
    val autoRefreshInterval by viewModel.autoRefreshInterval.collectAsStateWithLifecycle()
    val autoReadClipboardEnabled by viewModel.autoReadClipboardEnabled.collectAsStateWithLifecycle()
    val detectedClipboardTarget by viewModel.detectedClipboardTarget.collectAsStateWithLifecycle()
    val backgroundNotification by viewModel.backgroundNotification.collectAsStateWithLifecycle()
    val notificationPollInterval by viewModel.notificationPollInterval.collectAsStateWithLifecycle()
    val notificationScope by viewModel.notificationScope.collectAsStateWithLifecycle()
    val customRealtimeSeconds by viewModel.customRealtimeSeconds.collectAsStateWithLifecycle()
    val keepAliveService by viewModel.keepAliveService.collectAsStateWithLifecycle()
    val pendingNotificationTarget by viewModel.pendingNotificationTarget.collectAsStateWithLifecycle()
    // ── DoH 状态 ─────────────────────────────────────────────────────────────────
    val dohEnabled by viewModel.dohEnabled.collectAsStateWithLifecycle()
    val dohServers by viewModel.dohServers.collectAsStateWithLifecycle()
    val selectedDohServerUrl by viewModel.selectedDohServerUrl.collectAsStateWithLifecycle()
    val dohAutoFailover by viewModel.dohAutoFailover.collectAsStateWithLifecycle()
    val dohAutoOptimize by viewModel.dohAutoOptimize.collectAsStateWithLifecycle()
    val dohForceOverProxy by viewModel.dohForceOverProxy.collectAsStateWithLifecycle()
    val dohLatencies by viewModel.dohLatencies.collectAsStateWithLifecycle()
    val dohSummaries by viewModel.dohSummaries.collectAsStateWithLifecycle()
    val isTestingAllDoh by viewModel.isTestingAllDoh.collectAsStateWithLifecycle()
    val smartRouteMode by viewModel.smartRouteMode.collectAsStateWithLifecycle()
    val smartDirectLatency by viewModel.smartDirectLatency.collectAsStateWithLifecycle()
    val smartDohLatency by viewModel.smartDohLatency.collectAsStateWithLifecycle()
    val smartRouteSummary by viewModel.smartRouteSummary.collectAsStateWithLifecycle()
    val isSmartEvaluating by viewModel.isSmartEvaluating.collectAsStateWithLifecycle()
    val isSelfHealing by viewModel.isSelfHealing.collectAsStateWithLifecycle()
    val feedGraphicMode by viewModel.feedGraphicMode.collectAsStateWithLifecycle()
    val feedDisplayMode by viewModel.feedDisplayMode.collectAsStateWithLifecycle()
    val listCoverGuardMode by viewModel.listCoverGuardMode.collectAsStateWithLifecycle()
    val blockedUsers by viewModel.blockedUsers.collectAsStateWithLifecycle()
    val blockedUsernameSet = remember(blockedUsers) { blockedUsers.map { it.username.lowercase() }.toSet() }
    val savedTopics by viewModel.savedTopics.collectAsStateWithLifecycle()
    val savedTopicsUserId by viewModel.savedTopicsUserId.collectAsStateWithLifecycle()
    val savedTopicsBusy by viewModel.savedTopicsBusy.collectAsStateWithLifecycle()
    val savedTopicsNotice by viewModel.savedTopicsNotice.collectAsStateWithLifecycle()
    val canUndoSavedTopics by viewModel.canUndoSavedTopics.collectAsStateWithLifecycle()
    var showSavedTopics by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(savedTopicsNotice) {
        if (savedTopicsNotice != null) {
            delay(if (canUndoSavedTopics) 6_000L else 3_000L)
            viewModel.clearSavedTopicsNotice()
        }
    }

    LaunchedEffect(pendingNotificationTarget) {
        val target = pendingNotificationTarget ?: return@LaunchedEffect
        selected = MainTab.Latest
        val stack = stacks.getValue(MainTab.Latest)
        val currentRoute = stack.current
        if (currentRoute is Route.TopicDetail && currentRoute.topicId == target.topicId) {
            viewModel.loadTopic(
                target.topicId,
                postNumber = target.postNumber,
                resumePostNumber = viewModel.resolveResumePostNumber(target.topicId, target.postNumber),
                fromNotification = true,
            )
        } else {
            primaryNavigatorOf(MainTab.Latest).push(Route.TopicDetail(target.topicId, "", target.postNumber))
        }
        viewModel.clearPendingNotificationTarget()
    }

    LaunchedEffect(stack.current) {
        val currentRoute = stack.current
        val isList = currentRoute is Route.TopicList || currentRoute is Route.CategoryTopics || currentRoute is Route.UserTopics || currentRoute is Route.TagTopics
        val isDetail = currentRoute is Route.TopicDetail || currentRoute is Route.Chat || currentRoute is Route.ChatRoom
        if (!isList && !isDetail) {
            viewModel.setBarsVisible(true)
        }
    }

    val context = LocalContext.current

    LaunchedEffect(autoReadClipboardEnabled) {
        if (autoReadClipboardEnabled) {
            viewModel.checkClipboard(context)
        }
    }

    DisposableEffect(lifecycle, autoReadClipboardEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && autoReadClipboardEnabled) {
                viewModel.checkClipboard(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
        }
    }
    val browsing = state.screen == Screen.List
    LaunchedEffect(browsing, savedTopicsUserId) {
        if (!browsing || savedTopicsUserId <= 0L) showSavedTopics = false
    }
    var detailOverlay by rememberSaveable { mutableStateOf(false) }
    var showConnectSheet by rememberSaveable { mutableStateOf(false) }
    var exportSheetTopicId by rememberSaveable { mutableStateOf<Long?>(null) }
    var privateMessageRecipient by rememberSaveable { mutableStateOf<String?>(null) }
    var globalBrowserUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var showQrLoginShare by remember { mutableStateOf(false) }
    var browserAccountId by remember { mutableStateOf(savedTopicsUserId) }
    LaunchedEffect(savedTopicsUserId, accountState.switching) {
        if (browserAccountId != savedTopicsUserId || accountState.switching) {
            globalBrowserUrl = null
            org.linuxdo.android.ui.screen.MiniAppSessionPool.destroyCurrent()
        }
        browserAccountId = savedTopicsUserId
    }
    val contentObscured = topicCreator.open || composer.open || detailOverlay || showSavedTopics || topicSearch.open || metadataEditor.open ||
        showConnectSheet || exportSheetTopicId != null || globalBrowserUrl != null || privateMessageRecipient != null || accountState.switching ||
        userCard.loading || userCard.user != null || userCard.error != null
    val visibleRoute = stack.current
    val probeRoute = if (splitActive) primaryNav.current else visibleRoute
    val navigationLifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val listForeground = navigationLifecycleState.isAtLeast(Lifecycle.State.RESUMED) && !contentObscured
    DisposableEffect(lifecycle, probeRoute, visibleRoute, browsing, contentObscured, state.homeFeed) {
        fun updateProbeVisibility() {
            val category = probeRoute as? Route.CategoryTopics
            val visible = browsing && !contentObscured &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                (probeRoute == Route.TopicList || category != null)
            viewModel.setAutoProbeVisible(visible, category?.categoryId, category?.slug)
            val previewVisible = browsing && !contentObscured &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                (probeRoute == Route.TopicList || category != null || probeRoute is Route.TagTopics)
            viewModel.setPreviewListVisible(previewVisible)
        }
        val observer = LifecycleEventObserver { _, _ -> updateProbeVisibility() }
        lifecycle.addObserver(observer)
        updateProbeVisibility()
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.setAutoProbeVisible(false)
            viewModel.setPreviewListVisible(false)
        }
    }
    val openNotifications = {
        messageSubTab = 0
        if (primaryNav.current != Route.Notifications) primaryNav.push(Route.Notifications)
        viewModel.loadProfile(org.linuxdo.android.data.ProfileSection.Notifications, refresh = true)
        viewModel.refreshUnread(force = true)
    }

    var lastExitBackPressAt by remember { mutableLongStateOf(0L) }
    var exitHintToast by remember { mutableStateOf<Toast?>(null) }
    BackHandler(enabled = browsing && !stack.canPop && !contentObscured) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastExitBackPressAt <= 2_000L) {
            exitHintToast?.cancel()
            findHostActivity(context)?.finish()
        } else {
            lastExitBackPressAt = now
            exitHintToast?.cancel()
            exitHintToast = Toast.makeText(context, "再按一次退出", Toast.LENGTH_SHORT).also { it.show() }
        }
    }

    val openChatInMessages = {
        messageSubTab = 1
        selected = MainTab.Messages
        stacks.getValue(MainTab.Messages).popToRoot()
    }

    val ldcRewardActions = remember(viewModel) {
        org.linuxdo.android.ui.screen.LdcRewardActions(
            maskedClientId = viewModel::ldcRewardMaskedClientId,
            saveCredentials = viewModel::saveLdcRewardCredentials,
            clearCredentials = viewModel::clearLdcRewardCredentials,
            cooldownSeconds = viewModel::ldcRewardCooldownSeconds,
            distribute = viewModel::distributeLdcReward,
            openUrl = { url -> globalBrowserUrl = url },
        )
    }

    // ── 桌面长按快捷方式路由：可浏览时单次消费，页面压在首页栈顶，返回键回到原先所在页面 ──
    val pendingLauncherShortcut by viewModel.pendingLauncherShortcut.collectAsStateWithLifecycle()
    var launcherSortRequested by remember { mutableStateOf(false) }
    var pendingWelfareJump by remember { mutableStateOf(false) }
    var welfareCategoriesRequested by remember { mutableStateOf(false) }
    LaunchedEffect(pendingLauncherShortcut, browsing) {
        val action = pendingLauncherShortcut ?: return@LaunchedEffect
        if (!browsing) return@LaunchedEffect
        // 清缓存与导出日志由 AppShell 顶层处理。
        if (action == LauncherShortcutAction.ClearCache || action == LauncherShortcutAction.ExportDiagnostics) return@LaunchedEffect
        viewModel.consumeLauncherShortcut(action)
        val username = state.username
        if (action.requiresLogin && username.isNullOrBlank()) {
            Toast.makeText(context, "请先登录账号后再使用「${action.title}」", Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        globalBrowserUrl = null
        showConnectSheet = false
        showSavedTopics = false
        val latestStack = stacks.getValue(MainTab.Latest)
        fun pushOnLatest(route: Route) {
            selected = MainTab.Latest
            if (latestStack.current != route) primaryNavigatorOf(MainTab.Latest).push(route)
        }
        val user = username.orEmpty()
        when (action) {
            LauncherShortcutAction.WelfareCategory -> {
                selected = MainTab.Latest
                welfareCategoriesRequested = false
                pendingWelfareJump = true
            }
            LauncherShortcutAction.LdcStore -> globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Store.url
            LauncherShortcutAction.Connect -> showConnectSheet = true
            LauncherShortcutAction.CreateTopic -> viewModel.openTopicCreator(null)
            LauncherShortcutAction.Sort -> {
                selected = MainTab.Latest
                latestStack.popToRoot()
                launcherSortRequested = true
            }
            LauncherShortcutAction.Bookmarks -> pushOnLatest(Route.UserTopics(user, "我的收藏", isBookmark = true))
            LauncherShortcutAction.Following -> pushOnLatest(Route.FollowList(user))
            LauncherShortcutAction.Likes -> pushOnLatest(Route.UserReplies(user, "我的点赞", filter = "1"))
            LauncherShortcutAction.Replies -> pushOnLatest(Route.UserReplies(user, "我的回复", filter = "5"))
            LauncherShortcutAction.History -> pushOnLatest(Route.BrowsingHistory)
            LauncherShortcutAction.Chat -> openChatInMessages()
            LauncherShortcutAction.Drafts -> pushOnLatest(Route.Drafts)
            LauncherShortcutAction.Search -> selected = MainTab.Search
            LauncherShortcutAction.Categories -> selected = MainTab.Categories
            LauncherShortcutAction.Apps -> globalBrowserUrl = org.linuxdo.android.ui.screen.LINUXDO_APPS_PLAZA_URL
            LauncherShortcutAction.LdcMail -> globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Mail.url
            LauncherShortcutAction.PendingPosts -> pushOnLatest(Route.PendingPosts)
            LauncherShortcutAction.ClearCache, LauncherShortcutAction.ExportDiagnostics -> Unit
        }
    }
    // 福利羊毛按真实分类 slug / 名称解析，不写死分类 ID；冷启动时分类未加载就先单次加载。
    LaunchedEffect(pendingWelfareJump, categories.loaded, categories.loading) {
        if (!pendingWelfareJump) return@LaunchedEffect
        if (!categories.loaded) {
            if (categories.loading) return@LaunchedEffect
            if (!welfareCategoriesRequested) {
                welfareCategoriesRequested = true
                viewModel.loadCategories()
                // 加载状态一旦变化本协程就会被重启；若被冷却等原因直接拒绝而毫无变化，超时后兜底。
                delay(8_000L)
            }
            pendingWelfareJump = false
            Toast.makeText(context, "分类加载失败，已打开全部分类", Toast.LENGTH_SHORT).show()
            selected = MainTab.Categories
            return@LaunchedEffect
        }
        pendingWelfareJump = false
        val all = org.linuxdo.android.data.flattenCategories(categories.items)
        val welfare = all.firstOrNull { it.slug.equals("welfare", ignoreCase = true) }
            ?: all.firstOrNull { it.name.contains("福利羊毛") }
            ?: all.firstOrNull { it.name.contains("福利") || it.name.contains("羊毛") }
        if (welfare != null) {
            selected = MainTab.Latest
            val route = Route.CategoryTopics(welfare.id, welfare.slug, welfare.name)
            val latestStack = stacks.getValue(MainTab.Latest)
            if (latestStack.current != route) primaryNavigatorOf(MainTab.Latest).push(route)
        } else {
            Toast.makeText(context, "未找到福利羊毛分类，已打开全部分类", Toast.LENGTH_SHORT).show()
            selected = MainTab.Categories
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().appGlassSource(mainHaze)) {
            holder.SaveableStateProvider(selected.name) {
                key(selected) {
                    // 页面内容里的 stack 是当前所在栏的导航器（有意遮蔽外层 NavStack），
                    // 同一份路由代码放在左栏或右栏都能正确压栈与返回。
                    IosNavHost(
                        stack,
                        interactive = browsing && !topicCreator.open && !showSavedTopics && !topicSearch.open && !metadataEditor.open,
                        split = splitActive,
                        splitFraction = splitPaneFraction,
                        onSplitFractionChange = viewModel::setSplitPaneFraction,
                    ) { route, stack ->
                        val active = browsing && stack.current == route
                        // 仅回写标题时保持加载身份，避免保存后重新按阅读游标跳楼。
                        val routeLoadIdentity = if (route is Route.TopicDetail) route.copy(title = "") else route
                        // 首次详情响应可补齐历史位置，之后固定；0 代表新话题，不能被阅读回执改写。
                        var entryResumeFloor by rememberSaveable(routeLoadIdentity) {
                            mutableIntStateOf((route as? Route.TopicDetail)?.let {
                                viewModel.resolveResumePostNumber(it.topicId, it.postNumber)
                            } ?: -1)
                        }
                        var topicEntryLoaded by rememberSaveable(routeLoadIdentity) { mutableStateOf(false) }
                        val entryDetail = (route as? Route.TopicDetail)?.let { details[it.topicId] }
                        if (entryResumeFloor == -1 && topicEntryLoaded && entryDetail?.topic != null && !entryDetail.loading) {
                            SideEffect { entryResumeFloor = entryDetail.topic.lastReadPostNumber?.takeIf { it > 1 } ?: 0 }
                        }
                        val resumePostNumber = entryResumeFloor.takeIf { it > 0 }
                        LaunchedEffect(route, active) {
                            if (active) when (route) {
                                is Route.TopicDetail -> {
                                    if (!topicEntryLoaded || viewModel.details.value[route.topicId]?.topic == null) {
                                        topicEntryLoaded = true
                                        viewModel.loadTopic(route.topicId, postNumber = route.postNumber,
                                            resumePostNumber = resumePostNumber,
                                            restoredPosition = route.savedPosition ?: route.postNumber?.let {
                                                org.linuxdo.android.data.TopicReadingPosition(postNumber = it, atTop = it == 1,
                                                    descending = details[route.topicId]?.descending ?: false)
                                            })
                                    }
                                }
                                Route.CategoryList -> viewModel.loadCategories()
                                Route.TopicList -> if (state.latest.needsRefresh) viewModel.refreshLatest()
                                Route.Search -> if (search.results.needsRefresh) viewModel.updateSearch(search.query)
                                is Route.TagTopics -> viewModel.loadTagTopics(route.tag)
                                is Route.CategoryTopics -> {
                                    if (!categories.loaded && !categories.loading) viewModel.loadCategories()
                                    viewModel.loadCategory(route.categoryId, route.slug)
                                }
                                is Route.UserTopics -> viewModel.loadUserTopics(route.username, route.isBookmark)
                                is Route.UserReplies -> viewModel.loadUserReplies(route.username, filter = route.filter)
                                Route.Drafts -> {
                                    if (!categories.loaded && !categories.loading) viewModel.loadCategories()
                                    viewModel.loadDrafts(refresh = true)
                                }
                                Route.PendingPosts -> {
                                    if (!categories.loaded && !categories.loading) viewModel.loadCategories()
                                    viewModel.loadPendingPosts()
                                }
                                Route.InviteLinks -> viewModel.loadPendingInvites()
                                Route.Chat -> viewModel.loadChatChannels()
                                is Route.FollowList -> viewModel.loadFollowing(route.username)
                                else -> Unit
                            }
                        }
                        when (route) {
                            Route.TopicList -> TopicListScreen(
                                title = state.homeFeed.label,
                                state = state.latest,
                                feedGraphicMode = feedGraphicMode,
                                feedDisplayMode = feedDisplayMode,
                                listCoverGuardMode = listCoverGuardMode,
                                showTopicUnreadDot = showTopicUnreadDot,
                                topicUnreadDotPosition = topicUnreadDotPosition,
                                blockedUsernames = blockedUsernameSet,
                                onRefresh = viewModel::refreshLatest,
                                onLoadMore = viewModel::loadMoreLatest,
                                onOpenTopic = { topic ->
                                    viewModel.recordTopicListOpen(topic.id, topic.postsCount)
                                    stack.push(Route.TopicDetail(topic.id, topic.title))
                                },
                                onOpenUser = { username, primaryAvatarUrl, staticAvatarUrl, displayName ->
                                    viewModel.openUserCard(username, primaryAvatarUrl, staticAvatarUrl, displayName)
                                },
                                onPrefetchExcerpt = viewModel::prefetchTopicExcerpt,
                                onPrefetchExcerpts = viewModel::prefetchTopicExcerpts,
                                onSyncVisibleCounters = viewModel::syncVisibleTopicCounters,
                                onScrollBusyChanged = viewModel::setTopicListScrollBusy,
                                onBarsVisibilityChange = viewModel::setBottomBarVisible,
                                barsVisible = isBottomBarVisible,
                                active = active && listForeground,
                                scrollToTopRequest = scrollToTopRequest,
                                trailing = {},
                                currentFeed = state.homeFeed,
                                feedStates = feedStates,
                                onFeedSelect = viewModel::switchHomeFeed,
                                onPreloadFeed = viewModel::preloadHomeFeed,
                                hasUnread = state.unreadCount > 0,
                                onApplyIncoming = { viewModel.applyIncomingTopics(state.homeFeed) },
                                onSetNotificationLevel = { topic, level ->
                                    viewModel.setTopicNotificationLevel(topic.id, level)
                                },
                                onCreateTopic = if (state.username != null) ({ viewModel.openTopicCreator(null) }) else null,
                                onBookmarkTopic = { topic, onResult ->
                                    viewModel.bookmarkTopicFromList(topic.id, onResult)
                                },
                                onFlagTopic = { topic, reasonId, message, onSuccess, onError ->
                                    viewModel.submitTopicFlagFromList(topic.id, reasonId, message, onSuccess, onError)
                                },
                                onSaveTopic = if (savedTopicsUserId > 0L) viewModel::saveTopicFromList else null,
                                sortOrder = topicSortOrder,
                                sortAscending = topicSortAscending,
                                onSortChange = { viewModel.setTopicSort(it) },
                                sortDialogRequested = launcherSortRequested && active,
                                onSortDialogRequestConsumed = { launcherSortRequested = false },
                                floatingBallEnabled = floatingBallEnabled,
                                floatingBallActions = floatingBallActions,
                                floatingBallXRatio = floatingBallXRatio,
                                floatingBallYRatio = floatingBallYRatio,
                                floatingBallOnRight = floatingBallOnRight,
                                onFloatingBallPositionChange = viewModel::updateFloatingBallPosition,
                                savedTopicCount = savedTopics.size,
                                onOpenSavedTopics = { showSavedTopics = true },
                                onNavigateToDrafts = { stack.push(Route.Drafts) },
                                onNavigateToSearch = { selected = MainTab.Search },
                                onNavigateToCategories = { selected = MainTab.Categories },
                                onNavigateToHistory = { stack.push(Route.BrowsingHistory) },
                                onNavigateToConnect = { showConnectSheet = true },
                                onNavigateToChat = { stack.push(Route.Chat) },
                                onNavigateToApps = { globalBrowserUrl = org.linuxdo.android.ui.screen.LINUXDO_APPS_PLAZA_URL },
                                onNavigateToLdcStore = { globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Store.url },
                                onNavigateToLdcMail = { globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Mail.url },
                                    onNavigateToBookmarks = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserTopics(username, "我的收藏", isBookmark = true))
                                        }
                                    },
                                    onNavigateToFollowing = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.FollowList(username))
                                        }
                                    },
                                    onNavigateToLikes = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserReplies(username, "我的点赞", filter = "1"))
                                        }
                                    },
                                    onNavigateToReplies = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserReplies(username, "我的回复", filter = "5"))
                                        }
                                    },
                            )

                            is Route.TopicDetail -> {
                                val lifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
                                val isForeground = active && !contentObscured && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
                                DisposableEffect(lifecycle, route.topicId, active, contentObscured) {
                                    fun updateReadingActivity() {
                                        viewModel.setTopicActive(route.topicId, active && !contentObscured &&
                                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                                    }
                                    val observer = LifecycleEventObserver { _, _ -> updateReadingActivity() }
                                    lifecycle.addObserver(observer)
                                    updateReadingActivity()
                                    onDispose {
                                        lifecycle.removeObserver(observer)
                                        viewModel.setTopicActive(route.topicId, false)
                                    }
                                }
                                // 离开这篇帖子时结算一次阅读进度(仅在用户开启同步后才会真正发请求)。
                                DisposableEffect(route.topicId) {
                                    onDispose {
                                        viewModel.setTopicActive(route.topicId, false)
                                        viewModel.leaveTopic(route.topicId)
                                    }
                                }
                                TopicDetailScreen(
                                    title = route.title,
                                    state = details[route.topicId] ?: DetailUiState(loading = true),
                                    initialPosition = route.savedPosition,
                                    onReadingPosition = { viewModel.updateSavedTopicPosition(savedTopicsUserId, route.topicId, it) },
                                    savedTopicCount = savedTopics.size,
                                    showSavedTopicBall = !splitDetailOpen,
                                    floatingBallXRatio = floatingBallXRatio,
                                    floatingBallYRatio = floatingBallYRatio,
                                    onFloatingBallPositionChange = viewModel::updateFloatingBallPosition,
                                    onOpenSavedTopics = { showSavedTopics = true },
                                    onBack = { stack.pop() },
                                    onRetry = { viewModel.retryTopic(route.topicId, resumePostNumber) },
                                    onRefresh = { viewModel.refreshTopic(route.topicId) },
                                    onLoadMore = { viewModel.loadTopic(route.topicId, more = true) },
                                    onLoadPrevious = { viewModel.loadTopic(route.topicId, previous = true) },
                                    initialPostNumber = resumePostNumber,
                                    onUnknownTag = { viewModel.diagnostics.log("未知 cooked 标签: $it") },
                                    treeView = treeView,
                                    showTopicScrollbar = showTopicScrollbar,
                                    showUnreadDot = showUnreadDot,
                                    unreadDotPosition = unreadDotPosition,
                                    showSignatures = seeSignatures,
                                    onLoadReplies = { viewModel.loadReplies(route.topicId, it) },
                                    onReact = { postId, reaction -> viewModel.react(route.topicId, postId, reaction) },
                                    onBoost = { postId, raw -> viewModel.createBoost(route.topicId, postId, raw) },
                                    onDeleteBoost = { postId, boostId -> viewModel.deleteBoost(route.topicId, postId, boostId) },
                                    onFlagBoost = { postId, boostId, reasonId, message ->
                                        viewModel.flagBoost(route.topicId, postId, boostId, reasonId, message)
                                    },
                                    onOpenUser = viewModel::openUserCard,
                                    onOpenUserProfile = { username -> stack.push(Route.UserProfile(username)) },
                                    onOpenCategory = { categoryId, slug, nameHint ->
                                        val allCategories = org.linuxdo.android.data.flattenCategories(categories.items)
                                        val matched = categoryId?.let { id -> allCategories.firstOrNull { it.id == id } }
                                            ?: slug.takeIf { it.isNotBlank() }?.let { s ->
                                                allCategories.firstOrNull { it.slug.equals(s, ignoreCase = true) }
                                            }
                                        val targetId = matched?.id ?: categoryId
                                        if (targetId != null) {
                                            val targetSlug = matched?.slug?.ifBlank { slug } ?: slug
                                            val targetName = matched?.name?.ifBlank { nameHint ?: targetSlug }
                                                ?: nameHint?.takeIf { it.isNotBlank() }
                                                ?: targetSlug.ifBlank { "分类 #$targetId" }
                                            stack.push(Route.CategoryTopics(targetId, targetSlug, targetName))
                                        } else {
                                            stack.push(Route.CategoryList)
                                        }
                                    },
                                    onRefreshPost = { viewModel.refreshPost(route.topicId, it) },
                                    onSolution = { viewModel.setSolution(route.topicId, it) },
                                    onToggleSharedIssue = { viewModel.toggleSharedIssue(route.topicId) },
                                    composer = composer,
                                    onOpenComposer = viewModel::openComposer,
                                    onDraftChange = viewModel::updateDraft,
                                    onSubmitComposer = viewModel::submitComposer,
                                    onCloseComposer = viewModel::closeComposer,
                                    onDeletePost = { viewModel.deletePost(route.topicId, it) },
                                    onReloadFromStart = { viewModel.reloadFromStart(route.topicId) },
                                    onCreatedPostShown = { viewModel.clearCreatedPost(route.topicId) },
                                    onAttach = viewModel::attachToComposer,
                                    onRemoveComposerAttachment = viewModel::removeComposerAttachment,
                                    topicId = route.topicId,
                                    onOpenTopic = { id, title, postNumber ->
                                        stack.push(Route.TopicDetail(id, title, postNumber))
                                    },
                                    onJumpToFloor = { viewModel.jumpToFloor(route.topicId, it) },
                                    onOpenTag = { tag -> stack.push(Route.TagTopics(tag)) },
                                    active = isForeground,
                                    trailing = {
                                        val topicDetail = details[route.topicId]?.topic
                                        TopicDetailMoreMenu(
                                            isSaved = savedTopics.any { it.topicId == route.topicId },
                                            saveEnabled = savedTopicsUserId > 0L && !savedTopicsBusy && topicDetail != null,
                                            canEdit = topicDetail?.details?.canEdit == true,
                                            showSplitToggle = wideWindow && splitLayoutEnabled,
                                            splitActive = splitActive,
                                            exportEnabled = topicDetail != null,
                                            onSaveClick = {
                                                if (savedTopics.any { it.topicId == route.topicId }) {
                                                    showSavedTopics = true
                                                } else {
                                                    viewModel.saveTopic(savedTopicsUserId, route.topicId)
                                                }
                                            },
                                            onEditClick = { viewModel.openTopicMetadataEditor(route.topicId) },
                                            onToggleSplit = { splitTemporarilySingle = splitActive },
                                            onSearchClick = {
                                                viewModel.openTopicSearch(route.topicId, topicDetail?.title ?: route.title)
                                            },
                                            onExportClick = {
                                                viewModel.refreshExportSheetState()
                                                exportSheetTopicId = route.topicId
                                            },
                                        )
                                    },
                                    onToggleOrder = { viewModel.toggleCommentOrder(route.topicId) },
                                    onPostsVisible = { viewModel.onPostsVisible(route.topicId, it) },
                                    onLiveViewport = { atEnd, scrolling -> viewModel.onTopicViewport(route.topicId, atEnd, scrolling) },
                                    syncReadProgress = syncReadProgress,
                                    onScrolled = { viewModel.onTopicScrolled(route.topicId) },
                                    onOverlayActive = { detailOverlay = it },
                                    onSetFilterUser = { viewModel.setTopicAuthorFilter(route.topicId, it) },
                                    onVotePoll = { postId, pollName, optionIds -> viewModel.votePoll(route.topicId, postId, pollName, optionIds) },
                                    onSetNotificationLevel = { viewModel.setTopicNotificationLevel(route.topicId, it) },
                                    signedIn = state.username != null,
                                    onToggleBookmark = { viewModel.toggleBookmark(route.topicId, it) },
                                    onOpenFlagDialog = { viewModel.openFlagDialog(route.topicId, it) },
                                    onCloseFlagDialog = { viewModel.closeFlagDialog(route.topicId) },
                                    onSubmitFlag = { postId, reasonId, message ->
                                        viewModel.submitFlag(route.topicId, postId, reasonId, message)
                                    },
                                    onWithdrawPendingComment = { viewModel.withdrawTopicPendingComment(route.topicId, it) },
                                    onWithdrawAndEditPendingComment = { viewModel.withdrawAndEditTopicPendingComment(route.topicId, it) },
                                    blockedUsernames = blockedUsernameSet,
                                    ldcRewardActions = ldcRewardActions,
                                )
                            }
                            Route.CategoryList -> {
                                val customSection by viewModel.customSection.collectAsStateWithLifecycle()
                                val context = LocalContext.current
                                CategoryListScreen(
                                    state = categories,
                                    customSection = customSection,
                                    onRetry = { viewModel.loadCategories(retry = true) },
                                    onOpen = { stack.push(Route.CategoryTopics(it.id, it.slug, it.name)) },
                                    onOpenTopic = { topicId, title, postNumber ->
                                        stack.push(Route.TopicDetail(topicId, title, postNumber))
                                    },
                                    onOpenWebUrl = { url ->
                                        globalBrowserUrl = url
                                    },
                                    onSaveCustomSection = viewModel::saveCustomSection,
                                    onDeleteCustomSection = viewModel::deleteCustomSection,
                                    scrollToTopRequest = scrollToTopRequest,
                                    onSaveOrder = viewModel::saveCategoryOrder,
                                    onResetOrder = viewModel::resetCategoryOrder,
                                    currentTab = categorySubTab,
                                    onTabChange = viewModel::setCategorySubTab,
                                    tagsState = tagsState,
                                    tagSearchQuery = tagSearchQuery,
                                    onTagSearchQueryChange = viewModel::updateTagSearchQuery,
                                    onRetryTags = { viewModel.loadTags(retry = true) },
                                    onOpenTag = { tag -> stack.push(Route.TagTopics(tag)) },
                                    trailing = {},
                                )
                            }

                            is Route.TagTopics -> {
                                val topicState = tagTopics[route.tag] ?: TopicListUiState()
                                LaunchedEffect(route.tag) {
                                    viewModel.loadTagTopics(route.tag)
                                }
                                TopicListScreen(
                                    title = "# ${route.tag}",
                                    state = topicState,
                                    feedGraphicMode = feedGraphicMode,
                                    feedDisplayMode = feedDisplayMode,
                                    listCoverGuardMode = listCoverGuardMode,
                                    showTopicUnreadDot = showTopicUnreadDot,
                                    topicUnreadDotPosition = topicUnreadDotPosition,
                                    blockedUsernames = blockedUsernameSet,
                                    onRefresh = { viewModel.loadTagTopics(route.tag, refresh = true) },
                                    onLoadMore = { viewModel.loadTagTopics(route.tag, more = true) },
                                    onOpenTopic = {
                                        viewModel.recordTopicListOpen(it.id, it.postsCount)
                                        stack.push(Route.TopicDetail(it.id, it.title))
                                    },
                                    onOpenUser = { username, primaryAvatarUrl, staticAvatarUrl, displayName ->
                                        viewModel.openUserCard(username, primaryAvatarUrl, staticAvatarUrl, displayName)
                                    },
                                    onPrefetchExcerpt = viewModel::prefetchTopicExcerpt,
                                    onPrefetchExcerpts = viewModel::prefetchTopicExcerpts,
                                    onSyncVisibleCounters = viewModel::syncVisibleTopicCounters,
                                    onScrollBusyChanged = viewModel::setTopicListScrollBusy,
                                    onBarsVisibilityChange = viewModel::setBottomBarVisible,
                                    barsVisible = isBottomBarVisible,
                                    onBack = { stack.pop() },
                                    active = active && listForeground,
                                    trailing = {},
                                    onApplyIncoming = {},
                                    onSetNotificationLevel = { topic, level ->
                                        viewModel.setTopicNotificationLevel(topic.id, level)
                                    },
                                    sortOrder = topicSortOrder,
                                    sortAscending = topicSortAscending,
                                    onSortChange = { viewModel.setTopicSort(it) },
                                    floatingBallEnabled = floatingBallEnabled,
                                    floatingBallActions = floatingBallActions,
                                    floatingBallXRatio = floatingBallXRatio,
                                    floatingBallYRatio = floatingBallYRatio,
                                    floatingBallOnRight = floatingBallOnRight,
                                    onFloatingBallPositionChange = viewModel::updateFloatingBallPosition,
                                    savedTopicCount = savedTopics.size,
                                    onOpenSavedTopics = { showSavedTopics = true },
                                    onNavigateToDrafts = { stack.push(Route.Drafts) },
                                    onNavigateToSearch = { selected = MainTab.Search },
                                    onNavigateToCategories = { selected = MainTab.Categories },
                                    onNavigateToHistory = { stack.push(Route.BrowsingHistory) },
                                    onNavigateToConnect = { showConnectSheet = true },
                                    onNavigateToChat = openChatInMessages,
                                onNavigateToApps = { globalBrowserUrl = org.linuxdo.android.ui.screen.LINUXDO_APPS_PLAZA_URL },
                                onNavigateToLdcStore = { globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Store.url },
                                onNavigateToLdcMail = { globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Mail.url },
                                    onNavigateToBookmarks = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserTopics(username, "我的收藏", isBookmark = true))
                                        }
                                    },
                                    onNavigateToFollowing = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.FollowList(username))
                                        }
                                    },
                                    onNavigateToLikes = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserReplies(username, "我的点赞", filter = "1"))
                                        }
                                    },
                                )
                            }

                            is Route.CategoryTopics -> {
                                val variants = remember(categories.items, route.categoryId) {
                                    val group = compactCategoryGroups(categories.items).firstOrNull { (parent, levels) ->
                                        levels.isNotEmpty() && (parent.id == route.categoryId || levels.any { it.id == route.categoryId })
                                    }
                                    if (group != null) {
                                        (listOf(group.first) + group.second.sortedBy { categoryLevelOf(it) })
                                            .filter { categoryLevelOf(it) in 0..3 }
                                    } else {
                                        emptyList()
                                    }
                                }
                                TopicListScreen(
                                    title = route.name,
                                    state = categoryTopics[route.categoryId] ?: TopicListUiState(),
                                    feedGraphicMode = feedGraphicMode,
                                    feedDisplayMode = feedDisplayMode,
                                    listCoverGuardMode = listCoverGuardMode,
                                    showTopicUnreadDot = showTopicUnreadDot,
                                    topicUnreadDotPosition = topicUnreadDotPosition,
                                    blockedUsernames = blockedUsernameSet,
                                    onRefresh = { viewModel.loadCategory(route.categoryId, route.slug, refresh = true) },
                                    onLoadMore = { viewModel.loadCategory(route.categoryId, route.slug, more = true) },
                                    onOpenTopic = {
                                        viewModel.recordTopicListOpen(it.id, it.postsCount)
                                        stack.push(Route.TopicDetail(it.id, it.title))
                                    },
                                    onOpenUser = { username, primaryAvatarUrl, staticAvatarUrl, displayName ->
                                        viewModel.openUserCard(username, primaryAvatarUrl, staticAvatarUrl, displayName)
                                    },
                                    onPrefetchExcerpt = viewModel::prefetchTopicExcerpt,
                                    onPrefetchExcerpts = viewModel::prefetchTopicExcerpts,
                                    onSyncVisibleCounters = viewModel::syncVisibleTopicCounters,
                                    onScrollBusyChanged = viewModel::setTopicListScrollBusy,
                                    onBarsVisibilityChange = viewModel::setBottomBarVisible,
                                    barsVisible = isBottomBarVisible,
                                    onBack = { stack.pop() },
                                    active = active && listForeground,
                                    trailing = {},
                                    onApplyIncoming = { viewModel.applyIncomingTopics(state.homeFeed, categoryId = route.categoryId) },
                                    categoryVariants = variants,
                                    currentCategoryId = route.categoryId,
                                    onSelectCategoryVariant = { target ->
                                        if (target.id != route.categoryId) {
                                            stack.replaceCurrent(Route.CategoryTopics(target.id, target.slug, target.name))
                                            viewModel.loadCategory(target.id, target.slug)
                                        }
                                    },
                                    onSetNotificationLevel = { topic, level ->
                                        viewModel.setTopicNotificationLevel(topic.id, level)
                                    },
                                    onCreateTopic = if (state.username != null) ({ viewModel.openTopicCreator(route.categoryId.toInt()) }) else null,
                                    onBookmarkTopic = { topic, onResult ->
                                        viewModel.bookmarkTopicFromList(topic.id, onResult)
                                    },
                                    onFlagTopic = { topic, reasonId, message, onSuccess, onError ->
                                        viewModel.submitTopicFlagFromList(topic.id, reasonId, message, onSuccess, onError)
                                    },
                                    onSaveTopic = if (savedTopicsUserId > 0L) viewModel::saveTopicFromList else null,
                                    sortOrder = topicSortOrder,
                                    sortAscending = topicSortAscending,
                                    onSortChange = { viewModel.setTopicSort(it, currentCategoryId = route.categoryId, currentCategorySlug = route.slug) },
                                    floatingBallEnabled = floatingBallEnabled,
                                    floatingBallActions = floatingBallActions,
                                    floatingBallXRatio = floatingBallXRatio,
                                    floatingBallYRatio = floatingBallYRatio,
                                    floatingBallOnRight = floatingBallOnRight,
                                    onFloatingBallPositionChange = viewModel::updateFloatingBallPosition,
                                    savedTopicCount = savedTopics.size,
                                    onOpenSavedTopics = { showSavedTopics = true },
                                    onNavigateToDrafts = { stack.push(Route.Drafts) },
                                    onNavigateToSearch = { selected = MainTab.Search },
                                    onNavigateToCategories = { selected = MainTab.Categories },
                                    onNavigateToHistory = { stack.push(Route.BrowsingHistory) },
                                    onNavigateToConnect = { showConnectSheet = true },
                                    onNavigateToChat = openChatInMessages,
                                onNavigateToApps = { globalBrowserUrl = org.linuxdo.android.ui.screen.LINUXDO_APPS_PLAZA_URL },
                                onNavigateToLdcStore = { globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Store.url },
                                onNavigateToLdcMail = { globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Mail.url },
                                    onNavigateToBookmarks = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserTopics(username, "我的收藏", isBookmark = true))
                                        }
                                    },
                                    onNavigateToFollowing = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.FollowList(username))
                                        }
                                    },
                                    onNavigateToLikes = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserReplies(username, "我的点赞", filter = "1"))
                                        }
                                    },
                                    onNavigateToReplies = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserReplies(username, "我的回复", filter = "5"))
                                        }
                                    },
                                )
                            }

                            Route.Search -> SearchScreen(
                                state = search,
                                onQuery = viewModel::updateSearch,
                                onLoadMore = viewModel::loadMoreSearch,
                                onOpenTopic = {
                                    viewModel.recordTopicListOpen(it.topic.id, it.topic.postsCount)
                                    stack.push(Route.TopicDetail(it.topic.id, it.topic.title, it.targetPostNumber))
                                },
                                onOrder = viewModel::setSearchOrder,
                                active = active,
                                scrollToTopRequest = scrollToTopRequest,
                                trailing = {},
                                searchHistory = searchHistory,
                                onSelectHistory = { keyword ->
                                    viewModel.updateSearch(keyword)
                                    viewModel.addSearchHistory(keyword)
                                },
                                onClearHistory = viewModel::clearSearchHistory,
                            )

                            Route.Profile -> ProfileRoute(
                                state = state,
                                viewModel = viewModel,
                                stack = stack,
                                active = active,
                                scrollToTopRequest = scrollToTopRequest,
                                onOpenConnect = { showConnectSheet = true },
                                onOpenChat = openChatInMessages,
                                onOpenWebUrl = { globalBrowserUrl = it },
                                onOpenDeviceLogin = { showQrLoginShare = true },
                                onComposePrivateMessage = { recipient -> privateMessageRecipient = recipient },
                            )

                            Route.Drafts -> DraftsScreen(
                                state = drafts,
                                categories = categories.items,
                                onBack = { stack.pop() },
                                onRefresh = { viewModel.loadDrafts(refresh = true) },
                                onEditDraft = { draft ->
                                    if (draft.topicId != null && draft.topicId > 0L) {
                                        stack.pop()
                                        stack.push(Route.TopicDetail(draft.topicId, draft.title, draft.replyToPostNumber))
                                        viewModel.openReplyWithDraft(draft)
                                    } else {
                                        viewModel.openDraftInCreator(draft)
                                    }
                                },
                                onDeleteDraft = viewModel::deleteDraft,
                                trailing = {},
                            )

                            Route.PendingPosts -> PendingPostsScreen(
                                state = pendingPosts,
                                categories = categories.items,
                                onBack = { stack.pop() },
                                onRefresh = { viewModel.loadPendingPosts(refresh = true) },
                                onOpenTopic = { topicId, title ->
                                    stack.push(Route.TopicDetail(topicId, title))
                                },
                                onWithdraw = viewModel::withdrawPendingPost,
                                onWithdrawAndEdit = { item ->
                                    viewModel.withdrawAndEditPendingPost(item) { topicId, title, postNumber ->
                                        stack.pop()
                                        stack.push(Route.TopicDetail(topicId, title, postNumber))
                                    }
                                },
                            )

                            Route.InviteLinks -> InviteLinksScreen(
                                state = inviteLinks,
                                onBack = { stack.pop() },
                                onRefresh = { viewModel.loadPendingInvites(refresh = true) },
                                onCreateInvite = viewModel::createInviteLink,
                            )

                            Route.BrowsingHistory -> HistoryScreen(
                                entries = history.entries,
                                query = history.query,
                                loading = history.loading,
                                onQueryChange = viewModel::setHistoryQuery,
                                onClear = viewModel::clearHistory,
                                onOpenTopic = { id, title, postNumber ->
                                    stack.push(Route.TopicDetail(id, title, postNumber))
                                },
                                onBack = { stack.pop() },
                            )

                            Route.Chat -> ChatListScreen(
                                state = chat,
                                active = active,
                                onLoad = { viewModel.loadChatChannels() },
                                onRefresh = { viewModel.loadChatChannels(refresh = true) },
                                onOpenChannel = { channel -> stack.push(Route.ChatRoom(channel.id, channel.displayTitle)) },
                                onBack = if (stack.canPop) ({ stack.pop() }) else null,
                            )

                            is Route.ChatRoom -> {
                                val lifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
                                val roomActive = active && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
                                LaunchedEffect(roomActive, route.channelId) {
                                    if (roomActive && chat.channels.isEmpty()) viewModel.loadChatChannels()
                                }
                                val channel = chat.channels.firstOrNull { it.id == route.channelId }
                                    ?: org.linuxdo.android.data.ChatChannelSummary(id = route.channelId, title = route.title)
                                val currentUsername = accountState.accounts.firstOrNull { it.userId == accountState.activeUserId }?.username
                                ChatRoomScreen(
                                    channel = channel,
                                    state = chat,
                                    active = roomActive,
                                    currentUsername = currentUsername,
                                    onLoad = viewModel::loadChatRoom,
                                    onLoadPast = viewModel::loadMoreChatHistory,
                                    onSetChannelMuted = viewModel::setChatChannelMuted,
                                    onSend = viewModel::sendChatMessage,
                                    onUploadAttachment = viewModel::uploadChatAttachment,
                                    onOpenUser = viewModel::openUserCard,
                                    onBack = { stack.pop() },
                                )
                            }

                            is Route.FollowList -> FollowListScreen(
                                state = followList,
                                onBack = { stack.pop() },
                                onRetry = { viewModel.loadFollowing(route.username, refresh = true) },
                                onOpenUser = viewModel::openUserCard,
                                onUnfollow = viewModel::unfollowUser,
                                onUnfollowBatch = viewModel::unfollowBatch,
                            )

                            Route.Blacklist -> BlacklistScreen(
                                users = blockedUsers,
                                onBack = { stack.pop() },
                                onOpenUser = viewModel::openUserCard,
                                onRemove = viewModel::removeFromBlacklist,
                                onRemoveBatch = viewModel::removeBatchFromBlacklist,
                            )

                            is Route.UserTopics -> {
                                val key = "${if (route.isBookmark) "bookmark" else "created"}:${route.username}"
                                TopicListScreen(
                                    title = route.title,
                                    state = userTopicStates[key] ?: TopicListUiState(),
                                    feedGraphicMode = feedGraphicMode,
                                    feedDisplayMode = feedDisplayMode,
                                    listCoverGuardMode = listCoverGuardMode,
                                    showTopicUnreadDot = showTopicUnreadDot,
                                    topicUnreadDotPosition = topicUnreadDotPosition,
                                    blockedUsernames = blockedUsernameSet,
                                    onRefresh = { viewModel.loadUserTopics(route.username, route.isBookmark, refresh = true) },
                                    onLoadMore = { viewModel.loadUserTopics(route.username, route.isBookmark, more = true) },
                                    onOpenTopic = {
                                        viewModel.recordTopicListOpen(it.id, it.postsCount)
                                        stack.push(Route.TopicDetail(it.id, it.title))
                                    },
                                    onOpenItem = { item ->
                                        viewModel.recordTopicListOpen(item.topic.id, item.topic.postsCount)
                                        stack.push(Route.TopicDetail(item.topic.id, item.topic.title, item.targetPostNumber))
                                    },
                                    onRemoveBookmark = if (route.isBookmark && route.username.equals(state.username, ignoreCase = true)) viewModel::removeBookmarkFromList else null,
                                    onSyncVisibleCounters = viewModel::syncVisibleTopicCounters,
                                    onScrollBusyChanged = viewModel::setTopicListScrollBusy,
                                    onBarsVisibilityChange = viewModel::setBottomBarVisible,
                                    barsVisible = isBottomBarVisible,
                                    onOpenUser = { username, primaryAvatarUrl, staticAvatarUrl, displayName ->
                                        viewModel.openUserCard(username, primaryAvatarUrl, staticAvatarUrl, displayName)
                                    },
                                    onBack = { stack.pop() },
                                    showLargeTitle = false,
                                    active = active,
                                    trailing = {},
                                    onSetNotificationLevel = { topic, level ->
                                        viewModel.setTopicNotificationLevel(topic.id, level)
                                    },
                                    onBookmarkTopic = if (route.isBookmark) null else { topic, onResult ->
                                        viewModel.bookmarkTopicFromList(topic.id, onResult)
                                    },
                                    onFlagTopic = { topic, reasonId, message, onSuccess, onError ->
                                        viewModel.submitTopicFlagFromList(topic.id, reasonId, message, onSuccess, onError)
                                    },
                                    onSaveTopic = if (savedTopicsUserId > 0L) viewModel::saveTopicFromList else null,
                                    sortOrder = topicSortOrder,
                                    sortAscending = topicSortAscending,
                                    onSortChange = { viewModel.setTopicSort(it) },
                                    floatingBallEnabled = floatingBallEnabled,
                                    floatingBallActions = floatingBallActions,
                                    floatingBallXRatio = floatingBallXRatio,
                                    floatingBallYRatio = floatingBallYRatio,
                                    floatingBallOnRight = floatingBallOnRight,
                                    onFloatingBallPositionChange = viewModel::updateFloatingBallPosition,
                                    savedTopicCount = savedTopics.size,
                                    onOpenSavedTopics = { showSavedTopics = true },
                                    onNavigateToDrafts = { stack.push(Route.Drafts) },
                                    onNavigateToSearch = { selected = MainTab.Search },
                                    onNavigateToCategories = { selected = MainTab.Categories },
                                    onNavigateToHistory = { stack.push(Route.BrowsingHistory) },
                                    onNavigateToConnect = { showConnectSheet = true },
                                    onNavigateToChat = openChatInMessages,
                                onNavigateToApps = { globalBrowserUrl = org.linuxdo.android.ui.screen.LINUXDO_APPS_PLAZA_URL },
                                onNavigateToLdcStore = { globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Store.url },
                                onNavigateToLdcMail = { globalBrowserUrl = org.linuxdo.android.ui.screen.ProfileWebApp.Mail.url },
                                    onNavigateToBookmarks = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserTopics(username, "我的收藏", isBookmark = true))
                                        }
                                    },
                                    onNavigateToFollowing = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.FollowList(username))
                                        }
                                    },
                                    onNavigateToLikes = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserReplies(username, "我的点赞", filter = "1"))
                                        }
                                    },
                                    onNavigateToReplies = {
                                        val username = state.username
                                        if (!username.isNullOrBlank()) {
                                            stack.push(Route.UserReplies(username, "我的回复", filter = "5"))
                                        }
                                    },
                                )
                            }

                            is Route.UserReplies -> {
                                val stateKey = if (route.filter == "5") route.username else "${route.username}:${route.filter}"
                                val repliesState = userRepliesStates[stateKey] ?: org.linuxdo.android.data.UserRepliesUiState()
                                org.linuxdo.android.ui.screen.UserRepliesScreen(
                                    title = route.title,
                                    state = repliesState,
                                    onRefresh = { viewModel.loadUserReplies(route.username, refresh = true, filter = route.filter) },
                                    onLoadMore = { viewModel.loadUserReplies(route.username, more = true, filter = route.filter) },
                                    onOpenTopic = { id, title, postNumber ->
                                        stack.push(Route.TopicDetail(id, title, postNumber))
                                    },
                                    onOpenUser = viewModel::openUserCard,
                                    onBack = { stack.pop() },
                                )
                            }

                            is Route.UserProfile -> {
                                UserProfileScreen(
                                    username = route.username,
                                    initialAvatarUrl = route.initialAvatarUrl,
                                    initialStaticAvatarUrl = route.initialStaticAvatarUrl,
                                    onOpenTopic = { id, title, postNumber ->
                                        stack.push(Route.TopicDetail(id, title, postNumber))
                                    },
                                    onOpenUser = viewModel::openUserCard,
                                    onChat = { target ->
                                        viewModel.openChatWithUser(target) { stack.push(it) }
                                    },
                                    onComposePrivateMessage = { recipient -> privateMessageRecipient = recipient },
                                    onBack = { stack.pop() },
                                )
                            }


                            Route.Settings, is Route.SettingsDetail -> SettingsRoute(
                                page = (route as? Route.SettingsDetail)?.page,
                                viewModel = viewModel,
                                stack = stack,
                                onOpenWebUrl = { globalBrowserUrl = it },
                            )

                            Route.Notifications -> MessagesCenterRoute(
                                state = state,
                                viewModel = viewModel,
                                stack = stack,
                                chatUnread = chatUnread,
                                messageSubTab = messageSubTab,
                                onMessageSubTabChange = { messageSubTab = it },
                                active = active,
                                scrollToTopRequest = scrollToTopRequest,
                            )


                            Route.Diagnostics -> DiagnosticsScreen(
                                state = state,
                                viewModel = viewModel,
                                onBack = { stack.pop() },
                            )

                        }
                    }
                }
            }

            if (topicCreator.open) {
                TopicCreatorSheet(
                    state = topicCreator,
                    categories = categories.items,
                    onTitleChange = viewModel::updateTopicCreatorTitle,
                    onRawChange = viewModel::updateTopicCreatorRaw,
                    onCategoryChange = viewModel::updateTopicCreatorCategory,
                    onTagsChange = viewModel::updateTopicCreatorTags,
                    onSearchTags = viewModel::searchTopicCreatorTags,
                    onAttach = viewModel::attachToTopicCreator,
                    onRemoveAttachment = viewModel::removeTopicCreatorAttachment,
                    onSaveDraft = viewModel::saveTopicDraft,
                    onSubmit = {
                        viewModel.submitTopicCreator { topicId, title, postNumber ->
                            primaryNav.push(Route.TopicDetail(topicId, title, postNumber))
                        }
                    },
                    onClose = viewModel::closeTopicCreator,
                    onClearNotice = viewModel::clearTopicCreatorNotice,
                )
            }
        }
        val isKeyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        // 分栏时底栏只服务左栏：按左栏页面判断显隐，右栏正文与输入框不被遮挡。
        val barRoute = primaryNav.current
        val isDetailRoute = barRoute is Route.TopicDetail || barRoute is Route.Chat || barRoute is Route.ChatRoom
        val isTopicListRoute = barRoute is Route.TopicList || barRoute is Route.CategoryTopics || barRoute is Route.UserTopics || barRoute is Route.TagTopics
        val effectiveBottomBarVisible = isBottomBarVisible || !isTopicListRoute
        val shouldShowTabBar = effectiveBottomBarVisible && !isDetailRoute && !composer.open && !topicCreator.open && !detailOverlay && !isKeyboardOpen
        if (savedTopics.isNotEmpty() && !isDetailRoute && !isTopicListRoute && browsing && !contentObscured && !isKeyboardOpen) {
            SavedTopicChip(
                count = savedTopics.size,
                onClick = { showSavedTopics = true },
                modifier = Modifier.fillMaxSize(),
                initialXRatio = floatingBallXRatio,
                initialYRatio = floatingBallYRatio,
                onPositionChange = viewModel::updateFloatingBallPosition,
                hazeState = mainHaze,
            )
        }
        if (showSavedTopics) {
            SavedTopicsSheet(
                entries = savedTopics,
                currentTopicId = (stack.current as? Route.TopicDetail)?.topicId,
                busy = savedTopicsBusy, notice = savedTopicsNotice, canUndo = canUndoSavedTopics,
                onOpen = { entry ->
                    if ((stack.current as? Route.TopicDetail)?.topicId != entry.topicId) {
                        stack.switchSavedTopic(Route.TopicDetail(entry.topicId, entry.title, entry.position.postNumber, entry.position))
                    }
                    showSavedTopics = false
                },
                onRemove = { viewModel.removeSavedTopic(savedTopicsUserId, it) },
                onPin = { viewModel.pinSavedTopic(savedTopicsUserId, it) },
                onClear = { viewModel.clearSavedTopics(savedTopicsUserId) },
                onUndo = { viewModel.undoSavedTopics(savedTopicsUserId) },
                onDismiss = { showSavedTopics = false },
            )
        } else if (savedTopicsNotice != null && browsing && !contentObscured) {
            SavedTopicsNotice(
                savedTopicsNotice!!, canUndoSavedTopics, { viewModel.undoSavedTopics(savedTopicsUserId) },
                Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 100.dp),
            )
        }
        if (browsing && topicSearch.open) {
            TopicSearchSheet(topicSearch, { viewModel.updateTopicSearch(it) },
                { viewModel.updateTopicSearch(topicSearch.query, it) }, viewModel::loadMoreTopicSearch,
                viewModel::openTopicSearchHit, viewModel::closeTopicSearch)
        }
        if (browsing && metadataEditor.open) {
            TopicMetadataEditorSheet(metadataEditor, viewModel::updateMetadataTitle, viewModel::updateMetadataCategory,
                viewModel::updateMetadataTags, viewModel::searchMetadataTags, viewModel::submitTopicMetadata,
                { viewModel.openTopicMetadataEditor(metadataEditor.topicId, preserveInput = true) }, viewModel::closeTopicMetadataEditor)
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = shouldShowTabBar,
            modifier = if (splitDetailOpen) {
                Modifier.align(Alignment.BottomStart).fillMaxWidth(splitPaneFraction)
            } else {
                Modifier.align(Alignment.BottomCenter)
            },
            enter = androidx.compose.animation.slideInVertically(animationSpec = androidx.compose.animation.core.tween(220)) { it } +
                androidx.compose.animation.fadeIn(animationSpec = androidx.compose.animation.core.tween(180)),
            exit = androidx.compose.animation.slideOutVertically(animationSpec = androidx.compose.animation.core.tween(220)) { it } +
                androidx.compose.animation.fadeOut(animationSpec = androidx.compose.animation.core.tween(180)),
        ) {
            TabBar(
                selected,
                homeFeedLabel = state.homeFeed.label,
                categoriesTabLabel = if (categorySubTab == org.linuxdo.android.ui.CategorySectionTab.TAGS) "标签" else "分类",
                unreadCount = state.unreadCount + chatUnread,
                hazeState = mainHaze,
            ) { tab ->
                if (browsing) {
                    if (tab == selected) {
                        stacks.getValue(tab).popToRoot()
                        scrollRequests.getValue(tab).intValue++
                    } else {
                        selected = tab
                        viewModel.setBottomBarVisible(true)
                    }
                }
            }
        }

        val requestedMiniAppUrl = org.linuxdo.android.ui.screen.MiniAppSessionPool.requestedMiniAppUrl
        LaunchedEffect(requestedMiniAppUrl, browsing) {
            if (browsing && !requestedMiniAppUrl.isNullOrBlank()) {
                org.linuxdo.android.ui.screen.MiniAppSessionPool.clearRequest()
                globalBrowserUrl = requestedMiniAppUrl
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = detectedClipboardTarget != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (shouldShowTabBar) 64.dp else 16.dp, start = 16.dp, end = 16.dp)
                .zIndex(10f),
            enter = androidx.compose.animation.slideInVertically(animationSpec = androidx.compose.animation.core.tween(240)) { it / 2 } +
                androidx.compose.animation.fadeIn(animationSpec = androidx.compose.animation.core.tween(200)),
            exit = androidx.compose.animation.slideOutVertically(animationSpec = androidx.compose.animation.core.tween(200)) { it / 2 } +
                androidx.compose.animation.fadeOut(animationSpec = androidx.compose.animation.core.tween(160)),
        ) {
            val target = detectedClipboardTarget
            if (target != null) {
                ClipboardLinkDetectionCard(
                    rawUrl = target.first,
                    link = target.second,
                    hazeState = mainHaze,
                    onView = {
                        val consumed = viewModel.consumeClipboardTarget(context, target.first)
                        val linkToOpen = consumed ?: target.second
                        if (linkToOpen.isMiniApp) {
                            globalBrowserUrl = linkToOpen.miniAppUrl
                        } else {
                            selected = MainTab.Latest
                            val latestStack = stacks.getValue(MainTab.Latest)
                            val currentRoute = latestStack.current
                            if (currentRoute is Route.TopicDetail && currentRoute.topicId == linkToOpen.topicId) {
                                viewModel.loadTopic(
                                    linkToOpen.topicId,
                                    postNumber = linkToOpen.postNumber,
                                    resumePostNumber = viewModel.resolveResumePostNumber(linkToOpen.topicId, linkToOpen.postNumber),
                                    fromNotification = true,
                                )
                            } else {
                                primaryNavigatorOf(MainTab.Latest).push(Route.TopicDetail(linkToOpen.topicId, "", linkToOpen.postNumber))
                            }
                        }
                    },
                    onDismiss = {
                        viewModel.dismissClipboardTarget(context, target.first)
                    },
                )
            }
        }

        org.linuxdo.android.ui.screen.MiniAppFloatingPill(
            onRestore = { url -> globalBrowserUrl = url },
            modifier = Modifier.zIndex(18f),
            hazeState = mainHaze,
        )
    }
    val qrShareUsername = state.username
    if (showQrLoginShare && qrShareUsername != null) {
        org.linuxdo.android.ui.screen.QrLoginShareSheet(
            username = qrShareUsername,
            createShare = viewModel::createQrLoginShare,
            isShareAlive = viewModel::isQrLoginShareAlive,
            revokeShare = viewModel::revokeQrLoginShare,
            onDismiss = { showQrLoginShare = false },
        )
    }
    if (showConnectSheet) {
        ConnectWebSheet(
            state = trustReport,
            ldcState = ldcState,
            onLoad = { viewModel.loadTrustReport() },
            onRefresh = { viewModel.loadTrustReport(refresh = true) },
            onLoadLdc = { viewModel.loadLdcUserInfo() },
            onRefreshLdc = { viewModel.loadLdcUserInfo(refresh = true) },
            onAuthorizeLdc = { viewModel.authorizeLdc() },
            onOpenWebUrl = { globalBrowserUrl = it },
            onDismiss = { showConnectSheet = false },
        )
    }
    globalBrowserUrl?.let { url ->
        InAppBrowserSheet(
            url = url,
            onDismiss = {
                val closedUrl = globalBrowserUrl
                globalBrowserUrl = null
                if (closedUrl?.contains("/my/preferences") == true) {
                    viewModel.syncSignaturePreference(fromWebPreferences = true)
                }
            },
        )
    }
    if (userCard.loading || userCard.user != null || userCard.error != null) {
        UserCardBottomSheet(
            state = userCard,
            onDismiss = viewModel::closeUserCard,
            onFollow = viewModel::toggleFollowUser,
            onMessage = { username ->
                viewModel.closeUserCard()
                privateMessageRecipient = username
            },
            onChat = { username ->
                viewModel.openChatWithUser(username) { route ->
                    primaryNav.push(route)
                }
            },
            onOpenTopics = { username ->
                viewModel.closeUserCard()
                primaryNav.push(Route.UserProfile(username))
            },
            onToggleBlock = viewModel::toggleBlacklistForUserCard,
        )
    }
    privateMessageRecipient?.let { recipient ->
        PrivateMessageComposeSheet(
            initialRecipient = recipient,
            onDismiss = { privateMessageRecipient = null },
            onSend = viewModel::createPrivateMessage,
            onUploadAttachment = viewModel::uploadAttachmentDirect,
            onCreated = { topicId, title ->
                viewModel.loadProfile(org.linuxdo.android.data.ProfileSection.Messages, refresh = true)
                primaryNav.push(Route.TopicDetail(topicId, title))
            },
        )
    }
    exportSheetTopicId?.let { targetTopicId ->
        val detail = details[targetTopicId]
        val totalPostCount = maxOf(
            detail?.topic?.postStream?.stream?.size ?: 0,
            detail?.topic?.postsCount ?: 0,
            detail?.posts?.size ?: 0,
        ).coerceAtLeast(1)
        TopicExportBottomSheet(
            totalPostCount = totalPostCount,
            state = exportSheetState,
            onDismiss = { exportSheetTopicId = null },
            onSaveMarkdown = { firstPostOnly ->
                viewModel.exportTopicMarkdownToDownloads(context, targetTopicId, firstPostOnly)
            },
            onShareMarkdown = { firstPostOnly ->
                viewModel.shareTopicMarkdownFile(context, targetTopicId, firstPostOnly)
            },
            onClearHistory = viewModel::clearExportHistory,
        )
    }
}

@Composable
private fun TopicDetailMoreMenu(
    isSaved: Boolean,
    saveEnabled: Boolean,
    canEdit: Boolean,
    showSplitToggle: Boolean,
    splitActive: Boolean,
    exportEnabled: Boolean,
    onSaveClick: () -> Unit,
    onEditClick: () -> Unit,
    onToggleSplit: () -> Unit,
    onSearchClick: () -> Unit,
    onExportClick: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    val shareActions = org.linuxdo.android.ui.screen.LocalTopicShareActions.current
    Box {
        TextButton(onClick = { more = true }, modifier = Modifier.width(44.dp)) {
            Text("⋯", color = IosTheme.colors.accent, fontSize = 22.sp)
        }
        androidx.compose.material3.DropdownMenu(
            expanded = more, onDismissRequest = { more = false },
            containerColor = if (IosTheme.colors.isDark) IosTheme.colors.card else Color.White,
            tonalElevation = 0.dp,
            modifier = Modifier.background(if (IosTheme.colors.isDark) IosTheme.colors.card else Color.White),
        ) {
            androidx.compose.material3.DropdownMenuItem(
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PostActionIcon(PostAction.Bookmark, isSaved, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isSaved) "已暂存" else "话题暂存",
                            color = if (isSaved) IosTheme.colors.accent else IosTheme.colors.label,
                        )
                    }
                },
                enabled = saveEnabled,
                onClick = {
                    more = false
                    onSaveClick()
                },
            )
            if (canEdit) {
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PostActionIcon(PostAction.Edit, false, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("话题编辑", color = IosTheme.colors.label)
                        }
                    },
                    onClick = {
                        more = false
                        onEditClick()
                    },
                )
            }
            if (showSplitToggle) {
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (splitActive) "⤢" else "◫", color = IosTheme.colors.label, fontSize = 16.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(if (splitActive) "切换单栏全屏" else "恢复左右分栏", color = IosTheme.colors.label)
                        }
                    },
                    onClick = {
                        more = false
                        onToggleSplit()
                    },
                )
            }
            androidx.compose.material3.DropdownMenuItem(
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PostActionIcon(PostAction.Search, false, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("帖内搜索", color = IosTheme.colors.label)
                    }
                },
                onClick = {
                    more = false
                    onSearchClick()
                },
            )
            shareActions?.let { actions ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PostActionIcon(PostAction.Share, false, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (actions.shareLoading) "正在生成分享图…" else "生成分享图", color = IosTheme.colors.label)
                        }
                    },
                    enabled = !actions.shareLoading,
                    onClick = {
                        more = false
                        actions.onShareImage()
                    },
                )
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PostActionIcon(PostAction.Markdown, false, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (actions.copyLoading) "正在复制…" else "复制 Markdown 原文", color = IosTheme.colors.label)
                        }
                    },
                    enabled = !actions.copyLoading,
                    onClick = {
                        more = false
                        actions.onCopyMarkdown()
                    },
                )
            }
            androidx.compose.material3.DropdownMenuItem(
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PostActionIcon(PostAction.Markdown, false, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("导出 Markdown", color = IosTheme.colors.label)
                    }
                },
                enabled = exportEnabled,
                onClick = {
                    more = false
                    onExportClick()
                },
            )
        }
    }
}

@Composable
private fun MessagesCenterRoute(
    state: UiState,
    viewModel: MainViewModel,
    stack: PaneNavigator,
    chatUnread: Int,
    messageSubTab: Int,
    onMessageSubTabChange: (Int) -> Unit,
    active: Boolean,
    scrollToTopRequest: Int,
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val chat by viewModel.chat.collectAsStateWithLifecycle()
    val notificationFilter by viewModel.notificationFilter.collectAsStateWithLifecycle()
    val messagePagerState = rememberPagerState(
        initialPage = messageSubTab.coerceIn(0, 1),
        pageCount = { 2 },
    )
    LaunchedEffect(messageSubTab) {
        val target = messageSubTab.coerceIn(0, 1)
        if (messagePagerState.currentPage != target) {
            messagePagerState.animateScrollToPage(target)
        }
    }
    LaunchedEffect(messagePagerState.settledPage) {
        if (messageSubTab != messagePagerState.settledPage) {
            onMessageSubTabChange(messagePagerState.settledPage)
        }
    }
    var markAllReadTrigger by remember { mutableIntStateOf(0) }
    var chatShowSearch by rememberSaveable { mutableStateOf(false) }
    var chatSearchQuery by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(IosTheme.colors.groupedBackground),
    ) {
        IosNavBar(
            title = "",
            customTitle = {
                MessageCenterSegmentedTitle(
                    selectedTab = messagePagerState.currentPage,
                    notificationUnread = state.unreadCount,
                    chatUnread = chatUnread,
                    onSelect = onMessageSubTabChange,
                )
            },
            onBack = null,
            trailing = {
                if (messagePagerState.currentPage == 0) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable { markAllReadTrigger++ },
                        contentAlignment = Alignment.Center,
                    ) {
                        BroomGlyph(tint = IosTheme.colors.label)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            chatShowSearch = !chatShowSearch
                            if (!chatShowSearch) chatSearchQuery = ""
                        }) {
                            Icon(
                                imageVector = if (chatShowSearch) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "搜索",
                                tint = IosTheme.colors.label,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        TextButton(
                            onClick = { viewModel.loadChatChannels(refresh = true) },
                            enabled = !chat.loadingChannels,
                        ) {
                            Text("刷新", color = IosTheme.colors.accent)
                        }
                    }
                }
            },
        )
        HorizontalPager(
            state = messagePagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            beyondViewportPageCount = 1,
        ) { page ->
            if (page == 0) {
                ProfileScreen(
                    state.username,
                    profile,
                    viewModel::loadProfile,
                    onOpenTopic = { id, title, postNumber ->
                        viewModel.markNotificationTopicPending(id, postNumber)
                        val currentRoute = stack.current
                        if (currentRoute is Route.TopicDetail && currentRoute.topicId == id) {
                            viewModel.loadTopic(
                                id,
                                postNumber = postNumber,
                                resumePostNumber = viewModel.resolveResumePostNumber(id, postNumber),
                                fromNotification = true,
                            )
                        } else {
                            stack.push(Route.TopicDetail(id, title, postNumber))
                        }
                    },
                    onOpenUser = viewModel::openUserCard,
                    onDiagnostics = { stack.push(Route.Diagnostics) },
                    onSettings = { stack.push(Route.Settings) },
                    active = active && messagePagerState.currentPage == 0,
                    notificationOnly = true,
                    showTopBar = false,
                    markAllReadTrigger = markAllReadTrigger,
                    onBack = null,
                    onReadNotification = viewModel::readNotification,
                    onMarkAllNotificationsRead = viewModel::markAllNotificationsRead,
                    notificationFilter = notificationFilter,
                    onNotificationFilter = viewModel::setNotificationFilter,
                    unreadFilters = state.unreadFilters,
                    scrollToTopRequest = if (messagePagerState.currentPage == 0) scrollToTopRequest else 0,
                )
            } else {
                ChatListScreen(
                    state = chat,
                    active = active && messagePagerState.currentPage == 1,
                    onLoad = { viewModel.loadChatChannels() },
                    onRefresh = { viewModel.loadChatChannels(refresh = true) },
                    onOpenChannel = { channel -> stack.push(Route.ChatRoom(channel.id, channel.displayTitle)) },
                    onBack = null,
                    embedded = true,
                    showTopBar = false,
                    externalShowSearch = chatShowSearch,
                    externalSearchQuery = chatSearchQuery,
                    onExternalSearchQueryChange = { chatSearchQuery = it },
                    bottomContentPadding = 72.dp,
                )
            }
        }
    }
}

@Composable
private fun ProfileRoute(
    state: UiState,
    viewModel: MainViewModel,
    stack: PaneNavigator,
    active: Boolean,
    scrollToTopRequest: Int,
    onOpenConnect: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenWebUrl: (String) -> Unit,
    onOpenDeviceLogin: () -> Unit,
    onComposePrivateMessage: (String) -> Unit,
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val drafts by viewModel.drafts.collectAsStateWithLifecycle()
    val accountState by viewModel.accounts.collectAsStateWithLifecycle()
    val userBadges by viewModel.userBadges.collectAsStateWithLifecycle()
    val isUserBadgesLoading by viewModel.isUserBadgesLoading.collectAsStateWithLifecycle()
    val cdkScoreState by viewModel.cdkScore.collectAsStateWithLifecycle()
    val notificationFilter by viewModel.notificationFilter.collectAsStateWithLifecycle()

    ProfileScreen(
        state.username,
        profile,
        viewModel::loadProfile,
        onOpenTopic = { id, title, postNumber ->
            val currentRoute = stack.current
            if (currentRoute is Route.TopicDetail && currentRoute.topicId == id) {
                viewModel.loadTopic(
                    id,
                    postNumber = postNumber,
                    resumePostNumber = viewModel.resolveResumePostNumber(id, postNumber),
                )
            } else {
                stack.push(Route.TopicDetail(id, title, postNumber))
            }
        },
        onOpenUserTopics = { username, title, isBookmark ->
            stack.push(Route.UserTopics(username, title, isBookmark))
        },
        onOpenUserReplies = { username ->
            stack.push(Route.UserReplies(username))
        },
        onOpenUserActions = { username, title, filter ->
            stack.push(Route.UserReplies(username, title, filter))
        },
        draftCount = drafts.items.size.toString(),
        onOpenDrafts = { stack.push(Route.Drafts) },
        onDiagnostics = { stack.push(Route.Diagnostics) },
        onSettings = { stack.push(Route.Settings) },
        accountState = accountState,
        onRefreshAccounts = viewModel::refreshAccounts,
        onSwitchAccount = viewModel::switchAccount,
        onRemoveAccount = viewModel::removeAccount,
        onAddAccount = viewModel::addAccount,
        onOpenConnect = onOpenConnect,
        onOpenHistory = { stack.push(Route.BrowsingHistory) },
        onOpenFollowing = { state.username?.let { stack.push(Route.FollowList(it)) } },
        onOpenChat = onOpenChat,
        onOpenBlacklist = { stack.push(Route.Blacklist) },
        onOpenLdcStore = { onOpenWebUrl(org.linuxdo.android.ui.screen.ProfileWebApp.Store.url) },
        onOpenLdcMail = { onOpenWebUrl(org.linuxdo.android.ui.screen.ProfileWebApp.Mail.url) },
        onOpenAppsPlaza = { onOpenWebUrl(org.linuxdo.android.ui.screen.LINUXDO_APPS_PLAZA_URL) },
        onOpenPendingPosts = { stack.push(Route.PendingPosts) },
        onOpenInviteLinks = { stack.push(Route.InviteLinks) },
        onOpenDeviceLogin = onOpenDeviceLogin,
        onOpenUser = { username, primaryAvatar, staticAvatar ->
            stack.push(Route.UserProfile(username, primaryAvatar, staticAvatar))
        },
        onComposePrivateMessage = onComposePrivateMessage,
        onLogout = viewModel::logout,
        userBadges = userBadges,
        isUserBadgesLoading = isUserBadgesLoading,
        onRefreshUserBadges = viewModel::loadUserBadges,
        cdkScore = cdkScoreState.score.takeIf {
            cdkScoreState.username.equals(state.username, ignoreCase = true)
        },
        onLoadCdkScore = { viewModel.onProfileTabVisible() },
        cdkNeedsAuthorization = cdkScoreState.needsAuthorization &&
            cdkScoreState.username.equals(state.username, ignoreCase = true),
        cdkLoading = cdkScoreState.loading &&
            cdkScoreState.username.equals(state.username, ignoreCase = true),
        onAuthorizeCdk = viewModel::authorizeCdk,
        active = active,
        onReadNotification = viewModel::readNotification,
        notificationFilter = notificationFilter,
        onNotificationFilter = viewModel::setNotificationFilter,
        unreadFilters = state.unreadFilters,
        scrollToTopRequest = scrollToTopRequest,
        trailing = {},
    )
}

@Composable
private fun SettingsRoute(
    page: org.linuxdo.android.ui.nav.SettingsPage?,
    viewModel: MainViewModel,
    stack: PaneNavigator,
    onOpenWebUrl: (String) -> Unit,
) {
    val context = LocalContext.current
    val treeView by viewModel.treeView.collectAsStateWithLifecycle()
    val showUnreadDot by viewModel.showUnreadDot.collectAsStateWithLifecycle()
    val unreadDotPosition by viewModel.unreadDotPosition.collectAsStateWithLifecycle()
    val showTopicUnreadDot by viewModel.showTopicUnreadDot.collectAsStateWithLifecycle()
    val topicUnreadDotPosition by viewModel.topicUnreadDotPosition.collectAsStateWithLifecycle()
    val seeSignatures by viewModel.seeSignatures.collectAsStateWithLifecycle()
    val signatureSyncBusy by viewModel.signatureSyncBusy.collectAsStateWithLifecycle()
    val signatureSyncNotice by viewModel.signatureSyncNotice.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val fontScale by viewModel.fontScale.collectAsStateWithLifecycle()
    val showTopicScrollbar by viewModel.showTopicScrollbar.collectAsStateWithLifecycle()
    val splitLayoutEnabled by viewModel.splitLayoutEnabled.collectAsStateWithLifecycle()
    val glassEffectEnabled by viewModel.glassEffectEnabled.collectAsStateWithLifecycle()
    val floatingBallEnabled by viewModel.floatingBallEnabled.collectAsStateWithLifecycle()
    val floatingBallIdleAlpha by viewModel.floatingBallIdleAlpha.collectAsStateWithLifecycle()
    val floatingBallActions by viewModel.floatingBallActions.collectAsStateWithLifecycle()
    val launcherShortcutActions by viewModel.launcherShortcutActions.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val syncReadProgress by viewModel.syncReadProgress.collectAsStateWithLifecycle()
    val autoRefreshIncoming by viewModel.autoRefreshIncoming.collectAsStateWithLifecycle()
    val autoRefreshInterval by viewModel.autoRefreshInterval.collectAsStateWithLifecycle()
    val autoReadClipboardEnabled by viewModel.autoReadClipboardEnabled.collectAsStateWithLifecycle()
    val backgroundNotification by viewModel.backgroundNotification.collectAsStateWithLifecycle()
    val notificationPollInterval by viewModel.notificationPollInterval.collectAsStateWithLifecycle()
    val customRealtimeSeconds by viewModel.customRealtimeSeconds.collectAsStateWithLifecycle()
    val notificationScope by viewModel.notificationScope.collectAsStateWithLifecycle()
    val keepAliveService by viewModel.keepAliveService.collectAsStateWithLifecycle()
    val dohEnabled by viewModel.dohEnabled.collectAsStateWithLifecycle()
    val dohServers by viewModel.dohServers.collectAsStateWithLifecycle()
    val selectedDohServerUrl by viewModel.selectedDohServerUrl.collectAsStateWithLifecycle()
    val dohAutoFailover by viewModel.dohAutoFailover.collectAsStateWithLifecycle()
    val dohAutoOptimize by viewModel.dohAutoOptimize.collectAsStateWithLifecycle()
    val dohForceOverProxy by viewModel.dohForceOverProxy.collectAsStateWithLifecycle()
    val dohLatencies by viewModel.dohLatencies.collectAsStateWithLifecycle()
    val dohSummaries by viewModel.dohSummaries.collectAsStateWithLifecycle()
    val isTestingAllDoh by viewModel.isTestingAllDoh.collectAsStateWithLifecycle()
    val smartRouteMode by viewModel.smartRouteMode.collectAsStateWithLifecycle()
    val smartDirectLatency by viewModel.smartDirectLatency.collectAsStateWithLifecycle()
    val smartDohLatency by viewModel.smartDohLatency.collectAsStateWithLifecycle()
    val smartRouteSummary by viewModel.smartRouteSummary.collectAsStateWithLifecycle()
    val isSmartEvaluating by viewModel.isSmartEvaluating.collectAsStateWithLifecycle()
    val edgeIpState by viewModel.edgeIpState.collectAsStateWithLifecycle()
    val feedGraphicMode by viewModel.feedGraphicMode.collectAsStateWithLifecycle()
    val feedDisplayMode by viewModel.feedDisplayMode.collectAsStateWithLifecycle()
    val listCoverGuardMode by viewModel.listCoverGuardMode.collectAsStateWithLifecycle()
    val skinPreset by viewModel.skinPreset.collectAsStateWithLifecycle()
    val isSelfHealing by viewModel.isSelfHealing.collectAsStateWithLifecycle()

    SettingsScreen(
        page = page,
        onOpenPage = { stack.push(Route.SettingsDetail(it)) },
        treeView = treeView,
        onTreeView = viewModel::setTreeView,
        showUnreadDot = showUnreadDot,
        onShowUnreadDot = viewModel::setShowUnreadDot,
        unreadDotPosition = unreadDotPosition,
        onUnreadDotPosition = viewModel::setUnreadDotPosition,
        showTopicUnreadDot = showTopicUnreadDot,
        onShowTopicUnreadDot = viewModel::setShowTopicUnreadDot,
        topicUnreadDotPosition = topicUnreadDotPosition,
        onTopicUnreadDotPosition = viewModel::setTopicUnreadDotPosition,
        seeSignatures = seeSignatures,
        signatureSyncBusy = signatureSyncBusy,
        signatureSyncNotice = signatureSyncNotice,
        onSyncSeeSignatures = { viewModel.syncSignaturePreference(fromWebPreferences = false) },
        onOpenWebSignaturePreferences = {
            viewModel.clearSignatureSyncNotice()
            onOpenWebUrl("${org.linuxdo.android.Config.BASE_URL}/my/preferences/profile")
        },
        onBack = { stack.pop() },
        themeMode = themeMode,
        onThemeMode = viewModel::setThemeMode,
        fontScale = fontScale,
        onFontScale = viewModel::setFontScale,
        showTopicScrollbar = showTopicScrollbar,
        onShowTopicScrollbar = viewModel::setShowTopicScrollbar,
        splitLayoutEnabled = splitLayoutEnabled,
        onSplitLayoutEnabled = viewModel::setSplitLayoutEnabled,
        glassEffectEnabled = glassEffectEnabled,
        onGlassEffectEnabled = viewModel::setGlassEffectEnabled,
        floatingBallEnabled = floatingBallEnabled,
        onFloatingBallEnabled = viewModel::setFloatingBallEnabled,
        floatingBallIdleAlpha = floatingBallIdleAlpha,
        onFloatingBallIdleAlphaChange = viewModel::setFloatingBallIdleAlpha,
        floatingBallActions = floatingBallActions,
        onFloatingBallActions = viewModel::setFloatingBallActions,
        launcherShortcutActions = launcherShortcutActions,
        onLauncherShortcutActions = viewModel::setLauncherShortcutActions,
        updateState = updateState,
        onCheckUpdate = viewModel::onVersionItemClick,
        syncReadProgress = syncReadProgress,
        onSyncReadProgress = viewModel::setSyncReadProgress,
        onDiagnostics = { stack.push(Route.Diagnostics) },
        onLogout = viewModel::logout,
        autoRefreshIncoming = autoRefreshIncoming,
        onAutoRefreshIncoming = viewModel::setAutoRefreshIncoming,
        autoRefreshInterval = autoRefreshInterval,
        onAutoRefreshInterval = viewModel::setAutoRefreshInterval,
        autoReadClipboard = autoReadClipboardEnabled,
        onAutoReadClipboard = viewModel::setAutoReadClipboardEnabled,
        backgroundNotification = backgroundNotification,
        onBackgroundNotification = viewModel::setBackgroundNotification,
        notificationPollInterval = notificationPollInterval,
        onNotificationPollInterval = viewModel::setNotificationPollInterval,
        customRealtimeSeconds = customRealtimeSeconds,
        onCustomRealtimeSeconds = viewModel::setCustomRealtimeSeconds,
        notificationScope = notificationScope,
        onNotificationScope = viewModel::setNotificationScope,
        keepAliveService = keepAliveService,
        onKeepAliveService = viewModel::setKeepAliveService,
        onTestNotification = viewModel::testPushNotification,
        dohEnabled = dohEnabled,
        onDohEnabled = viewModel::setDohEnabled,
        dohServers = dohServers,
        selectedDohServerUrl = selectedDohServerUrl,
        onDohServerSelected = viewModel::setDohServerSelected,
        dohAutoFailover = dohAutoFailover,
        onDohAutoFailover = viewModel::setDohAutoFailover,
        dohAutoOptimize = dohAutoOptimize,
        onDohAutoOptimize = viewModel::setDohAutoOptimize,
        dohForceOverProxy = dohForceOverProxy,
        onDohForceOverProxy = viewModel::setDohForceOverProxy,
        dohLatencies = dohLatencies,
        dohSummaries = dohSummaries,
        isTestingAllDoh = isTestingAllDoh,
        onTestDohServer = viewModel::testDohServer,
        onTestAllDohServers = viewModel::testAllDohServers,
        smartRouteMode = smartRouteMode,
        smartDirectLatency = smartDirectLatency,
        smartDohLatency = smartDohLatency,
        smartRouteSummary = smartRouteSummary,
        edgeIpState = edgeIpState,
        isSmartEvaluating = isSmartEvaluating,
        onEvaluateSmartRoute = viewModel::evaluateSmartRoute,
        onAddCustomDohServer = viewModel::addCustomDohServer,
        onUpdateDohServer = viewModel::updateDohServer,
        onDeleteDohServer = viewModel::deleteDohServer,
        onResetDohServers = viewModel::resetDohServersToDefault,
        feedGraphicMode = feedGraphicMode,
        onFeedGraphicMode = viewModel::setFeedGraphicMode,
        feedDisplayMode = feedDisplayMode,
        onFeedDisplayMode = viewModel::setFeedDisplayMode,
        listCoverGuardMode = listCoverGuardMode,
        onListCoverGuardMode = viewModel::setListCoverGuardMode,
        skinPreset = skinPreset,
        onSkinPreset = viewModel::setSkinPreset,
        isSelfHealing = isSelfHealing,
        onSelfHealNetwork = { viewModel.selfHealNetwork(context) },
        exportDiagnosticsBundle = viewModel::buildDiagnosticsExport,
    )
}

@Composable
private fun BootScreen() {
    Box(
        Modifier.fillMaxSize().background(IosTheme.colors.groupedBackground),
        contentAlignment = Alignment.Center,
    ) {
        IosActivityIndicator(diameter = 28.dp)
    }
}

@Composable
private fun ClipboardLinkDetectionCard(
    rawUrl: String,
    link: InternalTopicLink,
    onView: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    val accentColor = IosTheme.colors.accent
    val miniAppName = link.miniAppUrl?.let { org.linuxdo.android.ui.screen.rememberMiniAppName(it) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(16.dp))
            .appGlassEffect(hazeState, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(20.dp)) {
                    scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                        val stroke = Stroke(2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val l1 = Path().apply {
                            moveTo(10f, 13f); lineTo(8f, 15f); cubicTo(6.5f, 16.5f, 6.5f, 19f, 8f, 20.5f); cubicTo(9.5f, 22f, 12f, 22f, 13.5f, 20.5f); lineTo(15.5f, 18.5f)
                        }
                        val l2 = Path().apply {
                            moveTo(14f, 11f); lineTo(16f, 9f); cubicTo(17.5f, 7.5f, 17.5f, 5f, 16f, 3.5f); cubicTo(14.5f, 2f, 12f, 2f, 10.5f, 3.5f); lineTo(8.5f, 5.5f)
                        }
                        drawPath(l1, accentColor, style = stroke)
                        drawPath(l2, accentColor, style = stroke)
                        drawLine(accentColor, Offset(9.5f, 14.5f), Offset(14.5f, 9.5f), strokeWidth = 2.0f, cap = StrokeCap.Round)
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = if (link.isMiniApp) "检测到小程序链接" else "检测到剪贴板帖子链接",
                    style = IosTheme.type.footnote.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp),
                    color = IosTheme.colors.label,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val floorText = if (link.postNumber != null) " · #${link.postNumber}楼" else ""
                Text(
                    text = if (link.isMiniApp) miniAppName ?: rawUrl else "话题 #${link.topicId}$floorText",
                    style = IosTheme.type.caption.copy(fontSize = 12.sp),
                    color = IosTheme.colors.secondaryLabel,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(IosTheme.colors.accent)
                    .clickable(onClick = onView)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "打开",
                    color = Color.White,
                    style = IosTheme.type.footnote.copy(fontWeight = FontWeight.Bold, fontSize = 12.5.sp),
                )
            }

            Spacer(Modifier.width(6.dp))

            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "✕",
                    color = IosTheme.colors.secondaryLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

private fun formatDownloadBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
        return if (kb < 10.0) String.format(java.util.Locale.US, "%.1f KB", kb) else "${kb.roundToInt()} KB"
    }
    val mb = kb / 1024.0
    return if (mb < 1024.0) {
        String.format(java.util.Locale.US, "%.2f MB", mb)
    } else {
        String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
    }
}

private fun openDownloadedAttachment(context: Context, uri: Uri, mimeType: String?) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType?.takeIf { it.isNotBlank() } ?: "*/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val opened = runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!opened) {
        Toast.makeText(context, "未找到可直接打开此文件的应用，已保存至「下载/LinuxDo」", Toast.LENGTH_LONG).show()
    }
}

/**
 * 全局悬浮附件下载进度卡片（iOS 灵动胶囊风格）：
 * 挂载在 AppShell 顶层，切换出话题或切 Tab 后仍持续在后台下载并实时推进进度。
 */
@Composable
private fun AttachmentDownloadOverlayCard(
    state: AttachmentDownloadUiState,
    dark: Boolean,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (Uri, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val accent = IosTheme.colors.accent
    val successColor = if (dark) Color(0xFF30D158) else Color(0xFF28B446)
    val errorColor = if (dark) Color(0xFFFF453A) else Color(0xFFE53935)
    val tintColor = when (state.stage) {
        AttachmentDownloadStage.COMPLETED -> successColor
        AttachmentDownloadStage.FAILED -> errorColor
        else -> accent
    }
    val borderColor = if (dark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        IosTheme.colors.separator.copy(alpha = 0.48f)
    }
    val rawProgress = state.progressFraction
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress ?: 0f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "attachmentDownloadProgress",
    )
    val infiniteTransition = rememberInfiniteTransition(label = "attachmentDownloadShimmer")
    val shimmerOffset by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "attachmentShimmerOffset",
    )
    val spinnerAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "attachmentSpinnerAngle",
    )

    val subtitleText = when (state.stage) {
        AttachmentDownloadStage.DOWNLOADING -> {
            val sizePart = if (state.totalBytes > 0L) {
                "${formatDownloadBytes(state.downloadedBytes)} / ${formatDownloadBytes(state.totalBytes)}"
            } else if (state.downloadedBytes > 0L) {
                "已接收 ${formatDownloadBytes(state.downloadedBytes)}"
            } else {
                "正在接收数据…"
            }
            val speedPart = if (state.speedBytesPerSec > 0L) " · ${formatDownloadBytes(state.speedBytesPerSec)}/s" else ""
            sizePart + speedPart
        }
        AttachmentDownloadStage.COMPLETED -> {
            val sizePart = if (state.downloadedBytes > 0L) " · ${formatDownloadBytes(state.downloadedBytes)}" else ""
            "下载完成$sizePart · 下载/LinuxDo"
        }
        AttachmentDownloadStage.FAILED -> state.statusText
        else -> state.statusText
    }

    val percentText = if (state.stage == AttachmentDownloadStage.DOWNLOADING && rawProgress != null) {
        "${(animatedProgress * 100f).roundToInt().coerceIn(0, 100)}%"
    } else {
        null
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (dark) 18.dp else 12.dp,
                shape = RoundedCornerShape(18.dp),
                ambientColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.16f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.16f),
            )
            .clip(RoundedCornerShape(18.dp))
            .background(IosTheme.colors.card)
            .border(0.6.dp, borderColor, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 左侧状态徽章（进行中带实时环形进度/旋转光弧，完成为勾选，失败为叹号）
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tintColor.copy(alpha = if (dark) 0.18f else 0.11f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(26.dp)) {
                        val strokeW = 2.2.dp.toPx()
                        val pad = strokeW / 2f
                        val arcSize = Size(size.width - strokeW, size.height - strokeW)
                        when (state.stage) {
                            AttachmentDownloadStage.COMPLETED -> {
                                drawCircle(
                                    color = tintColor.copy(alpha = 0.2f),
                                    radius = size.minDimension / 2f - pad,
                                    style = Stroke(width = strokeW),
                                )
                                val check = Path().apply {
                                    moveTo(size.width * 0.27f, size.height * 0.52f)
                                    lineTo(size.width * 0.44f, size.height * 0.69f)
                                    lineTo(size.width * 0.74f, size.height * 0.34f)
                                }
                                drawPath(
                                    path = check,
                                    color = tintColor,
                                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                )
                            }
                            AttachmentDownloadStage.FAILED -> {
                                drawCircle(
                                    color = tintColor.copy(alpha = 0.25f),
                                    radius = size.minDimension / 2f - pad,
                                    style = Stroke(width = strokeW),
                                )
                                drawLine(
                                    color = tintColor,
                                    start = Offset(size.width * 0.5f, size.height * 0.28f),
                                    end = Offset(size.width * 0.5f, size.height * 0.57f),
                                    strokeWidth = 2.3.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                                drawCircle(
                                    color = tintColor,
                                    radius = 1.4.dp.toPx(),
                                    center = Offset(size.width * 0.5f, size.height * 0.71f),
                                )
                            }
                            else -> {
                                drawArc(
                                    color = tintColor.copy(alpha = 0.18f),
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = Offset(pad, pad),
                                    size = arcSize,
                                    style = Stroke(width = strokeW),
                                )
                                if (rawProgress != null && state.stage == AttachmentDownloadStage.DOWNLOADING) {
                                    drawArc(
                                        color = tintColor,
                                        startAngle = -90f,
                                        sweepAngle = (animatedProgress * 360f).coerceAtLeast(10f),
                                        useCenter = false,
                                        topLeft = Offset(pad, pad),
                                        size = arcSize,
                                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                                    )
                                } else {
                                    drawArc(
                                        color = tintColor,
                                        startAngle = spinnerAngle - 90f,
                                        sweepAngle = 105f,
                                        useCenter = false,
                                        topLeft = Offset(pad, pad),
                                        size = arcSize,
                                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                                    )
                                }
                                // 居中精巧向下下载箭头
                                val arrowStroke = 1.8.dp.toPx()
                                drawLine(
                                    color = tintColor,
                                    start = Offset(size.width * 0.5f, size.height * 0.30f),
                                    end = Offset(size.width * 0.5f, size.height * 0.66f),
                                    strokeWidth = arrowStroke,
                                    cap = StrokeCap.Round,
                                )
                                val arrowHead = Path().apply {
                                    moveTo(size.width * 0.36f, size.height * 0.53f)
                                    lineTo(size.width * 0.5f, size.height * 0.68f)
                                    lineTo(size.width * 0.64f, size.height * 0.53f)
                                }
                                drawPath(
                                    path = arrowHead,
                                    color = tintColor,
                                    style = Stroke(width = arrowStroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = state.fileName,
                            style = IosTheme.type.footnote.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp),
                            color = IosTheme.colors.label,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (state.pendingCount > 0) {
                            Text(
                                text = "+${state.pendingCount} 排队",
                                style = IosTheme.type.caption.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                color = accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(accent.copy(alpha = if (dark) 0.2f else 0.11f))
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = subtitleText,
                            style = IosTheme.type.caption.copy(fontSize = 11.8.sp),
                            color = when (state.stage) {
                                AttachmentDownloadStage.COMPLETED -> successColor
                                AttachmentDownloadStage.FAILED -> errorColor
                                else -> IosTheme.colors.secondaryLabel
                            },
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (percentText != null) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = percentText,
                                style = IosTheme.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                color = accent,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Spacer(Modifier.width(10.dp))

                when (state.stage) {
                    AttachmentDownloadStage.COMPLETED -> {
                        val savedUri = state.savedUri
                        if (savedUri != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(successColor)
                                    .clickable {
                                        onOpen(savedUri, state.savedMimeType)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "打开",
                                    color = Color.White,
                                    style = IosTheme.type.caption.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "✕",
                                color = IosTheme.colors.secondaryLabel,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    AttachmentDownloadStage.FAILED -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(accent)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "重试",
                                color = Color.White,
                                style = IosTheme.type.caption.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "✕",
                                color = IosTheme.colors.secondaryLabel,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(IosTheme.colors.fieldBackground)
                                .clickable(onClick = onCancel)
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "取消",
                                color = IosTheme.colors.secondaryLabel,
                                style = IosTheme.type.caption.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp),
                            )
                        }
                    }
                }
            }

            // 底部圆角丝滑进度条（进行中显示，有总大小时平滑梯度推进，未知大小时流光扫描）
            if (state.isActive) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(IosTheme.colors.fieldBackground),
                ) {
                    if (rawProgress != null && state.stage == AttachmentDownloadStage.DOWNLOADING) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedProgress.coerceAtLeast(0.02f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(accent.copy(alpha = 0.85f), accent),
                                    ),
                                ),
                        )
                    } else {
                        Canvas(Modifier.fillMaxSize()) {
                            val barWidth = size.width * 0.36f
                            val startX = shimmerOffset * size.width
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        accent.copy(alpha = 0.15f),
                                        accent,
                                        accent.copy(alpha = 0.15f),
                                    ),
                                    startX = startX,
                                    endX = startX + barWidth,
                                ),
                                topLeft = Offset(startX, 0f),
                                size = Size(barWidth, size.height),
                                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                            )
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun findHostActivity(context: Context): android.app.Activity? = when (context) {
    is android.app.Activity -> context
    is android.content.ContextWrapper -> findHostActivity(context.baseContext)
    else -> null
}
