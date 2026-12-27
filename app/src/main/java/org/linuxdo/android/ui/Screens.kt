package org.linuxdo.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.res.stringResource
import org.linuxdo.android.AppLocale
import org.linuxdo.android.R
import org.linuxdo.android.net.gecko.CfDiagnosticMode
import org.linuxdo.android.net.gecko.CfDiagnosticSession
import org.linuxdo.android.net.gecko.CfDiagnosticStatus
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.window.Dialog
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import org.linuxdo.android.data.UserBadgeItem
import org.linuxdo.android.data.ProfileEntry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import org.linuxdo.android.ui.design.AppFontScale
import org.linuxdo.android.Config
import org.linuxdo.android.BuildConfig
import org.linuxdo.android.data.SavedTopic
import org.linuxdo.android.service.NotificationHelper
import org.linuxdo.android.service.ApkUpdateInstaller
import org.linuxdo.android.data.DiscourseTagInfo
import org.linuxdo.android.data.SessionStore
import org.linuxdo.android.data.AutoRefreshInterval
import org.linuxdo.android.data.NotificationPollInterval
import org.linuxdo.android.data.NotificationScope
import org.linuxdo.android.data.AttachedMedia
import org.linuxdo.android.net.NetworkPath
import org.linuxdo.android.net.DohServer
import org.linuxdo.android.net.DohPresets
import org.linuxdo.android.ui.design.IosDivider
import org.linuxdo.android.ui.design.IosGroupCard
import org.linuxdo.android.ui.design.avatarShape
import org.linuxdo.android.ui.design.detectHoldToDragGesture
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import org.linuxdo.android.data.EditorSuggestion
import org.linuxdo.android.data.EditorCompletionRequest
import org.linuxdo.android.ui.design.IosActivityIndicator
import org.linuxdo.android.ui.design.IosLargeTitleScaffold
import org.linuxdo.android.ui.design.IosMetrics
import org.linuxdo.android.ui.design.IosRow
import org.linuxdo.android.ui.design.IosTheme
import org.linuxdo.android.ui.design.FullscreenDialog
import org.linuxdo.android.ui.design.IosLoadingBox
import org.linuxdo.android.ui.design.IosSwitch
import org.linuxdo.android.ui.design.UserAvatar
import org.linuxdo.android.ui.nav.SettingsPage
import org.linuxdo.android.data.ProfileSection
import org.linuxdo.android.data.NotificationFilter
import org.linuxdo.android.ui.AccountUiState
import org.linuxdo.android.ui.screen.AccountSwitchBottomSheet
import coil.compose.AsyncImage
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import org.linuxdo.android.ui.screen.ErrorNotice
import org.linuxdo.android.ui.screen.EmptyNotice
import android.widget.Toast
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import java.util.Locale
import java.io.File
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.SolidColor
import androidx.activity.compose.BackHandler
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.EditText
import android.text.style.ReplacementSpan
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.Editable
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Path as AndroidPath
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.Matrix
import android.view.MotionEvent
import android.view.Gravity
import android.text.InputType
import coil.request.ImageRequest
import coil.imageLoader
import coil.size.Precision
import coil.size.Scale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.first
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import org.linuxdo.android.data.Category
import org.linuxdo.android.data.FloatingAction
import org.linuxdo.android.data.LauncherShortcutAction
import dev.chrisbanes.haze.HazeState
import org.linuxdo.android.ui.design.LocalFloatingBallIdleAlpha
import org.linuxdo.android.ui.design.appFloatingGlassEffect
import org.linuxdo.android.ui.design.appGlassEffect
import org.linuxdo.android.ui.design.appGlassSource
import org.linuxdo.android.ui.screen.FloatingActionIcon
import org.linuxdo.android.data.DraftItem
import org.linuxdo.android.data.avatarUrlOf
import org.linuxdo.android.data.AvatarCache
import org.linuxdo.android.data.isAnimatedAvatarPath
import org.linuxdo.android.data.compactCategoryGroups
import org.linuxdo.android.data.creatableCategories
import org.linuxdo.android.data.fixedTagsForCategory
import org.linuxdo.android.data.flattenCategories
import org.linuxdo.android.ui.design.IosNavBar
import org.linuxdo.android.ui.format.RelativeTime
import org.linuxdo.android.ui.screen.ComposerAttachmentIcon
import org.linuxdo.android.ui.screen.ComposerEmojiIcon
import org.linuxdo.android.ui.screen.ComposerImageIcon
import org.linuxdo.android.ui.screen.ComposerBoldIcon
import org.linuxdo.android.ui.screen.ComposerPollIcon
import android.graphics.Typeface
import android.text.TextUtils
import androidx.core.graphics.ColorUtils
import org.linuxdo.android.ui.screen.ComposerTagIcon
import org.linuxdo.android.ui.screen.ComposerLockIcon
import org.linuxdo.android.ui.screen.PostAction
import org.linuxdo.android.ui.screen.PostActionIcon
import org.linuxdo.android.ui.screen.QuickEmojiPicker
import org.linuxdo.android.ui.screen.LevelBadge
import org.linuxdo.android.ui.screen.categoryBaseNameOf
import org.linuxdo.android.ui.screen.categoryLevelOf
import org.linuxdo.android.ui.screen.levelPillColors
import org.linuxdo.android.ui.screen.parseCategoryColor

/** 列表攒够这么多条才允许继续自动翻页;不足则改成手动按钮。 */
private const val AUTO_LOAD_THRESHOLD = 20

/**
 * 角标实测下发后,桌面保持人造数字的时长。
 *
 * 未读每 10 秒轮询一次,不冻结的话实测数字按不到 Home 键就被真实未读覆盖了。
 */
/**
 * 精美蓝盾认证徽章 (科技蓝渐变盾牌 + 纯白对勾 + 外发光晕)
 */
@Composable
fun ProfileVerifiedBadge(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(17.dp)) {
        val w = size.width
        val h = size.height

        // 外层柔和微光辉光
        drawCircle(
            color = Color(0x3538BDF8),
            radius = w * 0.55f,
            center = Offset(w * 0.5f, h * 0.5f)
        )

        // 盾牌几何路径
        val shieldPath = Path().apply {
            moveTo(w * 0.5f, h * 0.08f)
            cubicTo(w * 0.85f, h * 0.08f, w * 0.95f, h * 0.22f, w * 0.92f, h * 0.52f)
            cubicTo(w * 0.88f, h * 0.78f, w * 0.55f, h * 0.96f, w * 0.5f, h * 0.98f)
            cubicTo(w * 0.45f, h * 0.96f, w * 0.12f, h * 0.78f, w * 0.08f, h * 0.52f)
            cubicTo(w * 0.05f, h * 0.22f, w * 0.15f, h * 0.08f, w * 0.5f, h * 0.08f)
            close()
        }

        // 渐变填充 (天蓝 -> 宝石蓝)
        drawPath(
            path = shieldPath,
            brush = Brush.verticalGradient(
                listOf(Color(0xFF38BDF8), Color(0xFF0284C7))
            )
        )

        // 细微高光内描边
        drawPath(
            path = shieldPath,
            color = Color(0x90BAE6FD),
            style = Stroke(width = 1.dp.toPx())
        )

        // 中间对勾 (Checkmark)
        val checkPath = Path().apply {
            moveTo(w * 0.32f, h * 0.52f)
            lineTo(w * 0.46f, h * 0.67f)
            lineTo(w * 0.70f, h * 0.38f)
        }
        drawPath(
            path = checkPath,
            color = Color.White,
            style = Stroke(
                width = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

data class ProfileBannerTheme(
    val bgColors: List<Color>,
    val borderColor: Color,
    val textColor: Color,
    val btnColors: List<Color>,
    val shieldPrimary: Color,
    val shieldAccent: Color,
)

/**
 * 信任等级横幅左侧突出的立体微光盾牌
 * (立体微发光光晕 + 盾牌双层描边 + 内部星芒 + 尊荣等级文字)
 * 严格联动用户等级设计规范：Lv.2 温润琥珀金(绝无绿)，Lv.3 华贵深金皇冠
 */
@Composable
fun ProfileShieldBadge(
    level: Int,
    primaryColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.size(width = 44.dp, height = 50.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. 底层大范围微光晕 (Glow)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.45f), Color.Transparent),
                    center = Offset(w * 0.5f, h * 0.5f),
                    radius = w * 0.68f
                )
            )

            // 2. 盾牌几何路径
            val shieldPath = Path().apply {
                moveTo(w * 0.5f, h * 0.06f)
                cubicTo(w * 0.88f, h * 0.06f, w * 0.98f, h * 0.20f, w * 0.94f, h * 0.55f)
                cubicTo(w * 0.90f, h * 0.80f, w * 0.56f, h * 0.97f, w * 0.5f, h * 0.99f)
                cubicTo(w * 0.44f, h * 0.97f, w * 0.10f, h * 0.80f, w * 0.06f, h * 0.55f)
                cubicTo(w * 0.02f, h * 0.20f, w * 0.12f, h * 0.06f, w * 0.5f, h * 0.06f)
                close()
            }

            // 3. 盾牌半透明立体填充
            drawPath(
                path = shieldPath,
                brush = Brush.verticalGradient(
                    listOf(
                        primaryColor.copy(alpha = 0.90f),
                        accentColor.copy(alpha = 0.95f)
                    )
                )
            )

            // 4. 金属发光高光描边
            drawPath(
                path = shieldPath,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.75f), accentColor)
                ),
                style = Stroke(width = 1.6.dp.toPx())
            )

            // 5. 顶部微小星芒 ✨ (3 颗闪烁点)
            val starPoints = listOf(
                Offset(w * 0.36f, h * 0.23f) to 1.1.dp.toPx(),
                Offset(w * 0.50f, h * 0.18f) to 1.6.dp.toPx(),
                Offset(w * 0.64f, h * 0.23f) to 1.1.dp.toPx(),
            )
            for ((center, radius) in starPoints) {
                drawCircle(color = Color.White.copy(alpha = 0.92f), radius = radius, center = center)
            }
        }

        // 中部尊荣等级文字 Lv.X
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 8.dp)
        ) {
            Text(
                text = "Lv.$level",
                style = IosTheme.type.caption.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.2).sp
                ),
                color = Color.White,
            )
        }
    }
}

/**
 * 拟态微光玻璃球金刚位图标
 * (立体渐变球底 + 专属主题色内发光晕 + 弧形环境高光 + 细微立体描边)
 */
@Composable
fun SphereIconButton(
    title: String,
    iconGlyph: String,
    glowColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = IosTheme.colors.isDark
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // 1. 底层立体玻璃球底座
                val sphereBrush = Brush.radialGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFF2C3342), Color(0xFF141720))
                    } else {
                        listOf(Color(0xFFFFFFFF), Color(0xFFE2E8F0))
                    },
                    center = Offset(w * 0.4f, h * 0.32f),
                    radius = w * 0.62f
                )
                drawCircle(brush = sphereBrush)

                // 2. 内部专属主题色微光晕
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor.copy(alpha = if (isDark) 0.38f else 0.28f), Color.Transparent),
                        center = Offset(w * 0.5f, h * 0.5f),
                        radius = w * 0.46f
                    )
                )

                // 3. 顶部微弱弧形高光反射条
                val highlightPath = Path().apply {
                    moveTo(w * 0.26f, h * 0.18f)
                    quadraticTo(w * 0.5f, h * 0.12f, w * 0.74f, h * 0.18f)
                }
                drawPath(
                    path = highlightPath,
                    color = Color.White.copy(alpha = if (isDark) 0.35f else 0.70f),
                    style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                )

                // 4. 外圆圈立体微边框
                drawCircle(
                    color = if (isDark) Color(0x33FFFFFF) else Color(0x1F000000),
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            // 中央图标
            Text(
                text = iconGlyph,
                fontSize = 20.sp
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            style = IosTheme.type.caption.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Normal),
            color = IosTheme.colors.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val BADGE_TEST_HOLD_MILLIS = 3 * 60 * 1000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    username: String?,
    states: Map<ProfileSection, ProfileUiState>,
    onLoad: (ProfileSection, Boolean, Boolean) -> Unit,
    onOpenTopic: (Long, String, Int?) -> Unit,
    onDiagnostics: () -> Unit,
    onSettings: () -> Unit,
    onLogout: () -> Unit = {},
    active: Boolean,
    notificationOnly: Boolean = false,
    showTopBar: Boolean = true,
    markAllReadTrigger: Int = 0,
    onBack: (() -> Unit)? = null,
    onReadNotification: (Long) -> Unit = {},
    notificationFilter: NotificationFilter = NotificationFilter.All,
    onNotificationFilter: (NotificationFilter) -> Unit = {},
    unreadFilters: Set<NotificationFilter> = emptySet(),
    onOpenUserTopics: ((username: String, title: String, isBookmark: Boolean) -> Unit)? = null,
    draftCount: String = "0",
    onOpenDrafts: (() -> Unit)? = null,
    accountState: AccountUiState = AccountUiState(),
    onRefreshAccounts: () -> Unit = {},
    onSwitchAccount: (Long) -> Unit = {},
    onRemoveAccount: (Long) -> Unit = {},
    onAddAccount: () -> Unit = {},
    onOpenConnect: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenFollowing: () -> Unit = {},
    onOpenChat: () -> Unit = {},
    onOpenBlacklist: () -> Unit = {},
    onOpenLdcStore: () -> Unit = {},
    onOpenLdcMail: () -> Unit = {},
    onOpenAppsPlaza: () -> Unit = {},
    onOpenPendingPosts: () -> Unit = {},
    onOpenInviteLinks: () -> Unit = {},
    onOpenDeviceLogin: () -> Unit = {},
    customNotificationTitle: (@Composable () -> Unit)? = null,
    onOpenUser: (username: String, primaryAvatar: String?, staticAvatar: String?) -> Unit = { _, _, _ -> },
    onComposePrivateMessage: (String) -> Unit = {},
    onOpenUserReplies: ((String) -> Unit)? = null,
    onOpenUserActions: ((username: String, title: String, filter: String) -> Unit)? = null,
    scrollToTopRequest: Int = 0,
    onMarkAllNotificationsRead: (() -> Unit)? = null,
    userBadges: List<UserBadgeItem>? = null,
    isUserBadgesLoading: Boolean = false,
    onRefreshUserBadges: (() -> Unit)? = null,
    cdkScore: Int? = null,
    onLoadCdkScore: () -> Unit = {},
    cdkNeedsAuthorization: Boolean = false,
    cdkLoading: Boolean = false,
    onAuthorizeCdk: () -> Unit = {},
    hasAppUpdate: Boolean = false,
    onOpenNotificationEntry: ((ProfileEntry) -> Unit)? = null,
    resolvingNotificationId: String? = null,
    trailing: @Composable () -> Unit = {},
) {
    var selectedBadge by remember { mutableStateOf<UserBadgeItem?>(null) }
    var section by rememberSaveable { mutableStateOf(if (notificationOnly) ProfileSection.Notifications else ProfileSection.Summary) }
    var previousSection by rememberSaveable { mutableStateOf(section) }
    val list = rememberLazyListState()
    val state = states[section] ?: ProfileUiState()
    val summaryState = states[ProfileSection.Summary] ?: ProfileUiState()
    val summaryFields = summaryState.content.fields

    val visibleEntries = state.content.entries
    val nearEnd by remember { derivedStateOf {
        val info = list.layoutInfo
        val total = info.totalItemsCount
        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
        total > 0 && lastVisible >= 0 && lastVisible >= total - 3
    } }
    LaunchedEffect(active, username) {
        if (active && !notificationOnly && !username.isNullOrBlank()) onRefreshUserBadges?.invoke()
    }
    LaunchedEffect(section, active) {
        if (active) {
            onLoad(section, section == ProfileSection.Notifications && !notificationOnly, false)
            if (section != ProfileSection.Summary && !notificationOnly && summaryFields.isEmpty()) {
                onLoad(ProfileSection.Summary, false, false)
            }
            if (!notificationOnly) {
                kotlinx.coroutines.delay(600L)
                onLoadCdkScore()
            }
        }
        if (previousSection != section) {
            previousSection = section
            list.scrollToItem(0)
        }
    }
    LaunchedEffect(active, nearEnd, state, notificationFilter) {
        if (active && nearEnd && state.loaded && !state.loading && state.error == null &&
            state.content.hasMore && visibleEntries.size >= AUTO_LOAD_THRESHOLD) {
            onLoad(section, false, true)
        }
    }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showMarkAllReadConfirmDialog by remember { mutableStateOf(false) }
    LaunchedEffect(markAllReadTrigger) {
        if (markAllReadTrigger > 0) {
            showMarkAllReadConfirmDialog = true
        }
    }
    var showAccountSwitchSheet by remember { mutableStateOf(false) }
    val activeAccount = accountState.accounts.firstOrNull { it.userId == accountState.activeUserId }
        ?: username?.let { name -> accountState.accounts.firstOrNull { it.username.equals(name, ignoreCase = true) } }

    val daysVisited = remember(summaryFields) { findMetric(summaryFields, "访问天数") }
    val timeRead = remember(summaryFields) { findMetric(summaryFields, "阅读时长") }
    val topicsEntered = remember(summaryFields) { findMetric(summaryFields, "浏览话题") }

    val postsRead = remember(summaryFields) { findMetric(summaryFields, "已读帖子") }
    val likesReceived = remember(summaryFields) { findMetric(summaryFields, "收到赞") }
    val likesGiven = remember(summaryFields) { findMetric(summaryFields, "送出赞") }
    val postCount = remember(summaryFields) { findMetric(summaryFields, "回复数量") }
    val topicCount = remember(summaryFields) { findMetric(summaryFields, "创建话题", findMetric(summaryFields, "发表话题")) }
    val context = LocalContext.current
    val bookmarkCount = remember(summaryFields) { findMetric(summaryFields, "我的收藏") }

    IosLargeTitleScaffold(
        title = if (notificationOnly) "通知" else "我的",
        listState = list,
        onBack = if (notificationOnly) null else onBack,
        showLargeTitle = false,
        showNavBar = showTopBar,
        backLabel = if (notificationOnly) "" else "返回",
        scrollToTopRequest = scrollToTopRequest,
        customCollapsedTitle = if (notificationOnly) customNotificationTitle else null,
        trailing = {
            if (!notificationOnly) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    trailing()
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onSettings),
                        contentAlignment = Alignment.Center,
                    ) {
                        ProfileSettingsGearIcon(tint = IosTheme.colors.secondaryLabel)
                        if (hasAppUpdate) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 5.dp, end = 5.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFF3B30)),
                            )
                        }
                    }
                }
            } else {
                if (onMarkAllNotificationsRead != null) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable {
                                showMarkAllReadConfirmDialog = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BroomGlyph(tint = IosTheme.colors.label)
                    }
                }
            }
        },
    ) {
        if (!notificationOnly) {
            // ── 贴吧风格全新现代化个人主页 (顶部身份 + 晋级卡片 + 4列仪表盘 + 5宫格金刚位) ──
            item("tieba-profile-header") {
                val animCandidate = activeAccount?.animatedAvatar ?: AvatarCache.get(username)
                val avatarUrl = avatarUrlOf(
                    activeAccount?.avatarTemplate,
                    animCandidate,
                    size = 120,
                    username = username,
                )
                val staticAvatarUrl = avatarUrlOf(activeAccount?.avatarTemplate, size = 120)
                val level = activeAccount?.trustLevel ?: 0

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val isDark = IosTheme.colors.isDark

                    // 1. 用户身份主卡片 (顶部大圆角，支持点击头像查看资料)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.verticalGradient(
                                    if (isDark) {
                                        listOf(Color(0xFF1E2430), Color(0xFF151922))
                                    } else {
                                        listOf(Color(0xFFF8FAFC), Color(0xFFFFFFFF))
                                    }
                                )
                            )
                            .border(
                                1.dp,
                                if (isDark) Color(0xFF2B3342) else Color(0xFFE2E8F0),
                                RoundedCornerShape(16.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 大头像 (外圈光环)
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .border(
                                        2.dp,
                                        if (isDark) Color(0xFF0284C7) else Color(0xFFBAE6FD),
                                        CircleShape
                                    )
                                    .clickable {
                                        if (!username.isNullOrBlank()) {
                                            val animPath = animCandidate?.takeIf(::isAnimatedAvatarPath)
                                            val primaryToSend = if (animPath != null) avatarUrl else null
                                            onOpenUser(username, primaryToSend, staticAvatarUrl)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                UserAvatar(
                                    avatarUrl = avatarUrl,
                                    fallbackUrl = staticAvatarUrl,
                                    username = username,
                                    modifier = Modifier.fillMaxSize(),
                                    cornerRadius = 29.dp,
                                )
                            }

                            Spacer(Modifier.width(14.dp))

                            // 用户信息
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = username ?: "尚未确认登录",
                                        style = IosTheme.type.headline.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
                                        color = IosTheme.colors.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    ProfileVerifiedBadge()
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    // 社区分胶囊
                                    val cdkAccent = if (isDark) Color(0xFF7DD3FC) else Color(0xFF096DD9)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(
                                                if (isDark) Color(0x332B3950) else Color(0x181890FF)
                                            )
                                            .border(
                                                1.dp,
                                                if (isDark) Color(0x5538BDF8) else Color(0x351890FF),
                                                RoundedCornerShape(50)
                                            )
                                            .clickable(
                                                enabled = !cdkLoading && (cdkScore == null || cdkNeedsAuthorization),
                                                onClick = onAuthorizeCdk,
                                            )
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            when {
                                                cdkLoading -> {
                                                    Text(
                                                        text = if (cdkScore != null) "社区分 $cdkScore" else "社区分",
                                                        style = IosTheme.type.caption.copy(
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = cdkAccent,
                                                        ),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                    IosActivityIndicator(diameter = 10.dp, color = cdkAccent)
                                                }
                                                cdkScore == null -> {
                                                    Text(
                                                        text = "社区分",
                                                        style = IosTheme.type.caption.copy(
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = cdkAccent,
                                                        ),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Default.Refresh,
                                                        contentDescription = "刷新社区分",
                                                        tint = cdkAccent,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                }
                                                cdkNeedsAuthorization -> {
                                                    Text(
                                                        text = "社区分 $cdkScore",
                                                        style = IosTheme.type.caption.copy(
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = cdkAccent,
                                                        ),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Default.Refresh,
                                                        contentDescription = "刷新社区分",
                                                        tint = cdkAccent,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                }
                                                else -> {
                                                    Text(
                                                        text = "社区分 $cdkScore",
                                                        style = IosTheme.type.caption.copy(
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = cdkAccent,
                                                        ),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // 获赞胶囊
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(
                                                if (isDark) Color(0x20334155) else Color(0x1264748B)
                                            )
                                            .border(
                                                1.dp,
                                                if (isDark) Color(0x30475569) else Color(0x20CBD5E1),
                                                RoundedCornerShape(50)
                                            )
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "获赞 $likesReceived",
                                            style = IosTheme.type.caption.copy(
                                                fontSize = 11.sp,
                                                color = IosTheme.colors.secondaryLabel
                                            ),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.width(8.dp))

                            // 切换账号胶囊 (参考图右侧圆角胶囊按钮)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (isDark) Color(0x30334155) else Color(0xFFF1F5F9))
                                    .border(
                                        1.dp,
                                        if (isDark) Color(0x50475569) else Color(0xFFE2E8F0),
                                        RoundedCornerShape(50)
                                    )
                                    .clickable {
                                        onRefreshAccounts()
                                        showAccountSwitchSheet = true
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "切换 ⇄",
                                    style = IosTheme.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.secondaryLabel,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }

                    // 2. 贴吧式「信任等级进阶微横幅」 (立体发光微光盾牌 + 严格联动用户等级设计规范配色)
                    val bannerTheme = when (level) {
                        1 -> ProfileBannerTheme(
                            // Lv.1 活跃成员：科技冰蓝
                            bgColors = if (isDark) listOf(Color(0xFF092032), Color(0xFF133854)) else listOf(Color(0xFFEBF5FF), Color(0xFFD0E8FF)),
                            borderColor = if (isDark) Color(0xFF0369A1) else Color(0xFFBAE6FD),
                            textColor = if (isDark) Color(0xFF7DD3FC) else Color(0xFF0369A1),
                            btnColors = listOf(Color(0xFF0284C7), Color(0xFF0369A1)),
                            shieldPrimary = Color(0xFF38BDF8),
                            shieldAccent = Color(0xFF0284C7)
                        )
                        2 -> ProfileBannerTheme(
                            // Lv.2 进阶成员：温润琥珀流金 (严格杜绝绿色！)
                            bgColors = if (isDark) listOf(Color(0xFF2E1F0A), Color(0xFF463012)) else listOf(Color(0xFFFFF7E6), Color(0xFFFFE8BA)),
                            borderColor = if (isDark) Color(0xFF784F12) else Color(0xFFFFD591),
                            textColor = if (isDark) Color(0xFFFFD166) else Color(0xFF874D00),
                            btnColors = listOf(Color(0xFFF59E0B), Color(0xFFD97706)),
                            shieldPrimary = Color(0xFFFBBF24),
                            shieldAccent = Color(0xFFD97706)
                        )
                        3 -> ProfileBannerTheme(
                            // Lv.3 资深核心：华贵深鎏金皇冠
                            bgColors = if (isDark) listOf(Color(0xFF382305), Color(0xFF523508)) else listOf(Color(0xFFFFF2E8), Color(0xFFFFDBB5)),
                            borderColor = if (isDark) Color(0xFF92400E) else Color(0xFFFFBB96),
                            textColor = if (isDark) Color(0xFFFFC069) else Color(0xFF9A3412),
                            btnColors = listOf(Color(0xFFEA580C), Color(0xFFC2410C)),
                            shieldPrimary = Color(0xFFFCD34D),
                            shieldAccent = Color(0xFFD97706)
                        )
                        4 -> ProfileBannerTheme(
                            // Lv.4 领袖成员：尊贵紫晶
                            bgColors = if (isDark) listOf(Color(0xFF2B1038), Color(0xFF3F1952)) else listOf(Color(0xFFFAF5FF), Color(0xFFE9D5FF)),
                            borderColor = if (isDark) Color(0xFF6B21A8) else Color(0xFFD8B4FE),
                            textColor = if (isDark) Color(0xFFD8B4FE) else Color(0xFF6B21A8),
                            btnColors = listOf(Color(0xFF9333EA), Color(0xFF7E22CE)),
                            shieldPrimary = Color(0xFFD8B4FE),
                            shieldAccent = Color(0xFF9333EA)
                        )
                        else -> ProfileBannerTheme(
                            // Lv.0 探索者：钛金银灰
                            bgColors = if (isDark) listOf(Color(0xFF1E2128), Color(0xFF2B2F38)) else listOf(Color(0xFFF1F3F5), Color(0xFFE2E8F0)),
                            borderColor = if (isDark) Color(0xFF475569) else Color(0xFFCBD5E1),
                            textColor = if (isDark) Color(0xFFCBD5E1) else Color(0xFF475569),
                            btnColors = listOf(Color(0xFF64748B), Color(0xFF475569)),
                            shieldPrimary = Color(0xFFCBD5E1),
                            shieldAccent = Color(0xFF64748B)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.horizontalGradient(bannerTheme.bgColors))
                            .border(
                                1.dp,
                                bannerTheme.borderColor,
                                RoundedCornerShape(16.dp)
                            )
                            .clickable(onClick = onOpenConnect)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // 左侧立体微光盾牌
                                ProfileShieldBadge(
                                    level = level,
                                    primaryColor = bannerTheme.shieldPrimary,
                                    accentColor = bannerTheme.shieldAccent
                                )
                                val levelStatusText = if (level >= 3) "继续保持" else "继续加油"
                                Text(
                                    text = "信任等级 Lv.$level · $levelStatusText",
                                    style = IosTheme.type.caption.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = bannerTheme.textColor,
                                )
                            }
                            // 右侧发光胶囊按钮
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Brush.horizontalGradient(bannerTheme.btnColors))
                                    .border(1.dp, Color(0x60FFFFFF), RoundedCornerShape(50))
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.profile_level_points),
                                    style = IosTheme.type.caption.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    // 3. 4 列核心大数字横排仪表盘
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(IosTheme.colors.card)
                            .border(
                                1.dp,
                                if (isDark) Color(0xFF2C2D30) else Color(0xFFEFF1F4),
                                RoundedCornerShape(16.dp)
                            )
                            .padding(vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceAround,
                        ) {
                            // 我的发帖
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (!username.isNullOrBlank()) onOpenUserTopics?.invoke(username, "创建的话题", false)
                                    }
                            ) {
                                Text(
                                    text = topicCount,
                                    style = IosTheme.type.headline.copy(fontSize = 17.5.sp, fontWeight = FontWeight.Bold),
                                    color = IosTheme.colors.label,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(stringResource(R.string.profile_topics_stat), style = IosTheme.type.caption.copy(fontSize = 11.sp), color = IosTheme.colors.secondaryLabel)
                            }
                            // 我的回帖
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (!username.isNullOrBlank()) onOpenUserReplies?.invoke(username)
                                    }
                            ) {
                                Text(
                                    text = postCount,
                                    style = IosTheme.type.headline.copy(fontSize = 17.5.sp, fontWeight = FontWeight.Bold),
                                    color = IosTheme.colors.label,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(stringResource(R.string.profile_replies_stat), style = IosTheme.type.caption.copy(fontSize = 11.sp), color = IosTheme.colors.secondaryLabel)
                            }
                            // 阅读时长
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1.2f)) {
                                Text(
                                    text = timeRead,
                                    style = IosTheme.type.headline.copy(fontSize = 17.5.sp, fontWeight = FontWeight.Bold),
                                    color = IosTheme.colors.label,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(stringResource(R.string.profile_reading_time), style = IosTheme.type.caption.copy(fontSize = 11.sp), color = IosTheme.colors.secondaryLabel)
                            }
                            // 访问天数
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                                Text(
                                    text = daysVisited,
                                    style = IosTheme.type.headline.copy(fontSize = 17.5.sp, fontWeight = FontWeight.Bold),
                                    color = IosTheme.colors.label,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(stringResource(R.string.profile_days_visited), style = IosTheme.type.caption.copy(fontSize = 11.sp), color = IosTheme.colors.secondaryLabel)
                            }
                        }
                    }

                    // 4. 双行一体联动横滑微光玻璃球金刚区（2×6 矩阵，首屏严格 2×5 完整列，上下同步滑动）
                    val kingKongScrollState = rememberScrollState()
                    androidx.compose.foundation.layout.BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        val colWidth = maxWidth / 5f
                        val columns = listOf(
                            Triple(R.string.profile_bookmarks, "⭐", Color(0xFFFAAD14)) to {
                                if (!username.isNullOrBlank()) onOpenUserTopics?.invoke(username, "我的收藏", true)
                                Unit
                            } to (
                                Triple(R.string.profile_ldc_store, "🛍️", Color(0xFFFA8C16)) to onOpenLdcStore
                            ),
                            Triple(R.string.profile_likes, "👍", Color(0xFFFF5722)) to {
                                if (!username.isNullOrBlank() && onOpenUserActions != null) {
                                    onOpenUserActions(username, "我的点赞", "1")
                                } else {
                                    section = ProfileSection.Summary
                                }
                            } to (
                                Triple(R.string.profile_email, "✉️", Color(0xFF13C2C2)) to onOpenLdcMail
                            ),
                            Triple(R.string.profile_history, "🕒", Color(0xFF1890FF)) to onOpenHistory to (
                                Triple(R.string.profile_apps, "🧩", Color(0xFF722ED1)) to onOpenAppsPlaza
                            ),
                            Triple(R.string.profile_following, "👥", Color(0xFF2F54EB)) to onOpenFollowing to (
                                Triple(R.string.profile_pending, "⏳", Color(0xFFEB2F96)) to onOpenPendingPosts
                            ),
                            Triple(R.string.profile_drafts, "✏️", Color(0xFF52C41A)) to {
                                onOpenDrafts?.invoke()
                                Unit
                            } to (
                                Triple(R.string.profile_invites, "🔗", Color(0xFF2F54EB)) to onOpenInviteLinks
                            ),
                            Triple(R.string.profile_blocklist, "🚫", Color(0xFFF5222D)) to onOpenBlacklist to (
                                Triple(R.string.profile_quick_sign_in, "📲", Color(0xFF13A8A8)) to onOpenDeviceLogin
                            ),
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(kingKongScrollState),
                                verticalAlignment = Alignment.Top,
                            ) {
                                columns.forEach { (topEntry, bottomEntry) ->
                                    val (topMeta, topAction) = topEntry
                                    val (bottomMeta, bottomAction) = bottomEntry
                                    Column(
                                        modifier = Modifier.width(colWidth),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        SphereIconButton(
                                            title = stringResource(topMeta.first),
                                            iconGlyph = topMeta.second,
                                            glowColor = topMeta.third,
                                            onClick = topAction,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        SphereIconButton(
                                            title = stringResource(bottomMeta.first),
                                            iconGlyph = bottomMeta.second,
                                            glowColor = bottomMeta.third,
                                            onClick = bottomAction,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            val scrollFraction = if (kingKongScrollState.maxValue > 0) {
                                (kingKongScrollState.value.toFloat() / kingKongScrollState.maxValue.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            Box(
                                modifier = Modifier
                                    .width(32.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(IosTheme.colors.separator.copy(alpha = 0.25f)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .offset(x = 16.dp * scrollFraction)
                                        .width(16.dp)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(IosTheme.colors.accent.copy(alpha = 0.75f)),
                                )
                            }
                        }
                    }

                    // 6. 徽章展示模块 (玻璃质感大卡片，优先展示已获得，后排未获得，与上方卡片保持统一的 8dp 间距)
                    UserBadgesSectionCard(
                        badges = userBadges,
                        isLoading = isUserBadgesLoading,
                        onRefresh = onRefreshUserBadges,
                        onBadgeClick = { selectedBadge = it },
                    )
                }
            }
        }

        // 通知分类 Tab (全部、回复、点赞、私信)
        if (section == ProfileSection.Notifications) item("notification-filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NotificationFilter.entries.forEach { filter ->
                    val selected = notificationFilter == filter
                    val color = if (selected) IosTheme.colors.accent else IosTheme.colors.secondaryLabel
                    val hasUnread = filter != NotificationFilter.All && (
                        filter in unreadFilters || visibleEntries.any { it.unread && filter.includes(it.notificationType) }
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) IosTheme.colors.accent.copy(alpha = 0.12f) else IosTheme.colors.card)
                            .clickable { onNotificationFilter(filter) }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasUnread) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFF3B30)),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        NotificationTabIcon(filter, color)
                        Text(
                            text = stringResource(filter.labelRes),
                            style = IosTheme.type.subheadline,
                            color = color,
                            modifier = Modifier.padding(start = 5.dp),
                        )
                    }
                }
            }
        }


        if (state.loading && !state.loaded) item("loading") { IosLoadingBox() }
        state.error?.let { message -> item("error") { ErrorNotice(message) { onLoad(section, true, false) } } }

        if (section != ProfileSection.Summary) {
            items(visibleEntries, key = { it.id }) { entry ->
                val notification = section == ProfileSection.Notifications
                IosGroupCard(Modifier.padding(bottom = if (notification) 4.dp else 8.dp)) {
                    IosRow(onClick = {
                        if (section == ProfileSection.Notifications && entry.unread) entry.id.toLongOrNull()?.let(onReadNotification)
                        when {
                            entry.topicId != null -> onOpenTopic(entry.topicId, entry.title, entry.postNumber)
                            section == ProfileSection.Notifications && onOpenNotificationEntry != null -> onOpenNotificationEntry(entry)
                            entry.notificationType == 800 && !(entry.actorUsername ?: entry.actor).isNullOrBlank() ->
                                onOpenUser((entry.actorUsername ?: entry.actor)!!, entry.avatarUrl, null)
                        }
                    }) {
                        if (entry.unread) Text("•", color = IosTheme.colors.accent, modifier = Modifier.padding(end = 6.dp))
                        if (notification) {
                            NotificationAvatarWithBadge(
                                avatarUrl = entry.avatarUrl,
                                actor = entry.actor,
                                notificationType = entry.notificationType,
                                unread = entry.unread,
                                onClick = { (entry.actorUsername ?: entry.actor)?.let { onOpenUser(it, entry.avatarUrl, null) } },
                            )
                            Spacer(Modifier.width(10.dp))
                        } else {
                            entry.avatarUrl?.let { url ->
                                AsyncImage(
                                    url,
                                    entry.actor,
                                    modifier = Modifier.size(32.dp).clip(avatarShape(entry.actor, url, 4.dp))
                                        .clickable(enabled = !entry.actor.isNullOrBlank()) {
                                            (entry.actorUsername ?: entry.actor)?.let { onOpenUser(it, url, null) }
                                        },
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                        }
                        Column(Modifier.weight(1f).padding(vertical = if (notification) 0.dp else 4.dp)) {
                            if (notification) {
                                val typeTag = notificationTypeTag(entry.notificationType)
                                val dateStr = entry.subtitle.substringAfterLast(" · ").takeLast(5)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (!entry.actor.isNullOrBlank()) {
                                            Text(
                                                text = entry.actor,
                                                style = IosTheme.type.footnote,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(notificationTypeTint(entry.notificationType).copy(alpha = 0.13f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = typeTag,
                                                style = IosTheme.type.caption.copy(fontSize = 11.sp),
                                                fontWeight = FontWeight.Medium,
                                                color = notificationTypeTint(entry.notificationType),
                                            )
                                        }
                                    }
                                    if (dateStr.isNotBlank()) {
                                        Text(
                                            text = dateStr,
                                            style = IosTheme.type.caption,
                                            color = IosTheme.colors.secondaryLabel,
                                            modifier = Modifier.padding(start = 6.dp),
                                        )
                                    }
                                }
                            } else {
                                entry.actor?.let { actor ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(actor, style = IosTheme.type.footnote, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                            Text(
                                text = entry.title,
                                style = if (notification) IosTheme.type.subheadline else IosTheme.type.body,
                                maxLines = if (notification) 2 else 3,
                                modifier = Modifier.padding(top = if (notification) 2.dp else 0.dp),
                            )
                            if (!notification && entry.subtitle.isNotBlank()) Text(entry.subtitle, style = IosTheme.type.footnote,
                                color = IosTheme.colors.secondaryLabel, maxLines = 3, modifier = Modifier.padding(top = 6.dp))
                        }
                        if (notification && resolvingNotificationId == entry.id) {
                            Spacer(Modifier.width(8.dp))
                            IosActivityIndicator(diameter = 14.dp)
                        }
                    }
                }
            }
        }

        // 还有更多但不足一屏: 给手动加载入口
        if (state.loaded && !state.loading && state.error == null && state.content.hasMore &&
            visibleEntries.size < AUTO_LOAD_THRESHOLD && state.content.fields.isEmpty()) {
            item("load-more") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    IosTextAction(if (visibleEntries.isEmpty()) "这一页没有更多，继续往前找" else "加载更早的记录") {
                        onLoad(section, false, true)
                    }
                }
            }
        }
        if (state.loaded && visibleEntries.isEmpty() && state.content.fields.isEmpty() &&
            state.error == null && !state.content.hasMore) {
            item("empty") { EmptyNotice() }
        }
        if (state.loading && state.loaded) item("more") { IosLoadingBox() }
    }

    if (showAccountSwitchSheet) {
        AccountSwitchBottomSheet(
            state = accountState,
            onDismiss = { showAccountSwitchSheet = false },
            onSwitch = onSwitchAccount,
            onRemoveAccount = onRemoveAccount,
            onAddAccount = {
                showAccountSwitchSheet = false
                onAddAccount()
            },
        )
    }

    // 退出登录确认对话框（防止误触，对齐评论管理弹框风格）
    if (showLogoutDialog) {
        LogoutConfirmDialog(
            onDismiss = { showLogoutDialog = false },
            onConfirm = {
                showLogoutDialog = false
                onLogout()
            },
        )
    }

    // 标记全部已读确认对话框 (参考图高保真对齐: 居中加粗标题 + 左灰右红双胶囊按键)
    if (showMarkAllReadConfirmDialog) {
        Dialog(
            onDismissRequest = { showMarkAllReadConfirmDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(IosTheme.colors.card)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "确定将所有消息标记为已读吗？",
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.label,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 取消按钮
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (IosTheme.colors.isDark) Color(0xFF2C2C2E) else Color(0xFFF4F5F7))
                                .clickable { showMarkAllReadConfirmDialog = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "取消",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = IosTheme.colors.label,
                            )
                        }
                        // 确定按钮
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFFF3B30))
                                .clickable {
                                    showMarkAllReadConfirmDialog = false
                                    onMarkAllNotificationsRead?.invoke()
                                    Toast.makeText(context, "已全部标记为已读", Toast.LENGTH_SHORT).show()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "确定",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }

    selectedBadge?.let { badge ->
        BadgeDetailDialog(
            badge = badge,
            onDismiss = { selectedBadge = null },
        )
    }
}

/** 消息中心顶栏分段切换器（通知 / 聊天） */
@Composable
fun MessageCenterSegmentedTitle(
    selectedTab: Int,
    notificationUnread: Int,
    chatUnread: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(IosTheme.colors.fieldBackground)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            Triple(0, "通知", notificationUnread > 0),
            Triple(1, "聊天", chatUnread > 0),
        ).forEach { (index, label, hasUnread) ->
            val selected = selectedTab == index
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) IosTheme.colors.card else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = label,
                    style = IosTheme.type.subheadline.copy(
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected) IosTheme.colors.label else IosTheme.colors.secondaryLabel,
                )
                if (hasUnread) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF3B30)),
                    )
                }
            }
        }
    }
}

private fun findMetric(fields: List<Pair<String, String>>, key: String, fallback: String = "0"): String {
    return fields.firstOrNull { it.first == key }?.second?.ifBlank { fallback } ?: fallback
}

@Composable
private fun ProfileSettingsGearIcon(tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val cx = 12f
            val cy = 12f
            val r = 9.2f
            val cornerRatio = 0.22f
            val vertices = Array(6) { i ->
                val rad = (i * 60f) * (kotlin.math.PI / 180.0)
                Offset(
                    x = cx + (r * kotlin.math.cos(rad)).toFloat(),
                    y = cy + (r * kotlin.math.sin(rad)).toFloat(),
                )
            }
            val hexPath = Path().apply {
                for (i in 0 until 6) {
                    val prev = vertices[(i + 5) % 6]
                    val curr = vertices[i]
                    val next = vertices[(i + 1) % 6]
                    val pStart = Offset(
                        x = curr.x + (prev.x - curr.x) * cornerRatio,
                        y = curr.y + (prev.y - curr.y) * cornerRatio,
                    )
                    val pEnd = Offset(
                        x = curr.x + (next.x - curr.x) * cornerRatio,
                        y = curr.y + (next.y - curr.y) * cornerRatio,
                    )
                    if (i == 0) moveTo(pStart.x, pStart.y) else lineTo(pStart.x, pStart.y)
                    quadraticTo(curr.x, curr.y, pEnd.x, pEnd.y)
                }
                close()
            }
            val stroke = Stroke(
                width = 1.7f,
                cap = StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            )
            drawPath(hexPath, color = tint, style = stroke)
            drawCircle(color = tint, radius = 3.0f, center = Offset(cx, cy), style = stroke)
        }
    }
}

@Composable
internal fun BroomGlyph(tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.7f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            // 扫把长手柄 (从右上斜伸向中间)
            drawLine(tint, Offset(19f, 4f), Offset(12f, 11f), strokeWidth = 2.0f, cap = StrokeCap.Round)
            // 扫把束带箍
            drawLine(tint, Offset(10.5f, 10f), Offset(14f, 13.5f), strokeWidth = 2.4f, cap = StrokeCap.Round)
            // 扫把扇形刷头
            val broom = Path().apply {
                moveTo(11.5f, 11.5f)
                lineTo(5f, 17f)
                quadraticBezierTo(7.5f, 20.5f, 12f, 19.5f)
                lineTo(13.5f, 13.5f)
                close()
            }
            drawPath(broom, color = tint, style = stroke)
            // 刷毛纹理
            drawLine(tint, Offset(10.5f, 13.5f), Offset(8f, 18.5f), strokeWidth = 1.2f, cap = StrokeCap.Round)
            // 打扫微光/清洁星芒
            drawCircle(tint, 1.2f, Offset(4f, 10.5f))
            drawCircle(tint, 0.9f, Offset(7f, 7.5f))
        }
    }
}

enum class ProfileNavIconType {
    Summary, History, Following, Chat
}

@Composable
private fun ProfileNavCard(
    title: String,
    icon: ProfileNavIconType,
    selected: Boolean,
    bgColor: Color = IosTheme.colors.card,
    tintColor: Color = IosTheme.colors.accent,
    modifier: Modifier = Modifier,
    hasBadge: Boolean = false,
    onClick: () -> Unit,
) {
    val isDark = IosTheme.colors.isDark
    val cardBg = if (isDark) tintColor.copy(alpha = 0.16f) else bgColor
    val borderColor = if (isDark) tintColor.copy(alpha = 0.38f) else tintColor.copy(alpha = 0.25f)
    val contentColor = tintColor

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(0.5.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(24.dp)) {
                    scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                        when (icon) {
                            ProfileNavIconType.Summary -> {
                                val doc = Path().apply {
                                    moveTo(5f, 3f)
                                    lineTo(15f, 3f)
                                    lineTo(19f, 7f)
                                    lineTo(19f, 21f)
                                    lineTo(5f, 21f)
                                    close()
                                }
                                drawPath(doc, contentColor, style = Stroke(1.8f))
                                drawLine(contentColor, Offset(8f, 10f), Offset(16f, 10f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                                drawLine(contentColor, Offset(8f, 14f), Offset(16f, 14f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                                drawLine(contentColor, Offset(8f, 18f), Offset(13f, 18f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                            }
                            ProfileNavIconType.History -> {
                                val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                drawArc(
                                    color = contentColor,
                                    startAngle = 40f,
                                    sweepAngle = 280f,
                                    useCenter = false,
                                    topLeft = Offset(4f, 4f),
                                    size = Size(16f, 16f),
                                    style = stroke,
                                )
                                val arrow = Path().apply {
                                    moveTo(9.5f, 2.5f)
                                    lineTo(4f, 4.5f)
                                    lineTo(5.5f, 10f)
                                }
                                drawPath(arrow, contentColor, style = stroke)
                                drawLine(contentColor, Offset(12f, 12f), Offset(12f, 7.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                                drawLine(contentColor, Offset(12f, 12f), Offset(15.5f, 12f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                            }
                            ProfileNavIconType.Following -> {
                                val star = Path().apply {
                                    moveTo(12f, 3.5f)
                                    lineTo(14.6f, 8.8f)
                                    lineTo(20.5f, 9.6f)
                                    lineTo(16.2f, 13.8f)
                                    lineTo(17.2f, 19.6f)
                                    lineTo(12f, 16.9f)
                                    lineTo(6.8f, 19.6f)
                                    lineTo(7.8f, 13.8f)
                                    lineTo(3.5f, 9.6f)
                                    lineTo(9.4f, 8.8f)
                                    close()
                                }
                                drawPath(star, contentColor, style = Stroke(1.8f, join = StrokeJoin.Round))
                            }
                            ProfileNavIconType.Chat -> {
                                val chat = Path().apply {
                                    moveTo(4.5f, 6f)
                                    cubicTo(4.5f, 4.5f, 5.5f, 4f, 7f, 4f)
                                    lineTo(17f, 4f)
                                    cubicTo(18.5f, 4f, 19.5f, 4.5f, 19.5f, 6f)
                                    lineTo(19.5f, 14f)
                                    cubicTo(19.5f, 15.5f, 18.5f, 16f, 17f, 16f)
                                    lineTo(9.5f, 16f)
                                    lineTo(5.5f, 19.5f)
                                    lineTo(5.5f, 16f)
                                    lineTo(4.5f, 16f)
                                    close()
                                }
                                drawPath(chat, contentColor, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                drawCircle(contentColor, 1.1f, Offset(8.5f, 10f))
                                drawCircle(contentColor, 1.1f, Offset(12f, 10f))
                                drawCircle(contentColor, 1.1f, Offset(15.5f, 10f))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = IosTheme.type.caption.copy(fontSize = 13.sp),
                color = IosTheme.colors.label,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        if (hasBadge) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF3B30))
                    .align(Alignment.TopEnd)
                    .offset(x = (-5).dp, y = (5).dp)
            )
        }
    }
}

enum class MetricCardIconType {
    Book, Heart, Thumb, Rocket, Reply, Bookmark, Draft
}

@Composable
private fun ProfileMetricCard(
    label: String,
    value: String,
    iconType: MetricCardIconType,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(IosTheme.colors.card)
            .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(32.dp)) {
            scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                when (iconType) {
                    MetricCardIconType.Book -> {
                        val leftPage = Path().apply {
                            moveTo(12f, 6f)
                            cubicTo(9f, 4.5f, 4f, 4.5f, 3f, 5f)
                            lineTo(3f, 18f)
                            cubicTo(4f, 17.5f, 9f, 17.5f, 12f, 19f)
                            close()
                        }
                        val rightPage = Path().apply {
                            moveTo(12f, 6f)
                            cubicTo(15f, 4.5f, 20f, 4.5f, 21f, 5f)
                            lineTo(21f, 18f)
                            cubicTo(20f, 17.5f, 15f, 17.5f, 12f, 19f)
                            close()
                        }
                        drawPath(leftPage, Color(0xFF67C23A))
                        drawPath(rightPage, Color(0xFF409EFF))
                        drawLine(Color.White, Offset(12f, 5.5f), Offset(12f, 19f), strokeWidth = 1.2f)
                    }
                    MetricCardIconType.Heart -> {
                        val heart = Path().apply {
                            moveTo(12f, 21f); cubicTo(10f, 19f, 2.5f, 13f, 2.5f, 8f)
                            cubicTo(2.5f, 2.5f, 9.5f, 1.5f, 12f, 6.2f)
                            cubicTo(14.5f, 1.5f, 21.5f, 2.5f, 21.5f, 8f)
                            cubicTo(21.5f, 13f, 14f, 19f, 12f, 21f); close()
                        }
                        drawPath(heart, Color(0xFFFF4D6A))
                    }
                    MetricCardIconType.Thumb -> {
                        val thumb = Path().apply {
                            moveTo(8f, 19f); lineTo(4f, 19f); lineTo(4f, 9f); lineTo(8f, 9f); close()
                            moveTo(9f, 9f); lineTo(13f, 2f); cubicTo(14.5f, 2f, 15.5f, 3.5f, 15f, 5f)
                            lineTo(14f, 9f); lineTo(20f, 9f); cubicTo(21.5f, 9f, 22f, 10.5f, 21.5f, 12f)
                            lineTo(19.5f, 17.5f); cubicTo(19f, 18.5f, 18f, 19f, 17f, 19f); lineTo(9f, 19f); close()
                        }
                        drawPath(thumb, Color(0xFFFA8C16))
                    }
                    MetricCardIconType.Rocket -> {
                        val rocket = Path().apply {
                            moveTo(20f, 4f)
                            cubicTo(15f, 4f, 10.5f, 7.5f, 8.5f, 12f)
                            lineTo(5f, 13f); lineTo(7.5f, 15.5f)
                            lineTo(8.5f, 15.5f); lineTo(11f, 19f)
                            lineTo(12f, 15.5f)
                            cubicTo(16.5f, 13.5f, 20f, 9f, 20f, 4f)
                            close()
                        }
                        drawPath(rocket, Color(0xFF8560F4))
                        drawCircle(Color.White, radius = 2f, center = Offset(14.5f, 9.5f))
                    }
                    MetricCardIconType.Reply -> {
                        val bubble = Path().apply {
                            moveTo(4f, 12f)
                            cubicTo(4f, 6.5f, 7.5f, 3f, 12f, 3f)
                            cubicTo(16.5f, 3f, 20f, 6.5f, 20f, 12f)
                            cubicTo(20f, 17.5f, 16.5f, 21f, 12f, 21f)
                            cubicTo(10f, 21f, 8.5f, 20.5f, 7f, 19.5f)
                            lineTo(4f, 20.5f)
                            lineTo(4.8f, 17.5f)
                            cubicTo(4.3f, 16f, 4f, 14f, 4f, 12f)
                            close()
                        }
                        drawPath(bubble, Color(0xFF1890FF))
                        drawCircle(Color.White, 1.2f, Offset(9f, 12f))
                        drawCircle(Color.White, 1.2f, Offset(12f, 12f))
                        drawCircle(Color.White, 1.2f, Offset(15f, 12f))
                    }
                    MetricCardIconType.Bookmark -> {
                        val bookmark = Path().apply {
                            moveTo(6f, 3.5f)
                            lineTo(18f, 3.5f)
                            cubicTo(18.5f, 3.5f, 19f, 4f, 19f, 4.5f)
                            lineTo(19f, 20.5f)
                            lineTo(12f, 16f)
                            lineTo(5f, 20.5f)
                            lineTo(5f, 4.5f)
                            cubicTo(5f, 4f, 5.5f, 3.5f, 6f, 3.5f)
                            close()
                        }
                        drawPath(bookmark, Color(0xFFFFB800))
                    }
                    MetricCardIconType.Draft -> {
                        val doc = Path().apply {
                            moveTo(5f, 3f)
                            lineTo(14.5f, 3f)
                            lineTo(19f, 7.5f)
                            lineTo(19f, 20.5f)
                            lineTo(5f, 20.5f)
                            close()
                        }
                        drawPath(doc, Color(0xFFFA8C16))
                        drawLine(Color.White, Offset(8f, 10f), Offset(16f, 10f), strokeWidth = 1.6f, cap = StrokeCap.Round)
                        drawLine(Color.White, Offset(8f, 14f), Offset(15f, 14f), strokeWidth = 1.6f, cap = StrokeCap.Round)
                        drawLine(Color.White, Offset(8f, 17.5f), Offset(12.5f, 17.5f), strokeWidth = 1.6f, cap = StrokeCap.Round)
                    }
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                text = label,
                style = IosTheme.type.caption.copy(fontSize = 12.sp),
                color = IosTheme.colors.secondaryLabel,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = androidx.compose.ui.text.TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = IosTheme.colors.label,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun notificationTypeTint(type: Int): Color = when (type) {
    5, 19 -> Color(0xFFFF3B30)
    25 -> Color(0xFFFF9500)
    14 -> Color(0xFF30B85B)
    12 -> Color(0xFFAF52DE)
    43 -> Color(0xFF5856D6)
    800, 801, 802 -> Color(0xFF0084FF)
    else -> IosTheme.colors.accent
}

private fun notificationTypeTag(type: Int): String = when (type) {
    1, 15 -> "提及"
    2 -> "回复"
    3 -> "引用"
    4 -> "编辑"
    5, 19 -> "赞了你"
    6, 7, 16 -> "私信"
    8 -> "接受邀请"
    9, 17 -> "新帖"
    10 -> "移动"
    11, 38 -> "链接"
    12 -> "徽章"
    13 -> "话题邀请"
    14 -> "解决方案"
    25 -> "表情回应"
    27 -> "活动提醒"
    28 -> "活动邀请"
    29, 32 -> "聊天提及"
    30 -> "聊天消息"
    31 -> "聊天邀请"
    33 -> "聊天引用"
    34 -> "指派"
    43 -> "简评"
    800 -> "关注动态"
    801 -> "关注发帖"
    802 -> "关注回复"
    else -> "通知"
}

/**
 * 参照 Discourse Web 通知列表样式：在圆形头像右上角叠加带白/底色描边的类型角标图标，
 * 一眼区分回复(弯箭头)、点赞(爱心)、表情回应(笑脸点赞)、采纳解答(勾选框)、徽章(星章)、简评(小火箭)、私信(信封)、关注动态(蓝底小人加号/铃铛)。
 */
@Composable
private fun NotificationAvatarWithBadge(
    avatarUrl: String?,
    actor: String?,
    notificationType: Int,
    unread: Boolean,
    onClick: () -> Unit = {},
) {
    val cardColor = IosTheme.colors.card
    val isFollowType = notificationType in setOf(800, 801, 802)
    val badgeBgColor = if (isFollowType) Color(0xFF0084FF) else cardColor
    val badgeIconColor = when {
        isFollowType -> Color.White
        unread -> IosTheme.colors.accent
        IosTheme.colors.isDark -> Color(0xFFD1D1D6)
        else -> Color(0xFF3A3A3C)
    }
    Box(Modifier.size(38.dp).clickable(enabled = !actor.isNullOrBlank(), onClick = onClick)) {
        if (avatarUrl != null) {
            AsyncImage(
                model = avatarUrl,
                contentDescription = actor,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size(34.dp)
                    .clip(avatarShape(actor, avatarUrl, 4.dp)),
            )
        } else {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .size(34.dp)
                    .clip(avatarShape(actor, null, 4.dp))
                    .background(IosTheme.colors.fieldBackground),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actor?.firstOrNull()?.uppercase() ?: "★",
                    style = IosTheme.type.footnote,
                    fontWeight = FontWeight.Bold,
                    color = IosTheme.colors.secondaryLabel,
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(18.dp)
                .clip(CircleShape)
                .background(badgeBgColor)
                .then(
                    if (isFollowType) {
                        Modifier.border(1.5.dp, cardColor, CircleShape)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(13.dp)) {
                scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                    val shape = Path()
                    when (notificationType) {
                        // 关注动态：800 关注人/成为粉丝（蓝底白图 👤+ 小人加号）
                        800 -> {
                            drawCircle(Color.White, radius = 3.6f, center = Offset(8f, 7.5f))
                            val body = Path().apply {
                                moveTo(3f, 18f)
                                cubicTo(3f, 13.5f, 5.5f, 13f, 8f, 13f)
                                cubicTo(10.5f, 13f, 13f, 13.5f, 13f, 18f)
                                close()
                            }
                            drawPath(body, Color.White)
                            drawLine(Color.White, start = Offset(15f, 10f), end = Offset(21f, 10f), strokeWidth = 2.4f, cap = StrokeCap.Round)
                            drawLine(Color.White, start = Offset(18f, 7f), end = Offset(18f, 13f), strokeWidth = 2.4f, cap = StrokeCap.Round)
                        }
                        // 关注动态：801 关注人发帖、802 关注人回复（蓝底白图 👤🔔 小人铃铛）
                        801, 802 -> {
                            drawCircle(Color.White, radius = 3.4f, center = Offset(7.5f, 7.5f))
                            val body = Path().apply {
                                moveTo(2.5f, 18f)
                                cubicTo(2.5f, 13.5f, 5f, 13f, 7.5f, 13f)
                                cubicTo(10f, 13f, 12.5f, 13.5f, 12.5f, 18f)
                                close()
                            }
                            drawPath(body, Color.White)
                            val bell = Path().apply {
                                moveTo(15f, 14f)
                                lineTo(16f, 11f)
                                cubicTo(16f, 8.5f, 20f, 8.5f, 20f, 11f)
                                lineTo(21f, 14f)
                                close()
                            }
                            drawPath(bell, Color.White)
                            drawCircle(Color.White, radius = 1.3f, center = Offset(18f, 15.5f))
                        }
                        // 回复 / 提及 / 引用 / 聊天引用：左弯箭头 (↩)
                        1, 2, 3, 9, 15, 33 -> {
                            shape.moveTo(10f, 5f); shape.lineTo(3f, 11f); shape.lineTo(10f, 17f)
                            shape.lineTo(10f, 13f); shape.cubicTo(17f, 12f, 19f, 15f, 21f, 20f)
                            shape.cubicTo(21f, 10f, 17f, 8f, 10f, 9f); shape.close()
                            drawPath(shape, badgeIconColor)
                        }
                        // 点赞 / 合并点赞：实心爱心 (❤)
                        5, 19 -> {
                            shape.moveTo(12f, 21f); shape.cubicTo(10f, 19f, 2.5f, 13f, 2.5f, 8f)
                            shape.cubicTo(2.5f, 2.5f, 9.5f, 1.5f, 12f, 6.2f)
                            shape.cubicTo(14.5f, 1.5f, 21.5f, 2.5f, 21.5f, 8f)
                            shape.cubicTo(21.5f, 13f, 14f, 19f, 12f, 21f); shape.close()
                            drawPath(shape, badgeIconColor)
                        }
                        // 表情回应：圆脸 + 微笑弧线 + 右侧小拇指
                        25 -> {
                            drawCircle(badgeIconColor, radius = 7.5f, center = Offset(9.5f, 12f), style = Stroke(2.2f))
                            drawCircle(badgeIconColor, radius = 1.2f, center = Offset(7f, 10.2f))
                            drawCircle(badgeIconColor, radius = 1.2f, center = Offset(12f, 10.2f))
                            drawArc(
                                color = badgeIconColor,
                                startAngle = 25f,
                                sweepAngle = 130f,
                                useCenter = false,
                                topLeft = Offset(6.5f, 11f),
                                size = androidx.compose.ui.geometry.Size(6f, 4.5f),
                                style = Stroke(2f),
                            )
                            shape.moveTo(18f, 11f); shape.lineTo(19.5f, 7f); shape.lineTo(21.5f, 7.8f)
                            shape.lineTo(20.5f, 11f); shape.lineTo(23f, 11f); shape.lineTo(22.2f, 16.5f)
                            shape.lineTo(18f, 16.5f); shape.close()
                            drawPath(shape, badgeIconColor)
                        }
                        // 采纳解决方案：圆角方框 + 对勾 (☑)
                        14 -> {
                            if (unread) {
                                drawRoundRect(
                                    color = badgeIconColor,
                                    topLeft = Offset(3f, 3f),
                                    size = androidx.compose.ui.geometry.Size(18f, 18f),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
                                    style = Stroke(2.4f),
                                )
                                shape.moveTo(7.5f, 12.2f); shape.lineTo(10.6f, 15.3f); shape.lineTo(16.8f, 9f)
                                drawPath(shape, badgeIconColor, style = Stroke(2.4f))
                            } else {
                                drawRoundRect(
                                    color = badgeIconColor,
                                    topLeft = Offset(3f, 3f),
                                    size = androidx.compose.ui.geometry.Size(18f, 18f),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
                                )
                                shape.moveTo(7.5f, 12.2f); shape.lineTo(10.6f, 15.3f); shape.lineTo(16.8f, 9f)
                                drawPath(shape, cardColor, style = Stroke(2.4f))
                            }
                        }
                        // 获赠徽章：多角星章 (☀)
                        12 -> {
                            val points = 12
                            val outerR = 9.5f
                            val innerR = 7.2f
                            for (i in 0 until points * 2) {
                                val r = if (i % 2 == 0) outerR else innerR
                                val angle = i * Math.PI / points
                                val x = 12f + (r * kotlin.math.cos(angle)).toFloat()
                                val y = 12f + (r * kotlin.math.sin(angle)).toFloat()
                                if (i == 0) shape.moveTo(x, y) else shape.lineTo(x, y)
                            }
                            shape.close()
                            drawPath(shape, badgeIconColor)
                        }
                        // 简评 (Boost)：小火箭 (🚀)
                        43 -> {
                            shape.moveTo(20f, 4f)
                            shape.cubicTo(15f, 4f, 10.5f, 7.5f, 8.5f, 12f)
                            shape.lineTo(5f, 13f); shape.lineTo(7.5f, 15.5f)
                            shape.lineTo(8.5f, 15.5f); shape.lineTo(11f, 19f)
                            shape.lineTo(12f, 15.5f)
                            shape.cubicTo(16.5f, 13.5f, 20f, 9f, 20f, 4f)
                            shape.close()
                            drawPath(shape, badgeIconColor)
                            drawCircle(cardColor, radius = 1.6f, center = Offset(14.5f, 9.5f))
                        }
                        // 私信：信封 (✉)
                        6, 7, 16 -> {
                            shape.moveTo(3f, 6f); shape.lineTo(21f, 6f); shape.lineTo(21f, 18f)
                            shape.lineTo(3f, 18f); shape.close()
                            shape.moveTo(3f, 7f); shape.lineTo(12f, 13.5f); shape.lineTo(21f, 7f)
                            drawPath(shape, badgeIconColor, style = Stroke(2.2f))
                        }
                        // 其他通知：小铃铛
                        else -> {
                            shape.moveTo(5f, 17f); shape.lineTo(7f, 14f); shape.lineTo(7f, 9f)
                            shape.cubicTo(7f, 2.5f, 17f, 2.5f, 17f, 9f)
                            shape.lineTo(17f, 14f); shape.lineTo(19f, 17f); shape.close()
                            drawPath(shape, badgeIconColor)
                            drawCircle(badgeIconColor, 1.8f, Offset(12f, 20f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationTabIcon(filter: NotificationFilter, color: Color) {
    Canvas(Modifier.size(17.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val shape = Path()
            when (filter) {
                NotificationFilter.All -> {
                    shape.moveTo(5f, 17f); shape.lineTo(7f, 14f); shape.lineTo(7f, 9f)
                    shape.cubicTo(7f, 2f, 17f, 2f, 17f, 9f)
                    shape.lineTo(17f, 14f); shape.lineTo(19f, 17f); shape.close()
                    drawPath(shape, color, style = Stroke(1.7f))
                    drawCircle(color, 1.5f, Offset(12f, 20f))
                }
                NotificationFilter.Replies -> {
                    shape.moveTo(10f, 5f); shape.lineTo(3f, 11f); shape.lineTo(10f, 17f)
                    shape.lineTo(10f, 13f); shape.cubicTo(17f, 12f, 19f, 15f, 21f, 20f)
                    shape.cubicTo(21f, 10f, 17f, 8f, 10f, 9f); shape.close()
                    drawPath(shape, color)
                }
                NotificationFilter.Messages -> {
                    shape.moveTo(3f, 5f); shape.lineTo(21f, 5f); shape.lineTo(21f, 19f)
                    shape.lineTo(3f, 19f); shape.close()
                    shape.moveTo(3f, 6f); shape.lineTo(12f, 13f); shape.lineTo(21f, 6f)
                    drawPath(shape, color, style = Stroke(1.7f))
                }
                NotificationFilter.Likes -> {
                    shape.moveTo(12f, 21f); shape.cubicTo(10f, 19f, 3f, 13f, 3f, 8f)
                    shape.cubicTo(3f, 2f, 10f, 1f, 12f, 6f); shape.cubicTo(14f, 1f, 21f, 2f, 21f, 8f)
                    shape.cubicTo(21f, 13f, 14f, 19f, 12f, 21f); shape.close(); drawPath(shape, color)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    treeView: Boolean,
    onTreeView: (Boolean) -> Unit,
    onBack: () -> Unit,
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    page: SettingsPage? = null,
    onOpenPage: (SettingsPage) -> Unit = {},
    floatingBallEnabled: Boolean = true,
    onFloatingBallEnabled: (Boolean) -> Unit = {},
    floatingBallIdleAlpha: Float = UNIFIED_FLOATING_PILL_IDLE_ALPHA,
    onFloatingBallIdleAlphaChange: (Float) -> Unit = {},
    floatingBallActions: List<FloatingAction> = FloatingAction.DEFAULT_ACTIONS,
    onFloatingBallActions: (List<FloatingAction>) -> Unit = {},
    launcherShortcutActions: List<LauncherShortcutAction> = LauncherShortcutAction.DEFAULT_ACTIONS,
    onLauncherShortcutActions: (List<LauncherShortcutAction>) -> Unit = {},
    updateState: UpdateUiState = UpdateUiState(),
    onCheckUpdate: () -> Unit = {},
    syncReadProgress: Boolean = true,
    onSyncReadProgress: (Boolean) -> Unit = {},
    showUnreadDot: Boolean = true,
    onShowUnreadDot: (Boolean) -> Unit = {},
    unreadDotPosition: UnreadDotPosition = UnreadDotPosition.Avatar,
    onUnreadDotPosition: (UnreadDotPosition) -> Unit = {},
    showTopicUnreadDot: Boolean = true,
    onShowTopicUnreadDot: (Boolean) -> Unit = {},
    topicUnreadDotPosition: TopicUnreadDotPosition = TopicUnreadDotPosition.Avatar,
    onTopicUnreadDotPosition: (TopicUnreadDotPosition) -> Unit = {},
    onDiagnostics: () -> Unit = {},
    readingStatus: String? = null,
    canRetryReading: Boolean = false,
    onRetryReading: () -> Unit = {},
    onLogout: () -> Unit = {},
    autoRefreshIncoming: Boolean = true,
    onAutoRefreshIncoming: (Boolean) -> Unit = {},
    autoRefreshInterval: AutoRefreshInterval = AutoRefreshInterval.SEC_20,
    onAutoRefreshInterval: (AutoRefreshInterval) -> Unit = {},
    autoReadClipboard: Boolean = true,
    onAutoReadClipboard: (Boolean) -> Unit = {},
    backgroundNotification: Boolean = false,
    onBackgroundNotification: (Boolean) -> Unit = {},
    notificationPollInterval: NotificationPollInterval = NotificationPollInterval.OFF,
    onNotificationPollInterval: (NotificationPollInterval) -> Unit = {},
    customRealtimeSeconds: Int = 15,
    onCustomRealtimeSeconds: (Int) -> Unit = {},
    notificationScope: NotificationScope = NotificationScope.INTERACTION_ONLY,
    onNotificationScope: (NotificationScope) -> Unit = {},
    keepAliveService: Boolean = false,
    onKeepAliveService: (Boolean) -> Unit = {},
    onTestNotification: () -> Unit = {},
    // ── DoH 安全直连参数 ────────────────────────────────────────────────────────
    dohEnabled: Boolean = false,
    onDohEnabled: (Boolean) -> Unit = {},
    dohServers: List<DohServer> = DohPresets.ALL,
    selectedDohServerUrl: String = DohPresets.DEFAULT.url,
    onDohServerSelected: (DohServer) -> Unit = {},
    dohAutoFailover: Boolean = true,
    onDohAutoFailover: (Boolean) -> Unit = {},
    dohAutoOptimize: Boolean = true,
    onDohAutoOptimize: (Boolean) -> Unit = {},
    dohForceOverProxy: Boolean = false,
    onDohForceOverProxy: (Boolean) -> Unit = {},
    dohLatencies: Map<String, Long?> = emptyMap(),
    dohSummaries: Map<String, String> = emptyMap(),
    isTestingAllDoh: Boolean = false,
    onTestDohServer: (DohServer) -> Unit = {},
    onTestAllDohServers: () -> Unit = {},
    smartRouteMode: org.linuxdo.android.net.NetworkRouteMode = org.linuxdo.android.net.NetworkRouteMode.DIRECT,
    smartDirectLatency: Long? = null,
    smartDohLatency: Long? = null,
    smartRouteSummary: String = "",
    edgeIpState: org.linuxdo.android.net.DohFailoverCoordinator.EdgeIpConsistencyState =
        org.linuxdo.android.net.DohFailoverCoordinator.EdgeIpConsistencyState(),
    isSmartEvaluating: Boolean = false,
    onEvaluateSmartRoute: () -> Unit = {},
    onAddCustomDohServer: (url: String, name: String) -> Unit = { _, _ -> },
    onUpdateDohServer: (oldServer: DohServer, url: String, name: String) -> Unit = { _, _, _ -> },
    onDeleteDohServer: (DohServer) -> Unit = {},
    onResetDohServers: () -> Unit = {},
    feedGraphicMode: Boolean = true,
    onFeedGraphicMode: (Boolean) -> Unit = {},
    feedDisplayMode: String = "no_excerpt",
    onFeedDisplayMode: (String) -> Unit = {},
    listCoverGuardMode: String = "smart",
    onListCoverGuardMode: (String) -> Unit = {},
    skinPreset: org.linuxdo.android.ui.design.SkinPreset = org.linuxdo.android.ui.design.SkinPreset.CLASSIC,
    onSkinPreset: (org.linuxdo.android.ui.design.SkinPreset) -> Unit = {},
    isSelfHealing: Boolean = false,
    onSelfHealNetwork: () -> Unit = {},
    fontScale: Float = AppFontScale.DEFAULT,
    onFontScale: (Float) -> Unit = {},
    showTopicScrollbar: Boolean = true,
    onShowTopicScrollbar: (Boolean) -> Unit = {},
    splitLayoutEnabled: Boolean = true,
    onSplitLayoutEnabled: (Boolean) -> Unit = {},
    glassEffectEnabled: Boolean = true,
    onGlassEffectEnabled: (Boolean) -> Unit = {},
    seeSignatures: Boolean = false,
    signatureSyncBusy: Boolean = false,
    signatureSyncNotice: String? = null,
    onSyncSeeSignatures: () -> Unit = {},
    onOpenWebSignaturePreferences: () -> Unit = {},
    exportDiagnosticsBundle: (suspend () -> java.io.File)? = null,
) {
    val context = LocalContext.current
    var showDiagnosticsExportDialog by remember { mutableStateOf(false) }
    // DoH 节点对话框由按段拆开的 LazyColumn item 共同触发，状态提到页面级。
    var showAddServerDialog by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<DohServer?>(null) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var showSyncConfirmDialog by remember { mutableStateOf(false) }
    var showLogoutConfirmDialog by remember { mutableStateOf(false) }
    var showAutoRefreshIntervalDialog by remember { mutableStateOf(false) }
    var showNotificationScopeDialog by remember { mutableStateOf(false) }
    var showTestPushLabDialog by remember { mutableStateOf(false) }
    var showSignatureSyncDialog by remember { mutableStateOf(false) }
    var showFloorNavigationDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }

    val prefs = remember { context.getSharedPreferences("display_preferences", Context.MODE_PRIVATE) }
    var devOptionsUnlocked by remember {
        mutableStateOf(if (prefs.contains("dev_options_enabled")) prefs.getBoolean("dev_options_enabled", false) else BuildConfig.DEBUG)
    }
    var devClickCount by remember { mutableIntStateOf(0) }
    var lastDevClickTime by remember { mutableStateOf(0L) }

    var isBatteryOptimizedIgnored by remember {
        mutableStateOf(NotificationHelper.isIgnoringBatteryOptimizations(context))
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                isBatteryOptimizedIgnored = NotificationHelper.isIgnoringBatteryOptimizations(context)
                devOptionsUnlocked = if (prefs.contains("dev_options_enabled")) {
                    prefs.getBoolean("dev_options_enabled", false)
                } else {
                    BuildConfig.DEBUG
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Android 13+ 的 POST_NOTIFICATIONS 是运行时权限，默认拒绝。
    // 没授权时 NotificationManager.notify() 会被系统静默丢弃 —— 用户只会觉得"推送不工作"，
    // 不会收到任何提示，所以必须在用户开启通知相关开关的那一刻顺手要权限。
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 拒绝也不阻断设置本身，用户仍可在系统设置里补开 */ }

    fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            NotificationHelper.openNotificationSettings(context)
        }
    }

    // 动态计算本地缓存大小
    fun calcCacheSize(): String {
        return runCatching {
            var totalBytes = 0L
            listOfNotNull(context.cacheDir, context.codeCacheDir, context.externalCacheDir).forEach { dir ->
                if (dir.exists()) {
                    dir.walkTopDown().filter { it.isFile }.forEach { file ->
                        totalBytes += file.length()
                    }
                }
            }
            val mb = totalBytes / (1024.0 * 1024.0)
            if (mb < 0.1) "0.0 MB" else String.format(Locale.US, "%.1f MB", mb)
        }.getOrDefault("0.0 MB")
    }

    // 递归遍历图片/视频缓存可达数百 MB 小文件，必须在 IO 线程算；
    // 以前在「缓存与自愈」卡片组合时同步计算，首次下滑挂载该 item 会卡住主线程、吞掉手势。
    var cacheSizeText by remember { mutableStateOf("计算中…") }
    var wasSelfHealing by remember { mutableStateOf(isSelfHealing) }
    LaunchedEffect(page, isSelfHealing) {
        val healFinished = wasSelfHealing && !isSelfHealing
        wasSelfHealing = isSelfHealing
        if (page != SettingsPage.Network) return@LaunchedEffect
        if (cacheSizeText != "计算中…" && !healFinished) return@LaunchedEffect
        cacheSizeText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { calcCacheSize() }
    }

    val handleSyncToggle: (Boolean) -> Unit = { targetState ->
        if (targetState) {
            showSyncConfirmDialog = true
        } else {
            onSyncReadProgress(false)
        }
    }

    val settingsListState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current

    // ── 悬浮球设置专用状态与拖拽重排逻辑 (参照 CategoryListScreen 分类拖拽方式) ──
    val maxFloatingActions = FloatingAction.MAX_ACTIONS
    val enabledFloatingActions = remember { mutableStateListOf<FloatingAction>() }
    var draggedFloatingAction by remember { mutableStateOf<FloatingAction?>(null) }
    var floatingBallDragOrigin by remember { mutableFloatStateOf(0f) }
    var floatingBallDragDistance by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(floatingBallActions) {
        if (draggedFloatingAction == null) {
            enabledFloatingActions.clear()
            enabledFloatingActions.addAll(floatingBallActions.take(maxFloatingActions))
        }
    }

    fun moveFloatingBallItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex || fromIndex !in enabledFloatingActions.indices || toIndex !in enabledFloatingActions.indices) return
        enabledFloatingActions.add(toIndex, enabledFloatingActions.removeAt(fromIndex))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun moveDraggedFloatingBallItem() {
        val active = draggedFloatingAction ?: return
        val visible = settingsListState.layoutInfo.visibleItemsInfo
        val activeItem = visible.firstOrNull { it.key == "enabled-${active.name}" } ?: return
        val fromIndex = enabledFloatingActions.indexOf(active)
        if (fromIndex < 0) return
        val center = floatingBallDragOrigin + floatingBallDragDistance + activeItem.size / 2f
        val target = visible.firstOrNull { item ->
            val targetAction = enabledFloatingActions.firstOrNull { "enabled-${it.name}" == item.key }
            val targetIndex = if (targetAction != null) enabledFloatingActions.indexOf(targetAction) else -1
            targetIndex >= 0 && item.key != "enabled-${active.name}" &&
                center in item.offset.toFloat()..(item.offset + item.size).toFloat() &&
                ((targetIndex > fromIndex && center > item.offset + item.size / 2f) ||
                    (targetIndex < fromIndex && center < item.offset + item.size / 2f))
        }
        val targetIndex = if (target != null) {
            val targetAction = enabledFloatingActions.firstOrNull { "enabled-${it.name}" == target.key }
            if (targetAction != null) enabledFloatingActions.indexOf(targetAction) else -1
        } else {
            // 首尾越界兜底：拖拽中心若已越过首项顶部或末项底部，直接吸附到首位或末位
            val actionItems = visible.filter { v -> enabledFloatingActions.any { "enabled-${it.name}" == v.key } }
            val firstCat = actionItems.firstOrNull()
            val lastCat = actionItems.lastOrNull()
            when {
                firstCat != null && center < firstCat.offset && fromIndex > 0 -> 0
                lastCat != null && center > lastCat.offset + lastCat.size && fromIndex < enabledFloatingActions.lastIndex -> enabledFloatingActions.lastIndex
                else -> -1
            }
        }
        if (targetIndex in enabledFloatingActions.indices && targetIndex != fromIndex) {
            moveFloatingBallItem(fromIndex, targetIndex)
        }
    }

    // ── 桌面长按菜单专用状态与拖拽重排（与悬浮球同一交互，key 前缀区分） ──
    val enabledLauncherActions = remember { mutableStateListOf<LauncherShortcutAction>() }
    var draggedLauncherAction by remember { mutableStateOf<LauncherShortcutAction?>(null) }
    var launcherDragOrigin by remember { mutableFloatStateOf(0f) }
    var launcherDragDistance by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(launcherShortcutActions) {
        if (draggedLauncherAction == null) {
            enabledLauncherActions.clear()
            enabledLauncherActions.addAll(launcherShortcutActions)
        }
    }

    fun moveDraggedLauncherItem() {
        val active = draggedLauncherAction ?: return
        val visible = settingsListState.layoutInfo.visibleItemsInfo
        val activeKey = "launcher-${active.name}"
        val activeItem = visible.firstOrNull { it.key == activeKey } ?: return
        val fromIndex = enabledLauncherActions.indexOf(active)
        if (fromIndex < 0) return
        val center = launcherDragOrigin + launcherDragDistance + activeItem.size / 2f
        fun indexOfKey(key: Any): Int = enabledLauncherActions.indexOfFirst { "launcher-${it.name}" == key }
        val target = visible.firstOrNull { item ->
            val targetIndex = indexOfKey(item.key)
            targetIndex >= 0 && item.key != activeKey &&
                center in item.offset.toFloat()..(item.offset + item.size).toFloat() &&
                ((targetIndex > fromIndex && center > item.offset + item.size / 2f) ||
                    (targetIndex < fromIndex && center < item.offset + item.size / 2f))
        }
        val targetIndex = if (target != null) {
            indexOfKey(target.key)
        } else {
            val actionItems = visible.filter { indexOfKey(it.key) >= 0 }
            val first = actionItems.firstOrNull()
            val last = actionItems.lastOrNull()
            when {
                first != null && center < first.offset && fromIndex > 0 -> 0
                last != null && center > last.offset + last.size && fromIndex < enabledLauncherActions.lastIndex -> enabledLauncherActions.lastIndex
                else -> -1
            }
        }
        if (targetIndex in enabledLauncherActions.indices && targetIndex != fromIndex) {
            enabledLauncherActions.add(targetIndex, enabledLauncherActions.removeAt(fromIndex))
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    IosLargeTitleScaffold(
        title = page?.let { stringResource(it.titleRes) } ?: stringResource(R.string.settings_title),
        onBack = onBack,
        showLargeTitle = false,
        backLabel = "",
        listState = settingsListState,
    ) {
        // ── 首页只列品目入口，具体设置项点进子页再展开；版本信息与退出账号在列表末尾 ──
        if (page == null) item("entries-general") {
            Spacer(Modifier.height(20.dp))
            IosGroupCard {
                SettingsEntryRow(
                    title = stringResource(SettingsPage.Appearance.titleRes),
                    badgeColor = Color(0xFFEEEDFC),
                    value = stringResource(themeMode.labelRes),
                    onClick = { onOpenPage(SettingsPage.Appearance) },
                ) { SettingAppearanceIcon(tint = Color(0xFF5856D6)) }
                IosDivider()
                SettingsEntryRow(
                    title = stringResource(SettingsPage.Reading.titleRes),
                    badgeColor = Color(0xFFFFF4E5),
                    value = stringResource(
                        when (feedDisplayMode) {
                            "small_image" -> R.string.settings_feed_small_image
                            "text_only" -> R.string.settings_feed_text_only
                            else -> R.string.settings_feed_large_image
                        }
                    ),
                    onClick = { onOpenPage(SettingsPage.Reading) },
                ) { SettingBookIcon(tint = Color(0xFFFF9500)) }
                IosDivider()
                SettingsEntryRow(
                    title = stringResource(SettingsPage.FloatingBall.titleRes),
                    badgeColor = Color(0xFFF3E5F5),
                    value = stringResource(if (floatingBallEnabled) R.string.settings_on else R.string.settings_off),
                    onClick = { onOpenPage(SettingsPage.FloatingBall) },
                ) { SettingFloatingBallIcon(tint = Color(0xFFAB47BC)) }
                IosDivider()
                SettingsEntryRow(
                    title = stringResource(SettingsPage.LauncherShortcuts.titleRes),
                    badgeColor = Color(0xFFE6F0FF),
                    value = if (launcherShortcutActions.isEmpty()) stringResource(R.string.settings_off)
                        else stringResource(
                            R.string.settings_launcher_shortcuts_active,
                            launcherShortcutActions.size.coerceAtMost(LauncherShortcutAction.LAUNCHER_VISIBLE_LIMIT),
                        ),
                    onClick = { onOpenPage(SettingsPage.LauncherShortcuts) },
                ) { SettingLauncherGridIcon(tint = Color(0xFF2F6FED)) }
            }
        }

        if (page == null) item("entries-system") {
            Spacer(Modifier.height(20.dp))
            IosGroupCard {
                SettingsEntryRow(
                    title = stringResource(SettingsPage.Notifications.titleRes),
                    badgeColor = Color(0xFFFFF0F5),
                    value = stringResource(if (backgroundNotification) R.string.settings_on else R.string.settings_off),
                    onClick = { onOpenPage(SettingsPage.Notifications) },
                ) { SettingBellIcon(tint = Color(0xFFFF2D55)) }
                IosDivider()
                SettingsEntryRow(
                    title = stringResource(SettingsPage.Network.titleRes),
                    badgeColor = Color(0xFFE3F5E8),
                    value = stringResource(if (dohEnabled) R.string.settings_doh_on else R.string.settings_doh_off),
                    onClick = { onOpenPage(SettingsPage.Network) },
                ) { SettingDohIcon(tint = Color(0xFF34C759)) }
                IosDivider()
                SettingsEntryRow(
                    title = stringResource(R.string.settings_language),
                    badgeColor = Color(0xFFE8F1FF),
                    value = stringResource(
                        when (AppLocale.storedLanguage(context)) {
                            AppLocale.ENGLISH -> R.string.settings_language_english
                            AppLocale.CHINESE -> R.string.settings_language_chinese
                            else -> R.string.settings_language_system
                        }
                    ),
                    onClick = { showLanguageDialog = true },
                ) { SettingLanguageIcon(tint = Color(0xFF3478F6)) }
            }
        }

        // ── 1. 外观 ──
        if (page == SettingsPage.Appearance) item("group-appearance") {
            Spacer(Modifier.height(12.dp))
            ThemeStudioContent(
                skinPreset = skinPreset,
                onSkinPreset = onSkinPreset,
                themeMode = themeMode,
                onThemeMode = onThemeMode,
            )
        }

        if (page == SettingsPage.Appearance) item("group-glass") {
            val glassSupported = org.linuxdo.android.ui.design.AppGlass.supported
            SectionTitle(stringResource(R.string.settings_display_effects))
            IosGroupCard {
                IosRow(onClick = { onGlassEffectEnabled(!glassEffectEnabled) }) {
                    SettingIconBadge(bgColor = Color(0xFFE8F1FF)) {
                        SettingGlassIcon(tint = Color(0xFF3478F6))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_glass_effect), style = IosTheme.type.body.copy(fontSize = 14.5.sp))
                        if (!glassSupported) {
                            Text(
                                stringResource(R.string.settings_glass_unsupported),
                                style = IosTheme.type.footnote.copy(fontSize = 12.sp),
                                color = IosTheme.colors.secondaryLabel,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                    IosSwitch(checked = glassEffectEnabled, onCheckedChange = onGlassEffectEnabled)
                }
            }
        }

        // ── 2. 阅读与浏览 ──
        if (page == SettingsPage.Reading) item("font-size") {
            SectionTitle(stringResource(R.string.settings_font_size))
            IosGroupCard {
                FontScaleSettingCard(
                    fontScale = fontScale,
                    onFontScale = onFontScale,
                )
            }
        }
        if (page == SettingsPage.Reading) item("group-reading") {
            SectionTitle("列表与阅读偏好")
            IosGroupCard {
                SettingsEntryRow(
                    title = "选楼方式",
                    badgeColor = Color(0xFFE8F3FF),
                    value = if (showTopicScrollbar) "右侧滑动条" else "左下角浮窗",
                    onClick = { showFloorNavigationDialog = true },
                ) { SettingBookIcon(tint = IosTheme.colors.accent) }
                IosDivider()
                // 2.0 展现模式分段选择器（大图模式 / 小图模式 / 无图模式，仅显示标题不获取正文）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingIconBadge(bgColor = if (IosTheme.colors.isDark) Color(0xFF2C2D30) else Color(0xFFF2F4F7)) {
                            SettingPictureIcon(tint = if (IosTheme.colors.isDark) Color.White else Color(0xFF181818))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("信息流展现样式", style = IosTheme.type.body.copy(fontSize = 14.5.sp), fontWeight = FontWeight.Medium)
                    }

                    Spacer(Modifier.height(10.dp))

                    // 三胶囊分段选择器（大图模式 / 小图模式 / 无图模式）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (IosTheme.colors.isDark) Color(0xFF2C2D30) else Color(0xFFF0F2F5))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val normalizedMode = when (feedDisplayMode) {
                            "small_image", "text_only" -> feedDisplayMode
                            else -> "no_excerpt"
                        }
                        listOf(
                            "no_excerpt" to "大图模式",
                            "small_image" to "小图模式",
                            "text_only" to "无图模式",
                        ).forEach { (modeKey, label) ->
                            val isSelected = normalizedMode == modeKey
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isSelected) {
                                            if (IosTheme.colors.isDark) Color(0xFFFFFFFF) else Color(0xFF181818)
                                        } else Color.Transparent
                                    )
                                    .clickable {
                                        onFeedDisplayMode(modeKey)
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isSelected) {
                                        if (IosTheme.colors.isDark) Color(0xFF181818) else Color.White
                                    } else IosTheme.colors.label,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                IosDivider()

                // 2.0.5 列表配图防剧透与折叠保护
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        "列表配图防剧透与折叠保护",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Medium,
                    )
                    val guardDesc = when (listCoverGuardMode) {
                        "blur_all" -> "默认模糊遮罩，点击后预览"
                        "off" -> "直接显示原图"
                        else -> "自动隐藏折叠图、模糊剧透图"
                    }
                    Text(
                        text = guardDesc,
                        style = IosTheme.type.footnote.copy(fontSize = 12.sp),
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (IosTheme.colors.isDark) Color(0xFF2C2D30) else Color(0xFFF0F2F5))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            "smart" to "智能防护",
                            "blur_all" to "全部磨玻璃",
                            "off" to "关闭",
                        ).forEach { (key, label) ->
                            val selected = listCoverGuardMode == key
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) {
                                            if (IosTheme.colors.isDark) Color(0xFFFFFFFF) else Color(0xFF181818)
                                        } else Color.Transparent,
                                    )
                                    .clickable { onListCoverGuardMode(key) }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    color = if (selected) {
                                        if (IosTheme.colors.isDark) Color(0xFF181818) else Color.White
                                    } else IosTheme.colors.label,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                IosDivider()

                // 2.1 树形查看话题
                IosRow(onClick = { onTreeView(!treeView) }) {
                    SettingIconBadge(bgColor = Color(0xFFE8F3FF)) {
                        SettingTreeIcon(tint = Color(0xFF007AFF))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "树形查看话题",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(checked = treeView, onCheckedChange = onTreeView)
                }

                IosDivider()

                // 2.14 显示话题未读蓝点
                IosRow(onClick = { onShowTopicUnreadDot(!showTopicUnreadDot) }) {
                    SettingIconBadge(bgColor = Color(0xFFE5F6FF)) {
                        SettingUnreadDotIcon(tint = Color(0xFF007AFF))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "显示话题未读蓝点",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(checked = showTopicUnreadDot, onCheckedChange = onShowTopicUnreadDot)
                }

                if (showTopicUnreadDot) {
                    IosDivider(startIndent = 48.dp)
                    IosRow(
                        modifier = Modifier.padding(start = 24.dp),
                        onClick = { onTopicUnreadDotPosition(TopicUnreadDotPosition.Avatar) },
                    ) {
                        Text(
                            "显示在头像右上角",
                            style = IosTheme.type.body.copy(fontSize = 14.sp),
                            fontWeight = if (topicUnreadDotPosition == TopicUnreadDotPosition.Avatar) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (topicUnreadDotPosition == TopicUnreadDotPosition.Avatar) {
                            Text("✓", color = IosTheme.colors.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }

                    IosDivider(startIndent = 48.dp)
                    IosRow(
                        modifier = Modifier.padding(start = 24.dp),
                        onClick = { onTopicUnreadDotPosition(TopicUnreadDotPosition.TitleLeft) },
                    ) {
                        Text(
                            "显示在标题左侧",
                            style = IosTheme.type.body.copy(fontSize = 14.sp),
                            fontWeight = if (topicUnreadDotPosition == TopicUnreadDotPosition.TitleLeft) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (topicUnreadDotPosition == TopicUnreadDotPosition.TitleLeft) {
                            Text("✓", color = IosTheme.colors.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                }

                IosDivider()

                // 2.15 显示评论未读蓝点
                IosRow(onClick = { onShowUnreadDot(!showUnreadDot) }) {
                    SettingIconBadge(bgColor = Color(0xFFE5F6FF)) {
                        SettingUnreadDotIcon(tint = Color(0xFF007AFF))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "显示评论未读蓝点",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(checked = showUnreadDot, onCheckedChange = onShowUnreadDot)
                }

                if (showUnreadDot) {
                    IosDivider(startIndent = 48.dp)
                    IosRow(
                        modifier = Modifier.padding(start = 24.dp),
                        onClick = { onUnreadDotPosition(UnreadDotPosition.Avatar) },
                    ) {
                        Text(
                            "显示在头像上",
                            style = IosTheme.type.body.copy(fontSize = 14.sp),
                            fontWeight = if (unreadDotPosition == UnreadDotPosition.Avatar) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (unreadDotPosition == UnreadDotPosition.Avatar) {
                            Text("✓", color = IosTheme.colors.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }

                    IosDivider(startIndent = 48.dp)
                    IosRow(
                        modifier = Modifier.padding(start = 24.dp),
                        onClick = { onUnreadDotPosition(UnreadDotPosition.FloorRight) },
                    ) {
                        Text(
                            "显示在楼层右边",
                            style = IosTheme.type.body.copy(fontSize = 14.sp),
                            fontWeight = if (unreadDotPosition == UnreadDotPosition.FloorRight) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (unreadDotPosition == UnreadDotPosition.FloorRight) {
                            Text("✓", color = IosTheme.colors.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                }

                IosDivider()

                // 2.18 显示用户签名（小尾巴，与网页端开关保持一致）
                IosRow(onClick = { showSignatureSyncDialog = true }) {
                    SettingIconBadge(bgColor = Color(0xFFEAF7EE)) {
                        SettingPictureIcon(tint = Color(0xFF2E7D32))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("显示用户签名（小尾巴）", style = IosTheme.type.body.copy(fontSize = 14.5.sp), fontWeight = FontWeight.Normal)
                        if (!signatureSyncNotice.isNullOrBlank()) {
                            Text(
                                signatureSyncNotice,
                                style = IosTheme.type.caption.copy(fontSize = 11.5.sp),
                                color = IosTheme.colors.accent,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                    Text(
                        text = when {
                            signatureSyncBusy -> "同步中…"
                            seeSignatures -> "已开启 ›"
                            else -> "已关闭 ›"
                        },
                        style = IosTheme.type.subheadline.copy(fontSize = 13.sp),
                        color = if (seeSignatures && !signatureSyncBusy) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                    )
                }

                IosDivider()

                // 2.2 同步楼层与阅读时长
                IosRow(onClick = { handleSyncToggle(!syncReadProgress) }) {
                    SettingIconBadge(bgColor = Color(0xFFF0EDFF)) {
                        SettingClockIcon(tint = Color(0xFF6C5CE7))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "同步楼层与阅读时长",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(checked = syncReadProgress, onCheckedChange = handleSyncToggle)
                }

                IosDivider()

                // 2.3 自动感知新话题频率
                IosRow(onClick = { showAutoRefreshIntervalDialog = true }) {
                    SettingIconBadge(bgColor = Color(0xFFE5F9E7)) {
                        SettingBroomIcon(tint = Color(0xFF34C759))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "自动感知新话题",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${autoRefreshInterval.label} ›",
                        style = IosTheme.type.subheadline.copy(fontSize = 13.sp),
                        color = if (autoRefreshInterval != AutoRefreshInterval.OFF) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                    )
                }

                IosDivider()

                // 2.35 读取剪贴板话题链接
                IosRow(onClick = { onAutoReadClipboard(!autoReadClipboard) }) {
                    SettingIconBadge(bgColor = Color(0xFFFFF3E0)) {
                        SettingClipboardIcon(tint = Color(0xFFFF9800))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "读取剪贴板话题链接",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(checked = autoReadClipboard, onCheckedChange = onAutoReadClipboard)
                }

                if (syncReadProgress && readingStatus != null) {
                    IosDivider()
                    IosRow(onClick = { if (canRetryReading) onRetryReading() }) {
                        Text(readingStatus, style = IosTheme.type.footnote, modifier = Modifier.weight(1f))
                        if (canRetryReading) Text("继续", color = IosTheme.colors.accent)
                    }
                }
            }
        }

        if (page == SettingsPage.Reading) item("group-split-layout") {
            SectionTitle("平板与折叠屏")
            IosGroupCard {
                IosRow(onClick = { onSplitLayoutEnabled(!splitLayoutEnabled) }) {
                    SettingIconBadge(bgColor = Color(0xFFE6F0FF)) {
                        SettingSplitPaneIcon(tint = Color(0xFF2F6FED))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("大屏左右分栏", style = IosTheme.type.body.copy(fontSize = 14.5.sp))
                        Text(
                            "窗口宽度 ≥ ${org.linuxdo.android.ui.nav.SPLIT_LAYOUT_MIN_WIDTH_DP}dp 时启用",
                            style = IosTheme.type.footnote.copy(fontSize = 12.sp),
                            color = IosTheme.colors.secondaryLabel,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    IosSwitch(checked = splitLayoutEnabled, onCheckedChange = onSplitLayoutEnabled)
                }
            }
        }

        // ── 2.5 辅助悬浮按钮设置 ──
        if (page == SettingsPage.FloatingBall) {
            item("floating-ball-section-title") {
                SectionTitle("辅助功能")
            }

            item("floating-ball-toggle") {
                IosGroupCard {
                    IosRow(onClick = { onFloatingBallEnabled(!floatingBallEnabled) }) {
                        SettingIconBadge(bgColor = Color(0xFFF3E5F5)) {
                            SettingFloatingBallIcon(tint = Color(0xFFAB47BC))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "开启辅助悬浮球",
                            style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        IosSwitch(
                            checked = floatingBallEnabled,
                            onCheckedChange = onFloatingBallEnabled,
                        )
                    }
                }
            }

            item("floating-ball-opacity") {
                Spacer(Modifier.height(12.dp))
                IosGroupCard {
                    FloatingBallOpacitySection(
                        alpha = floatingBallIdleAlpha,
                        onAlphaChange = onFloatingBallIdleAlphaChange,
                        singleAction = enabledFloatingActions.singleOrNull().takeIf { floatingBallEnabled && enabledFloatingActions.size == 1 },
                    )
                }
            }

            if (floatingBallEnabled) {
                // 1. 已启用功能标题栏
                item("floating-ball-enabled-header") {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "已启用功能 (${enabledFloatingActions.size}/$maxFloatingActions)",
                            style = IosTheme.type.headline.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                            color = IosTheme.colors.label,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "长按 ☰ 排序",
                            style = IosTheme.type.caption.copy(fontSize = 12.sp),
                            color = IosTheme.colors.secondaryLabel,
                        )
                        if (enabledFloatingActions.toList() != FloatingAction.DEFAULT_ACTIONS) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "恢复默认",
                                style = IosTheme.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                color = IosTheme.colors.accent,
                                modifier = Modifier.clickable {
                                    enabledFloatingActions.clear()
                                    enabledFloatingActions.addAll(FloatingAction.DEFAULT_ACTIONS)
                                    onFloatingBallActions(FloatingAction.DEFAULT_ACTIONS)
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                // 2. 已启用功能各项
                itemsIndexed(
                    items = enabledFloatingActions,
                    key = { _, action -> "enabled-${action.name}" }
                ) { index, action ->
                    val dragging = draggedFloatingAction == action
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = IosMetrics.screenPadding, vertical = 2.5.dp)
                            .animateItem(placementSpec = if (dragging) null else tween(180))
                            .zIndex(if (dragging) 2f else 0f)
                            .graphicsLayer {
                                val currentOffset = settingsListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "enabled-${action.name}" }?.offset
                                translationY = if (dragging && currentOffset != null) floatingBallDragOrigin + floatingBallDragDistance - currentOffset else 0f
                                scaleX = if (dragging) 1.025f else 1f
                                scaleY = if (dragging) 1.025f else 1f
                                shadowElevation = if (dragging) 10.dp.toPx() else 0f
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (dragging) IosTheme.colors.card.copy(alpha = 0.96f) else IosTheme.colors.card)
                            .pointerInput(action.name) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        val item = settingsListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "enabled-${action.name}" }
                                        if (item != null) {
                                            floatingBallDragOrigin = item.offset.toFloat()
                                            floatingBallDragDistance = 0f
                                            draggedFloatingAction = action
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    },
                                    onDrag = { change, amount ->
                                        if (draggedFloatingAction == action) {
                                            change.consume()
                                            floatingBallDragDistance += amount.y
                                            moveDraggedFloatingBallItem()
                                        }
                                    },
                                    onDragEnd = {
                                        if (draggedFloatingAction != null) {
                                            draggedFloatingAction = null
                                            onFloatingBallActions(enabledFloatingActions.toList())
                                        }
                                    },
                                    onDragCancel = {
                                        draggedFloatingAction = null
                                        enabledFloatingActions.clear()
                                        enabledFloatingActions.addAll(floatingBallActions.take(maxFloatingActions))
                                    }
                                )
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFE53935))
                                    .clickable {
                                        if (enabledFloatingActions.size > 1) {
                                            enabledFloatingActions.remove(action)
                                            onFloatingBallActions(enabledFloatingActions.toList())
                                        } else {
                                            Toast.makeText(context, "悬浮球至少需要保留 1 项功能", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 10.dp, height = 2.5.dp)
                                        .background(Color.White, RoundedCornerShape(1.dp))
                                )
                            }

                            Spacer(Modifier.width(12.dp))
                            FloatingActionSettingBadge(action = action)
                            Spacer(Modifier.width(12.dp))

                            Text(
                                action.title,
                                style = IosTheme.type.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                                color = IosTheme.colors.label,
                                modifier = Modifier.weight(1f),
                            )

                            Box(
                                modifier = Modifier.size(width = 34.dp, height = 36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                DragHandleIcon(tint = if (dragging) IosTheme.colors.accent else IosTheme.colors.tertiaryLabel)
                            }
                        }
                    }
                }

                // 3. 未启用功能标题栏
                item("floating-ball-disabled-header") {
                    val isFull = enabledFloatingActions.size >= maxFloatingActions
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "未启用功能",
                            style = IosTheme.type.headline.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                            color = IosTheme.colors.label,
                        )
                        Spacer(Modifier.weight(1f))
                        if (isFull) {
                            Text(
                                "已达上限 $maxFloatingActions/$maxFloatingActions",
                                style = IosTheme.type.caption.copy(fontSize = 12.sp),
                                color = IosTheme.colors.secondaryLabel,
                            )
                        } else {
                            Text(
                                "还可添加 ${maxFloatingActions - enabledFloatingActions.size} 项",
                                style = IosTheme.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                color = Color(0xFF43A047),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                // 4. 未启用功能卡片
                item("floating-ball-disabled-card") {
                    val disabledActions = FloatingAction.entries.filter { it !in enabledFloatingActions }
                    val isFull = enabledFloatingActions.size >= maxFloatingActions
                    IosGroupCard {
                        disabledActions.forEachIndexed { index, action ->
                            if (index > 0) {
                                IosDivider(startIndent = 58.dp)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (!isFull) {
                                            enabledFloatingActions.add(action)
                                            onFloatingBallActions(enabledFloatingActions.toList())
                                        } else {
                                            Toast.makeText(context, "已达到上限 $maxFloatingActions/$maxFloatingActions，请先移除上方功能", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (!isFull) Color(0xFF4CAF50).copy(alpha = 0.12f) else Color(0xFFEEEEEE)
                                        )
                                        .border(
                                            width = 1.2.dp,
                                            color = if (!isFull) Color(0xFF4CAF50).copy(alpha = 0.6f) else Color(0xFFBDBDBD),
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val plusColor = if (!isFull) Color(0xFF43A047) else Color(0xFFBDBDBD)
                                    Box(
                                        modifier = Modifier
                                            .size(width = 10.dp, height = 2.dp)
                                            .background(plusColor, RoundedCornerShape(1.dp))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(width = 2.dp, height = 10.dp)
                                            .background(plusColor, RoundedCornerShape(1.dp))
                                    )
                                }

                                Spacer(Modifier.width(12.dp))
                                FloatingActionSettingBadge(action = action)
                                Spacer(Modifier.width(12.dp))

                                Text(
                                    action.title,
                                    style = IosTheme.type.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.label,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (page == SettingsPage.LauncherShortcuts) {
            item("launcher-enabled-header") {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已启用 (${enabledLauncherActions.size}) · 前 ${LauncherShortcutAction.LAUNCHER_VISIBLE_LIMIT} 项生效",
                        style = IosTheme.type.headline.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                        color = IosTheme.colors.label,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "长按 ☰ 排序",
                        style = IosTheme.type.caption.copy(fontSize = 12.sp),
                        color = IosTheme.colors.secondaryLabel,
                    )
                    if (enabledLauncherActions.toList() != LauncherShortcutAction.DEFAULT_ACTIONS) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "恢复默认",
                            style = IosTheme.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            color = IosTheme.colors.accent,
                            modifier = Modifier.clickable {
                                enabledLauncherActions.clear()
                                enabledLauncherActions.addAll(LauncherShortcutAction.DEFAULT_ACTIONS)
                                onLauncherShortcutActions(LauncherShortcutAction.DEFAULT_ACTIONS)
                            },
                        )
                    }
                }
                if (enabledLauncherActions.isEmpty()) {
                    Text(
                        "未启用快捷入口",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }

            itemsIndexed(
                items = enabledLauncherActions,
                key = { _, action -> "launcher-${action.name}" },
            ) { index, action ->
                val dragging = draggedLauncherAction == action
                val shownOnLauncher = index < LauncherShortcutAction.LAUNCHER_VISIBLE_LIMIT
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = IosMetrics.screenPadding, vertical = 2.5.dp)
                        .animateItem(placementSpec = if (dragging) null else tween(180))
                        .zIndex(if (dragging) 2f else 0f)
                        .graphicsLayer {
                            val currentOffset = settingsListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "launcher-${action.name}" }?.offset
                            translationY = if (dragging && currentOffset != null) launcherDragOrigin + launcherDragDistance - currentOffset else 0f
                            scaleX = if (dragging) 1.025f else 1f
                            scaleY = if (dragging) 1.025f else 1f
                            shadowElevation = if (dragging) 10.dp.toPx() else 0f
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (dragging) IosTheme.colors.card.copy(alpha = 0.96f) else IosTheme.colors.card)
                        .pointerInput(action.name) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    val item = settingsListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "launcher-${action.name}" }
                                    if (item != null) {
                                        launcherDragOrigin = item.offset.toFloat()
                                        launcherDragDistance = 0f
                                        draggedLauncherAction = action
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                },
                                onDrag = { change, amount ->
                                    if (draggedLauncherAction == action) {
                                        change.consume()
                                        launcherDragDistance += amount.y
                                        moveDraggedLauncherItem()
                                    }
                                },
                                onDragEnd = {
                                    if (draggedLauncherAction != null) {
                                        draggedLauncherAction = null
                                        onLauncherShortcutActions(enabledLauncherActions.toList())
                                    }
                                },
                                onDragCancel = {
                                    draggedLauncherAction = null
                                    enabledLauncherActions.clear()
                                    enabledLauncherActions.addAll(launcherShortcutActions)
                                },
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFE53935))
                                .clickable {
                                    enabledLauncherActions.remove(action)
                                    onLauncherShortcutActions(enabledLauncherActions.toList())
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 10.dp, height = 2.5.dp)
                                    .background(Color.White, RoundedCornerShape(1.dp)),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        LauncherShortcutSettingBadge(action)
                        Spacer(Modifier.width(12.dp))
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                action.title,
                                style = IosTheme.type.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                                color = IosTheme.colors.label,
                            )
                            if (!shownOnLauncher) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "超出上限",
                                    style = IosTheme.type.caption.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.secondaryLabel,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(IosTheme.colors.fieldBackground)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier.size(width = 34.dp, height = 36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            DragHandleIcon(tint = if (dragging) IosTheme.colors.accent else IosTheme.colors.tertiaryLabel)
                        }
                    }
                }
            }

            item("launcher-disabled-header") {
                Spacer(Modifier.height(18.dp))
                Text(
                    "可选入口",
                    style = IosTheme.type.headline.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    color = IosTheme.colors.label,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(4.dp))
            }

            item("launcher-disabled-card") {
                val disabledActions = LauncherShortcutAction.entries.filter { it !in enabledLauncherActions }
                if (disabledActions.isEmpty()) {
                    Text(
                        "全部入口均已启用",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                } else {
                    IosGroupCard {
                        disabledActions.forEachIndexed { index, action ->
                            if (index > 0) IosDivider(startIndent = 58.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        enabledLauncherActions.add(action)
                                        onLauncherShortcutActions(enabledLauncherActions.toList())
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF4CAF50).copy(alpha = 0.12f))
                                        .border(width = 1.2.dp, color = Color(0xFF4CAF50).copy(alpha = 0.6f), shape = CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.size(width = 10.dp, height = 2.dp).background(Color(0xFF43A047), RoundedCornerShape(1.dp)))
                                    Box(Modifier.size(width = 2.dp, height = 10.dp).background(Color(0xFF43A047), RoundedCornerShape(1.dp)))
                                }
                                Spacer(Modifier.width(12.dp))
                                LauncherShortcutSettingBadge(action)
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    action.title,
                                    style = IosTheme.type.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.label,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        // ── 3. 通知与后台保活 ──
        if (page == SettingsPage.Notifications) item("group-notifications") {
            SectionTitle("通知")
            IosGroupCard {
                // 3.0 后台通知总开关
                IosRow(onClick = {
                    val next = !backgroundNotification
                    if (next) {
                        ensureNotificationPermission()
                        NotificationHelper.promptIgnoreBatteryOptimizationsIfNeeded(context)
                    }
                    onBackgroundNotification(next)
                }) {
                    SettingIconBadge(bgColor = Color(0xFFFFF0F5)) {
                        SettingInfoIcon(tint = Color(0xFFFF2D55))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "允许后台通知",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(
                        checked = backgroundNotification,
                        onCheckedChange = { next ->
                            if (next) {
                                ensureNotificationPermission()
                                NotificationHelper.promptIgnoreBatteryOptimizationsIfNeeded(context)
                            }
                            onBackgroundNotification(next)
                        },
                    )
                }

                if (backgroundNotification) {
                    IosDivider()

                    // 系统通知权限与横幅直达
                    val isSystemNotificationEnabled = androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
                    if (!isSystemNotificationEnabled) {
                        IosRow(onClick = { NotificationHelper.openNotificationSettings(context) }) {
                            SettingIconBadge(bgColor = Color(0xFFFFEBEE)) {
                                SettingInfoIcon(tint = Color(0xFFD32F2F))
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "系统通知权限未开启",
                                style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                                fontWeight = FontWeight.Normal,
                                color = Color(0xFFD32F2F),
                                modifier = Modifier.weight(1f),
                            )
                            Text("去开启 ›", style = IosTheme.type.subheadline.copy(fontSize = 13.sp), color = Color(0xFFD32F2F))
                        }
                    } else {
                        IosRow(onClick = { NotificationHelper.openNotificationSettings(context) }) {
                            SettingIconBadge(bgColor = Color(0xFFE8F5E9)) {
                                SettingTreeIcon(tint = Color(0xFF4CAF50))
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "系统通知与横幅设置",
                                style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                                fontWeight = FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            Text("已开启 ›", style = IosTheme.type.subheadline.copy(fontSize = 13.sp), color = IosTheme.colors.secondaryLabel)
                        }
                    }

                    IosDivider()

                    // 通知推送范围
                    IosRow(onClick = { showNotificationScopeDialog = true }) {
                        SettingIconBadge(bgColor = Color(0xFFE8EAF6)) {
                            SettingTreeIcon(tint = Color(0xFF3F51B5))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "通知推送范围",
                            style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${notificationScope.label} ›",
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.accent,
                        )
                    }

                    IosDivider()

                    // 测试通知推送（全场景实测实验室）
                    IosRow(onClick = {
                        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                            Toast.makeText(context, "系统通知权限尚未开启，请在设置中允许通知", Toast.LENGTH_LONG).show()
                            NotificationHelper.openNotificationSettings(context)
                        } else {
                            showTestPushLabDialog = true
                        }
                    }) {
                        SettingIconBadge(bgColor = Color(0xFFE1F5FE)) {
                            SettingInfoIcon(tint = Color(0xFF03A9F4))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "测试通知推送",
                            style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        Text("实测实验室 ›", style = IosTheme.type.subheadline.copy(fontSize = 13.sp), color = IosTheme.colors.accent)
                    }
                }
            }

            if (backgroundNotification) {
                SectionTitle("休眠推送保活")

                IosGroupCard {
                    // 1. 电池优化直达配置
                    IosRow(onClick = {
                        NotificationHelper.requestIgnoreBatteryOptimizations(context)
                    }) {
                        SettingIconBadge(bgColor = Color(0xFFFFF8E1)) {
                            SettingBatteryIcon(tint = Color(0xFFFFB300))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("电池优化", style = IosTheme.type.body.copy(fontSize = 14.5.sp), fontWeight = FontWeight.Normal)
                            if (!isBatteryOptimizedIgnored) {
                                Text(
                                    "设为无限制，防止息屏断连",
                                    style = IosTheme.type.footnote.copy(fontSize = 12.sp),
                                    color = IosTheme.colors.secondaryLabel,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                        if (isBatteryOptimizedIgnored) {
                            Text("已允许 ✓", style = IosTheme.type.subheadline.copy(fontSize = 13.sp), color = Color(0xFF34C759), fontWeight = FontWeight.Medium)
                        } else {
                            Text("去设置 ›", style = IosTheme.type.subheadline.copy(fontSize = 13.sp), color = Color(0xFFFF9500), fontWeight = FontWeight.Normal)
                        }
                    }

                    IosDivider()

                    // 2. 应用启动管理直达配置
                    IosRow(onClick = {
                        Toast.makeText(context, "请在系统中将本应用设为“手动管理”，允许自启动与后台活动", Toast.LENGTH_LONG).show()
                        NotificationHelper.openAutoStartSettings(context)
                    }) {
                        SettingIconBadge(bgColor = Color(0xFFF3E5F5)) {
                            SettingRocketIcon(tint = Color(0xFF9C27B0))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "后台自启动",
                            style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        Text("去配置 ›", style = IosTheme.type.subheadline.copy(fontSize = 13.sp), color = IosTheme.colors.accent)
                    }

                    IosDivider()

                    // 3. 休眠网络与电池设置
                    IosRow(onClick = {
                        Toast.makeText(context, "请检查是否开启“休眠时始终保持网络连接”，避免息屏断网", Toast.LENGTH_LONG).show()
                        NotificationHelper.openPowerSettings(context)
                    }) {
                        SettingIconBadge(bgColor = Color(0xFFE0F7FA)) {
                            SettingClockIcon(tint = Color(0xFF00ACC1))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "休眠保持网络连接",
                            style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        Text("去检查 ›", style = IosTheme.type.subheadline.copy(fontSize = 13.sp), color = IosTheme.colors.secondaryLabel)
                    }
                }
            }
        }

        // ── 4.5 DoH 安全直连 ──
        if (page == SettingsPage.Network) item("doh-status") {
            val appContainer = remember(context) {
                (context.applicationContext as? org.linuxdo.android.App)?.container
            }
            val netSecurityState by if (appContainer != null) {
                appContainer.networkMonitor.state.collectAsStateWithLifecycle()
            } else {
                remember { mutableStateOf(org.linuxdo.android.net.NetworkSecurityState()) }
            }
            val keepingDohOverVpn = netSecurityState.shouldBypassVpnWithPhysicalNetwork(dohForceOverProxy)
            val splitTunnelMeshDirect = netSecurityState.isSplitTunnelIntranetVpn
            val blockedVpnKeepingDoh = netSecurityState.isBlockedVpnKeepingDoh(dohForceOverProxy)
            val directActiveOverVpn = keepingDohOverVpn || splitTunnelMeshDirect

            SectionTitle("DoH 安全直连")
            IosGroupCardSegment(if (dohEnabled) CardSegment.Top else CardSegment.Single) {
                // VPN / 系统代理开启提示
                if (netSecurityState.shouldPauseDoh) {
                    IosRow(onClick = {}) {
                        SettingIconBadge(bgColor = if (directActiveOverVpn) Color(0xFFE8F5E9) else Color(0xFFFFF3E0)) {
                            SettingInfoIcon(tint = if (directActiveOverVpn) Color(0xFF4CAF50) else Color(0xFFFF9500))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                when {
                                    keepingDohOverVpn -> "已检测到 VPN (已启用直连绕过代理)"
                                    splitTunnelMeshDirect -> "已检测到分流/DNS 类 VPN (公网已直连)"
                                    blockedVpnKeepingDoh -> "已检测到不可绕过 VPN (隧道内保持 DoH)"
                                    netSecurityState.isSystemHttpProxyOnly -> "已检测到系统 HTTP 代理 (已走代理)"
                                    netSecurityState.vpnBypassBlocked -> "已检测到 VPN (当前 VPN 禁止绕过)"
                                    else -> "已检测到 VPN / 系统代理"
                                },
                                style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = if (directActiveOverVpn) Color(0xFF4CAF50) else Color(0xFFFF9500),
                            )
                            Text(
                                when {
                                    keepingDohOverVpn -> "已绑定物理网络保持 DoH + ECH 直连"
                                    splitTunnelMeshDirect -> "未接管公网路由，已保持物理网络 DoH 直连"
                                    blockedVpnKeepingDoh -> "未开放 allowBypass，已在隧道内保持 DoH；需彻底直连请在代理白名单排除本应用"
                                    netSecurityState.isSystemHttpProxyOnly -> "验证与请求统一走系统代理"
                                    netSecurityState.vpnBypassBlocked -> "未开放 allowBypass，可在代理白名单排除本应用或开启下方开关"
                                    else -> "开启下方开关后可绕过 VPN 走物理网络直连"
                                },
                                style = IosTheme.type.footnote.copy(fontSize = 12.sp),
                                color = IosTheme.colors.secondaryLabel,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    IosDivider()
                }

                // 开关行
                IosRow(onClick = {}) {
                    SettingIconBadge(bgColor = Color(0xFFE3F5E8)) {
                        SettingDohIcon(tint = Color(0xFF34C759))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "DNS over HTTPS",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(checked = dohEnabled, onCheckedChange = onDohEnabled)
                }
            }
        }

        if (page == SettingsPage.Network && dohEnabled) item("doh-switches") {
            IosGroupCardSegment(CardSegment.Middle) {
                IosDivider()

                // 自动故障切换
                IosRow(onClick = {}) {
                    Text(
                        "自动故障切换",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(checked = dohAutoFailover, onCheckedChange = onDohAutoFailover)
                }

                IosDivider()

                // 智能定时测速切优
                IosRow(onClick = {}) {
                    Text(
                        "智能定时测速切优",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        modifier = Modifier.weight(1f),
                    )
                    IosSwitch(checked = dohAutoOptimize, onCheckedChange = onDohAutoOptimize)
                }

                IosDivider()

                // 代理环境保持 DoH
                IosRow(onClick = {}) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "代理环境保持 DoH",
                            style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        )
                        Text(
                            "开启 VPN 时绑物理网卡直连免换 IP 弹盾；外网图或仅靠代理访问时可关闭",
                            style = IosTheme.type.footnote.copy(fontSize = 12.sp),
                            color = IosTheme.colors.secondaryLabel,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    IosSwitch(checked = dohForceOverProxy, onCheckedChange = onDohForceOverProxy)
                }
            }
        }

        if (page == SettingsPage.Network && dohEnabled) item("doh-smart-route") {
            IosGroupCardSegment(CardSegment.Middle) {
                IosDivider()

                // 智能双轨调度状态卡片
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "智能双轨调度",
                                style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = IosTheme.colors.label,
                            )
                            Spacer(Modifier.width(8.dp))
                            val isDirect = smartRouteMode == org.linuxdo.android.net.NetworkRouteMode.DIRECT
                            val badgeBg = if (isDirect) Color(0xFFE8F5E9) else Color(0xFFE3F2FD)
                            val badgeTextColor = if (isDirect) Color(0xFF2E7D32) else Color(0xFF1565C0)
                            Box(
                                modifier = Modifier
                                    .background(badgeBg, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = smartRouteMode.shortLabel,
                                    style = IosTheme.type.footnote.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                    color = badgeTextColor,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .clickable(enabled = !isSmartEvaluating, onClick = onEvaluateSmartRoute)
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (isSmartEvaluating) {
                                IosActivityIndicator(diameter = 14.dp)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                if (isSmartEvaluating) "探测中..." else "测速评估",
                                style = IosTheme.type.footnote.copy(fontSize = 13.sp),
                                color = if (isSmartEvaluating) IosTheme.colors.secondaryLabel else IosTheme.colors.accent,
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(IosTheme.colors.fieldBackground, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "本地直连 (Anycast)",
                                style = IosTheme.type.footnote.copy(fontSize = 11.sp),
                                color = IosTheme.colors.secondaryLabel,
                            )
                            Text(
                                text = if (smartDirectLatency != null) "${smartDirectLatency} ms" else if (isSmartEvaluating) "测速中..." else "--",
                                style = IosTheme.type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                color = if (smartDirectLatency != null && smartDirectLatency < 100) Color(0xFF2E7D32) else IosTheme.colors.label,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(24.dp)
                                .background(IosTheme.colors.separator)
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "DoH 动态解析",
                                style = IosTheme.type.footnote.copy(fontSize = 11.sp),
                                color = IosTheme.colors.secondaryLabel,
                            )
                            Text(
                                text = if (smartDohLatency != null) "${smartDohLatency} ms" else if (isSmartEvaluating) "测速中..." else "--",
                                style = IosTheme.type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                color = if (smartDohLatency != null && smartDohLatency < 150) Color(0xFF1565C0) else IosTheme.colors.label,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }

                    if (smartRouteSummary.isNotBlank()) {
                        Text(
                            text = smartRouteSummary,
                            style = IosTheme.type.footnote.copy(fontSize = 11.5.sp),
                            color = IosTheme.colors.secondaryLabel,
                            modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                        )
                    }

                    if (edgeIpState.activeIp != null || edgeIpState.summary.isNotBlank()) {
                        val edgeDotColor = when {
                            edgeIpState.aligned -> if (IosTheme.colors.isDark) Color(0xFF30D158) else Color(0xFF2E7D32)
                            edgeIpState.activeIp != null -> IosTheme.colors.accent
                            else -> IosTheme.colors.secondaryLabel
                        }
                        val edgeStatusText = when {
                            edgeIpState.aligned -> "边缘节点已对齐"
                            edgeIpState.activeIp != null -> "内置节点兜底"
                            else -> edgeIpState.summary.ifBlank { "系统网络" }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .background(IosTheme.colors.fieldBackground, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(edgeDotColor),
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = edgeStatusText,
                                    style = IosTheme.type.footnote.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.label,
                                )
                            }
                            if (!edgeIpState.activeIp.isNullOrBlank()) {
                                val latencySuffix = edgeIpState.latencyMs?.let { " · ${it}ms" } ?: ""
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(IosTheme.colors.card)
                                        .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = "${edgeIpState.activeIp}$latencySuffix",
                                        style = IosTheme.type.footnote.copy(
                                            fontSize = 11.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = IosTheme.colors.label,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (page == SettingsPage.Network && dohEnabled) item("doh-node-header") {
            IosGroupCardSegment(CardSegment.Middle) {
                IosDivider()

                // 节点列表标题与一键测速栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "节点列表",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = IosTheme.colors.label,
                    )
                    Row(
                        modifier = Modifier
                            .clickable(onClick = onTestAllDohServers)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isTestingAllDoh) {
                            IosActivityIndicator(diameter = 14.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            "⚡ 一键测速所有节点",
                            style = IosTheme.type.subheadline.copy(fontSize = 13.sp),
                            color = IosTheme.colors.accent,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                IosDivider()
            }
        }

        if (page == SettingsPage.Network && dohEnabled) {
            // 自定义节点允许改成与其他节点同 URL，key 带上下标避免 LazyColumn 重复 key 崩溃。
            itemsIndexed(dohServers, key = { index, server -> "doh-node-$index-${server.id}" }) { idx, server ->
                IosGroupCardSegment(CardSegment.Middle) {
                    if (idx > 0) IosDivider(startIndent = 42.dp)
                    val latencyMs = dohLatencies[server.id]
                    val isSelected = server.id == selectedDohServerUrl.trimEnd('/')

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = { onDohServerSelected(server) })
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 选中对勾或空白占位
                        Box(
                            modifier = Modifier.width(26.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (isSelected) {
                                Text(
                                    "✓",
                                    style = IosTheme.type.body,
                                    color = Color(0xFF34C759),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                )
                            }
                        }

                        // 节点名称与 URL
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        ) {
                            Text(
                                server.name,
                                style = IosTheme.type.body.copy(fontSize = 13.5.sp),
                                fontWeight = FontWeight.Medium,
                                color = IosTheme.colors.label,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                server.url,
                                style = IosTheme.type.caption.copy(fontSize = 11.5.sp),
                                color = IosTheme.colors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }

                        // 右侧：延迟胶囊 + 编辑按钮 + 删除按钮
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            // 延迟胶囊
                            if (latencyMs != null) {
                                val (bgColor, textColor, text) = when {
                                    latencyMs < 0L -> Triple(IosTheme.colors.pressedHighlight, IosTheme.colors.secondaryLabel, "超时")
                                    latencyMs < 100L -> Triple(Color(0x3330D158), Color(0xFF30D158), "${latencyMs}ms")
                                    else -> Triple(IosTheme.colors.pressedHighlight, IosTheme.colors.label, "${latencyMs}ms")
                                }
                                Box(
                                    modifier = Modifier
                                        .background(bgColor, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text,
                                        style = IosTheme.type.caption,
                                        fontWeight = FontWeight.SemiBold,
                                        color = textColor,
                                    )
                                }
                            } else if (isTestingAllDoh || dohLatencies.containsKey(server.id)) {
                                IosActivityIndicator(diameter = 14.dp)
                            }

                            // 编辑按钮（小齿轮）
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .background(IosTheme.colors.pressedHighlight, RoundedCornerShape(8.dp))
                                    .clickable { editingServer = server },
                                contentAlignment = Alignment.Center,
                            ) {
                                DohGearIcon(tint = IosTheme.colors.accent)
                            }

                            // 删除按钮（小垃圾桶）
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .background(IosTheme.colors.pressedHighlight, RoundedCornerShape(8.dp))
                                    .clickable { onDeleteDohServer(server) },
                                contentAlignment = Alignment.Center,
                            ) {
                                DohTrashIcon(tint = IosTheme.colors.destructive)
                            }
                        }
                    }
                }
            }
        }

        if (page == SettingsPage.Network && dohEnabled) item("doh-node-actions") {
            IosGroupCardSegment(CardSegment.Bottom) {
                IosDivider()

                // 添加自定义节点与恢复默认
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "+ 添加自定义节点",
                        style = IosTheme.type.subheadline,
                        color = IosTheme.colors.accent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable { showAddServerDialog = true },
                    )
                    Text(
                        "恢复默认预设",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier.clickable { showResetConfirmDialog = true },
                    )
                }
            }
        }

        // ── 4. 网络与缓存 ──
        if (page == SettingsPage.Network) item("group-network") {
            val cacheScope = androidx.compose.runtime.rememberCoroutineScope()
            val cacheContainer = remember(context) {
                (context.applicationContext as? org.linuxdo.android.App)?.container
            }
            var clearingCache by remember { mutableStateOf(false) }
            SectionTitle("缓存与自愈")
            IosGroupCard {
                // 3.1 清理本地缓存
                IosRow(onClick = {
                    if (clearingCache) return@IosRow
                    clearingCache = true
                    org.linuxdo.android.ui.screen.stopActiveInlineMedia()
                    cacheScope.launch {
                        val updatedSize = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            if (cacheContainer != null) {
                                cacheContainer.clearLocalCaches()
                            } else {
                                runCatching {
                                    listOfNotNull(context.cacheDir, context.codeCacheDir, context.externalCacheDir).forEach { dir ->
                                        dir.deleteRecursively()
                                    }
                                }
                            }
                            calcCacheSize()
                        }
                        cacheSizeText = updatedSize
                        clearingCache = false
                        Toast.makeText(context, "已清理图片、视频与网络临时缓存，账号与已读状态不受影响", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    SettingIconBadge(bgColor = Color(0xFFFFF4E5)) {
                        SettingBroomIcon(tint = Color(0xFFFF9500))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "清理本地缓存",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "$cacheSizeText ›",
                        style = IosTheme.type.subheadline.copy(fontSize = 13.sp),
                        color = IosTheme.colors.secondaryLabel,
                    )
                }
                IosDivider()
                // 3.2 一键修复网络与会话
                IosRow(onClick = {
                    // 缓存大小在自愈结束（isSelfHealing 回落）后由页面级 LaunchedEffect 异步刷新。
                    if (!isSelfHealing) onSelfHealNetwork()
                }) {
                    SettingIconBadge(bgColor = Color(0xFFE8F5E9)) {
                        SettingSyncIcon(tint = Color(0xFF34C759))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "一键修复网络与会话",
                        style = IosTheme.type.body.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSelfHealing) {
                        IosActivityIndicator(diameter = 16.dp)
                    } else {
                        Text(
                            "自愈 ›",
                            style = IosTheme.type.subheadline.copy(fontSize = 13.sp),
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                }
            }
        }

        // ── 3. 关于与维护 ──
        if (page == null) item("group-about") {
            Spacer(Modifier.height(20.dp))
            IosGroupCard {
                // 3.1 版本信息与检查更新 (合并)
                IosRow(onClick = {
                    onCheckUpdate()
                    val now = System.currentTimeMillis()
                    if (now - lastDevClickTime > 2000L) {
                        devClickCount = 1
                    } else {
                        devClickCount++
                    }
                    lastDevClickTime = now
                    if (devClickCount >= 7) {
                        devOptionsUnlocked = !devOptionsUnlocked
                        prefs.edit().putBoolean("dev_options_enabled", devOptionsUnlocked).apply()
                        val msg = context.getString(if (devOptionsUnlocked) R.string.settings_dev_options_enabled else R.string.settings_dev_options_hidden)
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        devClickCount = 0
                    } else if (devClickCount >= 4) {
                        val remaining = 7 - devClickCount
                        Toast.makeText(context, context.getString(R.string.settings_dev_options_tap_more, remaining), Toast.LENGTH_SHORT).show()
                    }
                }) {
                    SettingIconBadge(bgColor = Color(0xFFE8F3FF)) {
                        SettingInfoIcon(tint = Color(0xFF007AFF))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(R.string.settings_version_info),
                        style = IosTheme.type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                        modifier = Modifier.weight(1f),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(IosTheme.colors.fieldBackground)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    "v${updateState.currentVersion}",
                                    style = IosTheme.type.caption.copy(fontSize = 12.sp),
                                    color = IosTheme.colors.secondaryLabel,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            if (updateState.updateInfo != null) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = 3.dp, y = (-3).dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFF3B30)),
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        if (updateState.manualChecking) {
                            IosActivityIndicator(diameter = 14.dp)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.settings_checking_update),
                                style = IosTheme.type.subheadline.copy(fontSize = 13.5.sp),
                                color = IosTheme.colors.secondaryLabel,
                            )
                        } else {
                            Text(
                                stringResource(if (updateState.updateInfo != null) R.string.settings_update_available else R.string.settings_up_to_date),
                                style = IosTheme.type.subheadline.copy(fontSize = 13.5.sp),
                                color = if (updateState.updateInfo != null) Color(0xFFFF3B30) else IosTheme.colors.secondaryLabel,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("›", color = IosTheme.colors.tertiaryLabel, style = IosTheme.type.title3)
                    }
                }

                if (devOptionsUnlocked) {
                    IosDivider()

                    // 3.3 开发者选项与诊断
                    SettingsEntryRow(
                        title = stringResource(R.string.settings_developer_options),
                        badgeColor = Color(0xFFF0F0F2),
                        onClick = onDiagnostics,
                    ) { SettingTerminalIcon(tint = Color(0xFF3A3A3C)) }
                }
            }
        }

        // ── 3.5 诊断日志一级入口：不依赖开发者选项，普通用户出问题可直接导出 ──
        if (page == null && exportDiagnosticsBundle != null) item("entries-diagnostics-export") {
            Spacer(Modifier.height(20.dp))
            IosGroupCard {
                SettingsEntryRow(
                    title = stringResource(R.string.settings_export_diagnostics),
                    badgeColor = Color(0xFFE8F8F5),
                    onClick = { showDiagnosticsExportDialog = true },
                ) { SettingExportLogIcon(tint = Color(0xFF00A884)) }
            }
        }

        // ── 4. 底部独立退出账号卡片 ──
        if (page == null) item("logout-card") {
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = IosMetrics.screenPadding)
                    .clip(RoundedCornerShape(14.dp))
                    .background(IosTheme.colors.card)
                    .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .clickable { showLogoutConfirmDialog = true }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    SettingLogoutIcon(tint = Color(0xFFFF3B30))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_logout),
                        style = IosTheme.type.body,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFF3B30),
                    )
                }
            }
            Spacer(Modifier.height(36.dp))
        }
    }

    // 语言切换：持久化后重建 Activity，所有字符串资源按新语言重新读取。
    if (showLanguageDialog) {
        val currentLanguage = AppLocale.storedLanguage(context)
        Dialog(onDismissRequest = { showLanguageDialog = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IosTheme.colors.card, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    stringResource(R.string.settings_language),
                    style = IosTheme.type.headline,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                listOf(
                    AppLocale.SYSTEM to R.string.settings_language_system,
                    AppLocale.ENGLISH to R.string.settings_language_english,
                    AppLocale.CHINESE to R.string.settings_language_chinese,
                ).forEach { (language, labelRes) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                showLanguageDialog = false
                                if (language != currentLanguage) {
                                    AppLocale.setLanguage(context, language)
                                    context.findHostActivity()?.recreate()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = language == currentLanguage,
                            onClick = null,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(labelRes), style = IosTheme.type.body)
                    }
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { showLanguageDialog = false }) {
                        Text(stringResource(R.string.common_cancel), color = IosTheme.colors.secondaryLabel)
                    }
                }
            }
        }
    }

    // 添加自定义节点对话框
    if (showAddServerDialog) {
        var newServerUrl by remember { mutableStateOf("") }
        var newServerName by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showAddServerDialog = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IosTheme.colors.card, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("添加自定义 DoH 节点", style = IosTheme.type.headline, fontWeight = FontWeight.SemiBold)
                Text("服务器 URL（必须以 https:// 开头）", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                BasicTextField(
                    value = newServerUrl,
                    onValueChange = { newServerUrl = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(IosTheme.colors.fieldBackground, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    singleLine = true,
                    textStyle = IosTheme.type.body.copy(color = IosTheme.colors.label),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    cursorBrush = SolidColor(IosTheme.colors.label),
                )
                Text("节点名称（可选）", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                BasicTextField(
                    value = newServerName,
                    onValueChange = { newServerName = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(IosTheme.colors.fieldBackground, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    singleLine = true,
                    textStyle = IosTheme.type.body.copy(color = IosTheme.colors.label),
                    cursorBrush = SolidColor(IosTheme.colors.label),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.TextButton(
                        onClick = { showAddServerDialog = false },
                        modifier = Modifier.weight(1f),
                    ) { Text("取消", color = IosTheme.colors.secondaryLabel) }
                    androidx.compose.material3.Button(
                        onClick = {
                            val url = newServerUrl.trim()
                            if (url.startsWith("https://")) {
                                onAddCustomDohServer(url, newServerName.trim().ifBlank { url })
                                showAddServerDialog = false
                            } else {
                                Toast.makeText(context, "URL 必须以 https:// 开头", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("添加") }
                }
            }
        }
    }

    // 编辑节点对话框
    editingServer?.let { server ->
        var editUrl by remember(server.id) { mutableStateOf(server.url) }
        var editName by remember(server.id) { mutableStateOf(server.name) }
        Dialog(onDismissRequest = { editingServer = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IosTheme.colors.card, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("编辑 DoH 节点", style = IosTheme.type.headline, fontWeight = FontWeight.SemiBold)
                Text("服务器 URL（必须以 https:// 开头）", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                BasicTextField(
                    value = editUrl,
                    onValueChange = { editUrl = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(IosTheme.colors.fieldBackground, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    singleLine = true,
                    textStyle = IosTheme.type.body.copy(color = IosTheme.colors.label),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    cursorBrush = SolidColor(IosTheme.colors.label),
                )
                Text("节点名称", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                BasicTextField(
                    value = editName,
                    onValueChange = { editName = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(IosTheme.colors.fieldBackground, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    singleLine = true,
                    textStyle = IosTheme.type.body.copy(color = IosTheme.colors.label),
                    cursorBrush = SolidColor(IosTheme.colors.label),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.TextButton(
                        onClick = { editingServer = null },
                        modifier = Modifier.weight(1f),
                    ) { Text("取消", color = IosTheme.colors.secondaryLabel) }
                    androidx.compose.material3.Button(
                        onClick = {
                            val url = editUrl.trim()
                            if (url.startsWith("https://")) {
                                onUpdateDohServer(server, url, editName.trim().ifBlank { url })
                                editingServer = null
                            } else {
                                Toast.makeText(context, "URL 必须以 https:// 开头", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("保存") }
                }
            }
        }
    }

    // 恢复默认预设确认对话框
    if (showResetConfirmDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            title = { Text("恢复默认预设") },
            text = { Text("确定要将 DoH 节点列表恢复为官方默认预设（始皇DoH、L站专属、自建备灾）吗？此操作将清除自定义节点与修改。") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        onResetDohServers()
                        showResetConfirmDialog = false
                    }
                ) {
                    Text("恢复默认", color = IosTheme.colors.accent)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showResetConfirmDialog = false }
                ) {
                    Text("取消")
                }
            },
        )
    }

    if (showDiagnosticsExportDialog && exportDiagnosticsBundle != null) {
        org.linuxdo.android.ui.screen.DiagnosticsExportDialog(
            exportBundle = exportDiagnosticsBundle,
            onDismiss = { showDiagnosticsExportDialog = false },
        )
    }

    if (showFloorNavigationDialog) {
        Dialog(onDismissRequest = { showFloorNavigationDialog = false }) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp, max = 340.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(IosTheme.colors.card)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("选楼方式", style = IosTheme.type.headline, fontWeight = FontWeight.Bold)
                Column(Modifier.selectableGroup()) {
                    listOf(false, true).forEach { useScrollbar ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .selectable(
                                    selected = showTopicScrollbar == useScrollbar,
                                    role = Role.RadioButton,
                                    onClick = {
                                        onShowTopicScrollbar(useScrollbar)
                                        showFloorNavigationDialog = false
                                    },
                                )
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = showTopicScrollbar == useScrollbar,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = IosTheme.colors.accent,
                                    unselectedColor = IosTheme.colors.secondaryLabel,
                                ),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (useScrollbar) "右侧滑动条" else "左下角浮窗",
                                    style = IosTheme.type.body,
                                )
                                Text(
                                    if (useScrollbar) "沿右侧滑动，松手跳转楼层" else "点击浮窗，可输入楼层或拖动选楼",
                                    style = IosTheme.type.caption,
                                    color = IosTheme.colors.secondaryLabel,
                                )
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { showFloorNavigationDialog = false },
                    modifier = Modifier.align(Alignment.End),
                ) { Text("取消", color = IosTheme.colors.accent) }
            }
        }
    }

    if (showSyncConfirmDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSyncConfirmDialog = false },
            title = { Text("开启阅读进度同步") },
            text = {
                Text(
                    "开启后将向服务端上报各楼层阅读进度与阅读时长（消除网页端未读小蓝点）。\n\n" +
                        "需要站点安全验证时会显示验证页，确认上报成功后回到当前话题。取消验证会暂停同步，可在设置中继续。\n\n" +
                        "话题访问记录不受此开关控制。"
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        showSyncConfirmDialog = false
                        onSyncReadProgress(true)
                    }
                ) {
                    Text("确认开启", color = IosTheme.colors.accent)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { showSyncConfirmDialog = false }
                ) {
                    Text("取消")
                }
            },
        )
    }

    if (showLogoutConfirmDialog) {
        LogoutConfirmDialog(
            onDismiss = { showLogoutConfirmDialog = false },
            onConfirm = {
                showLogoutConfirmDialog = false
                onLogout()
            },
        )
    }

    if (showSignatureSyncDialog) {
        Dialog(onDismissRequest = { showSignatureSyncDialog = false }) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp, max = 340.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(IosTheme.colors.card)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("用户签名（小尾巴）", style = IosTheme.type.headline, fontWeight = FontWeight.Bold)
                Text(
                    "当前网页端状态：${if (seeSignatures) "已开启" else "已关闭"}。\nAPP 严格遵循 linux.do 网页端「个人偏好 → 个人资料 → 启用签名」开关，并在登录、切换账号及关闭网页偏好页后低频同步，避免额外请求触发 429。",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.secondaryLabel,
                )
                if (!signatureSyncNotice.isNullOrBlank()) {
                    Text(
                        signatureSyncNotice,
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.accent,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(IosTheme.colors.accent.copy(alpha = 0.12f))
                            .clickable {
                                showSignatureSyncDialog = false
                                onOpenWebSignaturePreferences()
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "前往网页端开启或关闭 ›",
                            style = IosTheme.type.body,
                            fontWeight = FontWeight.SemiBold,
                            color = IosTheme.colors.accent,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(IosTheme.colors.groupedBackground)
                            .clickable(enabled = !signatureSyncBusy) { onSyncSeeSignatures() }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (signatureSyncBusy) "正在从网页端同步…" else "立即从网页端同步状态",
                            style = IosTheme.type.body,
                            color = if (signatureSyncBusy) IosTheme.colors.secondaryLabel else IosTheme.colors.label,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        "关闭",
                        style = IosTheme.type.body,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showSignatureSyncDialog = false }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }

    if (showAutoRefreshIntervalDialog) {
        Dialog(onDismissRequest = { showAutoRefreshIntervalDialog = false }) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp, max = 340.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(IosTheme.colors.card)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("新话题感知频率", style = IosTheme.type.headline, fontWeight = FontWeight.Bold)
                Text(
                    "停留在话题列表时只读 GET /latest.json 探测是否有新话题并在顶部提示。频率越高越及时，可按需测试 Cloudflare 影响。",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.secondaryLabel,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AutoRefreshInterval.entries.forEach { option ->
                        val isSelected = option == autoRefreshInterval
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) IosTheme.colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable {
                                    onAutoRefreshInterval(option)
                                    showAutoRefreshIntervalDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                option.label,
                                style = IosTheme.type.body,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) IosTheme.colors.accent else IosTheme.colors.label,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Text("✓", color = IosTheme.colors.accent, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNotificationScopeDialog) {
        Dialog(onDismissRequest = { showNotificationScopeDialog = false }) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp, max = 340.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(IosTheme.colors.card)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("通知推送范围", style = IosTheme.type.headline, fontWeight = FontWeight.Bold)
                Text(
                    "选择推送到系统状态栏的消息类型：",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.secondaryLabel,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    NotificationScope.entries.forEach { option ->
                        val isSelected = option == notificationScope
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) IosTheme.colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable {
                                    onNotificationScope(option)
                                    showNotificationScopeDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    option.label,
                                    style = IosTheme.type.body,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) IosTheme.colors.accent else IosTheme.colors.label,
                                )
                                Text(
                                    option.description,
                                    style = IosTheme.type.caption,
                                    color = IosTheme.colors.secondaryLabel,
                                )
                            }
                            if (isSelected) {
                                Text("✓", color = IosTheme.colors.accent, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTestPushLabDialog) {
        Dialog(onDismissRequest = { showTestPushLabDialog = false }) {
            Column(
                modifier = Modifier
                    .widthIn(min = 290.dp, max = 350.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(IosTheme.colors.card)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("🧪 推送与角标全场景实测", style = IosTheme.type.headline, fontWeight = FontWeight.Bold)
                Text(
                    "无需等待他人回复，直接重放账号最近一条真实通知，走完整后台网络拉取 + 单帖正文补全 + 桌面角标联动：",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.secondaryLabel,
                )

                // 场景 1：息屏浅睡实测 (20秒)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(IosTheme.colors.accent.copy(alpha = 0.10f))
                        .clickable {
                            showTestPushLabDialog = false
                            org.linuxdo.android.service.NotificationKeepAliveService.startShallowSleepTest(context)
                            Toast.makeText(
                                context,
                                "⚡ 已启动！请立即按电源键锁屏，20秒后将拉取真实通知并弹窗 (角标+1)",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        "1. 息屏浅睡实测 (20秒后触发)",
                        style = IosTheme.type.subheadline,
                        fontWeight = FontWeight.SemiBold,
                        color = IosTheme.colors.accent,
                    )
                    Text(
                        "点此按钮后请立即锁屏黑屏，验证浅睡期后台网络拉取、单帖正文展示与锁屏弹窗（角标 +1）",
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.secondaryLabel,
                    )
                }

                // 场景 2：Doze 闹钟穿透唤醒实测 (60秒)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFFF9500).copy(alpha = 0.12f))
                        .clickable {
                            showTestPushLabDialog = false
                            org.linuxdo.android.service.NotificationKeepAliveService.startDozeAlarmTest(context)
                            Toast.makeText(
                                context,
                                "⏰ 已切断长连接模拟深睡！请立即锁屏等待60秒，验证 Doze 闹钟穿透唤醒 (角标+1)",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        "2. Doze 闹钟穿透唤醒 (60秒后唤醒)",
                        style = IosTheme.type.subheadline,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFE67E22),
                    )
                    Text(
                        "立即断开长连接模拟深睡，60秒后由 AlarmManager + BroadcastReceiver 硬件唤醒拉取（角标 +1）",
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.secondaryLabel,
                    )
                }

                // 场景 3：亮屏抢跑实测
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF34C759).copy(alpha = 0.12f))
                        .clickable {
                            showTestPushLabDialog = false
                            org.linuxdo.android.service.NotificationKeepAliveService.startScreenOnRushTest(context)
                            Toast.makeText(
                                context,
                                "📱 已就绪！请锁屏等待5秒以上，再按电源键点亮锁屏界面（无需进App）观察秒弹",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        "3. 亮屏抢跑实测 (锁屏后点亮即弹)",
                        style = IosTheme.type.subheadline,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF28A745),
                    )
                    Text(
                        "锁屏黑屏 5 秒以上后按电源键点亮屏幕（无需解锁打开 App），验证亮屏广播秒级抢跑弹窗（角标 +1）",
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.secondaryLabel,
                    )
                }

                // 场景 4：退回桌面后台实测 (15秒)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF007AFF).copy(alpha = 0.12f))
                        .clickable {
                            showTestPushLabDialog = false
                            org.linuxdo.android.service.NotificationKeepAliveService.startBackgroundMinimizeTest(context)
                            Toast.makeText(
                                context,
                                "📱 已启动！请立即按 Home 键退回桌面，15秒后将自动弹窗 (角标+1)",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        "4. 退回桌面后台实测 (15秒后弹窗)",
                        style = IosTheme.type.subheadline,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF007AFF),
                    )
                    Text(
                        "点此按钮后按 Home 键将 App 最小化退回桌面（屏幕保持亮着），验证最小化后台轮询与弹窗（角标 +1）",
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.secondaryLabel,
                    )
                }

                // 场景 4：桌面角标实测操作行。
                // 只驱动角标真相源 lastBadgeCount 与厂商桌面接口，**不写模拟未读数**——
                // 否则人造数字会被 refreshUnread 当成真实未读累加进铃铛，且只能一条条点掉。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(IosTheme.colors.accent.copy(alpha = 0.12f))
                            .clickable {
                                val store = (context.applicationContext as? org.linuxdo.android.App)?.container?.sessionStore
                                    ?: org.linuxdo.android.data.SessionStore(context.applicationContext)
                                store.setTestSimulatedUnreadCount(0)
                                val nextBadge = store.incrementLastBadgeCount().coerceAtLeast(1)
                                store.setBadgeTestHoldUntil(System.currentTimeMillis() + BADGE_TEST_HOLD_MILLIS)
                                NotificationHelper.showNotification(
                                    context = context,
                                    notificationId = System.currentTimeMillis() % 1_000_000L,
                                    title = "[角标实测] 桌面未读角标 +1",
                                    content = "已请求将角标更新为 $nextBadge，请返回桌面确认显示结果；诊断详情见开发者选项日志",
                                    badgeCount = nextBadge,
                                )
                                NotificationHelper.updateBadgeCount(context, nextBadge, source = "实测+1", force = true)
                                NotificationHelper.recordDiagnosticSnapshot(context)
                                Toast.makeText(context, "已请求角标 $nextBadge，3 分钟内桌面保持该数字；日志已记录", Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("角标 +1", style = IosTheme.type.caption, fontWeight = FontWeight.SemiBold, color = IosTheme.colors.accent)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(IosTheme.colors.fieldBackground)
                            .clickable {
                                val store = (context.applicationContext as? org.linuxdo.android.App)?.container?.sessionStore
                                    ?: org.linuxdo.android.data.SessionStore(context.applicationContext)
                                store.setTestSimulatedUnreadCount(0)
                                val nextBadge = (store.getLastBadgeCount() - 1).coerceAtLeast(0)
                                store.setLastBadgeCount(nextBadge, force = true)
                                store.setBadgeTestHoldUntil(System.currentTimeMillis() + BADGE_TEST_HOLD_MILLIS)
                                NotificationHelper.updateBadgeCount(context, nextBadge, source = "实测已读-1", force = true)
                                NotificationHelper.recordDiagnosticSnapshot(context)
                                Toast.makeText(context, "已请求更新角标为 $nextBadge，日志已记录", Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("已读 -1", style = IosTheme.type.caption, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFF2D55).copy(alpha = 0.12f))
                            .clickable {
                                val store = (context.applicationContext as? org.linuxdo.android.App)?.container?.sessionStore
                                    ?: org.linuxdo.android.data.SessionStore(context.applicationContext)
                                store.setTestSimulatedUnreadCount(0)
                                store.setLastBadgeCount(99, force = true)
                                store.setBadgeTestHoldUntil(System.currentTimeMillis() + BADGE_TEST_HOLD_MILLIS)
                                NotificationHelper.showNotification(
                                    context = context,
                                    notificationId = System.currentTimeMillis() % 1_000_000L,
                                    title = "[角标实测] 桌面角标强制设为 99",
                                    content = "已向荣耀/华为桌面提交角标 99，请按 Home 键返回桌面确认；如未显示请检查荣耀系统【数字角标】设置",
                                    badgeCount = 99,
                                )
                                NotificationHelper.updateBadgeCount(context, 99, source = "实测强设99", force = true)
                                NotificationHelper.recordDiagnosticSnapshot(context)
                                Toast.makeText(context, "已向桌面提交角标 99，请按 Home 键查看；3 分钟后自动恢复真实未读", Toast.LENGTH_LONG).show()
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("设为 99", style = IosTheme.type.caption, fontWeight = FontWeight.Bold, color = Color(0xFFFF2D55))
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(IosTheme.colors.fieldBackground)
                            .clickable {
                                val store = (context.applicationContext as? org.linuxdo.android.App)?.container?.sessionStore
                                    ?: org.linuxdo.android.data.SessionStore(context.applicationContext)
                                // 解除锁定并清掉模拟未读，让下一轮 refreshUnread 立刻校准回真实未读。
                                store.setBadgeTestHoldUntil(0L)
                                store.setTestSimulatedUnreadCount(0)
                                store.setLastBadgeCount(0, force = true)
                                NotificationHelper.updateBadgeCount(context, 0, source = "实测归零", force = true)
                                NotificationHelper.recordDiagnosticSnapshot(context)
                                Toast.makeText(context, "已清除角标与实测锁定，未读数将恢复为真实值", Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("角标归零", style = IosTheme.type.caption, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** 一张分组卡片拆到多个 LazyColumn item 时各段的位置：只有首段与末段带圆角，拼接后与 [IosGroupCard] 一致。 */
private enum class CardSegment { Top, Middle, Bottom, Single }

@Composable
private fun IosGroupCardSegment(
    segment: CardSegment,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val corner = IosMetrics.cardCorner
    val shape = when (segment) {
        CardSegment.Top -> RoundedCornerShape(topStart = corner, topEnd = corner)
        CardSegment.Middle -> androidx.compose.ui.graphics.RectangleShape
        CardSegment.Bottom -> RoundedCornerShape(bottomStart = corner, bottomEnd = corner)
        CardSegment.Single -> RoundedCornerShape(corner)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = IosMetrics.screenPadding)
            .clip(shape)
            .background(IosTheme.colors.card),
        content = content,
    )
}

@Composable
private fun SettingIconBadge(
    bgColor: Color,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** 设置首页的品目行：只放图标、名称与当前状态，点击进入子页。 */
@Composable
private fun SettingsEntryRow(
    title: String,
    badgeColor: Color,
    onClick: () -> Unit,
    value: String? = null,
    icon: @Composable () -> Unit,
) {
    IosRow(onClick = onClick) {
        SettingIconBadge(bgColor = badgeColor, content = icon)
        Spacer(Modifier.width(12.dp))
        Text(title, style = IosTheme.type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
        if (value != null) {
            Text(value, style = IosTheme.type.subheadline.copy(fontSize = 13.5.sp), color = IosTheme.colors.secondaryLabel)
            Spacer(Modifier.width(8.dp))
        }
        Text("›", color = IosTheme.colors.tertiaryLabel, style = IosTheme.type.title3)
    }
}

@Composable
private fun SettingAppearanceIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 半实心圆：浅色 / 深色主题
            drawCircle(tint, radius = 8.5f, center = Offset(12f, 12f), style = Stroke(2f))
            drawArc(tint, startAngle = -90f, sweepAngle = 180f, useCenter = true, topLeft = Offset(3.5f, 3.5f), size = Size(17f, 17f))
        }
    }
}

@Composable
private fun SettingBookIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val book = Path().apply {
                moveTo(12f, 6.5f)
                cubicTo(10f, 5f, 6.5f, 4.5f, 3f, 5f)
                lineTo(3f, 18.5f)
                cubicTo(6.5f, 18f, 10f, 18.5f, 12f, 20f)
                cubicTo(14f, 18.5f, 17.5f, 18f, 21f, 18.5f)
                lineTo(21f, 5f)
                cubicTo(17.5f, 4.5f, 14f, 5f, 12f, 6.5f)
                close()
            }
            drawPath(book, tint, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(12f, 6.5f), Offset(12f, 20f), strokeWidth = 2f)
        }
    }
}

@Composable
private fun SettingPictureIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawRoundRect(
                color = tint,
                topLeft = Offset(3f, 4f),
                size = Size(18f, 16f),
                cornerRadius = CornerRadius(3f, 3f),
                style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawCircle(tint, radius = 1.5f, center = Offset(8f, 9f))
            val mountain = Path().apply {
                moveTo(3f, 17f)
                lineTo(9f, 11f)
                lineTo(14f, 16f)
                lineTo(17f, 13f)
                lineTo(21f, 17f)
            }
            drawPath(mountain, tint, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun SettingBellIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val bell = Path().apply {
                moveTo(5f, 17f); lineTo(7f, 14f); lineTo(7f, 9f)
                cubicTo(7f, 2.5f, 17f, 2.5f, 17f, 9f)
                lineTo(17f, 14f); lineTo(19f, 17f); close()
            }
            drawPath(bell, tint, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(tint, radius = 1.8f, center = Offset(12f, 20f))
        }
    }
}

@Composable
private fun SettingFloatingBallIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawCircle(tint, radius = 8.5f, center = Offset(12f, 12f), style = Stroke(2.2f))
            drawCircle(tint, radius = 3.5f, center = Offset(12f, 12f))
        }
    }
}

@Composable
private fun SettingUnreadDotIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawRoundRect(
                color = tint,
                topLeft = Offset(3f, 5f),
                size = androidx.compose.ui.geometry.Size(14f, 12f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f),
                style = Stroke(2f),
            )
            drawLine(tint, Offset(6.5f, 9.5f), Offset(13.5f, 9.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            drawLine(tint, Offset(6.5f, 13f), Offset(11f, 13f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            drawCircle(tint, radius = 3.8f, center = Offset(18.5f, 6.5f))
        }
    }
}

@Composable
private fun SettingTreeIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 组织架构树/分支树
            drawRoundRect(tint, Offset(9.5f, 3f), androidx.compose.ui.geometry.Size(5f, 5f), androidx.compose.ui.geometry.CornerRadius(1.2f, 1.2f))
            drawLine(tint, Offset(12f, 8f), Offset(12f, 13f), strokeWidth = 2f)
            drawLine(tint, Offset(6f, 13f), Offset(18f, 13f), strokeWidth = 2f)
            drawLine(tint, Offset(6f, 13f), Offset(6f, 16f), strokeWidth = 2f)
            drawLine(tint, Offset(18f, 13f), Offset(18f, 16f), strokeWidth = 2f)
            drawRoundRect(tint, Offset(3.5f, 16f), androidx.compose.ui.geometry.Size(5f, 5f), androidx.compose.ui.geometry.CornerRadius(1.2f, 1.2f))
            drawRoundRect(tint, Offset(15.5f, 16f), androidx.compose.ui.geometry.Size(5f, 5f), androidx.compose.ui.geometry.CornerRadius(1.2f, 1.2f))
        }
    }
}

@Composable
private fun SettingBatteryIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawRoundRect(tint, Offset(3f, 7f), androidx.compose.ui.geometry.Size(15f, 10f), androidx.compose.ui.geometry.CornerRadius(2f, 2f), style = Stroke(2f))
            drawRoundRect(tint, Offset(18f, 10f), androidx.compose.ui.geometry.Size(2.5f, 4f), androidx.compose.ui.geometry.CornerRadius(1f, 1f))
            val bolt = Path().apply {
                moveTo(11.5f, 9f); lineTo(8.5f, 12f); lineTo(11f, 12f); lineTo(9.5f, 15f); lineTo(13.5f, 11.5f); lineTo(11f, 11.5f); close()
            }
            drawPath(bolt, tint)
        }
    }
}

@Composable
private fun SettingRocketIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val rocket = Path().apply {
                moveTo(14.5f, 2.5f)
                cubicTo(11f, 3.5f, 7.5f, 7f, 6.5f, 10.5f)
                lineTo(4f, 13f); lineTo(7.5f, 14f); lineTo(8.5f, 17.5f)
                lineTo(11f, 15f)
                cubicTo(14.5f, 14f, 18f, 10.5f, 19f, 7f)
                lineTo(14.5f, 2.5f); close()
            }
            drawPath(rocket, tint)
            drawCircle(Color.White, radius = 1.8f, center = Offset(13.5f, 8f))
        }
    }
}

@Composable
private fun SettingClockIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawCircle(tint, radius = 8.5f, center = Offset(12f, 12f), style = Stroke(2f))
            drawLine(tint, Offset(12f, 7.5f), Offset(12f, 12f), strokeWidth = 2f, cap = StrokeCap.Round)
            drawLine(tint, Offset(12f, 12f), Offset(15.5f, 12f), strokeWidth = 2f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun SettingBroomIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val brush = Path().apply {
                moveTo(16f, 3f); lineTo(20f, 7f); lineTo(14f, 13f); lineTo(10f, 9f); close()
                moveTo(9f, 10f); lineTo(13f, 14f); lineTo(9f, 19f); lineTo(4f, 19f); lineTo(4f, 14f); close()
            }
            drawPath(brush, tint)
        }
    }
}

@Composable
private fun SettingGlassIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 两层错位的圆角玻璃片，前片半透明
            drawRoundRect(tint.copy(alpha = 0.35f), topLeft = Offset(3f, 3f), size = Size(13f, 13f), cornerRadius = CornerRadius(3f, 3f))
            drawRoundRect(tint, topLeft = Offset(8f, 8f), size = Size(13f, 13f), cornerRadius = CornerRadius(3f, 3f), style = Stroke(1.8f))
            drawLine(tint, Offset(11f, 15f), Offset(14f, 12f), strokeWidth = 1.6f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun SettingSplitPaneIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 圆角屏幕 + 偏左的竖向分隔：左右分栏
            drawRoundRect(tint, topLeft = Offset(3f, 5f), size = Size(18f, 14f), cornerRadius = CornerRadius(2.5f, 2.5f), style = Stroke(1.8f))
            drawLine(tint, Offset(10f, 5.5f), Offset(10f, 18.5f), strokeWidth = 1.8f)
            drawLine(tint, Offset(5.5f, 9f), Offset(8f, 9f), strokeWidth = 1.4f, cap = StrokeCap.Round)
            drawLine(tint, Offset(5.5f, 12f), Offset(8f, 12f), strokeWidth = 1.4f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun SettingLauncherGridIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 2x2 圆角方块：桌面图标与快捷入口
            listOf(Offset(4f, 4f), Offset(13f, 4f), Offset(4f, 13f)).forEach { topLeft ->
                drawRoundRect(tint, topLeft = topLeft, size = Size(7f, 7f), cornerRadius = CornerRadius(2f, 2f), style = Stroke(1.8f))
            }
            drawRoundRect(tint, topLeft = Offset(13f, 13f), size = Size(7f, 7f), cornerRadius = CornerRadius(2f, 2f))
        }
    }
}

/** 设置页里的快捷入口徽章：与桌面实际图标同一底色和图形。 */
@Composable
private fun LauncherShortcutSettingBadge(action: LauncherShortcutAction) {
    val (background, glyph) = remember(action) { org.linuxdo.android.service.LauncherShortcuts.iconStyle(action) }
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(background)),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, fontSize = 16.sp)
    }
}

@Composable
private fun SettingExportLogIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 折角文档 + 向下箭头：导出日志文件
            val doc = Path().apply {
                moveTo(14f, 3f); lineTo(6f, 3f)
                cubicTo(5f, 3f, 4.5f, 3.5f, 4.5f, 4.5f)
                lineTo(4.5f, 19.5f)
                cubicTo(4.5f, 20.5f, 5f, 21f, 6f, 21f)
                lineTo(18f, 21f)
                cubicTo(19f, 21f, 19.5f, 20.5f, 19.5f, 19.5f)
                lineTo(19.5f, 8.5f); close()
                moveTo(14f, 3f); lineTo(14f, 8.5f); lineTo(19.5f, 8.5f)
            }
            drawPath(doc, tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, Offset(12f, 11f), Offset(12f, 17.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            val arrow = Path().apply { moveTo(9.2f, 14.8f); lineTo(12f, 17.6f); lineTo(14.8f, 14.8f) }
            drawPath(arrow, tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun SettingLanguageIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 地球仪：外圈 + 经纬线
            drawCircle(tint, radius = 8.5f, center = Offset(12f, 12f), style = Stroke(2f))
            drawLine(tint, Offset(3.5f, 12f), Offset(20.5f, 12f), strokeWidth = 1.6f)
            drawArc(tint, startAngle = -90f, sweepAngle = 180f, useCenter = false, topLeft = Offset(7.5f, 3.5f), size = Size(9f, 17f), style = Stroke(1.6f))
            drawArc(tint, startAngle = 90f, sweepAngle = 180f, useCenter = false, topLeft = Offset(7.5f, 3.5f), size = Size(9f, 17f), style = Stroke(1.6f))
        }
    }
}

@Composable
private fun SettingInfoIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawCircle(tint, radius = 8.5f, center = Offset(12f, 12f), style = Stroke(2f))
            drawCircle(tint, radius = 1.2f, center = Offset(12f, 8f))
            drawLine(tint, Offset(12f, 11f), Offset(12f, 16f), strokeWidth = 2.2f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun SettingDohIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 盾牌形状：代表 DNS 安全保护
            val shield = Path().apply {
                moveTo(12f, 3f)
                lineTo(4f, 6.5f)
                lineTo(4f, 12f)
                cubicTo(4f, 16.5f, 7.5f, 20f, 12f, 21f)
                cubicTo(16.5f, 20f, 20f, 16.5f, 20f, 12f)
                lineTo(20f, 6.5f)
                close()
            }
            drawPath(shield, tint, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            // 内部勾：表示已验证
            val check = Path().apply {
                moveTo(9f, 12f); lineTo(11f, 14f); lineTo(15f, 10f)
            }
            drawPath(check, tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun DohGearIcon(tint: Color = Color(0xFF007AFF), modifier: Modifier = Modifier) {
    Canvas(modifier.size(15.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerR = size.width * 0.46f
        val innerR = size.width * 0.35f
        val holeR = size.width * 0.16f
        val teeth = 6
        val path = Path()
        for (i in 0 until teeth * 2) {
            val angle = (i * 360f / (teeth * 2)) * (Math.PI / 180.0)
            val r = if (i % 2 == 0) outerR else innerR
            val x = cx + (r * Math.cos(angle)).toFloat()
            val y = cy + (r * Math.sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color = tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color = tint, radius = holeR, center = Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.6.dp.toPx()))
    }
}

@Composable
private fun DohTrashIcon(tint: Color = Color(0xFFFF3B30), modifier: Modifier = Modifier) {
    Canvas(modifier.size(15.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.6.dp.toPx()

        // 盖子横线
        val lidY = h * 0.28f
        drawLine(color = tint, start = Offset(w * 0.16f, lidY), end = Offset(w * 0.84f, lidY), strokeWidth = stroke, cap = StrokeCap.Round)
        // 提手
        val handlePath = Path().apply {
            moveTo(w * 0.38f, lidY)
            lineTo(w * 0.38f, h * 0.14f)
            lineTo(w * 0.62f, h * 0.14f)
            lineTo(w * 0.62f, lidY)
        }
        drawPath(handlePath, color = tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // 桶身外框（微倒梯形）
        val bodyPath = Path().apply {
            moveTo(w * 0.24f, lidY + stroke * 0.8f)
            lineTo(w * 0.28f, h * 0.88f)
            lineTo(w * 0.72f, h * 0.88f)
            lineTo(w * 0.76f, lidY + stroke * 0.8f)
        }
        drawPath(bodyPath, color = tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // 桶身内 2 条竖纹
        drawLine(color = tint, start = Offset(w * 0.42f, lidY + h * 0.18f), end = Offset(w * 0.42f, h * 0.76f), strokeWidth = stroke * 0.8f, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.58f, lidY + h * 0.18f), end = Offset(w * 0.58f, h * 0.76f), strokeWidth = stroke * 0.8f, cap = StrokeCap.Round)
    }
}

@Composable
private fun SettingSyncIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawArc(tint, startAngle = 30f, sweepAngle = 200f, useCenter = false, topLeft = Offset(4f, 4f), size = androidx.compose.ui.geometry.Size(16f, 16f), style = Stroke(2.2f, cap = StrokeCap.Round))
            drawArc(tint, startAngle = 210f, sweepAngle = 200f, useCenter = false, topLeft = Offset(4f, 4f), size = androidx.compose.ui.geometry.Size(16f, 16f), style = Stroke(2.2f, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun SettingTerminalIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val chevron = Path().apply {
                moveTo(6f, 7f); lineTo(11f, 12f); lineTo(6f, 17f)
            }
            drawPath(chevron, tint, style = Stroke(2.4f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            drawLine(tint, Offset(13f, 17f), Offset(19f, 17f), strokeWidth = 2.4f, cap = StrokeCap.Round)
        }
    }
}

/** 退出账号确认对话框：与帖子/评论管理弹框风格完全一致（卡片居中、18dp圆角、加粗标题、双胶囊按钮） */
@Composable
private fun LogoutConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    title: String = "确认退出当前账号？",
    subtitle: String = "退出后需要重新输入账号密码登录",
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 340.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(IosTheme.colors.card)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    style = IosTheme.type.headline,
                    fontWeight = FontWeight.Bold,
                    color = IosTheme.colors.label,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (IosTheme.colors.isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7))
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "取消",
                        style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                        color = IosTheme.colors.label,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFFF3B30))
                        .clickable {
                            onDismiss()
                            onConfirm()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SettingLogoutIcon(tint = Color.White)
                        Text(
                            text = "退出",
                            style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingClipboardIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.8f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            drawRoundRect(
                color = tint,
                topLeft = Offset(5f, 4f),
                size = androidx.compose.ui.geometry.Size(14f, 17f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5f, 2.5f),
                style = stroke
            )
            drawRoundRect(
                color = tint,
                topLeft = Offset(9f, 2.5f),
                size = androidx.compose.ui.geometry.Size(6f, 3.5f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.2f, 1.2f),
                style = stroke
            )
            drawLine(tint, Offset(8f, 10f), Offset(16f, 10f), strokeWidth = 1.6f, cap = StrokeCap.Round)
            drawLine(tint, Offset(8f, 13.5f), Offset(16f, 13.5f), strokeWidth = 1.6f, cap = StrokeCap.Round)
            drawLine(tint, Offset(8f, 17f), Offset(13f, 17f), strokeWidth = 1.6f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun SettingLogoutIcon(tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            // 登出图标: 左边方框开口 + 向右箭头
            val door = Path().apply {
                moveTo(13f, 4f)
                lineTo(5f, 4f)
                cubicTo(4f, 4f, 3f, 5f, 3f, 6f)
                lineTo(3f, 18f)
                cubicTo(3f, 19f, 4f, 20f, 5f, 20f)
                lineTo(13f, 20f)
            }
            drawPath(door, tint, style = Stroke(2.2f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            drawLine(tint, Offset(9f, 12f), Offset(20f, 12f), strokeWidth = 2.2f, cap = StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(16f, 8f); lineTo(20f, 12f); lineTo(16f, 16f)
            }
            drawPath(arrow, tint, style = Stroke(2.2f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
}

@Composable
fun UpdateDialog(
    currentVersion: String,
    info: UpdateInfo,
    stage: ApkUpdateStage,
    downloadedBytes: Long,
    totalBytes: Long,
    errorMessage: String?,
    pendingConfirmIntent: Intent? = null,
    onConfirmIntentLaunched: () -> Unit = {},
    onConfirmIntentLaunchFailed: () -> Unit = {},
    onStartDownload: () -> Unit,
    onRetryInstall: () -> Unit = onStartDownload,
    onRetryAfterPermission: () -> Unit,
    onCancelDownload: () -> Unit,
    onDismiss: (ignoreThisVersion: Boolean) -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(pendingConfirmIntent) {
        val confirmIntent = pendingConfirmIntent ?: return@LaunchedEffect
        onConfirmIntentLaunched()
        val hostActivity = context.findHostActivity()
        val launched = runCatching {
            if (hostActivity != null) {
                hostActivity.startActivity(confirmIntent)
            } else {
                val flagged = Intent(confirmIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(flagged)
            }
            true
        }.getOrDefault(false)
        if (!launched) {
            onConfirmIntentLaunchFailed()
        }
    }
    // 仅在下载或校验阶段锁定对话框，避免因系统安装确认页被划掉而卡死界面。
    val busy = stage == ApkUpdateStage.Downloading ||
        stage == ApkUpdateStage.Verifying
    val closable = !info.mandatory && !busy
    Dialog(
        onDismissRequest = { if (closable) onDismiss(false) },
        properties = DialogProperties(
            dismissOnBackPress = closable,
            dismissOnClickOutside = closable,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(IosTheme.colors.card)
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (info.mandatory) {
                                IosTheme.colors.destructive.copy(alpha = 0.14f)
                            } else {
                                IosTheme.colors.accent.copy(alpha = 0.14f)
                            },
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = if (info.mandatory) "必升版本" else "发现新版本",
                        style = IosTheme.type.footnote,
                        color = if (info.mandatory) IosTheme.colors.destructive else IosTheme.colors.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "v$currentVersion → v${info.latestVersion}",
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.secondaryLabel,
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = info.title,
                style = IosTheme.type.title3,
                color = IosTheme.colors.label,
            )

            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp, max = 220.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(IosTheme.colors.fieldBackground)
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = info.changelog,
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.label,
                    lineHeight = 19.sp,
                )
            }

            if (info.mandatory) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "当前版本包含关键协议或安全更新，请升级至最新版本后继续使用。",
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.destructive,
                )
            }

            Spacer(Modifier.height(16.dp))

            // 授权页返回后自动续下，不用用户再点一次升级。
            val installPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult(),
            ) { onRetryAfterPermission() }

            when (stage) {
                ApkUpdateStage.Downloading, ApkUpdateStage.Verifying -> {
                    val fraction = if (totalBytes > 0L) {
                        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Text(
                        text = when {
                            stage == ApkUpdateStage.Verifying -> "正在校验安装包…"
                            totalBytes > 0L ->
                                "正在下载 ${(fraction * 100).toInt()}%　${formatUpdateBytes(downloadedBytes)} / ${formatUpdateBytes(totalBytes)}"
                            else -> "正在下载　${formatUpdateBytes(downloadedBytes)}"
                        },
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(IosTheme.colors.fieldBackground),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(IosTheme.colors.accent),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onCancelDownload() }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "取消下载",
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                }

                ApkUpdateStage.Installing -> {
                    Text(
                        text = "已提交系统安装程序，请在系统弹窗中确认安装。",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    Spacer(Modifier.height(10.dp))
                    UpdateSecondaryAction(text = "未弹出安装窗？点击重试安装") {
                        onRetryInstall()
                    }
                    Spacer(Modifier.height(8.dp))
                    UpdateBrowserFallbackSection(info = info, context = context)
                }

                ApkUpdateStage.AwaitingPermission -> {
                    Text(
                        text = "系统需要你允许本应用「安装未知应用」。开启后会自动继续下载并安装。",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    Spacer(Modifier.height(12.dp))
                    UpdatePrimaryAction(text = "前往开启授权") {
                        val intent = ApkUpdateInstaller.unknownSourceSettingsIntent(context)
                        if (intent != null) {
                            runCatching { installPermissionLauncher.launch(intent) }
                                .onFailure { NotificationHelper.openAppDetailsSettings(context) }
                        } else {
                            NotificationHelper.openAppDetailsSettings(context)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    UpdateBrowserFallbackSection(info = info, context = context)
                }

                else -> {
                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage,
                            style = IosTheme.type.footnote,
                            color = IosTheme.colors.destructive,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    UpdatePrimaryAction(
                        text = if (stage == ApkUpdateStage.Failed) {
                            "重试下载 (v${info.latestVersion})"
                        } else {
                            "立即升级 (v${info.latestVersion})"
                        },
                        onClick = onStartDownload,
                    )
                    if (stage == ApkUpdateStage.Failed) {
                        Spacer(Modifier.height(10.dp))
                        UpdateBrowserFallbackSection(info = info, context = context)
                    }
                }
            }

            if (closable) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onDismiss(true) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "忽略此版本",
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onDismiss(false) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "稍后提醒",
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.accent,
                        )
                    }
                }
            }
        }
    }
}

/** 升级对话框的主操作按钮。 */
@Composable
private fun UpdatePrimaryAction(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(IosTheme.colors.accent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = IosTheme.type.body,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** 升级对话框的次要操作，用于浏览器兜底或重新唤起安装等退路。 */
@Composable
private fun UpdateSecondaryAction(
    text: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(IosTheme.colors.fieldBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = IosTheme.type.footnote,
            fontWeight = FontWeight.Medium,
            color = IosTheme.colors.accent,
        )
    }
}

/** 浏览器兜底与 Release 页面入口，并提示部分机型浏览器直装限制的解决办法。 */
@Composable
private fun UpdateBrowserFallbackSection(
    info: UpdateInfo,
    context: Context,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UpdateSecondaryAction(
            text = "改用浏览器下载",
            modifier = Modifier.weight(1f),
        ) {
            openInDefaultBrowser(context, info.downloadUrl)
        }
        UpdateSecondaryAction(
            text = "前往 Release 页面",
            modifier = Modifier.weight(1f),
        ) {
            openInDefaultBrowser(context, info.releasePageUrl)
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text = "浏览器内直接安装提示「缺乏开发者证书」，请打开系统「文件管理」→「下载」找到安装包安装。",
        style = IosTheme.type.caption,
        color = IosTheme.colors.secondaryLabel,
        lineHeight = 17.sp,
    )
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/** 下载进度用的字节展示：不足 1 MB 时用 KB，避免一直停在 0.0 MB。 */
private fun formatUpdateBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 1.0) {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}

/**
 * 优先调用系统设置中的“默认浏览器”打开升级链接，避免被装有特定下载接管过滤器的第三方应用（如某些下载器）误拦截。
 */
fun openInDefaultBrowser(context: android.content.Context, url: String) {
    val uri = Uri.parse(url)
    // 1. 构造一个纯网页意图，向系统 PackageManager 查询系统设置中指定的真正“默认浏览器”
    val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://linux.do")).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }
    val defaultBrowserPkg = runCatching {
        context.packageManager
            .resolveActivity(probeIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != "android" && it != "com.google.android.packageinstaller" }
    }.getOrNull()

    val targetIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!defaultBrowserPkg.isNullOrBlank()) {
            setPackage(defaultBrowserPkg)
        }
    }
    val launched = runCatching {
        context.startActivity(targetIntent)
        true
    }.getOrDefault(false)

    if (!launched) {
        // 兜底：若指定包名启动失败，移除包名并使用通用选择器唤起
        runCatching {
            val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }
}

@Composable
fun UnreadBell(count: Int, onClick: () -> Unit) {
    val iconColor = IosTheme.colors.secondaryLabel
    Box(Modifier.size(44.dp).semantics { contentDescription = "通知，${count}条回复或私信未读" }
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(22.dp)) {
            scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                val bell = Path().apply {
                    moveTo(5f, 17f); lineTo(7f, 14f); lineTo(7f, 9f)
                    cubicTo(7f, 2f, 17f, 2f, 17f, 9f)
                    lineTo(17f, 14f); lineTo(19f, 17f); close()
                }
                drawPath(bell, iconColor, style = Stroke(1.7f))
                drawArc(iconColor, 0f, 180f, false, Offset(10f, 18f), androidx.compose.ui.geometry.Size(4f, 3f), style = Stroke(1.7f))
            }
        }
        if (count > 0) Text(if (count > 99) "99+" else count.toString(), color = Color.White,
            fontSize = 10.sp, lineHeight = 12.sp,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = 2.dp)
                .background(Color(0xFFFF3B30), RoundedCornerShape(20.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
    }
}

/** 登录/验证页顶部的说明条;WebView 本体由 AppShell 抬到它下方显示。 */
@Composable
fun WebTopBar(
    screen: Screen,
    onCancel: () -> Unit = {},
    onRetry: () -> Unit = {},
    retryEnabled: Boolean = true,
    retryRemainingSeconds: Long = 0L,
) {
    val accent = IosTheme.colors.accent
    Box(
        Modifier
            .fillMaxWidth()
            .height(IosMetrics.navBarHeight)
            .background(IosTheme.colors.card),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            VerifyShieldCanvasIcon(color = accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                text = if (screen == Screen.Login) "登录 linux.do" else "安全验证",
                style = IosTheme.type.navTitle,
                color = IosTheme.colors.label,
            )
        }
        androidx.compose.material3.TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.CenterStart)) {
            Text("返回", fontSize = 15.sp, color = accent)
        }
        androidx.compose.material3.TextButton(
            onClick = onRetry,
            enabled = retryEnabled,
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            Text(
                text = if (!retryEnabled && retryRemainingSeconds > 0L) "重试(${retryRemainingSeconds}s)" else "重试",
                fontSize = 15.sp,
                color = if (retryEnabled) accent else IosTheme.colors.secondaryLabel,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(IosTheme.colors.separator.copy(alpha = 0.5f)),
        )
    }
}

/** 开发者选项「复制当前日志」一次复制的最新行数（来自日志文件，文件裁剪后保留约 2000 行）。 */
private const val DIAGNOSTICS_COPY_LINES = 1_000

/**
 * 开发者选项。承接原型界面的全部调试能力:双路径切换、自动刷新、会话诊断与日志。
 * 这些是排查 Cloudflare 与会话保持问题的主要手段,所以界面改版时只换位置、不削功能。
 */
@Composable
fun DiagnosticsScreen(state: UiState, viewModel: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val stats by viewModel.diagnostics.stats.collectAsStateWithLifecycle()
    val lines by viewModel.diagnostics.lines.collectAsStateWithLifecycle()
    val turnstileSitekey by viewModel.turnstileSitekeySummary.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.refreshTurnstileSitekeySummary()
    }
    val savedAt = if (state.cookieSavedAt == 0L) {
        "-"
    } else {
        DateFormat.getDateTimeInstance().format(Date(state.cookieSavedAt))
    }
    var zeroDohPocReport by remember { mutableStateOf<String?>(null) }
    var zeroDohPocRunning by remember { mutableStateOf(false) }
    var cfDiagnosticMode by remember { mutableStateOf<CfDiagnosticMode?>(null) }
    var cfDiagnosticReports by remember { mutableStateOf<Map<CfDiagnosticMode, String>>(emptyMap()) }
    val zeroDohPocScope = androidx.compose.runtime.rememberCoroutineScope()
    val crashReport = remember { viewModel.diagnostics.readCrashLog() }
    var showCrashDialog by remember { mutableStateOf(false) }
    var crashDismissed by remember { mutableStateOf(false) }

    IosLargeTitleScaffold(title = "开发者选项", onBack = onBack) {
        if (!crashReport.isNullOrBlank() && !crashDismissed) {
            item(key = "crash-report-card") {
                SectionTitle("异常记录")
                IosGroupCard {
                    IosRow {
                        SettingIconBadge(bgColor = Color(0xFFFFE5E5)) {
                            Text("💥", fontSize = 14.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("检测到崩溃日志记录", style = IosTheme.type.body, fontWeight = FontWeight.SemiBold, color = Color(0xFFD32F2F))
                            Text(
                                "已将未捕获异常完整堆栈落盘至 crash.log",
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.secondaryLabel,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Text(
                            text = "查看",
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showCrashDialog = true }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        item(key = "developer-switch") {
            SectionTitle("开发者模式")
            IosGroupCard {
                IosRow {
                    SettingIconBadge(bgColor = Color(0xFFF0F0F2)) {
                        SettingTerminalIcon(tint = Color(0xFF3A3A3C))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("开发者模式开关", style = IosTheme.type.body, fontWeight = FontWeight.Normal)
                        Text(
                            "关闭后该入口将从设置中隐藏，需重新点击版本号7次激活",
                            style = IosTheme.type.footnote,
                            color = IosTheme.colors.secondaryLabel,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    val devPrefs = remember { context.getSharedPreferences("display_preferences", Context.MODE_PRIVATE) }
                    var devModeChecked by remember {
                        mutableStateOf(if (devPrefs.contains("dev_options_enabled")) devPrefs.getBoolean("dev_options_enabled", false) else BuildConfig.DEBUG)
                    }
                    IosSwitch(
                        checked = devModeChecked,
                        onCheckedChange = { checked ->
                            devModeChecked = checked
                            devPrefs.edit().putBoolean("dev_options_enabled", checked).apply()
                            if (!checked) {
                                Toast.makeText(context, "开发者选项已关闭并隐藏", Toast.LENGTH_SHORT).show()
                                onBack()
                            }
                        }
                    )
                }
            }
        }

        item(key = "paths") {
            SectionTitle("网络路径")
            IosGroupCard {
                NetworkPath.entries.forEachIndexed { index, path ->
                    IosRow(onClick = { viewModel.setPath(path) }) {
                        Text(
                            text = path.label,
                            style = IosTheme.type.body,
                            color = IosTheme.colors.label,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.path == path) {
                            Text("使用中", style = IosTheme.type.subheadline, color = IosTheme.colors.accent)
                        }
                    }
                    if (index < NetworkPath.entries.lastIndex) IosDivider()
                }
            }
        }

        item(key = "cf-diagnostics") {
            SectionTitle("Cloudflare 验证测试")
            IosGroupCard {
                CfDiagnosticMode.entries.forEachIndexed { index, mode ->
                    IosRow(onClick = { cfDiagnosticMode = mode }) {
                        Column(Modifier.weight(1f)) {
                            Text(mode.title, style = IosTheme.type.body, color = IosTheme.colors.accent)
                            Text(
                                cfDiagnosticReports[mode] ?: if (mode == CfDiagnosticMode.FLOW) {
                                    "本地模拟遇盾、点击、失败和重试"
                                } else {
                                    "加载官方交互测试控件；请先关闭手机和宿主代理"
                                },
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.secondaryLabel,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Text("测试 ›", style = IosTheme.type.subheadline, color = IosTheme.colors.accent)
                    }
                    if (index == 0) IosDivider()
                }
            }
            Text(
                "测试使用独立会话。流程模拟通过、测试控件通过，均不等于 linux.do 真实站点认证通过。详细结果记录在下方日志。",
                style = IosTheme.type.caption,
                color = IosTheme.colors.secondaryLabel,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        item(key = "zero-doh-lab") {
            SectionTitle("网络直连实验")
            IosGroupCard {
                IosRow(onClick = {
                    if (zeroDohPocRunning) {
                        Toast.makeText(context, "正在验证中，请稍候…", Toast.LENGTH_SHORT).show()
                    } else {
                        zeroDohPocRunning = true
                        zeroDohPocScope.launch {
                            zeroDohPocReport = "未集成实验模块"
                            zeroDohPocRunning = false
                        }
                    }
                }) {
                    SettingIconBadge(bgColor = Color(0xFFE8F5E9)) {
                        SettingInfoIcon(tint = Color(0xFF43A047))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("零 DoH 直连可行性验证", style = IosTheme.type.body, fontWeight = FontWeight.Normal)
                        Text(
                            "验证 Anycast 零 DNS 直连、ECH 存活性、WebView 代理导流与 ClientHello 分片",
                            style = IosTheme.type.footnote,
                            color = IosTheme.colors.secondaryLabel,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    Text(
                        if (zeroDohPocRunning) "验证中…" else "开始验证 ›",
                        style = IosTheme.type.subheadline,
                        color = IosTheme.colors.accent,
                    )
                }
            }
        }

        item(key = "actions") {
            SectionTitle("操作")
            IosGroupCard {
                IosRow {
                    Text(
                        text = "自动刷新(${Config.AUTO_REFRESH_INTERVAL_MS / 60_000} 分钟)",
                        style = IosTheme.type.body,
                        color = IosTheme.colors.label,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state.autoRefresh,
                        onCheckedChange = { viewModel.toggleAutoRefresh() },
                        colors = SwitchDefaults.colors(
                            // iOS 的开关轨道是 systemGreen。
                            checkedTrackColor = Color(0xFF34C759),
                            checkedThumbColor = Color.White,
                        ),
                    )
                }
                IosDivider()
                IosRow(onClick = viewModel::retryLatest) {
                    Text("立即刷新列表", style = IosTheme.type.body, color = IosTheme.colors.accent)
                }
                IosDivider()
                IosRow(onClick = {
                    NotificationHelper.recordDiagnosticSnapshot(context)
                    Toast.makeText(context, "推送与角标状态已记录到下方日志", Toast.LENGTH_SHORT).show()
                }) {
                    Text("记录推送与角标状态", style = IosTheme.type.body, color = IosTheme.colors.accent)
                }
                IosDivider()
                IosRow(onClick = {
                    // 与屏幕一致按新→旧排列：粘贴目标（笔记、聊天）截断长文本时丢掉的是最旧的部分，
                    // 按文件顺序复制会把最新几分钟截没。
                    // 读文件放到 IO 线程，避免 1000 行时点击卡顿；写剪贴板与提示回到主线程。
                    zeroDohPocScope.launch {
                        val newestFirst = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            viewModel.diagnostics.readLatestLines(DIAGNOSTICS_COPY_LINES)
                        }.asReversed()
                        val range = if (newestFirst.isEmpty()) "" else
                            "LinuxDo 诊断日志（新→旧，${newestFirst.first().take(14)} ~ ${newestFirst.last().take(14)}，共 ${newestFirst.size} 行）\n"
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            ?.setPrimaryClip(android.content.ClipData.newPlainText("LinuxDo 诊断日志", range + newestFirst.joinToString("\n")))
                        Toast.makeText(context, "已复制最新${newestFirst.size}行日志（新→旧）", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text("复制当前日志", style = IosTheme.type.body, color = IosTheme.colors.accent)
                }
                IosDivider()
                IosRow(onClick = {
                    viewModel.clearDiagnostics()
                    Toast.makeText(context, "日志已清空", Toast.LENGTH_SHORT).show()
                }) {
                    Text("清空诊断日志", style = IosTheme.type.body, color = IosTheme.colors.destructive)
                }
                IosDivider()
                IosRow(onClick = viewModel::logout) {
                    Text("登出并清除 Cookie", style = IosTheme.type.body, color = IosTheme.colors.destructive)
                }
            }
        }

        item(key = "session") {
            SectionTitle("会话诊断")
            IosGroupCard {
                InfoRow("当前用户", state.username ?: "未确认")
                IosDivider()
                InfoRow("最近路径", stats.lastPath)
                IosDivider()
                InfoRow("最近状态码", stats.lastStatus?.toString() ?: "-")
                IosDivider()
                InfoRow("静默重验次数", stats.silentRevalidations.toString())
                IosDivider()
                InfoRow("需交互验证次数", stats.interactiveRequired.toString())
                IosDivider()
                InfoRow("Cookie", state.cookieNames.joinToString(", ").ifEmpty { "无" })
                IosDivider()
                InfoRow("Turnstile sitekey", turnstileSitekey)
                IosDivider()
                InfoRow("Cookie 更新于", savedAt)
                IosDivider()
                InfoRow("User-Agent", state.userAgent)
            }
        }

        item(key = "log-title") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = IosMetrics.screenPadding + 16.dp,
                        end = IosMetrics.screenPadding + 16.dp,
                        top = 24.dp,
                        bottom = 6.dp,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (lines.isEmpty()) "日志" else "日志 (${lines.size}条)",
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.secondaryLabel,
                )
                if (lines.isNotEmpty()) {
                    Text(
                        text = "一键清理",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.destructive,
                        modifier = Modifier
                            .clickable {
                                viewModel.clearDiagnostics()
                                Toast.makeText(context, "日志已清空", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }
        if (lines.isEmpty()) {
            item(key = "log-empty") {
                IosGroupCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无诊断日志",
                            style = IosTheme.type.footnote,
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                }
            }
        } else {
            // 日志文本可能重复,不能拿内容当 key。
            items(lines.asReversed()) { line ->
                Text(
                    text = line,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = IosTheme.colors.secondaryLabel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = IosMetrics.screenPadding, vertical = 2.dp),
                )
            }
        }
        item(key = "log-tail") { Spacer(Modifier.height(32.dp)) }
    }

    cfDiagnosticMode?.let { mode ->
        CfDiagnosticDialog(
            mode = mode,
            onClose = { cfDiagnosticMode = null },
            onStatus = { update ->
                cfDiagnosticReports = cfDiagnosticReports + (mode to update.message)
                viewModel.diagnostics.log("[${mode.title}] ${update.message.replace('\n', ' ')}")
            },
        )
    }

    if (showCrashDialog && crashReport != null) {
        Dialog(onDismissRequest = { showCrashDialog = false }) {
            Column(
                modifier = Modifier
                    .widthIn(min = 290.dp, max = 360.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(IosTheme.colors.card)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("崩溃日志详情", style = IosTheme.type.headline, fontWeight = FontWeight.Bold, color = Color(0xFFD32F2F))
                Text(
                    crashReport,
                    style = IosTheme.type.caption.copy(fontFamily = FontFamily.Monospace, fontSize = 9.5.sp),
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "清空日志",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier
                            .clickable {
                                viewModel.diagnostics.clearCrashLog()
                                crashDismissed = true
                                showCrashDialog = false
                                Toast.makeText(context, "崩溃日志已清空", Toast.LENGTH_SHORT).show()
                            }
                            .padding(4.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "复制全部",
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Crash Report", crashReport))
                                    Toast.makeText(context, "崩溃堆栈已复制到剪贴板", Toast.LENGTH_SHORT).show()
                                }
                                .padding(4.dp)
                        )
                        Text(
                            "关闭",
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.label,
                            modifier = Modifier
                                .clickable { showCrashDialog = false }
                                .padding(4.dp)
                        )
                    }
                }
            }
        }
    }

    zeroDohPocReport?.let { report ->
        Dialog(onDismissRequest = { zeroDohPocReport = null }) {
            Column(
                modifier = Modifier
                    .widthIn(min = 290.dp, max = 350.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(IosTheme.colors.card)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("零 DoH 可行性验证报告", style = IosTheme.type.headline, fontWeight = FontWeight.Bold)
                Text(
                    "完整报告同时写入 logcat，可用 adb logcat -s ZeroDohPoc:I 取回",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.secondaryLabel,
                )
                Text(
                    report,
                    style = IosTheme.type.caption,
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                )
                Text(
                    "关闭",
                    style = IosTheme.type.subheadline,
                    color = IosTheme.colors.accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.End)
                        .clickable { zeroDohPocReport = null }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun CfDiagnosticDialog(
    mode: CfDiagnosticMode,
    onClose: () -> Unit,
    onStatus: (CfDiagnosticStatus) -> Unit,
) {
    val context = LocalContext.current
    val dark = IosTheme.colors.isDark
    val latestClose = androidx.compose.runtime.rememberUpdatedState(onClose)
    val latestStatus = androidx.compose.runtime.rememberUpdatedState(onStatus)
    DisposableEffect(context, mode, dark) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val match = android.view.ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        val surface = if (dark) android.graphics.Color.rgb(28, 28, 30) else android.graphics.Color.WHITE
        val label = if (dark) android.graphics.Color.rgb(245, 245, 247) else android.graphics.Color.rgb(28, 28, 30)
        val dialog = android.app.Dialog(context)
        var disposed = false
        var running: CfDiagnosticSession? = null
        val root = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(surface)
        }
        val title = android.widget.TextView(context).apply {
            text = mode.title
            textSize = 18f
            setTextColor(label)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(16), dp(16), dp(8))
        }
        val status = android.widget.TextView(context).apply {
            textSize = 14f
            setTextColor(label)
            setPadding(dp(16), 0, dp(16), dp(8))
        }
        val controls = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            setPadding(dp(12), 0, dp(12), dp(8))
        }
        val retry = android.widget.Button(context).apply { text = "重试" }
        val close = android.widget.Button(context).apply { text = "关闭" }
        controls.addView(retry, android.widget.LinearLayout.LayoutParams(0, wrap, 1f))
        controls.addView(close, android.widget.LinearLayout.LayoutParams(0, wrap, 1f))
        val host = android.widget.FrameLayout(context)
        root.addView(title, android.widget.LinearLayout.LayoutParams(match, wrap))
        root.addView(status, android.widget.LinearLayout.LayoutParams(match, wrap))
        root.addView(controls, android.widget.LinearLayout.LayoutParams(match, wrap))
        root.addView(host, android.widget.LinearLayout.LayoutParams(match, 0, 1f))

        fun startTest() {
            running?.close(reportCancellation = false)
            host.removeAllViews()
            val test = CfDiagnosticSession(context, mode, dark) { update ->
                if (!disposed) {
                    status.text = update.message
                    status.setTextColor(if (update.success) android.graphics.Color.rgb(48, 166, 86) else label)
                    latestStatus.value(update)
                }
            }
            running = test
            host.addView(test.view, android.widget.FrameLayout.LayoutParams(match, match))
            test.start()
        }

        retry.setOnClickListener { startTest() }
        close.setOnClickListener { dialog.dismiss() }
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        dialog.setOnDismissListener {
            running?.close()
            if (!disposed) latestClose.value()
        }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(surface))
            setLayout(match, (context.resources.displayMetrics.heightPixels * 0.92f).toInt())
            setGravity(android.view.Gravity.BOTTOM)
            clearFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        }
        startTest()
        onDispose {
            disposed = true
            dialog.setOnDismissListener(null)
            running?.close(reportCancellation = false)
            host.removeAllViews()
            dialog.dismiss()
        }
    }
}

/**
 * 沉浸式超级调色盘 / 主题风格工坊
 * 1. 顶部：实时拟态交互沙盘（Mini UI Mockup），动态反映当前主题色彩、圆角、边框与硬件加速柔光；
 * 2. 中部：6 大精选主题质感卡片陈列馆，具备拾色球与金句；
 * 3. 底部：明暗模式三段胶囊控制器。
 */
@Composable
private fun ThemeStudioContent(
    skinPreset: org.linuxdo.android.ui.design.SkinPreset,
    onSkinPreset: (org.linuxdo.android.ui.design.SkinPreset) -> Unit,
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
) {
    val currentSkin = IosTheme.skin
    val isDark = currentSkin.colors.isDark

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = IosMetrics.screenPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ── 1. 显示模式（深浅色胶囊控制器置顶） ──
        Text(
            text = "深浅显示模式",
            style = IosTheme.type.footnote,
            color = currentSkin.colors.secondaryLabel,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )

        val modeShape = RoundedCornerShape(currentSkin.cardCorner)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(modeShape)
                .background(currentSkin.colors.card)
                .then(
                    if (currentSkin.cardBorderWidth > 0.dp) {
                        Modifier.border(currentSkin.cardBorderWidth, currentSkin.cardBorderColor, modeShape)
                    } else Modifier
                )
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ThemeMode.entries.forEach { mode ->
                val isSelected = themeMode == mode
                val segmentShape = RoundedCornerShape(currentSkin.innerCorner)
                val icon = when (mode) {
                    ThemeMode.System -> "⚙️"
                    ThemeMode.Light -> "☀️"
                    ThemeMode.Dark -> "🌙"
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(segmentShape)
                        .then(
                            if (isSelected) {
                                Modifier
                                    .background(currentSkin.colors.accent.copy(alpha = 0.15f))
                                    .border(1.dp, currentSkin.colors.accent, segmentShape)
                            } else {
                                Modifier.clickable { onThemeMode(mode) }
                            }
                        )
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(icon, fontSize = 14.sp)
                        Text(
                            text = stringResource(mode.labelRes),
                            style = IosTheme.type.subheadline.copy(fontSize = 13.5.sp),
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) currentSkin.colors.accent else currentSkin.colors.label,
                        )
                    }
                }
            }
        }

        // ── 2. 精选主题陈列馆 ──
        Text(
            text = stringResource(R.string.settings_theme_style),
            style = IosTheme.type.footnote,
            color = currentSkin.colors.secondaryLabel,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )

        // ── 3. 主题卡片网格列表（2 列排布） ──
        val presets = org.linuxdo.android.ui.design.SkinPreset.entries
        val pairs = presets.chunked(2)
        pairs.forEach { rowPresets ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowPresets.forEach { preset ->
                    val isSelected = preset == skinPreset
                    val itemSkin = org.linuxdo.android.ui.design.resolveAppSkin(preset, isDark)
                    val cardShape = RoundedCornerShape(itemSkin.cardCorner)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (isSelected) {
                                    Modifier.border(2.dp, itemSkin.colors.accent, cardShape)
                                } else if (itemSkin.cardBorderWidth > 0.dp) {
                                    Modifier.border(itemSkin.cardBorderWidth, itemSkin.cardBorderColor, cardShape)
                                } else {
                                    Modifier.border(1.dp, currentSkin.colors.separator.copy(alpha = 0.5f), cardShape)
                                }
                            )
                            .clip(cardShape)
                            .background(itemSkin.colors.card)
                            .clickable { onSkinPreset(preset) }
                            .padding(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // 顶栏：Emoji 与调色拾色阶圆点
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(preset.iconEmoji, fontSize = 20.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    itemSkin.palettePreview.forEach { color ->
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(color)
                                                .border(0.5.dp, itemSkin.colors.separator.copy(alpha = 0.4f), CircleShape)
                                        )
                                    }
                                }
                            }

                            // 标题与分类
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = preset.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = itemSkin.colors.label,
                                )
                                Text(
                                    text = preset.subtitle,
                                    fontSize = 12.sp,
                                    color = itemSkin.colors.secondaryLabel,
                                    maxLines = 1,
                                )
                            }

                            // 选中徽标或未选提示
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(itemSkin.tagCorner))
                                            .background(itemSkin.colors.accent)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "✓ 已生效",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                } else {
                                    Text(
                                        text = preset.category,
                                        fontSize = 11.5.sp,
                                        color = itemSkin.colors.tertiaryLabel,
                                    )
                                }
                            }
                        }
                    }
                }
                if (rowPresets.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = IosTheme.type.footnote,
        color = IosTheme.colors.secondaryLabel,
        modifier = Modifier.padding(
            start = IosMetrics.screenPadding + 16.dp,
            end = IosMetrics.screenPadding,
            top = 24.dp,
            bottom = 6.dp,
        ),
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    IosRow {
        Text(
            text = label,
            style = IosTheme.type.body,
            color = IosTheme.colors.label,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = IosTheme.type.subheadline,
            color = IosTheme.colors.secondaryLabel,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 文字按钮,iOS 里强调操作就是一段蓝色文字。 */
@Composable
fun IosTextAction(text: String, color: Color = IosTheme.colors.accent,
    textStyle: androidx.compose.ui.text.TextStyle = IosTheme.type.body, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(text = text, style = textStyle, color = color)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DraftsScreen(
    state: DraftsUiState,
    categories: List<Category>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onEditDraft: (DraftItem) -> Unit,
    onDeleteDraft: (DraftItem) -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val categoryById = remember(categories) { categories.associateBy { it.id.toInt() } }
    var draftPendingDelete by remember { mutableStateOf<DraftItem?>(null) }
    val pullState = rememberPullToRefreshState()

    Column(
        Modifier
            .fillMaxSize()
            .background(IosTheme.colors.groupedBackground),
    ) {
        IosNavBar(
            title = "我的草稿",
            onBack = onBack,
            trailing = trailing,
        )

        PullToRefreshBox(
            isRefreshing = state.loading && state.loaded,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            indicator = {
                val fraction = pullState.distanceFraction
                if ((state.loading && state.loaded) || fraction > 0f) {
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                            .graphicsLayer {
                                alpha = if (state.loading && state.loaded) 1f else min(1f, fraction * 1.4f)
                            },
                    ) {
                        IosActivityIndicator(diameter = 22.dp)
                    }
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
            ) {
                if (state.loading && !state.loaded) {
                    item("loading") { IosLoadingBox() }
                }

                state.error?.let { message ->
                    item("error") {
                        ErrorNotice(message, onRefresh)
                    }
                }

                if (state.loaded && state.items.isEmpty() && state.error == null) {
                    item("empty") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 72.dp, bottom = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "暂无保存的草稿",
                                    style = IosTheme.type.headline,
                                    color = IosTheme.colors.secondaryLabel,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "在发帖界面点击“保存”即可将草稿存放在这里",
                                    style = IosTheme.type.footnote,
                                    color = IosTheme.colors.tertiaryLabel,
                                )
                            }
                        }
                    }
                }

                items(state.items, key = { it.draftKey }) { draft ->
                    val category = draft.categoryId?.let { categoryById[it] }
                    val isDeleting = draft.draftKey in state.deletingKeys
                    DraftCard(
                        draft = draft,
                        category = category,
                        isDeleting = isDeleting,
                        onEdit = { onEditDraft(draft) },
                        onDelete = { draftPendingDelete = draft },
                    )
                }

                item("bottom-spacer") {
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }

    draftPendingDelete?.let { target ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { draftPendingDelete = null },
            title = { Text("删除草稿") },
            text = {
                val displayTitle = target.title.ifBlank { "无标题草稿" }
                Text("确认要删除草稿「$displayTitle」吗？删除后无法恢复。")
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        val toDelete = target
                        draftPendingDelete = null
                        onDeleteDraft(toDelete)
                    },
                ) {
                    Text("删除", color = IosTheme.colors.destructive)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { draftPendingDelete = null },
                ) {
                    Text("取消")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftCard(
    draft: DraftItem,
    category: Category?,
    isDeleting: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    // DraftItem.avatarUrl 已由 TopicRepository 用 avatarUrlOf(avatar_template) 转成绝对地址
    val avatarUrl = draft.avatarUrl?.takeIf { it.isNotBlank() }
    val displayTitle = remember(draft.title, draft.action, draft.topicId) {
        when {
            draft.title.isNotBlank() -> draft.title
            draft.action != "createTopic" && draft.topicId != null -> "回复话题 #${draft.topicId}"
            else -> "（无标题草稿）"
        }
    }
    val summaryText = remember(draft.excerpt, draft.raw) {
        draft.excerpt
            .ifBlank { draft.raw }
            .replace(Regex("\\s+"), " ")
            .trim()
    }
    val relativeTimeContext = LocalContext.current
    val timeText = remember(draft.createdAt) {
        RelativeTime.format(relativeTimeContext, draft.createdAt)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(IosTheme.colors.card)
            .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable(enabled = !isDeleting, onClick = onEdit)
            .padding(14.dp),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                if (avatarUrl != null) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = draft.username,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(avatarShape(draft.username, avatarUrl, 10.dp)),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(IosTheme.colors.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = draft.username?.firstOrNull()?.uppercase() ?: "草",
                            style = IosTheme.type.headline,
                            color = IosTheme.colors.accent,
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = displayTitle,
                            style = IosTheme.type.headline.copy(fontSize = 16.sp),
                            color = IosTheme.colors.label,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (timeText.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = timeText,
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.secondaryLabel,
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (draft.action != "createTopic") {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = 0.12f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = if (draft.replyToPostNumber != null) "回复 #${draft.replyToPostNumber}" else "回复草稿",
                                    style = IosTheme.type.caption.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.accent,
                                )
                            }
                        } else if (category != null) {
                            val baseName = categoryBaseNameOf(category.name)
                            val level = categoryLevelOf(category)
                            val dotColor = parseCategoryColor(category.color) ?: IosTheme.colors.accent
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 1.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(9.dp)
                                        .clip(RoundedCornerShape(2.5.dp))
                                        .background(dotColor),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = baseName,
                                    style = IosTheme.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.secondaryLabel,
                                )
                                if (level > 0) {
                                    Spacer(Modifier.width(5.dp))
                                    val (pillBg, _, pillFg) = levelPillColors(level, IosTheme.colors.isDark)
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(pillBg)
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = "Lv.$level",
                                            style = IosTheme.type.caption.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                            color = pillFg,
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "未选择分类",
                                style = IosTheme.type.caption.copy(fontSize = 12.sp),
                                color = IosTheme.colors.tertiaryLabel,
                            )
                        }

                        draft.tags.forEach { tag ->
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(IosTheme.colors.fieldBackground)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = tag,
                                    style = IosTheme.type.caption.copy(fontSize = 11.sp),
                                    color = IosTheme.colors.secondaryLabel,
                                )
                            }
                        }
                    }
                }
            }

            if (summaryText.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = summaryText,
                    style = IosTheme.type.subheadline.copy(lineHeight = 20.sp),
                    color = IosTheme.colors.secondaryLabel,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .clickable(enabled = !isDeleting, onClick = onEdit),
                    contentAlignment = Alignment.Center,
                ) {
                    PostActionIcon(PostAction.Edit, selected = false, tint = IosTheme.colors.secondaryLabel)
                }

                Spacer(Modifier.width(10.dp))

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFFF4D4F).copy(alpha = 0.14f))
                        .clickable(enabled = !isDeleting, onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isDeleting) {
                        IosActivityIndicator(diameter = 14.dp, color = Color(0xFFFF4D4F))
                    } else {
                        PostActionIcon(PostAction.Delete, selected = false, tint = Color(0xFFFF4D4F))
                    }
                }
            }
        }
    }
}

private const val OBJECT_REPLACEMENT_CHAR = "\uFFFC"

internal class CreatorMediaSpan(
    val media: AttachedMedia,
    private val context: Context,
    private val view: EditText,
    private val onRemove: (AttachedMedia) -> Unit,
    private val onPreview: (AttachedMedia) -> Unit,
) : ReplacementSpan() {

    private var cachedBitmap: Bitmap? = null
    private var isBitmapLoading = false
    private var loadFailed = false
    private var retryCount = 0
    private val density = context.resources.displayMetrics.density

    val cardHeight = if (media.isImage) 180f * density else 56f * density
    val paddingVertical = 4f * density
    val cornerRadius = 12f * density
    val closeBtnSize = 32f * density

    val lastDrawBounds = RectF()
    val closeBtnBounds = RectF()

    init {
        loadBitmapAsync()
    }

    private fun loadBitmapAsync(force: Boolean = false) {
        if (!media.isImage || cachedBitmap != null) return
        if (isBitmapLoading && !force) return
        if (loadFailed && !force && retryCount >= 2) return

        isBitmapLoading = true
        loadFailed = false

        val cardW = ((view.width - view.paddingLeft - view.paddingRight)
            .takeIf { it > 100 } ?: context.resources.displayMetrics.widthPixels)
            .coerceIn(100, 1080)
        val cardH = cardHeight.toInt().coerceIn(100, 720)

        // 优先使用 previewUrl，若失败且有远端上传 URL 则自动降级重试远端
        val targetUrl = if (retryCount > 0 && !media.uploaded.url.isNullOrBlank()) {
            val u = media.uploaded.url
            if (u.startsWith("http")) u else org.linuxdo.android.Config.BASE_URL + "/" + u.removePrefix("/")
        } else {
            media.previewUrl
        }

        val request = ImageRequest.Builder(context)
            .data(targetUrl)
            .size(cardW, cardH)
            .precision(Precision.INEXACT)
            .scale(Scale.FILL)
            .allowHardware(false)
            .target(
                onSuccess = { drawable ->
                    cachedBitmap = (drawable as? BitmapDrawable)?.bitmap ?: run {
                        val w = drawable.intrinsicWidth.coerceAtLeast(1)
                        val h = drawable.intrinsicHeight.coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        val c = Canvas(bmp)
                        drawable.setBounds(0, 0, w, h)
                        drawable.draw(c)
                        bmp
                    }
                    isBitmapLoading = false
                    loadFailed = false
                    view.postInvalidate()
                },
                onError = {
                    isBitmapLoading = false
                    loadFailed = true
                    retryCount++
                    // 若首次本地 URI 失败且远端有 URL，自动触发一次降级远端拉取
                    val remoteUrl = media.uploaded.url
                    if (retryCount == 1 && !remoteUrl.isNullOrBlank() && targetUrl != remoteUrl) {
                        view.post { loadBitmapAsync(force = true) }
                    } else {
                        view.postInvalidate()
                    }
                }
            )
            .build()
        context.imageLoader.enqueue(request)
    }

    private fun getAvailableWidth(): Float {
        val w = view.width - view.paddingLeft - view.paddingRight
        if (w > 100) return w.toFloat()
        val screenW = context.resources.displayMetrics.widthPixels
        val pad = view.paddingLeft + view.paddingRight
        val fallback = screenW - (if (pad > 0) pad else (32 * density).toInt())
        return fallback.coerceAtLeast(100).toFloat()
    }

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val totalH = cardHeight + paddingVertical * 2
        if (fm != null) {
            val totalInt = totalH.toInt()
            fm.ascent = -totalInt
            fm.descent = 0
            fm.top = fm.ascent
            fm.bottom = 0
        }
        return getAvailableWidth().toInt()
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {
        val availWidth = getAvailableWidth()
        val lineH = (bottom - top).toFloat()
        val drawLeft = x
        val drawTop = top + (lineH - cardHeight) / 2f
        val drawRight = x + availWidth
        val drawBottom = drawTop + cardHeight

        lastDrawBounds.set(drawLeft, drawTop, drawRight, drawBottom)
        closeBtnBounds.set(
            drawRight - closeBtnSize - 6f * density,
            drawTop + 6f * density,
            drawRight - 6f * density,
            drawTop + closeBtnSize + 6f * density
        )

        val cardPath = AndroidPath().apply {
            addRoundRect(lastDrawBounds, cornerRadius, cornerRadius, AndroidPath.Direction.CW)
        }

        canvas.save()
        canvas.clipPath(cardPath)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (media.isImage) android.graphics.Color.argb(24, 0, 0, 0) else android.graphics.Color.argb(16, 0, 0, 0)
        }
        canvas.drawRect(lastDrawBounds, bgPaint)

        if (media.isImage) {
            val bmp = cachedBitmap
            if (bmp != null && !bmp.isRecycled) {
                val srcW = bmp.width.toFloat()
                val srcH = bmp.height.toFloat()
                val dstW = lastDrawBounds.width()
                val dstH = lastDrawBounds.height()
                val scale = maxOf(dstW / srcW, dstH / srcH)
                val scaledW = srcW * scale
                val scaledH = srcH * scale
                val dx = lastDrawBounds.left + (dstW - scaledW) / 2f
                val dy = lastDrawBounds.top + (dstH - scaledH) / 2f

                val matrix = Matrix().apply {
                    postScale(scale, scale)
                    postTranslate(dx, dy)
                }
                val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(bmp, matrix, bmpPaint)
            } else {
                val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.GRAY
                    textSize = 14f * density
                    textAlign = Paint.Align.CENTER
                }
                val tipText = when {
                    isBitmapLoading -> "🖼️ 正在载入图片…"
                    loadFailed -> "🖼️ ${media.name}（点击放大）"
                    else -> "🖼️ ${media.name}"
                }
                canvas.drawText(tipText, lastDrawBounds.centerX(), lastDrawBounds.centerY() + 5f * density, tipPaint)
                if (!isBitmapLoading && !loadFailed) {
                    loadBitmapAsync()
                }
            }

            val barHeight = 28f * density
            val barRect = RectF(drawLeft, drawBottom - barHeight, drawRight, drawBottom)
            val barPaint = Paint().apply {
                color = android.graphics.Color.argb(130, 0, 0, 0)
            }
            canvas.drawRect(barRect, barPaint)

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 11.5f * density
            }
            canvas.drawText("🖼️ ${media.name}（点击放大）", drawLeft + 10f * density, drawBottom - 9f * density, textPaint)
        } else {
            val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 20f * density
            }
            canvas.drawText("📎", drawLeft + 12f * density, lastDrawBounds.centerY() + 7f * density, iconPaint)

            val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.DKGRAY
                textSize = 14f * density
                isFakeBoldText = true
            }
            canvas.drawText(media.name, drawLeft + 42f * density, lastDrawBounds.centerY() - 2f * density, namePaint)

            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.GRAY
                textSize = 11f * density
            }
            canvas.drawText("附件已关联", drawLeft + 42f * density, lastDrawBounds.centerY() + 16f * density, subPaint)
        }

        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = android.graphics.Color.argb(30, 0, 0, 0)
            strokeWidth = 1f * density
        }
        canvas.drawRoundRect(lastDrawBounds, cornerRadius, cornerRadius, borderPaint)

        val closeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(160, 0, 0, 0)
        }
        canvas.drawCircle(closeBtnBounds.centerX(), closeBtnBounds.centerY(), closeBtnBounds.width() / 2f, closeBgPaint)

        val xPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 12f * density
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        canvas.drawText("✕", closeBtnBounds.centerX(), closeBtnBounds.centerY() + 4f * density, xPaint)
    }

    fun handleTouch(eventX: Float, eventY: Float): Boolean {
        if (closeBtnBounds.contains(eventX, eventY)) {
            onRemove(media)
            return true
        } else if (lastDrawBounds.contains(eventX, eventY)) {
            if (media.isImage) {
                if (cachedBitmap == null && loadFailed) {
                    loadBitmapAsync(force = true)
                }
                onPreview(media)
            }
            return true
        }
        return false
    }
}

// ==========================================
// ── 可视化投票构建器数据结构与所见即所得 Span ──
// ==========================================

internal const val POLL_TYPE_REGULAR = "regular"
internal const val POLL_TYPE_MULTIPLE = "multiple"
internal const val POLL_TYPE_NUMBER = "number"

internal val POLL_RESULT_OPTIONS = listOf(
    "always" to "始终可见",
    "on_vote" to "投票后可见",
    "on_close" to "关闭后可见",
    "staff_only" to "仅管理人员可见",
)

internal data class PollBuilderSpec(
    val type: String = POLL_TYPE_REGULAR,
    val results: String = "always",
    val publicVoter: Boolean = true,
    val chartType: String = "bar",
    val title: String = "",
    val options: List<String> = emptyList(),
    val min: Int? = null,
    val max: Int? = null,
    val step: Int? = null,
    val closeMillis: Long? = null,
    val pollName: String? = null,
    val extraAttrs: Map<String, String> = emptyMap(),
) {
    /** 组装标准 Discourse `[poll ...]` BBCode（对齐官方 poll-ui-builder 与 Fluxdo PollSpec.toBBCode） */
    fun toBBCode(existingPollCount: Int = 0): String {
        val sb = StringBuilder("[poll")
        val nameToUse = pollName ?: extraAttrs["name"] ?: if (existingPollCount > 0) "poll${existingPollCount + 1}" else null
        if (!nameToUse.isNullOrBlank()) {
            sb.append(if (nameToUse.contains(' ')) " name=\"$nameToUse\"" else " name=$nameToUse")
        }
        sb.append(" type=$type results=$results")
        if (type != POLL_TYPE_REGULAR) {
            if (min != null) sb.append(" min=$min")
            if (max != null) sb.append(" max=$max")
        }
        if (type == POLL_TYPE_NUMBER) {
            sb.append(" step=${step ?: 1}")
        }
        sb.append(" public=$publicVoter")
        if (type != POLL_TYPE_NUMBER) {
            sb.append(" chartType=$chartType")
        }
        if (closeMillis != null) {
            sb.append(" close=${java.time.Instant.ofEpochMilli(closeMillis)}")
        }
        // 未建模的扩展属性原样写回 (groups/status/dynamic 等)
        for ((k, v) in extraAttrs) {
            if (k.equals("name", ignoreCase = true)) continue
            sb.append(if (v.contains(' ')) " $k=\"$v\"" else " $k=$v")
        }
        sb.append("]\n")
        val trimmedTitle = title.trim()
        if (trimmedTitle.isNotEmpty()) {
            sb.append("# $trimmedTitle\n")
        }
        if (type != POLL_TYPE_NUMBER) {
            for (opt in options) {
                val o = opt.trim()
                if (o.isNotEmpty()) {
                    sb.append("* $o\n")
                }
            }
        }
        sb.append("[/poll]")
        return sb.toString()
    }

    companion object {
        private val POLL_REGEX = Regex("""(?s)^\s*\[poll(?:\s+([^\]]*))?\](.*?)\[/poll\]\s*$""", RegexOption.IGNORE_CASE)
        private val MANAGED_KEYS = setOf(
            "name", "type", "results", "public", "charttype", "min", "max", "step", "close"
        )

        fun fromBBCode(block: String): PollBuilderSpec? {
            val match = POLL_REGEX.matchEntire(block.trim()) ?: return null
            val attrStr = match.groupValues[1]
            val body = match.groupValues[2]

            val attrs = linkedMapOf<String, String>()
            val attrTokens = Regex("""(\w+)=(?:"([^"]*)"|'([^']*)'|(\S+))""")
            for (attr in attrTokens.findAll(attrStr)) {
                val key = attr.groupValues[1].lowercase()
                val value = attr.groupValues[2].ifEmpty {
                    attr.groupValues[3].ifEmpty { attr.groupValues[4] }
                }
                attrs[key] = value
            }

            val type = attrs["type"]?.lowercase() ?: POLL_TYPE_REGULAR
            if (type != POLL_TYPE_REGULAR && type != POLL_TYPE_MULTIPLE && type != POLL_TYPE_NUMBER) {
                // ranked_choice 等表单暂不支持的类型，回退原始 BBCode 编辑，不强转卡片
                return null
            }

            val closeRaw = attrs["close"]
            val closeMillis = if (!closeRaw.isNullOrBlank()) {
                runCatching {
                    java.time.Instant.parse(closeRaw).toEpochMilli()
                }.getOrNull() ?: return null
            } else {
                null
            }

            var title = ""
            val options = mutableListOf<String>()
            for (line in body.lines()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("# ") && title.isEmpty()) {
                    title = trimmed.substring(2).trim()
                } else if (trimmed.startsWith("* ") || trimmed.startsWith("- ")) {
                    options.add(trimmed.substring(2).trim())
                } else {
                    // 体内出现无法归类的非空行（嵌套块、多标题、复杂 Markdown 等）→ 拒绝解析，保留原始 BBCode
                    return null
                }
            }

            val results = attrs["results"] ?: "always"
            val publicVoter = attrs["public"]?.equals("true", ignoreCase = true) ?: true
            val chartType = if (attrs["charttype"]?.equals("pie", ignoreCase = true) == true) "pie" else "bar"
            val min = attrs["min"]?.toIntOrNull()
            val max = attrs["max"]?.toIntOrNull()
            val step = attrs["step"]?.toIntOrNull()
            val name = attrs["name"]
            val extraAttrs = attrs.filterKeys { it !in MANAGED_KEYS }

            return PollBuilderSpec(
                type = type,
                results = results,
                publicVoter = publicVoter,
                chartType = chartType,
                title = title,
                options = options,
                min = min,
                max = max,
                step = step,
                closeMillis = closeMillis,
                pollName = name,
                extraAttrs = extraAttrs,
            )
        }
    }
}

/** 从当前正文中提取已占用的投票名称集合，从 2 开始递增分配第一个未占用的 poll$n */
internal fun nextAvailablePollName(raw: String): String? {
    val pollHeaders = Regex("""\[poll\b([^\]]*)\]""", RegexOption.IGNORE_CASE).findAll(raw).toList()
    if (pollHeaders.isEmpty()) return null
    val nameRegex = Regex("""\bname=(?:"([^"]*)"|'([^']*)'|(\S+))""", RegexOption.IGNORE_CASE)
    val usedNames = mutableSetOf<String>()
    for (header in pollHeaders) {
        val attrPart = header.groupValues[1]
        val m = nameRegex.find(attrPart)
        val name = if (m != null) {
            m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
        } else {
            "poll"
        }
        usedNames.add(name.lowercase())
    }
    var index = 2
    while ("poll$index" in usedNames) {
        index++
    }
    return "poll$index"
}

/** 所见即所得投票预览卡片 Span (参照 PC 端 Discourse 编辑器投票卡片交互) */
internal class CreatorPollSpan(
    var spec: PollBuilderSpec,
    private val context: Context,
    private val view: EditText,
    private val onEdit: (CreatorPollSpan, PollBuilderSpec) -> Unit,
    private val onRemove: (CreatorPollSpan) -> Unit,
) : ReplacementSpan() {

    private val density = context.resources.displayMetrics.density
    val lastDrawBounds = RectF()
    val closeBtnBounds = RectF()
    val editBtnBounds = RectF()

    private fun getAvailableWidth(): Float {
        val w = view.width - view.paddingLeft - view.paddingRight
        if (w > 100) return w.toFloat()
        val screenW = context.resources.displayMetrics.widthPixels
        val pad = view.paddingLeft + view.paddingRight
        val fallback = screenW - (if (pad > 0) pad else (32 * density).toInt())
        return fallback.coerceAtLeast(100).toFloat()
    }

    private fun computeHeight(): Float {
        val padTop = 14f * density
        val padBottom = 14f * density
        var leftH = padTop

        val hasTitle = spec.title.isNotBlank()
        leftH += if (hasTitle) 36f * density else 24f * density

        leftH += when (spec.type) {
            POLL_TYPE_NUMBER -> 36f * density
            else -> {
                val optsCount = spec.options.count { it.isNotBlank() }.coerceAtLeast(2)
                optsCount * 28f * density
            }
        }

        leftH += 8f * density + 30f * density + padBottom

        val rightH = padTop + 28f * density + 16f * density + 14f * density + 3 * 20f * density + padBottom

        return maxOf(leftH, rightH).coerceAtLeast(140f * density)
    }

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val cardH = computeHeight()
        val totalH = cardH + 12f * density
        if (fm != null) {
            val totalInt = totalH.toInt()
            fm.ascent = -totalInt
            fm.descent = 0
            fm.top = fm.ascent
            fm.bottom = 0
        }
        return getAvailableWidth().toInt()
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {
        val availWidth = getAvailableWidth()
        val cardHeight = computeHeight()
        val lineH = (bottom - top).toFloat()
        val drawLeft = x
        val drawTop = top + (lineH - cardHeight) / 2f
        val drawRight = x + availWidth
        val drawBottom = drawTop + cardHeight

        lastDrawBounds.set(drawLeft, drawTop, drawRight, drawBottom)

        val isDark = ColorUtils.calculateLuminance(view.currentTextColor) > 0.5f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF1E2023.toInt() else 0xFFFBFBFC.toInt()
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF32353A.toInt() else 0xFFE2E4E8.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }

        val cornerR = 10f * density
        val cardRect = RectF(drawLeft, drawTop, drawRight, drawBottom)
        canvas.drawRoundRect(cardRect, cornerR, cornerR, bgPaint)
        canvas.drawRoundRect(cardRect, cornerR, cornerR, borderPaint)

        // 右上角关闭按钮 ✕
        val closeSize = 26f * density
        closeBtnBounds.set(
            drawRight - closeSize - 6f * density,
            drawTop + 6f * density,
            drawRight - 6f * density,
            drawTop + closeSize + 6f * density
        )
        val closeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0x26FFFFFF else 0x1A000000
            style = Paint.Style.FILL
        }
        canvas.drawCircle(closeBtnBounds.centerX(), closeBtnBounds.centerY(), closeSize / 2f, closeBgPaint)
        val closeXPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFFA0A5AD.toInt() else 0xFF8A8F98.toInt()
            textSize = 12f * density
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText("✕", closeBtnBounds.centerX(), closeBtnBounds.centerY() + 4f * density, closeXPaint)

        // 划分左右两栏：右侧固定约 116.dp
        val rightColWidth = (116f * density).coerceAtMost(availWidth * 0.36f)
        val dividerX = drawRight - rightColWidth

        // 纵向分割线
        canvas.drawLine(
            dividerX,
            drawTop + 10f * density,
            dividerX,
            drawBottom - 10f * density,
            borderPaint
        )

        // ── 绘制左侧区域 ──
        val padLeft = drawLeft + 14f * density
        val leftContentRight = dividerX - 12f * density
        var curY = drawTop + 14f * density

        // 1. 标题
        val titleText = spec.title.trim().ifEmpty { "投票标题" }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (spec.title.isNotBlank()) view.currentTextColor else (if (isDark) 0xFF7A808A.toInt() else 0xFF999EA7.toInt())
            textSize = 15f * density
            typeface = Typeface.DEFAULT_BOLD
        }
        val titleMetrics = titlePaint.fontMetrics
        val titleBase = curY - titleMetrics.ascent
        val maxTitleW = (leftContentRight - padLeft).coerceAtLeast(50f)
        val titleEllipsized = TextUtils.ellipsize(titleText, android.text.TextPaint(titlePaint), maxTitleW, TextUtils.TruncateAt.END).toString()
        canvas.drawText(titleEllipsized, padLeft, titleBase, titlePaint)
        curY += 24f * density

        // 标题下细水平分割线（对齐 PC 截图）
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF2A2D33.toInt() else 0xFFECEEF2.toInt()
            strokeWidth = 1f * density
        }
        canvas.drawLine(padLeft, curY, leftContentRight, curY, dividerPaint)
        curY += 12f * density

        // 2. 选项列表
        val optTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = view.currentTextColor
            textSize = 13.5f * density
        }
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF6D737D.toInt() else 0xFF9096A0.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * density
        }

        if (spec.type == POLL_TYPE_NUMBER) {
            val minV = spec.min ?: 1
            val maxV = (spec.max ?: 5).coerceAtLeast(minV)
            val stepV = (spec.step ?: 1).coerceAtLeast(1)
            var pillX = padLeft
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDark) 0xFF2A2D33.toInt() else 0xFFE9ECF0.toInt()
                style = Paint.Style.FILL
            }
            val numTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = view.currentTextColor
                textSize = 12f * density
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            var v = minV
            while (v <= maxV && pillX + 26f * density <= leftContentRight) {
                val pillRect = RectF(pillX, curY, pillX + 24f * density, curY + 24f * density)
                canvas.drawRoundRect(pillRect, 6f * density, 6f * density, pillPaint)
                canvas.drawText(v.toString(), pillRect.centerX(), pillRect.centerY() + 4f * density, numTextPaint)
                pillX += 28f * density
                v += stepV
            }
            curY += 32f * density
        } else {
            val validOptions = spec.options.map { it.trim() }.filter { it.isNotEmpty() }
                .ifEmpty { listOf("选项 1", "选项 2") }

            for (opt in validOptions) {
                val lineCenterY = curY + 10f * density
                val maxTextWidth = leftContentRight - padLeft - 24f * density
                val ellipsizedOpt = TextUtils.ellipsize(opt, android.text.TextPaint(optTextPaint), maxTextWidth, TextUtils.TruncateAt.END).toString()

                if (spec.type == POLL_TYPE_MULTIPLE) {
                    val boxSize = 13f * density
                    val boxRect = RectF(padLeft, lineCenterY - boxSize / 2f, padLeft + boxSize, lineCenterY + boxSize / 2f)
                    canvas.drawRoundRect(boxRect, 2.5f * density, 2.5f * density, boxPaint)
                } else {
                    val radius = 6.5f * density
                    canvas.drawCircle(padLeft + radius, lineCenterY, radius, boxPaint)
                }

                canvas.drawText(ellipsizedOpt, padLeft + 22f * density, lineCenterY + 4.5f * density, optTextPaint)
                curY += 28f * density
            }
        }

        // 3. 底部“编辑投票”按钮（对齐 PC 截图）
        val editBtnTop = (drawBottom - 14f * density - 28f * density).coerceAtLeast(curY + 6f * density)
        val editBtnW = 96f * density
        val editBtnH = 28f * density
        editBtnBounds.set(padLeft, editBtnTop, padLeft + editBtnW, editBtnTop + editBtnH)

        val editBtnBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF2B2E34.toInt() else 0xFFF0F2F5.toInt()
            style = Paint.Style.FILL
        }
        val editBtnBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF3D414A.toInt() else 0xFFD8DCE3.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }
        canvas.drawRoundRect(editBtnBounds, 6f * density, 6f * density, editBtnBgPaint)
        canvas.drawRoundRect(editBtnBounds, 6f * density, 6f * density, editBtnBorderPaint)

        val editBtnTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFFB0B6C0.toInt() else 0xFF555A63.toInt()
            textSize = 12f * density
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("✎ 编辑投票", editBtnBounds.centerX(), editBtnBounds.centerY() + 4f * density, editBtnTextPaint)

        // ── 绘制右侧区域（对齐 PC 截图）──
        val rightLeft = dividerX + 10f * density
        val rightAvailW = (drawRight - rightLeft - 8f * density).coerceAtLeast(30f)
        var rightY = drawTop + 14f * density

        val voterNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = view.currentTextColor
            textSize = 24f * density
            typeface = Typeface.DEFAULT_BOLD
        }
        val numMetrics = voterNumPaint.fontMetrics
        canvas.drawText("0", rightLeft + 4f * density, rightY - numMetrics.ascent, voterNumPaint)
        rightY += 28f * density

        val voterLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF7A808A.toInt() else 0xFF8A9099.toInt()
            textSize = 11.5f * density
        }
        canvas.drawText("投票人", rightLeft + 4f * density, rightY + 4f * density, voterLabelPaint)
        rightY += 16f * density

        canvas.drawLine(rightLeft + 4f * density, rightY + 6f * density, rightLeft + 40f * density, rightY + 6f * density, dividerPaint)
        rightY += 16f * density

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) 0xFF8E95A0.toInt() else 0xFF6D737D.toInt()
            textSize = 10.5f * density
        }

        val metaLines = mutableListOf<String>()
        when (spec.type) {
            POLL_TYPE_REGULAR -> metaLines.add("• 单选投票")
            POLL_TYPE_MULTIPLE -> {
                val maxV = spec.max ?: 2
                val minV = spec.min ?: 1
                if (minV == maxV) {
                    metaLines.add("≡ 选择 $minV 个选项")
                } else {
                    metaLines.add("≡ 最多选择 $maxV 个选项")
                }
            }
            POLL_TYPE_NUMBER -> metaLines.add("≡ 评分投票")
        }

        if (spec.publicVoter) {
            metaLines.add("👁 投票为公开")
        } else {
            metaLines.add("🔒 匿名投票")
        }

        val closeMillisVal = spec.closeMillis
        if (closeMillisVal != null) {
            val dateStr = runCatching {
                val localTime = java.time.Instant.ofEpochMilli(closeMillisVal)
                    .atZone(java.time.ZoneId.systemDefault())
                "${localTime.year}-${localTime.monthValue.toString().padStart(2, '0')}-${localTime.dayOfMonth.toString().padStart(2, '0')}"
            }.getOrNull()
            if (dateStr != null) {
                metaLines.add("🕒 截止: $dateStr")
            }
        }

        for (meta in metaLines) {
            val ellipsizedMeta = TextUtils.ellipsize(meta, android.text.TextPaint(metaPaint), rightAvailW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(ellipsizedMeta, rightLeft + 4f * density, rightY + 6f * density, metaPaint)
            rightY += 18f * density
        }
    }

    fun handleTouch(eventX: Float, eventY: Float): Boolean {
        if (closeBtnBounds.contains(eventX, eventY)) {
            onRemove(this)
            return true
        } else if (editBtnBounds.contains(eventX, eventY)) {
            onEdit(this, spec)
            return true
        } else if (lastDrawBounds.contains(eventX, eventY)) {
            return true
        }
        return false
    }
}

internal val LocalEditorSuggestionSource = androidx.compose.runtime.staticCompositionLocalOf<
    suspend (EditorCompletionRequest) -> List<EditorSuggestion>
> { { emptyList() } }

internal val LocalPostMarkdownLoader = androidx.compose.runtime.staticCompositionLocalOf<suspend (Long, Int) -> String> {
    { _, _ -> error("原文暂不可用") }
}
internal val LocalPostRevisionLoader = androidx.compose.runtime.staticCompositionLocalOf<suspend (Long, Int?) -> org.linuxdo.android.data.PostRevision> {
    { _, _ -> error("编辑历史暂不可用") }
}
internal val LocalTopicPreviewLoader = androidx.compose.runtime.staticCompositionLocalOf<(suspend (Long) -> org.linuxdo.android.data.TopicDetail)?> { null }

internal data class EditorCompletionToken(val marker: Char, val term: String, val start: Int, val cursor: Int, val end: Int)

internal fun editorCompletionToken(text: String, start: Int, end: Int): EditorCompletionToken? {
    if (start != end || start !in 1..text.length) return null
    val prefix = text.substring(0, start)
    fun valid(marker: Char, character: Char) = character.isLetterOrDigit() || character == '_' || character == '-' ||
        (marker == '@' && character == '.') || (marker == '#' && character == ':')
    var scan = start - 1
    while (scan >= 0 && (prefix[scan].isLetterOrDigit() || prefix[scan] == '_' || prefix[scan] == '-' || prefix[scan] == '.' || prefix[scan] == ':')) {
        scan--
    }
    if (scan < 0) return null
    val marker = prefix[scan].takeIf { it == '@' || it == '#' } ?: return null
    if (scan > 0) {
        val prev = prefix[scan - 1]
        if (prev.code < 128 && (prev.isLetterOrDigit() || prev == '_' || prev == '/')) return null
    }
    val tokenStart = scan
    val token = prefix.substring(tokenStart)
    if (token.drop(1).any { !valid(marker, it) } || token.length > 80) return null
    var fence: Char? = null
    var fenceLength = 0
    prefix.lineSequence().forEach { line ->
        val trimmed = line.trimStart()
        val lead = trimmed.firstOrNull()
        if (lead == '`' || lead == '~') {
            val length = trimmed.takeWhile { it == lead }.length
            if (length >= 3) {
                if (fence == null) { fence = lead; fenceLength = length }
                else if (fence == lead && length >= fenceLength && trimmed.drop(length).isBlank()) fence = null
            }
        }
    }
    if (fence != null || prefix.substringAfterLast('\n').count { it == '`' } % 2 != 0) return null
    var tokenEnd = start
    while (tokenEnd < text.length && text[tokenEnd].code < 128 && valid(marker, text[tokenEnd])) tokenEnd++
    return EditorCompletionToken(marker, token.drop(1), tokenStart, start, tokenEnd)
}

private sealed interface InitialSpanItem {
    val range: IntRange
    data class Media(override val range: IntRange, val media: AttachedMedia) : InitialSpanItem
    data class Poll(override val range: IntRange, val spec: PollBuilderSpec) : InitialSpanItem
}

internal class RichMarkdownEditorView(context: Context) : EditText(context) {

    private var onMarkdownChange: ((String) -> Unit)? = null
    private var onRemoveAttachment: ((String) -> Unit)? = null
    private var onPreviewImage: ((String) -> Unit)? = null
    private var onEditPoll: ((CreatorPollSpan, PollBuilderSpec) -> Unit)? = null

    private var isInternalUpdating = false
    private val density = resources.displayMetrics.density
    private var completionSource: (suspend (EditorCompletionRequest) -> List<EditorSuggestion>)? = null
    private var completionTopicId: Long? = null
    private var completionCategoryId: Int? = null
    private var completionIncludeGroups: Boolean = true
    private var completionScope: kotlinx.coroutines.CoroutineScope? = null
    private var completionJob: kotlinx.coroutines.Job? = null
    private var requestedCompletion: EditorCompletionToken? = null
    private var currentSuggestions: List<EditorSuggestion> = emptyList()
    private var completionPopup: android.widget.PopupWindow? = null
    private var completionLoadingBar: android.widget.ProgressBar? = null
    private var completionListContainer: android.widget.LinearLayout? = null
    private val completionImages = mutableListOf<coil.request.Disposable>()
    private val completionRunnable = Runnable { searchCompletion() }

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        textSize = 16f
        setLineSpacing(4f * density, 1.0f)
        hint = "请文明发帖，支持Markdown..."
        val padH = (16 * density).toInt()
        val padV = (8 * density).toInt()
        setPadding(padH, padV, padH, (24 * density).toInt())
        isVerticalScrollBarEnabled = true
        isSingleLine = false
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setHorizontallyScrolling(false)

        addTextChangedListener(object : TextWatcher {
            private var beforeSpans: Array<CreatorMediaSpan> = emptyArray()

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                if (isInternalUpdating) return
                val sp = s as? Spanned ?: return
                beforeSpans = sp.getSpans(start, start + count, CreatorMediaSpan::class.java)
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                if (isInternalUpdating) return
                if (s != null) {
                    for (pollSpan in s.getSpans(0, s.length, CreatorPollSpan::class.java)) {
                        if (s.getSpanStart(pollSpan) >= s.getSpanEnd(pollSpan)) {
                            s.removeSpan(pollSpan)
                        }
                    }
                    for (mediaSpan in s.getSpans(0, s.length, CreatorMediaSpan::class.java)) {
                        if (s.getSpanStart(mediaSpan) >= s.getSpanEnd(mediaSpan)) {
                            s.removeSpan(mediaSpan)
                        }
                    }
                    if (beforeSpans.isNotEmpty()) {
                        val currentSpans = s.getSpans(0, s.length, CreatorMediaSpan::class.java).toSet()
                        for (oldSpan in beforeSpans) {
                            if (oldSpan !in currentSpans) {
                                onRemoveAttachment?.invoke(oldSpan.media.id)
                            }
                        }
                    }
                }
                onMarkdownChange?.invoke(exportToMarkdown())
                removeCallbacks(completionRunnable)
                post(completionRunnable)
            }
        })
    }

    fun setCompletionSource(
        source: suspend (EditorCompletionRequest) -> List<EditorSuggestion>,
        topicId: Long? = null,
        categoryId: Int? = null,
        includeGroups: Boolean = true,
    ) {
        if (completionTopicId != topicId ||
            completionCategoryId != categoryId ||
            completionIncludeGroups != includeGroups
        ) {
            dismissCompletion()
        }
        completionSource = source
        completionTopicId = topicId
        completionCategoryId = categoryId
        completionIncludeGroups = includeGroups
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        completionScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(completionRunnable)
        dismissCompletion()
        completionScope?.cancel()
        completionScope = null
        super.onDetachedFromWindow()
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (completionSource != null) {
            removeCallbacks(completionRunnable)
            post(completionRunnable)
        }
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        if (completionSource == null) return
        if (!focused) dismissCompletion() else if (completionSource != null) post(completionRunnable)
    }

    override fun onKeyPreIme(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_BACK && completionPopup?.isShowing == true) {
            if (event.action == android.view.KeyEvent.ACTION_UP) dismissCompletion()
            return true
        }
        return super.onKeyPreIme(keyCode, event)
    }

    private fun currentCompletion(): EditorCompletionToken? {
        val editable = text ?: return null
        if (!hasFocus() || !isEnabled || isInternalUpdating) return null
        return editorCompletionToken(editable.toString(), selectionStart, selectionEnd)
    }

    private fun dismissCompletion() {
        completionJob?.cancel()
        completionJob = null
        requestedCompletion = null
        currentSuggestions = emptyList()
        completionPopup?.dismiss()
        completionPopup = null
        completionLoadingBar = null
        completionListContainer = null
        completionImages.forEach { it.dispose() }
        completionImages.clear()
    }

    private fun searchCompletion() {
        val source = completionSource ?: return
        val token = currentCompletion()
        if (token == null) {
            dismissCompletion()
            return
        }
        if (token == requestedCompletion && (completionJob?.isActive == true || completionPopup?.isShowing == true)) return
        completionJob?.cancel()
        if (requestedCompletion != null && requestedCompletion?.marker != token.marker) {
            currentSuggestions = emptyList()
            completionPopup?.dismiss()
            completionPopup = null
            completionLoadingBar = null
            completionListContainer = null
        }
        requestedCompletion = token
        val query = EditorCompletionRequest(
            marker = token.marker,
            term = token.term,
            topicId = completionTopicId,
            categoryId = completionCategoryId,
            includeGroups = completionIncludeGroups,
        )
        completionJob = completionScope?.launch {
            val debounceMs = if (token.marker == '@' && token.term.isEmpty() && completionTopicId != null) 120L else 350L
            kotlinx.coroutines.delay(debounceMs)
            if (!isAttachedToWindow || currentCompletion() != token || requestedCompletion != token) return@launch
            if (token.marker == '@') {
                val keepVisible = currentSuggestions.isNotEmpty() && completionPopup?.isShowing == true
                val showLoadingNow = keepVisible || !(token.term.isEmpty() && completionTopicId != null)
                if (showLoadingNow) {
                    renderCompletionPopup(token, currentSuggestions, loading = true)
                }
            }
            val suggestions = try {
                source(query)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyList()
            }
            if (!isAttachedToWindow || currentCompletion() != token || requestedCompletion != token) return@launch
            currentSuggestions = suggestions
            if (suggestions.isNotEmpty()) {
                renderCompletionPopup(token, suggestions, loading = false)
            } else if (token.marker == '@') {
                renderCompletionPopup(token, emptyList(), loading = false)
            } else {
                dismissCompletion()
            }
        }
    }

    private fun buildBadgeTextView(label: String, textColor: Int, bgColor: Int): android.widget.TextView {
        return android.widget.TextView(context).apply {
            text = label
            setTextColor(textColor)
            textSize = 10.5f
            setPadding((6 * density).toInt(), (1.5f * density).toInt(), (6 * density).toInt(), (1.5f * density).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = 4 * density
            }
        }
    }

    private fun renderCompletionPopup(
        token: EditorCompletionToken,
        suggestions: List<EditorSuggestion>,
        loading: Boolean,
    ) {
        val textLayout = layout ?: return
        val frame = android.graphics.Rect().also { getWindowVisibleDisplayFrame(it) }
        val location = IntArray(2).also { getLocationOnScreen(it) }
        val safeCursor = token.cursor.coerceIn(0, textLayout.text.length)
        val line = textLayout.getLineForOffset(safeCursor)
        val caretX = location[0] + totalPaddingLeft + textLayout.getPrimaryHorizontal(safeCursor).toInt() - scrollX
        val caretTop = location[1] + totalPaddingTop + textLayout.getLineTop(line) - scrollY
        val caretBottom = location[1] + totalPaddingTop + textLayout.getLineBottom(line) - scrollY
        val popupWidth = minOf((300 * density).toInt(), (frame.width() - (16 * density).toInt()).coerceAtLeast(1))
        val dark = android.graphics.Color.luminance(currentTextColor) > 0.5f
        val backgroundColor = if (dark) android.graphics.Color.rgb(38, 38, 40) else android.graphics.Color.WHITE
        val borderColor = if (dark) android.graphics.Color.argb(42, 255, 255, 255) else android.graphics.Color.argb(24, 0, 0, 0)
        val secondaryColor = if (dark) android.graphics.Color.rgb(164, 164, 172) else android.graphics.Color.rgb(110, 110, 118)
        val accentColor = if (dark) android.graphics.Color.rgb(10, 132, 255) else android.graphics.Color.rgb(0, 122, 255)

        val rowsContainer = completionListContainer ?: run {
            val loadingBar = android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
                minimumHeight = 0
                indeterminateTintList = android.content.res.ColorStateList.valueOf(accentColor)
                layoutParams = android.widget.LinearLayout.LayoutParams(-1, (3 * density).toInt())
                visibility = android.view.View.GONE
            }
            val listContainer = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
            }
            val scroll = android.widget.ScrollView(context).apply {
                addView(listContainer)
            }
            val root = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                addView(loadingBar)
                addView(scroll, android.widget.LinearLayout.LayoutParams(-1, -2))
            }
            val popup = android.widget.PopupWindow(root, popupWidth, (56 * density).toInt(), false).apply {
                isOutsideTouchable = true
                inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NEEDED
                elevation = 8 * density
                setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                    setColor(backgroundColor)
                    cornerRadius = 10 * density
                    setStroke((0.5f * density).toInt().coerceAtLeast(1), borderColor)
                })
                setOnDismissListener {
                    if (completionPopup === this) {
                        completionImages.forEach { it.dispose() }
                        completionImages.clear()
                        completionPopup = null
                        completionLoadingBar = null
                        completionListContainer = null
                        requestedCompletion = null
                        currentSuggestions = emptyList()
                    }
                }
            }
            completionLoadingBar = loadingBar
            completionListContainer = listContainer
            completionPopup = popup
            listContainer
        }

        completionLoadingBar?.visibility = if (loading) android.view.View.VISIBLE else android.view.View.GONE
        completionImages.forEach { it.dispose() }
        completionImages.clear()
        rowsContainer.removeAllViews()

        if (suggestions.isEmpty()) {
            val emptyText = when {
                loading -> "正在搜索全站用户…"
                token.term.isEmpty() -> "输入用户名搜索全站成员"
                else -> "未找到匹配用户"
            }
            rowsContainer.addView(android.widget.TextView(context).apply {
                text = emptyText
                setTextColor(secondaryColor)
                textSize = 13f
                setPadding((14 * density).toInt(), (13 * density).toInt(), (14 * density).toInt(), (13 * density).toInt())
            })
        } else {
            suggestions.forEach { suggestion ->
                val hasDesc = suggestion.description.isNotBlank()
                val row = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((12 * density).toInt(), (7 * density).toInt(), (12 * density).toInt(), (7 * density).toInt())
                    layoutParams = android.widget.LinearLayout.LayoutParams(-1, (50 * density).toInt())
                    setOnClickListener {
                        if (currentCompletion() == token) {
                            val ed = text
                            if (ed != null) {
                                val hadComposing = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(ed) >= 0
                                if (hadComposing) {
                                    android.view.inputmethod.BaseInputConnection.removeComposingSpans(ed)
                                }
                                val needLeadingSpace = token.start > 0 && !ed[token.start - 1].isWhitespace()
                                val value = (if (needLeadingSpace) " " else "") + suggestion.insertion + " "
                                val safeStart = token.start.coerceIn(0, ed.length)
                                val safeEnd = token.end.coerceIn(safeStart, ed.length)
                                ed.replace(safeStart, safeEnd, value)
                                setSelection((safeStart + value.length).coerceIn(0, ed.length))
                                if (hadComposing) {
                                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                                    imm?.restartInput(this@RichMarkdownEditorView)
                                }
                            }
                        }
                        dismissCompletion()
                    }
                }
                val avatarSizePx = (28 * density).toInt()
                val avatarUrl = suggestion.avatarUrl
                if (avatarUrl != null) {
                    val isNeo = suggestion.insertion.equals("@neo", ignoreCase = true)
                    val image = android.widget.ImageView(context).apply {
                        layoutParams = android.widget.LinearLayout.LayoutParams(avatarSizePx, avatarSizePx).apply {
                            marginEnd = (9 * density).toInt()
                        }
                        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                        background = android.graphics.drawable.GradientDrawable().apply {
                            shape = if (isNeo) android.graphics.drawable.GradientDrawable.RECTANGLE else android.graphics.drawable.GradientDrawable.OVAL
                            if (isNeo) cornerRadius = 4 * density
                            setColor(backgroundColor)
                        }
                        clipToOutline = true
                    }
                    row.addView(image)
                    completionImages += coil.Coil.imageLoader(context).enqueue(ImageRequest.Builder(context).data(avatarUrl).target(image).build())
                } else if (token.marker == '@') {
                    val initial = suggestion.insertion.removePrefix("@").firstOrNull()?.uppercase() ?: "?"
                    val badgeBg = if (suggestion.isGroup) {
                        if (dark) android.graphics.Color.rgb(48, 56, 74) else android.graphics.Color.rgb(225, 236, 255)
                    } else {
                        if (dark) android.graphics.Color.rgb(54, 54, 58) else android.graphics.Color.rgb(236, 236, 240)
                    }
                    val badgeFg = if (suggestion.isGroup) accentColor else this@RichMarkdownEditorView.currentTextColor
                    row.addView(android.widget.TextView(context).apply {
                        text = initial
                        gravity = Gravity.CENTER
                        setTextColor(badgeFg)
                        textSize = 12f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        layoutParams = android.widget.LinearLayout.LayoutParams(avatarSizePx, avatarSizePx).apply {
                            marginEnd = (9 * density).toInt()
                        }
                        background = android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.OVAL
                            setColor(badgeBg)
                        }
                    })
                }
                val textCol = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                }
                val titleRow = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                titleRow.addView(android.widget.TextView(context).apply {
                    text = suggestion.label
                    setTextColor(this@RichMarkdownEditorView.currentTextColor)
                    textSize = 13.5f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
                if (suggestion.isGroup) {
                    titleRow.addView(
                        buildBadgeTextView(
                            label = "群组",
                            textColor = accentColor,
                            bgColor = android.graphics.Color.argb(36, 0, 122, 255),
                        ),
                        android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginStart = (6 * density).toInt() },
                    )
                } else if (suggestion.isLocalParticipant) {
                    titleRow.addView(
                        buildBadgeTextView(
                            label = "本帖",
                            textColor = if (dark) android.graphics.Color.rgb(48, 209, 88) else android.graphics.Color.rgb(36, 138, 61),
                            bgColor = android.graphics.Color.argb(34, 52, 199, 89),
                        ),
                        android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginStart = (6 * density).toInt() },
                    )
                }
                textCol.addView(titleRow)
                if (hasDesc) {
                    textCol.addView(android.widget.TextView(context).apply {
                        text = suggestion.description
                        setTextColor(secondaryColor)
                        textSize = 11.5f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                }
                row.addView(textCol, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
                rowsContainer.addView(row)
            }
        }

        val desiredHeight = if (suggestions.isEmpty()) {
            (48 * density).toInt()
        } else {
            (suggestions.size * 50 * density).toInt() + if (loading) (4 * density).toInt() else 0
        }
        val popupHeight = minOf(
            desiredHeight,
            (250 * density).toInt(),
            (frame.height() / 2).coerceAtLeast((56 * density).toInt()),
        ).coerceAtLeast(1)
        val left = caretX.coerceIn(frame.left, (frame.right - popupWidth).coerceAtLeast(frame.left))
        val top = (if (frame.bottom - caretBottom >= popupHeight) caretBottom else caretTop - popupHeight)
            .coerceIn(frame.top, (frame.bottom - popupHeight).coerceAtLeast(frame.top))
        val popup = completionPopup ?: return
        if (popup.isShowing) {
            popup.update(left, top, popupWidth, popupHeight)
        } else {
            popup.width = popupWidth
            popup.height = popupHeight
            popup.showAtLocation(rootView, Gravity.TOP or Gravity.LEFT, left, top)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val ed = text
            if (ed != null) {
                val touchX = event.x - totalPaddingLeft + scrollX
                val touchY = event.y - totalPaddingTop + scrollY
                val pollSpans = ed.getSpans(0, ed.length, CreatorPollSpan::class.java)
                for (span in pollSpans) {
                    if (span.handleTouch(touchX, touchY)) {
                        return true
                    }
                }
                val spans = ed.getSpans(0, ed.length, CreatorMediaSpan::class.java)
                for (span in spans) {
                    if (span.handleTouch(touchX, touchY)) {
                        return true
                    }
                }
            }
        }
        return super.onTouchEvent(event)
    }

    fun setOnEditPollListener(listener: (CreatorPollSpan, PollBuilderSpec) -> Unit) {
        onEditPoll = listener
    }

    fun setOnMarkdownChangeListener(listener: (String) -> Unit) {
        onMarkdownChange = listener
    }

    fun setOnRemoveAttachmentListener(listener: (String) -> Unit) {
        onRemoveAttachment = listener
    }

    fun setOnPreviewImageListener(listener: (String) -> Unit) {
        onPreviewImage = listener
    }

    fun updateThemeColors(textColor: Int, hintColor: Int) {
        setTextColor(textColor)
        setHintTextColor(hintColor)
    }

    fun requestInputFocus() {
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
        text?.let { ed ->
            setSelection(ed.length)
        }
        post {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.showSoftInput(this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun insertToken(token: String) {
        val ed = text ?: return
        val start = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)
        val min = minOf(start, end)
        val max = maxOf(start, end)
        ed.replace(min, max, token)
        setSelection((min + token.length).coerceIn(0, ed.length))
        requestFocus()
    }

    /** 块级插入（对齐 Fluxdo insertBlockSnippet）：非行首先补换行，末尾补换行，确保独立成段 */
    fun insertBlockSnippet(snippet: String) {
        val ed = text ?: return
        val start = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)
        val min = minOf(start, end)
        val max = maxOf(start, end)
        val needsLeadingNewline = min > 0 && ed[min - 1] != '\n'
        val blockText = buildString {
            if (needsLeadingNewline) append('\n')
            append(snippet)
            append('\n')
        }
        ed.replace(min, max, blockText)
        setSelection((min + blockText.length).coerceIn(0, ed.length))
        requestFocus()
    }

    /** 插入所见即所得投票卡片 Span (对齐 PC 端 Discourse 编辑器交互) */
    fun insertPoll(spec: PollBuilderSpec) {
        val ed = text ?: return
        val cursor = selectionStart.coerceAtLeast(0)
        val sb = SpannableStringBuilder()
        val isStartOfLine = cursor == 0 || (cursor > 0 && ed[cursor - 1] == '\n')
        if (!isStartOfLine) sb.append("\n")
        val spanStart = sb.length
        sb.append(OBJECT_REPLACEMENT_CHAR)
        sb.setSpan(
            createPollSpan(spec),
            spanStart,
            sb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        val hasTrailingNewline = cursor < ed.length && ed[cursor] == '\n'
        if (!hasTrailingNewline) {
            sb.append("\n")
        }

        val end = selectionEnd.coerceAtLeast(cursor)
        ed.replace(cursor, end, sb)
        val newCaret = (cursor + sb.length).coerceIn(0, ed.length)
        setSelection(newCaret)
        requestFocus()
        onMarkdownChange?.invoke(exportToMarkdown())
    }

    fun updatePollSpan(span: CreatorPollSpan, newSpec: PollBuilderSpec) {
        val ed = text ?: return
        var start = ed.getSpanStart(span)
        var end = ed.getSpanEnd(span)
        var targetSpan = span

        if (start < 0 || end <= start) {
            val allPollSpans = ed.getSpans(0, ed.length, CreatorPollSpan::class.java)
                .filter { ed.getSpanStart(it) >= 0 && ed.getSpanEnd(it) > ed.getSpanStart(it) }
            val matched = allPollSpans.firstOrNull { it === span }
                ?: allPollSpans.firstOrNull { it.spec == span.spec }
                ?: allPollSpans.firstOrNull { it.spec.pollName != null && it.spec.pollName == span.spec.pollName }
                ?: allPollSpans.firstOrNull()
            if (matched != null) {
                targetSpan = matched
                start = ed.getSpanStart(matched)
                end = ed.getSpanEnd(matched)
            }
        }

        if (start >= 0 && end > start) {
            isInternalUpdating = true
            ed.removeSpan(targetSpan)
            val newSpan = createPollSpan(newSpec)
            val replacement = OBJECT_REPLACEMENT_CHAR
            ed.replace(start, end, replacement)
            ed.setSpan(newSpan, start, start + replacement.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            isInternalUpdating = false
            requestLayout()
            invalidate()
        }
        onMarkdownChange?.invoke(exportToMarkdown())
    }

    fun removePollSpan(span: CreatorPollSpan) {
        val ed = text ?: return
        val start = ed.getSpanStart(span)
        val end = ed.getSpanEnd(span)
        if (start >= 0 && end > start) {
            isInternalUpdating = true
            val deleteStart = if (start > 0 && ed[start - 1] == '\n') start - 1 else start
            val deleteEnd = if (end < ed.length && ed[end] == '\n') end + 1 else end
            ed.removeSpan(span)
            ed.delete(deleteStart, deleteEnd)
            isInternalUpdating = false
            onMarkdownChange?.invoke(exportToMarkdown())
        } else {
            ed.removeSpan(span)
        }
    }

    private fun createPollSpan(spec: PollBuilderSpec): CreatorPollSpan {
        return CreatorPollSpan(
            spec = spec,
            context = context,
            view = this,
            onEdit = { span, sp ->
                onEditPoll?.invoke(span, sp)
            },
            onRemove = { span ->
                removePollSpan(span)
            }
        )
    }

    fun insertMedia(media: AttachedMedia) {
        val ed = text ?: return
        val cursor = selectionStart.coerceAtLeast(0)
        val sb = SpannableStringBuilder()
        val isStartOfLine = cursor == 0 || (cursor > 0 && ed[cursor - 1] == '\n')
        if (!isStartOfLine) sb.append("\n")
        val spanStart = sb.length
        sb.append(OBJECT_REPLACEMENT_CHAR)
        sb.setSpan(
            createSpan(media),
            spanStart,
            sb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        // 避免重复叠加换行：若光标后已有换行，则无需再追加 \n
        val hasTrailingNewline = cursor < ed.length && ed[cursor] == '\n'
        if (!hasTrailingNewline) {
            sb.append("\n")
        }

        val end = selectionEnd.coerceAtLeast(cursor)
        ed.replace(cursor, end, sb)
        val newCaret = (cursor + sb.length).coerceIn(0, ed.length)
        setSelection(newCaret)
        requestFocus()
    }

    fun syncAttachments(attachments: List<AttachedMedia>) {
        val ed = text ?: return
        val currentSpans = ed.getSpans(0, ed.length, CreatorMediaSpan::class.java)
        val currentIds = currentSpans.map { it.media.id }.toSet()
        val newAttachments = attachments.filter { it.id !in currentIds }
        if (newAttachments.isNotEmpty()) {
            for (newMedia in newAttachments) {
                insertMedia(newMedia)
            }
        }
    }

    fun removeMediaSpan(mediaId: String) {
        val ed = text ?: return
        val spans = ed.getSpans(0, ed.length, CreatorMediaSpan::class.java)
        for (span in spans) {
            if (span.media.id == mediaId) {
                val start = ed.getSpanStart(span)
                val end = ed.getSpanEnd(span)
                if (start >= 0 && end > start) {
                    isInternalUpdating = true
                    val deleteStart = if (start > 0 && ed[start - 1] == '\n') start - 1 else start
                    val deleteEnd = if (end < ed.length && ed[end] == '\n') end + 1 else end
                    ed.removeSpan(span)
                    ed.delete(deleteStart, deleteEnd)
                    isInternalUpdating = false
                    onMarkdownChange?.invoke(exportToMarkdown())
                } else {
                    ed.removeSpan(span)
                }
                break
            }
        }
    }

    fun setInitialMarkdown(raw: String, attachments: List<AttachedMedia>) {
        isInternalUpdating = true
        val matches = mutableListOf<InitialSpanItem>()

        for (media in attachments) {
            val shortUrl = media.uploaded.shortUrl
            if (shortUrl.isBlank()) continue
            val pattern = Regex("""(!?\[[^\]]*\]\(${Regex.escape(shortUrl)}\))""")
            val m = pattern.find(raw)
            if (m != null) {
                matches.add(InitialSpanItem.Media(m.range, media))
            }
        }

        val pollRegex = Regex("""(?s)\[poll(?:\s+[^\]]*)?\](.*?)\[/poll\]""")
        for (m in pollRegex.findAll(raw)) {
            val spec = PollBuilderSpec.fromBBCode(m.value)
            if (spec != null) {
                matches.add(InitialSpanItem.Poll(m.range, spec))
            }
        }

        if (matches.isEmpty() && attachments.isEmpty()) {
            setText(raw)
            setSelection(raw.length)
            isInternalUpdating = false
            return
        }

        val sb = SpannableStringBuilder()
        matches.sortBy { it.range.first }
        var cursor = 0
        for (match in matches) {
            if (match.range.first > cursor) {
                val textBefore = raw.substring(cursor, match.range.first)
                val trimmed = if (textBefore.endsWith("\n\n")) textBefore.trimEnd('\n') + "\n" else textBefore
                sb.append(trimmed)
            }
            if (sb.isNotEmpty() && !sb.endsWith("\n")) {
                sb.append("\n")
            }
            val spanStart = sb.length
            sb.append(OBJECT_REPLACEMENT_CHAR)
            when (match) {
                is InitialSpanItem.Media -> {
                    sb.setSpan(createSpan(match.media), spanStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is InitialSpanItem.Poll -> {
                    sb.setSpan(createPollSpan(match.spec), spanStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            sb.append("\n")
            cursor = match.range.last + 1
            while (cursor < raw.length && raw[cursor] == '\n') {
                cursor++
            }
        }
        if (cursor < raw.length) {
            sb.append(raw.substring(cursor))
        }

        val matchedMediaIds = matches.filterIsInstance<InitialSpanItem.Media>().map { it.media.id }.toSet()
        val unplacedAttachments = attachments.filter { it.id !in matchedMediaIds }
        for (media in unplacedAttachments) {
            if (sb.isNotEmpty() && !sb.endsWith("\n")) sb.append("\n")
            val spanStart = sb.length
            sb.append(OBJECT_REPLACEMENT_CHAR)
            sb.setSpan(createSpan(media), spanStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.append("\n")
        }

        setText(sb)
        setSelection(sb.length)
        isInternalUpdating = false
    }

    fun exportToMarkdown(): String {
        val ed = text ?: return ""
        val mediaSpans = ed.getSpans(0, ed.length, CreatorMediaSpan::class.java).map { span ->
            Triple(ed.getSpanStart(span), ed.getSpanEnd(span), span.media.toMarkdown())
        }
        val pollSpans = ed.getSpans(0, ed.length, CreatorPollSpan::class.java).map { span ->
            Triple(ed.getSpanStart(span), ed.getSpanEnd(span), span.spec.toBBCode())
        }
        val allSpans = (mediaSpans + pollSpans).filter { it.first >= 0 && it.second > it.first }
            .sortedBy { it.first }

        if (allSpans.isEmpty()) return ed.toString().trimEnd()

        val sb = StringBuilder()
        var cursor = 0
        for ((start, end, md) in allSpans) {
            if (start > cursor) {
                val seg = ed.subSequence(cursor, start).toString()
                sb.append(seg.trimEnd('\n'))
            }
            if (sb.isNotEmpty()) {
                sb.append("\n\n")
            }
            sb.append(md)
            sb.append("\n\n")
            cursor = end
        }
        if (cursor < ed.length) {
            val tail = ed.subSequence(cursor, ed.length).toString()
            sb.append(tail.trimStart('\n'))
        }
        return sb.toString().trimEnd()
    }

    private fun createSpan(media: AttachedMedia): CreatorMediaSpan {
        return CreatorMediaSpan(
            media = media,
            context = context,
            view = this,
            onRemove = { m ->
                removeMediaSpan(m.id)
                onRemoveAttachment?.invoke(m.id)
            },
            onPreview = { m ->
                onPreviewImage?.invoke(m.previewUrl)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TopicCreatorSheet(
    state: TopicCreatorUiState,
    categories: List<Category>,
    onTitleChange: (String) -> Unit,
    onRawChange: (String) -> Unit,
    onCategoryChange: (Int?) -> Unit,
    onTagsChange: (List<String>) -> Unit,
    onSearchTags: (String) -> Unit = {},
    onAttach: (Uri) -> Unit,
    onRemoveAttachment: (String) -> Unit = {},
    onSaveDraft: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
    onClearNotice: () -> Unit,
) {
    val completionSource = LocalEditorSuggestionSource.current
    val keyboard = LocalSoftwareKeyboardController.current
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showPollDialog by remember { mutableStateOf(false) }
    var editingPollTarget by remember { mutableStateOf<Pair<CreatorPollSpan, PollBuilderSpec>?>(null) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showTagDialog by remember { mutableStateOf(false) }
    var showCloseConfirmDialog by remember { mutableStateOf(false) }
    var previewingImage by remember { mutableStateOf<String?>(null) }

    var editorView by remember { mutableStateOf<RichMarkdownEditorView?>(null) }

    LaunchedEffect(state.attachments) {
        editorView?.syncAttachments(state.attachments)
    }

    val appendTextToken = { token: String ->
        editorView?.insertToken(token)
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) onAttach(uri) },
    )
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> if (uri != null) onAttach(uri) },
    )

    val attemptClose = {
        if (state.savingDraft || state.submitting) {
            Unit
        } else if (state.hasUnsavedChanges) {
            showCloseConfirmDialog = true
        } else {
            onClose()
        }
    }

    BackHandler {
        when {
            showPollDialog -> {
                showPollDialog = false
                editingPollTarget = null
            }
            showEmojiPicker -> showEmojiPicker = false
            else -> attemptClose()
        }
    }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            kotlinx.coroutines.delay(2200)
            onClearNotice()
        }
    }

    val flattenedCategories = remember(categories) {
        creatableCategories(categories)
    }
    val categoryGroups = remember(flattenedCategories) {
        compactCategoryGroups(flattenedCategories)
    }
    val selectedCategory = remember(flattenedCategories, state.categoryId) {
        state.categoryId?.let { id -> flattenedCategories.firstOrNull { it.id == id } }
    }
    val selectedGroup = remember(categoryGroups, state.categoryId) {
        val targetId = state.categoryId ?: return@remember null
        categoryGroups.firstOrNull { (parent, levels) ->
            parent.id == targetId || levels.any { it.id == targetId }
        }
    }
    val selectedGroupVariants = remember(selectedGroup) {
        if (selectedGroup == null) {
            emptyList()
        } else {
            (listOf(selectedGroup.first) + selectedGroup.second.sortedBy { categoryLevelOf(it) })
                .distinctBy { it.id }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(IosTheme.colors.card)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        // 顶部操作栏：关闭 ✕ + 标题 + 保存 + 发布
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(IosTheme.colors.fieldBackground)
                    .clickable(enabled = !state.savingDraft && !state.submitting) { attemptClose() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "✕",
                    style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = IosTheme.colors.secondaryLabel,
                )
            }

            Spacer(Modifier.width(10.dp))

            Text(
                text = if (state.isReplyDraft) "编辑回复草稿" else "创建新话题",
                style = IosTheme.type.headline.copy(fontSize = 17.sp),
                color = IosTheme.colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            // 保存草稿按钮
            val canSave = state.canSaveDraft
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (canSave) IosTheme.colors.accent.copy(alpha = 0.12f)
                        else IosTheme.colors.fieldBackground,
                    )
                    .clickable(enabled = canSave) {
                        editorView?.exportToMarkdown()?.let { onRawChange(it) }
                        onSaveDraft(false)
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.savingDraft) "保存中…" else "保存",
                    style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = if (canSave) IosTheme.colors.accent else IosTheme.colors.tertiaryLabel,
                )
            }

            Spacer(Modifier.width(8.dp))

            // 发布按钮
            val canPublish = state.canSubmit
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (canPublish) IosTheme.colors.accent
                        else IosTheme.colors.accent.copy(alpha = 0.35f),
                    )
                    .clickable(enabled = canPublish) {
                        editorView?.exportToMarkdown()?.let { onRawChange(it) }
                        onSubmit()
                    }
                    .padding(horizontal = 15.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.submitting) "发布中…" else if (state.isReplyDraft) "发送" else "发布",
                    style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                )
            }
        }

        IosDivider()

        // 错误或保存成功轻提示
        state.error?.let { err ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IosTheme.colors.destructive.copy(alpha = 0.10f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = err,
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.destructive,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        state.notice?.let { msg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF52C41A).copy(alpha = 0.12f))
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "✓ $msg",
                    style = IosTheme.type.footnote.copy(fontWeight = FontWeight.Medium),
                    color = Color(0xFF389E0D),
                )
            }
        }

        if (!state.isReplyDraft) {
            // 分类与标签在同一行，高 38.dp，RoundedCornerShape(50) 胶囊形态，样式高度一致，无黄色底色
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 左侧分类胶囊：宽度充裕，未选择时也具有良好开阔度
                val dotColor = selectedCategory?.let { parseCategoryColor(it.color) } ?: IosTheme.colors.accent
                val baseName = selectedCategory?.let { categoryBaseNameOf(it.name) }
                val level = selectedCategory?.let { categoryLevelOf(it) } ?: 0
                val isRestricted = (level > 0) || (selectedCategory?.readRestricted == true)

                Row(
                    modifier = Modifier
                        .weight(1.15f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(50))
                        .background(IosTheme.colors.card)
                        .border(1.dp, IosTheme.colors.separator.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .clickable { showCategoryDialog = true }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selectedCategory != null) {
                        Box(
                            Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Spacer(Modifier.width(6.dp))
                        if (isRestricted) {
                            ComposerLockIcon(
                                tint = IosTheme.colors.secondaryLabel,
                                modifier = Modifier.size(12.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = if (level > 0) "$baseName Lv.$level" else baseName.orEmpty(),
                            style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                            color = IosTheme.colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    } else {
                        Text(
                            text = "选择分类…",
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.secondaryLabel,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "▾",
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.secondaryLabel,
                    )
                }

                // 右侧标签胶囊：与分类胶囊大小样式保持完全一致，根据当前分类下拉选择
                Box(modifier = Modifier.weight(1f)) {
                    var showTagDropdown by remember { mutableStateOf(false) }
                    var tagSearchQuery by remember { mutableStateOf("") }
                    val candidateTags: List<DiscourseTagInfo> = remember(state.availableTags, selectedCategory) {
                        if (state.availableTags.isNotEmpty()) state.availableTags
                        else fixedTagsForCategory(selectedCategory).map { DiscourseTagInfo(name = it, text = it, count = 0) }
                    }
                    val filteredCandidateTags = remember(candidateTags, tagSearchQuery) {
                        if (tagSearchQuery.isBlank()) candidateTags
                        else candidateTags.filter {
                            it.name.contains(tagSearchQuery.trim(), ignoreCase = true) ||
                            it.text.contains(tagSearchQuery.trim(), ignoreCase = true)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .clip(RoundedCornerShape(50))
                            .background(IosTheme.colors.card)
                            .border(1.dp, IosTheme.colors.separator.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .clickable { showTagDropdown = true }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ComposerTagIcon(
                            tint = if (state.tags.isNotEmpty()) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        if (state.tags.isEmpty()) {
                            Text(
                                text = "可选标签…",
                                style = IosTheme.type.subheadline,
                                color = IosTheme.colors.secondaryLabel,
                                maxLines = 1,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "+",
                                style = IosTheme.type.headline.copy(fontSize = 17.sp, fontWeight = FontWeight.Normal),
                                color = IosTheme.colors.secondaryLabel,
                            )
                        } else {
                            Text(
                                text = state.tags.joinToString(", "),
                                style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                                color = IosTheme.colors.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "▾",
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.secondaryLabel,
                            )
                        }
                    }

                    // 下拉选择菜单（根据分类动态调取 /tags/filter/search 返回的候选标签）
                    DropdownMenu(
                        expanded = showTagDropdown,
                        onDismissRequest = {
                            showTagDropdown = false
                            tagSearchQuery = ""
                        },
                        modifier = Modifier
                            .widthIn(min = 250.dp, max = 320.dp)
                            .heightIn(max = 340.dp)
                            .background(IosTheme.colors.card),
                    ) {
                        // 顶部必选标签组提示（如果有）
                        state.requiredTagGroupName?.let { groupName ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = 0.10f))
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = "要求至少选择 ${state.requiredTagMinCount} 个「$groupName」标签",
                                    style = IosTheme.type.caption.copy(fontSize = 11.5.sp),
                                    color = IosTheme.colors.accent,
                                )
                            }
                        }

                        // 顶部搜索过滤输入框（对齐参考图）
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(IosTheme.colors.fieldBackground)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            BasicTextField(
                                value = tagSearchQuery,
                                onValueChange = { query ->
                                    tagSearchQuery = query
                                    onSearchTags(query)
                                },
                                singleLine = true,
                                textStyle = IosTheme.type.caption.copy(color = IosTheme.colors.label, fontSize = 13.sp),
                                cursorBrush = SolidColor(IosTheme.colors.accent),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { innerField ->
                                    Box {
                                        if (tagSearchQuery.isEmpty()) {
                                            Text(
                                                text = "搜索…",
                                                style = IosTheme.type.caption.copy(fontSize = 13.sp),
                                                color = IosTheme.colors.tertiaryLabel,
                                            )
                                        }
                                        innerField()
                                    }
                                },
                            )
                        }

                        if (state.loadingTags) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IosActivityIndicator(diameter = 14.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "加载标签中…",
                                    style = IosTheme.type.caption,
                                    color = IosTheme.colors.secondaryLabel,
                                )
                            }
                        }

                        if (filteredCandidateTags.isEmpty() && !state.loadingTags) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (tagSearchQuery.isBlank()) "当前分类无可选标签" else "未找到匹配标签",
                                        style = IosTheme.type.caption,
                                        color = IosTheme.colors.secondaryLabel,
                                    )
                                },
                                onClick = {},
                                enabled = false,
                            )
                        } else {
                            for (tagItem in filteredCandidateTags) {
                                val isSelected = tagItem.name in state.tags
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 2.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f, fill = false),
                                            ) {
                                                // 浅灰背景标签徽章块，对齐参考图
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(
                                                            if (isSelected) IosTheme.colors.accent.copy(alpha = 0.12f)
                                                            else IosTheme.colors.fieldBackground
                                                        )
                                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                                ) {
                                                    Text(
                                                        text = tagItem.text.ifBlank { tagItem.name },
                                                        style = IosTheme.type.subheadline.copy(
                                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                            fontSize = 13.5.sp,
                                                        ),
                                                        color = if (isSelected) IosTheme.colors.accent else IosTheme.colors.label,
                                                    )
                                                }
                                                if (tagItem.count > 0) {
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = "x${tagItem.count}",
                                                        style = IosTheme.type.caption.copy(fontSize = 12.sp),
                                                        color = IosTheme.colors.secondaryLabel,
                                                    )
                                                }
                                            }
                                            if (isSelected) {
                                                Text(
                                                    text = "✓",
                                                    style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Bold),
                                                    color = IosTheme.colors.accent,
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        if (isSelected) onTagsChange(state.tags - tagItem.name)
                                        else onTagsChange(state.tags + tagItem.name)
                                    },
                                )
                            }
                        }

                        if (state.tags.isNotEmpty()) {
                            IosDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "清空已选标签 (${state.tags.size})",
                                        style = IosTheme.type.caption.copy(color = IosTheme.colors.destructive),
                                    )
                                },
                                onClick = { onTagsChange(emptyList()) },
                            )
                        }
                    }
                }
            }

            IosDivider()

            // 标题输入框 (带右侧 0/6 字符提示)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = state.title,
                    onValueChange = onTitleChange,
                    textStyle = IosTheme.type.headline.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IosTheme.colors.label,
                    ),
                    cursorBrush = SolidColor(IosTheme.colors.accent),
                    maxLines = 2,
                    modifier = Modifier.weight(1f),
                    decorationBox = { innerTextField ->
                        Box(Modifier.fillMaxWidth()) {
                            if (state.title.isEmpty()) {
                                Text(
                                    text = "输入标题，或在此处粘贴链接",
                                    style = IosTheme.type.headline.copy(
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Normal,
                                    ),
                                    color = IosTheme.colors.tertiaryLabel,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                Spacer(Modifier.width(8.dp))
                val titleLen = state.title.length
                Text(
                    text = "$titleLen / 6",
                    style = IosTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                    color = if (titleLen < 6) Color(0xFFFF453A) else IosTheme.colors.secondaryLabel,
                )
            }

            IosDivider()
        } else {
            // 回复草稿信息提示
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IosTheme.colors.groupedBackground.copy(alpha = 0.6f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.title.ifBlank { "回复话题 #${state.replyTopicId ?: ""}" },
                    style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                    color = IosTheme.colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IosDivider()
        }

        // 正文编辑区（所见即所得图文流：基于原生 EditText + ReplacementSpan，全光标连续穿越）
        val textColorInt = IosTheme.colors.label.toArgb()
        val hintColorInt = IosTheme.colors.tertiaryLabel.toArgb()
        val editorTextSizePx = with(LocalDensity.current) { 16.sp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    RichMarkdownEditorView(ctx).apply {
                        updateThemeColors(textColorInt, hintColorInt)
                        setCompletionSource(completionSource, categoryId = state.categoryId, includeGroups = true)
                        setInitialMarkdown(state.raw, state.attachments)
                        setOnMarkdownChangeListener { newRaw -> onRawChange(newRaw) }
                        setOnRemoveAttachmentListener { mediaId -> onRemoveAttachment(mediaId) }
                        setOnPreviewImageListener { previewUrl -> previewingImage = previewUrl }
                        setOnEditPollListener { span, spec ->
                            editingPollTarget = Pair(span, spec)
                            showPollDialog = true
                        }
                        editorView = this
                    }
                },
                update = { view ->
                    view.updateThemeColors(textColorInt, hintColorInt)
                    view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, editorTextSizePx)
                    view.setCompletionSource(completionSource, categoryId = state.categoryId, includeGroups = true)
                    view.setOnEditPollListener { span, spec ->
                        editingPollTarget = Pair(span, spec)
                        showPollDialog = true
                    }
                },
            )

            // 图片上传中悬浮提示卡片
            if (state.uploading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(IosTheme.colors.fieldBackground.copy(alpha = 0.95f))
                        .border(1.dp, IosTheme.colors.separator.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IosActivityIndicator(diameter = 16.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "正在上传图片并插入正文…",
                            style = IosTheme.type.footnote,
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                }
            }
        }

        IosDivider()

        // 底部工具栏：图片上传、文件上传、Emoji、快捷 Markdown、字数提示
        val canPickMedia = !state.uploading && !state.submitting && !state.savingDraft
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(IosTheme.colors.groupedBackground.copy(alpha = 0.5f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 上传图片
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = canPickMedia) {
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                contentAlignment = Alignment.Center,
            ) {
                ComposerImageIcon(
                    tint = if (canPickMedia) IosTheme.colors.secondaryLabel else IosTheme.colors.tertiaryLabel,
                )
            }

            Spacer(Modifier.width(4.dp))

            // 上传附件/文件
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = canPickMedia) {
                        filePicker.launch(arrayOf("*/*"))
                    },
                contentAlignment = Alignment.Center,
            ) {
                ComposerAttachmentIcon(
                    tint = if (canPickMedia) IosTheme.colors.secondaryLabel else IosTheme.colors.tertiaryLabel,
                )
            }

            Spacer(Modifier.width(4.dp))

            // Emoji 面板开关
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (showEmojiPicker) IosTheme.colors.accent.copy(alpha = 0.14f) else Color.Transparent,
                    )
                    .clickable(enabled = canPickMedia) {
                        if (!showEmojiPicker) keyboard?.hide()
                        showEmojiPicker = !showEmojiPicker
                    },
                contentAlignment = Alignment.Center,
            ) {
                ComposerEmojiIcon(
                    tint = if (showEmojiPicker) IosTheme.colors.accent
                    else if (canPickMedia) IosTheme.colors.secondaryLabel
                    else IosTheme.colors.tertiaryLabel,
                )
            }

            Spacer(Modifier.width(4.dp))

            // 粗体图标：与表情/图片/附件图标完全一致的 36.dp 规范与矢量绘制
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = canPickMedia) {
                        appendTextToken("**粗体文字**")
                    },
                contentAlignment = Alignment.Center,
            ) {
                ComposerBoldIcon(
                    tint = if (canPickMedia) IosTheme.colors.secondaryLabel else IosTheme.colors.tertiaryLabel,
                )
            }

            Spacer(Modifier.width(4.dp))

            // 投票图标：参照 Fluxdo PollBuilderDialog，点击弹出可视化投票构建器并在光标处插入所见即所得投票卡片
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (showPollDialog) IosTheme.colors.accent.copy(alpha = 0.14f) else Color.Transparent,
                    )
                    .clickable(enabled = canPickMedia) {
                        keyboard?.hide()
                        showEmojiPicker = false
                        editingPollTarget = null
                        showPollDialog = true
                    },
                contentAlignment = Alignment.Center,
            ) {
                ComposerPollIcon(
                    tint = if (showPollDialog) IosTheme.colors.accent
                    else if (canPickMedia) IosTheme.colors.secondaryLabel
                    else IosTheme.colors.tertiaryLabel,
                )
            }

            Spacer(Modifier.weight(1f))

            if (state.uploading) {
                IosActivityIndicator(diameter = 14.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "上传中…",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.secondaryLabel,
                )
            } else {
                Text(
                    text = "${state.raw.length} 字",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.tertiaryLabel,
                )
            }
        }

        if (showEmojiPicker) {
            IosDivider()
            QuickEmojiPicker(
                onSelect = { token -> appendTextToken(token) },
            )
        }
    }

    // 分类选择弹窗
    if (showCategoryDialog) {
        CategoryPickerDialog(
            groups = categoryGroups,
            selectedCategoryId = state.categoryId,
            onSelect = { id ->
                val newCat = flattenedCategories.firstOrNull { it.id == id }
                val newAllowed = fixedTagsForCategory(newCat)
                val validTags = state.tags.filter { it in newAllowed }
                if (validTags != state.tags) {
                    onTagsChange(validTags)
                }
                onCategoryChange(id)
                showCategoryDialog = false
            },
            onDismiss = { showCategoryDialog = false },
            includeAllLevels = true,
        )
    }

    // 标签选择弹窗（从固定列表中勾选，不同分类不同标签）
    if (showTagDialog) {
        TagPickerDialog(
            category = selectedCategory,
            currentTags = state.tags,
            onConfirm = { newTags ->
                onTagsChange(newTags)
                showTagDialog = false
            },
            onDismiss = { showTagDialog = false },
        )
    }

    // 投票构建器弹窗（支持全新创建与所见即所得卡片编辑回显）
    if (showPollDialog) {
        val currentRaw = editorView?.exportToMarkdown() ?: state.raw
        val suggestedPollName = remember(currentRaw) {
            nextAvailablePollName(currentRaw)
        }
        PollBuilderDialog(
            suggestedPollName = suggestedPollName,
            initialSpec = editingPollTarget?.second,
            onDismiss = {
                showPollDialog = false
                editingPollTarget = null
            },
            onConfirm = { resultSpec ->
                val target = editingPollTarget
                if (target != null) {
                    editorView?.updatePollSpan(target.first, resultSpec)
                } else {
                    editorView?.insertPoll(resultSpec)
                }
                showPollDialog = false
                editingPollTarget = null
            },
        )
    }

    // 关闭二次确认对话框
    // 关闭二次确认对话框（参考最新 UI：右上角关闭 X，居中标题与说明，垂直全宽胶囊按钮）
    if (showCloseConfirmDialog) {
        Dialog(onDismissRequest = { showCloseConfirmDialog = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(IosTheme.colors.card)
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 右上角关闭 ✕（点击关闭弹框，继续编辑）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { showCloseConfirmDialog = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "✕",
                            style = IosTheme.type.caption.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                }

                Text(
                    text = "保存草稿？",
                    style = IosTheme.type.largeTitle.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
                    color = IosTheme.colors.label,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = "当前有未保存的内容，关闭前是否\n将其保存为草稿？",
                    style = IosTheme.type.body.copy(fontSize = 15.sp, lineHeight = 22.sp),
                    color = IosTheme.colors.secondaryLabel,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(24.dp))

                // 蓝色胶囊主按钮：保存草稿并退出
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(IosTheme.colors.accent)
                        .clickable {
                            showCloseConfirmDialog = false
                            editorView?.exportToMarkdown()?.let { onRawChange(it) }
                            onSaveDraft(true)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "保存草稿并退出",
                        style = IosTheme.type.headline.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                        color = Color.White,
                    )
                }

                Spacer(Modifier.height(12.dp))

                // 浅红背景红字胶囊按钮：放弃更改
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFF453A).copy(alpha = 0.08f))
                        .border(1.dp, Color(0xFFFF453A).copy(alpha = 0.35f), RoundedCornerShape(50))
                        .clickable {
                            showCloseConfirmDialog = false
                            onClose()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "放弃更改",
                        style = IosTheme.type.headline.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                        color = Color(0xFFFF453A),
                    )
                }
            }
        }
    }

    previewingImage?.let { previewUrl ->
        org.linuxdo.android.ui.screen.ImageViewer(url = previewUrl) { previewingImage = null }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPickerDialog(
    groups: List<Pair<Category, List<Category>>>,
    selectedCategoryId: Int?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    includeAllLevels: Boolean = false,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(IosTheme.colors.card)
                .padding(vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "选择话题分类",
                    style = IosTheme.type.headline,
                    color = IosTheme.colors.label,
                    modifier = Modifier.weight(1f),
                )
                IosTextAction("关闭", color = IosTheme.colors.secondaryLabel, onClick = onDismiss)
            }

            Spacer(Modifier.height(8.dp))
            IosDivider()

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
            ) {
                items(groups, key = { it.first.id }) { (parent, levels) ->
                    val baseName = categoryBaseNameOf(parent.name)
                    val dotColor = parseCategoryColor(parent.color) ?: IosTheme.colors.accent
                    val variants = remember(parent, levels, includeAllLevels) {
                        (listOf(parent) + levels.sortedBy { categoryLevelOf(it) })
                            .distinctBy { it.id }
                            .filter { includeAllLevels || categoryLevelOf(it) in 0..3 }
                    }
                    val isGroupSelected = selectedCategoryId != null && variants.any { it.id.toInt() == selectedCategoryId }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isGroupSelected) IosTheme.colors.accent.copy(alpha = 0.06f)
                                else Color.Transparent,
                            )
                            .clickable { onSelect(parent.id.toInt()) }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(11.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(dotColor),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = baseName,
                                style = IosTheme.type.body.copy(fontWeight = FontWeight.SemiBold),
                                color = IosTheme.colors.label,
                                modifier = Modifier.weight(1f),
                            )

                            if (variants.size > 1) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    for (variant in variants) {
                                        val lvl = categoryLevelOf(variant)
                                        val isVariantSelected = selectedCategoryId == variant.id.toInt()
                                        val (pillBg, _, pillFg) = levelPillColors(lvl, IosTheme.colors.isDark)
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isVariantSelected) IosTheme.colors.accent else pillBg)
                                                .clickable { onSelect(variant.id.toInt()) }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                text = "Lv.$lvl",
                                                style = IosTheme.type.caption.copy(
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = if (isVariantSelected) Color.White else pillFg,
                                            )
                                        }
                                    }
                                }
                            } else if (selectedCategoryId == parent.id.toInt()) {
                                Text(
                                    text = "✓",
                                    style = IosTheme.type.headline,
                                    color = IosTheme.colors.accent,
                                )
                            }
                        }

                        if (!parent.description.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = parent.description,
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IosDivider()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagPickerDialog(
    category: Category?,
    currentTags: List<String>,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var workingTags by remember(currentTags) { mutableStateOf(currentTags.toSet()) }
    val availableTags = remember(category) { fixedTagsForCategory(category) }
    val categoryName = category?.let { categoryBaseNameOf(it.name) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(IosTheme.colors.card)
                .padding(20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "选择标签",
                        style = IosTheme.type.headline,
                        color = IosTheme.colors.label,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (categoryName != null) "分类「$categoryName」可选固定标签" else "可选固定标签列表",
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.secondaryLabel,
                    )
                }
                IosTextAction("关闭", color = IosTheme.colors.secondaryLabel, onClick = onDismiss)
            }

            Spacer(Modifier.height(14.dp))
            IosDivider()
            Spacer(Modifier.height(14.dp))

            if (availableTags.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "当前分类暂无可关联标签",
                        style = IosTheme.type.subheadline,
                        color = IosTheme.colors.secondaryLabel,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (tag in availableTags) {
                            val isSelected = tag in workingTags
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isSelected) IosTheme.colors.accent
                                        else IosTheme.colors.fieldBackground,
                                    )
                                    .clickable {
                                        workingTags = if (isSelected) {
                                            workingTags - tag
                                        } else {
                                            workingTags + tag
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (isSelected) "# $tag ✓" else "# $tag",
                                    style = IosTheme.type.subheadline.copy(
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (isSelected) Color.White else IosTheme.colors.label,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            IosDivider()
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "已选 ${workingTags.size} 个标签",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.secondaryLabel,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IosTextAction("清空", color = IosTheme.colors.secondaryLabel, onClick = { workingTags = emptySet() })
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(IosTheme.colors.accent)
                            .clickable {
                                onConfirm(workingTags.toList())
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "确定",
                            style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PollBuilderDialog(
    suggestedPollName: String? = null,
    initialSpec: PollBuilderSpec? = null,
    onDismiss: () -> Unit,
    onConfirm: (PollBuilderSpec) -> Unit,
) {
    val context = LocalContext.current
    var pollType by remember(initialSpec) { mutableStateOf(initialSpec?.type ?: POLL_TYPE_REGULAR) }
    var pollTitle by remember(initialSpec) { mutableStateOf(initialSpec?.title.orEmpty()) }
    val pollOptions = remember(initialSpec) {
        mutableStateListOf<String>().apply {
            if (!initialSpec?.options.isNullOrEmpty()) {
                addAll(initialSpec!!.options)
            } else {
                addAll(listOf("", ""))
            }
        }
    }
    var minText by remember(initialSpec) { mutableStateOf(initialSpec?.min?.toString() ?: "1") }
    var maxText by remember(initialSpec) { mutableStateOf(initialSpec?.max?.toString() ?: "2") }
    var stepText by remember(initialSpec) { mutableStateOf(initialSpec?.step?.toString() ?: "1") }
    var showAdvanced by remember(initialSpec) {
        mutableStateOf(
            initialSpec != null && (
                initialSpec.closeMillis != null ||
                initialSpec.results != "always" ||
                !initialSpec.publicVoter ||
                initialSpec.chartType != "bar"
            )
        )
    }
    var resultsVisibility by remember(initialSpec) { mutableStateOf(initialSpec?.results ?: "always") }
    var publicVoter by remember(initialSpec) { mutableStateOf(initialSpec?.publicVoter ?: true) }
    var chartType by remember(initialSpec) { mutableStateOf(initialSpec?.chartType ?: "bar") }
    var closeMillis by remember(initialSpec) { mutableStateOf(initialSpec?.closeMillis) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val validOptions = pollOptions.map { it.trim() }.filter { it.isNotEmpty() }
    val isNumber = pollType == POLL_TYPE_NUMBER

    val onTypeSelect = { newType: String ->
        pollType = newType
        errorMsg = null
        when (newType) {
            POLL_TYPE_MULTIPLE -> {
                minText = "1"
                maxText = validOptions.size.coerceIn(2, 999).toString()
            }
            POLL_TYPE_NUMBER -> {
                minText = "1"
                maxText = "10"
                stepText = "1"
            }
        }
    }

    val pickCloseDateTime = {
        val cal = java.util.Calendar.getInstance()
        if (closeMillis != null) {
            cal.timeInMillis = closeMillis!!
        } else {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
            cal.set(java.util.Calendar.HOUR_OF_DAY, 12)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
        }
        android.app.DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                android.app.TimePickerDialog(
                    context,
                    { _, hourOfDay, minute ->
                        val picked = java.util.Calendar.getInstance().apply {
                            set(year, month, dayOfMonth, hourOfDay, minute, 0)
                            set(java.util.Calendar.MILLISECOND, 0)
                        }
                        closeMillis = picked.timeInMillis
                    },
                    cal.get(java.util.Calendar.HOUR_OF_DAY),
                    cal.get(java.util.Calendar.MINUTE),
                    true,
                ).show()
            },
            cal.get(java.util.Calendar.YEAR),
            cal.get(java.util.Calendar.MONTH),
            cal.get(java.util.Calendar.DAY_OF_MONTH),
        ).apply {
            datePicker.minDate = System.currentTimeMillis()
        }.show()
    }

    val closeLabel = remember(closeMillis) {
        if (closeMillis == null) {
            "不自动关闭"
        } else {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(closeMillis!!))
        }
    }

    val validateAndSubmit = {
        val minVal = minText.trim().toIntOrNull()
        val maxVal = maxText.trim().toIntOrNull()
        val stepVal = stepText.trim().toIntOrNull()
        val opts = pollOptions.map { it.trim() }.filter { it.isNotEmpty() }

        when {
            pollType != POLL_TYPE_NUMBER && opts.isEmpty() -> {
                errorMsg = "至少需要填写 1 个有效投票选项"
            }
            pollType == POLL_TYPE_MULTIPLE && (minVal == null || maxVal == null || minVal < 1 || minVal > maxVal || maxVal > opts.size) -> {
                errorMsg = "需满足 1 ≤ 最少选 ≤ 至多选 ≤ 有效选项数(${opts.size})"
            }
            pollType == POLL_TYPE_NUMBER && (minVal == null || maxVal == null || stepVal == null || minVal < 0 || maxVal < minVal) -> {
                errorMsg = "需满足 0 ≤ 最小值 ≤ 最大值"
            }
            pollType == POLL_TYPE_NUMBER && (stepVal ?: 0) < 1 -> {
                errorMsg = "步长至少为 1"
            }
            pollType == POLL_TYPE_NUMBER && (((maxVal!! - minVal!! + 1).toDouble() / stepVal!!) < 2.0) -> {
                errorMsg = "评分范围除以步长至少要产生 2 个分值选项"
            }
            else -> {
                errorMsg = null
                val spec = PollBuilderSpec(
                    type = pollType,
                    results = resultsVisibility,
                    publicVoter = publicVoter,
                    chartType = chartType,
                    title = pollTitle,
                    options = opts,
                    min = if (pollType == POLL_TYPE_REGULAR) null else minVal,
                    max = if (pollType == POLL_TYPE_REGULAR) null else maxVal,
                    step = if (pollType == POLL_TYPE_NUMBER) stepVal else null,
                    closeMillis = closeMillis,
                    pollName = initialSpec?.pollName ?: suggestedPollName,
                    extraAttrs = initialSpec?.extraAttrs.orEmpty(),
                )
                onConfirm(spec)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(IosTheme.colors.card)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            // 1. 顶部栏：投票图标 + 标题 + 关闭按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ComposerPollIcon(
                    tint = IosTheme.colors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (initialSpec != null) "编辑投票" else "创建投票",
                    style = IosTheme.type.headline.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = IosTheme.colors.label,
                    modifier = Modifier.weight(1f),
                )
                IosTextAction("关闭", color = IosTheme.colors.secondaryLabel, onClick = onDismiss)
            }

            Spacer(Modifier.height(12.dp))

            // 2. 投票类型胶囊切换栏（单选 / 多选 / 评分）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(50))
                    .background(IosTheme.colors.fieldBackground)
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val typeTabs = listOf(
                    POLL_TYPE_REGULAR to "单选",
                    POLL_TYPE_MULTIPLE to "多选",
                    POLL_TYPE_NUMBER to "评分",
                )
                for ((typeKey, typeLabel) in typeTabs) {
                    val selected = pollType == typeKey
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) IosTheme.colors.accent else Color.Transparent)
                            .clickable { onTypeSelect(typeKey) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = typeLabel,
                            style = IosTheme.type.subheadline.copy(
                                fontSize = 13.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (selected) Color.White else IosTheme.colors.secondaryLabel,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 3. 中部可滚动表单区域
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 投票标题输入
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = "投票标题（可选）",
                        style = IosTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                        color = IosTheme.colors.secondaryLabel,
                    )
                    PollTextInputField(
                        value = pollTitle,
                        onValueChange = { pollTitle = it },
                        placeholder = "输入投票主题或问题…",
                    )
                }

                // 投票选项列表（单选/多选显示）
                if (!isNumber) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "投票选项",
                                style = IosTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                                color = IosTheme.colors.secondaryLabel,
                            )
                            Text(
                                text = "已填 ${validOptions.size} 项",
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.tertiaryLabel,
                            )
                        }

                        pollOptions.forEachIndexed { idx, optText ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(IosTheme.colors.accent.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = IosTheme.type.caption.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = IosTheme.colors.accent,
                                    )
                                }

                                Box(modifier = Modifier.weight(1f)) {
                                    PollTextInputField(
                                        value = optText,
                                        onValueChange = { newVal ->
                                            pollOptions[idx] = newVal
                                            if (errorMsg != null) errorMsg = null
                                        },
                                        placeholder = "选项 ${idx + 1}",
                                    )
                                }

                                val canRemove = pollOptions.size > 1
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (canRemove) IosTheme.colors.fieldBackground
                                            else Color.Transparent
                                        )
                                        .clickable(enabled = canRemove) {
                                            if (pollOptions.size > 1) {
                                                pollOptions.removeAt(idx)
                                                if (errorMsg != null) errorMsg = null
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "✕",
                                        style = IosTheme.type.caption.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                                        color = if (canRemove) IosTheme.colors.secondaryLabel else IosTheme.colors.tertiaryLabel.copy(alpha = 0.35f),
                                    )
                                }
                            }
                        }

                        // 添加选项按钮
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(IosTheme.colors.accent.copy(alpha = 0.10f))
                                .clickable {
                                    pollOptions.add("")
                                    if (pollType == POLL_TYPE_MULTIPLE) {
                                        val nextMax = (validOptions.size + 1).coerceAtLeast(2)
                                        if ((maxText.toIntOrNull() ?: 2) < nextMax) {
                                            maxText = nextMax.toString()
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "＋ 添加选项",
                                style = IosTheme.type.subheadline.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = IosTheme.colors.accent,
                            )
                        }
                    }
                }

                // 多选：至少选 / 至多选
                if (pollType == POLL_TYPE_MULTIPLE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "至少选",
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.secondaryLabel,
                            )
                            PollTextInputField(
                                value = minText,
                                onValueChange = { minText = it.filter { ch -> ch.isDigit() }; errorMsg = null },
                                placeholder = "1",
                                isNumber = true,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "至多选",
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.secondaryLabel,
                            )
                            PollTextInputField(
                                value = maxText,
                                onValueChange = { maxText = it.filter { ch -> ch.isDigit() }; errorMsg = null },
                                placeholder = "${validOptions.size.coerceAtLeast(2)}",
                                isNumber = true,
                            )
                        }
                    }
                }

                // 评分：最小值 / 最大值 / 步长
                if (isNumber) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("最小值", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                            PollTextInputField(
                                value = minText,
                                onValueChange = { minText = it.filter { ch -> ch.isDigit() }; errorMsg = null },
                                placeholder = "1",
                                isNumber = true,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("最大值", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                            PollTextInputField(
                                value = maxText,
                                onValueChange = { maxText = it.filter { ch -> ch.isDigit() }; errorMsg = null },
                                placeholder = "10",
                                isNumber = true,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("步长", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                            PollTextInputField(
                                value = stepText,
                                onValueChange = { stepText = it.filter { ch -> ch.isDigit() }; errorMsg = null },
                                placeholder = "1",
                                isNumber = true,
                            )
                        }
                    }
                }

                // 高级选项折叠开关（参照 Fluxdo _showAdvanced）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showAdvanced) "▾ 高级选项" else "▸ 高级选项",
                        style = IosTheme.type.subheadline.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = IosTheme.colors.secondaryLabel,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (showAdvanced) "收起" else "结果可见性 · 公开投票人 · 截止时间",
                        style = IosTheme.type.caption.copy(fontSize = 11.5.sp),
                        color = IosTheme.colors.tertiaryLabel,
                    )
                }

                if (showAdvanced) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(IosTheme.colors.fieldBackground.copy(alpha = 0.65f))
                            .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 结果可见性
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "结果可见性",
                                style = IosTheme.type.caption.copy(fontWeight = FontWeight.Medium),
                                color = IosTheme.colors.secondaryLabel,
                            )
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for ((resVal, resLabel) in POLL_RESULT_OPTIONS) {
                                    val selected = resultsVisibility == resVal
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (selected) IosTheme.colors.accent
                                                else IosTheme.colors.card
                                            )
                                            .border(
                                                0.5.dp,
                                                if (selected) IosTheme.colors.accent else IosTheme.colors.separator.copy(alpha = 0.6f),
                                                RoundedCornerShape(8.dp),
                                            )
                                            .clickable { resultsVisibility = resVal }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = resLabel,
                                            style = IosTheme.type.caption.copy(
                                                fontSize = 12.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (selected) Color.White else IosTheme.colors.label,
                                        )
                                    }
                                }
                            }
                        }

                        // 公开投票人
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "公开投票人",
                                    style = IosTheme.type.subheadline.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.label,
                                )
                                Text(
                                    text = "显示每个选项的具体投票用户头像与名单",
                                    style = IosTheme.type.caption.copy(fontSize = 11.5.sp),
                                    color = IosTheme.colors.tertiaryLabel,
                                )
                            }
                            IosSwitch(
                                checked = publicVoter,
                                onCheckedChange = { publicVoter = it },
                            )
                        }

                        // 图表类型（非评分模式展示）
                        if (!isNumber) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "图表样式",
                                    style = IosTheme.type.subheadline.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                    color = IosTheme.colors.label,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val chartTabs = listOf("bar" to "柱状图", "pie" to "饼图")
                                    for ((cKey, cLabel) in chartTabs) {
                                        val selected = chartType == cKey
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (selected) IosTheme.colors.accent else IosTheme.colors.card)
                                                .border(
                                                    0.5.dp,
                                                    if (selected) IosTheme.colors.accent else IosTheme.colors.separator.copy(alpha = 0.6f),
                                                    RoundedCornerShape(8.dp),
                                                )
                                                .clickable { chartType = cKey }
                                                .padding(horizontal = 12.dp, vertical = 5.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = cLabel,
                                                style = IosTheme.type.caption.copy(
                                                    fontSize = 12.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                color = if (selected) Color.White else IosTheme.colors.label,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 自动关闭时间
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "自动关闭",
                                style = IosTheme.type.subheadline.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                color = IosTheme.colors.label,
                            )
                            Spacer(Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(IosTheme.colors.card)
                                    .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .clickable { pickCloseDateTime() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = closeLabel,
                                    style = IosTheme.type.caption.copy(
                                        fontSize = 12.sp,
                                        fontWeight = if (closeMillis != null) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (closeMillis != null) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                                )
                            }
                            if (closeMillis != null) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(IosTheme.colors.card)
                                        .clickable { closeMillis = null },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "✕",
                                        style = IosTheme.type.caption.copy(fontSize = 12.sp),
                                        color = IosTheme.colors.secondaryLabel,
                                    )
                                }
                            }
                        }
                    }
                }

                // 校验错误提示
                errorMsg?.let { err ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(IosTheme.colors.destructive.copy(alpha = 0.10f))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = err,
                            style = IosTheme.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            color = IosTheme.colors.destructive,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            IosDivider()
            Spacer(Modifier.height(12.dp))

            // 4. 底部操作按钮：取消 + 插入投票
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(50))
                        .background(IosTheme.colors.fieldBackground)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "取消",
                        style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                        color = IosTheme.colors.label,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1.3f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(50))
                        .background(IosTheme.colors.accent)
                        .clickable { validateAndSubmit() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (initialSpec != null) "保存修改" else "插入投票",
                        style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun PollTextInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isNumber: Boolean = false,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(IosTheme.colors.fieldBackground)
            .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = if (isNumber) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            textStyle = IosTheme.type.subheadline.copy(
                fontSize = 14.sp,
                color = IosTheme.colors.label,
            ),
            cursorBrush = SolidColor(IosTheme.colors.accent),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { innerField ->
                Box(Modifier.fillMaxWidth()) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = IosTheme.type.subheadline.copy(fontSize = 14.sp),
                            color = IosTheme.colors.tertiaryLabel,
                        )
                    }
                    innerField()
                }
            },
        )
    }
}

// ==========================================
// ── Discourse 官方徽章展示组件 ──
// ==========================================

enum class BadgeFilterTab(val label: String) {
    All("全部"),
    Earned("已解锁"),
    Unearned("待解锁")
}

@Composable
fun UserBadgesSectionCard(
    badges: List<UserBadgeItem>?,
    isLoading: Boolean,
    onRefresh: (() -> Unit)?,
    onBadgeClick: (UserBadgeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = IosTheme.colors.isDark
    var selectedTab by remember { mutableStateOf(BadgeFilterTab.All) }

    val earnedCount = remember(badges) { badges?.count { it.isEarned } ?: 0 }
    val totalCount = remember(badges) { badges?.size ?: 0 }

    val filteredList = remember(badges, selectedTab) {
        val list = badges.orEmpty()
        when (selectedTab) {
            BadgeFilterTab.All -> list
            BadgeFilterTab.Earned -> list.filter { it.isEarned }
            BadgeFilterTab.Unearned -> list.filter { !it.isEarned }
        }
    }

    // 玻璃感卡片背景与微光边框 (与分类页/个人中心快捷卡片高度协同)
    val glassBg = if (isDark) {
        Brush.verticalGradient(
            listOf(
                Color(0xFF222428).copy(alpha = 0.88f),
                Color(0xFF1A1B1F).copy(alpha = 0.94f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0xFFFFFFFF).copy(alpha = 0.92f),
                Color(0xFFF7F8FA).copy(alpha = 0.98f)
            )
        )
    }
    val glassBorder = if (isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.18f),
                Color.White.copy(alpha = 0.05f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.95f),
                Color.Black.copy(alpha = 0.06f)
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(glassBg)
            .border(1.dp, glassBorder, RoundedCornerShape(18.dp))
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. 卡片顶栏：左侧标题与计数，右侧切页药丸
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "徽章展示",
                        style = IosTheme.type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = IosTheme.colors.label,
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (isDark) Color(0xFF2C2F36) else Color(0xFFEFF1F5)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (totalCount > 0) "$earnedCount/$totalCount" else "...",
                            style = IosTheme.type.caption.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = IosTheme.colors.accent,
                        )
                    }
                }

                // 右侧微型切页药丸 Tab
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isDark) Color(0xFF16171A) else Color(0xFFECEEF2))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BadgeFilterTab.entries.forEach { tab ->
                        val isSelected = tab == selectedTab
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isSelected) {
                                        if (isDark) Color(0xFF2E3138) else Color.White
                                    } else Color.Transparent
                                )
                                .clickable { selectedTab = tab }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tab.label,
                                style = IosTheme.type.caption.copy(
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (isSelected) IosTheme.colors.label else IosTheme.colors.secondaryLabel,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 2. 徽章主体展示区 (2行3列网格，支持左右平滑滑动翻页)
            if (isLoading && badges == null) {
                // 骨架屏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(3) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(IosTheme.colors.separator.copy(alpha = 0.25f))
                            )
                            Box(
                                modifier = Modifier
                                    .width(48.dp)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(IosTheme.colors.separator.copy(alpha = 0.2f))
                            )
                        }
                    }
                }
            } else if (filteredList.isEmpty()) {
                val canRetry = badges == null && onRefresh != null
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .then(if (canRetry) Modifier.clickable { onRefresh?.invoke() } else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            selectedTab == BadgeFilterTab.Earned -> "暂无已解锁的徽章"
                            canRetry -> "暂无徽章数据，点击重试"
                            else -> "暂无徽章数据"
                        },
                        style = IosTheme.type.caption,
                        color = if (canRetry) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                    )
                }
            } else {
                val pageItemsCount = 6 // 2 行 x 3 列
                val pageCount = (filteredList.size + pageItemsCount - 1) / pageItemsCount
                val pagerState = androidx.compose.foundation.pager.rememberPagerState(
                    pageCount = { pageCount.coerceAtLeast(1) }
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    androidx.compose.foundation.pager.HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp),
                    ) { pageIdx ->
                        val startIndex = pageIdx * pageItemsCount
                        val pageItems = filteredList.drop(startIndex).take(pageItemsCount)
                        val row1 = pageItems.take(3)
                        val row2 = pageItems.drop(3).take(3)

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // 第一行 (最多 3 个)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceAround,
                            ) {
                                row1.forEach { badge ->
                                    SingleBadgeItemView(badge = badge, onClick = { onBadgeClick(badge) })
                                }
                                repeat(3 - row1.size) {
                                    Spacer(Modifier.width(68.dp))
                                }
                            }
                            // 第二行 (最多 3 个)
                            if (row2.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceAround,
                                ) {
                                    row2.forEach { badge ->
                                        SingleBadgeItemView(badge = badge, onClick = { onBadgeClick(badge) })
                                    }
                                    repeat(3 - row2.size) {
                                        Spacer(Modifier.width(68.dp))
                                    }
                                }
                            }
                        }
                    }

                    // 底部多页小圆点指示器 (若多于 1 页)
                    if (pageCount > 1) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            repeat(pageCount) { p ->
                                val active = p == pagerState.currentPage
                                Box(
                                    modifier = Modifier
                                        .size(if (active) 6.dp else 4.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (active) IosTheme.colors.accent
                                            else IosTheme.colors.tertiaryLabel.copy(alpha = 0.5f)
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SingleBadgeItemView(
    badge: UserBadgeItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = IosTheme.colors.isDark

    // 金 (1)、银 (2)、铜 (3) 或待解锁深色质感圆盘
    val diskGradient = when {
        !badge.isEarned -> Brush.verticalGradient(
            listOf(
                Color(0xFF2C2D32).copy(alpha = 0.65f),
                Color(0xFF1E1F24).copy(alpha = 0.85f)
            )
        )
        badge.badgeTypeId == 1 -> Brush.linearGradient(
            listOf(Color(0xFFFFDF00), Color(0xFFFFA000), Color(0xFFFF6F00))
        )
        badge.badgeTypeId == 2 -> Brush.linearGradient(
            listOf(Color(0xFFFFFFFF), Color(0xFFCFD8DC), Color(0xFF90A4AE))
        )
        else -> Brush.linearGradient(
            listOf(Color(0xFFFFAB91), Color(0xFFFF7043), Color(0xFFD84315))
        )
    }

    val diskBorder = when {
        !badge.isEarned -> Color.White.copy(alpha = 0.10f)
        badge.badgeTypeId == 1 -> Color(0xFFFFECB3).copy(alpha = 0.75f)
        badge.badgeTypeId == 2 -> Color.White.copy(alpha = 0.85f)
        else -> Color(0xFFFFCCBC).copy(alpha = 0.70f)
    }

    Column(
        modifier = modifier
            .width(68.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(54.dp),
            contentAlignment = Alignment.Center,
        ) {
            // 圆盘底座 (带微光渐变与边框)
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(diskGradient)
                    .border(1.2.dp, diskBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                DiscourseBadgeIcon(
                    iconName = badge.icon,
                    imageUrl = badge.imageUrl,
                    isEarned = badge.isEarned,
                    badgeTypeId = badge.badgeTypeId,
                    modifier = Modifier.size(26.dp)
                )
            }

            // 若未获得，右下角带有优雅微型锁定小徽标 🔒
            if (!badge.isEarned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 1.dp, y = 1.dp)
                        .size(17.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1C1D21))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(9.dp)) {
                        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                            val stroke = Stroke(2.2f, cap = StrokeCap.Round)
                            // 锁身
                            drawRoundRect(
                                Color.White.copy(alpha = 0.85f),
                                topLeft = Offset(4f, 10f),
                                size = Size(16f, 12f),
                                cornerRadius = CornerRadius(2.5f, 2.5f)
                            )
                            // 锁梁
                            drawArc(
                                Color.White.copy(alpha = 0.85f),
                                startAngle = 180f,
                                sweepAngle = 180f,
                                useCenter = false,
                                topLeft = Offset(7f, 3f),
                                size = Size(10f, 12f),
                                style = stroke
                            )
                        }
                    }
                }
            } else if (badge.count > 1) {
                // 若多次获得，右上角显示 xN 计数气泡
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-2).dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "x${badge.count}",
                        style = IosTheme.type.caption.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        // 官方徽章名称 (居中，截断)
        Text(
            text = badge.name,
            style = IosTheme.type.caption.copy(
                fontSize = 11.5.sp,
                fontWeight = if (badge.isEarned) FontWeight.Medium else FontWeight.Normal
            ),
            color = if (badge.isEarned) IosTheme.colors.label else IosTheme.colors.secondaryLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DiscourseBadgeIcon(
    iconName: String?,
    imageUrl: String?,
    isEarned: Boolean,
    badgeTypeId: Int,
    modifier: Modifier = Modifier,
) {
    if (!imageUrl.isNullOrBlank()) {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            modifier = modifier.clip(CircleShape),
        )
        return
    }

    val iconColor = if (isEarned) {
        if (badgeTypeId == 2) Color(0xFF455A64) else Color.White
    } else {
        Color.White.copy(alpha = 0.45f)
    }

    val name = iconName?.lowercase(Locale.ROOT)?.removePrefix("fa-")?.removePrefix("fab-")?.removePrefix("far-").orEmpty()

    Canvas(modifier = modifier) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when {
                name.contains("pen") || name.contains("edit") -> {
                    // 铅笔 / 编辑图标
                    val p = Path().apply {
                        moveTo(4f, 20f); lineTo(8f, 19f); lineTo(19f, 8f); lineTo(16f, 5f); lineTo(5f, 16f); close()
                    }
                    drawPath(p, iconColor, style = stroke)
                    drawLine(iconColor, Offset(13f, 8f), Offset(16f, 11f), strokeWidth = 2f)
                }
                name.contains("heart") || name.contains("like") -> {
                    // 爱心
                    val h = Path().apply {
                        moveTo(12f, 20f)
                        cubicTo(6f, 15f, 3f, 11f, 3f, 7.5f)
                        cubicTo(3f, 4.5f, 5.5f, 3f, 8f, 3f)
                        cubicTo(10f, 3f, 11.5f, 4.2f, 12f, 5.5f)
                        cubicTo(12.5f, 4.2f, 14f, 3f, 16f, 3f)
                        cubicTo(18.5f, 3f, 21f, 4.5f, 21f, 7.5f)
                        cubicTo(21f, 11f, 18f, 15f, 12f, 20f)
                        close()
                    }
                    drawPath(h, iconColor)
                }
                name.contains("link") -> {
                    // 锁链
                    val l1 = Path().apply {
                        moveTo(10f, 13f); lineTo(8f, 15f)
                        cubicTo(6.5f, 16.5f, 6.5f, 19f, 8f, 20.5f)
                        cubicTo(9.5f, 22f, 12f, 22f, 13.5f, 20.5f)
                        lineTo(15.5f, 18.5f)
                    }
                    val l2 = Path().apply {
                        moveTo(14f, 11f); lineTo(16f, 9f)
                        cubicTo(17.5f, 7.5f, 17.5f, 5f, 16f, 3.5f)
                        cubicTo(14.5f, 2f, 12f, 2f, 10.5f, 3.5f)
                        lineTo(8.5f, 5.5f)
                    }
                    drawPath(l1, iconColor, style = stroke)
                    drawPath(l2, iconColor, style = stroke)
                    drawLine(iconColor, Offset(9.5f, 14.5f), Offset(14.5f, 9.5f), strokeWidth = 2.2f, cap = StrokeCap.Round)
                }
                name.contains("smile") || name.contains("emoji") || name.contains("face") -> {
                    // 笑脸
                    drawCircle(iconColor, 8.5f, center = Offset(12f, 12f), style = stroke)
                    drawCircle(iconColor, 1.2f, center = Offset(8.5f, 9.5f))
                    drawCircle(iconColor, 1.2f, center = Offset(15.5f, 9.5f))
                    drawArc(
                        color = iconColor,
                        startAngle = 20f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(7f, 9f),
                        size = Size(10f, 8f),
                        style = stroke
                    )
                }
                name.contains("cube") || name.contains("box") || name.contains("onebox") -> {
                    // 立方体
                    val box = Path().apply {
                        moveTo(12f, 3f); lineTo(20f, 7.5f); lineTo(20f, 16.5f); lineTo(12f, 21f); lineTo(4f, 16.5f); lineTo(4f, 7.5f); close()
                    }
                    drawPath(box, iconColor, style = stroke)
                    drawLine(iconColor, Offset(12f, 3f), Offset(12f, 12f), strokeWidth = 2f)
                    drawLine(iconColor, Offset(12f, 12f), Offset(20f, 7.5f), strokeWidth = 2f)
                    drawLine(iconColor, Offset(12f, 12f), Offset(4f, 7.5f), strokeWidth = 2f)
                }
                name.contains("user") -> {
                    // 人像
                    drawCircle(iconColor, 4.5f, center = Offset(12f, 7.5f), style = stroke)
                    val body = Path().apply {
                        moveTo(4.5f, 20f); cubicTo(4.5f, 15f, 8f, 14f, 12f, 14f); cubicTo(16f, 14f, 19.5f, 15f, 19.5f, 20f)
                    }
                    drawPath(body, iconColor, style = stroke)
                }
                name.contains("flag") -> {
                    drawLine(iconColor, Offset(5f, 3f), Offset(5f, 21f), strokeWidth = 2.4f, cap = StrokeCap.Round)
                    val f = Path().apply {
                        moveTo(5f, 4f); lineTo(17f, 7.5f); lineTo(5f, 11f); close()
                    }
                    drawPath(f, iconColor)
                }
                name.contains("book") -> {
                    drawRoundRect(iconColor, topLeft = Offset(4f, 4f), size = Size(16f, 16f), cornerRadius = CornerRadius(2.5f, 2.5f), style = stroke)
                    drawLine(iconColor, Offset(9f, 4f), Offset(9f, 20f), strokeWidth = 1.8f)
                }
                name.contains("eye") -> {
                    drawOval(iconColor, topLeft = Offset(2f, 6.5f), size = Size(20f, 11f), style = stroke)
                    drawCircle(iconColor, 3f, center = Offset(12f, 12f))
                }
                else -> {
                    // 通用精美八角星芒勋章
                    val star = Path().apply {
                        moveTo(12f, 3f); lineTo(14.5f, 7.5f); lineTo(19.5f, 8f); lineTo(16f, 12f); lineTo(17f, 17f)
                        lineTo(12f, 14.5f); lineTo(7f, 17f); lineTo(8f, 12f); lineTo(4.5f, 8f); lineTo(9.5f, 7.5f); close()
                    }
                    drawPath(star, iconColor)
                }
            }
        }
    }
}

@Composable
private fun BadgeDetailDialog(
    badge: UserBadgeItem,
    onDismiss: () -> Unit,
) {
    val isDark = IosTheme.colors.isDark

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 340.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    if (isDark) Color(0xFF1E2024) else Color.White
                )
                .border(
                    1.dp,
                    if (isDark) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.08f),
                    RoundedCornerShape(22.dp)
                )
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 徽章大圆盘 (72dp)
            val diskGradient = when {
                !badge.isEarned -> Brush.verticalGradient(
                    listOf(Color(0xFF2C2D32), Color(0xFF1E1F24))
                )
                badge.badgeTypeId == 1 -> Brush.linearGradient(
                    listOf(Color(0xFFFFDF00), Color(0xFFFFA000), Color(0xFFFF6F00))
                )
                badge.badgeTypeId == 2 -> Brush.linearGradient(
                    listOf(Color(0xFFFFFFFF), Color(0xFFCFD8DC), Color(0xFF90A4AE))
                )
                else -> Brush.linearGradient(
                    listOf(Color(0xFFFFAB91), Color(0xFFFF7043), Color(0xFFD84315))
                )
            }
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(diskGradient)
                    .border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                DiscourseBadgeIcon(
                    iconName = badge.icon,
                    imageUrl = badge.imageUrl,
                    isEarned = badge.isEarned,
                    badgeTypeId = badge.badgeTypeId,
                    modifier = Modifier.size(36.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            // 徽章名称
            Text(
                text = badge.name,
                style = IosTheme.type.headline.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                color = IosTheme.colors.label,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(4.dp))

            // 勋章等级标签
            val (badgeTypeName, badgeTypeColor) = when (badge.badgeTypeId) {
                1 -> Pair("🎖️ 黄金勋章", Color(0xFFFFB300))
                2 -> Pair("🥈 白银勋章", Color(0xFF90A4AE))
                else -> Pair("🥉 青铜勋章", Color(0xFFFF7043))
            }
            Text(
                text = badgeTypeName,
                style = IosTheme.type.caption.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                color = badgeTypeColor,
            )

            Spacer(Modifier.height(12.dp))

            // 官方描述
            if (!badge.description.isNullOrBlank()) {
                Text(
                    text = badge.description,
                    style = IosTheme.type.body.copy(fontSize = 13.5.sp),
                    color = IosTheme.colors.label.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(12.dp))
            }

            // 达成状态
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (badge.isEarned) {
                            Color(0xFF34C759).copy(alpha = 0.12f)
                        } else {
                            if (isDark) Color(0xFF2B2D33) else Color(0xFFF2F4F7)
                        }
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (badge.isEarned) {
                        val timeStr = badge.grantedAt?.take(10) ?: ""
                        if (timeStr.isNotBlank()) "✅ 已于 $timeStr 获得" else "✅ 已达成解锁条件"
                    } else {
                        "🔒 尚未达成解锁条件"
                    },
                    style = IosTheme.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = if (badge.isEarned) Color(0xFF34C759) else IosTheme.colors.secondaryLabel,
                )
            }

            if (badge.grantCount > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "全站已有 ${badge.grantCount} 位佬友达成",
                    style = IosTheme.type.caption.copy(fontSize = 11.sp),
                    color = IosTheme.colors.secondaryLabel.copy(alpha = 0.7f),
                )
            }

            Spacer(Modifier.height(16.dp))

            // 关闭按钮
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(IosTheme.colors.accent)
                    .clickable(onClick = onDismiss)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "我知道了",
                    style = IosTheme.type.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                )
            }
        }
    }
}



/** 辅助悬浮球设置界面的拖拽排序三条杠手柄图标。 */
@Composable
private fun DragHandleIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = 18.dp, height = 14.dp)) {
        val strokeWidth = 1.9.dp.toPx()
        val spacing = 4.8.dp.toPx()
        val startX = 1.dp.toPx()
        val endX = size.width - 1.dp.toPx()
        for (i in 0..2) {
            val y = i * spacing + strokeWidth / 2f + 1.dp.toPx()
            drawLine(
                color = tint,
                start = Offset(startX, y),
                end = Offset(endX, y),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** 辅助悬浮球设置界面的纯矢量手绘功能图标徽章。 */
@Composable
private fun FloatingActionSettingBadge(action: FloatingAction, modifier: Modifier = Modifier) {
    val (bgColor, actionTint) = when (action) {
        FloatingAction.CreateTopic -> Color(0xFFFF5722).copy(alpha = 0.15f) to Color(0xFFFF5722)
        FloatingAction.Bookmarks -> Color(0xFFFAAD14).copy(alpha = 0.15f) to Color(0xFFFAAD14)
        FloatingAction.Following -> Color(0xFF2979FF).copy(alpha = 0.15f) to Color(0xFF2979FF)
        FloatingAction.Likes -> Color(0xFFFF4D4F).copy(alpha = 0.15f) to Color(0xFFFF4D4F)
        FloatingAction.Replies -> Color(0xFF00BFA5).copy(alpha = 0.15f) to Color(0xFF00BFA5)
        FloatingAction.Sort -> Color(0xFFFFB300).copy(alpha = 0.15f) to Color(0xFFFF9800)
        FloatingAction.Drafts -> Color(0xFFAB47BC).copy(alpha = 0.15f) to Color(0xFF8E24AA)
        FloatingAction.Search -> Color(0xFF26A69A).copy(alpha = 0.15f) to Color(0xFF00897B)
        FloatingAction.Categories -> Color(0xFF29B6F6).copy(alpha = 0.15f) to Color(0xFF0288D1)
        FloatingAction.History -> Color(0xFF7E57C2).copy(alpha = 0.15f) to Color(0xFF7E57C2)
        FloatingAction.Connect -> Color(0xFF1E88E5).copy(alpha = 0.15f) to Color(0xFF1E88E5)
        FloatingAction.Chat -> Color(0xFFE91E63).copy(alpha = 0.15f) to Color(0xFFE91E63)
        FloatingAction.Apps -> Color(0xFF07C160).copy(alpha = 0.15f) to Color(0xFF07C160)
        FloatingAction.LdcStore -> Color(0xFFF59E0B).copy(alpha = 0.15f) to Color(0xFFF59E0B)
        FloatingAction.LdcMail -> Color(0xFF007AFF).copy(alpha = 0.15f) to Color(0xFF007AFF)
    }

    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(17.dp)) {
            scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                val stroke = Stroke(width = 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                when (action) {
                    FloatingAction.CreateTopic -> {
                        val p = Path().apply { moveTo(3f, 13f); lineTo(6f, 12f); lineTo(13f, 5f); lineTo(11f, 3f); lineTo(4f, 10f); close() }
                        drawPath(p, actionTint, style = Stroke(1.8f))
                    }
                    FloatingAction.Bookmarks -> {
                        val bm = Path().apply {
                            moveTo(6.5f, 4.5f); lineTo(17.5f, 4.5f); lineTo(17.5f, 19.5f); lineTo(12f, 15.5f); lineTo(6.5f, 19.5f); close()
                        }
                        drawPath(bm, actionTint, style = stroke)
                        drawLine(actionTint, Offset(9.5f, 9.5f), Offset(14.5f, 9.5f), strokeWidth = 2.1f, cap = StrokeCap.Round)
                    }
                    FloatingAction.Following -> {
                        drawCircle(actionTint, 3.2f, Offset(9f, 7.5f), style = stroke)
                        val shoulder = Path().apply {
                            moveTo(3.5f, 19.5f); cubicTo(3.5f, 15f, 6.5f, 13.5f, 9f, 13.5f); cubicTo(11.5f, 13.5f, 14.5f, 15f, 14.5f, 19.5f)
                        }
                        drawPath(shoulder, actionTint, style = stroke)
                        drawLine(actionTint, Offset(18.5f, 8f), Offset(18.5f, 14f), strokeWidth = 2.1f, cap = StrokeCap.Round)
                        drawLine(actionTint, Offset(15.5f, 11f), Offset(21.5f, 11f), strokeWidth = 2.1f, cap = StrokeCap.Round)
                    }
                    FloatingAction.Likes -> {
                        val thumb = Path().apply {
                            moveTo(4.5f, 12f); lineTo(4.5f, 19.5f); lineTo(7.5f, 19.5f); lineTo(7.5f, 12f); close()
                        }
                        drawPath(thumb, actionTint, style = stroke)
                        val palm = Path().apply {
                            moveTo(7.5f, 13f); lineTo(10.5f, 11f); lineTo(12.5f, 4.5f)
                            cubicTo(13.2f, 3.5f, 14.5f, 3.5f, 15f, 4.5f)
                            cubicTo(15.2f, 5.5f, 14.2f, 8f, 13.5f, 10.5f)
                            lineTo(17.5f, 10.5f)
                            cubicTo(19f, 10.5f, 19.5f, 11.5f, 19.5f, 12.8f)
                            lineTo(19f, 17f)
                            cubicTo(18.8f, 18.2f, 17.8f, 19.5f, 16.5f, 19.5f)
                            lineTo(7.5f, 19.5f)
                        }
                        drawPath(palm, actionTint, style = stroke)
                    }
                    FloatingAction.Replies -> {
                        val reply = Path().apply {
                            moveTo(18.5f, 18f); cubicTo(18.5f, 11.5f, 14.5f, 8.5f, 9.5f, 8.5f)
                        }
                        drawPath(reply, actionTint, style = stroke)
                        val arrowHead = Path().apply {
                            moveTo(13.5f, 5f); lineTo(9f, 8.5f); lineTo(13.5f, 12f)
                        }
                        drawPath(arrowHead, actionTint, style = stroke)
                        drawLine(actionTint, Offset(5f, 19.5f), Offset(19f, 19.5f), strokeWidth = 1.9f, cap = StrokeCap.Round)
                    }
                    FloatingAction.Sort -> {
                        drawLine(actionTint, Offset(5f, 12f), Offset(5f, 4f), 1.8f)
                        val a1 = Path().apply { moveTo(3f, 6.5f); lineTo(5f, 4f); lineTo(7f, 6.5f) }
                        drawPath(a1, actionTint, style = Stroke(1.8f))
                        drawLine(actionTint, Offset(11f, 4f), Offset(11f, 12f), 1.8f)
                        val a2 = Path().apply { moveTo(9f, 9.5f); lineTo(11f, 12f); lineTo(13f, 9.5f) }
                        drawPath(a2, actionTint, style = Stroke(1.8f))
                    }
                    FloatingAction.Drafts -> {
                        val f = Path().apply { moveTo(2f, 4f); lineTo(6f, 4f); lineTo(8f, 6f); lineTo(14f, 6f); lineTo(14f, 13f); lineTo(2f, 13f); close() }
                        drawPath(f, actionTint, style = Stroke(1.6f))
                    }
                    FloatingAction.Search -> {
                        drawCircle(actionTint, 4f, Offset(7f, 7f), style = Stroke(1.8f))
                        drawLine(actionTint, Offset(10f, 10f), Offset(13.5f, 13.5f), 2f)
                    }
                    FloatingAction.Categories -> {
                        drawRoundRect(actionTint, Offset(3f, 3f), Size(4.2f, 4.2f), CornerRadius(1f, 1f), style = Stroke(1.6f))
                        drawRoundRect(actionTint, Offset(9f, 3f), Size(4.2f, 4.2f), CornerRadius(1f, 1f), style = Stroke(1.6f))
                        drawRoundRect(actionTint, Offset(3f, 9f), Size(4.2f, 4.2f), CornerRadius(1f, 1f), style = Stroke(1.6f))
                        drawRoundRect(actionTint, Offset(9f, 9f), Size(4.2f, 4.2f), CornerRadius(1f, 1f), style = Stroke(1.6f))
                    }
                    FloatingAction.History -> {
                        drawArc(color = actionTint, startAngle = 40f, sweepAngle = 280f, useCenter = false, topLeft = Offset(4f, 4f), size = Size(16f, 16f), style = stroke)
                        val arrow = Path().apply { moveTo(9.5f, 2.5f); lineTo(4f, 4.5f); lineTo(5.5f, 10f) }
                        drawPath(arrow, actionTint, style = stroke)
                        drawLine(actionTint, Offset(12f, 12f), Offset(12f, 7.5f), strokeWidth = 2.1f, cap = StrokeCap.Round)
                        drawLine(actionTint, Offset(12f, 12f), Offset(15.5f, 12f), strokeWidth = 2.1f, cap = StrokeCap.Round)
                    }
                    FloatingAction.Connect -> {
                        val l1 = Path().apply {
                            moveTo(10f, 13f); lineTo(8f, 15f); cubicTo(6.5f, 16.5f, 6.5f, 19f, 8f, 20.5f); cubicTo(9.5f, 22f, 12f, 22f, 13.5f, 20.5f); lineTo(15.5f, 18.5f)
                        }
                        val l2 = Path().apply {
                            moveTo(14f, 11f); lineTo(16f, 9f); cubicTo(17.5f, 7.5f, 17.5f, 5f, 16f, 3.5f); cubicTo(14.5f, 2f, 12f, 2f, 10.5f, 3.5f); lineTo(8.5f, 5.5f)
                        }
                        drawPath(l1, actionTint, style = stroke)
                        drawPath(l2, actionTint, style = stroke)
                        drawLine(actionTint, Offset(9.5f, 14.5f), Offset(14.5f, 9.5f), strokeWidth = 2.1f, cap = StrokeCap.Round)
                    }
                    FloatingAction.Chat -> {
                        val bubble = Path().apply {
                            moveTo(4.5f, 6f); cubicTo(4.5f, 4.5f, 5.5f, 4f, 7f, 4f); lineTo(17f, 4f)
                            cubicTo(18.5f, 4f, 19.5f, 4.5f, 19.5f, 6f); lineTo(19.5f, 14f)
                            cubicTo(19.5f, 15.5f, 18.5f, 16f, 17f, 16f); lineTo(9.5f, 16f)
                            lineTo(5.5f, 19.5f); lineTo(5.5f, 16f); lineTo(4.5f, 16f); close()
                        }
                        drawPath(bubble, actionTint, style = stroke)
                        drawCircle(actionTint, 1.1f, Offset(8.5f, 10f))
                        drawCircle(actionTint, 1.1f, Offset(12f, 10f))
                        drawCircle(actionTint, 1.1f, Offset(15.5f, 10f))
                    }
                    FloatingAction.Apps -> {
                        drawArc(color = actionTint, startAngle = 120f, sweepAngle = 250f, useCenter = false, topLeft = Offset(3.5f, 3.5f), size = Size(11f, 11f), style = stroke)
                        drawArc(color = actionTint, startAngle = -60f, sweepAngle = 250f, useCenter = false, topLeft = Offset(9.5f, 9.5f), size = Size(11f, 11f), style = stroke)
                    }
                    FloatingAction.LdcStore -> {
                        val bag = Path().apply {
                            moveTo(5f, 8f); lineTo(19f, 8f); lineTo(20.5f, 20f); lineTo(3.5f, 20f); close()
                        }
                        drawPath(bag, actionTint, style = stroke)
                        drawArc(actionTint, 180f, 180f, false, Offset(8f, 3f), Size(8f, 10f), style = stroke)
                    }
                    FloatingAction.LdcMail -> {
                        drawRoundRect(actionTint, Offset(3.5f, 5.5f), Size(17f, 13f), CornerRadius(2f, 2f), style = stroke)
                        val flap = Path().apply {
                            moveTo(4.5f, 7f); lineTo(12f, 13f); lineTo(19.5f, 7f)
                        }
                        drawPath(flap, actionTint, style = stroke)
                    }
                }
            }
        }
    }
}

/** 悬浮胶囊静止态透明度：保持原悬浮球 18% 低干扰透明度，触碰/拖拽/展开/新增暂存时恢复 100%。 */
internal const val UNIFIED_FLOATING_PILL_IDLE_ALPHA = 0.18f

private data class SettingPresetOption(
    val value: Float,
    val label: String,
    val recommended: Boolean = false,
)

private val FLOATING_BALL_OPACITY_PRESETS = listOf(
    SettingPresetOption(0.30f, "30% 极淡"),
    SettingPresetOption(0.60f, "60% 半透"),
    SettingPresetOption(0.85f, "85%", recommended = true),
    SettingPresetOption(1.00f, "100% 实色"),
)

private val FONT_SCALE_PRESETS = listOf(
    SettingPresetOption(0.85f, "85% 紧凑"),
    SettingPresetOption(1.00f, "100%", recommended = true),
    SettingPresetOption(1.10f, "110% 舒适"),
    SettingPresetOption(1.20f, "120% 大字"),
)

@Composable
private fun IosThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    stepSize: Float = 0.01f,
    contentDescriptionText: String,
    modifier: Modifier = Modifier,
) {
    val accent = IosTheme.colors.accent
    val inactiveTrack = if (IosTheme.colors.isDark) Color.White.copy(alpha = 0.16f) else Color(0xFFE5E8EC)
    val minVal = valueRange.start
    val maxVal = valueRange.endInclusive
    val span = (maxVal - minVal).coerceAtLeast(0.001f)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val thumbRadiusPx = with(LocalDensity.current) { 9.dp.toPx() }

    fun mapOffsetToValue(touchX: Float, widthPx: Float): Float {
        val usable = (widthPx - thumbRadiusPx * 2f).coerceAtLeast(1f)
        val fraction = ((touchX - thumbRadiusPx) / usable).coerceIn(0f, 1f)
        val raw = minVal + fraction * span
        return if (stepSize > 0f) {
            (kotlin.math.round(raw / stepSize) * stepSize).coerceIn(minVal, maxVal)
        } else {
            raw.coerceIn(minVal, maxVal)
        }
    }

    val fraction = ((value - minVal) / span).coerceIn(0f, 1f)
    Canvas(
        modifier = modifier
            .height(28.dp)
            .semantics { contentDescription = contentDescriptionText }
            .pointerInput(minVal, maxVal, stepSize) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    latestOnChange(mapOffsetToValue(down.position.x, size.width.toFloat()))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUp()) {
                            change.consume()
                            break
                        }
                        if (change.positionChange() != Offset.Zero) {
                            change.consume()
                            latestOnChange(mapOffsetToValue(change.position.x, size.width.toFloat()))
                        }
                    }
                }
            },
    ) {
        val trackHeightPx = 4.dp.toPx()
        val trackStart = thumbRadiusPx
        val trackEnd = (size.width - thumbRadiusPx).coerceAtLeast(trackStart)
        val centerY = size.height / 2f
        val thumbX = trackStart + (trackEnd - trackStart) * fraction
        val trackCorner = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f)

        drawRoundRect(
            color = inactiveTrack,
            topLeft = Offset(trackStart, centerY - trackHeightPx / 2f),
            size = Size((trackEnd - trackStart).coerceAtLeast(0f), trackHeightPx),
            cornerRadius = trackCorner,
        )
        drawRoundRect(
            color = accent,
            topLeft = Offset(trackStart, centerY - trackHeightPx / 2f),
            size = Size((thumbX - trackStart).coerceAtLeast(0f), trackHeightPx),
            cornerRadius = trackCorner,
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.08f),
            radius = 10.5.dp.toPx(),
            center = Offset(thumbX, centerY + 0.5.dp.toPx()),
        )
        drawCircle(
            color = accent,
            radius = thumbRadiusPx,
            center = Offset(thumbX, centerY),
        )
    }
}

@Composable
private fun PresetShowcaseCardFrame(
    title: String,
    currentValueText: String,
    currentValue: Float,
    presets: List<SettingPresetOption>,
    matchTolerance: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    stepSize: Float,
    canReset: Boolean,
    onSelectValue: (Float) -> Unit,
    onReset: () -> Unit,
    sliderDescription: String,
    presetThumbnail: @Composable (preset: SettingPresetOption) -> Unit,
) {
    val accent = IosTheme.colors.accent
    val density = LocalDensity.current
    val labelSp = with(density) { 11.dp.toSp() }
    val badgeSp = with(density) { 9.dp.toSp() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = IosTheme.type.headline.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Bold),
                color = IosTheme.colors.label,
                modifier = Modifier.weight(1f),
            )
            Text(
                currentValueText,
                style = IosTheme.type.subheadline.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                color = accent,
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { preset ->
                val isSelected = kotlin.math.abs(currentValue - preset.value) <= matchTolerance
                val outerShape = RoundedCornerShape(13.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectValue(preset.value) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(outerShape)
                            .then(
                                if (isSelected) {
                                    Modifier.border(1.8.dp, accent, outerShape)
                                } else Modifier,
                            )
                            .padding(2.5.dp),
                    ) {
                        presetThumbnail(preset)
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = preset.label,
                            fontSize = labelSp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) accent else IosTheme.colors.label.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                        )
                        if (preset.recommended) {
                            Spacer(Modifier.width(3.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = "推荐",
                                    fontSize = badgeSp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "精细微调",
                style = IosTheme.type.subheadline.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                color = IosTheme.colors.label,
            )
            IosThinSlider(
                value = currentValue,
                onValueChange = onSelectValue,
                valueRange = valueRange,
                stepSize = stepSize,
                contentDescriptionText = sliderDescription,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
            )
            Text(
                "恢复默认",
                style = IosTheme.type.subheadline.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                color = if (canReset) accent else IosTheme.colors.tertiaryLabel.copy(alpha = 0.55f),
                modifier = Modifier.clickable(enabled = canReset, onClick = onReset),
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMiniGradientBackdrop(isDark: Boolean) {
    val bgColors = if (isDark) {
        listOf(Color(0xFF3E2D4F), Color(0xFF283457), Color(0xFF1D4456))
    } else {
        listOf(Color(0xFFF6B7A6), Color(0xFFD6DDFF), Color(0xFF9AC9FA))
    }
    drawRect(
        brush = Brush.linearGradient(
            colors = bgColors,
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMiniMockTopicCard(
    top: Float,
    left: Float,
    cardWidth: Float,
    cardHeight: Float,
    cardColor: Color,
    titleLineColor: Color,
    subLineColor: Color,
    isDark: Boolean,
) {
    val r = cardHeight * 0.18f
    drawRoundRect(
        color = cardColor,
        topLeft = Offset(left, top),
        size = Size(cardWidth, cardHeight),
        cornerRadius = CornerRadius(r, r),
    )
    val avatarR = cardHeight * 0.14f
    val avatarCenter = Offset(left + cardWidth * 0.16f, top + cardHeight * 0.34f)
    drawCircle(color = Color(0xFF3B82F6), radius = avatarR, center = avatarCenter)
    val lineX = avatarCenter.x + avatarR + cardWidth * 0.06f
    drawRoundRect(
        color = titleLineColor,
        topLeft = Offset(lineX, top + cardHeight * 0.24f),
        size = Size(cardWidth * 0.56f, cardHeight * 0.11f),
        cornerRadius = CornerRadius(cardHeight * 0.055f, cardHeight * 0.055f),
    )
    drawRoundRect(
        color = subLineColor,
        topLeft = Offset(lineX, top + cardHeight * 0.42f),
        size = Size(cardWidth * 0.36f, cardHeight * 0.09f),
        cornerRadius = CornerRadius(cardHeight * 0.045f, cardHeight * 0.045f),
    )
    val chipTop = top + cardHeight * 0.66f
    val chipH = cardHeight * 0.16f
    val chipR = CornerRadius(chipH * 0.4f, chipH * 0.4f)
    drawRoundRect(
        color = Color(0xFF0EA5E9).copy(alpha = if (isDark) 0.35f else 0.24f),
        topLeft = Offset(left + cardWidth * 0.12f, chipTop),
        size = Size(cardWidth * 0.28f, chipH),
        cornerRadius = chipR,
    )
    drawRoundRect(
        color = Color(0xFFF59E0B).copy(alpha = if (isDark) 0.38f else 0.28f),
        topLeft = Offset(left + cardWidth * 0.45f, chipTop),
        size = Size(cardWidth * 0.24f, chipH),
        cornerRadius = chipR,
    )
}

@Composable
private fun FloatingBallOpacitySection(
    alpha: Float,
    onAlphaChange: (Float) -> Unit,
    singleAction: FloatingAction? = null,
) {
    val clamped = alpha.coerceIn(0.10f, 1.00f)
    val isDark = IosTheme.colors.isDark
    val canReset = kotlin.math.abs(clamped - UNIFIED_FLOATING_PILL_IDLE_ALPHA) >= 0.005f

    PresetShowcaseCardFrame(
        title = "悬浮球透明度",
        currentValueText = "当前 ${(clamped * 100).roundToInt()}%",
        currentValue = clamped,
        presets = FLOATING_BALL_OPACITY_PRESETS,
        matchTolerance = 0.025f,
        valueRange = 0.10f..1.00f,
        stepSize = 0.01f,
        canReset = canReset,
        onSelectValue = onAlphaChange,
        onReset = { onAlphaChange(UNIFIED_FLOATING_PILL_IDLE_ALPHA) },
        sliderDescription = "悬浮球透明度",
    ) { preset ->
        val thumbHaze = remember { HazeState() }
        val innerShape = RoundedCornerShape(10.5.dp)
        val contentColor = if (isDark) Color.White else Color(0xFF1C1C1E)
        val isSolid = preset.value >= 0.99f
        val ballFallback = if (isDark) Color(0xFF2C2C2E) else Color.White

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(innerShape),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .appGlassSource(thumbHaze),
            ) {
                drawMiniGradientBackdrop(isDark)
                val padX = size.width * 0.11f
                val cardW = size.width - padX * 2f
                val cardH = size.height * 0.36f
                val cardColor = if (isDark) Color(0xFF1E2433).copy(alpha = 0.90f) else Color.White.copy(alpha = 0.88f)
                val titleColor = if (isDark) Color.White.copy(alpha = 0.38f) else Color(0xFF64748B).copy(alpha = 0.36f)
                val subColor = if (isDark) Color.White.copy(alpha = 0.22f) else Color(0xFF94A3B8).copy(alpha = 0.28f)
                drawMiniMockTopicCard(size.height * 0.11f, padX, cardW, cardH, cardColor, titleColor, subColor, isDark)
                drawMiniMockTopicCard(size.height * 0.53f, padX, cardW, cardH, cardColor, titleColor, subColor, isDark)
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 5.dp, bottom = 5.dp)
                    .size(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val shadowAlpha = (0.16f * preset.value).coerceIn(0.03f, 0.18f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Black.copy(alpha = shadowAlpha), Color.Transparent),
                            center = Offset(size.width / 2f, size.height / 2f + 1.dp.toPx()),
                            radius = size.minDimension * 0.54f,
                        ),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(25.dp)
                        .graphicsLayer { this.alpha = preset.value }
                        .appFloatingGlassEffect(
                            state = if (isSolid) null else thumbHaze,
                            shape = CircleShape,
                            fallbackColor = ballFallback,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (singleAction != null) {
                        FloatingActionIcon(
                            action = singleAction,
                            tint = contentColor,
                            modifier = Modifier.size(12.dp),
                        )
                    } else {
                        Canvas(Modifier.size(12.dp)) {
                            scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                                val stroke = 2.4f
                                drawLine(contentColor, Offset(5.5f, 12f), Offset(18.5f, 12f), strokeWidth = stroke, cap = StrokeCap.Round)
                                drawLine(contentColor, Offset(12f, 5.5f), Offset(12f, 18.5f), strokeWidth = stroke, cap = StrokeCap.Round)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FontScaleSettingCard(
    fontScale: Float,
    onFontScale: (Float) -> Unit,
) {
    val clamped = fontScale.coerceIn(AppFontScale.MIN, AppFontScale.MAX)
    val isDark = IosTheme.colors.isDark
    val canReset = kotlin.math.abs(clamped - AppFontScale.DEFAULT) >= 0.01f
    val density = LocalDensity.current

    PresetShowcaseCardFrame(
        title = "字体大小",
        currentValueText = "当前 ${(clamped * 100).roundToInt()}%",
        currentValue = clamped,
        presets = FONT_SCALE_PRESETS,
        matchTolerance = 0.02f,
        valueRange = AppFontScale.MIN..AppFontScale.MAX,
        stepSize = 0.05f,
        canReset = canReset,
        onSelectValue = { onFontScale(AppFontScale.normalize(it)) },
        onReset = { onFontScale(AppFontScale.DEFAULT) },
        sliderDescription = "字体大小",
    ) { preset ->
        val innerShape = RoundedCornerShape(10.5.dp)
        val aaSp = with(density) { (15.5.dp * preset.value).toSp() }
        val cardColor = if (isDark) Color(0xFF1E2433).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.92f)
        val mainTextColor = if (isDark) Color.White else Color(0xFF1C1C1E)
        val barColor = if (isDark) Color.White.copy(alpha = 0.34f) else Color(0xFF64748B).copy(alpha = 0.32f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(innerShape),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawMiniGradientBackdrop(isDark)
                val padX = size.width * 0.11f
                val cardW = size.width - padX * 2f
                val cardH = size.height * 0.78f
                val top = size.height * 0.11f
                val r = size.width * 0.10f
                drawRoundRect(
                    color = cardColor,
                    topLeft = Offset(padX, top),
                    size = Size(cardW, cardH),
                    cornerRadius = CornerRadius(r, r),
                )
                drawCircle(
                    color = Color(0xFF3B82F6),
                    radius = size.width * 0.055f,
                    center = Offset(padX + cardW * 0.16f, top + cardH * 0.20f),
                )
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(padX + cardW * 0.27f, top + cardH * 0.16f),
                    size = Size(cardW * 0.56f, cardH * 0.08f),
                    cornerRadius = CornerRadius(cardH * 0.04f, cardH * 0.04f),
                )
                drawRoundRect(
                    color = Color(0xFF0EA5E9).copy(alpha = if (isDark) 0.36f else 0.24f),
                    topLeft = Offset(padX + cardW * 0.14f, top + cardH * 0.76f),
                    size = Size(cardW * 0.34f, cardH * 0.11f),
                    cornerRadius = CornerRadius(cardH * 0.05f, cardH * 0.05f),
                )
                drawRoundRect(
                    color = Color(0xFFF59E0B).copy(alpha = if (isDark) 0.38f else 0.28f),
                    topLeft = Offset(padX + cardW * 0.53f, top + cardH * 0.76f),
                    size = Size(cardW * 0.26f, cardH * 0.11f),
                    cornerRadius = CornerRadius(cardH * 0.05f, cardH * 0.05f),
                )
            }
            Text(
                text = "Aa",
                fontSize = aaSp,
                fontWeight = FontWeight.Bold,
                color = mainTextColor,
                maxLines = 1,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
internal fun SavedTopicsLayersIcon(
    tint: Color,
    modifier: Modifier = Modifier.size(18.dp),
) {
    Canvas(modifier = modifier) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.95f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val topLayer = Path().apply {
                moveTo(12f, 3.8f)
                lineTo(20.5f, 8.8f)
                lineTo(12f, 13.8f)
                lineTo(3.5f, 8.8f)
                close()
            }
            val bottomLayer = Path().apply {
                moveTo(3.5f, 13.8f)
                lineTo(12f, 18.8f)
                lineTo(20.5f, 13.8f)
            }
            drawPath(topLayer, tint, style = stroke)
            drawPath(bottomLayer, tint, style = stroke)
        }
    }
}

@Composable
internal fun SavedTopicChip(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    initialXRatio: Float = 0.95f,
    initialYRatio: Float = 1.0f,
    onPositionChange: (Float, Float) -> Unit = { _, _ -> },
    /** 磨玻璃背景源；必须来自胶囊之外的兄弟节点，不传则使用实色。 */
    hazeState: HazeState? = null,
    idleAlphaTarget: Float = LocalFloatingBallIdleAlpha.current,
) {
    val haptic = LocalHapticFeedback.current
    val latestOnClick by rememberUpdatedState(onClick)
    val latestOnPositionChange by rememberUpdatedState(onPositionChange)
    var isPressed by remember { mutableStateOf(false) }
    var isMoving by remember { mutableStateOf(false) }
    var highlightAdded by remember { mutableStateOf(false) }
    var previousCount by remember { mutableIntStateOf(count) }

    LaunchedEffect(count) {
        if (count > previousCount) {
            previousCount = count
            highlightAdded = true
            kotlinx.coroutines.delay(1_800L)
            highlightAdded = false
        } else {
            previousCount = count
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val pillHeight = 46.dp
        val pillHeightPx = with(density) { pillHeight.toPx() }
        val estimatedWidthDp = if (count > 99) 86.dp else if (count >= 10) 78.dp else 70.dp
        var measuredWidthPx by remember { mutableFloatStateOf(0f) }
        val effectiveWidthPx = if (measuredWidthPx > 1f) measuredWidthPx else with(density) { estimatedWidthDp.toPx() }

        val minX = with(density) { 10.dp.toPx() }
        val maxX = (screenWidthPx - effectiveWidthPx - minX).coerceAtLeast(minX)
        val minY = with(density) { 36.dp.toPx() }
        val maxY = (screenHeightPx - pillHeightPx - with(density) { 74.dp.toPx() }).coerceAtLeast(minY)

        var currentXPx by remember {
            mutableFloatStateOf((minX + initialXRatio.coerceIn(0f, 1f) * (maxX - minX)).coerceIn(minX, maxX))
        }
        var currentYPx by remember {
            mutableFloatStateOf((minY + initialYRatio.coerceIn(0f, 1f) * (maxY - minY)).coerceIn(minY, maxY))
        }

        LaunchedEffect(initialXRatio, initialYRatio, minX, maxX, minY, maxY) {
            if (!isMoving) {
                currentXPx = (minX + initialXRatio.coerceIn(0f, 1f) * (maxX - minX)).coerceIn(minX, maxX)
                currentYPx = (minY + initialYRatio.coerceIn(0f, 1f) * (maxY - minY)).coerceIn(minY, maxY)
            }
        }

        val pillAlpha by animateFloatAsState(
            targetValue = if (isPressed || isMoving || highlightAdded) 1f else idleAlphaTarget.coerceIn(0.10f, 1.00f),
            animationSpec = tween(220),
            label = "savedPillAlpha",
        )
        val movingScale by animateFloatAsState(
            targetValue = if (isMoving) 1.06f else 1f,
            animationSpec = tween(150),
            label = "savedMovingScale",
        )
        val pillShape = RoundedCornerShape(50)
        val contentColor = if (IosTheme.colors.isDark) Color.White else Color(0xFF1C1C1E)

        Row(
            modifier = Modifier
                .offset { IntOffset(currentXPx.roundToInt(), currentYPx.roundToInt()) }
                .height(pillHeight)
                .onSizeChanged { if (it.width > 0) measuredWidthPx = it.width.toFloat() }
                .graphicsLayer {
                    alpha = pillAlpha
                    scaleX = movingScale
                    scaleY = movingScale
                }
                .shadow(elevation = ((if (isMoving) 6f else 3.5f) * pillAlpha).dp, shape = pillShape, clip = false)
                .appFloatingGlassEffect(state = hazeState, shape = pillShape)
                .semantics { contentDescription = "打开暂存话题，共 $count 篇" }
                .pointerInput(minX, maxX, minY, maxY) {
                    detectHoldToDragGesture(
                        onPressChange = { isPressed = it },
                        onClick = { latestOnClick() },
                        onDragStart = {
                            isMoving = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDrag = { drag ->
                            currentXPx = (currentXPx + drag.x).coerceIn(minX, maxX)
                            currentYPx = (currentYPx + drag.y).coerceIn(minY, maxY)
                        },
                        onDragEnd = {
                            val finalXRatio = if (maxX > minX) ((currentXPx - minX) / (maxX - minX)).coerceIn(0f, 1f) else 0.95f
                            val finalYRatio = if (maxY > minY) ((currentYPx - minY) / (maxY - minY)).coerceIn(0f, 1f) else 1.0f
                            latestOnPositionChange(finalXRatio, finalYRatio)
                        },
                        onEndGesture = { isMoving = false },
                    )
                }
                .padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SavedTopicsLayersIcon(tint = contentColor, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (count > 99) "99+" else "$count",
                color = contentColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SavedTopicsSheet(
    entries: List<SavedTopic>,
    currentTopicId: Long?,
    busy: Boolean,
    notice: String?,
    canUndo: Boolean,
    onOpen: (SavedTopic) -> Unit,
    onRemove: (Long) -> Unit,
    onPin: (Long) -> Unit,
    onClear: () -> Unit,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val height = minOf(443f, androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.53f).dp
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = IosTheme.colors.groupedBackground,
        contentColor = IosTheme.colors.label,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("暂存话题", style = IosTheme.type.title3, color = IosTheme.colors.label)
            Text("  ${entries.size} / 10", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
            Spacer(Modifier.weight(1f))
            TextButton(enabled = !busy && entries.isNotEmpty(), onClick = { confirmClear = true }) {
                Text("全部清空", color = IosTheme.colors.accent)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.width(44.dp)) {
                Text("×", color = IosTheme.colors.secondaryLabel, fontSize = 23.sp)
            }
        }
        Text(
            "点卡片继续阅读 · 左滑移除 · 长按置顶",
            modifier = Modifier.padding(start = 20.dp, bottom = 14.dp),
            style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel,
        )
        if (entries.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().height(170.dp).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("还没有暂存话题", style = IosTheme.type.headline, color = IosTheme.colors.label)
                Spacer(Modifier.height(10.dp))
                Text("在话题右上角点“暂存”，下次从这里接着读",
                    style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
            }
        } else {
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.fillMaxWidth().height(height),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(entries, key = { it.topicId }) { entry ->
                    SavedTopicCard(
                        entry, entry.topicId == currentTopicId, busy,
                        onOpen = { onOpen(entry) },
                        onRemove = { onRemove(entry.topicId) },
                        onPin = { onPin(entry.topicId) },
                    )
                }
            }
        }
        if (notice != null) {
            SavedTopicsNotice(notice, canUndo, onUndo, Modifier.padding(12.dp))
        }
    }
    if (confirmClear) {
        ClearSavedTopicsDialog(
            count = entries.size,
            onDismiss = { confirmClear = false },
            onConfirm = { confirmClear = false; onClear() },
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SavedTopicCard(
    entry: SavedTopic,
    current: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onPin: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val dismiss = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = {
            if (it == androidx.compose.material3.SwipeToDismissBoxValue.Settled) true
            else if (it == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart && !busy) {
                onRemove()
                true
            } else false
        },
    )
    LaunchedEffect(busy) {
        if (!busy && dismiss.currentValue != androidx.compose.material3.SwipeToDismissBoxValue.Settled) dismiss.reset()
    }
    androidx.compose.material3.SwipeToDismissBox(
        state = dismiss,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = !busy,
        backgroundContent = {
            // 仅在左滑时绘制红色底，静止状态下不让它透出卡片。
            if (dismiss.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart) {
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(Color(0xFFE55D66)),
                    contentAlignment = Alignment.CenterEnd,
                ) { Text("移除", color = Color.White, modifier = Modifier.padding(end = 24.dp)) }
            }
        },
    ) {
        Box {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(IosTheme.colors.card)
                    .border(
                        if (current) 1.5.dp else 0.7.dp,
                        if (current) IosTheme.colors.accent else IosTheme.colors.separator,
                        RoundedCornerShape(16.dp),
                    )
                    .combinedClickable(enabled = !busy, onClick = onOpen, onLongClick = { menu = true })
                    .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            listOfNotNull(entry.categoryName, "已置顶".takeIf { entry.pinned }).joinToString(" · "),
                            style = IosTheme.type.caption, color = IosTheme.colors.accent,
                            modifier = Modifier.weight(1f, fill = false), maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        if (current) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "当前",
                                style = IosTheme.type.caption.copy(fontSize = 10.5.sp),
                                color = IosTheme.colors.accent,
                                maxLines = 1,
                                modifier = Modifier
                                    .border(0.75.dp, IosTheme.colors.accent, RoundedCornerShape(5.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Box(
                        Modifier.size(28.dp).clickable(enabled = !busy) { menu = true }
                            .semantics { contentDescription = "暂存操作：${entry.title}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("⋯", color = IosTheme.colors.secondaryLabel, fontSize = 20.sp)
                        androidx.compose.material3.DropdownMenu(
                            expanded = menu,
                            onDismissRequest = { menu = false },
                            containerColor = if (IosTheme.colors.isDark) IosTheme.colors.card else Color.White,
                            tonalElevation = 0.dp,
                            modifier = Modifier.background(if (IosTheme.colors.isDark) IosTheme.colors.card else Color.White),
                        ) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        PostActionIcon(PostAction.Pin, entry.pinned, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = if (entry.pinned) "取消置顶" else "置顶",
                                            color = if (entry.pinned) IosTheme.colors.accent else IosTheme.colors.label,
                                        )
                                    }
                                },
                                onClick = { menu = false; onPin() },
                                enabled = !busy,
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        PostActionIcon(PostAction.Delete, false, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("移除暂存", color = IosTheme.colors.destructive)
                                    }
                                },
                                onClick = { menu = false; onRemove() },
                                enabled = !busy,
                            )
                        }
                    }
                }
                Text(
                    entry.title, style = IosTheme.type.body.copy(fontSize = 15.sp, lineHeight = 21.sp),
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    color = IosTheme.colors.label, maxLines = 2, minLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(9.dp))
                val floor = entry.position.postNumber.coerceAtLeast(1)
                val total = maxOf(entry.totalPosts, floor, 1)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("读到第 $floor / $total 楼", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                    Spacer(Modifier.weight(1f))
                    Text(
                        stringResource(R.string.saved_topic_time, org.linuxdo.android.ui.format.RelativeTime.format(LocalContext.current, java.time.Instant.ofEpochMilli(entry.savedAt).toString())),
                        style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(9.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(2.dp)).background(IosTheme.colors.separator.copy(alpha = 0.45f))) {
                    Box(Modifier.fillMaxWidth((floor.toFloat() / total).coerceIn(0f, 1f)).height(2.dp).background(IosTheme.colors.accent.copy(alpha = 0.65f)))
                }
            }
        }
    }
}

// 与评论删除确认框（TopicDetailScreen.DeleteConfirmDialog）保持同一套样式。
@Composable
private fun ClearSavedTopicsDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(min = 280.dp, max = 340.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(IosTheme.colors.card)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "确认清空全部暂存？",
                style = IosTheme.type.headline,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = IosTheme.colors.label,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "将移除这 $count 篇暂存话题，清空后可立即撤销。论坛收藏和浏览历史不受影响。",
                style = IosTheme.type.footnote,
                color = IosTheme.colors.secondaryLabel,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "取消",
                        style = IosTheme.type.subheadline.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                        color = IosTheme.colors.label,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFFF3B30))
                        .clickable(onClick = onConfirm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "全部清空",
                        style = IosTheme.type.subheadline.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SavedTopicsNotice(message: String, canUndo: Boolean, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.Snackbar(
        modifier = modifier,
        action = { if (canUndo) TextButton(onClick = onUndo) { Text("撤销", color = Color(0xFFD4C7FF)) } },
    ) { Text(message) }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TopicSearchSheet(
    state: TopicSearchUiState,
    onQuery: (String) -> Unit,
    onOrder: (org.linuxdo.android.data.SearchOrder) -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (org.linuxdo.android.data.TopicSearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    val list = rememberLazyListState()
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var sorting by remember { mutableStateOf(false) }
    val nearEnd by remember { derivedStateOf {
        (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= list.layoutInfo.totalItemsCount - 3
    } }
    LaunchedEffect(nearEnd, state.hits.size, state.hasMore, state.loadingMore, state.error) {
        if (nearEnd && state.hits.isNotEmpty() && state.hasMore && !state.loading && !state.loadingMore && state.error == null) onLoadMore()
    }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = IosTheme.colors.groupedBackground,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 0.dp,
        dragHandle = {
            Box(Modifier.fillMaxWidth().background(IosTheme.colors.card).padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(40.dp).height(4.dp).clip(RoundedCornerShape(3.dp)).background(IosTheme.colors.separator))
            }
        },
    ) {
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val window = androidx.compose.ui.platform.LocalWindowInfo.current
        val requester = remember(state.topicId) { FocusRequester() }
        LaunchedEffect(state.topicId) {
            // 等当前弹层取得窗口焦点，避免菜单退场和弹层入场时 IME 请求丢失。
            androidx.compose.runtime.snapshotFlow {
                sheetState.currentValue != androidx.compose.material3.SheetValue.Hidden && window.isWindowFocused
            }.first { it }
            androidx.compose.runtime.withFrameNanos { }
            requester.requestFocus()
            androidx.compose.runtime.withFrameNanos { }
            keyboard?.show()
        }
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f)) {
            ReaderPanelHeader("贴内搜索", onClose = { keyboard?.hide(); onDismiss() })
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(state.title, style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                ReaderSearchField(
                    state.query, onQuery, "搜索当前话题", requester = requester,
                    onSearch = { focus.clearFocus(); keyboard?.hide() },
                )
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (state.hits.isEmpty()) "搜索结果" else "已找到 ${state.hits.size}${if (state.hasMore) "+" else ""} 条结果",
                        style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel, modifier = Modifier.weight(1f))
                    Box {
                        ReaderActionPill(stringResource(state.order.labelRes) + " ▾", onClick = { focus.clearFocus(); keyboard?.hide(); sorting = true })
                        DropdownMenu(sorting, { sorting = false }, modifier = Modifier.background(IosTheme.colors.card)) {
                            org.linuxdo.android.data.SearchOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(order.labelRes), style = IosTheme.type.body,
                                        color = if (order == state.order) IosTheme.colors.accent else IosTheme.colors.label) },
                                    onClick = { sorting = false; onOrder(order) },
                                )
                            }
                        }
                    }
                }
            }
            LazyColumn(
                state = list, modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.loading) item("loading") { org.linuxdo.android.ui.design.IosLoadingBox() }
                if (!state.loading && state.hits.isEmpty() && state.error == null) item("empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        ReaderSearchGlyph(Modifier.size(32.dp))
                        Spacer(Modifier.height(16.dp))
                        Text(if (state.query.isBlank()) "搜索话题中的内容" else "没有找到匹配楼层",
                            style = IosTheme.type.headline, color = IosTheme.colors.secondaryLabel)
                        Spacer(Modifier.height(6.dp))
                        Text(if (state.query.isBlank()) "输入关键词即可查找" else "换个关键词再试试",
                            style = IosTheme.type.footnote, color = IosTheme.colors.tertiaryLabel)
                    }
                }
                items(state.hits, key = { it.postId }) { hit ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(IosTheme.colors.card)
                        .clickable { focus.clearFocus(); keyboard?.hide(); onOpen(hit) }.padding(15.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            org.linuxdo.android.ui.design.UserAvatar(
                                avatarUrl = hit.avatarUrl, username = hit.username, modifier = Modifier.size(30.dp), cornerRadius = 8.dp)
                            Column(Modifier.weight(1f).padding(start = 9.dp)) {
                                Text(hit.username, style = IosTheme.type.footnote, fontWeight = FontWeight.SemiBold,
                                    color = IosTheme.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                hit.createdAt?.takeIf { it.isNotBlank() }?.let {
                                    Text(org.linuxdo.android.ui.format.RelativeTime.format(LocalContext.current, it), style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                                }
                            }
                            Text("#${hit.postNumber}", style = IosTheme.type.footnote, color = IosTheme.colors.accent,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = 0.09f)).padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(hit.blurb, style = IosTheme.type.body.copy(fontSize = 14.5.sp, lineHeight = 22.sp),
                            color = IosTheme.colors.label, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (state.loadingMore) item("more") { org.linuxdo.android.ui.design.IosLoadingBox() }
                state.error?.let { error -> item("error") {
                    ReaderEditorError(error, onRetry = { if (state.hits.isEmpty()) onQuery(state.query) else onLoadMore() })
                } }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun TopicMetadataEditorSheet(
    state: TopicMetadataEditorUiState,
    onTitle: (String) -> Unit,
    onCategory: (Int) -> Unit,
    onTags: (List<String>) -> Unit,
    onTagQuery: (String) -> Unit,
    onSave: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    var discard by remember { mutableStateOf(false) }
    var selectCategory by remember { mutableStateOf(false) }
    val editable = state.original?.canEdit == true && !state.saving && !state.loading
    val category = state.rules?.categories?.firstOrNull { it.id == state.categoryId }
    val requestClose = { if (!state.saving) { if (state.dirty) discard = true else onClose() } }
    FullscreenDialog(onDismissRequest = requestClose, dismissOnClickOutside = false) {
        androidx.activity.compose.BackHandler(enabled = true, onBack = requestClose)
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        Column(Modifier.fillMaxSize().background(IosTheme.colors.groupedBackground).safeDrawingPadding()) {
            ReaderPanelHeader(
                "话题编辑", onClose = requestClose, closeEnabled = !state.saving,
                actionText = if (state.saving) "保存中…" else "保存", actionEnabled = state.canSave,
                onAction = { focus.clearFocus(); keyboard?.hide(); onSave() },
            )
            org.linuxdo.android.ui.design.IosFullDivider()
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.loading) org.linuxdo.android.ui.design.IosLoadingBox()
                state.error?.let { Box(Modifier.padding(horizontal = 16.dp)) { ReaderEditorError(it, onRetry = if (state.saving) null else onRetry) } }
                if (state.original != null && !state.loading) {
                    IosGroupCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("话题标题", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                            BasicTextField(
                                value = state.title, onValueChange = onTitle, enabled = editable,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 70.dp),
                                minLines = 2, maxLines = 5,
                                textStyle = IosTheme.type.body.copy(fontSize = 18.sp, lineHeight = 27.sp,
                                    fontWeight = FontWeight.Medium, color = if (editable) IosTheme.colors.label else IosTheme.colors.secondaryLabel),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(IosTheme.colors.accent),
                                decorationBox = { field -> Box {
                                    if (state.title.isEmpty()) Text("输入话题标题", style = IosTheme.type.body, color = IosTheme.colors.tertiaryLabel)
                                    field()
                                } },
                            )
                            val changedTitle = state.patch?.title != null
                            val minimum = if (state.original.privateMessage) state.rules?.minPmTitleLength ?: 2 else state.rules?.minTitleLength ?: 15
                            val length = state.title.trim().length
                            Row(Modifier.fillMaxWidth()) {
                                Text(if (changedTitle) "至少 $minimum 个字符" else "",
                                    style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel, modifier = Modifier.weight(1f))
                                Text("$length / 200", style = IosTheme.type.caption,
                                    color = if (changedTitle && (length < minimum || length > 200)) IosTheme.colors.destructive else IosTheme.colors.tertiaryLabel)
                            }
                        }
                    }
                    if (!state.original.privateMessage) {
                        IosGroupCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth()
                                .clickable(enabled = editable && state.rules?.selectableCategories?.isNotEmpty() == true) { selectCategory = true }
                                .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text("分类", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(category?.color?.let(::parseCategoryColor) ?: IosTheme.colors.accent))
                                        Spacer(Modifier.width(8.dp))
                                        Text(category?.name ?: "请选择分类", style = IosTheme.type.body, color = IosTheme.colors.label,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                org.linuxdo.android.ui.design.IosChevron()
                            }
                        }
                        IosGroupCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth()) {
                                    Text("标签", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel, modifier = Modifier.weight(1f))
                                    Text("${state.tags.size} / 5", style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                                }
                                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    state.tags.forEach { tag ->
                                        Text(tag + if (editable && state.rules?.canTagTopics == true) "  ×" else "",
                                            style = IosTheme.type.footnote, color = IosTheme.colors.accent,
                                            modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(IosTheme.colors.accent.copy(alpha = 0.1f))
                                                .clickable(enabled = editable && state.rules?.canTagTopics == true) { onTags(state.tags - tag) }
                                                .padding(horizontal = 12.dp, vertical = 9.dp))
                                    }
                                }
                                if (state.tags.isEmpty()) Text("未选择标签", style = IosTheme.type.footnote, color = IosTheme.colors.tertiaryLabel)
                                if (state.rules?.canTagTopics == true) {
                                    ReaderSearchField(
                                        state.tagQuery, onTagQuery, "搜索并添加标签", enabled = editable,
                                        background = IosTheme.colors.fieldBackground,
                                        onSearch = { focus.clearFocus(); keyboard?.hide() },
                                    )
                                    state.requiredTagName?.let {
                                        Text("请从「$it」组至少选择 ${state.requiredTagMin} 个标签",
                                            style = IosTheme.type.caption, color = IosTheme.colors.accent)
                                    }
                                    if (state.loadingTags) Text("正在加载…", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                                    state.tagError?.let { error ->
                                        ReaderEditorError(error, onRetry = if (editable) ({ onTagQuery(state.tagQuery) }) else null)
                                    }
                                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        state.tagOptions.filterNot { it.name in state.tags }.forEach { option ->
                                            Text("+ " + option.text, style = IosTheme.type.footnote, color = IosTheme.colors.label,
                                                modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(IosTheme.colors.fieldBackground)
                                                    .clickable(enabled = editable) { onTags(state.tags + option.name) }
                                                    .padding(horizontal = 11.dp, vertical = 9.dp))
                                        }
                                    }
                                    if (!state.loadingTags && state.tagError == null && state.tagOptions.isEmpty()) {
                                        Text("没有找到可选标签", style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                                    }
                                } else {
                                    Text("当前账号不能修改标签，已有标签会保留", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                                }
                                category?.minimumRequiredTags?.takeIf { it > 0 }?.let {
                                    Text("该分类至少需要 $it 个标签", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                                }
                            }
                        }
                    }
                    if (state.dirty) state.validationError?.let { Box(Modifier.padding(horizontal = 16.dp)) { ReaderEditorError(it) } }
                }
            }
        }
    }
    if (selectCategory) CategoryPickerDialog(
        groups = compactCategoryGroups(state.rules?.selectableCategories.orEmpty()),
        selectedCategoryId = state.categoryId,
        onSelect = { categoryId -> selectCategory = false; onCategory(categoryId) },
        onDismiss = { selectCategory = false },
        includeAllLevels = true,
    )
    if (discard) ReaderDiscardDialog(onDiscard = { discard = false; onClose() }, onCancel = { discard = false })
}

@Composable
private fun ReaderPanelHeader(
    title: String,
    onClose: () -> Unit,
    closeEnabled: Boolean = true,
    actionText: String? = null,
    actionEnabled: Boolean = true,
    onAction: () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().background(IosTheme.colors.card).height(54.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(IosTheme.colors.fieldBackground)
            .clickable(enabled = closeEnabled, onClick = onClose).semantics { contentDescription = "关闭$title" },
            contentAlignment = Alignment.Center) {
            Text("✕", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
        }
        Text(title, style = IosTheme.type.headline.copy(fontSize = 17.sp), color = IosTheme.colors.label,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (actionText != null) ReaderActionPill(actionText, actionEnabled, onAction)
    }
}

@Composable
private fun ReaderActionPill(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(18.dp))
        .background(if (enabled) IosTheme.colors.accent.copy(alpha = 0.12f) else IosTheme.colors.fieldBackground)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center) {
        Text(text, style = IosTheme.type.footnote, fontWeight = FontWeight.SemiBold,
            color = if (enabled) IosTheme.colors.accent else IosTheme.colors.tertiaryLabel)
    }
}

@Composable
private fun ReaderSearchGlyph(modifier: Modifier = Modifier) {
    val color = IosTheme.colors.secondaryLabel
    Canvas(modifier) {
        val stroke = size.minDimension * 0.085f
        drawCircle(color, radius = size.minDimension * 0.29f, center = Offset(size.width * 0.42f, size.height * 0.42f), style = Stroke(stroke))
        drawLine(color, Offset(size.width * 0.64f, size.height * 0.64f), Offset(size.width * 0.88f, size.height * 0.88f),
            strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable
private fun ReaderSearchField(
    value: String, onChange: (String) -> Unit, placeholder: String,
    enabled: Boolean = true, requester: FocusRequester? = null,
    background: Color = IosTheme.colors.card, onSearch: () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(background)
        .padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        ReaderSearchGlyph(Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true, enabled = enabled,
            modifier = Modifier.weight(1f).then(if (requester != null) Modifier.focusRequester(requester) else Modifier),
            textStyle = IosTheme.type.body.copy(fontSize = 14.5.sp, color = IosTheme.colors.label),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(IosTheme.colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch() }),
            decorationBox = { field -> Box {
                if (value.isEmpty()) Text(placeholder, style = IosTheme.type.footnote, color = IosTheme.colors.tertiaryLabel)
                field()
            } },
        )
        if (value.isNotEmpty()) Box(Modifier.padding(start = 8.dp).size(22.dp).clip(CircleShape)
            .background(IosTheme.colors.separator.copy(alpha = 0.4f))
            .clickable(enabled = enabled) { onChange("") }
            .semantics { contentDescription = "清空搜索内容" }, contentAlignment = Alignment.Center) {
            Text("×", color = IosTheme.colors.secondaryLabel, fontSize = 16.sp)
        }
    }
}

@Composable
private fun ReaderEditorError(message: String, onRetry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(IosTheme.colors.destructive.copy(alpha = 0.07f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(message, style = IosTheme.type.footnote, color = IosTheme.colors.destructive)
        if (onRetry != null) ReaderActionPill("重试", onClick = onRetry)
    }
}

@Composable
private fun ReaderDiscardDialog(onDiscard: () -> Unit, onCancel: () -> Unit) {
    Dialog(onDismissRequest = onCancel) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(IosTheme.colors.card).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("放弃本次修改？", style = IosTheme.type.headline, color = IosTheme.colors.label)
            Text("尚未保存的话题信息将不会提交。", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp))
                    .background(IosTheme.colors.fieldBackground).clickable(onClick = onCancel), contentAlignment = Alignment.Center) {
                    Text("继续编辑", style = IosTheme.type.footnote, color = IosTheme.colors.label)
                }
                Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp))
                    .background(IosTheme.colors.destructive).clickable(onClick = onDiscard), contentAlignment = Alignment.Center) {
                    Text("放弃修改", style = IosTheme.type.footnote, color = Color.White)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingPostsScreen(
    state: PendingPostsUiState,
    categories: List<Category>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenTopic: (topicId: Long, title: String) -> Unit,
    onWithdraw: (org.linuxdo.android.data.PendingPostItem) -> Unit,
    onWithdrawAndEdit: (org.linuxdo.android.data.PendingPostItem) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager }
    val categoryById = remember(categories) { categories.associateBy { it.id } }
    var pendingWithdrawConfirm by remember { mutableStateOf<org.linuxdo.android.data.PendingPostItem?>(null) }
    var pendingEditConfirm by remember { mutableStateOf<org.linuxdo.android.data.PendingPostItem?>(null) }
    var detailPreviewId by rememberSaveable { mutableStateOf<Long?>(null) }
    val previewItem = remember(detailPreviewId, state.items) {
        detailPreviewId?.let { id -> state.items.firstOrNull { it.id == id } }
    }
    androidx.activity.compose.BackHandler(enabled = previewItem != null) {
        detailPreviewId = null
    }
    val pullState = rememberPullToRefreshState()

    fun copyPendingFullText(item: org.linuxdo.android.data.PendingPostItem) {
        val text = buildString {
            if (item.title.isNotBlank()) {
                appendLine("# ${item.title}")
                appendLine()
            }
            append(item.raw)
        }.trim()
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("pending_topic", text))
        Toast.makeText(context, "已复制完整内容", Toast.LENGTH_SHORT).show()
    }

    if (previewItem != null) {
        val busy = previewItem.id in state.withdrawingIds
        val categoryName = previewItem.categoryId?.let { categoryById[it]?.name }
        Column(
            Modifier
                .fillMaxSize()
                .background(IosTheme.colors.groupedBackground),
        ) {
            IosNavBar(
                title = "待审话题详情",
                onBack = { detailPreviewId = null },
                trailing = {
                    TextButton(onClick = { copyPendingFullText(previewItem) }) {
                        Text("复制全文", color = IosTheme.colors.accent)
                    }
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IosTheme.colors.accent.copy(alpha = 0.08f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "⏳ 等待管理员审核通过后正式生成话题链接",
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.accent,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                previewItem.createdAt?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(RelativeTime.format(LocalContext.current, it), style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(IosTheme.colors.card)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(IosTheme.colors.accent.copy(alpha = 0.12f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "待审新话题",
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.accent,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (!categoryName.isNullOrBlank()) {
                            Text(categoryName, style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                        }
                    }
                    if (previewItem.tags.isNotEmpty()) {
                        Text(
                            text = previewItem.tags.joinToString(" · ") { "#$it" },
                            style = IosTheme.type.caption,
                            color = IosTheme.colors.accent,
                        )
                    }
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (previewItem.title.isNotBlank()) {
                                Text(
                                    text = previewItem.title,
                                    style = IosTheme.type.headline,
                                    fontWeight = FontWeight.Bold,
                                    color = IosTheme.colors.label,
                                )
                            }
                            if (previewItem.raw.isNotBlank()) {
                                Text(
                                    text = previewItem.raw.trim(),
                                    style = IosTheme.type.body,
                                    color = IosTheme.colors.label,
                                )
                            } else {
                                Text(
                                    text = "（暂无正文内容）",
                                    style = IosTheme.type.footnote,
                                    color = IosTheme.colors.tertiaryLabel,
                                )
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(IosTheme.colors.card)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .clickable { copyPendingFullText(previewItem) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("复制全文", style = IosTheme.type.footnote, color = IosTheme.colors.label)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .clickable(enabled = !busy) { pendingWithdrawConfirm = previewItem }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (busy) "处理中…" else "撤回",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.destructive,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(IosTheme.colors.accent)
                        .clickable(enabled = !busy) { pendingEditConfirm = previewItem }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "撤回并重改",
                        style = IosTheme.type.footnote,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    } else Column(
        Modifier
            .fillMaxSize()
            .background(IosTheme.colors.groupedBackground),
    ) {
        IosNavBar(
            title = "待审核内容",
            onBack = onBack,
            trailing = {
                TextButton(onClick = onRefresh, enabled = !state.loading) {
                    Text("刷新", color = IosTheme.colors.accent)
                }
            },
        )
        state.notice?.let { msg ->
            Text(
                text = msg,
                style = IosTheme.type.footnote,
                color = Color(0xFF30B85B),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF30B85B).copy(alpha = 0.08f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        PullToRefreshBox(
            isRefreshing = state.loading && state.loaded,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.loading && !state.loaded) {
                    item("loading") { IosLoadingBox() }
                }
                state.error?.let { message ->
                    item("error") { ErrorNotice(message, onRefresh) }
                }
                if (state.loaded && state.items.isEmpty() && state.error == null) {
                    item("empty") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 72.dp, bottom = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("暂无待审核内容", style = IosTheme.type.headline, color = IosTheme.colors.secondaryLabel)
                                Spacer(Modifier.height(6.dp))
                                Text("触发审核的新发布话题或评论都会显示在这里", style = IosTheme.type.footnote, color = IosTheme.colors.tertiaryLabel)
                            }
                        }
                    }
                }
                items(state.items, key = { it.id }) { item ->
                    val busy = item.id in state.withdrawingIds
                    val categoryName = item.categoryId?.let { categoryById[it]?.name }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(IosTheme.colors.card)
                            .clickable {
                                if (item.topicId != null) {
                                    onOpenTopic(item.topicId, item.title.ifBlank { "话题 #${item.topicId}" })
                                } else {
                                    detailPreviewId = item.id
                                }
                            }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = 0.12f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = if (item.isNewTopic) "待审新话题" else "待审评论",
                                    style = IosTheme.type.caption,
                                    color = IosTheme.colors.accent,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            if (!categoryName.isNullOrBlank()) {
                                Text(categoryName, style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                            }
                            if (!item.isNewTopic && item.replyToPostNumber != null) {
                                Text("回复 #${item.replyToPostNumber}", style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                            }
                            Spacer(Modifier.weight(1f))
                            item.createdAt?.let {
                                Text(RelativeTime.format(LocalContext.current, it), style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                            }
                        }
                        if (item.title.isNotBlank()) {
                            Text(
                                text = item.title,
                                style = IosTheme.type.subheadline,
                                fontWeight = FontWeight.SemiBold,
                                color = IosTheme.colors.label,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (item.isNewTopic && item.tags.isNotEmpty()) {
                            Text(
                                text = item.tags.joinToString(" · ") { "#$it" },
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (item.raw.isNotBlank()) {
                            Text(
                                text = item.raw.trim(),
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.secondaryLabel,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (item.isNewTopic) {
                                Text(
                                    text = "点击查看详情 ›",
                                    style = IosTheme.type.caption,
                                    color = IosTheme.colors.tertiaryLabel,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(IosTheme.colors.fieldBackground)
                                    .clickable(enabled = !busy) { pendingWithdrawConfirm = item }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = if (busy) "处理中…" else "撤回",
                                    style = IosTheme.type.footnote,
                                    color = IosTheme.colors.destructive,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = 0.14f))
                                    .clickable(enabled = !busy) { pendingEditConfirm = item }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "撤回并重改",
                                    style = IosTheme.type.footnote,
                                    color = IosTheme.colors.accent,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingWithdrawConfirm?.let { target ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingWithdrawConfirm = null },
            title = { Text("撤回待审核内容？") },
            text = { Text("撤回后该条内容将从审核队列移除且不会发布。") },
            confirmButton = {
                TextButton(onClick = {
                    val current = target
                    pendingWithdrawConfirm = null
                    detailPreviewId = null
                    onWithdraw(current)
                }) { Text("确认撤回", color = IosTheme.colors.destructive) }
            },
            dismissButton = {
                TextButton(onClick = { pendingWithdrawConfirm = null }) { Text("取消") }
            },
        )
    }

    pendingEditConfirm?.let { target ->
        val extraHint = if (!target.isNewTopic && !target.replyTargetKnown) {
            "\n提示：重启后未保留原引用楼层，撤回后将作为直接回复话题打开。"
        } else ""
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingEditConfirm = null },
            title = { Text("撤回并重新编辑？") },
            text = { Text("将先撤回待审核队列条目，再把原文带回编辑器。$extraHint") },
            confirmButton = {
                TextButton(onClick = {
                    val current = target
                    pendingEditConfirm = null
                    detailPreviewId = null
                    onWithdrawAndEdit(current)
                }) { Text("撤回并编辑", color = IosTheme.colors.accent) }
            },
            dismissButton = {
                TextButton(onClick = { pendingEditConfirm = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InviteLinksScreen(
    state: InviteLinksUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onCreateInvite: (expiresDays: Int?, description: String?, email: String?) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager }
    var selectedDays by rememberSaveable { mutableStateOf<Int?>(1) }
    var showAdvancedOptions by rememberSaveable { mutableStateOf(false) }
    var description by rememberSaveable { mutableStateOf("") }
    var restrictedEmail by rememberSaveable { mutableStateOf("") }
    val pullState = rememberPullToRefreshState()

    val summaryText = when (selectedDays) {
        1 -> "链接最多可用于 1 个用户，并且将在 1 天后到期。"
        null -> "链接最多可用于 1 个用户，并且永不过期。"
        else -> "链接最多可用于 1 个用户，并且将在 ${selectedDays} 天后到期。"
    }
    val latestInvite = remember(state.items) {
        state.items.filter { it.resolvedLink.isNotBlank() && !it.expired }
            .maxByOrNull { it.createdAt.orEmpty() }
            ?: state.items.firstOrNull { it.resolvedLink.isNotBlank() }
    }

    fun copyLink(url: String) {
        if (url.isBlank()) return
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("invite_link", url))
        Toast.makeText(context, "邀请链接已复制", Toast.LENGTH_SHORT).show()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(IosTheme.colors.groupedBackground),
    ) {
        IosNavBar(
            title = "邀请链接",
            onBack = onBack,
            trailing = {
                TextButton(onClick = onRefresh, enabled = !state.loading) {
                    Text("刷新", color = IosTheme.colors.accent)
                }
            },
        )
        PullToRefreshBox(
            isRefreshing = state.loading && state.loaded,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item("summary") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(IosTheme.colors.card)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "创建邀请链接",
                            style = IosTheme.type.headline,
                            fontWeight = FontWeight.SemiBold,
                            color = IosTheme.colors.label,
                        )
                        Text(
                            text = summaryText,
                            style = IosTheme.type.subheadline,
                            color = IosTheme.colors.secondaryLabel,
                        )
                        Text(
                            text = if (showAdvancedOptions) "收起链接选项" else "编辑链接选项或通过电子邮件发送。",
                            style = IosTheme.type.footnote,
                            color = IosTheme.colors.accent,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clickable { showAdvancedOptions = !showAdvancedOptions }
                                .padding(vertical = 4.dp),
                        )
                        state.createError?.let { err ->
                            Text(err, style = IosTheme.type.caption, color = IosTheme.colors.destructive)
                        }
                        if (!showAdvancedOptions) {
                            Spacer(Modifier.height(2.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = if (state.creating) 0.55f else 1f))
                                    .clickable(enabled = !state.creating) {
                                        onCreateInvite(selectedDays, null, null)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (state.creating) "创建中..." else "🔗  创建邀请链接",
                                    style = IosTheme.type.subheadline,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                if (showAdvancedOptions) {
                    item("advanced") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(IosTheme.colors.card)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "邀请成员",
                                style = IosTheme.type.headline,
                                fontWeight = FontWeight.SemiBold,
                                color = IosTheme.colors.label,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("描述 (可选)", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(IosTheme.colors.fieldBackground)
                                        .border(1.dp, IosTheme.colors.separator.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                ) {
                                    BasicTextField(
                                        value = description,
                                        onValueChange = { description = it.take(100) },
                                        textStyle = IosTheme.type.footnote.copy(color = IosTheme.colors.label),
                                        singleLine = true,
                                        cursorBrush = SolidColor(IosTheme.colors.accent),
                                        decorationBox = { field ->
                                            if (description.isEmpty()) Text("为这条邀请链接添加备注", style = IosTheme.type.footnote, color = IosTheme.colors.tertiaryLabel)
                                            field()
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("限制为 (可选)", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(IosTheme.colors.fieldBackground)
                                        .border(1.dp, IosTheme.colors.separator.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                ) {
                                    BasicTextField(
                                        value = restrictedEmail,
                                        onValueChange = { restrictedEmail = it.take(100) },
                                        textStyle = IosTheme.type.footnote.copy(color = IosTheme.colors.label),
                                        singleLine = true,
                                        cursorBrush = SolidColor(IosTheme.colors.accent),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                        decorationBox = { field ->
                                            if (restrictedEmail.isEmpty()) Text("name@example.com 或者 example.com", style = IosTheme.type.footnote, color = IosTheme.colors.tertiaryLabel)
                                            field()
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                Text("填写邮箱或域名", style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("最大使用次数", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel, fontWeight = FontWeight.Medium)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.dp, IosTheme.colors.separator.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("1", style = IosTheme.type.body, color = IosTheme.colors.label, modifier = Modifier.weight(1f))
                                    Text("固定", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel, fontWeight = FontWeight.Medium)
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("有效截止时间", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel, fontWeight = FontWeight.Medium)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(1 to "1 天", 7 to "7 天", 30 to "30 天", 90 to "90 天", null to "从不").forEach { (days, label) ->
                                        val active = selectedDays == days
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (active) IosTheme.colors.accent else IosTheme.colors.fieldBackground)
                                                .clickable { selectedDays = days }
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = label,
                                                style = IosTheme.type.caption,
                                                color = if (active) Color.White else IosTheme.colors.label,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = if (state.creating) 0.55f else 1f))
                                    .clickable(enabled = !state.creating) {
                                        onCreateInvite(selectedDays, description, restrictedEmail)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (state.creating) "创建中..." else "🔗  创建邀请链接",
                                    style = IosTheme.type.subheadline,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }

                if (latestInvite != null) {
                    item("result") {
                        val link = latestInvite.resolvedLink
                        val expiryText = latestInvite.expiresAt?.takeIf { it.isNotBlank() }?.let { iso ->
                            val formatted = runCatching {
                                val instant = java.time.Instant.parse(iso)
                                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                                    .withZone(java.time.ZoneId.systemDefault())
                                    .format(instant)
                            }.getOrElse { iso.take(16).replace('T', ' ') }
                            "截止 $formatted"
                        } ?: "无过期时间"
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(IosTheme.colors.card)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "最新生成结果",
                                style = IosTheme.type.headline,
                                fontWeight = FontWeight.SemiBold,
                                color = IosTheme.colors.label,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(IosTheme.colors.fieldBackground)
                                    .padding(12.dp),
                            ) {
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(
                                        text = link,
                                        style = IosTheme.type.footnote,
                                        color = IosTheme.colors.label,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(IosTheme.colors.fieldBackground)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "可用 ${latestInvite.maxRedemptionsAllowed.coerceAtLeast(1)} 次",
                                        style = IosTheme.type.caption,
                                        color = IosTheme.colors.secondaryLabel,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(IosTheme.colors.fieldBackground)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = expiryText,
                                        style = IosTheme.type.caption,
                                        color = IosTheme.colors.secondaryLabel,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .border(1.dp, IosTheme.colors.separator.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                        .clickable { copyLink(link) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("复制链接", style = IosTheme.type.footnote, color = IosTheme.colors.accent, fontWeight = FontWeight.Medium)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(IosTheme.colors.accent)
                                        .clickable {
                                            runCatching {
                                                val send = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, link)
                                                    putExtra(Intent.EXTRA_SUBJECT, "Linux.do 邀请链接")
                                                }
                                                context.startActivity(Intent.createChooser(send, "分享邀请链接"))
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("分享", style = IosTheme.type.footnote, color = Color.White, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                } else if (!state.loading) {
                    item("empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(IosTheme.colors.card)
                                .padding(16.dp),
                        ) {
                            Text(
                                text = "暂无生成邀请链接",
                                style = IosTheme.type.subheadline,
                                color = IosTheme.colors.secondaryLabel,
                            )
                        }
                    }
                } else {
                    item("loading") { IosLoadingBox() }
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TopicExportBottomSheet(
    totalPostCount: Int,
    state: ExportSheetUiState,
    onDismiss: () -> Unit,
    onSaveMarkdown: (firstPostOnly: Boolean) -> Unit,
    onShareMarkdown: (firstPostOnly: Boolean) -> Unit,
    onClearHistory: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager }
    var firstPostOnly by rememberSaveable { mutableStateOf(true) }
    val commentCount = (totalPostCount - 1).coerceAtLeast(0)
    val recentHistory = remember(state.history) {
        state.history.filterNot { it.kind == "notion" }.take(5)
    }
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val maxBodyHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.90f).dp

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = IosTheme.colors.groupedBackground,
        contentColor = IosTheme.colors.label,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxBodyHeight)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "导出 Markdown",
                    style = IosTheme.type.headline,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onDismiss,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text("关闭", color = IosTheme.colors.accent)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(IosTheme.colors.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val scopeOptions = listOf(
                    true to "仅主帖",
                    false to if (commentCount > 0) "帖子和评论 ($commentCount)" else "帖子和评论",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    scopeOptions.forEach { (isFirst, label) ->
                        val selected = firstPostOnly == isFirst
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) IosTheme.colors.accent else Color.Transparent)
                                .clickable(enabled = !state.exporting) { firstPostOnly = isFirst }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = IosTheme.type.footnote,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) Color.White else IosTheme.colors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(IosTheme.colors.accent.copy(alpha = if (state.exporting) 0.55f else 1f))
                            .clickable(enabled = !state.exporting) { onSaveMarkdown(firstPostOnly) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (state.exporting) (state.progressLabel ?: "导出中…") else "保存到本地",
                            style = IosTheme.type.footnote,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(IosTheme.colors.accent.copy(alpha = if (state.exporting) 0.06f else 0.12f))
                            .clickable(enabled = !state.exporting) { onShareMarkdown(firstPostOnly) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "分享文件",
                            style = IosTheme.type.footnote,
                            fontWeight = FontWeight.SemiBold,
                            color = IosTheme.colors.accent.copy(alpha = if (state.exporting) 0.5f else 1f),
                        )
                    }
                }

                state.error?.let { err ->
                    Text(
                        err,
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.destructive,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                state.successMessage?.let { ok ->
                    Text(
                        ok,
                        style = IosTheme.type.caption,
                        color = Color(0xFF30B85B),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (recentHistory.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(IosTheme.colors.card)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "最近导出",
                            style = IosTheme.type.caption,
                            color = IosTheme.colors.secondaryLabel,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "清空",
                            style = IosTheme.type.caption,
                            color = IosTheme.colors.destructive,
                            modifier = Modifier.clickable(onClick = onClearHistory),
                        )
                    }
                    recentHistory.forEach { record ->
                        val badge = if (record.kind == "markdown_share") "分享" else "保存"
                        val scopeTag = if (record.postCount <= 1) "主帖" else "${record.postCount}楼"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(IosTheme.colors.fieldBackground)
                                .clickable {
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("export_target", record.target))
                                    Toast.makeText(context, "已复制路径", Toast.LENGTH_SHORT).show()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                badge,
                                style = IosTheme.type.caption.copy(fontSize = 11.sp),
                                color = IosTheme.colors.accent,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = 0.12f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                            Text(
                                record.title,
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                scopeTag,
                                style = IosTheme.type.caption.copy(fontSize = 11.sp),
                                color = IosTheme.colors.tertiaryLabel,
                            )
                        }
                    }
                }
            }
        }
    }
}
