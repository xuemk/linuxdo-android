package org.linuxdo.android.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.animateContentSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import org.linuxdo.android.data.TopicReadingPosition
import org.linuxdo.android.ui.html.segmentCookedBlocks
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import org.linuxdo.android.data.TopicNotificationLevel
import org.linuxdo.android.data.AttachedMedia
import org.linuxdo.android.data.AvatarCache
import org.linuxdo.android.ui.UnreadDotPosition
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import org.linuxdo.android.ui.RichMarkdownEditorView
import org.linuxdo.android.ui.CreatorPollSpan
import org.linuxdo.android.ui.PollBuilderDialog
import org.linuxdo.android.ui.PollBuilderSpec
import org.linuxdo.android.ui.nextAvailablePollName
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.util.LruCache
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.widget.Toast
import org.linuxdo.android.ui.design.RegisterGlassHardwareSurface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.decode.SvgDecoder
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Size
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import org.jsoup.Jsoup
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.linuxdo.android.App
import org.linuxdo.android.Config
import org.linuxdo.android.data.Post
import org.linuxdo.android.data.Boost
import org.linuxdo.android.data.PostFlagReason
import org.linuxdo.android.data.SignaturePolicy
import org.linuxdo.android.data.TopicRepository
import org.linuxdo.android.data.effectiveReplyToPostNumber
import org.linuxdo.android.data.flatPostRows
import org.linuxdo.android.data.BoostLength
import org.linuxdo.android.data.UserCardData
import org.linuxdo.android.data.measureBoost
import org.linuxdo.android.data.avatarUrlOf
import org.linuxdo.android.data.TreePost
import org.linuxdo.android.data.DEFAULT_SUB_REPLY_LIMIT
import org.linuxdo.android.data.threadRows
import org.linuxdo.android.data.postAncestorIds
import org.linuxdo.android.data.resolveTopicFloor
import org.linuxdo.android.data.InternalTopicLink
import org.linuxdo.android.data.parseInternalTopicUrl
import org.linuxdo.android.data.parseInternalUserProfileUrl
import org.linuxdo.android.data.parseInternalCategoryUrl
import org.linuxdo.android.data.parseInternalTagUrl
import org.linuxdo.android.ui.IosTextAction
import org.linuxdo.android.ui.ComposerTarget
import org.linuxdo.android.ui.ComposerUiState
import org.linuxdo.android.ui.DetailUiState
import org.linuxdo.android.ui.DetailLoad
import org.linuxdo.android.ui.design.*
import org.linuxdo.android.ui.format.RelativeTime
import org.linuxdo.android.ui.html.CookedBlock
import org.linuxdo.android.ui.html.CookedParser
import org.linuxdo.android.ui.html.InlineText
import org.linuxdo.android.ui.html.isDownloadableAttachmentUrl
import org.linuxdo.android.ui.html.isImageLinkUrl
import org.linuxdo.android.net.IMAGE_AUTO_RETRY_LIMIT
import org.linuxdo.android.net.HttpHeaderUtils
import org.linuxdo.android.net.NativeFetchProgressListener
import org.linuxdo.android.net.RustEchImageFetcher
import org.linuxdo.android.net.SiteImageGateInterceptor
import org.linuxdo.android.net.awaitImageRetrySlot
import org.linuxdo.android.net.isTransientImageError

private val LocalOpenTopic = compositionLocalOf<((Long, String, Int?) -> Unit)?> { null }
private val LocalOpenCategory = compositionLocalOf<((Int?, String, String?) -> Unit)?> { null }
private val LocalOpenPicture = compositionLocalOf<((List<ImageViewerItem>, Int) -> Unit)?> { null }
private val LocalSelectionResetKey = compositionLocalOf { 0 }
private val LocalOpenExternalUrl = compositionLocalOf<(String) -> Unit> { {} }
private val LocalVotePoll = compositionLocalOf<(Long, String, List<String>) -> Unit> { { _, _, _ -> } }
private val LocalPollBusy = compositionLocalOf<(Long) -> Boolean> { { false } }
private val LocalPollError = compositionLocalOf<(Long) -> String?> { { null } }
private val LocalDecryptSelection = compositionLocalOf<(String) -> Unit> { {} }
private val LocalTocTarget = compositionLocalOf<String?> { null }
private val LocalPostPageActive = compositionLocalOf { true }
private val LocalSelectionPost = compositionLocalOf<Post?> { null }
private val LocalQuoteSelection = compositionLocalOf<((Post, String) -> Unit)?> { null }
private val LocalSharePost = compositionLocalOf<(Post) -> Unit> { {} }
private val LocalCopyPostMarkdown = compositionLocalOf<(Post) -> Unit> { {} }
private val LocalPostHistory = compositionLocalOf<(Post) -> Unit> { {} }
private val LocalRevealedSpoilers = compositionLocalOf<SnapshotStateMap<String, Boolean>?> { null }

internal data class TopicShareActions(
    val onShareImage: () -> Unit,
    val onCopyMarkdown: () -> Unit,
    val shareLoading: Boolean = false,
    val copyLoading: Boolean = false,
)
internal val LocalTopicShareActions = compositionLocalOf<TopicShareActions?> { null }

private data class TocEntry(
    val postId: Long,
    val postNumber: Int,
    val level: Int,
    val title: String,
    val anchor: String,
)

private data class AuthorFilterItem(
    val userId: Long,
    val username: String,
    val avatarTemplate: String?,
    val isOp: Boolean,
    val postCount: Int,
)

private data class ReadingFloorIndicator(
    val rootFloor: Int,
    val subFloor: Int? = null,
    val total: Int,
) {
    val displayLabel: String
        get() = if (subFloor != null && subFloor != rootFloor) {
            "$rootFloor·$subFloor / $total"
        } else {
            "$rootFloor / $total"
        }
}

internal object TopicFloorNavigation {
    fun floorAtFraction(fraction: Float, total: Int, descending: Boolean): Int {
        val lastFloor = total.coerceAtLeast(1)
        val progress = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
        val floor = (1.0 + progress.toDouble() * (lastFloor - 1)).roundToInt().coerceIn(1, lastFloor)
        return if (descending) lastFloor - floor + 1 else floor
    }

    fun fractionOfFloor(floor: Int, total: Int, descending: Boolean): Float {
        if (total <= 1) return 0f
        val fraction = (floor.coerceIn(1, total) - 1).toFloat() / (total - 1)
        return if (descending) 1f - fraction else fraction
    }
}

private class SelectionClipboard(private val delegate: androidx.compose.ui.platform.ClipboardManager) :
    androidx.compose.ui.platform.ClipboardManager by delegate {
    var capture: ((AnnotatedString) -> Unit)? = null
    override fun setText(annotatedString: AnnotatedString) {
        val receiver = capture
        if (receiver != null) receiver(annotatedString) else delegate.setText(annotatedString)
    }
}

private class CopyInterceptingTextToolbar(
    private val delegate: androidx.compose.ui.platform.TextToolbar,
    private val view: android.view.View,
    private val onQuote: (((() -> Unit)) -> Unit)?,
    private val onCopied: () -> Unit,
) : androidx.compose.ui.platform.TextToolbar {
    private var mode: android.view.ActionMode? = null
    companion object {
        private var active: java.lang.ref.WeakReference<CopyInterceptingTextToolbar>? = null
        val hasActive: Boolean get() = active?.get()?.mode != null
        fun hideActive() { active?.get()?.hide() }
    }
    override val status: TextToolbarStatus get() = if (mode != null) TextToolbarStatus.Shown else delegate.status

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        if (onQuote != null && onCopyRequested != null) {
            hide()
            hideActive()
            val actions = linkedMapOf<Int, Pair<String, () -> Unit>>()
            actions[android.R.id.copy] = "复制" to { onCopyRequested(); onCopied() }
            actions[android.view.Menu.FIRST + 70] = "引用回复" to { onQuote.invoke(onCopyRequested) }
            onSelectAllRequested?.let { actions[android.R.id.selectAll] = "全选" to it }
            onCutRequested?.let { actions[android.R.id.cut] = "剪切" to it }
            onPasteRequested?.let { actions[android.R.id.paste] = "粘贴" to it }
            mode = view.startActionMode(object : android.view.ActionMode.Callback2() {
                override fun onCreateActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean {
                    actions.entries.forEachIndexed { index, (id, action) ->
                        menu.add(0, id, index, action.first).setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM)
                    }
                    return true
                }
                override fun onPrepareActionMode(mode: android.view.ActionMode, menu: android.view.Menu) = false
                override fun onActionItemClicked(mode: android.view.ActionMode, item: android.view.MenuItem): Boolean {
                    val action = actions[item.itemId] ?: return false
                    action.second()
                    if (item.itemId != android.R.id.selectAll) mode.finish()
                    return true
                }
                override fun onDestroyActionMode(mode: android.view.ActionMode) {
                    this@CopyInterceptingTextToolbar.mode = null
                    if (active?.get() === this@CopyInterceptingTextToolbar) active = null
                }
                override fun onGetContentRect(mode: android.view.ActionMode, view: android.view.View, outRect: android.graphics.Rect) {
                    outRect.set(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
                }
            }, android.view.ActionMode.TYPE_FLOATING)
            if (mode != null) {
                active = java.lang.ref.WeakReference(this)
                return
            }
        }
        delegate.showMenu(
            rect,
            onCopyRequested?.let { copy -> { copy(); onCopied() } },
            onPasteRequested,
            onCutRequested,
            onSelectAllRequested,
        )
    }

    override fun hide() {
        mode?.finish()
        mode = null
        if (active?.get() === this) active = null
        delegate.hide()
    }
}

@Composable
private fun DecryptableSelection(content: @Composable () -> Unit) {
    val delegate = LocalTextToolbar.current
    val originalClipboard = LocalClipboardManager.current
    val clipboard = remember(originalClipboard) { SelectionClipboard(originalClipboard) }
    val view = LocalView.current
    val post = LocalSelectionPost.current
    val quoteSelection = LocalQuoteSelection.current
    val onSelectionCopied = LocalDecryptSelection.current
    val toolbar = remember(delegate, clipboard, onSelectionCopied, view, post, quoteSelection) {
        val quote: ((() -> Unit) -> Unit)? = if (post != null && quoteSelection != null) { copy ->
            var selected: AnnotatedString? = null
            clipboard.capture = { selected = it }
            try { copy() } finally { clipboard.capture = null }
            selected?.text?.takeIf { it.isNotBlank() }?.let { quoteSelection(post, it) }
        } else null
        CopyInterceptingTextToolbar(delegate, view, quote) {
            clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let(onSelectionCopied)
        }
    }
    DisposableEffect(toolbar) { onDispose { toolbar.hide() } }
    CompositionLocalProvider(LocalTextToolbar provides toolbar, LocalClipboardManager provides clipboard) {
        SelectionContainer(content = content)
    }
}

private data class BoostTarget(
    val postId: Long,
    val postNumber: Int,
    val username: String,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TopicDetailScreen(
    title: String,
    state: DetailUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onLoadPrevious: () -> Unit,
    onUnknownTag: (String) -> Unit,
    treeView: Boolean,
    onLoadReplies: (Long) -> Unit,
    onReact: (Long, String) -> Unit,
    onBoost: (Long, String) -> Unit,
    onDeleteBoost: (Long, Long) -> Unit,
    onFlagBoost: (Long, Long, Int, String?) -> Unit = { _, _, _, _ -> },
    onOpenUser: (String, String?, String?, String?) -> Unit = { _, _, _, _ -> },
    onOpenUserProfile: (String) -> Unit = {},
    onOpenCategory: (Int?, String, String?) -> Unit = { _, _, _ -> },
    onRefreshPost: (Long) -> Unit,
    onSolution: (Long) -> Unit,
    onToggleSharedIssue: () -> Unit = {},
    onWithdrawPendingComment: (org.linuxdo.android.data.TopicPendingPost) -> Unit = {},
    onWithdrawAndEditPendingComment: (org.linuxdo.android.data.TopicPendingPost) -> Unit = {},
    composer: ComposerUiState,
    onOpenComposer: (ComposerTarget) -> Unit,
    onDraftChange: (String) -> Unit,
    onSubmitComposer: () -> Unit,
    onCloseComposer: () -> Unit,
    onDeletePost: (Long) -> Unit,
    onReloadFromStart: () -> Unit,
    onCreatedPostShown: () -> Unit,
    onAttach: (Uri) -> Unit,
    topicId: Long,
    onRefresh: () -> Unit = {},
    onToggleOrder: () -> Unit = {},
    onOpenTopic: (Long, String, Int?) -> Unit = { _, _, _ -> },
    onJumpToFloor: (Int) -> Unit = {},
    active: Boolean = true,
    signedIn: Boolean = false,
    showUnreadDot: Boolean = true,
    unreadDotPosition: UnreadDotPosition = UnreadDotPosition.Avatar,
    showSignatures: Boolean = false,
    initialPostNumber: Int? = null,
    onPostsVisible: (List<Int>) -> Unit = {},
    onLiveViewport: (Boolean, Boolean) -> Unit = { _, _ -> },
    syncReadProgress: Boolean = true,
    onScrolled: () -> Unit = {},
    onOverlayActive: (Boolean) -> Unit = {},
    onSetNotificationLevel: (TopicNotificationLevel) -> Unit = {},
    onToggleBookmark: (Post) -> Unit = {},
    onOpenFlagDialog: (Post) -> Unit = {},
    onCloseFlagDialog: () -> Unit = {},
    onSubmitFlag: (Long, Int, String?) -> Unit = { _, _, _ -> },
    onRemoveComposerAttachment: (String) -> Unit = {},
    onSetFilterUser: (Long?) -> Unit = {},
    onVotePoll: (Long, String, List<String>) -> Unit = { _, _, _ -> },
    onOpenExternalLink: (String) -> Unit = {},
    trailing: @Composable () -> Unit = {},
    blockedUsernames: Set<String> = emptySet(),
    ldcRewardActions: LdcRewardActions? = null,
    initialPosition: TopicReadingPosition? = null,
    onReadingPosition: (TopicReadingPosition) -> Unit = {},
    savedTopicCount: Int = 0,
    showSavedTopicBall: Boolean = true,
    floatingBallXRatio: Float = 0.95f,
    floatingBallYRatio: Float = 1.0f,
    onFloatingBallPositionChange: (Float, Float) -> Unit = { _, _ -> },
    onOpenSavedTopics: () -> Unit = {},
    onOpenTag: (String) -> Unit = {},
    showTopicScrollbar: Boolean = true,
) {
    val list = rememberLazyListState()
    val pullState = rememberPullToRefreshState()
    val scope = rememberCoroutineScope()
    val textToolbar = LocalTextToolbar.current
    var selectionResetKey by remember { mutableIntStateOf(0) }
    var pictureGallery by remember { mutableStateOf<Pair<List<ImageViewerItem>, Int>?>(null) }
    var collapsed by rememberSaveable { mutableStateOf(initialPosition?.collapsed.orEmpty()) }
    var expanded by rememberSaveable { mutableStateOf(initialPosition?.expanded.orEmpty()) }
    var savedPositionRestored by rememberSaveable { mutableStateOf(initialPosition == null) }
    val locateTarget = state.locatePostNumber ?: initialPostNumber
    val explicitLocateVersion = if (state.locatePostNumber != null) state.locateVersion else 0
    var located by rememberSaveable(locateTarget, explicitLocateVersion) { mutableStateOf(locateTarget == null) }
    var highlightedPost by remember { mutableStateOf<Long?>(null) }
    var showJumpBar by remember(topicId, showTopicScrollbar) { mutableStateOf(false) }
    var pendingTargetFloor by rememberSaveable { mutableStateOf<Int?>(null) }
    var manageTarget by remember { mutableStateOf<Post?>(null) }
    var deleteTarget by remember { mutableStateOf<Post?>(null) }
    var boostTarget by remember { mutableStateOf<BoostTarget?>(null) }
    var boostDraft by rememberSaveable { mutableStateOf("") }
    var noticeToast by remember { mutableStateOf<String?>(null) }
    var authorMenuExpanded by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var tocTarget by remember { mutableStateOf<String?>(null) }
    var pendingTocJump by remember { mutableStateOf<TocEntry?>(null) }
    var decryptInput by remember { mutableStateOf<String?>(null) }
    var showDecryptSheet by remember { mutableStateOf(false) }
    var scannedCryptoResults by remember { mutableStateOf<List<DecodedResult>>(emptyList()) }
    var showCryptoPill by remember(topicId) { mutableStateOf(true) }
    LaunchedEffect(state.topic?.postStream?.posts, state.topic?.title) {
        val posts = state.topic?.postStream?.posts.orEmpty()
        val title = state.topic?.title
        if (posts.isNotEmpty()) {
            val results = withContext(Dispatchers.Default) {
                PostCryptoScanner.scanPosts(posts, title)
            }
            scannedCryptoResults = results
        }
    }
    var browserUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(noticeToast) {
        if (noticeToast != null) {
            delay(2000)
            noticeToast = null
        }
    }
    val clipboardManager = LocalClipboardManager.current
    val markdownLoader = org.linuxdo.android.ui.LocalPostMarkdownLoader.current
    val previewLoader = org.linuxdo.android.ui.LocalTopicPreviewLoader.current
    var sharePost by remember(topicId) { mutableStateOf<Post?>(null) }
    var historyPost by remember(topicId) { mutableStateOf<Post?>(null) }
    var pendingCommentWithdrawTarget by remember(topicId) {
        mutableStateOf<org.linuxdo.android.data.TopicPendingPost?>(null)
    }
    var pendingCommentEditTarget by remember(topicId) {
        mutableStateOf<org.linuxdo.android.data.TopicPendingPost?>(null)
    }
    var copyingMarkdown by remember(topicId) { mutableStateOf(false) }
    var preparingShare by remember(topicId) { mutableStateOf(false) }
    fun copyMarkdown(postNumber: Int) {
        if (copyingMarkdown) return
        copyingMarkdown = true
        scope.launch {
            try {
                val raw = markdownLoader(topicId, postNumber)
                clipboardManager.setText(AnnotatedString(raw))
                noticeToast = "Markdown 原文已复制"
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                noticeToast = "原文获取失败，请稍后重试"
            } finally { copyingMarkdown = false }
        }
    }
    fun shareFirstPost() {
        val first = state.posts.firstOrNull { it.postNumber == 1 }
        if (first != null) { sharePost = first; return }
        if (preparingShare || previewLoader == null) return
        preparingShare = true
        scope.launch {
            try {
                sharePost = previewLoader(topicId).postStream.posts.firstOrNull { it.postNumber == 1 }
                if (sharePost == null) noticeToast = "主帖暂不可用"
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                noticeToast = "主帖获取失败，请稍后重试"
            } finally { preparingShare = false }
        }
    }
    val onCopyLinkAction: (Post) -> Unit = { p ->
        val url = "${Config.BASE_URL}/t/topic/$topicId/${p.postNumber}"
        clipboardManager.setText(AnnotatedString(url))
        noticeToast = "链接已复制到剪贴板"
    }
    val overlayActive = composer.open || boostTarget != null || pictureGallery != null ||
        manageTarget != null || deleteTarget != null || state.flagDialogPost != null || browserUrl != null
    LaunchedEffect(overlayActive) {
        onOverlayActive(overlayActive)
    }
    DisposableEffect(Unit) {
        onDispose { onOverlayActive(false) }
    }
    val topicAuthor = remember(state.posts) {
        state.posts.firstOrNull { it.postNumber == 1 }
    }
    val topicAuthorUsername = topicAuthor?.username
    val displayedPosts = remember(state.posts, state.filterUserId, blockedUsernames) {
        val filtered = state.filterUserId?.let { userId ->
            state.posts.filter { it.postNumber == 1 || it.userId == userId }
        } ?: state.posts
        if (blockedUsernames.isEmpty()) filtered
        else filtered.filterNot { post ->
            post.postNumber > 1 && post.username.lowercase() in blockedUsernames
        }
    }
    val rows = remember(displayedPosts, treeView, collapsed, expanded, state.descending) {
        if (treeView) {
            threadRows(displayedPosts, collapsed.toSet(), expanded.toSet(), descending = state.descending)
        } else {
            flatPostRows(displayedPosts, descending = state.descending)
        }
    }
    val reportUnknownTag by rememberUpdatedState(onUnknownTag)
    // 话题列表是顶栏与悬浮胶囊的磨玻璃背景源。
    val detailHaze = remember { dev.chrisbanes.haze.HazeState() }
    var preparedBodies by remember(topicId) { mutableStateOf(emptyMap<Long, PreparedPostBody>()) }
    val preparationAnchor by remember { derivedStateOf {
        list.layoutInfo.itemsBelowTopInset().firstNotNullOfOrNull { postIdFromListKey(it.key) }
    } }
    LaunchedEffect(state.posts, active, preparationAnchor, pendingTargetFloor, locateTarget) {
        if (!active) return@LaunchedEffect
        val postsById = state.posts.associateBy { it.id }
        preparedBodies = preparedBodies.filter { (id, body) -> postsById[id]?.let(body::matches) == true }
        val visibleIds = list.layoutInfo.itemsBelowTopInset().mapNotNull { postIdFromListKey(it.key) }.toSet()
        val requestedFloor = pendingTargetFloor ?: locateTarget ?: initialPosition?.postNumber
        val targetFloor = requestedFloor?.let { resolveTopicFloor(state.posts, it)?.postNumber }
        val pending = state.posts.filter { post -> preparedBodies[post.id]?.matches(post) != true }
            .sortedBy {
                when {
                    it.postNumber == targetFloor -> 0
                    it.id in visibleIds -> 1
                    else -> 2
                }
            }
        for (post in pending) {
            val body = withContext(Dispatchers.Default) {
                val blocks = try {
                    CookedParser.parsePostCached(post, reportUnknownTag)
                } catch (error: Exception) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    val plain = org.jsoup.Jsoup.parseBodyFragment(post.cooked).text()
                    listOf(CookedBlock.Paragraph(listOf(InlineText(plain))))
                }
                PreparedPostBody(post, blocks, segmentCookedBlocks(blocks), extractPostImages(blocks), collectHeadings(blocks))
            }
            preparedBodies = preparedBodies + (post.id to body)
            // 分帧发布已准备好的楼层，首屏不等待整批正文。
            withFrameNanos { }
        }
    }
    val slices = remember(rows, preparedBodies) {
        rows.flatMap { row ->
            val body = preparedBodies[row.post.id]?.takeIf { it.matches(row.post) }
            List(body?.parts?.size ?: 1) { index -> PostContentSlice(row, body, index) }
        }
    }
    val tocEntries = remember(state.posts, preparedBodies) {
        state.posts.sortedBy { it.postNumber }.flatMap { post ->
            preparedBodies[post.id]?.headings.orEmpty().map { heading ->
                TocEntry(post.id, post.postNumber, heading.level, heading.title, heading.anchor)
            }
        }
    }
    val authorFilterItems = remember(state.posts, topicAuthorUsername) {
        val validPosts = state.posts.filter { it.userId != null }
        val counts = validPosts.groupingBy { it.userId!! }.eachCount()
        val firstMap = validPosts.associateBy { it.userId!! }
        counts.mapNotNull { (userId, count) ->
            val post = firstMap[userId] ?: return@mapNotNull null
            AuthorFilterItem(
                userId = userId,
                username = post.username,
                avatarTemplate = post.avatarTemplate,
                isOp = post.username == topicAuthorUsername,
                postCount = count,
            )
        }.sortedWith(
            compareByDescending<AuthorFilterItem> { it.isOp }
                .thenByDescending { it.postCount }
        )
    }
    val filterAuthors = remember(authorFilterItems) {
        authorFilterItems.map { it.userId to it.username }
    }
    LaunchedEffect(highlightedPost) {
        if (highlightedPost != null) {
            delay(2_000)
            highlightedPost = null
        }
    }
    val nearEnd by remember { derivedStateOf {
        (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= list.layoutInfo.totalItemsCount - 6
    } }
    LaunchedEffect(active, nearEnd, state.loading, state.consumedIds.size, state.error, located, pendingTargetFloor) {
        if (active && located && pendingTargetFloor == null && nearEnd && !state.loading && state.error == null &&
            state.posts.isNotEmpty() && state.remaining.any { it !in state.realtimePostIds }) onLoadMore()
    }
    // 真实屏幕可见楼层提取（对齐 Fluxdo 与 Discourse screen-track.js：只要帖子与视口有交集即计入可见）
    val visiblePostNumbers by remember(rows) { derivedStateOf {
        val layout = list.layoutInfo
        val visibleIds = layout.visibleItemsInfo.filter { item ->
            val overlap = minOf(item.offset + item.size, layout.viewportEndOffset) -
                maxOf(item.offset, layout.viewportStartOffset + layout.beforeContentPadding)
            overlap > 0
        }.mapNotNull { postIdFromListKey(it.key) }.toSet()
        rows.filter { it.post.id in visibleIds }.map { it.post.postNumber }
    } }
    val currentPostNumber by remember(rows, visiblePostNumbers) { derivedStateOf {
        visiblePostNumbers.maxOrNull()
    } }
    val firstPostId = remember(rows) { rows.firstOrNull { it.post.postNumber == 1 }?.post?.id }
    val firstPostVisible by remember(list, firstPostId) {
        derivedStateOf { firstPostId != null && list.layoutInfo.itemsBelowTopInset().any { postIdFromListKey(it.key) == firstPostId } }
    }
    LaunchedEffect(visiblePostNumbers, active) {
        onPostsVisible(if (active) visiblePostNumbers else emptyList())
    }
    val currentOnScrolled by rememberUpdatedState(onScrolled)
    LaunchedEffect(topicId, active) {
        if (active) snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
            .drop(1).collect { currentOnScrolled() }
    }
    // 关闭同步时按本地停留淡出；开启同步时只接受上报成功回执或服务端已读字段。
    var sessionReadPosts by remember(topicId) { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(visiblePostNumbers, active, showUnreadDot, syncReadProgress) {
        if (!active || !showUnreadDot || syncReadProgress) return@LaunchedEffect
        val pending = visiblePostNumbers.filter { it !in sessionReadPosts }
        if (pending.isEmpty()) return@LaunchedEffect
        // 停留一小会儿才算读过,避免飞速滑过时蓝点一闪而没、用户根本没看清。
        delay(UNREAD_DOT_DWELL_MS)
        sessionReadPosts = sessionReadPosts + pending
    }
    val totalPosts = maxOf(state.topic?.postsCount ?: 0, state.topic?.postStream?.stream?.size ?: 0)
    val highestFloor = maxOf(totalPosts, state.topic?.highestPostNumber ?: 0, state.posts.maxOfOrNull { it.postNumber } ?: 1)
    val maxRootFloor = remember(rows, treeView) {
        if (treeView) rows.filter { it.depth == 0 }.maxOfOrNull { it.post.postNumber } else null
    }
    val effectiveFloorTotal = remember(highestFloor, maxRootFloor, state.remaining.isEmpty(), treeView) {
        if (treeView && state.remaining.isEmpty() && maxRootFloor != null && maxRootFloor > 0) {
            maxRootFloor
        } else {
            highestFloor
        }
    }
    val hasSideNavigation = showTopicScrollbar && effectiveFloorTotal > 1 && rows.isNotEmpty()
    val hasBottomNavigation = !showTopicScrollbar && effectiveFloorTotal > 3 && !firstPostVisible
    val readingFloorIndicator by remember(rows, list.firstVisibleItemIndex, effectiveFloorTotal, treeView, state.descending) {
        derivedStateOf {
            val visibleIds = list.layoutInfo.itemsBelowTopInset().mapNotNull { postIdFromListKey(it.key) }.toSet()
            val visibleRows = rows.filter { it.post.id in visibleIds }
            if (visibleRows.isEmpty()) {
                val first = rows.firstOrNull()?.post?.postNumber ?: 1
                ReadingFloorIndicator(rootFloor = first, subFloor = null, total = effectiveFloorTotal)
            } else {
                val firstPostVisible = visibleRows.any { it.post.postNumber == 1 }
                val atTopicTop = !list.canScrollBackward || (firstPostVisible && list.firstVisibleItemIndex <= 1)
                val activeRow = if (!state.descending && atTopicTop) visibleRows.first() else visibleRows.last()
                val rootPost = if (activeRow.depth == 0) {
                    activeRow.post
                } else {
                    rows.firstOrNull { it.post.id == activeRow.rootPostId }?.post ?: activeRow.post
                }
                val rootFloor = rootPost.postNumber
                if (treeView) {
                    // 楼中楼模式: 严格只展示主楼层数，不显示子回复层号
                    ReadingFloorIndicator(rootFloor = rootFloor, subFloor = null, total = effectiveFloorTotal)
                } else {
                    val sub = if (activeRow.post.postNumber != rootFloor) activeRow.post.postNumber else null
                    ReadingFloorIndicator(rootFloor = rootFloor, subFloor = sub, total = effectiveFloorTotal)
                }
            }
        }
    }
    LaunchedEffect(list.isScrollInProgress) {
        if (list.isScrollInProgress && showJumpBar) {
            showJumpBar = false
        }
    }
    val firstPostLoaded = state.posts.any { it.postNumber == 1 }
    val showTopError = !located || state.failedLoad == DetailLoad.Previous
    val canReply = state.topic?.canReply == true
    // 写操作全局互斥(ViewModel 侧也是),所以其他楼层的按钮要禁用;
    // 但转圈只画在真正被操作的那一条上,否则点一下"解决方案"整页都在转。
    val writeBusy = state.reactingPosts.isNotEmpty() || composer.submitting
    // 树形视图下,刚发的回复会挂在父楼层之下 —— 父楼层若是折叠或仅预览前3条,需自动展开以便直接看到新回复。
    var lastTarget by remember { mutableStateOf<ComposerTarget?>(null) }
    LaunchedEffect(composer.target) {
        val previous = lastTarget
        lastTarget = composer.target
        if (composer.target == null && previous is ComposerTarget.ReplyTo) {
            val ancestors = postAncestorIds(state.posts, previous.postNumber)
            val directParent = state.posts.firstOrNull { it.postNumber == previous.postNumber }?.id
            val targets = ancestors + setOfNotNull(directParent)
            collapsed = collapsed.filterNot { it in targets }
            expanded = (expanded + targets).distinct()
        }
    }
    // 1 楼在手上时就把它单独拆出来:它既要在前序缺口之上保持置顶,也是评论区头部栏的锚点。
    val opPinned = rows.firstOrNull()?.post?.postNumber == 1
    val headRows = if (opPinned) rows.take(1) else emptyList()
    val bodyRows = if (opPinned) rows.drop(1) else rows
    val headSlices = if (opPinned) slices.takeWhile { it.row.post.id == headRows.first().post.id } else emptyList()
    val bodySlices = slices.drop(headSlices.size)
    val replyTotal = (totalPosts - 1).coerceAtLeast(0)
    val showOrderBar = opPinned && (bodyRows.isNotEmpty() || replyTotal > 0)
    val topErrorCount = if (showTopError && state.error != null) 1 else 0

    // 从后序楼层（如 #46）跳入时列表为 [#1, #28..#46]，必须保留前序缺口供向上补齐。是否连续只看 stream、窗口起点与 consumedIds（即 previousIds）：树形回复可能提前载入 #2，
    // 仅凭"1 楼下方是 #2"会把 [#1, #2, #28…] 误判为连续，漏掉 #3～#27。倒序时 previousIds 恒为空。
    val showPreviousGap = state.previousIds.isNotEmpty()

    fun lazyIndexOf(rowIndex: Int, partIndex: Int = 0): Int {
        val afterHead = rowIndex >= headRows.size
        val orderBarBefore = if (showOrderBar && afterHead) 1 else 0
        val gapBefore = if (showPreviousGap && afterHead) 1 else 0
        val postId = rows.getOrNull(rowIndex)?.post?.id
        val sliceIndex = slices.indexOfFirst { it.row.post.id == postId }.takeIf { it >= 0 } ?: slices.size
        val count = preparedBodies[postId]?.parts?.size ?: 1
        return 1 + topErrorCount + orderBarBefore + gapBefore + sliceIndex + partIndex.coerceIn(0, count - 1)
    }

    suspend fun scrollToFloor(rowIndex: Int) {
        // 负偏移把目标回复的开头放到阅读区域中部，避免被顶部固定栏挡住。
        // 列表两端由 LazyColumn 自行夹紧，不通过长距离动画经过中间楼层。
        val layout = list.layoutInfo
        val centerOffset = -((layout.viewportSize.height - layout.afterContentPadding).coerceAtLeast(0) / 2)
        list.scrollToItem(lazyIndexOf(rowIndex), centerOffset)
    }

    LaunchedEffect(active, state.loading, preparedBodies, rows, savedPositionRestored) {
        val position = initialPosition ?: return@LaunchedEffect
        if (!active || savedPositionRestored || state.loading || state.error != null) return@LaunchedEffect
        val target = rows.firstOrNull { it.post.postNumber == position.postNumber }
            ?: rows.minByOrNull { kotlin.math.abs(it.post.postNumber - position.postNumber) }
            ?: return@LaunchedEffect
        if (preparedBodies[target.post.id] == null) return@LaunchedEffect
        if (position.atTop) list.scrollToItem(0)
        else list.scrollToItem(lazyIndexOf(rows.indexOf(target), position.partIndex), position.offset.coerceAtLeast(0))
        located = true
        savedPositionRestored = true
    }

    val latestPositionCallback by rememberUpdatedState(onReadingPosition)
    val latestPositionProvider by rememberUpdatedState(newValue = {
        val anchor = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
        val slice = slices.firstOrNull { it.key == anchor?.key }
        if (located && savedPositionRestored && state.topic != null && (slice?.body != null || list.firstVisibleItemIndex == 0)) {
            TopicReadingPosition(
                postNumber = slice?.row?.post?.postNumber ?: 1,
                partIndex = slice?.partIndex ?: 0,
                offset = list.firstVisibleItemScrollOffset,
                atTop = list.firstVisibleItemIndex == 0,
                filterUserId = state.filterUserId, descending = state.descending,
                collapsed = collapsed, expanded = expanded,
            )
        } else null
    })
    LaunchedEffect(active, located, savedPositionRestored, state.filterUserId, state.descending, collapsed, expanded) {
        if (active) snapshotFlow {
            if (!list.isScrollInProgress) latestPositionProvider() else null
        }.collect { position -> position?.let(latestPositionCallback) }
    }
    DisposableEffect(topicId, active) {
        onDispose { if (active) latestPositionProvider()?.let(latestPositionCallback) }
    }

    val latestEdgeVisible = if (state.descending) list.firstVisibleItemIndex <= lazyIndexOf(headRows.size)
        else !list.canScrollForward
    LaunchedEffect(active, latestEdgeVisible, list.isScrollInProgress, state.filterUserId) {
        onLiveViewport(active && latestEdgeVisible && state.filterUserId == null, list.isScrollInProgress)
    }
    // 在同一轮布局前按原楼层 key 与像素偏移恢复锚点；树状回复和倒序插入也不跳位置。
    var anchoredRealtimeVersion by remember { mutableIntStateOf(state.realtimeVersion) }
    if (anchoredRealtimeVersion != state.realtimeVersion) {
        val firstIndex = list.firstVisibleItemIndex
        val anchorKey = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == firstIndex }?.key
        val anchorId = postIdFromListKey(anchorKey)
        val anchorPart = partIndexFromListKey(anchorKey)
        val anchorRow = rows.indexOfFirst { it.post.id == anchorId }
        val offset = list.firstVisibleItemScrollOffset
        SideEffect {
            anchoredRealtimeVersion = state.realtimeVersion
            if (anchorRow >= 0 && !list.isScrollInProgress) list.requestScrollToItem(lazyIndexOf(anchorRow, anchorPart), offset)
        }
    }

    LaunchedEffect(pendingTocJump, rows) {
        val target = pendingTocJump ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it.post.id == target.postId }
        if (index >= 0) {
            tocTarget = target.anchor
            val part = preparedBodies[target.postId]?.parts?.indexOfFirst { blocks -> containsHeading(blocks, target.anchor) } ?: 0
            list.animateScrollToItem(lazyIndexOf(index, part.coerceAtLeast(0)))
            withFrameNanos { }
        } else {
            // 目标楼层可能折叠着或还没加载进来。先尝试按楼层号就近定位，
            // 仍然找不到就放弃本次跳转——绝不把 pendingTocJump 留在原地，
            // 否则抽屉不关、界面看起来像卡死。
            val byNumber = rows.indexOfFirst { it.post.postNumber == target.postNumber }
            if (byNumber >= 0) {
                tocTarget = target.anchor
                list.animateScrollToItem(lazyIndexOf(byNumber))
                withFrameNanos { }
            }
        }
        pendingTocJump = null
        showToc = false
    }

    val onJumpToPostAction: (Int) -> Unit = { targetNum ->
        val targetIndex = rows.indexOfFirst { it.post.postNumber == targetNum }
        if (targetIndex >= 0) {
            val targetId = rows[targetIndex].post.id
            scope.launch {
                scrollToFloor(targetIndex)
                highlightedPost = targetId
            }
        }
    }

    val performJumpToFloor: (Int) -> Unit = performJumpToFloor@{ targetFloor ->
        val clamped = targetFloor.coerceIn(1, effectiveFloorTotal)
        if (clamped == 1 && !state.descending && showPreviousGap) {
            pendingTargetFloor = null
            scope.launch { list.scrollToItem(0) }
            onReloadFromStart()
            return@performJumpToFloor
        }
        // 本地和远端选楼统一直接定位，避免跨过大量富文本回复播放滚动动画。
        // 经过 ViewModel 取消旧请求，防止先选远端、再选本地时被旧结果拉回去。
        val target = if (treeView && state.posts.any { it.postNumber == clamped }) {
            rows.asSequence().filter { it.depth == 0 }
                .minByOrNull { abs(it.post.postNumber - clamped) }?.post?.postNumber ?: clamped
        } else clamped
        pendingTargetFloor = target
        onJumpToFloor(target)
    }

    LaunchedEffect(state.error) {
        if (state.error != null) pendingTargetFloor = null
    }

    // 切换正/倒序后把视口带回评论区头部,否则用户会停在原先的滚动偏移上、看不出顺序变了。
    var lastDescending by remember { mutableStateOf(state.descending) }
    LaunchedEffect(state.descending, state.loading, rows) {
        if (lastDescending == state.descending || state.loading) return@LaunchedEffect
        lastDescending = state.descending
        if (!showOrderBar) return@LaunchedEffect
        // 定位尚未完成时，不允许倒序切换滚动覆盖初始定位位置
        if (!located) return@LaunchedEffect
        list.scrollToItem(1 + topErrorCount + headSlices.size)
    }

    val locatePost = remember(state.posts, pendingTargetFloor, locateTarget) {
        val number = pendingTargetFloor ?: locateTarget
        number?.let { resolveTopicFloor(state.posts, it) }
    }
    val locateRowPost = remember(locatePost, rows, treeView, pendingTargetFloor) {
        if (treeView && pendingTargetFloor != null && locatePost != null) {
            rows.asSequence().filter { it.depth == 0 }
                .minByOrNull { abs(it.post.postNumber - locatePost.postNumber) }?.post ?: locatePost
        } else locatePost
    }
    // 只观察目标正文是否就绪，其他楼层分帧发布时不重启正在进行的定位。
    val locateBodyReady = locateRowPost?.let { preparedBodies[it.id]?.matches(it) == true } ?: true
    LaunchedEffect(active, locateTarget, pendingTargetFloor, state.posts, rows, locateBodyReady, treeView, state.loading, state.error, located, state.previousIds.isNotEmpty(), explicitLocateVersion) {
        val targetLocateNumber = pendingTargetFloor ?: locateTarget
        val needLocate = (!located && locateTarget != null) || pendingTargetFloor != null
        if (active && needLocate && !state.loading && state.error == null && targetLocateNumber != null && (savedPositionRestored || initialPosition == null)) {
            val target = locatePost ?: run { located = true; pendingTargetFloor = null; return@LaunchedEffect }
            if (!locateBodyReady) return@LaunchedEffect
            val isUserJump = pendingTargetFloor != null
            if (treeView && isUserJump) {
                // 楼中楼模式下的用户手动跳转: 严格对齐到主楼(depth == 0), 绝不跳进子回复层
                val effectivePost = locateRowPost ?: target
                val index = rows.indexOfFirst { it.post.id == effectivePost.id }
                if (index >= 0) {
                    scrollToFloor(index)
                    highlightedPost = effectivePost.id
                }
            } else {
                val anchorPostNumber = target.postNumber
                if (treeView) {
                    val ancestors = postAncestorIds(state.posts, anchorPostNumber)
                    val needUncollapse = collapsed.any { it in ancestors }
                    val needExpand = ancestors.any { it !in expanded }
                    if (needUncollapse || needExpand) {
                        if (needUncollapse) collapsed = collapsed.filterNot { it in ancestors }
                        if (needExpand) expanded = (expanded + ancestors).distinct()
                        withFrameNanos { }
                        withFrameNanos { }
                    }
                }
                val index = rows.indexOfFirst { it.post.postNumber == anchorPostNumber }
                if (index >= 0) {
                    scrollToFloor(index)
                    withFrameNanos { }
                    if (list.layoutInfo.itemsBelowTopInset().none { postIdFromListKey(it.key) == target.id }) {
                        scrollToFloor(index)
                    }
                    if (isUserJump) highlightedPost = target.id
                }
            }
            // 无论是否滚动成功都终结定位，避免状态悬挂。
            located = true
            pendingTargetFloor = null
        }
    }

    // 向上回填前序切片时锁定当前首个可见楼层锚点，新楼层前置插入后在同一帧恢复视口位置，防止跳屏。
    var upwardAnchor by remember { mutableStateOf<Triple<Long, Int, Int>?>(null) }
    var upwardPrevRowCount by remember { mutableIntStateOf(0) }
    val triggerLoadPrevious = {
        // 仅当窗口起点之前仍有未取楼层时才拉取；每批完成后窗口起点前移到本批首个 ID，
        // 服务端未返回的已删楼层不会被重复请求。
        if (showPreviousGap && !state.loading && state.previousIds.isNotEmpty()) {
            val firstPostId = rows.firstOrNull { it.post.postNumber == 1 }?.post?.id
            val anchorItem = list.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                val key = postIdFromListKey(info.key) ?: return@firstOrNull false
                key != firstPostId
            }
            if (anchorItem != null) {
                upwardAnchor = Triple(postIdFromListKey(anchorItem.key)!!, partIndexFromListKey(anchorItem.key), anchorItem.offset)
                upwardPrevRowCount = rows.size
            }
            onLoadPrevious()
        }
    }
    LaunchedEffect(rows) {
        val anchor = upwardAnchor ?: return@LaunchedEffect
        if (rows.size > upwardPrevRowCount) {
            val idx = rows.indexOfFirst { it.post.id == anchor.first }
            if (idx >= 0) {
                list.scrollToItem(lazyIndexOf(idx, anchor.second), (-anchor.third).coerceAtLeast(0))
            }
            upwardAnchor = null
        }
    }
    val nearGapFromBelow by remember(rows, state.previousIds.size, showPreviousGap) {
        derivedStateOf {
            if (!showPreviousGap) return@derivedStateOf false
            val info = list.layoutInfo.visibleItemsInfo
            val hasGap = info.any { it.key == "load-previous" }
            hasGap && located && pendingTargetFloor == null && (list.isScrollInProgress || !list.canScrollBackward)
        }
    }
    // 自动补页预算：每次用户拖动只放行一批。静止在顶部且缺口持续可见时，不会每批完成后自动连拉整段前序楼层；
    // 程序滚动（锚点恢复）不产生拖动交互，不会重置预算。点击缺口按钮属于明确操作，不受此限制。
    var previousAutoBatches by remember { mutableIntStateOf(0) }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { interaction ->
            if (interaction is androidx.compose.foundation.interaction.DragInteraction.Start) previousAutoBatches = 0
        }
    }
    LaunchedEffect(active, nearGapFromBelow, state.loading, state.previousIds.size, state.error, previousAutoBatches) {
        if (active && nearGapFromBelow && showPreviousGap && !state.loading && state.error == null &&
            state.previousIds.isNotEmpty() && previousAutoBatches < MAX_AUTO_PREVIOUS_BATCHES_PER_DRAG
        ) {
            previousAutoBatches++
            triggerLoadPrevious()
        }
    }

    // 用户发表回复后，自动滚动定位到新发表的楼层并高亮显示
    LaunchedEffect(state.createdPostId, rows) {
        val createdId = state.createdPostId ?: return@LaunchedEffect
        val createdPost = state.posts.firstOrNull { it.id == createdId }
        val parentNumber = createdPost?.effectiveReplyToPostNumber()
        if (parentNumber != null && parentNumber > 1) {
            val parentPost = state.posts.firstOrNull { it.postNumber == parentNumber }
            if (parentPost != null && parentPost.id in collapsed) {
                collapsed = collapsed - parentPost.id
            }
        }
        val targetIdx = rows.indexOfFirst { it.post.id == createdId }
        if (targetIdx >= 0) {
            withFrameNanos { }
            val lazyIndex = lazyIndexOf(targetIdx)
            if (kotlin.math.abs(list.firstVisibleItemIndex - lazyIndex) <= 15) {
                list.animateScrollToItem(lazyIndex)
            } else {
                list.scrollToItem(lazyIndex)
            }
            highlightedPost = createdId
            onCreatedPostShown()
        }
    }

    @Composable
    fun RenderPostEntry(slice: PostContentSlice) {
        val row = slice.row
        val post = row.post
        val isTopicAuthor = topicAuthorUsername != null && post.username == topicAuthorUsername
        val unreadDotVisible = showUnreadDot && signedIn && !post.yours && !post.read &&
            post.postNumber !in state.confirmedReadPostNumbers &&
            (syncReadProgress || post.postNumber !in sessionReadPosts)
        if (!treeView || row.depth == 0) {
            val hasExpandedSubtree = treeView && row.subtreeSize > 0 && post.id !in collapsed
            val unloadedTargetId = row.unloadedCandidateIds.firstOrNull { it !in state.completedReplies }
            val hasUnloadedRootReplies = treeView && unloadedTargetId != null
            val showCollapsedSubtreeBar = treeView && !hasExpandedSubtree && (row.allLoadedCount > 0 || hasUnloadedRootReplies)
            Column(Modifier.fillMaxWidth().background(IosTheme.colors.card)) {
                PostRow(
                    post = post,
                    slice = slice,
                    isTopicAuthor = isTopicAuthor,
                    compactBottom = hasExpandedSubtree || showCollapsedSubtreeBar,
                    showReplyToHint = !treeView,
                    unreadDotVisible = unreadDotVisible,
                    unreadDotPosition = unreadDotPosition,
                    showSignatures = showSignatures,
                    onPicture = { list, idx -> pictureGallery = list to idx },
                    reactions = state.topic?.validReactions.orEmpty(),
                    emojiUrls = state.emojiUrls,
                    busy = writeBusy,
                    pending = post.id in state.reactingPosts,
                    error = state.reactionErrors[post.id],
                    onReact = { onReact(post.id, it) },
                    onOpenBoost = { boostTarget = BoostTarget(post.id, post.postNumber, post.username) },
                    onDeleteBoost = { onDeleteBoost(post.id, it) },
                    onFlagBoost = { boostId, reasonId, message -> onFlagBoost(post.id, boostId, reasonId, message) },
                    onOpenUser = onOpenUser,
                    onRefresh = { onRefreshPost(post.id) },
                    onSolution = { onSolution(post.id) },
                    highlighted = highlightedPost == post.id,
                    canReply = canReply,
                    onReply = { onOpenComposer(ComposerTarget.ReplyTo(topicId, post.postNumber, post.username)) },
                    onManage = { manageTarget = post },
                    replyToUsername = row.replyToUsername,
                    onJumpToPost = onJumpToPostAction.takeUnless { row.parentMissing },
                    signedIn = signedIn,
                    canFlag = !post.yours && post.id !in state.flaggedPosts,
                    onToggleBookmark = { onToggleBookmark(post) },
                    onCopyLink = { onCopyLinkAction(post) },
                    onFlag = { onOpenFlagDialog(post) },
                    onEdit = { onOpenComposer(ComposerTarget.Edit(topicId, post.id, post.postNumber)) },
                    onDelete = { deleteTarget = post },
                )
                if (slice.last && post.postNumber == 1) {
                    val detailTopic = state.topic
                    if (detailTopic != null && detailTopic.sharedIssueVisible) {
                        val marked = detailTopic.userCreatedSharedIssue
                        val canClick = detailTopic.canCreateSharedIssue
                        val updating = state.sharedIssueUpdating
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.Start,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (marked) IosTheme.colors.accent
                                        else IosTheme.colors.fieldBackground,
                                    )
                                    .border(
                                        width = 0.75.dp,
                                        color = if (marked) IosTheme.colors.accent else IosTheme.colors.separator.copy(alpha = 0.6f),
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                    .clickable(enabled = !updating && !writeBusy) {
                                        if (!canClick) {
                                            noticeToast = "提问作者仅展示共鸣人数"
                                        } else if (!signedIn) {
                                            noticeToast = "请先登录后再表态"
                                        } else {
                                            onToggleSharedIssue()
                                        }
                                    }
                                    .graphicsLayer { alpha = if (canClick) 1f else 0.68f }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (updating) {
                                    IosActivityIndicator(diameter = 14.dp)
                                } else {
                                    Text("✋", style = IosTheme.type.footnote)
                                }
                                Text(
                                    text = "俺也一样",
                                    style = IosTheme.type.footnote,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (marked) Color.White else IosTheme.colors.label,
                                )
                                if (detailTopic.sharedIssueCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(
                                                if (marked) Color.White.copy(alpha = 0.22f)
                                                else IosTheme.colors.accent.copy(alpha = 0.12f),
                                            )
                                            .padding(horizontal = 7.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = detailTopic.sharedIssueCount.toString(),
                                            style = IosTheme.type.caption,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (marked) Color.White else IosTheme.colors.accent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (slice.last && showCollapsedSubtreeBar) {
                    val replyLoading = row.unloadedCandidateIds.any { it in state.loadingReplies }
                    val totalHint = maxOf(row.totalSubtreeCount, row.allLoadedCount, post.replyCount, row.childCount)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(IosTheme.colors.fieldBackground)
                            .clickable(enabled = !replyLoading) {
                                collapsed = collapsed - post.id
                                if (row.allLoadedCount > DEFAULT_SUB_REPLY_LIMIT || unloadedTargetId != null) {
                                    expanded = (expanded + post.id).distinct()
                                }
                                if (unloadedTargetId != null) {
                                    collapsed = collapsed - unloadedTargetId
                                    onLoadReplies(unloadedTargetId)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = if (replyLoading) "正在加载回复…" else "查看全部 $totalHint 条回复 >",
                            style = IosTheme.type.footnote,
                            fontWeight = FontWeight.Medium,
                            color = IosTheme.colors.accent,
                        )
                    }
                }
                if (slice.last && !hasExpandedSubtree) {
                    IosDivider()
                }
            }
        } else {
            // ── 贴吧式“楼中楼”子回复区域（默认最多展示前 3 条预览，点击展开全部，与主评论同宽） ──
            val selfHasMore = post.replyCount > row.childCount && post.id !in state.completedReplies
            val isRootExpanded = row.rootPostId in expanded
            val topCorner = if (row.isFirstInSubtree && slice.first) 10.dp else 0.dp
            val boxShape = RoundedCornerShape(
                topStart = topCorner,
                topEnd = topCorner,
                bottomStart = 0.dp,
                bottomEnd = 0.dp,
            )
            Column(Modifier.fillMaxWidth().background(IosTheme.colors.card)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(boxShape)
                        .background(IosTheme.colors.fieldBackground),
                ) {
                    if (slice.first && !row.isFirstInSubtree) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .height(0.5.dp)
                                .background(IosTheme.colors.separator.copy(alpha = 0.6f)),
                        )
                    }
                    SubReplyRow(
                        row = row,
                        slice = slice,
                        isTopicAuthor = isTopicAuthor,
                        unreadDotVisible = unreadDotVisible,
                        unreadDotPosition = unreadDotPosition,
                        showSignatures = showSignatures,
                        onPicture = { list, idx -> pictureGallery = list to idx },
                        reactions = state.topic?.validReactions.orEmpty(),
                        emojiUrls = state.emojiUrls,
                        busy = writeBusy,
                        pending = post.id in state.reactingPosts,
                        error = state.reactionErrors[post.id],
                        onReact = { onReact(post.id, it) },
                        onOpenBoost = { boostTarget = BoostTarget(post.id, post.postNumber, post.username) },
                        onDeleteBoost = { onDeleteBoost(post.id, it) },
                        onFlagBoost = { boostId, reasonId, message -> onFlagBoost(post.id, boostId, reasonId, message) },
                        onOpenUser = onOpenUser,
                        onRefresh = { onRefreshPost(post.id) },
                        highlighted = highlightedPost == post.id,
                        canReply = canReply,
                        onReply = { onOpenComposer(ComposerTarget.ReplyTo(topicId, post.postNumber, post.username)) },
                        onManage = { manageTarget = post },
                        onToggleBookmark = { onToggleBookmark(post) },
                        signedIn = signedIn,
                        canFlag = !post.yours && post.id !in state.flaggedPosts,
                        onCopyLink = { onCopyLinkAction(post) },
                        onFlag = { onOpenFlagDialog(post) },
                        onEdit = { onOpenComposer(ComposerTarget.Edit(topicId, post.id, post.postNumber)) },
                        onDelete = { deleteTarget = post },
                        selfHasMore = selfHasMore && !row.isLastInSubtree && isRootExpanded,
                        selfLoadingReplies = post.id in state.loadingReplies,
                        onLoadSelfReplies = {
                            expanded = (expanded + row.rootPostId).distinct()
                            collapsed = collapsed - post.id
                            onLoadReplies(post.id)
                        },
                    )
                }
                if (slice.last && row.isLastInSubtree) {
                    val moreTargetId = row.unloadedCandidateIds.firstOrNull { it !in state.completedReplies }
                    val moreLoading = row.unloadedCandidateIds.any { it in state.loadingReplies }
                    val hasHiddenLoaded = row.allLoadedCount > row.subtreeSize
                    val canExpandMore = hasHiddenLoaded || moreTargetId != null
                    val totalReplies = maxOf(row.totalSubtreeCount, row.allLoadedCount, row.subtreeSize)
                    val showCollapseButton = isRootExpanded || !canExpandMore
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                            .clip(RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
                            .background(IosTheme.colors.fieldBackground)
                            .then(
                                if (canExpandMore && !showCollapseButton) {
                                    Modifier.clickable(enabled = !moreLoading) {
                                        expanded = (expanded + row.rootPostId).distinct()
                                        collapsed = collapsed - row.rootPostId
                                        if (moreTargetId != null) {
                                            collapsed = collapsed - moreTargetId
                                            onLoadReplies(moreTargetId)
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (canExpandMore) {
                            Text(
                                text = if (moreLoading) "正在加载回复…" else "查看全部 $totalReplies 条回复 >",
                                style = IosTheme.type.footnote,
                                fontWeight = FontWeight.Medium,
                                color = IosTheme.colors.accent,
                                modifier = if (showCollapseButton) {
                                    Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable(enabled = !moreLoading) {
                                            expanded = (expanded + row.rootPostId).distinct()
                                            collapsed = collapsed - row.rootPostId
                                            if (moreTargetId != null) {
                                                collapsed = collapsed - moreTargetId
                                                onLoadReplies(moreTargetId)
                                            }
                                        }
                                        .padding(vertical = 2.dp)
                                } else {
                                    Modifier.padding(vertical = 2.dp)
                                },
                            )
                        } else {
                            Text(
                                text = "共 $totalReplies 条回复",
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.secondaryLabel,
                            )
                        }
                        if (showCollapseButton) {
                            Text(
                                text = "收起回复",
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable {
                                        val rootId = row.rootPostId
                                        val visibleRoot = list.layoutInfo.visibleItemsInfo.firstOrNull { postIdFromListKey(it.key) == rootId }
                                        val rootRowIndex = rows.indexOfFirst { it.post.id == rootId }
                                        val needScrollToRoot = visibleRoot == null || visibleRoot.offset < 0
                                        if (row.allLoadedCount > DEFAULT_SUB_REPLY_LIMIT && rootId in expanded) {
                                            expanded = expanded - rootId
                                        } else {
                                            expanded = expanded - rootId
                                            collapsed = (collapsed + rootId).distinct()
                                        }
                                        if (needScrollToRoot && rootRowIndex >= 0) {
                                            val targetLazyIndex = lazyIndexOf(rootRowIndex, partIndexFromListKey(visibleRoot?.key))
                                            scope.launch {
                                                list.scrollToItem(targetLazyIndex, 0)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    }
                    IosDivider()
                }
            }
        }
    }

    val revealedSpoilers = remember(topicId) { mutableStateMapOf<String, Boolean>() }

    CompositionLocalProvider(
        LocalRevealedSpoilers provides revealedSpoilers,
        LocalOpenTopic provides onOpenTopic,
        LocalOpenCategory provides onOpenCategory,
        LocalSelectionResetKey provides selectionResetKey,
        LocalOpenExternalUrl provides { url ->
            val username = parseInternalUserProfileUrl(url)
            if (username != null) {
                onOpenUserProfile(username)
            } else {
                val category = parseInternalCategoryUrl(url)
                if (category != null) {
                    onOpenCategory(category.categoryId, category.slug, null)
                } else {
                    val tag = parseInternalTagUrl(url)
                    if (tag != null) onOpenTag(tag) else browserUrl = url
                }
            }
        },
        LocalVotePoll provides onVotePoll,
        LocalPollBusy provides { postId -> postId in state.reactingPosts },
        LocalPollError provides { postId -> state.reactionErrors[postId] },
        LocalDecryptSelection provides { selected ->
            val text = selected.trim()
            if (text.isNotBlank()) {
                decryptInput = text
                showDecryptSheet = true
            }
        },
        LocalTocTarget provides tocTarget,
        LocalPostPageActive provides active,
        LocalQuoteSelection provides if (signedIn && state.topic?.canReply == true) { post, selected ->
            onOpenComposer(ComposerTarget.ReplyTo(topicId, post.postNumber, post.username, quote = selected))
        } else null,
        LocalSharePost provides { sharePost = it },
        LocalCopyPostMarkdown provides { copyMarkdown(it.postNumber) },
        LocalPostHistory provides { historyPost = it },
        LocalTopicShareActions provides TopicShareActions(::shareFirstPost, { copyMarkdown(1) }, preparingShare, copyingMarkdown),
        LocalLdcRewardActions provides ldcRewardActions,
        LocalHazeState provides detailHaze,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(textToolbar) {
                    awaitEachGesture {
                        val down = awaitFirstDown(pass = PointerEventPass.Initial)
                        val downPos = down.position
                        val downTime = System.currentTimeMillis()
                        var moved = false

                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                val elapsed = System.currentTimeMillis() - downTime
                                if (!moved && elapsed < 400L) {
                                    if (textToolbar.status == TextToolbarStatus.Shown || CopyInterceptingTextToolbar.hasActive) {
                                        textToolbar.hide()
                                        CopyInterceptingTextToolbar.hideActive()
                                        selectionResetKey++
                                    }
                                }
                                break
                            } else {
                                val dx = change.position.x - downPos.x
                                val dy = change.position.y - downPos.y
                                if (dx * dx + dy * dy > 400f || event.changes.size > 1) {
                                    moved = true
                                }
                            }
                        }
                    }
                }
        ) {
            // 顶栏浮在列表上方：列表从顶栏下方开始、可以滚入顶栏之下，顶栏对其实时模糊；
            // 不支持模糊时顶栏是不透明实色，观感与原来顶栏独占一行一致。
            val topBarDensity = LocalDensity.current
            var topBarHeightPx by remember { mutableIntStateOf(0) }
            val topBarHeight = if (topBarHeightPx > 0) with(topBarDensity) { topBarHeightPx.toDp() } else IosMetrics.navBarHeight
            Box(Modifier.fillMaxSize().background(IosTheme.colors.groupedBackground)) {
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = onRefresh,
                    state = pullState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        val fraction = pullState.distanceFraction
                        if (state.refreshing || fraction > 0f) {
                            Box(
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = topBarHeight + 12.dp)
                                    .graphicsLayer {
                                        alpha = if (state.refreshing) 1f else min(1f, fraction * 1.4f)
                                    },
                            ) {
                                IosActivityIndicator(diameter = 22.dp)
                            }
                        }
                    },
                ) {
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = list,
                            modifier = Modifier.fillMaxSize().appGlassSource(detailHaze),
                            contentPadding = PaddingValues(top = topBarHeight, bottom = 76.dp),
                        ) {
                            item("title") {
                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(state.topic?.title ?: title, style = IosTheme.type.title3)
                                    // ── 药丸工具栏（分类固定靠左，功能按键整体靠右，不散漫且防误触） ──
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        // 1. 分类标签（位置不动，稳定居左）
                                        state.category?.let { CategoryTag(it) }

                                        val topicTags = remember(state.topic?.tags) {
                                            state.topic?.tags.orEmpty().filter { it.isNotBlank() }.distinct()
                                        }
                                        if (topicTags.isNotEmpty()) {
                                            if (state.category != null) Spacer(Modifier.width(6.dp))
                                            TopicTagSelector(tags = topicTags, onOpenTag = onOpenTag)
                                        }

                                        // 弹性占位：将后续功能按键组整体推向右端
                                        Spacer(Modifier.weight(1f))

                                        // 2. 功能按键组（整体靠右聚集，间距适度不散，热区舒适防误触）
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            // 目录药丸（仅当真正有目录时动态出现，保证绝对不重叠）
                                            if (tocEntries.isNotEmpty()) {
                                                Row(
                                                    modifier = Modifier
                                                        .height(26.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (showToc) Color(0xFFEDE9FE) else Color(0xFFF5F3FF))
                                                        .then(
                                                            Modifier.border(
                                                                if (showToc) 1.2.dp else 0.75.dp,
                                                                if (showToc) Color(0xFF7E57C2) else Color(0xFFDDD6FE),
                                                                RoundedCornerShape(8.dp)
                                                            )
                                                        )
                                                        .clickable {
                                                            showToc = !showToc
                                                            authorMenuExpanded = false
                                                        }
                                                        .padding(horizontal = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                ) {
                                                    Text("📖", fontSize = 11.sp)
                                                    Text(
                                                        text = if (showToc) "目录 ▴" else "目录 ▾",
                                                        style = IosTheme.type.footnote.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                                                        color = Color(0xFF7E57C2),
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }

                                            // 解密药丸
                                            Row(
                                                modifier = Modifier
                                                    .height(26.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (scannedCryptoResults.isNotEmpty()) IosTheme.colors.accent.copy(alpha = 0.12f) else Color(0xFFFFF1F0))
                                                    .border(
                                                        0.75.dp,
                                                        if (scannedCryptoResults.isNotEmpty()) IosTheme.colors.accent.copy(alpha = 0.35f) else Color(0xFFFFCDD2),
                                                        RoundedCornerShape(8.dp)
                                                    )
                                                    .clickable { showDecryptSheet = true }
                                                    .padding(horizontal = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Text("🔑", fontSize = 11.sp)
                                                Text(
                                                    text = if (scannedCryptoResults.isNotEmpty()) "解密 (${scannedCryptoResults.size})" else "解密",
                                                    style = IosTheme.type.footnote.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                                                    color = if (scannedCryptoResults.isNotEmpty()) IosTheme.colors.accent else Color(0xFFE53935),
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }

                                            // 关注/通知级别药丸
                                            TopicNotificationSelector(
                                                currentLevel = state.notificationLevel,
                                                onSelectLevel = onSetNotificationLevel,
                                                enabled = signedIn && state.topic != null && !state.notificationLevelUpdating,
                                            )
                                        }
                                    }
                                }
                            }
                            if (showTopError) state.error?.let { message ->
                                item("top-error") { ErrorNotice(message, onRetry) }
                            }
                            items(headSlices, key = { it.key }, contentType = { if (it.first) "post" else "post-part" }) { slice -> RenderPostEntry(slice) }
                            if (showOrderBar) stickyHeader(key = "order-bar") {
                                val isPinned by remember {
                                    derivedStateOf {
                                        list.firstVisibleItemIndex >= 1 + topErrorCount + headSlices.size
                                    }
                                }
                                CommentOrderBar(
                                    total = replyTotal,
                                    descending = state.descending,
                                    busy = state.loading || state.refreshing,
                                    onToggle = onToggleOrder,
                                    authorFilterItems = authorFilterItems,
                                    filterUserId = state.filterUserId,
                                    authorMenuExpanded = authorMenuExpanded,
                                    onAuthorMenuClick = {
                                        authorMenuExpanded = !authorMenuExpanded
                                        showToc = false
                                    },
                                    isPinned = isPinned,
                                )
                            }
                            if (showPreviousGap) item("load-previous") {
                                PreviousSliceGap(
                                    hiddenCount = state.previousIds.size,
                                    loading = state.loading,
                                    onClick = triggerLoadPrevious,
                                )
                            }
                            items(bodySlices, key = { it.key }, contentType = { if (it.first) "post" else "post-part" }) { slice -> RenderPostEntry(slice) }
                            if (state.loading && (state.posts.isEmpty() || state.remaining.isNotEmpty())) {
                                item("loading") { IosLoadingBox() }
                            }
                            if (!showTopError) state.error?.let { message -> item("error") { ErrorNotice(message, onRetry) } }
                            if (!state.loading && state.topic != null && state.posts.isEmpty() && state.error == null) {
                                item("empty") { EmptyNotice() }
                            }
                            if (state.posts.isNotEmpty() && state.remaining.isEmpty() && !state.loading && state.error == null) {
                                item("end") {
                                    Text(
                                        text = when {
                                            state.descending -> "已显示到最早的回复"
                                            state.previousIds.isEmpty() -> "已显示全部可见楼层"
                                            else -> "已到话题末尾"
                                        },
                                        color = IosTheme.colors.secondaryLabel,
                                        style = IosTheme.type.footnote,
                                        modifier = Modifier.padding(20.dp),
                                    )
                                }
                            }
                            val myPendingComments = state.topic?.pendingPosts.orEmpty().filter { it.id > 0L }
                            if (myPendingComments.isNotEmpty()) {
                                items(myPendingComments, key = { "pending-comment-${it.id}" }) { pending ->
                                    val busy = pending.id in state.withdrawingPendingIds
                                    var expanded by remember(pending.id) { mutableStateOf(false) }
                                    val bodyText = pending.body.trim()
                                    val canToggleExpand = bodyText.length > 140 || bodyText.lines().size > 5
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(IosTheme.colors.accent.copy(alpha = 0.08f))
                                            .border(1.dp, IosTheme.colors.accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                            .then(if (canToggleExpand) Modifier.clickable { expanded = !expanded } else Modifier)
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "⏳ 待审评论（仅自己可见）",
                                                style = IosTheme.type.caption,
                                                color = IosTheme.colors.accent,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Spacer(Modifier.weight(1f))
                                            pending.createdAt?.let {
                                                Text(RelativeTime.format(LocalContext.current, it), style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                                            }
                                        }
                                        if (bodyText.isNotBlank()) {
                                            Text(
                                                text = bodyText,
                                                style = IosTheme.type.footnote,
                                                color = IosTheme.colors.label,
                                                maxLines = if (expanded) Int.MAX_VALUE else 6,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (canToggleExpand) {
                                                Text(
                                                    text = if (expanded) "收起全文" else "点击展开全文",
                                                    style = IosTheme.type.caption,
                                                    color = IosTheme.colors.accent,
                                                )
                                            }
                                            Spacer(Modifier.weight(1f))
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(IosTheme.colors.card)
                                                    .clickable(enabled = !busy) { pendingCommentWithdrawTarget = pending }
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
                                                    .clickable(enabled = !busy) { pendingCommentEditTarget = pending }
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
                        if (hasSideNavigation) {
                            TopicFloorScrollbar(
                                currentFloor = pendingTargetFloor ?: readingFloorIndicator.rootFloor,
                                total = effectiveFloorTotal,
                                descending = state.descending,
                                onJumpToFloor = { floor ->
                                    val hiddenLocalFloor = state.posts.any { it.postNumber == floor } &&
                                        rows.none { it.post.postNumber == floor }
                                    val target = if (state.filterUserId != null || hiddenLocalFloor) {
                                        rows.asSequence().filter { !treeView || it.depth == 0 }
                                            .minByOrNull { abs(it.post.postNumber - floor) }?.post?.postNumber
                                    } else floor
                                    if (target != null) performJumpToFloor(target)
                                },
                                modifier = Modifier.align(Alignment.CenterEnd).padding(top = topBarHeight).fillMaxHeight(0.65f),
                            )
                        }

                        // 全屏透明遮罩: 当跳楼浮卡展开时，点击任意外部区域收起浮卡
                        if (!showTopicScrollbar && showJumpBar) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { showJumpBar = false }
                            )
                        }

                        // 快速跳楼浮卡: 悬浮在左下角胶囊上方
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !showTopicScrollbar && showJumpBar,
                            enter = fadeIn() + slideInVertically { it / 2 },
                            exit = fadeOut() + slideOutVertically { it / 2 },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 68.dp)
                                .imePadding()
                        ) {
                            JumpFloorCard(
                                currentFloor = readingFloorIndicator.rootFloor,
                                total = effectiveFloorTotal,
                                displayFloorText = readingFloorIndicator.displayLabel,
                                onJumpTo = { targetFloor ->
                                    performJumpToFloor(targetFloor)
                                },
                                onClose = { showJumpBar = false },
                            )
                        }

                        // 左下角放阅读进度胶囊，右下角放回复按钮，配合列表底部 76dp 留白，彻底避免遮挡最后一条评论的操作栏。
                        // 支持点击左侧回到 1 楼、点击右侧打开跳楼卡片、长按任意区域触感震动并打开跳楼卡片。
                        if (hasBottomNavigation) {
                            ReadingProgressPill(
                                indicator = readingFloorIndicator,
                                savedCount = savedTopicCount,
                                onOpenSavedTopics = onOpenSavedTopics,
                                modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 16.dp),
                                onScrollToTop = {
                                    if (firstPostLoaded && !showPreviousGap) {
                                        scope.launch { list.animateScrollToItem(0) }
                                    } else {
                                        scope.launch { list.scrollToItem(0) }
                                        onReloadFromStart()
                                    }
                                },
                                onOpenJumpBar = {
                                    showJumpBar = !showJumpBar
                                },
                            )
                        }
                        if (savedTopicCount > 0 && showSavedTopicBall && !hasBottomNavigation) {
                            org.linuxdo.android.ui.SavedTopicChip(
                                count = savedTopicCount,
                                onClick = onOpenSavedTopics,
                                modifier = Modifier.fillMaxSize(),
                                initialXRatio = floatingBallXRatio,
                                initialYRatio = floatingBallYRatio,
                                onPositionChange = onFloatingBallPositionChange,
                                hazeState = detailHaze,
                            )
                        }
                        if (canReply) {
                            Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 16.dp)) {
                                ReplyFab(enabled = !writeBusy) {
                                    onOpenComposer(ComposerTarget.NewReply(topicId))
                                }
                            }
                        }
                        (noticeToast ?: state.noticeMessage)?.let { notice ->
                            Text(
                                notice,
                                style = IosTheme.type.footnote,
                                color = Color(0xFF30B85B),
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.align(Alignment.BottomCenter)
                                    .padding(horizontal = 16.dp, vertical = 72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(IosTheme.colors.card)
                                    .border(1.dp, Color(0xFF34C759).copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                        if (scannedCryptoResults.isNotEmpty() && showCryptoPill) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(horizontal = 16.dp, vertical = 72.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(IosTheme.colors.card.copy(alpha = 0.95f))
                                    .border(1.dp, IosTheme.colors.accent.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                                    .clickable { showDecryptSheet = true }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("🔍", style = IosTheme.type.footnote)
                                Text(
                                    "发现 ${scannedCryptoResults.size} 处加密内容",
                                    style = IosTheme.type.footnote,
                                    color = IosTheme.colors.accent,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    "✕",
                                    style = IosTheme.type.caption,
                                    color = IosTheme.colors.secondaryLabel,
                                    modifier = Modifier
                                        .clickable { showCryptoPill = false }
                                        .padding(start = 4.dp),
                                )
                            }
                        }
                    }
                }
                IosNavBar(
                    title = state.topic?.title ?: title,
                    onBack = onBack,
                    trailing = trailing,
                    hazeState = detailHaze,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .onSizeChanged { topBarHeightPx = it.height }
                        // 顶栏空白处的点击不能穿透到滚在下面的楼层（以前顶栏独占一行，不存在这个问题）。
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
                )
            }
            if (composer.open) {
                val isPrivateMessage = state.topic?.isPrivateMessage == true
                ComposerSheet(
                    composer = composer,
                    categoryId = if (isPrivateMessage) null else state.topic?.categoryId,
                    isPrivateMessage = isPrivateMessage,
                    onDraftChange = onDraftChange,
                    onSubmit = onSubmitComposer,
                    onClose = onCloseComposer,
                    onAttach = onAttach,
                    onRemoveAttachment = onRemoveComposerAttachment,
                )
            }
            boostTarget?.let { target ->
                BoostSheet(
                    target = target,
                    draft = boostDraft,
                    onDraftChange = { boostDraft = it },
                    busy = writeBusy,
                    onSend = {
                        val toSend = boostDraft
                        boostTarget = null
                        boostDraft = ""
                        onBoost(target.postId, toSend)
                    },
                    onDismiss = {
                        boostTarget = null
                        boostDraft = ""
                    },
                )
            }
        }
    }
    sharePost?.let { post ->
        PostShareSheet(post, state.topic?.title ?: title, topicId) { sharePost = null }
    }
    pendingCommentWithdrawTarget?.let { target ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingCommentWithdrawTarget = null },
            title = { Text("撤回待审评论？") },
            text = { Text("撤回后该条评论将从审核队列移除且不会发布。") },
            confirmButton = {
                TextButton(onClick = {
                    val current = target
                    pendingCommentWithdrawTarget = null
                    onWithdrawPendingComment(current)
                }) { Text("确认撤回", color = IosTheme.colors.destructive) }
            },
            dismissButton = {
                TextButton(onClick = { pendingCommentWithdrawTarget = null }) { Text("取消") }
            },
        )
    }
    pendingCommentEditTarget?.let { target ->
        val known = TopicRepository.lookupPendingReplyTarget(target.id).first
        val extraHint = if (!known) "\n提示：重启后未保留原引用楼层，撤回后将作为直接回复话题打开。" else ""
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingCommentEditTarget = null },
            title = { Text("撤回并重新编辑评论？") },
            text = { Text("将先撤回待审评论，再把原文带回编辑器。$extraHint") },
            confirmButton = {
                TextButton(onClick = {
                    val current = target
                    pendingCommentEditTarget = null
                    onWithdrawAndEditPendingComment(current)
                }) { Text("撤回并重改", color = IosTheme.colors.accent) }
            },
            dismissButton = {
                TextButton(onClick = { pendingCommentEditTarget = null }) { Text("取消") }
            },
        )
    }
    historyPost?.let { post ->
        PostRevisionSheet(post) { historyPost = null }
    }
    pictureGallery?.let { (imgs, idx) -> ImageViewer(images = imgs, initialIndex = idx) { pictureGallery = null } }
    browserUrl?.let { url ->
        InAppBrowserSheet(url = url, onDismiss = { browserUrl = null })
    }
    if (showDecryptSheet || decryptInput != null) {
        DecryptBottomSheet(
            selectedText = decryptInput,
            scannedResults = scannedCryptoResults,
            onOpenUrl = { url ->
                showDecryptSheet = false
                decryptInput = null
                browserUrl = url
            },
            onDismiss = {
                showDecryptSheet = false
                decryptInput = null
            },
        )
    }
    if (showToc) {
        FullscreenDialog(
            onDismissRequest = { showToc = false },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = { showToc = false },
                    )
                    .safeDrawingPadding()
                    .padding(top = 96.dp, start = 20.dp, end = 20.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .fillMaxWidth()
                        .shadow(elevation = 16.dp, shape = RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(IosTheme.colors.card)
                        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    // Header: 文章目录 + 关闭 ✕
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "文章目录",
                            style = IosTheme.type.headline,
                            fontWeight = FontWeight.Bold,
                            color = IosTheme.colors.label,
                        )
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable { showToc = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("✕", fontSize = 14.sp, color = IosTheme.colors.secondaryLabel)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    IosDivider()
                    Spacer(Modifier.height(4.dp))

                    // 目录项列表
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        tocEntries.forEachIndexed { index, entry ->
                            val isCurrent = entry.anchor == tocTarget || (pendingTocJump == null && index == 0)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onSetFilterUser(null)
                                        pendingTocJump = entry
                                        showToc = false
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .background(IosTheme.colors.accent, CircleShape),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    text = "${index + 1}. ${entry.title}",
                                    style = IosTheme.type.body.copy(fontSize = 14.sp),
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) IosTheme.colors.accent else IosTheme.colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "→",
                                    fontSize = 13.sp,
                                    color = IosTheme.colors.tertiaryLabel,
                                )
                            }
                            if (index < tocEntries.lastIndex) {
                                IosDivider(modifier = Modifier.padding(vertical = 1.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    if (authorMenuExpanded) {
        FullscreenDialog(
            onDismissRequest = { authorMenuExpanded = false },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = { authorMenuExpanded = false },
                    )
                    .safeDrawingPadding()
                    .padding(top = 96.dp, start = 20.dp, end = 20.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .fillMaxWidth()
                        .shadow(elevation = 16.dp, shape = RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(IosTheme.colors.card)
                        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    // Header: 筛选发言者 + 关闭 ✕
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "筛选发言者",
                            style = IosTheme.type.headline,
                            fontWeight = FontWeight.Bold,
                            color = IosTheme.colors.label,
                        )
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable { authorMenuExpanded = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("✕", fontSize = 14.sp, color = IosTheme.colors.secondaryLabel)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    IosDivider()
                    Spacer(Modifier.height(4.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        // 首项: 全部作者
                        val isAllSelected = state.filterUserId == null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    authorMenuExpanded = false
                                    onSetFilterUser(null)
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(IosTheme.colors.fieldBackground),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("👥", fontSize = 13.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "全部楼层",
                                style = IosTheme.type.body.copy(fontSize = 14.sp),
                                fontWeight = if (isAllSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = IosTheme.colors.label,
                                modifier = Modifier.weight(1f),
                            )
                            if (isAllSelected) {
                                Text("✓", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = IosTheme.colors.accent)
                            }
                        }

                        IosDivider(modifier = Modifier.padding(vertical = 1.dp))

                        // 各发言者项
                        authorFilterItems.forEachIndexed { idx, item ->
                            val isSelected = state.filterUserId == item.userId
                            val avatarUrl = item.avatarTemplate?.let { org.linuxdo.android.data.avatarUrlOf(it, size = 96) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        authorMenuExpanded = false
                                        onSetFilterUser(item.userId)
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 头像
                                if (!avatarUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = avatarUrl,
                                        contentDescription = item.username,
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(IosTheme.colors.fieldBackground),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFE1F0FF)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = item.username.firstOrNull()?.uppercase() ?: "U",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = IosTheme.colors.accent,
                                        )
                                    }
                                }

                                Spacer(Modifier.width(10.dp))

                                // 用户名与楼主标识
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = item.username,
                                        style = IosTheme.type.body.copy(fontSize = 14.sp),
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) IosTheme.colors.accent else IosTheme.colors.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (item.isOp) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFFE0F2FE))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = "楼主",
                                                style = IosTheme.type.caption.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                                color = Color(0xFF0284C7),
                                            )
                                        }
                                    }
                                }

                                // 发帖数胶囊
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(IosTheme.colors.fieldBackground)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = "${item.postCount} 帖",
                                        style = IosTheme.type.caption.copy(fontSize = 11.sp),
                                        color = IosTheme.colors.secondaryLabel,
                                    )
                                }
                            }
                            if (idx < authorFilterItems.lastIndex) {
                                IosDivider(modifier = Modifier.padding(vertical = 1.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    manageTarget?.let { post ->
        PostManageDialog(post, onDismiss = { manageTarget = null },
            onEdit = {
                manageTarget = null
                onOpenComposer(ComposerTarget.Edit(topicId, post.id, post.postNumber))
            },
            onDelete = { manageTarget = null; deleteTarget = post })
    }
    deleteTarget?.let { post ->
        DeleteConfirmDialog(post, onDismiss = { deleteTarget = null }) {
            deleteTarget = null
            onDeletePost(post.id)
        }
    }
    state.flagDialogPost?.let { post ->
        FlagDialog(
            post = post,
            submitting = post.id in state.reactingPosts,
            error = state.flagError,
            onDismiss = onCloseFlagDialog,
            onSubmit = { reasonId, message ->
                onSubmitFlag(post.id, reasonId, message)
            },
        )
    }
}

/**
 * 评论区头部栏:左侧总回复数与筛选药丸(贴吧模式),右侧 iOS 分段控件样式的「正序 / 倒序」胶囊。
 * 固定跟在 1 楼下方 —— 向上滑动触顶时吸顶冻结,方便用户随时切换筛选或翻转排序;非顶部取消冻结。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentOrderBar(
    total: Int,
    descending: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    authorFilterItems: List<AuthorFilterItem> = emptyList(),
    filterUserId: Long? = null,
    authorMenuExpanded: Boolean = false,
    onAuthorMenuClick: () -> Unit = {},
    isPinned: Boolean = false,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (isPinned) Modifier.shadow(elevation = 2.dp, clip = false) else Modifier
            )
            .background(IosTheme.colors.card)
    ) {
        FlowRow(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                // 1. 全部回复标签
                Text(
                    text = if (total > 0) "全部回复 $total" else "全部回复",
                    style = IosTheme.type.subheadline,
                    fontWeight = FontWeight.SemiBold,
                    color = IosTheme.colors.label,
                )

                // 2. 筛选药丸（放在全部回复后面，参照贴吧模式）
                if (authorFilterItems.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    val isFiltered = filterUserId != null
                    val pillBg = when {
                        authorMenuExpanded -> Color(0xFFE0F2FE)
                        isFiltered -> IosTheme.colors.accent.copy(alpha = 0.12f)
                        IosTheme.colors.isDark -> Color(0xFF2C2C2E)
                        else -> IosTheme.colors.fieldBackground
                    }
                    val pillTextColor = when {
                        authorMenuExpanded || isFiltered -> Color(0xFF0284C7)
                        IosTheme.colors.isDark -> Color(0xFFE5E5EA)
                        else -> IosTheme.colors.label
                    }
                    val selectedName = authorFilterItems.firstOrNull { it.userId == filterUserId }?.username
                    val isDark = IosTheme.colors.isDark
                    val filterShape = RoundedCornerShape(8.dp)
                    val filterBorder = if (authorMenuExpanded) Color(0xFF0284C7) else (if (isDark) Color(0xFF48484A) else Color(0xFFD1D1D6))
                    Row(
                        modifier = Modifier
                            .widthIn(max = 140.dp)
                            .heightIn(min = 26.dp)
                            .clip(filterShape)
                            .background(pillBg)
                            .border(if (authorMenuExpanded) 1.2.dp else 0.75.dp, filterBorder, filterShape)
                            .clickable(onClick = onAuthorMenuClick)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = when {
                                selectedName != null -> "只看 $selectedName ${if (authorMenuExpanded) "▴" else "▾"}"
                                authorMenuExpanded -> "筛选 ▴"
                                else -> "筛选 ▾"
                            },
                            style = IosTheme.type.footnote.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                            color = pillTextColor,
                            fontWeight = if (authorMenuExpanded || isFiltered) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                        )
                    }
                }
            }

            // 3. 正序 / 倒序
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(IosTheme.colors.fieldBackground)
                    .padding(2.dp),
            ) {
                OrderSegment("正序", selected = !descending, enabled = !busy) { if (descending) onToggle() }
                OrderSegment("倒序", selected = descending, enabled = !busy) { if (!descending) onToggle() }
            }
        }
        IosDivider()
    }
}

@Composable
private fun OrderSegment(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) IosTheme.colors.card else Color.Transparent)
            .clickable(enabled = enabled && !selected, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = IosTheme.type.footnote,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) IosTheme.colors.label else IosTheme.colors.secondaryLabel,
        )
    }
}


/**
 * Discourse 风格的前序未加载楼层折叠条 + 骨架屏（Skeleton Placeholder）。
 * 1 楼与尾部切片之间的未加载楼层收拢在此，向上滑入或点击时展示骨架屏并按 20 楼一批向上回填。
 */
@Composable
private fun PreviousSliceGap(hiddenCount: Int, loading: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (loading) {
            repeat(2) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(IosTheme.colors.card)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(IosTheme.colors.separator),
                        )
                        Column(
                            Modifier.padding(start = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(width = 96.dp, height = 12.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(IosTheme.colors.separator),
                            )
                            Box(
                                Modifier
                                    .size(width = 64.dp, height = 10.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(IosTheme.colors.fieldBackground),
                            )
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth(0.92f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(IosTheme.colors.separator),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.68f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(IosTheme.colors.fieldBackground),
                    )
                }
                IosDivider()
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(IosTheme.colors.groupedBackground)
                .clickable(enabled = !loading, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                IosActivityIndicator(diameter = 16.dp)
                Text(
                    "正在加载前序楼层（剩余 $hiddenCount 层）…",
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.secondaryLabel,
                    modifier = Modifier.padding(start = 8.dp),
                )
            } else {
                Text(
                    "↑ 中间省略 $hiddenCount 层 · 上滑或点击加载",
                    style = IosTheme.type.subheadline,
                    color = IosTheme.colors.accent,
                )
            }
        }
        IosDivider()
    }
}

/** 长按楼层头部弹出的操作面板:增加标题并对齐长按简评弹窗框体大小样式。 */
@Composable
private fun PostManageDialog(post: Post, onDismiss: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val isTopicRoot = post.postNumber <= 1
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
            Text(
                text = if (isTopicRoot) "确认编辑此话题？" else "确认编辑此评论？",
                style = IosTheme.type.headline,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (post.canEdit) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF007AFF))
                            .clickable {
                                onDismiss()
                                onEdit()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PostActionIcon(PostAction.Edit, selected = false, tint = Color.White)
                            Text("编辑", style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                        }
                    }
                }
                if (post.canDelete) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFFF3B30))
                            .clickable {
                                onDismiss()
                                onDelete()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PostActionIcon(PostAction.Delete, selected = false, tint = Color.White)
                            Text("删除", style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

/** 回复整个话题的入口。淡雅蓝白微光质感,与页面底色及阅读进度胶囊自然呼应。 */
@Composable
private fun ReplyFab(enabled: Boolean, onClick: () -> Unit) {
    val tintColor = if (enabled) IosTheme.colors.accent else IosTheme.colors.tertiaryLabel
    val bgBase = IosTheme.colors.card.copy(alpha = 0.95f)
    val bgTint = tintColor.copy(alpha = if (enabled) 0.12f else 0.05f)
    val borderColor = tintColor.copy(alpha = if (enabled) 0.28f else 0.12f)
    val fabShape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .size(46.dp)
            .shadow(elevation = 3.dp, shape = fabShape, clip = false)
            .clip(fabShape)
            .background(bgBase)
            .background(bgTint)
            .border(1.dp, borderColor, fabShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = "回复这个话题" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                val arrow = Path().apply {
                    moveTo(10f, 5f); lineTo(3f, 11f); lineTo(10f, 17f)
                    lineTo(10f, 13f); cubicTo(17f, 12f, 19f, 15f, 21f, 20f)
                    cubicTo(21f, 10f, 17f, 8f, 10f, 9f); close()
                }
                drawPath(arrow, tintColor)
            }
        }
    }
}

/**
 * 左下角的阅读进度胶囊。
 * 双热区设计 + 长按支持:
 * 1. 点击左侧: 平滑回顶(回到 1 楼)
 * 2. 点击右侧: 打开快速跳楼卡片
 * 3. 长按任意区域: 触感震动并打开快速跳楼卡片
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReadingProgressPill(
    indicator: ReadingFloorIndicator,
    savedCount: Int,
    onOpenSavedTopics: () -> Unit,
    modifier: Modifier = Modifier,
    onScrollToTop: () -> Unit,
    onOpenJumpBar: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val arrowColor = IosTheme.colors.accent
    Row(
        modifier = modifier
            .shadow(elevation = 3.dp, shape = RoundedCornerShape(50))
            .appGlassEffect(LocalHazeState.current, RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左半区: 回顶
        Box(
            modifier = Modifier
                .combinedClickable(
                    onClick = onScrollToTop,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onOpenJumpBar()
                    }
                )
                .padding(start = 11.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(13.dp)) {
                scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                    drawLine(arrowColor, Offset(12f, 21f), Offset(12f, 5f), 2f)
                    drawLine(arrowColor, Offset(12f, 4f), Offset(5f, 11f), 2f)
                    drawLine(arrowColor, Offset(12f, 4f), Offset(19f, 11f), 2f)
                }
            }
        }

        // 分割线
        Box(
            modifier = Modifier
                .width(0.8.dp)
                .height(11.dp)
                .background(IosTheme.colors.separator.copy(alpha = 0.6f))
        )

        // 右半区: 楼层展示 + 跳楼触发
        Box(
            modifier = Modifier
                .combinedClickable(
                    onClick = onOpenJumpBar,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onOpenJumpBar()
                    }
                )
                .padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = indicator.displayLabel,
                style = IosTheme.type.caption,
                color = IosTheme.colors.secondaryLabel,
                fontWeight = FontWeight.Medium,
            )
        }
        if (savedCount > 0) {
            Box(Modifier.width(0.8.dp).height(12.dp).background(IosTheme.colors.separator))
            Box(
                Modifier.clickable(onClick = onOpenSavedTopics).height(40.dp).padding(horizontal = 12.dp)
                    .semantics { contentDescription = "打开暂存话题，共 $savedCount 篇" },
                contentAlignment = Alignment.Center,
            ) { Text("暂存 $savedCount", style = IosTheme.type.footnote, color = IosTheme.colors.accent) }
        }
    }
}

/**
 * 快速跳楼寻址浮卡。
 * 纯离线演算 + 单飞防抖:
 * 1. 拖动 Slider 过程中只更新本地预览状态与触感微震, 零网络请求(防止 CF 429 风控);
 * 2. 松手(onValueChangeFinished)或点击确认时发起跳转;
 * 3. 支持首楼、末楼一键直达及精准数字输入。
 */
@Composable
private fun JumpFloorCard(
    currentFloor: Int,
    total: Int,
    displayFloorText: String,
    modifier: Modifier = Modifier,
    onJumpTo: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var sliderValue by remember(currentFloor, total) { mutableStateOf(currentFloor.coerceIn(1, total.coerceAtLeast(1)).toFloat()) }
    var lastVibratedFloor by remember { mutableStateOf(currentFloor) }
    var inputFloorText by remember { mutableStateOf("") }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(12.dp, RoundedCornerShape(20.dp))
            .appGlassEffect(
                LocalHazeState.current,
                RoundedCornerShape(20.dp),
                fallbackColor = IosTheme.colors.card.copy(alpha = 0.98f),
            ),
        shape = RoundedCornerShape(20.dp),
        color = Color.Transparent,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 顶栏: 标题 + 当前楼层指示 + 关闭按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "楼层直达",
                        style = IosTheme.type.subheadline,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.label,
                    )
                    Text(
                        text = "当前 $displayFloorText",
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(IosTheme.colors.fieldBackground)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(IosTheme.colors.fieldBackground)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                }
            }

            // 中栏: 首楼快捷 + 精准数字输入框 + 末楼快捷
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 首楼快捷
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sliderValue.toInt() == 1) IosTheme.colors.accent.copy(alpha = 0.15f) else IosTheme.colors.fieldBackground)
                        .clickable {
                            onJumpTo(1)
                            onClose()
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "首楼 #1",
                        style = IosTheme.type.caption,
                        color = if (sliderValue.toInt() == 1) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                        fontWeight = FontWeight.Medium
                    )
                }

                // 精准数字输入框
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("#", style = IosTheme.type.footnote, color = IosTheme.colors.tertiaryLabel, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(4.dp))
                    BasicTextField(
                        value = inputFloorText,
                        onValueChange = { newText ->
                            if (newText.all { it.isDigit() } && newText.length <= 6) {
                                inputFloorText = newText
                            }
                        },
                        textStyle = IosTheme.type.footnote.copy(color = IosTheme.colors.label),
                        singleLine = true,
                        cursorBrush = SolidColor(IosTheme.colors.accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                val target = inputFloorText.toIntOrNull()
                                if (target != null && target in 1..total) {
                                    onJumpTo(target)
                                    onClose()
                                }
                            }
                        ),
                        decorationBox = { innerTextField ->
                            if (inputFloorText.isEmpty()) {
                                Text("目标楼层", style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
                            }
                            innerTextField()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (inputFloorText.isNotEmpty()) {
                        val target = inputFloorText.toIntOrNull()
                        val valid = target != null && target in 1..total
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (valid) IosTheme.colors.accent else IosTheme.colors.tertiaryLabel.copy(alpha = 0.3f))
                                .clickable(enabled = valid) {
                                    if (target != null) {
                                        onJumpTo(target)
                                        onClose()
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("前往", style = IosTheme.type.caption, color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // 末楼快捷
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sliderValue.toInt() == total) IosTheme.colors.accent.copy(alpha = 0.15f) else IosTheme.colors.fieldBackground)
                        .clickable {
                            onJumpTo(total)
                            onClose()
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "末楼 #$total",
                        style = IosTheme.type.caption,
                        color = if (sliderValue.toInt() == total) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // 底栏: 平滑滑轨 (松手才触发跳转, 零网络风暴)
            if (total > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("滑动寻址", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                        Text(
                            text = "已选 #${sliderValue.toInt()} / $total",
                            style = IosTheme.type.footnote,
                            color = IosTheme.colors.accent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Slider(
                        value = sliderValue,
                        onValueChange = { newVal ->
                            sliderValue = newVal
                            val newFloor = newVal.toInt()
                            if (newFloor != lastVibratedFloor) {
                                lastVibratedFloor = newFloor
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onValueChangeFinished = {
                            onJumpTo(sliderValue.toInt())
                            onClose()
                        },
                        valueRange = 1f..total.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = IosTheme.colors.accent,
                            activeTrackColor = IosTheme.colors.accent,
                            inactiveTrackColor = IosTheme.colors.separator.copy(alpha = 0.3f),
                        ),
                        modifier = Modifier.fillMaxWidth().height(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TopicFloorScrollbar(
    currentFloor: Int,
    total: Int,
    descending: Boolean,
    onJumpToFloor: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestJump by rememberUpdatedState(onJumpToFloor)
    val latestFloor by rememberUpdatedState(currentFloor)
    var dragFraction by remember(total, descending) { mutableStateOf<Float?>(null) }
    var pressed by remember(total, descending) { mutableStateOf(false) }
    val dragging by remember(total, descending) { derivedStateOf { dragFraction != null } }
    val interacting by remember(total, descending) { derivedStateOf { pressed || dragging } }
    val railAlpha by animateFloatAsState(
        targetValue = if (interacting) 0.9f else 0.4f,
        animationSpec = tween(durationMillis = if (interacting) 0 else 180),
        label = "floor-navigation-opacity",
    )
    // 每个触摸采样只更新绘制/位置；楼层文字仅在实际选中楼层变化时更新。
    val fraction = remember(total, descending) {
        derivedStateOf { dragFraction ?: TopicFloorNavigation.fractionOfFloor(latestFloor, total, descending) }
    }
    val previewFloor = remember(total, descending) {
        derivedStateOf { TopicFloorNavigation.floorAtFraction(fraction.value, total, descending) }
    }
    val accent = IosTheme.colors.accent

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val thumbHeight = minOf(40.dp, maxHeight)
        val thumbHeightPx = with(density) { thumbHeight.toPx() }
        val maxHeightPx = with(density) { maxHeight.toPx() }.roundToInt()
        val travelPx = with(density) { (maxHeight - thumbHeight).toPx() }.coerceAtLeast(1f)
        var previewHeightPx by remember { mutableIntStateOf(0) }

        fun fractionAt(y: Float): Float = ((y - thumbHeightPx / 2f) / travelPx).coerceIn(0f, 1f)

        // 视觉滑块紧贴屏幕右缘，32dp 的透明触摸区仍然方便手指拖动。
        Box(
            Modifier.align(Alignment.CenterEnd).width(32.dp).fillMaxHeight()
                .graphicsLayer { alpha = railAlpha }
                .semantics {
                    contentDescription = "楼层导航条"
                    stateDescription = "第 ${previewFloor.value} 楼，共 $total 楼"
                    progressBarRangeInfo = ProgressBarRangeInfo(previewFloor.value.toFloat(), 1f..total.toFloat())
                    setProgress { value ->
                        if (!value.isFinite()) false
                        else {
                            latestJump(value.roundToInt().coerceIn(1, total))
                            true
                        }
                    }
                }
                .pointerInput(total, descending, travelPx) {
                    detectVerticalDragGestures(
                        onDragStart = { dragFraction = fractionAt(it.y) },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            dragFraction = fractionAt(change.position.y)
                        },
                        // 拖动只预览，松手才复用跳楼请求，避免逐帧触发网络加载。
                        onDragEnd = {
                            val target = dragFraction?.let { TopicFloorNavigation.floorAtFraction(it, total, descending) }
                            if (target != null) latestJump(target)
                            dragFraction = null
                        },
                        onDragCancel = { dragFraction = null },
                    )
                }
                .pointerInput(total, descending, travelPx) {
                    // 轻点仅显示按压反馈，跳转只在拖动结束后发起。
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            try { tryAwaitRelease() } finally { pressed = false }
                        },
                    )
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (interacting) {
                    val railWidth = 1.dp.toPx()
                    drawLine(
                        accent.copy(alpha = 0.16f),
                        Offset(size.width - railWidth / 2f, thumbHeightPx / 2f),
                        Offset(size.width - railWidth / 2f, thumbHeightPx / 2f + travelPx),
                        railWidth,
                    )
                }
                val thumbWidth = (if (interacting) 5.dp else 3.dp).toPx()
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(size.width - thumbWidth, fraction.value * travelPx),
                    size = androidx.compose.ui.geometry.Size(thumbWidth, thumbHeightPx),
                    cornerRadius = CornerRadius(thumbWidth / 2f),
                )
            }
        }
        if (dragging) {
            FloorScrollbarPreview(
                floor = previewFloor,
                total = total,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 64.dp)
                    .onSizeChanged { previewHeightPx = it.height }
                    .offset {
                        val rawY = (fraction.value * travelPx + (thumbHeightPx - previewHeightPx) / 2f).roundToInt()
                        val maxY = (maxHeightPx - previewHeightPx).coerceAtLeast(0)
                        IntOffset(0, rawY.coerceIn(0, maxY))
                    },
            )
        }
    }
}

@Composable
private fun FloorScrollbarPreview(floor: State<Int>, total: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .shadow(8.dp, shape)
            .background(IosTheme.colors.card.copy(alpha = 0.96f), shape)
            .border(0.75.dp, IosTheme.colors.separator.copy(alpha = 0.55f), shape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "#${floor.value}",
            style = IosTheme.type.subheadline.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = IosTheme.colors.accent,
            maxLines = 1,
        )
        Text(
            text = " / $total",
            style = IosTheme.type.caption.copy(
                fontSize = 12.sp,
                fontFeatureSettings = "tnum",
            ),
            color = IosTheme.colors.secondaryLabel,
            maxLines = 1,
        )
    }
}

/** 全屏/退出全屏切换按钮图标 (四个朝外直角展开 / 四个朝内折角收起) */
@Composable
private fun FullscreenToggleIcon(isFullScreen: Boolean, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(18.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            if (!isFullScreen) {
                // 四个直角朝外：全屏展开模式
                val p1 = Path().apply { moveTo(3f, 8f); lineTo(3f, 3f); lineTo(8f, 3f) }
                val p2 = Path().apply { moveTo(16f, 3f); lineTo(21f, 3f); lineTo(21f, 8f) }
                val p3 = Path().apply { moveTo(21f, 16f); lineTo(21f, 21f); lineTo(16f, 21f) }
                val p4 = Path().apply { moveTo(8f, 21f); lineTo(3f, 21f); lineTo(3f, 16f) }
                drawPath(p1, tint, style = stroke)
                drawPath(p2, tint, style = stroke)
                drawPath(p3, tint, style = stroke)
                drawPath(p4, tint, style = stroke)
            } else {
                // 四个折角朝内：恢复 1/3 模式
                val p1 = Path().apply { moveTo(3f, 8f); lineTo(8f, 8f); lineTo(8f, 3f) }
                val p2 = Path().apply { moveTo(16f, 3f); lineTo(16f, 8f); lineTo(21f, 8f) }
                val p3 = Path().apply { moveTo(21f, 16f); lineTo(16f, 16f); lineTo(16f, 21f) }
                val p4 = Path().apply { moveTo(8f, 21f); lineTo(8f, 16f); lineTo(3f, 16f) }
                drawPath(p1, tint, style = stroke)
                drawPath(p2, tint, style = stroke)
                drawPath(p3, tint, style = stroke)
                drawPath(p4, tint, style = stroke)
            }
        }
    }
}

/** 贴吧风格图片选择图标：圆角矩形外框 + 小太阳 + 起伏山峰 */
@Composable
internal fun ComposerImageIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // 外边框圆角矩形 (3, 3) 宽高 18x18
            val rectPath = Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = 3f, top = 3f, right = 21f, bottom = 21f,
                        radiusX = 4f, radiusY = 4f
                    )
                )
            }
            drawPath(rectPath, tint, style = stroke)
            // 左上角小太阳圆点
            drawCircle(tint, radius = 1.5f, center = Offset(7.5f, 7.5f))
            // 起伏山峰线条
            val mountain = Path().apply {
                moveTo(3.5f, 17f)
                lineTo(8.5f, 11.5f)
                lineTo(13f, 16f)
                lineTo(16.5f, 12f)
                lineTo(20.5f, 16.5f)
            }
            drawPath(mountain, tint, style = stroke)
        }
    }
}

/** 贴吧风格附件图标：右上折角纸张 + 内部两道横线 */
@Composable
internal fun ComposerAttachmentIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // 折角文件外轮廓
            val doc = Path().apply {
                moveTo(6f, 3f)
                lineTo(14f, 3f)
                lineTo(19f, 8f)
                lineTo(19f, 21f)
                lineTo(6f, 21f)
                close()
            }
            drawPath(doc, tint, style = stroke)
            // 折角折痕
            val fold = Path().apply {
                moveTo(14f, 3f)
                lineTo(14f, 8f)
                lineTo(19f, 8f)
            }
            drawPath(fold, tint, style = stroke)
            // 文本横线1
            drawLine(tint, Offset(9f, 13f), Offset(15f, 13f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            // 文本横线2
            drawLine(tint, Offset(9f, 17f), Offset(16f, 17f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        }
    }
}

/** 贴吧风格表情图标：圆脸轮廓 + 双眼 + 微笑弧线 */
@Composable
internal fun ComposerEmojiIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawCircle(tint, radius = 9f, center = Offset(12f, 12f), style = stroke)
            drawCircle(tint, radius = 1.3f, center = Offset(8.8f, 10f))
            drawCircle(tint, radius = 1.3f, center = Offset(15.2f, 10f))
            drawArc(
                color = tint,
                startAngle = 22f,
                sweepAngle = 136f,
                useCenter = false,
                topLeft = Offset(7.8f, 10.5f),
                size = androidx.compose.ui.geometry.Size(8.4f, 6.2f),
                style = stroke,
            )
        }
    }
}

/** 粗体图标：加粗大写英文字母 B 矢量轮廓，与图片/附件/表情图标保持完全一致的视觉规范 */
@Composable
fun ComposerBoldIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // 坚线主干
            drawLine(tint, Offset(7f, 4f), Offset(7f, 20f), strokeWidth = 2.6f, cap = StrokeCap.Round)
            // 上半弧
            val upper = Path().apply {
                moveTo(7f, 4.5f)
                lineTo(13f, 4.5f)
                cubicTo(16f, 4.5f, 17f, 6.2f, 17f, 8.2f)
                cubicTo(17f, 10.2f, 15.5f, 11.8f, 13f, 11.8f)
                lineTo(7f, 11.8f)
            }
            drawPath(upper, tint, style = stroke)
            // 下半弧
            val lower = Path().apply {
                moveTo(7f, 11.8f)
                lineTo(13.8f, 11.8f)
                cubicTo(17f, 11.8f, 18.5f, 13.8f, 18.5f, 16.2f)
                cubicTo(18.5f, 18.8f, 16.5f, 19.5f, 13.5f, 19.5f)
                lineTo(7f, 19.5f)
            }
            drawPath(lower, tint, style = stroke)
        }
    }
}

/** 投票图标：对齐 Fluxdo squarePollVertical，圆角方框 + 三根高低错落投票柱状条，与粗体/表情/图片图标保持一致的 22.dp 规范 */
@Composable
fun ComposerPollIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawRoundRect(
                color = tint,
                topLeft = Offset(3f, 3f),
                size = androidx.compose.ui.geometry.Size(18f, 18f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.5f, 3.5f),
                style = stroke,
            )
            // 左柱（中等高度）
            drawLine(tint, Offset(8f, 16.8f), Offset(8f, 12.2f), strokeWidth = 2.1f, cap = StrokeCap.Round)
            // 中柱（最高）
            drawLine(tint, Offset(12f, 16.8f), Offset(12f, 7.6f), strokeWidth = 2.1f, cap = StrokeCap.Round)
            // 右柱（中高）
            drawLine(tint, Offset(16f, 16.8f), Offset(16f, 10.0f), strokeWidth = 2.1f, cap = StrokeCap.Round)
        }
    }
}

/** 矢量标签吊牌图标：横向尖角吊牌外轮廓 + 圆孔，与表情/图片/附件保持视觉规范一致 */
@Composable
fun ComposerTagIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(16.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val path = Path().apply {
                moveTo(3.2f, 12f)
                lineTo(8.2f, 6.2f)
                lineTo(20.5f, 6.2f)
                lineTo(20.5f, 17.8f)
                lineTo(8.2f, 17.8f)
                close()
            }
            drawPath(path, tint, style = stroke)
            drawCircle(tint, radius = 1.7f, center = Offset(7.8f, 12f))
        }
    }
}

/** 矢量小锁图标：用于受限/私密分类标识 */
@Composable
fun ComposerLockIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(13.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val shackle = Path().apply {
                moveTo(7f, 11f)
                lineTo(7f, 7f)
                cubicTo(7f, 3.5f, 17f, 3.5f, 17f, 7f)
                lineTo(17f, 11f)
            }
            drawPath(shackle, tint, style = stroke)
            val body = Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = 4.5f, top = 10.5f, right = 19.5f, bottom = 20.5f,
                        radiusX = 3f, radiusY = 3f,
                    )
                )
            }
            drawPath(body, tint)
        }
    }
}

private data class EmojiCategory(
    val title: String,
    val icon: String,
    val emojis: List<String>,
)

private val EMOJI_CATEGORIES = listOf(
    EmojiCategory(
        title = "表情",
        icon = "😀",
        emojis = listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
            "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩",
            "😘", "😗", "😚", "😙", "😋", "😛", "😜", "🤪",
            "😝", "🤑", "🤗", "🫢", "🫣", "🤫", "🤔", "🫡",
            "🤐", "🤨", "😐", "😑", "😶", "🫥", "😏", "😒",
            "🙄", "😬", "😮‍💨", "🤥", "😌", "😔", "😪", "🤤",
            "😴", "😷", "🤒", "🤕", "🤢", "🤮", "🤧", "🥵",
            "🥶", "🥴", "😵", "😵‍💫", "🤯", "🤠", "🥳", "🥸",
            "😎", "🤓", "🧐", "😕", "🫤", "😟", "🙁", "☹️",
            "😮", "😯", "😲", "😳", "🥺", "🥹", "😦", "😧",
            "😨", "😰", "😥", "😢", "😭", "😱", "😖", "😣",
            "😞", "😓", "😩", "😫", "🥱", "😤", "😡", "😠",
            "🤬", "😈", "👿", "💀", "☠️", "💩", "🤡", "👹",
            "👺", "👻", "👽", "👾", "🤖", "😺", "😸", "😹",
        )
    ),
    EmojiCategory(
        title = "人物手势",
        icon = "👋",
        emojis = listOf(
            "👋", "🤚", "🖐️", "✋", "🖖", "🫱", "🫲", "🫳",
            "🫴", "🫷", "🫸", "👌", "🤌", "🤏", "✌️", "🤞",
            "🫰", "🤟", "🤘", "🤙", "👈", "👉", "👆", "🖕",
            "👇", "☝️", "🫵", "👍", "👎", "✊", "👊", "🤛",
            "🤜", "👏", "🙌", "🫶", "👐", "🤲", "🤝", "🙏",
            "✍️", "💅", "🤳", "💪", "🦾", "🦿", "🦵", "🦶",
            "👂", "🦻", "👃", "🫀", "🫁", "🧠", "👀", "👁️",
            "🧑", "👶", "👧", "🧒", "👦", "👩", "👨", "🧓",
            "👴", "👵", "👮", "🕵️", "💂", "👷", "🤴", "👸",
        )
    ),
    EmojiCategory(
        title = "动物自然",
        icon = "🐶",
        emojis = listOf(
            "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼",
            "🐻‍❄️", "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵",
            "🐔", "🐧", "🐦", "🐤", "🦆", "🦅", "🦉", "🦇",
            "🐺", "🐗", "🐴", "🦄", "🐝", "🐛", "🦋", "🐌",
            "🐞", "🐜", "🪰", "🪲", "🪳", "🦟", "🦗", "🕷️",
            "🦂", "🐢", "🐍", "🦎", "🐙", "🦑", "🦐", "🦞",
            "🦀", "🐡", "🐠", "🐟", "🐬", "🐳", "🐋", "🦈",
            "🐊", "🐆", "🐅", "🐃", "🐂", "🐄", "🐎", "🐖",
            "🐏", "🐑", "🦙", "🐐", "🦌", "🐕", "🐩", "🐈",
            "🐓", "🦃", "🦚", "🦜", "🦢", "🕊️", "🐇", "🦝",
            "🌲", "🌳", "🌴", "🌵", "🌾", "🌿", "🍀", "🍁",
            "🍂", "🍃", "🌸", "🌺", "🌼", "🌻", "🌞", "🌝",
            "🌙", "⭐️", "🌟", "✨", "⚡️", "🔥", "🌈", "☀️",
            "⛅️", "☁️", "🌧️", "⛈️", "❄️", "☃️", "💨", "🌊",
        )
    ),
    EmojiCategory(
        title = "美食饮品",
        icon = "🍔",
        emojis = listOf(
            "🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇",
            "🍓", "🫐", "🍈", "🍒", "🍑", "🥭", "🍍", "🥥",
            "🥝", "🍅", "🍆", "🥑", "🥦", "🥬", "🥒", "🌶️",
            "🌽", "🥕", "🧄", "🧅", "🥔", "🍠", "🥐", "🥯",
            "🍞", "🥖", "🥨", "🧀", "🥚", "🍳", "🧈", "🥞",
            "🧇", "🥓", "🥩", "🍗", "🍖", "🌭", "🍔", "🍟",
            "🍕", "🥪", "🥙", "🌮", "🌯", "🥗", "🥘", "🥫",
            "🍝", "🍜", "🍲", "🍛", "🍣", "🍱", "🥟", "🍤",
            "🍙", "🍚", "🍘", "🍢", "🍡", "🍧", "🍨", "🍦",
            "🍰", "🎂", "🍮", "🍭", "🍬", "🍫", "🍿", "🍩",
            "🍪", "🌰", "🥜", "🍯", "🥛", "☕️", "🍵", "🧃",
            "🥤", "🧋", "🍶", "🍺", "🍻", "🥂", "🍷", "🍸",
        )
    ),
    EmojiCategory(
        title = "活动旅行",
        icon = "⚽️",
        emojis = listOf(
            "⚽️", "🏀", "🏈", "⚾️", "🥎", "🎾", "🏐", "🏉",
            "🥏", "🎱", "🏓", "🏸", "🏒", "⛳️", "🏹", "🎣",
            "🥊", "🥋", "🛹", "🛼", "🎿", "🏂", "🏋️", "🤸",
            "⛹️", "🚴", "🏆", "🥇", "🥈", "🥉", "🏅", "🎖️",
            "🎫", "🎟️", "🎪", "🎨", "🎬", "🎤", "🎧", "🎼",
            "🎹", "🥁", "🎷", "🎺", "🎸", "🎻", "🎲", "🎯",
            "🎳", "🎮", "🎰", "🧩", "🚗", "🚕", "🚙", "🚌",
            "🏎️", "🚓", "🚑", "🚒", "🚐", "🛻", "🚚", "🚜",
            "🚲", "🛵", "🏍️", "🚨", "🚄", "🚅", "🚇", "✈️",
            "🛫", "🛬", "🚀", "🛸", "⛵️", "🚤", "🛳️", "🚢",
        )
    ),
    EmojiCategory(
        title = "物品符号",
        icon = "💡",
        emojis = listOf(
            "⌚️", "📱", "💻", "⌨️", "🖥️", "🖨️", "📷", "📸",
            "📹", "🎥", "📞", "☎️", "📺", "📻", "🎙️", "⏰",
            "🕰️", "⏳", "🔋", "🔌", "💡", "🔦", "🕯️", "💸",
            "💵", "💴", "💶", "💰", "💳", "💎", "⚖️", "🔧",
            "🔨", "⚒️", "🛠️", "⛏️", "🔩", "⚙️", "💣", "🔪",
            "🗡️", "⚔️", "🛡️", "⚰️", "🔮", "💈", "💊", "💉",
            "🩺", "🏷️", "🔖", "🔑", "🗝️", "🚪", "📦", "✉️",
            "📩", "📨", "📧", "💌", "📥", "📤", "📮", "📜",
            "📄", "📑", "🧾", "📊", "📈", "📉", "📁", "📂",
            "📰", "📓", "📕", "📗", "📘", "📙", "📚", "📖",
            "🔗", "📎", "✂️", "📌", "📍", "✏️", "✒️", "🔍",
            "🔎", "🔒", "🔓", "❤️", "🧡", "💛", "💚", "💙",
            "💜", "🖤", "🤍", "🤎", "💔", "❣️", "💕", "💞",
            "💓", "💗", "💖", "💘", "💝", "💯", "💢", "💥",
            "💫", "💬", "💭", "🗯️", "💤", "⚠️", "⛔️", "🚫",
            "✅", "❌", "❓", "❗️", "➕", "➖", "➗", "✖️",
            "0️⃣", "1️⃣", "2️⃣", "3️⃣", "4️⃣", "5️⃣", "6️⃣", "7️⃣",
            "8️⃣", "9️⃣", "🔟", "▶️", "⏸️", "⏹️", "🔄", "🔝",
        )
    ),
)

private val ALL_EMOJIS_FLAT = EMOJI_CATEGORIES.flatMap { it.emojis }.distinct()

@Composable
internal fun QuickEmojiPicker(
    enabled: Boolean = true,
    onSelect: (String) -> Unit,
) {
    var selectedCategoryIndex by rememberSaveable { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val isDark = IosTheme.colors.isDark
    val containerBg = if (isDark) Color(0xFF1E1E20) else IosTheme.colors.fieldBackground

    val displayedEmojis = remember(selectedCategoryIndex, searchQuery) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            EMOJI_CATEGORIES.getOrNull(selectedCategoryIndex)?.emojis ?: EMOJI_CATEGORIES[0].emojis
        } else {
            ALL_EMOJIS_FLAT.filter { it.contains(query) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(containerBg)
            .padding(horizontal = 6.dp, vertical = 6.dp),
    ) {
        // 顶部操作栏：搜索框与分类标签
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 搜索框
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isDark) Color(0xFF2C2C2E) else Color(0x1F767680))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🔍", fontSize = 12.sp)
                Spacer(Modifier.width(4.dp))
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        color = IosTheme.colors.label,
                    ),
                    modifier = Modifier.weight(1f),
                    decorationBox = { innerTextField ->
                        if (searchQuery.isEmpty()) {
                            Text(
                                "搜索表情...",
                                fontSize = 13.sp,
                                color = IosTheme.colors.secondaryLabel,
                            )
                        }
                        innerTextField()
                    },
                )
                if (searchQuery.isNotEmpty()) {
                    Text(
                        "✕",
                        fontSize = 11.sp,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier
                            .clickable { searchQuery = "" }
                            .padding(2.dp),
                    )
                }
            }
        }

        // 分类切换 Tab（未搜索时展示）
        if (searchQuery.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                EMOJI_CATEGORIES.forEachIndexed { index, cat ->
                    val selected = index == selectedCategoryIndex
                    val tabBg = if (selected) IosTheme.colors.accent.copy(alpha = 0.15f) else Color.Transparent
                    val textColor = if (selected) IosTheme.colors.accent else IosTheme.colors.secondaryLabel
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(tabBg)
                            .clickable { selectedCategoryIndex = index }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(cat.icon, fontSize = 12.sp)
                        Spacer(Modifier.width(3.dp))
                        Text(
                            cat.title,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = textColor,
                        )
                    }
                }
            }
        }

        // Emoji 网格展示
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (displayedEmojis.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
                    Text("未找到相关表情", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                }
            } else {
                displayedEmojis.chunked(8).forEach { rowEmojis ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowEmojis.forEach { emoji ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = enabled) { onSelect(emoji) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(text = emoji, fontSize = 20.sp)
                            }
                        }
                        if (rowEmojis.size < 8) {
                            repeat(8 - rowEmojis.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 附件横向可视化预览栏。
 * 图片直接显示缩略图，并支持点击大图全屏预览；文件显示图标与名称；右上角提供删除按钮。
 */
@Composable
fun AttachmentPreviewRow(
    attachments: List<AttachedMedia>,
    uploading: Boolean,
    onRemove: (String) -> Unit,
    onPreviewImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (media in attachments) {
            Box(
                modifier = Modifier
                    .size(if (media.isImage) 76.dp else 120.dp, 76.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(IosTheme.colors.card)
                    .border(0.8.dp, IosTheme.colors.separator.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
            ) {
                if (media.isImage) {
                    AsyncImage(
                        model = media.previewUrl,
                        contentDescription = media.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { onPreviewImage(media.previewUrl) },
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        ComposerAttachmentIcon(
                            tint = IosTheme.colors.accent,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = media.name,
                            style = IosTheme.type.caption.copy(fontSize = 11.sp),
                            color = IosTheme.colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 右上角删除按钮
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { onRemove(media.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "✕",
                        style = IosTheme.type.caption.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                }
            }
        }

        if (uploading) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(IosTheme.colors.fieldBackground)
                    .border(0.8.dp, IosTheme.colors.accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IosActivityIndicator(diameter = 16.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "上传中…",
                        style = IosTheme.type.caption.copy(fontSize = 10.sp),
                        color = IosTheme.colors.secondaryLabel,
                    )
                }
            }
        }
    }
}

/** 回复 / 编辑共用的输入弹层。页内底部抽屉设计,完全跟随宿主窗口键盘避让,支持一键全屏展开与收起。 */
@Composable
private fun ComposerSheet(
    composer: ComposerUiState,
    categoryId: Int? = null,
    isPrivateMessage: Boolean = false,
    onDraftChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
    onAttach: (Uri) -> Unit,
    onRemoveAttachment: (String) -> Unit = {},
) {
    val target = composer.target ?: return
    val completionSource = org.linuxdo.android.ui.LocalEditorSuggestionSource.current
    val heading = when (target) {
        is ComposerTarget.NewReply -> "发表评论"
        is ComposerTarget.ReplyTo -> "回复 @${target.username}"
        is ComposerTarget.Edit -> "编辑 #${target.postNumber}"
    }
    val focus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var isFullScreen by rememberSaveable { mutableStateOf(false) }
    var showEmojiPicker by rememberSaveable { mutableStateOf(false) }
    var showPollDialog by remember { mutableStateOf(false) }
    var editingPollTarget by remember { mutableStateOf<Pair<CreatorPollSpan, PollBuilderSpec>?>(null) }
    var previewingImage by remember { mutableStateOf<String?>(null) }
    var editorView by remember(target) { mutableStateOf<RichMarkdownEditorView?>(null) }

    // 编辑原文异步取回时只替换一次草稿。
    LaunchedEffect(target, composer.loadingDraft) {
        if (!composer.loadingDraft) {
            editorView?.setInitialMarkdown(composer.draft, composer.attachments)
        }
    }

    // 弹框打开时默认选中输入框并弹出软键盘
    LaunchedEffect(editorView, composer.loadingDraft) {
        if (!composer.loadingDraft && editorView != null) {
            kotlinx.coroutines.delay(120)
            editorView?.requestInputFocus()
        }
    }

    LaunchedEffect(composer.attachments) {
        editorView?.syncAttachments(composer.attachments)
    }

    val insertToken = { token: String ->
        editorView?.insertToken(token)
    }

    // 系统相册选择器和 SAF 文件选择器都不需要声明存储权限。
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(onAttach)
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onAttach)
    }
    val busy = composer.submitting || composer.uploading

    BackHandler(enabled = true) {
        when {
            showPollDialog -> {
                showPollDialog = false
                editingPollTarget = null
            }
            showEmojiPicker -> showEmojiPicker = false
            else -> onClose()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // 背景半透明暗色遮罩,点击收起弹层
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onClose() },
                ),
        )
        // 底部抽屉面板
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        isFullScreen -> Modifier.fillMaxHeight(0.92f)
                        showEmojiPicker -> Modifier.height(420.dp)
                        composer.attachments.isNotEmpty() || composer.uploading || composer.draft.contains("[poll", ignoreCase = true) -> Modifier.height(380.dp)
                        else -> Modifier.height(280.dp)
                    }
                )
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(IosTheme.colors.card)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}, // 阻止点击穿透到遮罩
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部标题与全屏切换栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // 左侧轻量关闭叉号
                val closeColor = IosTheme.colors.secondaryLabel
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(12.dp)) {
                        drawLine(closeColor, Offset(0f, 0f), Offset(size.width, size.height), strokeWidth = 1.8f, cap = StrokeCap.Round)
                        drawLine(closeColor, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = 1.8f, cap = StrokeCap.Round)
                    }
                }

                Text(
                    heading,
                    style = IosTheme.type.headline,
                    fontWeight = FontWeight.SemiBold,
                    color = IosTheme.colors.label,
                    maxLines = 1,
                )

                // 右上角全屏/恢复 切换图标
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { isFullScreen = !isFullScreen }
                        .semantics { contentDescription = if (isFullScreen) "恢复默认高度" else "全屏显示" },
                    contentAlignment = Alignment.Center,
                ) {
                    FullscreenToggleIcon(isFullScreen = isFullScreen, tint = IosTheme.colors.label)
                }
            }

            // 中间输入区域 (自适应填满剩余空间，基于原生 EditText + ReplacementSpan 所见即所得图文混排)
            val textColorInt = IosTheme.colors.label.toArgb()
            val hintColorInt = IosTheme.colors.tertiaryLabel.toArgb()
            val editorTextSizePx = with(LocalDensity.current) { 16.sp.toPx() }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(IosTheme.colors.fieldBackground),
            ) {
                if (composer.loadingDraft) {
                    IosLoadingBox()
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            RichMarkdownEditorView(ctx).apply {
                                updateThemeColors(textColorInt, hintColorInt)
                                setCompletionSource(
                                    completionSource,
                                    topicId = target.topicId,
                                    categoryId = if (isPrivateMessage) null else categoryId,
                                    includeGroups = !isPrivateMessage,
                                )
                                setInitialMarkdown(composer.draft, composer.attachments)
                                setOnMarkdownChangeListener { newRaw -> onDraftChange(newRaw) }
                                setOnRemoveAttachmentListener { mediaId -> onRemoveAttachment(mediaId) }
                                setOnPreviewImageListener { previewUrl -> previewingImage = previewUrl }
                                setOnEditPollListener { span, spec ->
                                    editingPollTarget = Pair(span, spec)
                                    showPollDialog = true
                                }
                                editorView = this
                                post { requestInputFocus() }
                            }
                        },
                        update = { view ->
                            view.updateThemeColors(textColorInt, hintColorInt)
                            view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, editorTextSizePx)
                            view.setCompletionSource(
                                completionSource,
                                topicId = target.topicId,
                                categoryId = if (isPrivateMessage) null else categoryId,
                                includeGroups = !isPrivateMessage,
                            )
                            view.setOnEditPollListener { span, spec ->
                                editingPollTarget = Pair(span, spec)
                                showPollDialog = true
                            }
                        },
                    )
                }
            }

            composer.error?.let {
                Text(it, style = IosTheme.type.footnote, color = IosTheme.colors.destructive, maxLines = 1)
            }

            // 底部操作栏: 图片/附件/表情 Icon + 上传状态 + 右侧发送胶囊
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 图片 Icon
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !busy) {
                            pickImage.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        }
                        .semantics { contentDescription = "添加图片" },
                    contentAlignment = Alignment.Center,
                ) {
                    ComposerImageIcon(tint = if (busy) IosTheme.colors.tertiaryLabel else IosTheme.colors.label)
                }

                Spacer(Modifier.width(8.dp))

                // 附件 Icon
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !busy) {
                            pickFile.launch(arrayOf("*/*"))
                        }
                        .semantics { contentDescription = "添加附件" },
                    contentAlignment = Alignment.Center,
                ) {
                    ComposerAttachmentIcon(tint = if (busy) IosTheme.colors.tertiaryLabel else IosTheme.colors.label)
                }

                Spacer(Modifier.width(8.dp))

                // 表情 Icon
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (showEmojiPicker) IosTheme.colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable(enabled = !busy) {
                            val next = !showEmojiPicker
                            showEmojiPicker = next
                            if (next) {
                                keyboardController?.hide()
                            } else {
                                runCatching { focus.requestFocus() }
                                keyboardController?.show()
                            }
                        }
                        .semantics { contentDescription = "选择表情" },
                    contentAlignment = Alignment.Center,
                ) {
                    ComposerEmojiIcon(
                        tint = when {
                            busy -> IosTheme.colors.tertiaryLabel
                            showEmojiPicker -> IosTheme.colors.accent
                            else -> IosTheme.colors.label
                        },
                    )
                }

                Spacer(Modifier.width(8.dp))

                // 粗体 Icon
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !busy) {
                            insertToken("**粗体文字**")
                        }
                        .semantics { contentDescription = "加粗文字" },
                    contentAlignment = Alignment.Center,
                ) {
                    ComposerBoldIcon(
                        tint = if (busy) IosTheme.colors.tertiaryLabel else IosTheme.colors.label,
                    )
                }

                Spacer(Modifier.width(8.dp))

                // 投票 Icon
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (showPollDialog) IosTheme.colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable(enabled = !busy) {
                            keyboardController?.hide()
                            showEmojiPicker = false
                            editingPollTarget = null
                            showPollDialog = true
                        }
                        .semantics { contentDescription = "插入投票" },
                    contentAlignment = Alignment.Center,
                ) {
                    ComposerPollIcon(
                        tint = when {
                            busy -> IosTheme.colors.tertiaryLabel
                            showPollDialog -> IosTheme.colors.accent
                            else -> IosTheme.colors.label
                        },
                    )
                }

                if (composer.uploading) {
                    Spacer(Modifier.width(10.dp))
                    IosActivityIndicator(diameter = 16.dp)
                    Text(
                        "上传中…",
                        style = IosTheme.type.caption,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }

                Spacer(Modifier.weight(1f))

                // 发送 / 保存 胶囊按钮
                val sendText = if (target is ComposerTarget.Edit) "保存" else "发表"
                val canSubmit = composer.canSubmit
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (canSubmit) IosTheme.colors.accent else IosTheme.colors.accent.copy(alpha = 0.35f))
                        .clickable(enabled = canSubmit) {
                            editorView?.exportToMarkdown()?.let { onDraftChange(it) }
                            onSubmit()
                        }
                        .padding(horizontal = 22.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (composer.submitting) {
                            IosActivityIndicator(diameter = 14.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            sendText,
                            style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                            color = Color.White,
                        )
                    }
                }
            }

            if (showEmojiPicker) {
                QuickEmojiPicker(enabled = !busy) { emoji ->
                    insertToken(emoji)
                }
            }
        }
    }

    LaunchedEffect(target, composer.loadingDraft) {
        if (!composer.loadingDraft) {
            runCatching { focus.requestFocus() }
            keyboardController?.show()
        }
    }

    if (showPollDialog) {
        val currentRaw = editorView?.exportToMarkdown() ?: composer.draft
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
                val targetPoll = editingPollTarget
                if (targetPoll != null) {
                    editorView?.updatePollSpan(targetPoll.first, resultSpec)
                } else {
                    editorView?.insertPoll(resultSpec)
                }
                showPollDialog = false
                editingPollTarget = null
            },
        )
    }

    previewingImage?.let { previewUrl ->
        ImageViewer(url = previewUrl) { previewingImage = null }
    }
}

@Composable
private fun DeleteConfirmDialog(post: Post, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    // 删掉 1 楼等于删掉整个话题,这个后果必须写在确认框里。
    val isTopicRoot = post.postNumber <= 1
    Dialog(onDismissRequest = onDismiss) {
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
                text = if (isTopicRoot) "确认删除此话题？" else "确认删除此评论？",
                style = IosTheme.type.headline,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (isTopicRoot) {
                Text(
                    "这是 1 楼，删除后整个话题及其下所有回复都会被移除。",
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.secondaryLabel,
                    textAlign = TextAlign.Center,
                )
            }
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
                        .clickable(onClick = onConfirm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "删除",
                        style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthorBadge() {
    Box(
        Modifier
            .padding(start = 5.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(IosTheme.colors.accent.copy(alpha = 0.14f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = "楼主",
            style = IosTheme.type.caption.copy(fontSize = 11.sp),
            fontWeight = FontWeight.Medium,
            color = IosTheme.colors.accent,
        )
    }
}

/** 未读蓝点停留多久才算"读过"并开始淡出。 */
private const val UNREAD_DOT_DWELL_MS = 1_200L

/** 每次拖动最多自动补齐的前序批次数（每批 20 层）。 */
private const val MAX_AUTO_PREVIOUS_BATCHES_PER_DRAG = 1

/**
 * 楼层号右侧的未读小蓝点。变为已读时淡出并收起宽度,
 * 让楼层号仍然贴着右边距,不留空位。
 */
@Composable
private fun UnreadDot(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(500)) + shrinkHorizontally(tween(500)),
    ) {
        Box(
            Modifier
                .padding(start = 4.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(IosTheme.colors.accent),
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun PostRow(
    post: Post,
    slice: PostContentSlice,
    isTopicAuthor: Boolean = false,
    compactBottom: Boolean = false,
    showReplyToHint: Boolean = true,
    unreadDotVisible: Boolean = false,
    unreadDotPosition: UnreadDotPosition = UnreadDotPosition.Avatar,
    showSignatures: Boolean = false,
    onPicture: (List<ImageViewerItem>, Int) -> Unit,
    reactions: List<String>,
    emojiUrls: Map<String, String>,
    busy: Boolean,
    pending: Boolean,
    error: String?,
    onReact: (String) -> Unit,
    onOpenBoost: () -> Unit,
    onDeleteBoost: (Long) -> Unit,
    onFlagBoost: (Long, Int, String?) -> Unit = { _, _, _ -> },
    onOpenUser: (String, String?, String?, String?) -> Unit = { _, _, _, _ -> },
    onRefresh: () -> Unit,
    onSolution: () -> Unit,
    canReply: Boolean,
    onReply: () -> Unit,
    onManage: () -> Unit,
    highlighted: Boolean = false,
    replyToUsername: String? = null,
    onJumpToPost: ((Int) -> Unit)? = null,
    onToggleBookmark: () -> Unit = {},
    onCopyLink: () -> Unit = {},
    onFlag: () -> Unit = {},
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
    signedIn: Boolean = false,
    canFlag: Boolean = !post.yours,
) {
    val blocks = slice.blocks
    val background = if (highlighted) IosTheme.colors.accent.copy(alpha = 0.12f) else IosTheme.colors.card
    val canManage = post.canEdit || post.canDelete
    Column(
        Modifier
            .fillMaxWidth()
            .background(background)
            .padding(start = 16.dp, end = 16.dp, top = if (slice.first) 16.dp else 0.dp, bottom = if (!slice.last) 0.dp else if (compactBottom) 8.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 长按放在头部这一行,而不是整条楼层:正文裹在 SelectionContainer 里,
        // 长按那里是"选择文本",两个手势会抢。
        if (slice.first) {
        Row(
            Modifier.fillMaxWidth().then(
                if (canManage) Modifier
                    .semantics { contentDescription = "长按 #${post.postNumber} 可编辑或删除" }
                    .combinedClickable(enabled = !busy, onClick = {}, onLongClick = onManage)
                else Modifier,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val postAvatarUrl = avatarUrlOf(post.avatarTemplate, post.animatedAvatar, username = post.username)
            val staticAvatarUrl = avatarUrlOf(post.avatarTemplate, null)
            val displayName = post.displayName.ifBlank { post.username }
            Box {
                UserAvatar(
                    avatarUrl = postAvatarUrl,
                    fallbackUrl = staticAvatarUrl,
                    username = post.username,
                    modifier = Modifier.size(32.dp).clickable {
                        AvatarCache.record(post.username, post.animatedAvatar)
                        onOpenUser(post.username, postAvatarUrl, staticAvatarUrl, displayName)
                    },
                    cornerRadius = 4.dp,
                )
                if (unreadDotVisible && unreadDotPosition == UnreadDotPosition.Avatar) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .align(Alignment.TopEnd)
                            .offset(x = 1.dp, y = (-1).dp)
                            .clip(CircleShape)
                            .background(IosTheme.colors.card)
                            .padding(1.dp)
                            .clip(CircleShape)
                            .background(IosTheme.colors.accent),
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        displayName,
                        style = IosTheme.type.subheadline,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            AvatarCache.record(post.username, post.animatedAvatar)
                            onOpenUser(post.username, postAvatarUrl, staticAvatarUrl, displayName)
                        },
                    )
                    if (!post.name.isNullOrBlank() && post.name != post.username) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "@${post.username}",
                            style = IosTheme.type.caption,
                            color = IosTheme.colors.secondaryLabel,
                            modifier = Modifier.clickable {
                                AvatarCache.record(post.username, post.animatedAvatar)
                                onOpenUser(post.username, postAvatarUrl, staticAvatarUrl, displayName)
                            },
                        )
                    }
                    if (isTopicAuthor) {
                        Spacer(Modifier.width(4.dp))
                        AuthorBadge()
                    }
                    if (showReplyToHint) {
                        val parentNum = post.effectiveReplyToPostNumber(includeTopicPost = true)
                        if (parentNum != null && parentNum > 0) {
                            Spacer(Modifier.width(6.dp))
                            val label = if (!replyToUsername.isNullOrBlank()) "⮑ 回复 @$replyToUsername #$parentNum" else "⮑ 回复 #$parentNum"
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(IosTheme.colors.accent.copy(alpha = 0.10f))
                                    .clickable(enabled = onJumpToPost != null) {
                                        onJumpToPost?.invoke(parentNum)
                                    }
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = label,
                                    style = IosTheme.type.caption.copy(fontSize = 11.sp),
                                    color = if (onJumpToPost != null) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(RelativeTime.format(LocalContext.current, post.createdAt), style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                    PostRevisionBadge(post)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("#${post.postNumber}", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                if (unreadDotPosition == UnreadDotPosition.FloorRight) {
                    UnreadDot(unreadDotVisible)
                }
            }
        }
        if (post.acceptedAnswer) Text("✓ 解决方案", style = IosTheme.type.footnote, color = Color(0xFF30B85B))
        }
        if (slice.body == null) PreparingPostBody()
        else CookedContent(blocks, onPicture, postImages = slice.body.images, pollPost = post)
        if (slice.last && slice.body != null && showSignatures) {
            PostSignatureBlock(
                rawSignature = post.userSignature,
                maxHeight = 150.dp,
            )
        }
        if (slice.last && slice.body != null) PostActions(
            post = post,
            reactions = reactions,
            emojiUrls = emojiUrls,
            busy = busy,
            pending = pending,
            error = error,
            onReact = onReact,
            onOpenBoost = onOpenBoost,
            onDeleteBoost = onDeleteBoost,
            onFlagBoost = onFlagBoost,
            onOpenUser = onOpenUser,
            onRefresh = onRefresh,
            onSolution = onSolution,
            canReply = canReply,
            onReply = onReply,
            onToggleBookmark = onToggleBookmark,
            onCopyLink = onCopyLink,
            onFlag = onFlag,
            onEdit = onEdit,
            onDelete = onDelete,
            signedIn = signedIn,
            canFlag = canFlag,
        )
    }
}

/**
 * 贴吧式“楼中楼”单条回复行：紧凑展示在主楼层正下方的圆角灰底容器内，
 * 二级及以上回复自动显示“A 回复 B”，支持点赞、简评、回复及长按编辑/删除。
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SubReplyRow(
    row: TreePost,
    slice: PostContentSlice,
    isTopicAuthor: Boolean,
    unreadDotVisible: Boolean = false,
    unreadDotPosition: UnreadDotPosition = UnreadDotPosition.Avatar,
    showSignatures: Boolean = false,
    onPicture: (List<ImageViewerItem>, Int) -> Unit,
    reactions: List<String>,
    emojiUrls: Map<String, String>,
    busy: Boolean,
    pending: Boolean,
    error: String?,
    onReact: (String) -> Unit,
    onOpenBoost: () -> Unit,
    onDeleteBoost: (Long) -> Unit,
    onFlagBoost: (Long, Int, String?) -> Unit = { _, _, _ -> },
    onOpenUser: (String, String?, String?, String?) -> Unit = { _, _, _, _ -> },
    onRefresh: () -> Unit,
    highlighted: Boolean,
    canReply: Boolean,
    onReply: () -> Unit,
    onManage: () -> Unit,
    selfHasMore: Boolean,
    selfLoadingReplies: Boolean,
    onLoadSelfReplies: () -> Unit,
    onToggleBookmark: () -> Unit = {},
    onCopyLink: () -> Unit = {},
    onFlag: () -> Unit = {},
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
    signedIn: Boolean = false,
    canFlag: Boolean = !row.post.yours,
) {
    val post = row.post
    val blocks = slice.blocks
    val canManage = post.canEdit || post.canDelete
    val bg = if (highlighted) IosTheme.colors.accent.copy(alpha = 0.14f) else Color.Transparent
    Column(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(start = 12.dp, end = 12.dp, top = if (slice.first) 10.dp else 0.dp, bottom = if (slice.last) 10.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (slice.first) {
        Row(
            Modifier.fillMaxWidth().then(
                if (canManage) Modifier
                    .semantics { contentDescription = "长按 #${post.postNumber} 可编辑或删除" }
                    .combinedClickable(enabled = !busy, onClick = {}, onLongClick = onManage)
                else Modifier,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val subAvatarUrl = avatarUrlOf(post.avatarTemplate, post.animatedAvatar, username = post.username)
            val subStaticAvatarUrl = avatarUrlOf(post.avatarTemplate, null)
            val subDisplayName = post.displayName.ifBlank { post.username }
            Box {
                UserAvatar(
                    avatarUrl = subAvatarUrl,
                    fallbackUrl = subStaticAvatarUrl,
                    username = post.username,
                    modifier = Modifier.size(20.dp).clickable {
                        AvatarCache.record(post.username, post.animatedAvatar)
                        onOpenUser(post.username, subAvatarUrl, subStaticAvatarUrl, subDisplayName)
                    },
                    cornerRadius = 3.dp,
                )
                if (unreadDotVisible && unreadDotPosition == UnreadDotPosition.Avatar) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .align(Alignment.TopEnd)
                            .offset(x = 1.dp, y = (-1).dp)
                            .clip(CircleShape)
                            .background(IosTheme.colors.card)
                            .padding(1.dp)
                            .clip(CircleShape)
                            .background(IosTheme.colors.accent),
                    )
                }
            }
            Row(
                Modifier.weight(1f).padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = subDisplayName,
                    style = IosTheme.type.footnote,
                    fontWeight = FontWeight.SemiBold,
                    color = IosTheme.colors.secondaryLabel,
                    modifier = Modifier.clickable {
                        AvatarCache.record(post.username, post.animatedAvatar)
                        onOpenUser(post.username, subAvatarUrl, subStaticAvatarUrl, subDisplayName)
                    },
                )
                if (isTopicAuthor) AuthorBadge()
                row.replyToUsername?.takeIf { it.isNotBlank() }?.let { targetUser ->
                    Text(
                        text = " 回复 ",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.label,
                    )
                    Text(
                        text = targetUser,
                        style = IosTheme.type.footnote,
                        fontWeight = FontWeight.SemiBold,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier.clickable { onOpenUser(targetUser, null, null, null) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${RelativeTime.format(LocalContext.current, post.createdAt)} · #${post.postNumber}",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.tertiaryLabel,
                )
                PostRevisionBadge(post)
                if (unreadDotPosition == UnreadDotPosition.FloorRight) {
                    UnreadDot(unreadDotVisible)
                }
            }
        }
        if (post.acceptedAnswer) Text("✓ 解决方案", style = IosTheme.type.caption, color = Color(0xFF30B85B))
        }
        if (slice.body == null) PreparingPostBody()
        else CookedContent(blocks, onPicture, postImages = slice.body.images, subReply = true, pollPost = post)
        if (slice.last && slice.body != null && showSignatures) {
            PostSignatureBlock(
                rawSignature = post.userSignature,
                maxHeight = 96.dp,
                compact = true,
            )
        }
        if (slice.last && slice.body != null) PostActions(
            post = post,
            reactions = reactions,
            emojiUrls = emojiUrls,
            busy = busy,
            pending = pending,
            error = error,
            onReact = onReact,
            onOpenBoost = onOpenBoost,
            onDeleteBoost = onDeleteBoost,
            onFlagBoost = onFlagBoost,
            onOpenUser = onOpenUser,
            onRefresh = onRefresh,
            onSolution = {},
            canReply = canReply,
            onReply = onReply,
            onToggleBookmark = onToggleBookmark,
            onCopyLink = onCopyLink,
            onFlag = onFlag,
            onEdit = onEdit,
            onDelete = onDelete,
            compact = true,
            signedIn = signedIn,
            canFlag = canFlag,
        )
        if (slice.last && selfHasMore) {
            Text(
                text = if (selfLoadingReplies) "正在加载回复…" else "查看该层更多回复 >",
                style = IosTheme.type.caption,
                fontWeight = FontWeight.Medium,
                color = IosTheme.colors.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = !selfLoadingReplies, onClick = onLoadSelfReplies)
                    .padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
private fun PostActions(
    post: Post,
    reactions: List<String>,
    emojiUrls: Map<String, String>,
    busy: Boolean,
    pending: Boolean,
    error: String?,
    onReact: (String) -> Unit,
    onOpenBoost: () -> Unit,
    onDeleteBoost: (Long) -> Unit,
    onFlagBoost: (Long, Int, String?) -> Unit = { _, _, _ -> },
    onOpenUser: (String, String?, String?, String?) -> Unit = { _, _, _, _ -> },
    onRefresh: () -> Unit,
    onSolution: () -> Unit,
    canReply: Boolean,
    onReply: () -> Unit,
    onToggleBookmark: () -> Unit = {},
    onCopyLink: () -> Unit = {},
    onFlag: () -> Unit = {},
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
    compact: Boolean = false,
    signedIn: Boolean = false,
    canFlag: Boolean = !post.yours,
) {
    val sharePost = LocalSharePost.current
    val copyMarkdown = LocalCopyPostMarkdown.current
    val openHistory = LocalPostHistory.current
    val rewardActions = LocalLdcRewardActions.current
    var rewardTarget by remember { mutableStateOf<org.linuxdo.android.net.LdcRewardTarget?>(null) }
    var chooseReaction by remember { mutableStateOf(false) }
    var visibleBoosts by rememberSaveable(post.id) { mutableIntStateOf(8) }
    var deleteId by remember { mutableStateOf<Long?>(null) }
    var boostActionTarget by remember { mutableStateOf<Boost?>(null) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    if (post.reactions.any { it.count > 0 }) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            post.reactions.filter { it.count > 0 }.forEach { reaction ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ReactionIcon(reaction.id, emojiUrls)
                    Text(" ${reaction.count}", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                }
            }
        }
    }
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 只有这一条楼层在提交时才转圈。
        if (pending) {
            IosActivityIndicator(diameter = 16.dp)
            Spacer(Modifier.width(8.dp))
        }
        if (!compact && (post.canAcceptAnswer || post.canUnacceptAnswer || post.acceptedAnswer)) {
            TiebaPostActionButton(
                label = "解决方案",
                action = PostAction.Solution,
                selected = post.acceptedAnswer,
                enabled = !busy && (post.canAcceptAnswer || post.canUnacceptAnswer),
                compact = compact,
                onClick = onSolution,
            )
        }
        if (!post.yours) {
            val selected = post.currentUserReaction?.id
            val canReact = signedIn && !busy && (selected == null || post.currentUserReaction?.canUndo == true)
            Box {
                TiebaPostActionButton(
                    label = "点赞",
                    action = PostAction.Like,
                    selected = selected != null,
                    enabled = canReact,
                    compact = compact,
                    onClick = { onReact("heart") },
                    onLongClick = { chooseReaction = true },
                )
                if (chooseReaction) {
                    ReactionBubblePopup(
                        reactions = reactions,
                        emojiUrls = emojiUrls,
                        busy = busy,
                        onReact = onReact,
                        onDismiss = { chooseReaction = false },
                    )
                }
            }
        }
        if (canReply) {
            TiebaPostActionButton(
                label = "回复",
                action = PostAction.Reply,
                selected = false,
                enabled = !busy,
                compact = compact,
                onClick = onReply,
            )
        }
        if (post.canBoost) {
            TiebaPostActionButton(
                label = "boost简评",
                action = PostAction.Boost,
                selected = false,
                enabled = !busy,
                compact = compact,
                onClick = onOpenBoost,
            )
        }
        var showMoreMenu by remember { mutableStateOf(false) }
        Box {
            TiebaPostActionButton(
                label = "更多",
                action = PostAction.More,
                selected = false,
                enabled = !busy,
                compact = compact,
                onClick = { showMoreMenu = true },
            )
            if (showMoreMenu) {
                DropdownMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { showMoreMenu = false },
                    modifier = Modifier.background(IosTheme.colors.card),
                ) {
                    if (post.version > 1 && post.canViewEditHistory) {
                        DropdownMenuItem(text = { Text("编辑历史") }, onClick = { showMoreMenu = false; openHistory(post) })
                    }
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PostActionIcon(PostAction.Bookmark, post.bookmarked, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (post.bookmarked) "取消书签" else "添加书签",
                                    color = if (post.bookmarked) IosTheme.colors.accent else IosTheme.colors.label,
                                )
                            }
                        },
                        enabled = signedIn && !busy,
                        onClick = {
                            showMoreMenu = false
                            onToggleBookmark()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PostActionIcon(PostAction.CopyLink, false, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("复制链接", color = IosTheme.colors.label)
                            }
                        },
                        enabled = true,
                        onClick = {
                            showMoreMenu = false
                            onCopyLink()
                        },
                    )
                    val rewardUserId = post.userId?.takeIf { it > 0L }
                    if (signedIn && !post.yours && rewardActions != null && rewardUserId != null && post.username.isNotBlank()) {
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("🪙", fontSize = 15.sp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("打赏 LDC", color = IosTheme.colors.label)
                                }
                            },
                            enabled = !busy,
                            onClick = {
                                showMoreMenu = false
                                rewardTarget = org.linuxdo.android.net.LdcRewardTarget(
                                    userId = rewardUserId,
                                    username = post.username,
                                    displayName = post.displayName,
                                    avatarUrl = org.linuxdo.android.data.avatarUrlOf(post.avatarTemplate, 120),
                                    topicId = post.topicId,
                                    postId = post.id,
                                )
                            },
                        )
                    }
                    if (signedIn && canFlag) {
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PostActionIcon(PostAction.Flag, false, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("举报", color = IosTheme.colors.label)
                                }
                            },
                            enabled = !busy,
                            onClick = {
                                showMoreMenu = false
                                onFlag()
                            },
                        )
                    }
                    if (post.canEdit) {
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PostActionIcon(PostAction.Edit, false, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("编辑", color = IosTheme.colors.label)
                                }
                            },
                            enabled = !busy,
                            onClick = {
                                showMoreMenu = false
                                onEdit()
                            },
                        )
                    }
                    if (post.canDelete) {
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PostActionIcon(PostAction.Delete, false, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("删除", color = IosTheme.colors.destructive)
                                }
                            },
                            enabled = !busy,
                            onClick = {
                                showMoreMenu = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
    error?.let {
        Text(it, style = IosTheme.type.footnote, color = Color(0xFFFF453A))
        IosTextAction("刷新状态", textStyle = IosTheme.type.footnote, onClick = onRefresh)
    }
    val activeRewardTarget = rewardTarget
    if (activeRewardTarget != null && rewardActions != null) {
        LdcRewardSheet(target = activeRewardTarget, actions = rewardActions, onDismiss = { rewardTarget = null })
    }
    if (post.boosts.isNotEmpty()) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      val chipBg = if (compact) IosTheme.colors.card else IosTheme.colors.fieldBackground
      FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        post.boosts.take(visibleBoosts).forEach { boost ->
            key(boost.id) {
                val content = remember(boost.cooked) { CookedParser.parseCached(boost.cooked) }
                Row(Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(50))
                    .background(chipBg)
                    .combinedClickable(
                        enabled = !busy,
                        onClick = { boostActionTarget = boost },
                        onLongClick = if (boost.canDelete) ({ deleteId = boost.id }) else null,
                    )
                    .padding(horizontal = 5.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val boostAvatarUrl = avatarUrlOf(boost.user?.avatarTemplate, boost.user?.animatedAvatar, username = boost.user?.username)
                    val boostStaticAvatarUrl = avatarUrlOf(boost.user?.avatarTemplate, null)
                    UserAvatar(
                        avatarUrl = boostAvatarUrl,
                        fallbackUrl = boostStaticAvatarUrl,
                        username = boost.user?.username,
                        modifier = Modifier.size(18.dp),
                        cornerRadius = 3.dp,
                    )
                    Box(Modifier.padding(start = 4.dp, end = 3.dp)) {
                        val boostRuns = remember(content) {
                            fun collectRuns(blocks: List<CookedBlock>): List<InlineText> = blocks.flatMap { block ->
                                when (block) {
                                    is CookedBlock.Paragraph -> block.runs
                                    is CookedBlock.Spoiler -> collectRuns(block.blocks)
                                    else -> emptyList()
                                }
                            }
                            collectRuns(content)
                        }
                        RichParagraph(boostRuns, compact = true)
                    }
                }
            }
        }
      }
        if (visibleBoosts < post.boosts.size) IosTextAction("更多简评 (${post.boosts.size - visibleBoosts})", textStyle = IosTheme.type.caption) { visibleBoosts += 20 }
        else if (visibleBoosts > 8) IosTextAction("收起简评", textStyle = IosTheme.type.caption) { visibleBoosts = 8 }
    }
    boostActionTarget?.let { boost ->
        BoostActionSheet(
            boost = boost,
            onDismiss = { boostActionTarget = null },
            onOpenAuthor = { username ->
                boostActionTarget = null
                AvatarCache.record(boost.user?.username, boost.user?.animatedAvatar)
                val bAvatar = avatarUrlOf(boost.user?.avatarTemplate, boost.user?.animatedAvatar, username = boost.user?.username)
                val bStatic = avatarUrlOf(boost.user?.avatarTemplate, null)
                onOpenUser(username, bAvatar, bStatic, boost.user?.name)
            },
            onCopy = { text ->
                clipboardManager.setText(AnnotatedString(text))
                Toast.makeText(context, "简评已复制", Toast.LENGTH_SHORT).show()
            },
            onFlag = { reasonId, message ->
                boostActionTarget = null
                onFlagBoost(boost.id, reasonId, message)
            },
            onDelete = {
                boostActionTarget = null
                deleteId = boost.id
            },
        )
    }
    deleteId?.let { id -> Dialog(onDismissRequest = { deleteId = null }) {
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
                text = "确认删除此简评？",
                style = IosTheme.type.headline,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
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
                        .clickable { deleteId = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "取消",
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
                        .clickable { deleteId = null; onDeleteBoost(id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "删除",
                        style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
            }
        }
    } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun BoostActionSheet(
    boost: Boost,
    onDismiss: () -> Unit,
    onOpenAuthor: (String) -> Unit,
    onCopy: (String) -> Unit,
    onFlag: (Int, String?) -> Unit,
    onDelete: () -> Unit,
) {
    val author = boost.user
    val cookedText = remember(boost.cooked) {
        val doc = Jsoup.parse(boost.cooked)
        doc.select("img").forEach { img ->
            val emojiCode = img.attr("title").ifBlank { img.attr("alt") }
            img.replaceWith(org.jsoup.nodes.TextNode(emojiCode))
        }
        android.text.Html.fromHtml(doc.body().html(), android.text.Html.FROM_HTML_MODE_COMPACT)
            .toString()
            .replace("\uFFFC", "")
            .replace("\uFFFD", "")
            .trim()
    }
    var showFlagDialog by remember(boost.id) { mutableStateOf(false) }
    var selectedReason by remember(boost.id) { mutableStateOf(PostFlagReason.Spam) }
    var message by rememberSaveable(boost.id) { mutableStateOf("") }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = IosTheme.colors.card,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetScrollable()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val context = LocalContext.current
            val repository = remember(context) { (context.applicationContext as? org.linuxdo.android.App)?.container?.topicRepository }
            val accountManager = remember(context) { (context.applicationContext as? org.linuxdo.android.App)?.container?.accountManager }

            val cleanUsername = remember(author?.username) {
                author?.username.orEmpty().trim().removePrefix("@")
            }

            val initialIdentity = remember(cleanUsername, author) {
                val cached = if (cleanUsername.isNotBlank()) repository?.getCachedUserCard(cleanUsername) else null
                val myAccount = if (cleanUsername.isNotBlank()) {
                    accountManager?.accounts()?.firstOrNull { it.username.equals(cleanUsername, ignoreCase = true) }
                } else null
                UserCardData(
                    id = author?.id ?: cached?.id ?: 0L,
                    username = cleanUsername.ifBlank { "unknown" },
                    name = author?.name?.takeIf { it.isNotBlank() } ?: cached?.name?.takeIf { it.isNotBlank() } ?: "简评作者",
                    avatarTemplate = author?.avatarTemplate ?: cached?.avatarTemplate,
                    animatedAvatar = author?.animatedAvatar ?: cached?.animatedAvatar ?: AvatarCache.get(cleanUsername),
                    trustLevel = author?.trustLevel ?: cached?.trustLevel ?: myAccount?.trustLevel,
                )
            }

            var identity by remember(boost.id, cleanUsername) { mutableStateOf(initialIdentity) }

            LaunchedEffect(boost.id, cleanUsername) {
                if (cleanUsername.isNotBlank() && repository != null && identity.trustLevel == null) {
                    val freshCard = runCatching { repository.fetchUserCard(cleanUsername) }.getOrNull()
                    if (freshCard != null) {
                        identity = identity.copy(
                            trustLevel = freshCard.trustLevel,
                            name = freshCard.cleanDisplayName.takeIf { it.isNotBlank() } ?: identity.name,
                            avatarTemplate = freshCard.avatarTemplate ?: identity.avatarTemplate,
                            animatedAvatar = freshCard.animatedAvatar ?: identity.animatedAvatar,
                        )
                    }
                }
            }

            CompactUserIdentityHeader(
                user = identity,
                modifier = Modifier.clickable(enabled = cleanUsername.isNotBlank()) {
                    onOpenAuthor(cleanUsername)
                },
            )
            Text(
                cookedText.ifBlank { "（无文本内容）" },
                style = IosTheme.type.body.copy(fontSize = 17.sp, lineHeight = 25.sp),
                color = IosTheme.colors.label,
                modifier = Modifier.fillMaxWidth(),
            )
            IosDivider(startIndent = 0.dp)
            author?.username?.let { username ->
                BoostActionCard(
                    label = "查看作者资料",
                    icon = "person",
                    onClick = { onOpenAuthor(username) },
                )
            }
            BoostActionCard(
                label = "复制简评文本",
                icon = "copy",
                emphasized = true,
                showsChevron = false,
                onClick = { onCopy(cookedText) },
            )
            if (boost.canFlag) {
                BoostActionCard(
                    label = "举报此简评",
                    icon = "warning",
                    destructive = true,
                    showsChevron = false,
                    onClick = { showFlagDialog = true },
                )
            }
            if (boost.canDelete) {
                BoostActionCard(
                    label = "删除简评",
                    icon = "delete",
                    destructive = true,
                    showsChevron = false,
                    onClick = onDelete,
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }

    if (showFlagDialog) Dialog(onDismissRequest = { showFlagDialog = false }) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = 380.dp).clip(RoundedCornerShape(12.dp))
                .background(IosTheme.colors.card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("举报简评", style = IosTheme.type.headline, color = IosTheme.colors.label)
            PostFlagReason.entries.forEach { reason ->
                Row(
                    Modifier.fillMaxWidth().clickable { selectedReason = reason }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selectedReason == reason, onClick = { selectedReason = reason })
                    Column {
                        Text(reason.title, style = IosTheme.type.subheadline)
                        Text(reason.description, style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                    }
                }
            }
            if (selectedReason.requiresMessage) {
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it.take(500) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("补充说明") },
                    minLines = 2,
                    maxLines = 4,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showFlagDialog = false }) { Text("取消") }
                TextButton(
                    enabled = !selectedReason.requiresMessage || message.isNotBlank(),
                    onClick = {
                        showFlagDialog = false
                        onFlag(selectedReason.id, message.takeIf { selectedReason.requiresMessage })
                    },
                ) { Text("提交") }
            }
        }
    }
}

@Composable
private fun BoostActionCard(
    label: String,
    icon: String,
    onClick: () -> Unit,
    emphasized: Boolean = false,
    destructive: Boolean = false,
    showsChevron: Boolean = true,
) {
    val isDark = IosTheme.colors.isDark
    val foreground = when {
        destructive -> IosTheme.colors.destructive
        emphasized -> if (isDark) Color(0xFFD8EEFF) else Color(0xFF145A8D)
        else -> IosTheme.colors.label
    }
    val background = when {
        destructive -> if (isDark) Color(0xFF301E22) else Color(0xFFFFF0F0)
        emphasized -> if (isDark) Color(0xFF224562) else Color(0xFFE0F1FF)
        else -> if (isDark) Color(0xFF24262D) else Color(0xFFF5F7FA)
    }
    val border = when {
        destructive -> IosTheme.colors.destructive.copy(alpha = if (isDark) 0.58f else 0.38f)
        emphasized -> if (isDark) Color(0xFF5A9EC8) else Color(0xFF9CCAE8)
        else -> IosTheme.colors.separator.copy(alpha = 0.65f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoostActionGlyph(icon = icon, tint = foreground, modifier = Modifier.size(28.dp))
        Text(
            text = label,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            modifier = Modifier.padding(start = 16.dp).weight(1f),
        )
        if (showsChevron) {
            Text(
                text = "›",
                fontSize = 34.sp,
                lineHeight = 28.sp,
                color = IosTheme.colors.secondaryLabel,
            )
        }
    }
}

@Composable
private fun BoostActionGlyph(icon: String, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = size.minDimension * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val width = size.width
        val height = size.height
        when (icon) {
            "person" -> {
                drawCircle(tint, radius = width * 0.19f, center = Offset(width * 0.5f, height * 0.3f))
                val body = Path().apply {
                    moveTo(width * 0.17f, height * 0.84f)
                    cubicTo(width * 0.2f, height * 0.57f, width * 0.8f, height * 0.57f, width * 0.83f, height * 0.84f)
                    close()
                }
                drawPath(body, tint)
            }
            "copy" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(width * 0.27f, height * 0.2f),
                    size = androidx.compose.ui.geometry.Size(width * 0.52f, height * 0.62f),
                    cornerRadius = CornerRadius(width * 0.08f, width * 0.08f),
                    style = stroke,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(width * 0.39f, height * 0.1f),
                    size = androidx.compose.ui.geometry.Size(width * 0.22f, height * 0.16f),
                    cornerRadius = CornerRadius(width * 0.05f, width * 0.05f),
                    style = stroke,
                )
            }
            "warning", "delete" -> {
                drawCircle(tint, radius = width * 0.36f)
                drawLine(Color.White, Offset(width * 0.5f, height * 0.3f), Offset(width * 0.5f, height * 0.58f), strokeWidth = width * 0.1f, cap = StrokeCap.Round)
                drawCircle(Color.White, radius = width * 0.055f, center = Offset(width * 0.5f, height * 0.73f))
            }
            else -> Unit
        }
    }
}

/** 向上弹出气泡的 Shape，底部带有指向下方锚点图标的倒三角形指针 */
private class BubbleShape(
    private val cornerRadius: Dp = 22.dp,
    private val arrowWidth: Dp = 14.dp,
    private val arrowHeight: Dp = 7.dp,
    private val arrowCenterXProvider: () -> Float,
) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val arrowW = with(density) { arrowWidth.toPx() }
        val arrowH = with(density) { arrowHeight.toPx() }
        val radius = with(density) { cornerRadius.toPx() }
        val bodyHeight = maxOf(0f, size.height - arrowH)

        val rawCenterX = arrowCenterXProvider()
        val centerX = if (rawCenterX.isNaN() || rawCenterX <= 0f) size.width / 2f else rawCenterX
        val arrowLeft = (centerX - arrowW / 2f).coerceIn(radius, maxOf(radius, size.width - radius - arrowW))
        val arrowRight = arrowLeft + arrowW

        val path = Path().apply {
            moveTo(radius, 0f)
            lineTo(size.width - radius, 0f)
            arcTo(
                Rect(size.width - 2 * radius, 0f, size.width, 2 * radius),
                -90f, 90f, false
            )
            lineTo(size.width, bodyHeight - radius)
            arcTo(
                Rect(size.width - 2 * radius, bodyHeight - 2 * radius, size.width, bodyHeight),
                0f, 90f, false
            )
            lineTo(arrowRight, bodyHeight)
            lineTo(arrowLeft + arrowW / 2f, size.height)
            lineTo(arrowLeft, bodyHeight)
            lineTo(radius, bodyHeight)
            arcTo(
                Rect(0f, bodyHeight - 2 * radius, 2 * radius, bodyHeight),
                90f, 90f, false
            )
            lineTo(0f, radius)
            arcTo(
                Rect(0f, 0f, 2 * radius, 2 * radius),
                180f, 90f, false
            )
            close()
        }
        return Outline.Generic(path)
    }
}

/** 向上弹出的气泡定位计算器，保证在屏幕安全范围内，并回传小三角相对于气泡的 X 坐标 */
private class BubblePopupPositionProvider(
    private val onArrowCenterCalculated: (Float) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val anchorCenterX = anchorBounds.left + anchorBounds.width / 2
        val margin = 24
        val idealX = anchorCenterX - popupContentSize.width / 2
        val x = idealX.coerceIn(margin, maxOf(margin, windowSize.width - popupContentSize.width - margin))
        val relativeArrowX = (anchorCenterX - x).toFloat()
        onArrowCenterCalculated(relativeArrowX)

        var y = anchorBounds.top - popupContentSize.height - 6
        if (y < 40) {
            y = anchorBounds.bottom + 6
        }
        return IntOffset(x, y)
    }
}

/**
 * 长按心形点赞弹出的向上气泡反应选择条。
 * 还原贴吧/微信向上气泡风格，带指向心形的小箭头。
 * 如果一行放不下（超过 6 个），自动排成两行。
 */
@Composable
private fun ReactionBubblePopup(
    reactions: List<String>,
    emojiUrls: Map<String, String>,
    busy: Boolean,
    onReact: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var arrowCenterX by remember { mutableFloatStateOf(0f) }
    val bubbleShape = remember {
        BubbleShape(cornerRadius = 22.dp, arrowWidth = 14.dp, arrowHeight = 7.dp) { arrowCenterX }
    }
    val positionProvider = remember {
        BubblePopupPositionProvider { arrowCenterX = it }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val allReactions = (listOf("heart") + reactions).distinct()
        // 一行最多放 6 个，如果总数 > 6 则分两行展示
        val isTwoRows = allReactions.size > 6
        val perRowCount = if (isTwoRows) ((allReactions.size + 1) / 2).coerceIn(4, 6) else allReactions.size

        Box(
            modifier = Modifier
                .shadow(elevation = 6.dp, shape = bubbleShape, clip = false)
                .clip(bubbleShape)
                .background(IosTheme.colors.card)
                .padding(bottom = 7.dp) // 预留底部小三角高度
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (isTwoRows) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    allReactions.chunked(perRowCount).forEach { rowList ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            rowList.forEach { reaction ->
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = !busy) {
                                            onDismiss()
                                            onReact(reaction)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ReactionIcon(reaction, emojiUrls, modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    allReactions.forEach { reaction ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !busy) {
                                    onDismiss()
                                    onReact(reaction)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            ReactionIcon(reaction, emojiUrls, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 点击 boost 简评弹出的页内底部输入抽屉。
 * 紧贴软键盘上方，避免原悬浮气泡被弹出键盘遮挡或越界。
 */
@Composable
private fun BoostSheet(
    target: BoostTarget,
    draft: String,
    onDraftChange: (String) -> Unit,
    busy: Boolean,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = true) {
        if (!busy) onDismiss()
    }
    val focus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var showEmojiPicker by rememberSaveable { mutableStateOf(false) }
    var textFieldValue by remember {
        mutableStateOf(TextFieldValue(draft, selection = TextRange(draft.length)))
    }

    LaunchedEffect(draft) {
        if (draft != textFieldValue.text) {
            val newSelection = if (textFieldValue.selection.end <= draft.length) {
                textFieldValue.selection
            } else {
                TextRange(draft.length)
            }
            textFieldValue = TextFieldValue(draft, selection = newSelection)
        }
    }

    val insertToken = { token: String ->
        val currentText = textFieldValue.text
        val start = textFieldValue.selection.min.coerceIn(0, currentText.length)
        val end = textFieldValue.selection.max.coerceIn(0, currentText.length)
        val newText = currentText.replaceRange(start, end, token)
        if (newText.length <= BoostLength.RAW_INPUT_CAP) {
            val newCursor = start + token.length
            textFieldValue = TextFieldValue(newText, selection = TextRange(newCursor))
            onDraftChange(newText)
        }
    }
    val length = remember(draft) { measureBoost(draft) }
    val over = length.overVisible || length.overEmoji
    val canSend = length.submittable && !busy

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (!busy) onDismiss() },
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(IosTheme.colors.card)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "简评 #${target.postNumber} · @${target.username}",
                    style = IosTheme.type.headline,
                    fontWeight = FontWeight.SemiBold,
                    color = IosTheme.colors.label,
                    maxLines = 1,
                )
                val closeColor = IosTheme.colors.secondaryLabel
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !busy, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(11.dp)) {
                        drawLine(closeColor, Offset(0f, 0f), Offset(size.width, size.height), strokeWidth = 1.8f, cap = StrokeCap.Round)
                        drawLine(closeColor, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = 1.8f, cap = StrokeCap.Round)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 76.dp, max = 120.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(IosTheme.colors.fieldBackground)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                BasicTextField(
                    value = textFieldValue,
                    onValueChange = { newValue ->
                        if (newValue.text.length <= BoostLength.RAW_INPUT_CAP) {
                            textFieldValue = newValue
                            if (newValue.text != draft) {
                                onDraftChange(newValue.text)
                            }
                        }
                    },
                    textStyle = IosTheme.type.body.copy(color = IosTheme.colors.label),
                    cursorBrush = SolidColor(IosTheme.colors.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                    decorationBox = { field ->
                        Box {
                            if (textFieldValue.text.isEmpty()) {
                                Text("写一句简评…", style = IosTheme.type.body, color = IosTheme.colors.tertiaryLabel)
                            }
                            field()
                        }
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (showEmojiPicker) IosTheme.colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable(enabled = !busy) {
                                val next = !showEmojiPicker
                                showEmojiPicker = next
                                if (next) {
                                    keyboardController?.hide()
                                } else {
                                    runCatching { focus.requestFocus() }
                                    keyboardController?.show()
                                }
                            }
                            .semantics { contentDescription = "选择表情" },
                        contentAlignment = Alignment.Center,
                    ) {
                        ComposerEmojiIcon(
                            tint = when {
                                busy -> IosTheme.colors.tertiaryLabel
                                showEmojiPicker -> IosTheme.colors.accent
                                else -> IosTheme.colors.label
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = "可见 ${length.visible}/${BoostLength.MAX_VISIBLE} · 表情 ${length.emoji}/${BoostLength.MAX_EMOJI}",
                        style = IosTheme.type.caption,
                        color = if (over) IosTheme.colors.destructive else IosTheme.colors.secondaryLabel,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clickable(enabled = !busy, onClick = onDismiss)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("取消", style = IosTheme.type.subheadline, color = IosTheme.colors.secondaryLabel)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (canSend) IosTheme.colors.accent else IosTheme.colors.accent.copy(alpha = 0.35f))
                            .clickable(enabled = canSend, onClick = onSend)
                            .padding(horizontal = 20.dp, vertical = 7.dp),
                    ) {
                        Text("发送", style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium), color = Color.White)
                    }
                }
            }

            if (showEmojiPicker) {
                QuickEmojiPicker(enabled = !busy) { emoji ->
                    insertToken(emoji)
                }
            }
        }
    }

    LaunchedEffect(target.postId) {
        runCatching { focus.requestFocus() }
    }
}

@Composable
private fun ReactionIcon(name: String, urls: Map<String, String>, modifier: Modifier = Modifier.size(20.dp)) {
    AsyncImage(urls[name] ?: Config.resolveUrlWithCdn("/images/emoji/twemoji/$name.png?v=15"), name, modifier = modifier)
}

internal enum class PostAction { Solution, Like, Boost, Reply, Edit, Delete, Bookmark, CopyLink, Flag, More, Pin, Search, Share, Markdown }

@Composable
internal fun PostActionIcon(
    action: PostAction,
    selected: Boolean,
    tint: Color? = null,
    modifier: Modifier = Modifier.size(20.dp),
) {
    val color = tint ?: when {
        action == PostAction.Solution && selected -> Color(0xFF30B85B)
        action == PostAction.Delete -> IosTheme.colors.destructive
        action == PostAction.Bookmark && selected -> IosTheme.colors.accent
        selected -> IosTheme.colors.accent
        else -> IosTheme.colors.secondaryLabel
    }
    val cardBg = IosTheme.colors.card
    Canvas(modifier) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val shape = Path()
            when (action) {
                PostAction.Solution -> {
                    rotate(-45f, pivot = Offset(12f, 12f)) {
                        // 水平向左钥匙：右侧圆环头部，向左下伸出钥匙柄与钥匙齿
                        val outerRadius = 4.8f
                        val innerRadius = 2.3f
                        val headCenter = Offset(16f, 12f)
                        val keyPath = Path().apply {
                            moveTo(11.5f, 10.4f)
                            lineTo(4.5f, 10.4f)
                            arcTo(
                                Rect(3f, 10.4f, 6f, 13.6f),
                                -90f, -180f, false
                            )
                            lineTo(6.5f, 13.6f)
                            lineTo(6.5f, 16.2f)
                            lineTo(8f, 16.2f)
                            lineTo(8f, 13.6f)
                            lineTo(9.5f, 13.6f)
                            lineTo(9.5f, 16.2f)
                            lineTo(11f, 16.2f)
                            lineTo(11f, 13.6f)
                            lineTo(11.5f, 13.6f)
                        }
                        drawCircle(color, outerRadius, headCenter, style = Stroke(1.7f))
                        drawCircle(color, innerRadius, headCenter, style = Stroke(1.5f))
                        drawPath(keyPath, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                PostAction.Like -> {
                    shape.moveTo(12f, 21.3f)
                    shape.cubicTo(10.2f, 19.5f, 3.2f, 13.4f, 3.2f, 8.2f)
                    shape.cubicTo(3.2f, 3.5f, 9.8f, 2.2f, 12f, 6.6f)
                    shape.cubicTo(14.2f, 2.2f, 20.8f, 3.5f, 20.8f, 8.2f)
                    shape.cubicTo(20.8f, 13.4f, 13.8f, 19.5f, 12f, 21.3f)
                    shape.close()
                    if (selected) {
                        drawPath(shape, color)
                    } else {
                        drawPath(shape, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                PostAction.Boost -> {
                    rotate(45f, pivot = Offset(12f, 12f)) {
                        val rocket = Path().apply {
                            moveTo(12f, 3.5f)
                            cubicTo(14.8f, 7.5f, 15f, 12f, 14.5f, 14.5f)
                            lineTo(18.5f, 16.5f)
                            lineTo(18.5f, 18.5f)
                            lineTo(14f, 17f)
                            lineTo(13.2f, 18.8f)
                            lineTo(10.8f, 18.8f)
                            lineTo(10f, 17f)
                            lineTo(5.5f, 18.5f)
                            lineTo(5.5f, 16.5f)
                            lineTo(9.5f, 14.5f)
                            cubicTo(9f, 12f, 9.2f, 7.5f, 12f, 3.5f)
                            close()
                        }
                        drawPath(rocket, color)
                        drawCircle(if (selected) Color.White else cardBg, radius = 1.6f, center = Offset(12f, 9f))
                    }
                }
                // Discourse PC 原生实心左弯回复箭头 (FontAwesome fa-reply 矢量造型)
                PostAction.Reply -> {
                    shape.moveTo(3.5f, 11.5f)
                    shape.lineTo(10.5f, 5f)
                    shape.lineTo(10.5f, 8.8f)
                    shape.cubicTo(16.5f, 8.8f, 20.5f, 11.5f, 21f, 18.5f)
                    shape.cubicTo(19.2f, 15f, 15.5f, 13.5f, 10.5f, 13.8f)
                    shape.lineTo(10.5f, 18f)
                    shape.close()
                    drawPath(shape, color)
                }
                // 铅笔
                PostAction.Edit -> {
                    shape.moveTo(4f, 20f); shape.lineTo(8f, 19f); shape.lineTo(20f, 7f)
                    shape.lineTo(17f, 4f); shape.lineTo(5f, 16f); shape.close()
                    drawPath(shape, color, style = Stroke(1.7f))
                    drawLine(color, Offset(15f, 6f), Offset(18f, 9f), 1.7f)
                }
                // 垃圾桶
                PostAction.Delete -> {
                    shape.moveTo(6f, 7f); shape.lineTo(18f, 7f); shape.lineTo(17f, 21f)
                    shape.lineTo(7f, 21f); shape.close()
                    drawPath(shape, color, style = Stroke(1.7f))
                    drawLine(color, Offset(4f, 7f), Offset(20f, 7f), 1.7f)
                    drawLine(color, Offset(10f, 4f), Offset(14f, 4f), 1.7f)
                    drawLine(color, Offset(10f, 4f), Offset(10f, 7f), 1.7f)
                    drawLine(color, Offset(14f, 4f), Offset(14f, 7f), 1.7f)
                }
                // 丝带书签 (Ribbon)
                PostAction.Bookmark -> {
                    shape.moveTo(6.5f, 4.5f)
                    shape.lineTo(17.5f, 4.5f)
                    shape.lineTo(17.5f, 19.5f)
                    shape.lineTo(12f, 15.5f)
                    shape.lineTo(6.5f, 19.5f)
                    shape.close()
                    if (selected) {
                        drawPath(shape, color)
                    } else {
                        drawPath(shape, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                // 链接链环
                PostAction.CopyLink -> {
                    rotate(-45f, pivot = Offset(12f, 12f)) {
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(4f, 9f),
                            size = androidx.compose.ui.geometry.Size(8f, 6f),
                            cornerRadius = CornerRadius(3f, 3f),
                            style = Stroke(1.7f),
                        )
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(12f, 9f),
                            size = androidx.compose.ui.geometry.Size(8f, 6f),
                            cornerRadius = CornerRadius(3f, 3f),
                            style = Stroke(1.7f),
                        )
                        drawLine(color, Offset(9f, 12f), Offset(15f, 12f), 1.7f)
                    }
                }
                // 举报旗帜
                PostAction.Flag -> {
                    shape.moveTo(6.5f, 4.5f)
                    shape.lineTo(17.5f, 4.5f)
                    shape.lineTo(14.5f, 9f)
                    shape.lineTo(17.5f, 13.5f)
                    shape.lineTo(6.5f, 13.5f)
                    shape.close()
                    if (selected) {
                        drawPath(shape, color)
                    } else {
                        drawPath(shape, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    drawLine(color, Offset(6.5f, 4.5f), Offset(6.5f, 20.5f), 1.7f, cap = StrokeCap.Round)
                }
                // 更多操作 (•••)
                PostAction.More -> {
                    val r = 1.8f
                    drawCircle(color, r, Offset(5.5f, 12f))
                    drawCircle(color, r, Offset(12f, 12f))
                    drawCircle(color, r, Offset(18.5f, 12f))
                }
                // 置顶图钉 (Pin)
                PostAction.Pin -> {
                    drawLine(color, Offset(8f, 5f), Offset(16f, 5f), 1.8f, cap = StrokeCap.Round)
                    shape.moveTo(9.5f, 5f)
                    shape.lineTo(10.5f, 10.5f)
                    shape.lineTo(7f, 13.5f)
                    shape.lineTo(17f, 13.5f)
                    shape.lineTo(13.5f, 10.5f)
                    shape.lineTo(14.5f, 5f)
                    shape.close()
                    if (selected) {
                        drawPath(shape, color)
                    } else {
                        drawPath(shape, color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    drawLine(color, Offset(12f, 13.5f), Offset(12f, 20f), 1.8f, cap = StrokeCap.Round)
                }
                // 搜索放大镜 (Search)
                PostAction.Search -> {
                    drawCircle(color, radius = 5.5f, center = Offset(10.5f, 10.5f), style = Stroke(1.8f))
                    drawLine(color, Offset(14.5f, 14.5f), Offset(19.5f, 19.5f), 2.2f, cap = StrokeCap.Round)
                }
                // 分享 (Share)
                PostAction.Share -> {
                    val r = 2.1f
                    val top = Offset(17f, 6.5f)
                    val bottom = Offset(17f, 17.5f)
                    val left = Offset(6.5f, 12f)
                    drawLine(color, left, top, 1.8f, cap = StrokeCap.Round)
                    drawLine(color, left, bottom, 1.8f, cap = StrokeCap.Round)
                    drawCircle(color, r, left)
                    drawCircle(color, r, top)
                    drawCircle(color, r, bottom)
                }
                // Markdown / 文档 (Markdown)
                PostAction.Markdown -> {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(5.5f, 4f),
                        size = androidx.compose.ui.geometry.Size(13f, 16f),
                        cornerRadius = CornerRadius(2.5f, 2.5f),
                        style = Stroke(1.7f),
                    )
                    drawLine(color, Offset(8.5f, 8.5f), Offset(14.5f, 8.5f), 1.5f, cap = StrokeCap.Round)
                    drawLine(color, Offset(8.5f, 12f), Offset(14.5f, 12f), 1.5f, cap = StrokeCap.Round)
                    drawLine(color, Offset(8.5f, 15.5f), Offset(12f, 15.5f), 1.5f, cap = StrokeCap.Round)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TiebaPostActionButton(
    label: String,
    action: PostAction,
    selected: Boolean = false,
    color: Color = IosTheme.colors.secondaryLabel,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val activeTint = when (action) {
        PostAction.Like -> Color(0xFFFF3B30)
        PostAction.Solution -> Color(0xFF30B85B)
        else -> IosTheme.colors.accent
    }
    val buttonTint = if (selected) activeTint else color
    val buttonBg = if (selected) activeTint.copy(alpha = 0.12f) else Color.Transparent

    Box(
        modifier = Modifier
            .size(if (compact) 30.dp else 34.dp)
            .clip(CircleShape)
            .background(buttonBg)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier.clickable(enabled = enabled, onClick = onClick)
                }
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        PostActionIcon(
            action = action,
            selected = selected,
            tint = buttonTint,
            modifier = Modifier.size(if (compact) 18.dp else 20.dp),
        )
    }
}

data class ImageViewerItem(
    val url: String,
    val previewUrl: String? = null,
    val description: String? = null,
)

fun extractPostImages(blocks: List<CookedBlock>): List<ImageViewerItem> {
    val result = mutableListOf<ImageViewerItem>()
    fun traverse(list: List<CookedBlock>) {
        for (b in list) {
            when (b) {
                is CookedBlock.Picture -> {
                    if (b.svgMarkup == null) {
                        result.add(ImageViewerItem(url = b.originalUrl, previewUrl = b.url, description = b.description))
                    }
                }
                is CookedBlock.Quote -> traverse(b.blocks)
                is CookedBlock.Details -> traverse(b.blocks)
                is CookedBlock.ImageGrid -> traverse(b.pictures)
                is CookedBlock.Table -> b.rows.forEach { row -> row.forEach { traverse(it.blocks) } }
                is CookedBlock.ListBlock -> b.entries.forEach { traverse(it) }
                // CookedBlock.Spoiler 内的图片隔离在自身独立画廊中，避免滑动普通图片时提前暴露未揭开内容。
                else -> {}
            }
        }
    }
    traverse(blocks)
    return result
}

private val SVG_SCRIPT_REGEX = Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE)
private val SVG_EVENT_ATTR_REGEX = Regex("\\s+on[a-z0-9_]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", RegexOption.IGNORE_CASE)
private val SVG_DANGEROUS_URI_REGEX = Regex("(?i)\\b(?:javascript|vbscript|file)\\s*:")
private val SVG_ANIMATION_REGEX = Regex("(?i)(@keyframes|-webkit-keyframes|\\banimation\\s*:|\\banimation-name\\s*:|<animate\\b|<animateTransform\\b|<animateMotion\\b|<animateColor\\b|<set\\b)")

private fun formatSvgDimension(value: Float): String {
    val asInt = value.toInt()
    return if (kotlin.math.abs(value - asInt.toFloat()) < 0.001f) asInt.toString() else value.toString()
}

private fun sanitizeSvgMarkup(raw: String): String {
    val startIdx = raw.indexOf("<svg", ignoreCase = true)
    val endIdx = raw.lastIndexOf("</svg>", ignoreCase = true)
    var svg = if (startIdx >= 0 && endIdx > startIdx) {
        raw.substring(startIdx, endIdx + 6)
    } else {
        raw.trim()
    }
    svg = svg.replace(SVG_SCRIPT_REGEX, "")
    svg = svg.replace(SVG_EVENT_ATTR_REGEX, "")
    svg = svg.replace(SVG_DANGEROUS_URI_REGEX, "about:blank#")
    val tagEnd = svg.indexOf('>')
    if (tagEnd > 0) {
        val openTag = svg.substring(0, tagEnd)
        val extraAttrs = buildString {
            if (!openTag.contains("xmlns=", ignoreCase = true)) {
                append(" xmlns=\"http://www.w3.org/2000/svg\"")
            }
            if (svg.contains("xlink:", ignoreCase = true) && !openTag.contains("xmlns:xlink=", ignoreCase = true)) {
                append(" xmlns:xlink=\"http://www.w3.org/1999/xlink\"")
            }
            if (!openTag.contains("viewBox=", ignoreCase = true)) {
                val intrinsic = extractSvgIntrinsicDp(svg)
                if (intrinsic != null && intrinsic.first > 0f && intrinsic.second > 0f) {
                    append(" viewBox=\"0 0 ${formatSvgDimension(intrinsic.first)} ${formatSvgDimension(intrinsic.second)}\"")
                }
            }
            if (!openTag.contains("preserveAspectRatio=", ignoreCase = true)) {
                append(" preserveAspectRatio=\"xMidYMid meet\"")
            }
        }
        if (extraAttrs.isNotEmpty()) {
            svg = svg.replaceFirst(Regex("(?i)<svg\\b"), "<svg$extraAttrs")
        }
    }
    return svg
}

private fun hasSvgAnimation(svg: String): Boolean = SVG_ANIMATION_REGEX.containsMatchIn(svg)

private fun extractSvgAspectRatio(svg: String): Float? = runCatching {
    val el = Jsoup.parseBodyFragment(svg).selectFirst("svg") ?: return@runCatching null
    fun parseDim(attr: String): Float? {
        val v = el.attr(attr).trim()
        if (v.isEmpty() || v.endsWith("%")) return null
        return Regex("^([0-9]+(?:\\.[0-9]+)?)").find(v)?.groupValues?.get(1)?.toFloatOrNull()?.takeIf { it > 0f }
    }
    val w = parseDim("width")
    val h = parseDim("height")
    if (w != null && h != null) return@runCatching (w / h).takeIf { it.isFinite() && it > 0f }
    val vb = el.attr("viewBox").ifBlank { el.attr("viewbox") }.trim()
    if (vb.isNotEmpty()) {
        val parts = vb.split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
        if (parts.size >= 4 && parts[2] > 0f && parts[3] > 0f) {
            return@runCatching (parts[2] / parts[3]).takeIf { it.isFinite() && it > 0f }
        }
    }
    null
}.getOrNull()

private fun isSvgUrl(url: String): Boolean =
    url.substringBefore('#').substringBefore('?').lowercase().endsWith(".svg")

/** 帧后安全销毁内联 WebView：同步停载并暂停，延迟至下一主线程消息出列再剥离父视图并 destroy，避开当前渲染帧悬空引用。 */
internal fun destroyWebViewSafely(webView: WebView?) {
    if (webView == null) return
    val mainHandler = Handler(Looper.getMainLooper())
    val cleanup = Runnable {
        if (!org.linuxdo.android.net.WebViewSafety.tryClaimRelease(webView)) return@Runnable
        runCatching {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.onPause()
        }
        mainHandler.post {
            runCatching {
                (webView.parent as? android.view.ViewGroup)?.removeView(webView)
                webView.removeAllViews()
                webView.destroy()
            }
        }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else mainHandler.post(cleanup)
}

private fun requiresWebViewForSvg(cleanSvg: String): Boolean {
    if (hasSvgAnimation(cleanSvg)) return true
    return cleanSvg.contains("<style", ignoreCase = true) ||
        cleanSvg.contains("<foreignObject", ignoreCase = true) ||
        Regex("\\bclass\\s*=", RegexOption.IGNORE_CASE).containsMatchIn(cleanSvg)
}

@Composable
private fun InlineSvgView(
    svgMarkup: String,
    modifier: Modifier = Modifier,
) {
    val cleanSvg = remember(svgMarkup) { sanitizeSvgMarkup(svgMarkup) }
    var forceWebView by remember(cleanSvg) { mutableStateOf(requiresWebViewForSvg(cleanSvg)) }
    if (!forceWebView) {
        val context = LocalContext.current
        val svgBytes = remember(cleanSvg) { cleanSvg.toByteArray(StandardCharsets.UTF_8) }
        val model = remember(cleanSvg) {
            ImageRequest.Builder(context)
                .data(svgBytes)
                .decoderFactory(SvgDecoder.Factory())
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier,
            onError = { forceWebView = true },
        )
    } else {
        SoftwareSvgWebView(cleanSvg = cleanSvg, modifier = modifier)
    }
}

@Composable
private fun SoftwareSvgWebView(
    cleanSvg: String,
    modifier: Modifier = Modifier,
) {
    var rendererGone by remember(cleanSvg) { mutableStateOf(false) }
    if (rendererGone) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("SVG 渲染进程已隔离", style = IosTheme.type.caption, color = IosTheme.colors.tertiaryLabel)
        }
        return
    }
    RegisterGlassHardwareSurface()
    val encodedHtml = remember(cleanSvg) {
        val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<style>" +
            "html,body{margin:0;padding:0;width:100%;background:transparent;overflow:hidden;}" +
            "svg{width:100%!important;height:auto!important;max-width:100%;display:block;}" +
            "</style></head><body>$cleanSvg</body></html>"
        android.util.Base64.encodeToString(
            html.toByteArray(StandardCharsets.UTF_8),
            android.util.Base64.NO_WRAP,
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pageActive = LocalPostPageActive.current
    var webViewRef by remember(cleanSvg) { mutableStateOf<WebView?>(null) }

    DisposableEffect(webViewRef, lifecycle) {
        val wv = webViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> wv?.onPause()
                Lifecycle.Event.ON_RESUME -> if (pageActive) wv?.onResume()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(webViewRef, pageActive) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (pageActive) wv.onResume() else wv.onPause()
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            org.linuxdo.android.net.WebViewSafety.createWithContextFallback(ctx, "TopicSvg") { safeCtx ->
                object : WebView(safeCtx) {
                    override fun onTouchEvent(event: android.view.MotionEvent?): Boolean = false
                }.apply {
                    setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    isClickable = false
                    isFocusable = false
                    settings.apply {
                        javaScriptEnabled = false
                        blockNetworkLoads = true
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportZoom(false)
                        defaultTextEncodingName = "UTF-8"
                    }
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?,
                        ): Boolean {
                            (ctx.applicationContext as? App)?.container?.diagnostics
                                ?.log("帖内SVG WebView渲染进程退出(didCrash=${detail?.didCrash()})，已隔离降级")
                            if (webViewRef === view) webViewRef = null
                            rendererGone = true
                            destroyWebViewSafely(view)
                            return true
                        }
                    }
                    if (pageActive) onResume() else onPause()
                    tag = encodedHtml
                    webViewRef = this
                    loadData(encodedHtml, "text/html; charset=utf-8", "base64")
                }
            } ?: android.view.View(ctx).also { rendererGone = true }
        },
        update = { rawView ->
            val webView = rawView as? WebView ?: return@AndroidView
            if (webView.tag != encodedHtml) {
                webView.tag = encodedHtml
                webView.loadData(encodedHtml, "text/html; charset=utf-8", "base64")
            }
        },
        onRelease = { rawView ->
            val webView = rawView as? WebView ?: return@AndroidView
            if (webViewRef === webView) webViewRef = null
            destroyWebViewSafely(webView)
        },
    )
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun CookedContent(
    blocks: List<CookedBlock>,
    onPicture: (List<ImageViewerItem>, Int) -> Unit,
    postImages: List<ImageViewerItem> = remember(blocks) { extractPostImages(blocks) },
    compact: Boolean = false,
    subReply: Boolean = false,
    pollPost: Post? = null,
) {
    val openLinkedImage = rememberLinkedImageOpener()
    CompositionLocalProvider(
        LocalSelectionPost provides pollPost,
        LocalOpenPicture provides onPicture,
    ) {
    Column(verticalArrangement = Arrangement.spacedBy(if (compact || subReply) 6.dp else 10.dp)) {
        blocks.forEach { block ->
            when (block) {
                is CookedBlock.Paragraph -> RichParagraph(block.runs, compact = compact, subReply = subReply)
                is CookedBlock.Heading -> CookedHeading(block)
                is CookedBlock.Video -> InlineMediaCard(block.url, block.title, block.posterUrl, block.mimeType, video = true, width = block.width, height = block.height)
                is CookedBlock.Audio -> InlineMediaCard(block.url, block.title, mimeType = block.mimeType, video = false)
                is CookedBlock.Details -> DetailsCard(block, onPicture, postImages, compact, subReply, pollPost)
                is CookedBlock.Spoiler -> SpoilerBlock(block, onPicture, compact, subReply, pollPost)
                is CookedBlock.Table -> CookedTable(block, onPicture, postImages, pollPost)
                is CookedBlock.ImageGrid -> PictureGrid(block, onPicture, postImages)
                is CookedBlock.Onebox -> OneboxCard(block)
                is CookedBlock.Poll -> PollCard(block, pollPost?.id)
                is CookedBlock.Code -> if (block.isMermaid) {
                    MermaidDiagramCard(source = block.text, subReply = subReply)
                } else {
                    if (block.copyText != null) {
                        val clipboard = LocalClipboardManager.current
                        TextButton(onClick = { clipboard.setText(AnnotatedString(block.copyText)) }) {
                            Text("复制完整代码", style = IosTheme.type.caption, color = IosTheme.colors.accent)
                        }
                    }
                    val codeResetKey = LocalSelectionResetKey.current
                    key(codeResetKey) {
                        DecryptableSelection {
                            Text(block.text, fontFamily = FontFamily.Monospace, style = IosTheme.type.footnote,
                                modifier = Modifier.fillMaxWidth().background(
                                    if (subReply) IosTheme.colors.card else IosTheme.colors.fieldBackground,
                                ).horizontalScroll(rememberScrollState()).padding(10.dp))
                        }
                    }
                }
                is CookedBlock.Quote -> Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (subReply) IosTheme.colors.card else IosTheme.colors.fieldBackground,
                        ),
                ) {
                    Box(Modifier.width(3.dp).height(28.dp).background(IosTheme.colors.accent.copy(alpha = 0.6f)))
                    Box(Modifier.weight(1f).padding(10.dp)) {
                        CookedContent(block.blocks, onPicture, postImages = postImages, compact = compact, subReply = subReply, pollPost = pollPost)
                    }
                }
                is CookedBlock.Picture -> {
                    val maxPortraitHeight = if (subReply) 220.dp else 320.dp
                    var currentUrl by remember(block.url) { mutableStateOf(block.url) }
                    var isError by remember(block.url) { mutableStateOf(false) }
                    var isLoading by remember(block.url) { mutableStateOf(block.svgMarkup == null) }
                    var retryCount by remember(block.url) { mutableIntStateOf(0) }
                    var autoRetryCount by remember(block.url) { mutableIntStateOf(0) }
                    var pendingAutoRetry by remember(block.url) { mutableStateOf(false) }
                    var loadedAspectRatio by remember(block.url) {
                        mutableStateOf(block.svgMarkup?.let { extractSvgAspectRatio(it) })
                    }
                    var inlineSvgContent by remember(block.url) { mutableStateOf(block.svgMarkup) }

                    val effectiveRatio = if (block.width > 0 && block.height > 0) {
                        block.width.toFloat() / block.height.toFloat()
                    } else {
                        loadedAspectRatio
                    }
                    val ratioModifier = if (effectiveRatio != null && effectiveRatio > 0f) {
                        if (effectiveRatio >= 0.85f) {
                            // 横图或近似方图：撑满宽度，高度由比例唯一确定，不加 heightIn 以避免与 fillMaxWidth 产生无解约束导致溢出重叠
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(effectiveRatio.coerceAtMost(6f))
                                .clip(RoundedCornerShape(14.dp))
                                .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                        } else {
                            // 竖屏长截图（如手机截图）：固定高度上限并按比例自适应宽度（左对齐，与网页端一致），既锁死高度防滚动抖动，又绝不越界遮挡文字
                            Modifier
                                .height(maxPortraitHeight)
                                .aspectRatio(effectiveRatio.coerceAtLeast(0.25f), matchHeightConstraintsFirst = true)
                                .clip(RoundedCornerShape(14.dp))
                                .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                        }
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 80.dp, max = maxPortraitHeight)
                            .clip(RoundedCornerShape(14.dp))
                            .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                    }

                    if (pendingAutoRetry) {
                        LaunchedEffect(autoRetryCount) {
                            awaitImageRetrySlot(autoRetryCount)
                            pendingAutoRetry = false
                            autoRetryCount++
                            retryCount++
                        }
                    }

                    val context = LocalContext.current
                    if (block.svgMarkup == null && isSvgUrl(currentUrl)) {
                        LaunchedEffect(currentUrl, retryCount) {
                            val fetched = withContext(Dispatchers.IO) {
                                runCatching {
                                    val container = (context.applicationContext as App).container
                                    val host = runCatching { Uri.parse(currentUrl).host?.lowercase() }.getOrNull().orEmpty()
                                    val isSite = host == Config.HOST || host.endsWith(".${Config.HOST}") ||
                                        host == "ldstatic.com" || host.endsWith(".ldstatic.com")
                                    val factory = if (isSite) container.imageCallFactory else externalMediaCallFactory
                                    val req = Request.Builder()
                                        .url(currentUrl)
                                        .header("User-Agent", container.userAgent)
                                        .header("Accept", "image/svg+xml,application/xml,text/xml,*/*;q=0.8")
                                        .build()
                                    factory.newCall(req).execute().use { resp ->
                                        if (!resp.isSuccessful) return@use null
                                        val body = resp.body?.string().orEmpty()
                                        if (body.contains("<svg", ignoreCase = true)) body else null
                                    }
                                }.getOrNull()
                            }
                            if (fetched != null) {
                                extractSvgAspectRatio(fetched)?.let { ratio ->
                                    if (loadedAspectRatio == null) loadedAspectRatio = ratio
                                }
                                if (hasSvgAnimation(fetched) || isError) {
                                    inlineSvgContent = fetched
                                    isLoading = false
                                    isError = false
                                }
                            }
                        }
                    }

                    val imageRequest = remember(currentUrl, retryCount) {
                        ImageRequest.Builder(context)
                            .data(currentUrl)
                            .crossfade(true)
                            .setParameter("retry", retryCount, memoryCacheKey = null)
                            .build()
                    }

                    val clickedIndex = remember(postImages, block.originalUrl) {
                        val idx = postImages.indexOfFirst { it.url == block.originalUrl }
                        if (idx >= 0) idx else 0
                    }
                    val imageList = if (postImages.isNotEmpty()) postImages else listOf(
                        ImageViewerItem(url = block.originalUrl, previewUrl = currentUrl, description = block.description)
                    )

                    val activeSvgMarkup = inlineSvgContent
                    val imageActions = if (block.linkUrl != null) {
                        Modifier.combinedClickable(
                            onClick = { openLinkedImage(block) },
                            onLongClick = if (block.svgMarkup == null) ({ onPicture(imageList, clickedIndex) }) else null,
                        )
                    } else if (block.svgMarkup == null) {
                        Modifier.clickable { onPicture(imageList, clickedIndex) }
                    } else Modifier
                    Box(
                        modifier = ratioModifier.background(IosTheme.colors.fieldBackground),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (activeSvgMarkup != null) {
                            val clickMod = Modifier.fillMaxSize().then(imageActions)
                            Box(modifier = clickMod, contentAlignment = Alignment.Center) {
                                InlineSvgView(
                                    svgMarkup = activeSvgMarkup,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        } else {
                            if (isLoading && !isError) {
                                IosActivityIndicator(diameter = 20.dp)
                            }
                            AsyncImage(
                                model = imageRequest,
                                contentDescription = block.description,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(imageActions),
                                onLoading = {
                                    isLoading = true
                                    isError = false
                                },
                                onSuccess = { successState ->
                                    isLoading = false
                                    isError = false
                                    val drawable = successState.result.drawable
                                    val dw = drawable.intrinsicWidth
                                    val dh = drawable.intrinsicHeight
                                    if (dw > 0 && dh > 0 && loadedAspectRatio == null) {
                                        loadedAspectRatio = dw.toFloat() / dh.toFloat()
                                    }
                                },
                                onError = { errorState ->
                                    val err = errorState.result.throwable
                                    android.util.Log.w("CookedContent", "Failed to load image: $currentUrl, reason: ${err.message}")
                                    if (isTransientImageError(err) && autoRetryCount < IMAGE_AUTO_RETRY_LIMIT) {
                                        // 门禁冷却 / 429 / 网络抖动：换原图只会再撞一次，原地等冷却结束后重试同一地址
                                        pendingAutoRetry = true
                                    } else if (currentUrl == block.url && block.url != block.originalUrl) {
                                        // 缩略图拉取失败（如 Discourse 未生成或 404/超时），自动透明降级尝试原图！
                                        currentUrl = block.originalUrl
                                        isLoading = true
                                    } else if (inlineSvgContent == null) {
                                        isLoading = false
                                        isError = true
                                    }
                                },
                            )
                            if (isError) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(8.dp),
                                ) {
                                    Text("图片未显示", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = "重新加载",
                                        style = IosTheme.type.caption,
                                        color = Color(0xFF007AFF),
                                        modifier = Modifier.clickable {
                                            isError = false
                                            isLoading = true
                                            currentUrl = block.url
                                            retryCount++
                                        },
                                    )
                                    Text(
                                        text = "查看大图",
                                        style = IosTheme.type.caption,
                                        color = Color(0xFF007AFF),
                                        modifier = Modifier.clickable {
                                            onPicture(imageList, clickedIndex)
                                        },
                                    )
                                }
                            }
                            }
                        }
                        if (block.linkUrl != null) {
                            LinkedImageBadge(Modifier.align(Alignment.BottomEnd)) { openLinkedImage(block) }
                        }
                    }
                }
                is CookedBlock.ListBlock -> block.entries.forEachIndexed { index, entry ->
                    Row {
                        Text(
                            text = if (block.continuation && index == 0) "" else block.start?.let { "${it + index}. " } ?: "• ",
                            style = if (subReply) IosTheme.type.subheadline.copy(fontSize = 14.sp, lineHeight = 19.5.sp)
                                    else IosTheme.type.body.copy(fontSize = 15.5.sp, lineHeight = 22.sp),
                            modifier = Modifier.widthIn(min = 22.dp),
                        )
                        Box(Modifier.weight(1f)) {
                            CookedContent(entry, onPicture, postImages = postImages, compact = compact, subReply = subReply, pollPost = pollPost)
                        }
                    }
                }
                CookedBlock.Divider -> IosFullDivider()
            }
        }
    }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun CookedHeading(heading: CookedBlock.Heading) {
    val requester = remember(heading.anchor) { BringIntoViewRequester() }
    val target = LocalTocTarget.current
    LaunchedEffect(target, heading.anchor) {
        if (target == heading.anchor) requester.bringIntoView()
    }
    Text(
        text = heading.title,
        style = when (heading.level) {
            1 -> IosTheme.type.title3
            2 -> IosTheme.type.title3
            else -> IosTheme.type.headline
        },
        color = IosTheme.colors.label,
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester).padding(vertical = 4.dp),
    )
}

@Composable
private fun DetailsCard(
    block: CookedBlock.Details,
    onPicture: (List<ImageViewerItem>, Int) -> Unit,
    postImages: List<ImageViewerItem>,
    compact: Boolean,
    subReply: Boolean,
    post: Post?,
) {
    var expanded by rememberSaveable(block.id) { mutableStateOf(block.initiallyOpen) }
    val target = LocalTocTarget.current
    LaunchedEffect(target, block.id) {
        if (target != null && containsHeading(block.blocks, target)) {
            expanded = true
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .border(0.5.dp, IosTheme.colors.separator, RoundedCornerShape(8.dp)).animateContentSize(),
    ) {
        Row(
            Modifier.fillMaxWidth().background(IosTheme.colors.fieldBackground)
                .clickable { expanded = !expanded }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(if (expanded) "▾" else "▸", color = IosTheme.colors.secondaryLabel)
            Box(Modifier.weight(1f)) { RichParagraph(block.summary, compact = true) }
        }
        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CookedContent(block.blocks, onPicture, postImages, compact, subReply, post)
            }
        }
    }
}

@Composable
private fun SpoilerBlock(
    block: CookedBlock.Spoiler,
    onPicture: (List<ImageViewerItem>, Int) -> Unit,
    compact: Boolean,
    subReply: Boolean,
    post: Post?,
) {
    val sharedSpoilers = LocalRevealedSpoilers.current
    var localRevealed by rememberSaveable(block.id) { mutableStateOf(false) }
    val revealed = sharedSpoilers?.get(block.id) ?: localRevealed
    val reveal: () -> Unit = {
        if (sharedSpoilers != null) {
            sharedSpoilers[block.id] = true
        } else {
            localRevealed = true
        }
    }
    val tocTarget = LocalTocTarget.current
    LaunchedEffect(tocTarget, block.id) {
        if (tocTarget != null && containsHeading(block.blocks, tocTarget)) {
            reveal()
        }
    }

    val spoilerImages = remember(block.blocks) { extractPostImages(block.blocks) }
    val isMediaOnly = remember(block.blocks) {
        block.blocks.isNotEmpty() && block.blocks.all {
            it is CookedBlock.Picture || it is CookedBlock.ImageGrid || it is CookedBlock.Video
        }
    }
    val shape = RoundedCornerShape(if (isMediaOnly) 14.dp else 10.dp)
    val supportsNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val blurRadius by animateDpAsState(
        targetValue = if (revealed || !supportsNativeBlur) 0.dp else if (isMediaOnly) 22.dp else 10.dp,
        animationSpec = tween(durationMillis = 220),
        label = "spoilerBlur",
    )
    val fallbackAlpha by animateFloatAsState(
        targetValue = if (revealed || supportsNativeBlur) 1f else 0.06f,
        animationSpec = tween(durationMillis = 220),
        label = "spoilerFallbackAlpha",
    )
    val isDark = IosTheme.colors.isDark
    val containerBase = if (isMediaOnly) {
        Modifier
    } else {
        Modifier
            .fillMaxWidth()
            .background(
                if (subReply) IosTheme.colors.card else IosTheme.colors.fieldBackground.copy(alpha = if (revealed) 0.45f else 0.85f),
            )
            .border(
                0.5.dp,
                IosTheme.colors.separator.copy(alpha = if (revealed) 0.25f else 0.5f),
                shape,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    }
    val blurModifier = when {
        supportsNativeBlur && blurRadius > 0.dp ->
            Modifier.blur(radius = blurRadius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
        !supportsNativeBlur && fallbackAlpha < 0.999f ->
            Modifier.graphicsLayer { alpha = fallbackAlpha }
        else -> Modifier
    }

    Box(
        modifier = Modifier.clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = containerBase.then(blurModifier)) {
            CookedContent(
                blocks = block.blocks,
                onPicture = onPicture,
                postImages = spoilerImages,
                compact = compact,
                subReply = subReply,
                pollPost = post,
            )
        }
        if (!revealed) {
            val scrimColor = if (supportsNativeBlur) {
                if (isDark) Color.Black.copy(alpha = if (isMediaOnly) 0.22f else 0.26f)
                else Color.White.copy(alpha = if (isMediaOnly) 0.16f else 0.24f)
            } else {
                IosTheme.colors.fieldBackground.copy(alpha = 0.96f)
            }
            val pillBg = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.42f)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(scrimColor)
                    .then(
                        if (!supportsNativeBlur) Modifier.border(0.5.dp, IosTheme.colors.separator, shape) else Modifier,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = reveal,
                    )
                    .semantics { contentDescription = "已隐藏内容，点击显示" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (supportsNativeBlur) "点击显示" else "点击显示隐藏内容",
                        style = IosTheme.type.caption,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberLinkedImageOpener(): (CookedBlock.Picture) -> Unit {
    val context = LocalContext.current
    val openTopic = LocalOpenTopic.current
    val openCategory = LocalOpenCategory.current
    val openUrl = LocalOpenExternalUrl.current
    return remember(context, openTopic, openCategory, openUrl) {
        { picture ->
            picture.linkUrl?.let { link ->
                val topic = parseInternalTopicUrl(link)
                val category = parseInternalCategoryUrl(link)
                if (topic != null && openTopic != null) {
                    openTopic(topic.topicId, "话题 #${topic.topicId}", topic.postNumber)
                } else if (category != null && openCategory != null) {
                    openCategory(category.categoryId, category.slug, picture.description.takeIf { it.isNotBlank() && it != "帖子图片" })
                } else if (shouldOpenInAppBrowser(link)) {
                    openUrl(normalizeInAppTargetUrl(link) ?: link)
                } else {
                    openExternal(context, link)
                }
            }
        }
    }
}

@Composable
private fun LinkedImageBadge(modifier: Modifier, onClick: () -> Unit) {
    Text("↗", color = IosTheme.colors.accent, fontSize = 16.sp,
        modifier = modifier.padding(6.dp).clip(RoundedCornerShape(6.dp))
            .background(IosTheme.colors.card.copy(alpha = 0.92f)).clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp).semantics { contentDescription = "打开图片链接" })
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun PictureGrid(block: CookedBlock.ImageGrid, onPicture: (List<ImageViewerItem>, Int) -> Unit, postImages: List<ImageViewerItem>) {
    val gallery = postImages.ifEmpty { extractPostImages(block.pictures) }
    val openLinkedImage = rememberLinkedImageOpener()
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        block.pictures.chunked(block.columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { picture ->
                    var imageUrl by remember(picture.url) { mutableStateOf(picture.url) }
                    val preview = { onPicture(gallery, gallery.indexOfFirst { it.url == picture.originalUrl }.coerceAtLeast(0)) }
                    val actions = if (picture.linkUrl != null) {
                        Modifier.combinedClickable(onClick = { openLinkedImage(picture) }, onLongClick = preview)
                    } else Modifier.clickable(onClick = preview)
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                        .background(IosTheme.colors.fieldBackground).then(actions)) {
                        SubcomposeAsyncImage(
                            model = imageUrl,
                            contentDescription = picture.description,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { IosActivityIndicator(diameter = 18.dp) } },
                            error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("查看图片", style = IosTheme.type.caption) } },
                            onError = { if (imageUrl != picture.originalUrl) imageUrl = picture.originalUrl },
                        )
                        if (picture.linkUrl != null) LinkedImageBadge(Modifier.align(Alignment.BottomEnd)) { openLinkedImage(picture) }
                    }
                }
                repeat(block.columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CookedTable(
    table: CookedBlock.Table,
    onPicture: (List<ImageViewerItem>, Int) -> Unit,
    images: List<ImageViewerItem>,
    post: Post?,
) {
    val cells = remember(table) { table.rows.flatMapIndexed { rowIndex, row -> row.map { rowIndex to it } } }
    val rectangles = remember(table) { arrayOfNulls<Rect>(cells.size) }
    val colors = IosTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (table.caption.isNotEmpty()) RichParagraph(table.caption, compact = true)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columnWidth = when (table.columns) {
                1 -> maxWidth
                2, 3 -> (maxWidth / table.columns).coerceAtLeast(100.dp)
                else -> (maxWidth / 3).coerceIn(110.dp, 200.dp)
            }
            Box(Modifier.horizontalScroll(rememberScrollState())) {
                Layout(
                    content = {
                        cells.forEach { (_, cell) ->
                            Box(Modifier.padding(10.dp)) {
                                val content = if (cell.header) cell.blocks.map {
                                    if (it is CookedBlock.Paragraph) it.copy(runs = it.runs.map { run -> run.copy(bold = true) }) else it
                                } else cell.blocks
                                CookedContent(content, onPicture, images, pollPost = post)
                            }
                        }
                    },
                    modifier = Modifier.drawBehind {
                        rectangles.forEachIndexed { index, rect ->
                            if (rect != null) {
                                drawRect(if (cells[index].second.header) colors.fieldBackground else colors.card, rect.topLeft, rect.size)
                                drawRect(colors.separator, rect.topLeft, rect.size, style = Stroke(0.5.dp.toPx()))
                            }
                        }
                    },
                ) { measurables, _ ->
                    val cellWidth = columnWidth.roundToPx()
                    val placeables = measurables.mapIndexed { index, measurable ->
                        measurable.measure(Constraints.fixedWidth(cellWidth * cells[index].second.columnSpan))
                    }
                    val rowHeights = IntArray(table.rows.size) { 36.dp.roundToPx() }
                    cells.forEachIndexed { index, (row, cell) ->
                        if (cell.rowSpan == 1) rowHeights[row] = maxOf(rowHeights[row], placeables[index].height)
                    }
                    cells.forEachIndexed { index, (row, cell) ->
                        val end = (row + cell.rowSpan).coerceAtMost(rowHeights.size)
                        val height = (row until end).sumOf { rowHeights[it] }
                        if (height < placeables[index].height) rowHeights[end - 1] += placeables[index].height - height
                    }
                    val offsets = IntArray(rowHeights.size + 1)
                    rowHeights.indices.forEach { offsets[it + 1] = offsets[it] + rowHeights[it] }
                    cells.forEachIndexed { index, (row, cell) ->
                        rectangles[index] = Rect(
                            (cell.column * cellWidth).toFloat(), offsets[row].toFloat(),
                            ((cell.column + cell.columnSpan) * cellWidth).toFloat(),
                            offsets[(row + cell.rowSpan).coerceAtMost(rowHeights.size)].toFloat(),
                        )
                    }
                    layout(table.columns * cellWidth, offsets.last()) {
                        placeables.forEachIndexed { index, placeable ->
                            val (row, cell) = cells[index]
                            placeable.placeRelative(cell.column * cellWidth, offsets[row])
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class InlineMediaSession(val player: ExoPlayer, val generation: Long, private val onClose: (Long) -> Unit) {
    var closed by mutableStateOf(false)
        private set
    fun close() {
        if (closed) return
        onClose(if (player.playbackState == Player.STATE_ENDED) 0L else player.currentPosition.coerceAtLeast(0))
        closed = true
        player.release()
        if (current === this) current = null
    }
    companion object {
        private var current: InlineMediaSession? = null
        fun stop() { current?.close() }
        fun activate(session: InlineMediaSession) {
            current?.close()
            current = session
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun stopActiveInlineMedia() {
    if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
        InlineMediaSession.stop()
    } else {
        android.os.Handler(android.os.Looper.getMainLooper()).post { InlineMediaSession.stop() }
    }
}

private val externalMediaCallFactory: okhttp3.Call.Factory by lazy {
    okhttp3.OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

private val externalNoRedirectCallFactory: okhttp3.Call.Factory by lazy {
    (externalMediaCallFactory as okhttp3.OkHttpClient).newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .build()
}

private fun mediaTime(position: Long): String {
    val seconds = position.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(java.util.Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
        else "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun InlineMediaCard(
    url: String,
    title: String,
    poster: String? = null,
    mimeType: String? = null,
    video: Boolean,
    width: Int = 0,
    height: Int = 0,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pageActive = LocalPostPageActive.current
    val openUrl = LocalOpenExternalUrl.current
    var position by rememberSaveable(url) { mutableLongStateOf(0L) }
    var speed by rememberSaveable(url) { mutableFloatStateOf(1f) }
    var muted by rememberSaveable(url) { mutableStateOf(false) }
    var session by remember(url) { mutableStateOf<InlineMediaSession?>(null) }
    val player = session?.takeUnless { it.closed }?.player
    var fullscreen by remember(url) { mutableStateOf(false) }
    var visible by remember(url) { mutableStateOf(true) }
    var playRequested by remember(url) { mutableStateOf(false) }
    var loading by remember(url) { mutableStateOf(false) }
    var duration by remember(url) { mutableLongStateOf(0L) }
    var seeking by remember(url) { mutableStateOf<Float?>(null) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var useDirectFallback by remember(url) { mutableStateOf(false) }
    var videoAspectRatio by remember(url, width, height) {
        mutableFloatStateOf(
            if (width > 0 && height > 0) {
                (width.toFloat() / height.toFloat()).coerceIn(9f / 16f, 21f / 9f)
            } else {
                16f / 9f
            }
        )
    }
    fun start(forceDirect: Boolean = useDirectFallback) {
        if (!pageActive) return
        if (!forceDirect && player != null && player.playerError == null) {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0)
                player.play()
            } else {
                player.playWhenReady = !player.playWhenReady
            }
            return
        }
        session?.close()
        error = null
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull().orEmpty()
        val isSiteHost = host == Config.HOST || host.endsWith(".${Config.HOST}") ||
            host == "ldstatic.com" || host.endsWith(".ldstatic.com")
        val callFactory = if (isSiteHost && !forceDirect) container.imageCallFactory else externalMediaCallFactory
        val upstreamDataSource = OkHttpDataSource.Factory(callFactory)
            .setUserAgent(container.sessionStore.userAgentOrNull() ?: container.userAgent)
        val mediaDataSourceFactory: androidx.media3.datasource.DataSource.Factory = container.mediaCacheOrNull()?.let { cache ->
            androidx.media3.datasource.cache.CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamDataSource)
                .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } ?: upstreamDataSource
        val next = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(mediaDataSourceFactory)).build().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(if (video) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                setHandleAudioBecomingNoisy(true)
                volume = if (muted) 0f else 1f
                setPlaybackSpeed(speed)
                addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            val pixelRatio = if (videoSize.pixelWidthHeightRatio > 0f) videoSize.pixelWidthHeightRatio else 1f
                            val ratio = (videoSize.width * pixelRatio) / videoSize.height.toFloat()
                            if (ratio.isFinite() && ratio > 0f) {
                                videoAspectRatio = ratio.coerceIn(9f / 16f, 21f / 9f)
                            }
                        }
                    }

                    override fun onPlayerError(err: androidx.media3.common.PlaybackException) {
                        if (isSiteHost && !forceDirect && !useDirectFallback) {
                            useDirectFallback = true
                            start(forceDirect = true)
                        }
                    }
                })
                setMediaItem(MediaItem.Builder().setUri(url).apply { mimeType?.let { setMimeType(it) } }.build())
                seekTo(position)
            }
        val nextSession = InlineMediaSession(next, container.sessionStore.sessionGeneration) { saved ->
            position = saved
            fullscreen = false
            playRequested = false
        }
        InlineMediaSession.activate(nextSession)
        session = nextSession
        next.prepare()
        next.play()
    }
    DisposableEffect(session, lifecycle) {
        val current = session
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) current?.close()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            current?.close()
        }
    }
    LaunchedEffect(pageActive, visible, fullscreen) {
        if (!pageActive || (video && !visible && !fullscreen)) session?.close()
    }
    LaunchedEffect(player) {
        if (player == null) return@LaunchedEffect
        val currentSession = session ?: return@LaunchedEffect
        if (currentSession.player !== player) return@LaunchedEffect
        val generation = currentSession.generation
        while (!currentSession.closed) {
            if (generation != container.sessionStore.sessionGeneration) {
                currentSession.close()
                break
            }
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.takeIf { it > 0 } ?: 0
            playRequested = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playerError == null
            loading = player.playbackState == Player.STATE_BUFFERING
            error = player.playerError?.let { "暂时无法播放，请重试" }
            delay(250)
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(IosTheme.colors.fieldBackground)
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                visible = bounds.height > 0 && bounds.width > 0 && bounds.bottom > 0 && bounds.top < view.height
            },
    ) {
        if (video) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(videoAspectRatio).background(Color.Black)
                    .clickable(enabled = player == null) { start() },
                contentAlignment = Alignment.Center,
            ) {
                if (player != null && !fullscreen) {
                    NativePlayerView(player, Modifier.fillMaxSize(), playRequested)
                } else {
                    poster?.let { AsyncImage(it, title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    TextButton(onClick = { start() }) { Text("▶  $title", color = Color.White) }
                }
                if (loading && playRequested && !fullscreen) IosActivityIndicator(diameter = 24.dp, color = Color.White)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { start() }) { Text(if (error != null) "重试" else if (playRequested) "暂停" else "播放") }
            if (!video) Text(title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = IosTheme.type.footnote)
            else Spacer(Modifier.weight(1f))
            TextButton(onClick = { muted = !muted; player?.volume = if (muted) 0f else 1f }) { Text(if (muted) "取消静音" else "静音", style = IosTheme.type.caption) }
            TextButton(onClick = {
                speed = when (speed) { 1f -> 1.25f; 1.25f -> 1.5f; 1.5f -> 2f; else -> 1f }
                player?.setPlaybackSpeed(speed)
            }) { Text("${speed}×", style = IosTheme.type.caption) }
            if (video && player != null) TextButton(onClick = { fullscreen = true }) { Text("全屏", style = IosTheme.type.caption) }
        }
        if (!video || player != null) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(mediaTime(position), style = IosTheme.type.caption)
                Slider(
                    value = seeking ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    onValueChange = { seeking = it },
                    onValueChangeFinished = { seeking?.let { player?.seekTo((it * duration).toLong()) }; seeking = null },
                    enabled = player != null && duration > 0 && player.isCurrentMediaItemSeekable,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(if (loading && playRequested) "加载中" else mediaTime(duration), style = IosTheme.type.caption)
            }
        }
        error?.let {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(it, modifier = Modifier.weight(1f), style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                TextButton(onClick = { openUrl(url) }) { Text("打开链接", style = IosTheme.type.caption) }
            }
        }
    }
    if (fullscreen && player != null) {
        FullscreenDialog(onDismissRequest = { fullscreen = false }, darkSystemBars = true) {
            Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
                NativePlayerView(player, Modifier.fillMaxSize(), playRequested)
                TextButton(onClick = { fullscreen = false }, modifier = Modifier.align(Alignment.TopEnd)) {
                    Text("退出全屏", color = Color.White)
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun NativePlayerView(player: ExoPlayer, modifier: Modifier, keepScreenOn: Boolean) {
    // PlayerView 默认用 SurfaceView 出画面，模糊采样不到，存在期间磨玻璃退回实色。
    RegisterGlassHardwareSurface()
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = true
                setShowNextButton(false)
                setShowPreviousButton(false)
                this.player = player
            }
        },
        update = { it.player = player; it.keepScreenOn = keepScreenOn },
        onRelease = { it.player = null; it.keepScreenOn = false },
        modifier = modifier,
    )
}

private fun isAutoPreviewDemoOnebox(onebox: CookedBlock.Onebox): Boolean {
    if (parseInternalTopicUrl(onebox.url) != null) return false
    val uri = runCatching { Uri.parse(onebox.url) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") return false
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty()
    val text = "${onebox.title} ${onebox.description.orEmpty()}".lowercase()
    val hasVisualDemoKeyword = text.contains("svg") || text.contains("动画") ||
        text.contains("canvas") || text.contains("webgl") || text.contains("demo")
    val isHtmlPath = path.endsWith(".html") || path.endsWith(".htm")
    val isDemoHost = host.contains("pelicanarena") || host.endsWith(".dpdns.org") ||
        host.endsWith(".github.io") || host.endsWith(".pages.dev") ||
        host.endsWith(".vercel.app") || host.endsWith(".netlify.app") ||
        host.contains("codepen.io") || host.contains("jsfiddle.net")
    return (isHtmlPath && (hasVisualDemoKeyword || isDemoHost)) ||
        host.contains("pelicanarena") ||
        text.contains("svg 动画") || text.contains("svg动画")
}

@Composable
private fun SandboxedWebPreview(
    url: String,
    active: Boolean,
    allowTouchIntercept: Boolean,
    modifier: Modifier = Modifier,
) {
    if (shouldOpenInAppBrowser(url)) {
        SandboxedGeckoPreview(
            url = url,
            active = active,
            allowTouchIntercept = allowTouchIntercept,
            modifier = modifier,
        )
        return
    }
    var loading by remember(url) { mutableStateOf(true) }
    var rendererGone by remember(url) { mutableStateOf(false) }
    var reloadNonce by remember(url) { mutableIntStateOf(0) }
    if (rendererGone) {
        Box(
            modifier = modifier.background(IosTheme.colors.card),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("网页预览渲染进程已隔离", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                Text(
                    "重新加载",
                    style = IosTheme.type.footnote,
                    fontWeight = FontWeight.Medium,
                    color = IosTheme.colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            rendererGone = false
                            loading = true
                            reloadNonce++
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        return
    }
    RegisterGlassHardwareSurface()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var webViewRef by remember(url, reloadNonce) { mutableStateOf<WebView?>(null) }

    DisposableEffect(webViewRef, lifecycle) {
        val wv = webViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> wv?.onPause()
                Lifecycle.Event.ON_RESUME -> if (active) wv?.onResume()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(webViewRef, active) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (active) {
            wv.onResume()
        } else {
            wv.onPause()
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        key(url, reloadNonce) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    org.linuxdo.android.net.WebViewSafety.createWithContextFallback(ctx, "TopicEmbed") { safeCtx ->
                        object : WebView(safeCtx) {
                            override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
                                super.requestDisallowInterceptTouchEvent(if (allowTouchIntercept) disallowIntercept else false)
                            }
                        }.apply {
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        isVerticalScrollBarEnabled = allowTouchIntercept
                        isHorizontalScrollBarEnabled = allowTouchIntercept
                        runCatching {
                            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        }
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mediaPlaybackRequiresUserGesture = false
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            setSupportZoom(allowTouchIntercept)
                            builtInZoomControls = allowTouchIntercept
                            displayZoomControls = false
                            defaultTextEncodingName = "UTF-8"
                        }
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: android.webkit.WebResourceRequest?,
                            ): Boolean {
                                val reqScheme = request?.url?.scheme?.lowercase()
                                return reqScheme != "http" && reqScheme != "https"
                            }

                            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                loading = false
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?,
                            ): Boolean {
                                val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
                                (ctx.applicationContext as? App)?.container?.diagnostics
                                    ?.log("帖内网页预览渲染进程退出(didCrash=${detail?.didCrash()}, host=$host)，已隔离保护")
                                if (webViewRef === view) webViewRef = null
                                loading = false
                                rendererGone = true
                                destroyWebViewSafely(view)
                                return true
                            }
                        }
                        webViewRef = this
                        loadUrl(url)
                    }
                } ?: android.view.View(ctx).also {
                    loading = false
                    rendererGone = true
                }
                },
                update = { rawWv ->
                    val wv = rawWv as? WebView ?: return@AndroidView
                    if (wv.url != url && wv.originalUrl != url) {
                        loading = true
                        wv.loadUrl(url)
                    }
                },
                onRelease = { rawWv ->
                    val wv = rawWv as? WebView ?: return@AndroidView
                    if (webViewRef === wv) webViewRef = null
                    destroyWebViewSafely(wv)
                },
            )
        }
        if (loading) {
            IosActivityIndicator(diameter = 22.dp)
        }
    }
}

@Composable
private fun SandboxedGeckoPreview(
    url: String,
    active: Boolean,
    allowTouchIntercept: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var loading by remember(url) { mutableStateOf(true) }
    var bootstrapping by remember(url) { mutableStateOf(true) }
    val geckoView = remember(url, allowTouchIntercept) {
        org.linuxdo.android.net.gecko.GeckoManager.createGeckoView(
            context = context,
            allowTouchInterceptOverride = allowTouchIntercept,
        )
    }
    var sessionRef by remember(url, allowTouchIntercept) {
        mutableStateOf<org.mozilla.geckoview.GeckoSession?>(null)
    }

    LaunchedEffect(bootstrapping) {
        if (bootstrapping) {
            delay(1_200)
            if (bootstrapping) {
                geckoView.alpha = 1f
            }
        }
    }

    DisposableEffect(geckoView, url) {
        val container = (context.applicationContext as? App)?.container
        val sessionStore = container?.sessionStore
        val browserSession = container?.browser
        val bootstrapUrl = "${Config.BASE_URL}$IN_APP_BOOTSTRAP_PATH"
        var disposed = false
        var bootstrapDone = false
        var bridgeRef: org.linuxdo.android.net.gecko.GeckoAuthBridge? = null

        fun isBootstrapLocation(raw: String?): Boolean {
            val parsed = runCatching { Uri.parse(raw.orEmpty()) }.getOrNull() ?: return false
            return parsed.host?.equals(Config.HOST, ignoreCase = true) == true &&
                parsed.path == IN_APP_BOOTSTRAP_PATH
        }

        fun syncClearanceBack(pageUrl: String) {
            if (disposed || !isMainForumSyncUrl(pageUrl)) return
            scope.launch {
                val clearanceExpiries = runCatching { bridgeRef?.readCfClearanceExpiries() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?: withContext(Dispatchers.IO) {
                        org.linuxdo.android.net.gecko.GeckoManager.cfClearanceExpiriesFromDb(context)
                    }
                if (!disposed) {
                    browserSession?.syncFreshClearanceFromInAppGecko(
                        clearanceExpiries.keys,
                        "帖内预览",
                        sessionRef,
                        clearanceExpiries,
                    )
                }
            }
        }

        val session = org.linuxdo.android.net.gecko.GeckoManager.createChallengeSession(
            context = context,
            onLocationChanged = { navUrl ->
                if (!isBootstrapLocation(navUrl)) {
                    geckoView.alpha = 1f
                }
            },
            onPageStarted = { startUrl ->
                if (!isBootstrapLocation(startUrl)) {
                    geckoView.alpha = 1f
                }
            },
            onPageFinished = { finishedUrl ->
                if (isBootstrapLocation(finishedUrl) && !bootstrapDone) {
                    return@createChallengeSession
                }
                bootstrapping = false
                loading = false
                geckoView.alpha = 1f
                syncClearanceBack(finishedUrl)
            },
            onPageError = { _, _ ->
                bootstrapping = false
                loading = false
                geckoView.alpha = 1f
            },
            onExternalRequest = { targetUri ->
                val scheme = runCatching { Uri.parse(targetUri).scheme?.lowercase() }.getOrNull()
                scheme != "http" && scheme != "https"
            },
        )
        geckoView.alpha = org.linuxdo.android.net.BrowserSession.HIDDEN_ACTIVE_VIEW_ALPHA
        geckoView.setSession(session)
        session.setActive(active)
        sessionRef = session

        val initJob = scope.launch {
            val bridge = runCatching {
                org.linuxdo.android.net.gecko.GeckoAuthBridge.create(
                    context = context,
                    session = session,
                    onReady = { readyUrl ->
                        if (disposed) return@create
                        if (!bootstrapDone && isBootstrapLocation(readyUrl)) {
                            bootstrapDone = true
                            scope.launch {
                                runCatching {
                                    val cookies = sessionStore?.syncFromWebView().orEmpty()
                                    val challenged = sessionStore?.cfClearancesForVerification()
                                        ?.filterTo(mutableSetOf()) { sessionStore.isClearanceChallenged(it) }
                                        .orEmpty()
                                    val cfExpiresAtMs = sessionStore?.currentCfClearanceExpiryMs() ?: 0L
                                    bridgeRef?.prepareInAppSessionCookies(cookies, challenged, cfExpiresAtMs)
                                }
                                if (!disposed) {
                                    bootstrapping = false
                                    geckoView.alpha = 1f
                                    session.loadUri(url)
                                }
                            }
                        } else {
                            syncClearanceBack(readyUrl)
                        }
                    },
                    onCallback = { _, _ -> },
                )
            }.getOrNull()
            if (disposed) {
                bridge?.close()
                return@launch
            }
            bridgeRef = bridge
            if (bridge != null) {
                session.loadUri(bootstrapUrl)
                delay(3_500)
                if (!disposed && !bootstrapDone) {
                    bootstrapDone = true
                    bootstrapping = false
                    geckoView.alpha = 1f
                    session.loadUri(url)
                }
            } else {
                bootstrapDone = true
                bootstrapping = false
                geckoView.alpha = 1f
                session.loadUri(url)
            }
        }

        onDispose {
            disposed = true
            initJob.cancel()
            runCatching { bridgeRef?.close() }
            bridgeRef = null
            runCatching { geckoView.releaseSession() }
            runCatching { session.stop() }
            runCatching { session.close() }
            sessionRef = null
        }
    }

    DisposableEffect(sessionRef, lifecycle, active) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> sessionRef?.setActive(false)
                Lifecycle.Event.ON_RESUME -> sessionRef?.setActive(active)
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(sessionRef, active) {
        sessionRef?.setActive(active)
    }

    RegisterGlassHardwareSurface()
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { geckoView },
        )
        if (loading) {
            IosActivityIndicator(diameter = 22.dp)
        }
    }
}

@Composable
private fun OneboxCard(onebox: CookedBlock.Onebox) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openTopic = LocalOpenTopic.current
    val openUrl = LocalOpenExternalUrl.current
    val view = LocalView.current
    val pageActive = LocalPostPageActive.current
    val internalTopic = remember(onebox.url) { parseInternalTopicUrl(onebox.url) }
    val isAttachmentOnebox = remember(onebox.url) { isDownloadableAttachmentUrl(onebox.url) }
    val canPreview = remember(onebox.url, isAttachmentOnebox) {
        val scheme = runCatching { Uri.parse(onebox.url).scheme?.lowercase() }.getOrNull()
        (scheme == "http" || scheme == "https") && internalTopic == null && !isAttachmentOnebox
    }
    val miniAppBadgeLabel = remember(onebox.url) { miniAppBadgeLabelForUrl(onebox.url) }
    val isMiniAppOnebox = miniAppBadgeLabel != null
    val isTrustedOnebox = remember(onebox.url) { shouldOpenInAppBrowser(onebox.url) }
    var expanded by rememberSaveable(onebox.url) { mutableStateOf(!isMiniAppOnebox && isAutoPreviewDemoOnebox(onebox)) }
    var fullscreen by rememberSaveable(onebox.url) { mutableStateOf(false) }
    var visible by remember(onebox.url) { mutableStateOf(true) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(IosTheme.colors.fieldBackground)
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                visible = bounds.height > 0 && bounds.width > 0 && bounds.bottom > 0 && bounds.top < view.height
            }
            .clickable {
                if (isAttachmentOnebox) {
                    AttachmentDownloadManager.enqueue(
                        context = context,
                        url = onebox.url,
                        suggestedName = onebox.title.trim(),
                    )
                } else if (internalTopic != null && openTopic != null) {
                    openTopic(
                        internalTopic.topicId,
                        onebox.title.ifBlank { "话题 #${internalTopic.topicId}" },
                        internalTopic.postNumber,
                    )
                } else if (shouldOpenInAppBrowser(onebox.url)) {
                    openUrl(normalizeInAppTargetUrl(onebox.url) ?: onebox.url)
                } else {
                    openExternal(context, onebox.url)
                }
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (expanded && canPreview && !isMiniAppOnebox) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(IosTheme.colors.card)
                    .border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
            ) {
                if (!fullscreen) {
                    SandboxedWebPreview(
                        url = onebox.url,
                        active = pageActive && visible,
                        allowTouchIntercept = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        } else {
            onebox.posterUrl?.let {
                AsyncImage(it, onebox.title, modifier = Modifier.fillMaxWidth().height(160.dp), contentScale = ContentScale.Crop)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isMiniAppOnebox) {
                MiniAppTinyEmblem(isMiniApp = true, modifier = Modifier.size(16.dp))
            }
            Text(
                onebox.title,
                style = IosTheme.type.subheadline,
                fontWeight = FontWeight.SemiBold,
                color = IosTheme.colors.label,
            )
        }
        onebox.description?.let {
            Text(it, style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                miniAppBadgeLabel ?: Uri.parse(onebox.url).host.orEmpty(),
                style = IosTheme.type.caption,
                color = if (isMiniAppOnebox) Color(0xFF07C160) else IosTheme.colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (canPreview) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isMiniAppOnebox) {
                        Text(
                            text = "进入小程序 ›",
                            style = IosTheme.type.caption,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF07C160),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF07C160).copy(alpha = 0.14f))
                                .clickable { openUrl(onebox.url) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    } else {
                        if (expanded) {
                            Text(
                                text = "全屏交互",
                                style = IosTheme.type.caption,
                                fontWeight = FontWeight.Medium,
                                color = IosTheme.colors.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        if (isTrustedOnebox) openUrl(onebox.url) else fullscreen = true
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Text(
                            text = if (expanded) "收起预览" else "▶ 帖内预览",
                            style = IosTheme.type.caption,
                            fontWeight = FontWeight.Medium,
                            color = IosTheme.colors.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { expanded = !expanded }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }

    if (fullscreen && canPreview) {
        FullscreenDialog(
            onDismissRequest = { fullscreen = false },
            darkSystemBars = true,
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
                SandboxedWebPreview(
                    url = onebox.url,
                    active = true,
                    allowTouchIntercept = true,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "外部打开",
                        color = Color.White,
                        style = IosTheme.type.footnote.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.48f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                            .clickable { openUrl(onebox.url) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                    Text(
                        text = "退出全屏",
                        color = Color.White,
                        style = IosTheme.type.footnote.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.48f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                            .clickable { fullscreen = false }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

private data class PostShareImages(val pages: List<File>, val missingImages: Int)

private class PostImageWriter(private val directory: File, private val link: String) : java.io.Closeable {
    val width = 960
    val margin = 40
    val contentWidth = width - margin * 2
    private val pageHeight = 3072
    private val bottom = pageHeight - 80
    private var bitmap: android.graphics.Bitmap? = null
    private var canvas: android.graphics.Canvas? = null
    private var position = 84
    private val pages = mutableListOf<File>()

    private fun page(): android.graphics.Canvas {
        canvas?.let { return it }
        val image = android.graphics.Bitmap.createBitmap(width, pageHeight, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap = image
        return android.graphics.Canvas(image).also {
            canvas = it
            it.drawColor(android.graphics.Color.WHITE)
            val brand = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(24, 101, 174)
                textSize = 27f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            it.drawText("LINUX DO", margin.toFloat(), 47f, brand)
            brand.textAlign = android.graphics.Paint.Align.RIGHT
            it.drawText("第 ${pages.size + 1} 页", (width - margin).toFloat(), 47f, brand)
        }
    }

    fun layout(text: CharSequence, size: Float = 35f, availableWidth: Int = contentWidth, monospace: Boolean = false, bold: Boolean = false): android.text.StaticLayout {
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(35, 39, 45)
            textSize = size
            typeface = when { monospace -> android.graphics.Typeface.MONOSPACE; bold -> android.graphics.Typeface.DEFAULT_BOLD; else -> android.graphics.Typeface.DEFAULT }
        }
        return android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, availableWidth.coerceAtLeast(40))
            .setIncludePad(false).setLineSpacing(8f, 1f).build()
    }

    fun text(value: CharSequence, size: Float = 35f, indent: Int = 0, code: Boolean = false, bold: Boolean = false) {
        val text = layout(value, size, contentWidth - indent, code, bold)
        var offset = 0
        while (offset < text.height) {
            if (bottom - position < 80) flush()
            val available = bottom - position
            var lastLine = text.getLineForVertical(minOf(offset + available, text.height) - 1)
            while (lastLine > 0 && text.getLineBottom(lastLine) > offset + available) lastLine--
            val end = text.getLineBottom(lastLine).takeIf { it > offset } ?: minOf(offset + available, text.height)
            val surface = page()
            surface.save()
            surface.clipRect(margin + indent, position, width - margin, position + end - offset)
            if (code) surface.drawColor(android.graphics.Color.rgb(242, 244, 247))
            surface.translate((margin + indent).toFloat(), (position - offset).toFloat())
            text.draw(surface)
            surface.restore()
            position += end - offset
            offset = end
            if (offset < text.height) flush()
        }
        position += 16
    }

    fun drawing(height: Int, indent: Int = 0, draw: (android.graphics.Canvas) -> Unit) {
        if (height <= bottom - 84 && position + height > bottom) flush()
        var offset = 0
        while (offset < height) {
            if (position >= bottom) flush()
            val count = minOf(bottom - position, height - offset)
            val surface = page()
            surface.save()
            surface.clipRect(margin + indent, position, width - margin, position + count)
            surface.translate((margin + indent).toFloat(), (position - offset).toFloat())
            draw(surface)
            surface.restore()
            position += count
            offset += count
            if (offset < height) flush()
        }
        position += 16
    }

    private fun flush() {
        val original = bitmap ?: return
        val height = (position + 70).coerceAtMost(pageHeight)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.GRAY
            textSize = 22f
        }
        canvas?.drawText(link, margin.toFloat(), (height - 25).toFloat(), paint)
        val cropped = android.graphics.Bitmap.createBitmap(original, 0, 0, width, height)
        try {
            val file = File(directory, "page-${pages.size + 1}.png")
            file.outputStream().use { check(cropped.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            pages += file
        } finally {
            if (cropped !== original) cropped.recycle()
            original.recycle()
            bitmap = null
            canvas = null
            position = 84
        }
    }

    fun finish(): List<File> { flush(); return pages.toList() }
    override fun close() { bitmap?.recycle(); bitmap = null; canvas = null }
}

private fun shareStyledText(runs: List<InlineText>): CharSequence = android.text.SpannableStringBuilder().apply {
    runs.forEach { run ->
        val start = length
        append(run.text)
        if (run.bold) setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (run.italic) setSpan(android.text.style.StyleSpan(android.graphics.Typeface.ITALIC), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (run.code) setSpan(android.text.style.TypefaceSpan("monospace"), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (run.href != null) setSpan(android.text.style.ForegroundColorSpan(android.graphics.Color.rgb(24, 101, 174)), start, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

private fun shareBlockText(blocks: List<CookedBlock>, includeDetails: Boolean = true): String = blocks.joinToString("\n") { block ->
    when (block) {
        is CookedBlock.Paragraph -> block.runs.joinToString("") { it.text }
        is CookedBlock.Heading -> block.title
        is CookedBlock.Code -> block.text
        is CookedBlock.Quote -> shareBlockText(block.blocks, includeDetails)
        is CookedBlock.Details -> block.summary.joinToString("") { it.text } + if (includeDetails) "\n" + shareBlockText(block.blocks, true) else ""
        is CookedBlock.Spoiler -> shareBlockText(block.blocks, includeDetails)
        is CookedBlock.ListBlock -> block.entries.joinToString("\n") { shareBlockText(it, includeDetails) }
        is CookedBlock.Table -> block.rows.joinToString("\n") { row -> row.joinToString(" | ") { shareBlockText(it.blocks, includeDetails) } }
        is CookedBlock.Picture -> "[图片：${block.description}]"
        is CookedBlock.ImageGrid -> block.pictures.joinToString("\n") { "[图片：${it.description}]" }
        is CookedBlock.Video -> "[视频：${block.title}]"
        is CookedBlock.Audio -> "[音频：${block.title}]"
        is CookedBlock.Onebox -> block.title + "\n" + block.url
        is CookedBlock.Poll -> block.title + "\n" + block.options.joinToString("\n") { "• ${it.title}（${it.votes}）" }
        CookedBlock.Divider -> "—"
    }
}

private suspend fun generatePostShareImages(context: Context, post: Post, title: String, topicId: Long, includeDetails: Boolean): PostShareImages =
    withContext(Dispatchers.Default) {
        val root = File(context.cacheDir, "shared-posts").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - java.util.concurrent.TimeUnit.DAYS.toMillis(2)
        root.listFiles()?.filter {
            it.isDirectory && it.name.startsWith("post-") && it.lastModified() < cutoff && it.canonicalFile.parentFile == root.canonicalFile
        }?.forEach { it.deleteRecursively() }
        val directory = File(root, "post-${post.id}-${java.util.UUID.randomUUID()}").apply { check(mkdirs()) }
        var missing = 0
        val loader = (context.applicationContext as App).container.imageLoader
        suspend fun drawable(url: String, width: Int, height: Int): android.graphics.drawable.Drawable? {
            val result = loader.execute(ImageRequest.Builder(context).data(url).size(width, height)
                .allowHardware(false).memoryCachePolicy(coil.request.CachePolicy.DISABLED).build())
            return (result as? coil.request.SuccessResult)?.drawable
        }
        try {
            PostImageWriter(directory, "${Config.BASE_URL}/t/topic/$topicId/${post.postNumber}").use { writer ->
                writer.text(title, size = 46f, bold = true)
                val avatar = avatarUrlOf(post.avatarTemplate)?.let { drawable(it, 72, 72) }
                writer.drawing(80) { canvas ->
                    if (avatar != null) {
                        canvas.save()
                        val clip = android.graphics.Path().apply { addCircle(36f, 36f, 36f, android.graphics.Path.Direction.CW) }
                        canvas.clipPath(clip)
                        avatar.setBounds(0, 0, 72, 72)
                        avatar.draw(canvas)
                        canvas.restore()
                    }
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.DKGRAY; textSize = 29f }
                    canvas.drawText("${post.displayName}  @${post.username} · #${post.postNumber}", 88f, 35f, paint)
                    paint.textSize = 23f
                    canvas.drawText(post.createdAt?.take(10).orEmpty(), 88f, 68f, paint)
                }
                suspend fun picture(url: String, description: String, indent: Int) {
                    val image = drawable(url, writer.contentWidth - indent, 2200)
                    if (image == null) { missing++; writer.text("[图片未加载：$description]", size = 28f, indent = indent); return }
                    val ratio = image.intrinsicWidth.coerceAtLeast(1).toFloat() / image.intrinsicHeight.coerceAtLeast(1)
                    val height = ((writer.contentWidth - indent) / ratio).toInt().coerceIn(1, 2200)
                    val width = (height * ratio).toInt().coerceIn(1, writer.contentWidth - indent)
                    writer.drawing(height, indent) { canvas ->
                        val left = (writer.contentWidth - indent - width) / 2
                        image.setBounds(left, 0, left + width, height)
                        image.draw(canvas)
                    }
                }
                suspend fun render(blocks: List<CookedBlock>, depth: Int = 0) {
                    val indent = (depth * 28).coerceAtMost(160)
                    for (block in blocks) {
                        kotlinx.coroutines.yield()
                        when (block) {
                            is CookedBlock.Paragraph -> writer.text(shareStyledText(block.runs), indent = indent)
                            is CookedBlock.Heading -> writer.text(block.title, size = (46 - block.level * 2).coerceAtLeast(36).toFloat(), indent = indent, bold = true)
                            is CookedBlock.Code -> writer.text(block.text, size = 28f, indent = indent, code = true)
                            is CookedBlock.Picture -> picture(block.originalUrl, block.description, indent)
                            is CookedBlock.ImageGrid -> {
                                val size = (writer.contentWidth - indent - (block.columns - 1) * 10) / block.columns
                                for (row in block.pictures.chunked(block.columns)) {
                                    val images = row.map { drawable(it.url, size, size) }
                                    missing += images.count { it == null }
                                    writer.drawing(size, indent) { canvas ->
                                        images.forEachIndexed { index, image ->
                                            val left = index * (size + 10)
                                            val paint = android.graphics.Paint().apply { color = android.graphics.Color.LTGRAY }
                                            canvas.drawRect(left.toFloat(), 0f, (left + size).toFloat(), size.toFloat(), paint)
                                            image?.let {
                                                val ratio = it.intrinsicWidth.coerceAtLeast(1).toFloat() / it.intrinsicHeight.coerceAtLeast(1)
                                                val drawWidth = if (ratio > 1) size else (size * ratio).toInt()
                                                val drawHeight = if (ratio > 1) (size / ratio).toInt() else size
                                                val x = left + (size - drawWidth) / 2
                                                val y = (size - drawHeight) / 2
                                                it.setBounds(x, y, x + drawWidth, y + drawHeight)
                                                it.draw(canvas)
                                            }
                                        }
                                    }
                                }
                            }
                            is CookedBlock.Quote -> { writer.text("引用", size = 27f, indent = indent, bold = true); render(block.blocks, depth + 1) }
                            is CookedBlock.Details -> {
                                writer.text((if (includeDetails) "▾ " else "▸ ") + block.summary.joinToString("") { it.text }, indent = indent, bold = true)
                                if (includeDetails) render(block.blocks, depth + 1)
                            }
                            is CookedBlock.Spoiler -> render(block.blocks, depth)
                            is CookedBlock.ListBlock -> block.entries.forEachIndexed { index, entry ->
                                val prefix = if (block.continuation && index == 0) "" else block.start?.let { "${it + index}. " } ?: "• "
                                val first = entry.firstOrNull() as? CookedBlock.Paragraph
                                if (first != null) {
                                    writer.text(shareStyledText(listOf(InlineText(prefix)) + first.runs), indent = indent)
                                    render(entry.drop(1), depth + 1)
                                } else { writer.text(prefix, indent = indent); render(entry, depth + 1) }
                            }
                            is CookedBlock.Table -> {
                                if (block.caption.isNotEmpty()) writer.text(shareStyledText(block.caption), size = 29f, indent = indent)
                                val columnWidth = (writer.contentWidth - indent) / block.columns
                                val cells = block.rows.flatMapIndexed { row, values -> values.map { row to it } }
                                val layouts = cells.map { (_, cell) -> writer.layout(shareBlockText(cell.blocks, includeDetails), 27f, columnWidth * cell.columnSpan - 16, bold = cell.header) }
                                val heights = IntArray(block.rows.size) { 48 }
                                cells.forEachIndexed { index, (row, cell) -> if (cell.rowSpan == 1) heights[row] = maxOf(heights[row], layouts[index].height + 16) }
                                cells.forEachIndexed { index, (row, cell) ->
                                    val end = (row + cell.rowSpan).coerceAtMost(heights.size)
                                    val total = (row until end).sumOf { heights[it] }
                                    if (layouts[index].height + 16 > total) heights[end - 1] += layouts[index].height + 16 - total
                                }
                                val offsets = IntArray(heights.size + 1)
                                heights.indices.forEach { offsets[it + 1] = offsets[it] + heights[it] }
                                writer.drawing(offsets.last(), indent) { canvas ->
                                    cells.forEachIndexed { index, (row, cell) ->
                                        val left = cell.column * columnWidth
                                        val top = offsets[row]
                                        val right = left + cell.columnSpan * columnWidth
                                        val bottom = offsets[(row + cell.rowSpan).coerceAtMost(heights.size)]
                                        val paint = android.graphics.Paint().apply { color = if (cell.header) 0xFFF0F3F7.toInt() else android.graphics.Color.WHITE }
                                        canvas.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), paint)
                                        paint.style = android.graphics.Paint.Style.STROKE
                                        paint.color = android.graphics.Color.LTGRAY
                                        canvas.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), paint)
                                        canvas.save()
                                        canvas.translate((left + 8).toFloat(), (top + 8).toFloat())
                                        layouts[index].draw(canvas)
                                        canvas.restore()
                                    }
                                }
                            }
                            is CookedBlock.Video -> {
                                block.posterUrl?.let { picture(it, block.title, indent) }
                                writer.text("视频 · ${block.title}（在原帖播放）", size = 29f, indent = indent)
                            }
                            is CookedBlock.Audio -> writer.text("音频 · ${block.title}（在原帖播放）", size = 29f, indent = indent)
                            is CookedBlock.Onebox -> {
                                block.posterUrl?.let { picture(it, block.title, indent) }
                                writer.text(block.title, indent = indent, bold = true)
                                block.description?.let { writer.text(it, size = 29f, indent = indent) }
                                writer.text(block.url, size = 26f, indent = indent)
                            }
                            is CookedBlock.Poll -> writer.text(shareBlockText(listOf(block)), indent = indent)
                            CookedBlock.Divider -> writer.drawing(12, indent) { canvas ->
                                canvas.drawLine(0f, 6f, (writer.contentWidth - indent).toFloat(), 6f, android.graphics.Paint().apply { color = android.graphics.Color.LTGRAY })
                            }
                        }
                    }
                }
                render(segmentCookedBlocks(CookedParser.parsePostCached(post)).flatten())
                PostShareImages(writer.finish(), missing)
            }
        } catch (error: Throwable) {
            if (directory.canonicalFile.parentFile == root.canonicalFile) directory.deleteRecursively()
            throw error
        }
    }

private suspend fun savePostShareImages(context: Context, pages: List<File>): Int = withContext(Dispatchers.IO) {
    var saved = 0
    for (file in pages) {
        kotlinx.coroutines.yield()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "LINUXDO_${file.parentFile?.name}_${file.name}")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LinuxDo")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("无法创建相册图片")
        try {
            requireNotNull(resolver.openOutputStream(uri)).use { output -> file.inputStream().use { it.copyTo(output) } }
            if (Build.VERSION.SDK_INT >= 29) resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            saved++
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            if (error is kotlinx.coroutines.CancellationException) throw error
            throw java.io.IOException("已保存 $saved 张，其余图片保存失败", error)
        }
    }
    saved
}

@Composable
internal fun PostShareSheet(post: Post, title: String, topicId: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val previewLoader = org.linuxdo.android.ui.LocalTopicPreviewLoader.current
    var effectivePost by remember(post) { mutableStateOf(post) }
    var selectedTab by rememberSaveable(post.id) { mutableIntStateOf(0) } // 0: 分享链接, 1: 生成卡片
    var includeDetails by rememberSaveable(post.id) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<PostShareImages?>(null) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun regenerate() {
        if (loading || saving) return
        loading = true
        result = null
        error = null
        retry++
    }

    val shareUrl = remember(topicId, effectivePost.postNumber) {
        if (effectivePost.postNumber <= 1) "${Config.BASE_URL}/t/topic/$topicId"
        else "${Config.BASE_URL}/t/topic/$topicId/${effectivePost.postNumber}"
    }
    val shareText = remember(title, shareUrl) {
        "【LINUX DO】$title\n$shareUrl"
    }

    LaunchedEffect(post.id, topicId) {
        if (effectivePost.id < 0 && effectivePost.cooked.isBlank() && previewLoader != null) {
            runCatching {
                val detail = previewLoader(topicId)
                val targetNo = effectivePost.postNumber.coerceAtLeast(1)
                val fetched = detail.postStream.posts.firstOrNull { it.postNumber == targetNo }
                    ?: detail.postStream.posts.firstOrNull()
                if (fetched != null) {
                    effectivePost = fetched.copy(
                        avatarTemplate = fetched.avatarTemplate ?: effectivePost.avatarTemplate
                    )
                }
            }
        }
    }

    LaunchedEffect(selectedTab, effectivePost.id, effectivePost.cooked, includeDetails, retry) {
        if (selectedTab != 1) return@LaunchedEffect
        InlineMediaSession.stop()
        loading = true
        result = null
        error = null
        try {
            var targetPost = effectivePost
            if (targetPost.id < 0 && previewLoader != null) {
                val detail = previewLoader(topicId)
                val targetNo = targetPost.postNumber.coerceAtLeast(1)
                val fetched = detail.postStream.posts.firstOrNull { it.postNumber == targetNo }
                    ?: detail.postStream.posts.firstOrNull()
                if (fetched != null) {
                    targetPost = fetched.copy(
                        avatarTemplate = fetched.avatarTemplate ?: targetPost.avatarTemplate
                    )
                    effectivePost = targetPost
                }
            }
            result = generatePostShareImages(context, targetPost, title, topicId, includeDetails)
        }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: OutOfMemoryError) { error = "内存不足，暂时无法生成图片" }
        catch (_: Exception) { error = "图片生成失败，请重试" }
        finally { loading = false }
    }
    fun save() {
        val pages = result?.pages ?: return
        saving = true
        scope.launch {
            try {
                val count = savePostShareImages(context, pages)
                Toast.makeText(context, "已保存 $count 张图片到相册", Toast.LENGTH_LONG).show()
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) { Toast.makeText(context, failure.message ?: "保存失败", Toast.LENGTH_LONG).show() }
            finally { saving = false }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) save() else Toast.makeText(context, "未获得相册保存权限，仍可直接分享", Toast.LENGTH_SHORT).show()
    }
    FullscreenDialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(
            Modifier
                .safeDrawingPadding()
                .padding(16.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .clip(RoundedCornerShape(22.dp))
                .background(IosTheme.colors.card)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    PostActionIcon(PostAction.Share, false, tint = IosTheme.colors.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "分享卡片 · #${effectivePost.postNumber.coerceAtLeast(1)}",
                        style = IosTheme.type.headline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (selectedTab == 1) {
                    TextButton(onClick = ::regenerate, enabled = !loading && !saving) {
                        Text("刷新", style = IosTheme.type.footnote, color = IosTheme.colors.accent)
                    }
                }
                TextButton(onClick = onDismiss, enabled = !saving) {
                    Text("关闭", color = IosTheme.colors.secondaryLabel)
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val tabs = listOf("话题链接分享", "生成卡片分享")
                tabs.forEachIndexed { index, tabTitle ->
                    val isSelected = selectedTab == index
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) IosTheme.colors.accent else IosTheme.colors.groupedBackground)
                            .clickable(enabled = !saving && (index == 0 || !loading)) {
                                if (index == 1 && selectedTab == 1) regenerate()
                                else selectedTab = index
                            }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (index == 1 && loading) "生成中…" else tabTitle,
                            style = IosTheme.type.subheadline,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) Color.White else IosTheme.colors.secondaryLabel,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            if (selectedTab == 0) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(IosTheme.colors.groupedBackground)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(IosTheme.colors.card)
                            .padding(16.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "LINUX DO",
                                    style = IosTheme.type.caption,
                                    color = IosTheme.colors.accent,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("·", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (effectivePost.postNumber <= 1) "首楼" else "#${effectivePost.postNumber}",
                                    style = IosTheme.type.caption,
                                    color = IosTheme.colors.secondaryLabel
                                )
                            }
                            Text(
                                title,
                                style = IosTheme.type.headline,
                                fontWeight = FontWeight.Bold,
                                color = IosTheme.colors.label,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val avatarUrl = remember(effectivePost.avatarTemplate) { avatarUrlOf(effectivePost.avatarTemplate) }
                                if (avatarUrl != null) {
                                    AsyncImage(
                                        avatarUrl,
                                        contentDescription = "avatar",
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    effectivePost.name?.ifBlank { effectivePost.username } ?: effectivePost.username,
                                    style = IosTheme.type.subheadline,
                                    fontWeight = FontWeight.Medium,
                                    color = IosTheme.colors.label
                                )
                                if (effectivePost.username.isNotBlank()) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "@${effectivePost.username}",
                                        style = IosTheme.type.footnote,
                                        color = IosTheme.colors.secondaryLabel
                                    )
                                }
                            }
                            val excerpt = remember(effectivePost.cooked) {
                                effectivePost.cooked?.let { android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim() }
                                    ?.take(200)
                                    ?.replace(Regex("\n+"), " ")
                                    .orEmpty()
                            }
                            if (excerpt.isNotBlank()) {
                                Text(
                                    excerpt,
                                    style = IosTheme.type.footnote,
                                    color = IosTheme.colors.secondaryLabel,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(IosTheme.colors.card)
                            .padding(16.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("链接与内容", style = IosTheme.type.headline, fontWeight = FontWeight.SemiBold, color = IosTheme.colors.label)
                            Text("话题链接", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                            Text(
                                shareUrl,
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.accent,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(shareUrl))
                                    Toast.makeText(context, "已复制话题链接", Toast.LENGTH_SHORT).show()
                                },
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                    containerColor = IosTheme.colors.groupedBackground,
                                    contentColor = IosTheme.colors.label
                                ),
                                shape = RoundedCornerShape(20.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                            ) {
                                Text("复制链接", style = IosTheme.type.footnote, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    Text(
                        "分享话题链接可直接在各应用中打开，原生秒级直达，免去图片生成等待。",
                        style = IosTheme.type.footnote,
                        color = IosTheme.colors.secondaryLabel,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            } else {
                val hasDetails = remember(effectivePost.cooked) {
                    effectivePost.cooked?.contains("<details", ignoreCase = true) == true
                }
                if (hasDetails) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(IosTheme.colors.groupedBackground)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = includeDetails, onCheckedChange = { includeDetails = it }, enabled = !loading && !saving)
                        Text("包含折叠展开内容", modifier = Modifier.weight(1f), style = IosTheme.type.footnote)
                    }
                }
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(top = if (hasDetails) 4.dp else 8.dp)
                        .background(IosTheme.colors.groupedBackground),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (loading) item { IosLoadingBox() }
                    error?.let { message ->
                        item {
                            Column {
                                Text(message, color = IosTheme.colors.destructive, style = IosTheme.type.footnote)
                                TextButton(onClick = ::regenerate, enabled = !loading && !saving) {
                                    Text("点击重试", style = IosTheme.type.footnote)
                                }
                            }
                        }
                    }
                    result?.let { images ->
                        if (images.missingImages > 0) item {
                            Text(
                                "有 ${images.missingImages} 张图片未加载，点击此处或右上角刷新重试",
                                style = IosTheme.type.footnote,
                                color = IosTheme.colors.destructive,
                                modifier = Modifier.clickable(enabled = !loading && !saving, onClick = ::regenerate),
                            )
                        }
                        items(images.pages, key = { it.absolutePath }) { file ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(IosTheme.colors.card)
                            ) {
                                AsyncImage(file, "分享图片", modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                            }
                        }
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (selectedTab == 0) {
                    Button(
                        modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = IosTheme.colors.groupedBackground,
                            contentColor = IosTheme.colors.label
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        onClick = {
                            clipboardManager.setText(AnnotatedString(shareText))
                            Toast.makeText(context, "已复制话题标题与链接", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("复制文本", fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                    }
                    Button(
                        modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = IosTheme.colors.accent,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        onClick = {
                            runCatching {
                                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_SUBJECT, title)
                                    putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(android.content.Intent.createChooser(intent, "分享话题链接"))
                            }.onFailure { Toast.makeText(context, "无法打开系统分享菜单", Toast.LENGTH_SHORT).show() }
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PostActionIcon(PostAction.Share, false, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("系统分享", fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Button(
                        enabled = !loading && !saving && result != null,
                        modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = IosTheme.colors.groupedBackground,
                            contentColor = IosTheme.colors.label
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        onClick = {
                            if (Build.VERSION.SDK_INT < 29 && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                permission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            } else save()
                        }
                    ) {
                        Text(if (saving) "保存中…" else "保存到相册", fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                    }
                    Button(
                        enabled = !loading && !saving && result != null,
                        modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = IosTheme.colors.accent,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        onClick = {
                            val pages = result?.pages.orEmpty()
                            if (pages.isNotEmpty()) runCatching {
                                val uris = ArrayList(pages.map { androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) })
                                val intent = android.content.Intent(if (uris.size == 1) android.content.Intent.ACTION_SEND else android.content.Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "image/png"
                                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    if (uris.size == 1) putExtra(android.content.Intent.EXTRA_STREAM, uris.first()) else putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris)
                                    clipData = android.content.ClipData.newUri(context.contentResolver, title, uris.first()).apply {
                                        uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
                                    }
                                }
                                context.startActivity(android.content.Intent.createChooser(intent, "分享卡片"))
                            }.onFailure { Toast.makeText(context, "无法打开系统分享菜单", Toast.LENGTH_SHORT).show() }
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PostActionIcon(PostAction.Share, false, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("系统分享", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PostRevisionBadge(post: Post) {
    if (post.version <= 1) return
    val open = LocalPostHistory.current
    Text(
        "已编辑 ${post.version - 1} 次",
        style = IosTheme.type.caption,
        color = if (post.canViewEditHistory) IosTheme.colors.accent else IosTheme.colors.secondaryLabel,
        modifier = Modifier.padding(start = 4.dp).clickable(enabled = post.canViewEditHistory) { open(post) },
    )
}

internal fun revisionDiffText(html: String, inserted: Color, deleted: Color): AnnotatedString = buildAnnotatedString {
    fun visit(node: org.jsoup.nodes.Node, change: Int = 0) {
        if (node is org.jsoup.nodes.TextNode) { append(node.wholeText); return }
        if (node !is org.jsoup.nodes.Element || node.normalName() in setOf("script", "style", "noscript")) return
        val kind = when {
            node.normalName() == "ins" || node.hasClass("diff-ins") -> 1
            node.normalName() == "del" || node.hasClass("diff-del") -> -1
            else -> change
        }
        if (node.normalName() == "br") { append("\n"); return }
        if (node.normalName() == "img") { append(node.attr("alt").ifBlank { "[图片]" }); return }
        withStyle(SpanStyle(
            background = when (kind) { 1 -> inserted.copy(alpha = 0.15f); -1 -> deleted.copy(alpha = 0.15f); else -> Color.Unspecified },
            color = when (kind) { 1 -> inserted; -1 -> deleted; else -> Color.Unspecified },
            textDecoration = if (kind == -1) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
        )) { node.childNodes().forEach { visit(it, kind) } }
        if (node.normalName() in setOf("p", "div", "li", "tr", "pre", "h1", "h2", "h3", "h4")) append("\n")
        else if (node.normalName() in setOf("td", "th")) append("  ")
    }
    Jsoup.parseBodyFragment(html).body().childNodes().forEach { visit(it) }
}

@Composable
internal fun PostRevisionSheet(post: Post, onDismiss: () -> Unit) {
    val loader = org.linuxdo.android.ui.LocalPostRevisionLoader.current
    var requested by remember(post.id) { mutableStateOf<Int?>(null) }
    var revision by remember(post.id) { mutableStateOf<org.linuxdo.android.data.PostRevision?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var markdown by remember { mutableStateOf(false) }
    LaunchedEffect(post.id, requested, retry) {
        loading = true
        error = null
        try { revision = loader(post.id, requested) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { error = "无法获取此版本，可能没有查看权限或网络暂不可用" }
        finally { loading = false }
    }
    val current = revision
    val html = current?.bodyChanges?.let { if (markdown) it.markdownHtml ?: it.inlineHtml else it.inlineHtml ?: it.markdownHtml }.orEmpty()
    val diff = remember(html) { revisionDiffText(html, Color(0xFF27864B), Color(0xFFC84040)) }
    val chunks = remember(diff) {
        buildList {
            var offset = 0
            while (offset < diff.length) {
                var end = minOf(offset + 4000, diff.length)
                if (end < diff.length && Character.isLowSurrogate(diff.text[end])) end--
                add(diff.subSequence(offset, end))
                offset = end
            }
        }
    }
    FullscreenDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .safeDrawingPadding()
                .padding(16.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .clip(RoundedCornerShape(22.dp))
                .background(IosTheme.colors.card)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PostActionIcon(PostAction.Edit, false, tint = IosTheme.colors.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("编辑历史 · #${post.postNumber}", modifier = Modifier.weight(1f), style = IosTheme.type.headline)
                TextButton(onClick = onDismiss) {
                    Text("关闭", color = IosTheme.colors.secondaryLabel)
                }
            }
            LazyColumn(
                Modifier
                    .weight(1f)
                    .background(IosTheme.colors.groupedBackground),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when {
                    loading -> item { IosLoadingBox() }
                    error != null -> item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(IosTheme.colors.card)
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(error.orEmpty(), color = IosTheme.colors.secondaryLabel, style = IosTheme.type.footnote)
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { retry++ }) { Text("重新加载", color = IosTheme.colors.accent) }
                        }
                    }
                    current != null -> {
                        item {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(IosTheme.colors.card)
                                    .padding(14.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        current.displayUsername ?: current.username,
                                        style = IosTheme.type.subheadline,
                                        fontWeight = FontWeight.SemiBold,
                                        color = IosTheme.colors.label
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        RelativeTime.format(LocalContext.current, current.createdAt),
                                        style = IosTheme.type.caption,
                                        color = IosTheme.colors.secondaryLabel
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(IosTheme.colors.accent.copy(alpha = 0.12f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            "v${current.currentRevision} / ${current.lastRevision}",
                                            style = IosTheme.type.caption,
                                            color = IosTheme.colors.accent,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                                current.editReason?.takeIf { it.isNotBlank() }?.let { reason ->
                                    Spacer(Modifier.height(8.dp))
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(IosTheme.colors.groupedBackground)
                                            .padding(8.dp)
                                    ) {
                                        Text("备注: $reason", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                                    }
                                }
                            }
                        }
                        if (current.currentHidden || current.previousHidden) {
                            item {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(IosTheme.colors.card)
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("此版本的内容已隐藏", color = IosTheme.colors.secondaryLabel, style = IosTheme.type.footnote)
                                }
                            }
                        } else {
                            item {
                                val titles = current.titleChanges
                                val previous = when (titles) {
                                    is kotlinx.serialization.json.JsonArray -> titles.getOrNull(0)
                                    is kotlinx.serialization.json.JsonObject -> titles["previous"]
                                    else -> null
                                }
                                val next = when (titles) {
                                    is kotlinx.serialization.json.JsonArray -> titles.getOrNull(1)
                                    is kotlinx.serialization.json.JsonObject -> titles["current"]
                                    else -> null
                                }
                                if (titles != null) {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(IosTheme.colors.card)
                                            .padding(12.dp)
                                    ) {
                                        Text("标题修改", style = IosTheme.type.headline)
                                        Spacer(Modifier.height(4.dp))
                                        Text("- ${(previous as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()}", color = Color(0xFFC84040), style = IosTheme.type.footnote)
                                        Text("+ ${(next as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()}", color = Color(0xFF27864B), style = IosTheme.type.footnote)
                                    }
                                }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("绿色为新增 · 红色为删除", modifier = Modifier.weight(1f), style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                                    if (current.bodyChanges?.markdownHtml != null) {
                                        TextButton(onClick = { markdown = !markdown }) {
                                            Text(if (markdown) "切换到正文对比" else "切换到源码对比", style = IosTheme.type.caption, color = IosTheme.colors.accent)
                                        }
                                    }
                                }
                            }
                            if (chunks.isEmpty()) item {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(IosTheme.colors.card)
                                        .padding(20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(if (current.diffError) "此版本暂时无法生成正文差异" else "此版本没有正文差异", color = IosTheme.colors.secondaryLabel)
                                }
                            }
                            items(chunks.size) { index ->
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(IosTheme.colors.card)
                                        .padding(14.dp)
                                ) {
                                    SelectionContainer {
                                        Text(
                                            chunks[index],
                                            style = IosTheme.type.footnote,
                                            fontFamily = if (markdown) FontFamily.Monospace else null,
                                            lineHeight = 22.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    enabled = !loading && current != null && current.previousRevision > 0 && current.previousRevision != current.currentRevision,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = IosTheme.colors.groupedBackground,
                        contentColor = IosTheme.colors.label
                    ),
                    shape = RoundedCornerShape(10.dp),
                    onClick = { requested = current?.previousRevision }
                ) {
                    Text("◀ 上一版", style = IosTheme.type.footnote)
                }
                Text(
                    current?.let { "第 ${it.currentRevision} 次修改" }.orEmpty(),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = IosTheme.type.footnote,
                    color = IosTheme.colors.secondaryLabel
                )
                Button(
                    enabled = !loading && current?.nextRevision != null && current.nextRevision != current.currentRevision,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = IosTheme.colors.groupedBackground,
                        contentColor = IosTheme.colors.label
                    ),
                    shape = RoundedCornerShape(10.dp),
                    onClick = { requested = current?.nextRevision }
                ) {
                    Text("下一版 ▶", style = IosTheme.type.footnote)
                }
            }
        }
    }
}

@Composable
private fun PollCard(poll: CookedBlock.Poll, postId: Long?) {
    var selected by remember(poll.name, poll.userVotes) { mutableStateOf(poll.userVotes) }
    val busy = postId?.let(LocalPollBusy.current) == true
    val error = postId?.let(LocalPollError.current)
    val voter = LocalVotePoll.current
    val isMultiple = poll.type == "multiple"
    val canVote = postId != null && poll.status == "open" && poll.type in setOf("regular", "multiple") && !busy
    val showResults = when (poll.results) {
        "always" -> true
        "on_vote" -> poll.userVotes.isNotEmpty()
        "on_close" -> poll.status == "closed"
        else -> false
    }
    val totalVotes = maxOf(poll.voters, poll.options.sumOf { it.votes })

    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = IosTheme.colors.fieldBackground),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(poll.title, style = IosTheme.type.subheadline, fontWeight = FontWeight.SemiBold, color = IosTheme.colors.label, modifier = Modifier.weight(1f))
                Text(if (isMultiple) "多选" else if (poll.type == "regular") "单选" else poll.type, style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
            }
            poll.options.forEach { option ->
                val checked = option.id in selected
                Row(
                    Modifier.fillMaxWidth().then(
                        if (canVote) Modifier.clickable {
                            selected = if (isMultiple) {
                                if (checked) selected - option.id else selected + option.id
                            } else setOf(option.id)
                        } else Modifier,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isMultiple) Checkbox(checked = checked, onCheckedChange = { value ->
                        if (canVote) selected = if (value) selected + option.id else selected - option.id
                    }, enabled = canVote)
                    else RadioButton(selected = checked, onClick = {
                        if (canVote) selected = setOf(option.id)
                    }, enabled = canVote)
                    Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(option.title, style = IosTheme.type.footnote, color = IosTheme.colors.label, modifier = Modifier.weight(1f))
                            if (showResults) {
                                val percent = if (totalVotes == 0) 0 else option.votes * 100 / totalVotes
                                Text("$percent%", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                            }
                        }
                        if (showResults) {
                            val fraction = if (totalVotes == 0) 0f else option.votes.toFloat() / totalVotes
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(IosTheme.colors.separator)) {
                                Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(IosTheme.colors.accent))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${poll.voters} 人参与", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel, modifier = Modifier.weight(1f))
                if (canVote) {
                    Button(enabled = selected.isNotEmpty(), onClick = { postId?.let { voter(it, poll.name, selected.toList()) } }) {
                        Text(if (busy) "提交中" else "投票")
                    }
                }
            }
            error?.let { Text(it, style = IosTheme.type.caption, color = Color(0xFFFF3B30)) }
        }
    }
}

private const val HIDDEN_SPOILER_EMOJI_PREFIX = "spoiler-hidden::"

@Composable
private fun RichParagraph(runs: List<InlineText>, compact: Boolean = false, subReply: Boolean = false) {
    val colors = IosTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val openTopic = LocalOpenTopic.current
    val updatedOpenTopic by rememberUpdatedState(openTopic)
    val openCategory = LocalOpenCategory.current
    val updatedOpenCategory by rememberUpdatedState(openCategory)
    val openPicture = LocalOpenPicture.current
    val updatedOpenPicture by rememberUpdatedState(openPicture)
    val openExternal = LocalOpenExternalUrl.current
    val updatedOpenExternal by rememberUpdatedState(openExternal)
    val resetKey = LocalSelectionResetKey.current
    val sharedSpoilers = LocalRevealedSpoilers.current
    val localSpoilers = remember(runs) { mutableStateMapOf<String, Boolean>() }
    val revealedSpoilers = sharedSpoilers ?: localSpoilers
    val hiddenSpoilerIds = runs.mapNotNull { it.spoilerId }
        .filter { revealedSpoilers[it] != true }
        .toSet()

    val (annotated, hiddenRanges) = remember(runs, colors, context, openExternal, hiddenSpoilerIds) {
        fun buildLinkAnnotation(link: String, rawLabel: String, isAttachment: Boolean): LinkAnnotation.Url = LinkAnnotation.Url(
            link, TextLinkStyles(style = SpanStyle(color = colors.accent)),
            linkInteractionListener = {
                if (isAttachment) {
                    AttachmentDownloadManager.enqueue(
                        context = context,
                        url = link,
                        suggestedName = rawLabel,
                    )
                } else {
                    val internalTarget = parseInternalTopicUrl(link)
                    val categoryTarget = parseInternalCategoryUrl(link)
                    val opener = updatedOpenTopic
                    val categoryOpener = updatedOpenCategory
                    val pictureOpener = updatedOpenPicture
                    if (internalTarget != null && opener != null) {
                        val titleHint = if (rawLabel.isNotBlank() &&
                            !rawLabel.startsWith("http://", ignoreCase = true) &&
                            !rawLabel.startsWith("https://", ignoreCase = true)
                        ) {
                            rawLabel
                        } else {
                            "话题 #${internalTarget.topicId}"
                        }
                        opener(internalTarget.topicId, titleHint, internalTarget.postNumber)
                    } else if (categoryTarget != null && categoryOpener != null) {
                        val nameHint = rawLabel.takeIf {
                            it.isNotBlank() &&
                                !it.startsWith("http://", ignoreCase = true) &&
                                !it.startsWith("https://", ignoreCase = true)
                        }
                        categoryOpener(categoryTarget.categoryId, categoryTarget.slug, nameHint)
                    } else if (pictureOpener != null && isImageLinkUrl(link)) {
                        pictureOpener(
                            listOf(ImageViewerItem(url = link, previewUrl = link, description = rawLabel)),
                            0,
                        )
                    } else {
                        val uri = runCatching { android.net.Uri.parse(link) }.getOrNull()
                        val host = uri?.host?.lowercase()?.trimEnd('.').orEmpty()
                        if (shouldOpenInAppBrowser(link)) {
                            updatedOpenExternal(normalizeInAppTargetUrl(link) ?: link)
                        } else if (host.isNotBlank() && !isTrustedForumHost(host)) {
                            openExternal(context, link)
                        } else {
                            updatedOpenExternal(link)
                        }
                    }
                }
            },
        )

        val ranges = mutableListOf<Pair<Int, Int>>()
        val text = buildAnnotatedString {
            var index = 0
            while (index < runs.size) {
                val sid = runs[index].spoilerId?.takeIf { it in hiddenSpoilerIds }
                if (sid != null) {
                    val rangeStart = length
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = sid,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = Color.Transparent,
                                    background = Color.Transparent,
                                ),
                            ),
                            linkInteractionListener = { revealedSpoilers[sid] = true },
                        ),
                    ) {
                        while (index < runs.size && runs[index].spoilerId == sid) {
                            val run = runs[index]
                            val emoji = run.emojiUrl
                            if (emoji != null) {
                                val alt = run.text.ifBlank { "表情" }
                                appendInlineContent("$HIDDEN_SPOILER_EMOJI_PREFIX$emoji", alt)
                            } else {
                                withStyle(
                                    SpanStyle(
                                        color = Color.Transparent,
                                        background = Color.Transparent,
                                        fontWeight = if (run.bold) FontWeight.Bold else null,
                                        fontStyle = if (run.italic) FontStyle.Italic else null,
                                        fontFamily = if (run.code) FontFamily.Monospace else null,
                                    ),
                                ) {
                                    append(run.text)
                                }
                            }
                            index++
                        }
                    }
                    val rangeEnd = length
                    if (rangeEnd > rangeStart) {
                        ranges += rangeStart to rangeEnd
                    }
                    continue
                }
                val run = runs[index++]
                val emoji = run.emojiUrl
                if (emoji != null) {
                    val link = run.href
                    val alt = run.text.ifBlank { "表情" }
                    if (link != null) {
                        withLink(buildLinkAnnotation(link, run.text.trim(), run.isAttachment)) {
                            appendInlineContent(emoji, alt)
                        }
                    } else {
                        appendInlineContent(emoji, alt)
                    }
                    continue
                }
                withStyle(
                    SpanStyle(
                        fontWeight = if (run.bold) FontWeight.Bold else null,
                        fontStyle = if (run.italic) FontStyle.Italic else null,
                        fontFamily = if (run.code) FontFamily.Monospace else null,
                        background = if (run.code) colors.fieldBackground else Color.Unspecified,
                    ),
                ) {
                    val link = run.href
                    if (link == null) append(run.text) else withLink(buildLinkAnnotation(link, run.text.trim(), run.isAttachment)) {
                        append(run.text)
                    }
                }
            }
        }
        text to ranges.toList()
    }
    val inline = remember(runs, compact, subReply, context, hiddenSpoilerIds) {
        fun placeholderSize(run: InlineText) = when {
            run.inlineSvg != null -> when {
                compact -> 13.sp
                subReply -> 14.5.sp
                else -> 15.5.sp
            }
            compact -> 14.sp
            subReply -> 16.5.sp
            else -> 18.5.sp
        }
        val map = mutableMapOf<String, InlineTextContent>()
        runs.filter { it.emojiUrl != null }.forEach { run ->
            val key = run.emojiUrl!!
            val isHidden = run.spoilerId != null && run.spoilerId in hiddenSpoilerIds
            val size = placeholderSize(run)
            if (isHidden) {
                val hiddenKey = "$HIDDEN_SPOILER_EMOJI_PREFIX$key"
                if (hiddenKey !in map) {
                    map[hiddenKey] = InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)) {
                        Box(Modifier.fillMaxSize())
                    }
                }
            } else if (key !in map) {
                val svgBytes = run.inlineSvg?.toByteArray(StandardCharsets.UTF_8)
                map[key] = InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)) { alt ->
                    val model: Any = if (svgBytes != null) {
                        remember(key, svgBytes) {
                            ImageRequest.Builder(context)
                                .data(svgBytes)
                                .decoderFactory(SvgDecoder.Factory())
                                .build()
                        }
                    } else {
                        key
                    }
                    AsyncImage(
                        model = model,
                        contentDescription = run.text.ifBlank { alt },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        map.toMap()
    }
    var textLayout by remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }
    val isDark = colors.isDark
    val spoilerDrawModifier = if (hiddenRanges.isEmpty()) {
        Modifier
    } else {
        Modifier.drawWithContent {
            drawContent()
            val layout = textLayout ?: return@drawWithContent
            if (layout.layoutInput.text.length != annotated.length) return@drawWithContent
            val padX = with(density) { 2.dp.toPx() }
            val insetY = with(density) { 1.dp.toPx() }
            val corner = with(density) { 5.dp.toPx() }
            val strokeWidth = with(density) { 0.5.dp.toPx() }
            val topColor = if (isDark) Color(0xFF474C57).copy(alpha = 0.93f) else Color(0xFFE0E5EC).copy(alpha = 0.93f)
            val bottomColor = if (isDark) Color(0xFF393E48).copy(alpha = 0.95f) else Color(0xFFD0D7E2).copy(alpha = 0.95f)
            val noiseColor = if (isDark) Color(0xFF8C94A4).copy(alpha = 0.24f) else Color(0xFF8B96A6).copy(alpha = 0.26f)
            val borderColor = if (isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.72f)
            hiddenRanges.forEach { (rawStart, rawEnd) ->
                val start = rawStart.coerceIn(0, layout.layoutInput.text.length - 1)
                val end = (rawEnd - 1).coerceIn(start, layout.layoutInput.text.length - 1)
                val startLine = layout.getLineForOffset(start)
                val endLine = layout.getLineForOffset(end)
                for (line in startLine..endLine) {
                    val lineFirst = maxOf(start, layout.getLineStart(line))
                    val lineLastExcl = minOf(rawEnd, layout.getLineEnd(line, visibleEnd = true))
                    if (lineLastExcl <= lineFirst) continue
                    var minX = Float.POSITIVE_INFINITY
                    var maxX = Float.NEGATIVE_INFINITY
                    for (offset in lineFirst until lineLastExcl) {
                        val ch = annotated.text[offset]
                        if (ch == '\n' || ch == '\r') continue
                        val box = layout.getBoundingBox(offset)
                        if (box.right > box.left) {
                            minX = minOf(minX, box.left)
                            maxX = maxOf(maxX, box.right)
                        }
                    }
                    if (!minX.isFinite() || maxX <= minX) continue
                    val top = layout.getLineTop(line) + insetY
                    val bottom = (layout.getLineBottom(line) - insetY).coerceAtLeast(top + 4f)
                    val left = (minX - padX).coerceAtLeast(0f)
                    val width = (maxX + padX - left).coerceAtLeast(4f)
                    val height = bottom - top
                    drawRoundRect(
                        brush = Brush.verticalGradient(listOf(topColor, bottomColor), startY = top, endY = bottom),
                        topLeft = Offset(left, top),
                        size = androidx.compose.ui.geometry.Size(width, height),
                        cornerRadius = CornerRadius(corner, corner),
                    )
                    val innerH = (height * 0.34f).coerceAtLeast(3f)
                    val innerPad = minOf(with(density) { 4.dp.toPx() }, width * 0.2f)
                    if (width > innerPad * 2 + 2f) {
                        drawRoundRect(
                            color = noiseColor,
                            topLeft = Offset(left + innerPad, top + (height - innerH) / 2f),
                            size = androidx.compose.ui.geometry.Size(width - innerPad * 2f, innerH),
                            cornerRadius = CornerRadius(innerH / 2f, innerH / 2f),
                        )
                    }
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(left, top),
                        size = androidx.compose.ui.geometry.Size(width, height),
                        cornerRadius = CornerRadius(corner, corner),
                        style = Stroke(width = strokeWidth),
                    )
                }
            }
        }
    }
    val textStyle = when {
        compact -> IosTheme.type.caption
        subReply -> IosTheme.type.subheadline.copy(fontSize = 14.sp, lineHeight = 19.5.sp)
        else -> IosTheme.type.body.copy(fontSize = 15.5.sp, lineHeight = 22.sp)
    }
    key(resetKey) {
        if (compact) {
            Text(
                annotated,
                style = textStyle,
                inlineContent = inline,
                onTextLayout = { textLayout = it },
                modifier = spoilerDrawModifier,
            )
        } else {
            DecryptableSelection {
                Text(
                    annotated,
                    style = textStyle,
                    inlineContent = inline,
                    onTextLayout = { textLayout = it },
                    modifier = spoilerDrawModifier,
                )
            }
        }
    }
}

data class DecodedResult(
    val rawMatched: String,
    val cleanedBase64: String,
    val plainText: String,
    val confidence: Int,
    val method: String = "Base64",
    val postNumber: Int = 1,
)

object PostCryptoScanner {
    private val COMMON_HANZI_REGEX = Regex("[\\u4e00-\\u9fa5]{2,}")
    private val HIGH_VALUE_PREFIX = Regex("^(https?://|magnet:\\?xt=|ed2k://|tg://|weixin://|ftp://|[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,})", RegexOption.IGNORE_CASE)
    private val COMMON_NETDISK_REGEX = Regex("(pan\\.baidu\\.com|aliyun(drive)?|quark|115\\.com|lanzou|123pan|t\\.me/|提取码|解压码|车牌号)", RegexOption.IGNORE_CASE)
    private val CONTEXT_HINT_REGEX = Regex("(base64|b64|解码|解密|加密|神秘代码|车牌|提取码|密码|卡密|口令|key|token|pass|clinepass|cookie|福利|自取|兑换码|激活码)", RegexOption.IGNORE_CASE)
    private val BRACKET_NOISE_REGEX = Regex("(\\([^)]*[\\u4e00-\\u9fa5]+[^)]*\\))|（.*?）|【.*?】|\\[[^\\]]*[\\u4e00-\\u9fa5]+[^\\]]*\\]")
    private val DYNAMIC_RULE_REGEX = Regex("(?:去掉|删掉|删除|去除)[所有一切中间的\\s]*[\"'“‘【\\[]?([a-zA-Z0-9]{1,8})[\"'”’】\\]]?")
    private val CODE_KEYWORDS_REGEX = Regex("\\b(function|import|val|var|public|private|def|class|return|const|interface)\\b")
    // 匹配常规 Base64 以及跨换行/空格连接的 Base64 连续块
    private val MULTILINE_BASE64_REGEX = Regex("""[A-Za-z0-9+/=_-]{4,}(?:\s+[A-Za-z0-9+/=_-]{2,})+""")
    private val CANDIDATE_REGEX = Regex("""[A-Za-z0-9+/=_-]{4,}(?:[^A-Za-z0-9+/=_-]{1,4}[A-Za-z0-9+/=_-]{2,})+|[A-Za-z0-9+/=_-]{8,}""")

    fun stripBracketsAndNoise(text: String): String {
        val withoutBrackets = BRACKET_NOISE_REGEX.replace(text, "")
        return withoutBrackets.replace(Regex("[^A-Za-z0-9+/=_-]"), "")
    }

    fun scanPosts(posts: List<Post>, topicTitle: String? = null): List<DecodedResult> {
        if (posts.isEmpty()) return emptyList()
        val results = mutableListOf<DecodedResult>()
        val sortedPosts = posts.sortedBy { if (it.postNumber == 1) 0 else it.postNumber }

        for (post in sortedPosts) {
            val cooked = post.cooked.takeIf { it.isNotBlank() } ?: continue
            val doc = runCatching { Jsoup.parse(cooked) }.getOrNull() ?: continue

            // 1. 区域隔离与预处理
            doc.select("a, img").remove()
            doc.select("pre, code").forEach { el ->
                val codeText = el.text()
                if (CODE_KEYWORDS_REGEX.containsMatchIn(codeText) || codeText.lines().size > 3) {
                    el.remove()
                }
            }

            val postText = doc.text()
            val hasContextHint = CONTEXT_HINT_REGEX.containsMatchIn(postText) ||
                (topicTitle != null && CONTEXT_HINT_REGEX.containsMatchIn(topicTitle))

            val dynamicNoises = DYNAMIC_RULE_REGEX.findAll(postText)
                .map { it.groupValues[1] }
                .filter { it.isNotEmpty() }
                .toSet()

            val wholeText = doc.wholeText()

            // 收集所有候选 Base64 字串集合：
            // A. 跨换行/空格拆分的 Base64 连续块（支持换行折叠，如 76 字符换行）
            val rawCandidates = mutableSetOf<String>()
            MULTILINE_BASE64_REGEX.findAll(wholeText).forEach { match ->
                val compact = match.value.filterNot(Char::isWhitespace)
                if (compact.length >= 8) {
                    rawCandidates.add(compact)
                }
            }

            // B. 逐行提取（常规行内模式以及动态去混淆模式）
            for (line in wholeText.lines()) {
                val lineTrimmed = line.trim()
                if (lineTrimmed.length < 8) continue

                var processedLine = BRACKET_NOISE_REGEX.replace(lineTrimmed, "")
                for (noise in dynamicNoises) {
                    processedLine = processedLine.replace(noise, "")
                }

                for (match in CANDIDATE_REGEX.findAll(processedLine)) {
                    val raw = match.value
                    if (raw.startsWith("http", ignoreCase = true) || raw.all { it.isDigit() }) continue
                    rawCandidates.add(raw)
                }

                // URL 编码候选识别
                val urlEncodedRegex = Regex("(?:%[0-9a-fA-F]{2}){2,}")
                urlEncodedRegex.findAll(processedLine).forEach { match ->
                    val raw = match.value
                    val decoded = runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8.name()) }.getOrNull()
                    if (decoded != null && decoded != raw && isHumanReadableStrict(decoded)) {
                        val score = evaluatePlainText(decoded, hasContextHint, raw.length)
                        if (score >= 40) {
                            results.add(
                                DecodedResult(
                                    rawMatched = raw,
                                    cleanedBase64 = raw,
                                    plainText = decoded,
                                    confidence = score,
                                    method = "URL解码",
                                    postNumber = post.postNumber,
                                )
                            )
                        }
                    }
                }
            }

            // 对所有 Base64 候选字串进行严格 UTF-8 解密与打分
            for (raw in rawCandidates) {
                val cleaned = raw.replace(Regex("[^A-Za-z0-9+/=_-]"), "")
                if (cleaned.length < 8) continue

                // 纯 Hex 校验，若是纯 Hex 且较长，优先尝试 Hex 还原
                if (cleaned.length >= 16 && cleaned.length % 2 == 0 &&
                    cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                    val hexBytes = runCatching {
                        ByteArray(cleaned.length / 2) { i ->
                            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                        }
                    }.getOrNull()
                    if (hexBytes != null) {
                        val decodedHex = decodeUtf8Strict(hexBytes)
                        if (decodedHex != null && isHumanReadableStrict(decodedHex)) {
                            val score = evaluatePlainText(decodedHex, hasContextHint, cleaned.length)
                            if (score >= 40) {
                                results.add(
                                    DecodedResult(
                                        rawMatched = raw,
                                        cleanedBase64 = cleaned,
                                        plainText = decodedHex,
                                        confidence = score,
                                        method = "Hex",
                                        postNumber = post.postNumber,
                                    )
                                )
                                continue
                            }
                        }
                    }
                }

                val plainText = tryStrictDecodeBase64(cleaned) ?: continue
                val score = evaluatePlainText(plainText, hasContextHint, cleaned.length)
                if (score >= 40) {
                    results.add(
                        DecodedResult(
                            rawMatched = raw,
                            cleanedBase64 = cleaned,
                            plainText = plainText,
                            confidence = score,
                            method = if (raw != cleaned) "Base64 (去混淆)" else "Base64",
                            postNumber = post.postNumber,
                        )
                    )
                }
            }
        }

        return results.distinctBy { it.plainText }
    }

    private fun tryStrictDecodeBase64(input: String): String? {
        var normalized = input.replace('-', '+').replace('_', '/').trimEnd('=')
        if (normalized.length % 4 == 1) return null
        while (normalized.length % 4 != 0) {
            normalized += "="
        }

        val decodedBytes = try {
            android.util.Base64.decode(normalized, android.util.Base64.DEFAULT)
        } catch (_: Exception) {
            return null
        }
        if (decodedBytes.size < 4) return null

        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)

        val decodedStr = try {
            decoder.decode(ByteBuffer.wrap(decodedBytes)).toString().trim()
        } catch (_: Exception) {
            return null
        }

        if (decodedStr.any { (it.code < 0x20 && it != '\n' && it != '\r' && it != '\t') || it.code == 0x7F }) {
            return null
        }
        if (decodedStr == input) return null

        return decodedStr
    }

    private fun isHumanReadableStrict(text: String): Boolean {
        if (text.isBlank() || text.contains('\uFFFD')) return false
        return !text.any { (it.code < 0x20 && it != '\n' && it != '\r' && it != '\t') || it.code == 0x7F }
    }

    fun evaluatePlainText(plain: String, hasContextHint: Boolean, cipherLength: Int = 0): Int {
        var score = 0
        if (HIGH_VALUE_PREFIX.containsMatchIn(plain)) score += 80
        if (COMMON_NETDISK_REGEX.containsMatchIn(plain)) score += 60
        if (COMMON_HANZI_REGEX.containsMatchIn(plain)) score += 50
        if (hasContextHint) score += 35

        // 识别常见 Token、API Key、JSON、账号密码等凭据特征
        val isJson = (plain.startsWith("{") && plain.endsWith("}")) || (plain.startsWith("[") && plain.endsWith("]"))
        if (isJson) score += 60

        val tokenPattern = Regex("""(?i)\b(sk-[a-zA-Z0-9]{20,}|gh[pousr]_[a-zA-Z0-9]{20,}|ey[A-Za-z0-9_-]{10,}|[a-zA-Z0-9_-]{16,}:[a-zA-Z0-9_-]+|bearer\s+|clinepass|[a-f0-9]{32,64})""")
        if (tokenPattern.containsMatchIn(plain)) score += 60

        val keyValuePattern = Regex("""(?i)\b(key|token|password|pass|secret|code|auth|cookie|session)[=:][^\s]{3,}""")
        if (keyValuePattern.containsMatchIn(plain)) score += 50

        val domainPattern = Regex("""(?i)\b[a-z0-9-]+\.(com|cn|org|net|io|me|cc|top|xyz|do)\b""")
        if (domainPattern.containsMatchIn(plain)) score += 50

        val readableCount = plain.count {
            it.isLetterOrDigit() || it in '\u4e00'..'\u9fa5' || it in ":/?.=&_-+~#%@!$,;\"'{}[]()<>"
        }
        val readableRatio = readableCount.toFloat() / plain.length

        // 可读性与密文长度加分：
        // 只要解码后为纯有效可读文本（>=85%且无控制字符），长度达标即赋予基础置信度
        if (readableRatio >= 0.85f && plain.length >= 6) {
            score += 40
            if (cipherLength >= 16 || plain.length >= 12) {
                score += 25
            }
        } else if (readableRatio < 0.65f) {
            score -= 50
        }

        return score
    }
}

private fun decodeUtf8Strict(bytes: ByteArray): String? = runCatching {
    val decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    decoder.decode(ByteBuffer.wrap(bytes)).toString()
}.getOrNull()

private fun isHumanReadable(text: String): Boolean {
    if (text.isBlank() || text.contains('\uFFFD')) return false
    var printable = 0
    for (ch in text) {
        if (ch == '\n' || ch == '\r' || ch == '\t') {
            printable++
        } else {
            val type = Character.getType(ch)
            if (type != Character.CONTROL.toInt() && type != Character.SURROGATE.toInt() && type != Character.UNASSIGNED.toInt()) {
                printable++
            }
        }
    }
    return (printable.toFloat() / text.length) >= 0.85f
}

private fun decodeCandidates(source: String): List<Pair<String, String>> {
    if (source.isBlank()) return emptyList()
    val results = mutableListOf<Pair<String, String>>()
    val compact = source.filterNot(Char::isWhitespace)

    // 1. 标准 Base64
    runCatching {
        val bytes = android.util.Base64.decode(compact, android.util.Base64.DEFAULT)
        decodeUtf8Strict(bytes)
    }.getOrNull()?.takeIf { it != null && isHumanReadable(it) && it != source }?.let { results += "Base64" to it }

    // 2. 剥离中文和括号后的 Base64
    val cleaned = PostCryptoScanner.stripBracketsAndNoise(compact)
    if (cleaned != compact && cleaned.length >= 8) {
        runCatching {
            var norm = cleaned.replace('-', '+').replace('_', '/').trimEnd('=')
            while (norm.length % 4 != 0) norm += "="
            val bytes = android.util.Base64.decode(norm, android.util.Base64.DEFAULT)
            decodeUtf8Strict(bytes)
        }.getOrNull()?.takeIf { it != null && isHumanReadable(it) && it != source }?.let {
            results += "Base64 (剥离干扰后)" to it
        }
    }

    // 3. URL 编码
    runCatching { URLDecoder.decode(source, StandardCharsets.UTF_8.name()) }
        .getOrNull()?.takeIf { isHumanReadable(it) && it != source }?.let { results += "URL解码" to it }

    // 4. Hex
    val hex = compact.removePrefix("0x").removePrefix("0X").replace(":", "").replace("-", "")
    if (hex.length >= 8 && hex.length % 2 == 0 && hex.matches(Regex("[0-9a-fA-F]+"))) {
        runCatching {
            val bytes = ByteArray(hex.length / 2) { index -> hex.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
            decodeUtf8Strict(bytes)
        }.getOrNull()?.takeIf { it != null && isHumanReadable(it) }?.let { results += "Hex" to it }
    }

    // 5. Unicode
    val unicodePattern = Regex("\\\\u([0-9a-fA-F]{4})")
    val unicodeDecoded = unicodePattern.replace(source) { match -> match.groupValues[1].toInt(16).toChar().toString() }
    if (unicodeDecoded != source && isHumanReadable(unicodeDecoded)) {
        results += "Unicode" to unicodeDecoded
    }

    return results.distinctBy { it.second }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun DecryptBottomSheet(
    selectedText: String? = null,
    scannedResults: List<DecodedResult> = emptyList(),
    onOpenUrl: (String) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var selectedScannedIndex by remember(scannedResults) {
        mutableIntStateOf(0)
    }

    var source by remember(selectedText, scannedResults) {
        mutableStateOf(
            selectedText?.takeIf { it.isNotBlank() }
                ?: scannedResults.getOrNull(selectedScannedIndex)?.rawMatched.orEmpty()
        )
    }
    var noise by remember { mutableStateOf("") }
    var showWorkbench by remember(scannedResults, selectedText) {
        mutableStateOf(scannedResults.isEmpty() || !selectedText.isNullOrBlank())
    }

    val manualResults = remember(source) { decodeCandidates(source) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = IosTheme.colors.card,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 380.dp, max = 720.dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("文本解码", style = IosTheme.type.headline)
                    if (scannedResults.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(IosTheme.colors.accent.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "发现 ${scannedResults.size} 处",
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭", color = IosTheme.colors.secondaryLabel)
                }
            }

            if (scannedResults.isNotEmpty()) {
                if (scannedResults.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        scannedResults.forEachIndexed { index, res ->
                            val isSelected = index == selectedScannedIndex
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (isSelected) IosTheme.colors.accent.copy(alpha = 0.18f)
                                        else IosTheme.colors.fieldBackground
                                    )
                                    .border(
                                        1.dp,
                                        if (isSelected) IosTheme.colors.accent else Color.Transparent,
                                        RoundedCornerShape(16.dp)
                                    )
                                    .clickable {
                                        selectedScannedIndex = index
                                        source = res.rawMatched
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    "第 ${res.postNumber} 楼 (${res.confidence}分)",
                                    style = IosTheme.type.caption,
                                    color = if (isSelected) IosTheme.colors.accent else IosTheme.colors.label,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }

                val currentScanned = scannedResults.getOrNull(selectedScannedIndex) ?: scannedResults.first()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                currentScanned.method,
                                style = IosTheme.type.subheadline,
                                fontWeight = FontWeight.Bold,
                                color = IosTheme.colors.accent
                            )
                            Text(
                                "· 第 ${currentScanned.postNumber} 楼 · 置信度 ${currentScanned.confidence}%",
                                style = IosTheme.type.caption,
                                color = IosTheme.colors.secondaryLabel
                            )
                        }
                    }

                    SelectionContainer {
                        Text(
                            text = currentScanned.plainText,
                            style = IosTheme.type.body,
                            color = IosTheme.colors.label,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(currentScanned.plainText))
                                Toast.makeText(context, "已复制明文", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("复制明文", color = IosTheme.colors.accent)
                        }

                        val plainTrimmed = currentScanned.plainText.trim()
                        if (plainTrimmed.startsWith("http://", ignoreCase = true) || plainTrimmed.startsWith("https://", ignoreCase = true)) {
                            TextButton(
                                onClick = { onOpenUrl(plainTrimmed) }
                            ) {
                                Text("打开网页", color = IosTheme.colors.accent, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (plainTrimmed.startsWith("magnet:?xt=", ignoreCase = true)) {
                            TextButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(plainTrimmed))
                                    Toast.makeText(context, "已复制磁力链", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("复制磁链", color = IosTheme.colors.accent)
                            }
                        }

                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            source = currentScanned.rawMatched
                            showWorkbench = true
                        }) {
                            Text("填入工作台", style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showWorkbench = !showWorkbench }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "手动解码工作台 / 划词分析",
                    style = IosTheme.type.subheadline,
                    color = IosTheme.colors.secondaryLabel,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    if (showWorkbench) "收起 ▴" else "展开 ▾",
                    style = IosTheme.type.caption,
                    color = IosTheme.colors.accent
                )
            }

            if (showWorkbench) {
                OutlinedTextField(
                    value = source,
                    onValueChange = { source = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("待测文本") },
                    minLines = 2,
                    maxLines = 5,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(onClick = {
                        val clip = clipboard.getText()?.text?.trim().orEmpty()
                        if (clip.isNotBlank()) {
                            source = clip
                            Toast.makeText(context, "已粘贴剪贴板", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("粘贴剪贴板") }

                    TextButton(onClick = { source = source.filterNot(Char::isWhitespace) }) { Text("去空格换行") }

                    TextButton(onClick = {
                        source = PostCryptoScanner.stripBracketsAndNoise(source)
                    }) { Text("剥离中文与括号") }

                    TextButton(
                        enabled = noise.isNotEmpty(),
                        onClick = { source = source.replace(noise, "") },
                    ) { Text("剔除指定词") }
                }

                OutlinedTextField(
                    value = noise,
                    onValueChange = { noise = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("待剔除的干扰文本 (例如 666 或 abc)") },
                    singleLine = true,
                )

                if (manualResults.isEmpty() && source.isNotBlank()) {
                    Text("暂未识别出有效明文", style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                }

                manualResults.forEach { (method, value) ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(IosTheme.colors.fieldBackground)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(method, style = IosTheme.type.subheadline, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            val valTrimmed = value.trim()
                            if (valTrimmed.startsWith("http://", ignoreCase = true) || valTrimmed.startsWith("https://", ignoreCase = true)) {
                                TextButton(onClick = { onOpenUrl(valTrimmed) }) { Text("打开网页") }
                            }
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(value))
                                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                            }) { Text("复制") }
                        }
                        SelectionContainer {
                            Text(value, style = IosTheme.type.footnote, color = IosTheme.colors.secondaryLabel)
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageViewer(
    images: List<ImageViewerItem>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit,
) {
    if (images.isEmpty()) {
        onDismiss()
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, images.size - 1),
        pageCount = { images.size }
    )
    val dismissOffsetY = remember { Animatable(0f) }
    var isCurrentZoomed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    // 页面切走时，重置当前缩放状态为 false，保证新页面可以正常横滑
    LaunchedEffect(pagerState.currentPage) {
        isCurrentZoomed = false
    }

    FullscreenDialog(
        onDismissRequest = onDismiss,
        darkSystemBars = true,
    ) {
        val view = LocalView.current
        SideEffect {
            val win = (view.parent as? DialogWindowProvider)?.window
            win?.let {
                it.setWindowAnimations(0)
                it.attributes = it.attributes.apply { windowAnimations = 0 }
                it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                it.statusBarColor = android.graphics.Color.TRANSPARENT
                it.navigationBarColor = android.graphics.Color.TRANSPARENT
                it.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            }
        }

        val enterAnim = remember {
            MutableTransitionState(false).apply { targetState = true }
        }
        AnimatedVisibility(
            visibleState = enterAnim,
            enter = fadeIn(animationSpec = tween(120)),
            exit = fadeOut(animationSpec = tween(100)),
        ) {
            val maxDismissDragPx = with(LocalDensity.current) { 320.dp.toPx() }
            val dismissProgress = (dismissOffsetY.value / maxDismissDragPx).coerceIn(0f, 1f)
            val bgAlpha = (1f - dismissProgress * 0.85f).coerceIn(0f, 1f)
            val uiAlpha = (1f - dismissProgress * 1.5f).coerceIn(0f, 1f)

            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = bgAlpha)),
            ) {
                // 图片范围同时避让系统栏与横屏挖孔，背景仍铺满窗口。
                Box(
                    Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .graphicsLayer {
                            translationY = dismissOffsetY.value
                        }
                ) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !isCurrentZoomed,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        val item = images[page]
                        val isPageActive = pagerState.currentPage == page
                        ImageViewerPage(
                            item = item,
                            isActive = isPageActive,
                            onZoomChanged = { zoomed ->
                                if (isPageActive) {
                                    isCurrentZoomed = zoomed
                                }
                            },
                            dismissOffsetY = dismissOffsetY,
                            onDismiss = onDismiss,
                        )
                    }
                }

                // 顶部居中多图页码指示器（仅在同一楼层有多张图时展示，微信同款简约胶囊）
                if (images.size > 1) {
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .zIndex(10f)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(top = 16.dp)
                            .graphicsLayer { alpha = uiAlpha },
                    ) {
                        Text(
                            text = "${pagerState.currentPage + 1} / ${images.size}",
                            color = Color.White,
                            style = IosTheme.type.footnote.copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.45f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }

                // 顶部右侧：保存与关闭
                Row(
                    Modifier
                        .align(Alignment.TopEnd)
                        .zIndex(10f)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .graphicsLayer { alpha = uiAlpha },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val currentItem = images.getOrNull(pagerState.currentPage) ?: images.first()
                    Text(
                        text = if (saving) "保存中…" else "保存",
                        color = Color.White,
                        style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.38f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                            .clickable(enabled = !saving) {
                                saving = true
                                scope.launch {
                                    val saveCandidates = buildViewerOriginalCandidates(currentItem)
                                    var msg = "保存失败"
                                    for (candidateUrl in saveCandidates) {
                                        msg = saveMediaToPublicStorage(
                                            context = context,
                                            url = candidateUrl,
                                            suggestedName = null,
                                            asImage = true,
                                        )
                                        if (!msg.startsWith("保存失败")) break
                                    }
                                    // 若大图所有候选地址均下载保存失败，且存在未尝试过的预览图，自动降级保存当前预览图
                                    if (msg.startsWith("保存失败") &&
                                        !currentItem.previewUrl.isNullOrBlank() &&
                                        currentItem.previewUrl !in saveCandidates
                                    ) {
                                        msg = saveMediaToPublicStorage(
                                            context = context,
                                            url = currentItem.previewUrl,
                                            suggestedName = null,
                                            asImage = true,
                                        )
                                    }
                                    saving = false
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Text(
                        text = "关闭",
                        color = Color.White,
                        style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.38f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ImageViewer(
    url: String,
    previewUrl: String? = null,
    onDismiss: () -> Unit,
) = ImageViewer(
    images = listOf(ImageViewerItem(url = url, previewUrl = previewUrl)),
    initialIndex = 0,
    onDismiss = onDismiss,
)

private const val HD_VIEWPORT_MAX_DECODE_DIM = 3072
private const val HD_VIEWPORT_MAX_DECODE_PIXELS = 8_000_000L
private val OPTIMIZED_SIZE_SUFFIX_REGEX = Regex("_\\d+_\\d+x\\d+(?=\\.[a-zA-Z0-9]+$)")

/**
 * 构造查看大图/保存原图的多路有序候选地址（对齐 Fluxdo 原图策略并兼容历史错误 CDN 缓存链接）：
 * 1. 把误写的 `cdn.ldstatic.com/uploads/default/...` 纠偏回源站 `linux.do`；
 * 2. 若站点同时配了 `s3CdnUrl`，互为兜底生成 `s3Cdn/original/...` 与 `linux.do/uploads/default/original/...`；
 * 3. 从 `/optimized/..._2_WxH.ext` 预览图反推 `/original/....ext`。
 */
private fun buildViewerOriginalCandidates(item: ImageViewerItem): List<String> {
    val primary = item.url.trim()
    if (primary.isBlank()) {
        return listOfNotNull(item.previewUrl?.trim()?.takeIf { it.isNotBlank() })
    }
    if (!primary.startsWith("http://", ignoreCase = true) && !primary.startsWith("https://", ignoreCase = true)) {
        return listOf(primary)
    }
    val primaryHttp = primary.toHttpUrlOrNull()
    val cdnHost = (Config.cdnUrl ?: Config.DEFAULT_CDN_URL).toHttpUrlOrNull()?.host
    val s3Cdn = Config.s3CdnUrl?.trimEnd('/')?.takeIf { it.startsWith("https://", ignoreCase = true) }
    val s3CdnHost = s3Cdn?.toHttpUrlOrNull()?.host

    fun normalizeLegacyCdnUpload(rawUrl: String): String {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return rawUrl
        return if (cdnHost != null &&
            parsed.host.equals(cdnHost, ignoreCase = true) &&
            parsed.encodedPath.startsWith("/uploads/default/")
        ) {
            parsed.newBuilder()
                .scheme("https")
                .host(Config.HOST)
                .port(443)
                .build()
                .toString()
        } else {
            rawUrl
        }
    }

    val normalizedPrimary = normalizeLegacyCdnUpload(primary)
    val normalizedHttp = normalizedPrimary.toHttpUrlOrNull()
    val s3FromOriginal = if (s3Cdn != null &&
        normalizedHttp != null &&
        normalizedHttp.host.equals(Config.HOST, ignoreCase = true) &&
        normalizedHttp.encodedPath.startsWith("/uploads/default/original/")
    ) {
        val subPath = normalizedHttp.encodedPath.removePrefix("/uploads/default")
        val query = normalizedHttp.encodedQuery?.let { "?$it" }.orEmpty()
        "$s3Cdn$subPath$query"
    } else null

    val previewTrimmed = item.previewUrl?.trim()?.takeIf { it.isNotBlank() }
    val previewHttp = previewTrimmed?.toHttpUrlOrNull()
    val previewOnS3Cdn = previewHttp != null && s3CdnHost != null && previewHttp.host.equals(s3CdnHost, ignoreCase = true)
    val derivedFromPreview = if (previewTrimmed != null && previewTrimmed.contains("/optimized/")) {
        val candidate = previewTrimmed
            .replaceFirst("/optimized/", "/original/")
            .replace(OPTIMIZED_SIZE_SUFFIX_REGEX, "")
        if (candidate != previewTrimmed) normalizeLegacyCdnUpload(candidate) else null
    } else null

    return buildList {
        if (s3FromOriginal != null && previewOnS3Cdn) {
            add(s3FromOriginal)
            add(normalizedPrimary)
        } else {
            add(normalizedPrimary)
            if (s3FromOriginal != null) add(s3FromOriginal)
        }
        if (derivedFromPreview != null) add(derivedFromPreview)
        add(primary)
    }.distinct()
}

private fun needsHighResModernDecode(url: String): Boolean {
    val clean = url.substringBefore('?').substringBefore('#')
    val lastSegment = clean.substringAfterLast('/')
    val ext = if ('.' in lastSegment) lastSegment.substringAfterLast('.').lowercase() else ""
    return ext in setOf("avif", "heic", "heif") ||
        ext.isEmpty() ||
        ext !in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "ico")
}

private fun formatViewerImageError(error: Throwable?): String = when (error) {
    is org.linuxdo.android.net.RustImageHttpException -> "服务器返回 HTTP ${error.statusCode}"
    is coil.network.HttpException -> "服务器返回 HTTP ${error.response.code}"
    is SiteImageGateInterceptor.ThrottledException -> error.message?.takeIf { it.isNotBlank() } ?: "请求暂时受限"
    is java.net.SocketTimeoutException -> "加载超时，请检查网络"
    is java.io.IOException -> "网络连接异常"
    else -> error?.message?.takeIf { it.isNotBlank() && it.length <= 42 } ?: "图片解码或加载失败"
}

private data class HdRegionTile(
    val bitmap: ImageBitmap,
    val srcRect: android.graphics.Rect,
    val sampleSize: Int,
)

/**
 * 原生无损区域解码封装：将 Coil 磁盘原图交给 Android BitmapRegionDecoder 按可见视口切片解码，
 * 避免整张超长/超大图直接塞进纹理内存触发模糊降采样、OOM 或黑屏。
 */
private class HdRegionImageSource(
    private val decoder: BitmapRegionDecoder,
    private val rawWidth: Int,
    private val rawHeight: Int,
    private val rotationDegrees: Int,
) {
    val displayWidth: Int = if (rotationDegrees == 90 || rotationDegrees == 270) rawHeight else rawWidth
    val displayHeight: Int = if (rotationDegrees == 90 || rotationDegrees == 270) rawWidth else rawHeight

    private val lock = Any()
    @Volatile private var recycled = false

    fun decodeViewportTile(displayRect: android.graphics.Rect, sampleSize: Int): HdRegionTile? {
        val left = displayRect.left.coerceIn(0, displayWidth)
        val top = displayRect.top.coerceIn(0, displayHeight)
        val right = displayRect.right.coerceIn(left, displayWidth)
        val bottom = displayRect.bottom.coerceIn(top, displayHeight)
        if (right - left < 2 || bottom - top < 2) return null

        val rawRect = when (rotationDegrees) {
            90 -> android.graphics.Rect(top, rawHeight - right, bottom, rawHeight - left)
            180 -> android.graphics.Rect(rawWidth - right, rawHeight - bottom, rawWidth - left, rawHeight - top)
            270 -> android.graphics.Rect(rawWidth - bottom, left, rawWidth - top, right)
            else -> android.graphics.Rect(left, top, right, bottom)
        }
        rawRect.left = rawRect.left.coerceIn(0, rawWidth)
        rawRect.top = rawRect.top.coerceIn(0, rawHeight)
        rawRect.right = rawRect.right.coerceIn(rawRect.left, rawWidth)
        rawRect.bottom = rawRect.bottom.coerceIn(rawRect.top, rawHeight)
        if (rawRect.width() < 2 || rawRect.height() < 2) return null

        val effectiveSample = sampleSize.coerceAtLeast(1)
        val options = BitmapFactory.Options().apply {
            inSampleSize = effectiveSample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = synchronized(lock) {
            if (recycled) null else runCatching { decoder.decodeRegion(rawRect, options) }.getOrNull()
        } ?: return null

        val finalBitmap = if (rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            val rotated = runCatching {
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            }.getOrNull()
            if (rotated != null && rotated !== decoded) {
                decoded.recycle()
                rotated
            } else {
                decoded
            }
        } else {
            decoded
        }
        return HdRegionTile(
            bitmap = finalBitmap.asImageBitmap(),
            srcRect = android.graphics.Rect(left, top, right, bottom),
            sampleSize = effectiveSample,
        )
    }

    fun close() {
        synchronized(lock) {
            if (recycled) return
            recycled = true
            runCatching { decoder.recycle() }
        }
    }
}

private fun exifOrientationToDegrees(orientation: Int): Int? = when (orientation) {
    ExifInterface.ORIENTATION_NORMAL, ExifInterface.ORIENTATION_UNDEFINED -> 0
    ExifInterface.ORIENTATION_ROTATE_90 -> 90
    ExifInterface.ORIENTATION_ROTATE_180 -> 180
    ExifInterface.ORIENTATION_ROTATE_270 -> 270
    else -> null
}

private fun createRegionDecoderFromPfd(pfd: ParcelFileDescriptor): BitmapRegionDecoder? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        BitmapRegionDecoder.newInstance(pfd)
    } else {
        @Suppress("DEPRECATION")
        BitmapRegionDecoder.newInstance(pfd.fileDescriptor, false)
    }
}.getOrNull()

private fun openRegionSourceFromFile(file: File): HdRegionImageSource? {
    if (!file.isFile || file.length() <= 0L) return null
    val orientation = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val rotation = exifOrientationToDegrees(orientation) ?: return null
    val decoder = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
        createRegionDecoderFromPfd(pfd)
    } ?: return null
    if (decoder.width <= 0 || decoder.height <= 0) {
        runCatching { decoder.recycle() }
        return null
    }
    return HdRegionImageSource(decoder, decoder.width, decoder.height, rotation)
}

@OptIn(coil.annotation.ExperimentalCoilApi::class)
private suspend fun openHdRegionImageSource(
    context: Context,
    url: String,
    diskCacheKey: String?,
): HdRegionImageSource? = withContext(Dispatchers.IO) {
    if (url.startsWith("content://")) {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return@withContext null
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val rotation = exifOrientationToDegrees(orientation) ?: return@withContext null
        val decoder = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                createRegionDecoderFromPfd(pfd)
            }
        }.getOrNull() ?: return@withContext null
        if (decoder.width <= 0 || decoder.height <= 0) {
            runCatching { decoder.recycle() }
            return@withContext null
        }
        return@withContext HdRegionImageSource(decoder, decoder.width, decoder.height, rotation)
    }
    if (url.startsWith("file://")) {
        val path = runCatching { Uri.parse(url).path }.getOrNull()?.takeIf { it.isNotBlank() } ?: return@withContext null
        return@withContext openRegionSourceFromFile(File(path))
    }
    val directFile = File(url)
    if (directFile.isFile) {
        return@withContext openRegionSourceFromFile(directFile)
    }

    val cache = context.imageLoader.diskCache ?: return@withContext null
    fun tryFromCache(keys: List<String>): HdRegionImageSource? {
        for (key in keys) {
            val source = runCatching {
                cache.openSnapshot(key)?.use { snapshot ->
                    openRegionSourceFromFile(snapshot.data.toFile())
                }
            }.getOrNull()
            if (source != null) return source
        }
        return null
    }

    val initialKeys = listOfNotNull(diskCacheKey, url).distinct()
    tryFromCache(initialKeys)?.let { return@withContext it }

    // 内存缓存直出时可能尚未回落磁盘Key，跳过内存缓存拉取一次确保原始字节落盘。
    val result = runCatching {
        context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(url)
                .addHeader(SiteImageGateInterceptor.EXPLICIT_IMAGE_HEADER, "1")
                .size(64, 64)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .build(),
        )
    }.getOrNull()
    val refreshedKey = (result as? coil.request.SuccessResult)?.diskCacheKey
    val fallbackKeys = listOfNotNull(refreshedKey, diskCacheKey, url).distinct()
    tryFromCache(fallbackKeys)
}

@Composable
private fun ViewerCircularProgressRing(
    downloadedBytes: Long,
    totalBytes: Long,
    modifier: Modifier = Modifier,
) {
    val isDeterminate = totalBytes > 0L
    Box(
        modifier = modifier
            .size(58.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.62f))
            .border(0.75.dp, Color.White.copy(alpha = 0.24f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (isDeterminate) {
            val targetFraction = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            val animatedFraction by animateFloatAsState(
                targetValue = targetFraction,
                animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
                label = "viewerProgressFraction",
            )
            Canvas(Modifier.size(42.dp)) {
                val strokePx = 3.dp.toPx()
                val half = strokePx / 2f
                val arcSize = androidx.compose.ui.geometry.Size(size.width - strokePx, size.height - strokePx)
                drawArc(
                    color = Color.White.copy(alpha = 0.22f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(half, half),
                    size = arcSize,
                    style = Stroke(width = strokePx),
                )
                if (animatedFraction > 0f) {
                    drawArc(
                        color = Color.White,
                        startAngle = -90f,
                        sweepAngle = (animatedFraction * 360f).coerceAtLeast(8f),
                        useCenter = false,
                        topLeft = Offset(half, half),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                text = "${(animatedFraction * 100f).roundToInt().coerceIn(0, 100)}%",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        } else {
            val spinAngle by rememberInfiniteTransition(label = "viewerProgressSpin").animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(durationMillis = 950, easing = LinearEasing)),
                label = "spinAngle",
            )
            Canvas(Modifier.size(42.dp)) {
                val strokePx = 3.dp.toPx()
                val half = strokePx / 2f
                val arcSize = androidx.compose.ui.geometry.Size(size.width - strokePx, size.height - strokePx)
                drawArc(
                    color = Color.White.copy(alpha = 0.22f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(half, half),
                    size = arcSize,
                    style = Stroke(width = strokePx),
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.92f),
                    startAngle = spinAngle - 90f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(half, half),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
            if (downloadedBytes >= 1024L) {
                val sizeLabel = if (downloadedBytes >= 1024L * 1024L) {
                    String.format(java.util.Locale.US, "%.1fM", downloadedBytes / (1024f * 1024f))
                } else {
                    "${downloadedBytes / 1024L}K"
                }
                Text(
                    text = sizeLabel,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ImageViewerPage(
    item: ImageViewerItem,
    isActive: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    dismissOffsetY: Animatable<Float, AnimationVector1D>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var zoom by remember(item.url) { mutableFloatStateOf(1f) }
    var panOffset by remember(item.url) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var animJob by remember(item.url) { mutableStateOf<Job?>(null) }
    var reloadTrigger by remember(item.url) { mutableIntStateOf(0) }
    var showSpinner by remember(item.url, reloadTrigger) { mutableStateOf(false) }

    val candidates = remember(item.url, item.previewUrl) { buildViewerOriginalCandidates(item) }
    var candidateIndex by remember(item.url, reloadTrigger) { mutableIntStateOf(0) }
    var transientRetryCount by remember(item.url, reloadTrigger) { mutableIntStateOf(0) }
    var originalLoading by remember(item.url, reloadTrigger) { mutableStateOf(true) }
    var originalLoaded by remember(item.url, reloadTrigger) { mutableStateOf(false) }
    var originalLoadFailed by remember(item.url, reloadTrigger) { mutableStateOf(false) }
    var lastErrorSummary by remember(item.url, reloadTrigger) { mutableStateOf<String?>(null) }
    var dismissedErrorOverlay by remember(item.url, reloadTrigger) { mutableStateOf(false) }
    var originalDrawableSize by remember(item.url, reloadTrigger) { mutableStateOf(IntSize.Zero) }
    var originalDiskCacheKey by remember(item.url, reloadTrigger) { mutableStateOf<String?>(null) }
    var isAnimatedDrawable by remember(item.url, reloadTrigger) { mutableStateOf(false) }
    var hdSource by remember(item.url, reloadTrigger) { mutableStateOf<HdRegionImageSource?>(null) }
    var activeTile by remember(item.url, reloadTrigger) { mutableStateOf<HdRegionTile?>(null) }
    var userInteracted by remember(item.url) { mutableStateOf(false) }
    var longImageInitialized by remember(item.url) { mutableStateOf(false) }

    val activeUrl = candidates.getOrElse(candidateIndex) { item.url }
    val requestRetryTag = "$reloadTrigger:$candidateIndex:$transientRetryCount"
    val downloadProgressFlow = remember(activeUrl, requestRetryTag) {
        kotlinx.coroutines.flow.MutableStateFlow<Pair<Long, Long>?>(null)
    }
    val downloadProgress by downloadProgressFlow.collectAsState()
    val viewerLongPx = remember(context) {
        val dm = context.resources.displayMetrics
        val cap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 6144 else 4096
        (max(dm.widthPixels, dm.heightPixels) * 3).coerceIn(3072, cap)
    }

    val effectiveImgSize = remember(hdSource, originalDrawableSize) {
        hdSource?.let { IntSize(it.displayWidth, it.displayHeight) }
            ?: originalDrawableSize
    }
    val fitScale = remember(containerSize, effectiveImgSize) {
        if (containerSize.width > 0 && containerSize.height > 0 &&
            effectiveImgSize.width > 0 && effectiveImgSize.height > 0
        ) {
            min(
                containerSize.width.toFloat() / effectiveImgSize.width.toFloat(),
                containerSize.height.toFloat() / effectiveImgSize.height.toFloat(),
            )
        } else 1f
    }
    val fitDisplayW = effectiveImgSize.width * fitScale
    val fitDisplayH = effectiveImgSize.height * fitScale
    val fillWidthZoom = remember(containerSize, fitDisplayW) {
        if (containerSize.width > 0 && fitDisplayW > 0f) {
            (containerSize.width.toFloat() / fitDisplayW).coerceAtLeast(1f)
        } else 1f
    }
    val isLongPortrait = remember(effectiveImgSize, fillWidthZoom) {
        effectiveImgSize.width >= 320 && effectiveImgSize.height > 0 &&
            (effectiveImgSize.height.toFloat() / effectiveImgSize.width.toFloat()) >= 2.2f &&
            fillWidthZoom >= 1.35f
    }
    val maxZoom = remember(fillWidthZoom) {
        maxOf(6f, fillWidthZoom * 3.5f).coerceAtMost(24f)
    }

    fun maxPanXFor(z: Float): Float =
        if (containerSize.width > 0 && fitDisplayW > 0f) {
            ((fitDisplayW * z - containerSize.width.toFloat()) / 2f).coerceAtLeast(0f)
        } else if (containerSize.width > 0) {
            ((z - 1f) * containerSize.width.toFloat() / 2f).coerceAtLeast(0f)
        } else 0f

    fun maxPanYFor(z: Float): Float =
        if (containerSize.height > 0 && fitDisplayH > 0f) {
            ((fitDisplayH * z - containerSize.height.toFloat()) / 2f).coerceAtLeast(0f)
        } else if (containerSize.height > 0) {
            ((z - 1f) * containerSize.height.toFloat() / 2f).coerceAtLeast(0f)
        } else 0f

    LaunchedEffect(isActive) {
        if (!isActive) {
            animJob?.cancel()
            zoom = 1f
            panOffset = Offset.Zero
            userInteracted = false
            longImageInitialized = false
            activeTile = null
            onZoomChanged(false)
        }
    }

    // 仅在真正出现横向溢出时拦截 HorizontalPager 横滑；长图满宽阅读态下仍可直接左右滑切换多图。
    LaunchedEffect(isActive, zoom, fitDisplayW, containerSize) {
        if (isActive) {
            onZoomChanged(maxPanXFor(zoom) > 4f)
        }
    }

    // 竖屏长截图首次打开时自动铺满屏宽并置顶对齐，开屏即清晰可读。
    LaunchedEffect(isActive, isLongPortrait, fillWidthZoom, containerSize, fitDisplayH) {
        if (isActive && isLongPortrait && !longImageInitialized && !userInteracted &&
            containerSize.width > 0 && containerSize.height > 0 && fitDisplayH > 0f
        ) {
            longImageInitialized = true
            val initialZoom = fillWidthZoom.coerceIn(1f, maxZoom)
            zoom = initialZoom
            panOffset = Offset(0f, maxPanYFor(initialZoom))
        }
    }

    LaunchedEffect(item.url, reloadTrigger) {
        delay(200)
        showSpinner = true
    }

    // 当前活跃页拿到原图后，按需打开原生 BitmapRegionDecoder（释放旧实例，切页自动回收）。
    DisposableEffect(item.url, reloadTrigger, isActive) {
        onDispose {
            activeTile = null
            hdSource?.close()
            hdSource = null
        }
    }

    LaunchedEffect(activeUrl, reloadTrigger, isActive, originalLoaded, isAnimatedDrawable, originalDiskCacheKey, originalDrawableSize) {
        if (!isActive || !originalLoaded || isAnimatedDrawable) {
            activeTile = null
            hdSource?.close()
            hdSource = null
            return@LaunchedEffect
        }
        val opened = openHdRegionImageSource(context, activeUrl, originalDiskCacheKey) ?: return@LaunchedEffect
        val needsTiling = opened.displayWidth > originalDrawableSize.width * 1.12f ||
            opened.displayHeight > originalDrawableSize.height * 1.12f ||
            max(opened.displayWidth, opened.displayHeight) > 2048 ||
            (opened.displayWidth > 0 && opened.displayHeight.toFloat() / opened.displayWidth.toFloat() >= 2.2f)
        if (!needsTiling) {
            opened.close()
            return@LaunchedEffect
        }
        if (!isActive) {
            opened.close()
            return@LaunchedEffect
        }
        hdSource?.close()
        hdSource = opened
    }

    // 按当前可见视口（含 25% 过扫描区）异步解 1:1 高清分片；滑动过程中已有切片按实时变换跟随，绝不闪烁。
    LaunchedEffect(hdSource, isActive, fitScale) {
        val source = hdSource ?: return@LaunchedEffect
        if (!isActive) return@LaunchedEffect
        val imgW = source.displayWidth
        val imgH = source.displayHeight
        if (imgW <= 0 || imgH <= 0) return@LaunchedEffect

        snapshotFlow { Triple(zoom, panOffset, containerSize) }
            .collectLatest { (curZoom, curPan, curContainer) ->
                if (curContainer.width <= 0 || curContainer.height <= 0) return@collectLatest
                val totalScale = (fitScale * curZoom).coerceAtLeast(0.01f)
                val halfCw = curContainer.width / 2f
                val halfCh = curContainer.height / 2f
                val halfIw = imgW / 2f
                val halfIh = imgH / 2f

                val visLeft = floor(halfIw + (0f - halfCw - curPan.x) / totalScale).toInt().coerceIn(0, imgW)
                val visTop = floor(halfIh + (0f - halfCh - curPan.y) / totalScale).toInt().coerceIn(0, imgH)
                val visRight = ceil(halfIw + (curContainer.width - halfCw - curPan.x) / totalScale).toInt().coerceIn(visLeft, imgW)
                val visBottom = ceil(halfIh + (curContainer.height - halfCh - curPan.y) / totalScale).toInt().coerceIn(visTop, imgH)
                if (visRight - visLeft < 2 || visBottom - visTop < 2) return@collectLatest

                val overscanW = ((visRight - visLeft) * 0.25f).toInt().coerceAtLeast(64)
                val overscanH = ((visBottom - visTop) * 0.25f).toInt().coerceAtLeast(64)
                val targetRect = android.graphics.Rect(
                    (visLeft - overscanW).coerceAtLeast(0),
                    (visTop - overscanH).coerceAtLeast(0),
                    (visRight + overscanW).coerceAtMost(imgW),
                    (visBottom + overscanH).coerceAtMost(imgH),
                )

                val desiredSample = if (totalScale >= 1f) 1 else (1f / totalScale).toInt().coerceAtLeast(1)
                var sample = 1
                while (sample * 2 <= desiredSample) sample *= 2
                val regionW = targetRect.width().coerceAtLeast(1)
                val regionH = targetRect.height().coerceAtLeast(1)
                while ((regionW / sample) > HD_VIEWPORT_MAX_DECODE_DIM ||
                    (regionH / sample) > HD_VIEWPORT_MAX_DECODE_DIM ||
                    ((regionW.toLong() / sample) * (regionH.toLong() / sample)) > HD_VIEWPORT_MAX_DECODE_PIXELS
                ) {
                    sample *= 2
                }

                val existing = activeTile
                val insideExisting = existing != null &&
                    existing.srcRect.left <= visLeft &&
                    existing.srcRect.top <= visTop &&
                    existing.srcRect.right >= visRight &&
                    existing.srcRect.bottom >= visBottom
                val sampleMatches = existing?.sampleSize == sample

                val waitMs = when {
                    existing == null -> 0L
                    !insideExisting -> 16L
                    !sampleMatches -> 60L
                    else -> {
                        val nearLeft = visLeft - existing.srcRect.left < overscanW / 2 && existing.srcRect.left > 0
                        val nearRight = existing.srcRect.right - visRight < overscanW / 2 && existing.srcRect.right < imgW
                        val nearTop = visTop - existing.srcRect.top < overscanH / 2 && existing.srcRect.top > 0
                        val nearBottom = existing.srcRect.bottom - visBottom < overscanH / 2 && existing.srcRect.bottom < imgH
                        if (!nearLeft && !nearRight && !nearTop && !nearBottom) return@collectLatest
                        90L
                    }
                }
                if (waitMs > 0L) delay(waitMs)
                val decoded = withContext(Dispatchers.IO) {
                    source.decodeViewportTile(targetRect, sample)
                }
                if (decoded != null && hdSource === source && isActive) {
                    activeTile = decoded
                }
            }
    }

    val originalRequest = remember(activeUrl, context, requestRetryTag, viewerLongPx, downloadProgressFlow) {
        val reqDim = if (needsHighResModernDecode(activeUrl)) viewerLongPx else 3072
        ImageRequest.Builder(context)
            .data(activeUrl)
            .addHeader(SiteImageGateInterceptor.EXPLICIT_IMAGE_HEADER, "1")
            .size(reqDim, reqDim)
            .precision(Precision.INEXACT)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(200)
            .setParameter("retry", requestRetryTag, memoryCacheKey = null)
            .setParameter(
                RustEchImageFetcher.PROGRESS_CALLBACK_PARAM,
                NativeFetchProgressListener { done, total -> downloadProgressFlow.value = done to total },
                memoryCacheKey = null,
            )
            .build()
    }

    val dismissThreshold = with(LocalDensity.current) { 90.dp.toPx() }

    fun animateResetTo(targetZoom: Float, targetPan: Offset) {
        animJob?.cancel()
        animJob = scope.launch {
            val startZoom = zoom
            val startPan = panOffset
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            ) { fraction, _ ->
                zoom = startZoom + (targetZoom - startZoom) * fraction
                panOffset = Offset(
                    x = startPan.x + (targetPan.x - startPan.x) * fraction,
                    y = startPan.y + (targetPan.y - startPan.y) * fraction,
                )
            }
            zoom = targetZoom
            panOffset = targetPan
        }
    }

    fun startFling(velocityX: Float, velocityY: Float) {
        val maxX = maxPanXFor(zoom)
        val maxY = maxPanYFor(zoom)
        if (maxX <= 1f && maxY <= 1f) return
        animJob?.cancel()
        animJob = scope.launch {
            val decay = exponentialDecay<Float>(frictionMultiplier = 2.0f)
            val animX = Animatable(panOffset.x)
            val animY = Animatable(panOffset.y)
            val jobX = if (maxX > 1f && kotlin.math.abs(velocityX) > 250f) {
                launch {
                    animX.animateDecay(velocityX, decay) {
                        panOffset = panOffset.copy(x = value.coerceIn(-maxX, maxX))
                    }
                }
            } else null
            val jobY = if (maxY > 1f && kotlin.math.abs(velocityY) > 250f) {
                launch {
                    animY.animateDecay(velocityY, decay) {
                        val clamped = value.coerceIn(-maxY, maxY)
                        panOffset = panOffset.copy(y = clamped)
                    }
                }
            } else null
            jobX?.join()
            jobY?.join()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .clipToBounds()
            .pointerInput(item.url, containerSize, isLongPortrait, fillWidthZoom, maxZoom, fitDisplayW, fitDisplayH) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        userInteracted = true
                        val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                        val targetZoom = if (isLongPortrait) {
                            if (zoom in (fillWidthZoom * 0.88f)..(fillWidthZoom * 1.15f)) {
                                min(fillWidthZoom * 2.2f, maxZoom)
                            } else {
                                fillWidthZoom
                            }
                        } else {
                            if (zoom > 1.05f) 1f else maxOf(2.5f, fillWidthZoom).coerceAtMost(maxZoom)
                        }
                        if (targetZoom <= 1.01f) {
                            animateResetTo(1f, Offset.Zero)
                        } else {
                            val ratio = if (zoom > 0f) targetZoom / zoom else targetZoom
                            val desiredPan = (center - tapOffset) * (ratio - 1f) + panOffset * ratio
                            val maxX = maxPanXFor(targetZoom)
                            val maxY = maxPanYFor(targetZoom)
                            animateResetTo(
                                targetZoom = targetZoom,
                                targetPan = Offset(
                                    x = desiredPan.x.coerceIn(-maxX, maxX),
                                    y = desiredPan.y.coerceIn(-maxY, maxY),
                                ),
                            )
                        }
                    },
                )
            }
            .pointerInput(item.url, containerSize, maxZoom, fitDisplayW, fitDisplayH) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    animJob?.cancel()

                    var dragMode = 0 // 0: Undetermined, 1: Dismiss, 2: Pager, 3: Pan/Transform
                    var totalPan = Offset.Zero
                    val touchSlop = viewConfiguration.touchSlop
                    val velocityTracker = VelocityTracker()
                    var usedMultiTouch = false

                    do {
                        val event = awaitPointerEvent()
                        val activePointers = event.changes.filter { it.pressed }
                        if (activePointers.isEmpty()) break

                        if (activePointers.size >= 2) {
                            usedMultiTouch = true
                            userInteracted = true
                            dragMode = 3
                            if (dismissOffsetY.value > 0f) {
                                scope.launch { dismissOffsetY.snapTo(0f) }
                            }

                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)

                            val oldZoom = zoom
                            val nextZoom = (zoom * zoomChange).coerceIn(0.75f, maxZoom)
                            val effectiveScale = if (oldZoom > 0f) nextZoom / oldZoom else 1f
                            val centroidOffset = centroid - center
                            val panAdjustment = (centroidOffset - panOffset) * (1f - effectiveScale)
                            val nextPan = panOffset + panChange + panAdjustment

                            zoom = nextZoom
                            val maxPanX = maxPanXFor(nextZoom)
                            val maxPanY = maxPanYFor(nextZoom)
                            val softMarginX = if (maxPanX > 0f) maxPanX * 0.15f + 48f else 24f
                            val softMarginY = if (maxPanY > 0f) maxPanY * 0.15f + 48f else 24f
                            panOffset = Offset(
                                x = nextPan.x.coerceIn(-maxPanX - softMarginX, maxPanX + softMarginX),
                                y = nextPan.y.coerceIn(-maxPanY - softMarginY, maxPanY + softMarginY),
                            )

                            event.changes.forEach { it.consume() }
                        } else if (activePointers.size == 1) {
                            val change = activePointers.first()
                            val delta = change.positionChange()
                            val curMaxPanX = maxPanXFor(zoom)
                            val curMaxPanY = maxPanYFor(zoom)

                            when (dragMode) {
                                1 -> {
                                    change.consume()
                                    val nextDismiss = (dismissOffsetY.value + delta.y).coerceAtLeast(0f)
                                    scope.launch { dismissOffsetY.snapTo(nextDismiss) }
                                }
                                2 -> {
                                    // Pager: 左右横滑切页，不消费事件
                                }
                                3 -> {
                                    userInteracted = true
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val nextX = if (curMaxPanX > 1f) {
                                        (panOffset.x + delta.x).coerceIn(-curMaxPanX - 36f, curMaxPanX + 36f)
                                    } else 0f
                                    val nextY = if (curMaxPanY > 1f) {
                                        (panOffset.y + delta.y).coerceIn(-curMaxPanY - 36f, curMaxPanY + 36f)
                                    } else 0f
                                    panOffset = Offset(nextX, nextY)
                                    change.consume()
                                }
                                else -> {
                                    totalPan += delta
                                    if (totalPan.getDistance() > touchSlop) {
                                        val isVertical = abs(totalPan.y) > abs(totalPan.x) * 1.1f
                                        if (isVertical) {
                                            val atTop = curMaxPanY <= 2f || panOffset.y >= curMaxPanY - 2f
                                            if (totalPan.y > 0f && atTop) {
                                                dragMode = 1
                                                change.consume()
                                                val nextDismiss = (dismissOffsetY.value + totalPan.y).coerceAtLeast(0f)
                                                scope.launch { dismissOffsetY.snapTo(nextDismiss) }
                                            } else if (curMaxPanY > 2f) {
                                                userInteracted = true
                                                dragMode = 3
                                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                panOffset = Offset(
                                                    x = if (curMaxPanX > 1f) (panOffset.x + totalPan.x).coerceIn(-curMaxPanX, curMaxPanX) else 0f,
                                                    y = (panOffset.y + totalPan.y).coerceIn(-curMaxPanY, curMaxPanY),
                                                )
                                                change.consume()
                                            } else {
                                                dragMode = 2
                                            }
                                        } else {
                                            if (curMaxPanX > 4f) {
                                                userInteracted = true
                                                dragMode = 3
                                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                panOffset = Offset(
                                                    x = (panOffset.x + totalPan.x).coerceIn(-curMaxPanX, curMaxPanX),
                                                    y = if (curMaxPanY > 1f) (panOffset.y + totalPan.y).coerceIn(-curMaxPanY, curMaxPanY) else 0f,
                                                )
                                                change.consume()
                                            } else {
                                                dragMode = 2
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (dismissOffsetY.value > 0f) {
                        if (dismissOffsetY.value > dismissThreshold) {
                            onDismiss()
                        } else {
                            scope.launch {
                                dismissOffsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                            }
                        }
                    }

                    val targetZoom = zoom.coerceIn(1f, maxZoom)
                    val maxX = maxPanXFor(targetZoom)
                    val maxY = maxPanYFor(targetZoom)
                    val clampedX = panOffset.x.coerceIn(-maxX, maxX)
                    val clampedY = panOffset.y.coerceIn(-maxY, maxY)
                    if (zoom < 1f || clampedX != panOffset.x || clampedY != panOffset.y) {
                        animateResetTo(targetZoom, Offset(clampedX, clampedY))
                    } else if (dragMode == 3 && !usedMultiTouch) {
                        val vel = runCatching { velocityTracker.calculateVelocity() }.getOrNull()
                        if (vel != null) {
                            startFling(vel.x, vel.y)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = panOffset.x
                    translationY = panOffset.y
                },
            contentAlignment = Alignment.Center,
        ) {
            // 1. 底层缩略预览垫底：原图尚未就绪时秒显防止黑屏，原图加载成功后立即让位避免透明 PNG 叠影
            if (!item.previewUrl.isNullOrBlank() && !originalLoaded) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.previewUrl)
                        .addHeader(SiteImageGateInterceptor.EXPLICIT_IMAGE_HEADER, "1")
                        .build(),
                    contentDescription = item.description,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // 2. 表层高清 Coil 原图（安全分辨率底图，同时承担动图/SVG/静态 AVIF 播放与磁盘原图缓存落地）
            SubcomposeAsyncImage(
                model = originalRequest,
                contentDescription = item.description ?: "图片预览",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            ) {
                val state = painter.state
                LaunchedEffect(state, activeUrl, requestRetryTag) {
                    when (state) {
                        is AsyncImagePainter.State.Loading -> {
                            if (!originalLoaded) {
                                originalLoading = true
                            }
                        }
                        is AsyncImagePainter.State.Success -> {
                            val req = state.result.request
                            if (req.data != activeUrl || req.parameters.value<String>("retry") != requestRetryTag) {
                                return@LaunchedEffect
                            }
                            val drawable = state.result.drawable
                            originalLoading = false
                            originalLoaded = true
                            originalLoadFailed = false
                            lastErrorSummary = null
                            originalDiskCacheKey = state.result.diskCacheKey
                            isAnimatedDrawable = drawable is android.graphics.drawable.Animatable
                            if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                                originalDrawableSize = IntSize(drawable.intrinsicWidth, drawable.intrinsicHeight)
                            }
                        }
                        is AsyncImagePainter.State.Error -> {
                            val req = state.result.request
                            if (req.data != activeUrl || req.parameters.value<String>("retry") != requestRetryTag) {
                                return@LaunchedEffect
                            }
                            val err = state.result.throwable
                            (context.applicationContext as? App)?.container?.diagnostics?.log(
                                "查看大图原图失败(${candidateIndex + 1}/${candidates.size}): $activeUrl -> ${err.javaClass.simpleName}: ${err.message}",
                            )
                            if (candidateIndex + 1 < candidates.size) {
                                originalLoading = true
                                candidateIndex++
                            } else if (isTransientImageError(err) && transientRetryCount < 1) {
                                originalLoading = true
                                delay(650L)
                                transientRetryCount++
                            } else {
                                originalLoading = false
                                originalLoaded = false
                                originalLoadFailed = true
                                lastErrorSummary = formatViewerImageError(err)
                            }
                        }
                        else -> Unit
                    }
                }
                if (state is AsyncImagePainter.State.Success) {
                    SubcomposeAsyncImageContent()
                }
            }
        }

        // 3. 原生 1:1 物理像素视口高清分片层：绕过纹理尺寸与降采样限制，实时按视口位置覆盖高清细节
        val tile = activeTile
        val source = hdSource
        if (tile != null && source != null && containerSize.width > 0 && containerSize.height > 0 &&
            source.displayWidth > 0 && source.displayHeight > 0
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val totalScale = fitScale * zoom
                val dstLeft = containerSize.width / 2f + panOffset.x + (tile.srcRect.left - source.displayWidth / 2f) * totalScale
                val dstTop = containerSize.height / 2f + panOffset.y + (tile.srcRect.top - source.displayHeight / 2f) * totalScale
                val dstRight = containerSize.width / 2f + panOffset.x + (tile.srcRect.right - source.displayWidth / 2f) * totalScale
                val dstBottom = containerSize.height / 2f + panOffset.y + (tile.srcRect.bottom - source.displayHeight / 2f) * totalScale
                val leftPx = floor(dstLeft).toInt()
                val topPx = floor(dstTop).toInt()
                val widthPx = (ceil(dstRight).toInt() - leftPx).coerceAtLeast(1)
                val heightPx = (ceil(dstBottom).toInt() - topPx).coerceAtLeast(1)
                drawImage(
                    image = tile.bitmap,
                    dstOffset = IntOffset(leftPx, topPx),
                    dstSize = IntSize(widthPx, heightPx),
                    filterQuality = FilterQuality.High,
                )
            }
        }

        // 4. 屏幕居中圆形进度条与失败重试卡片（独立于缩放/平移手势层之外，始终固定于屏幕正中）
        if (originalLoading && showSpinner && !originalLoaded && !originalLoadFailed) {
            ViewerCircularProgressRing(
                downloadedBytes = downloadProgress?.first ?: 0L,
                totalBytes = downloadProgress?.second ?: -1L,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        if (originalLoadFailed && !dismissedErrorOverlay) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 22.dp, vertical = 16.dp),
            ) {
                Text(
                    text = if (!item.previewUrl.isNullOrBlank()) "原图加载失败" else "大图加载失败",
                    color = Color.White,
                    style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium),
                )
                lastErrorSummary?.let { summary ->
                    Text(
                        text = summary,
                        color = Color.White.copy(alpha = 0.72f),
                        style = IosTheme.type.caption,
                        textAlign = TextAlign.Center,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(
                        text = "点击重新加载",
                        color = Color(0xFF64B5F6),
                        style = IosTheme.type.footnote.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable {
                                candidateIndex = 0
                                transientRetryCount = 0
                                originalLoading = true
                                originalLoadFailed = false
                                dismissedErrorOverlay = false
                                lastErrorSummary = null
                                reloadTrigger++
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                    if (!item.previewUrl.isNullOrBlank()) {
                        Text(
                            text = "仅看预览",
                            color = Color.White.copy(alpha = 0.85f),
                            style = IosTheme.type.footnote,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(0.6.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                                .clickable { dismissedErrorOverlay = true }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

internal enum class AttachmentDownloadStage {
    CONNECTING,
    SWITCHING_CHANNEL,
    VERIFYING,
    DOWNLOADING,
    SAVING,
    COMPLETED,
    FAILED,
}

internal data class AttachmentDownloadUiState(
    val id: Long,
    val url: String,
    val suggestedName: String?,
    val fileName: String,
    val stage: AttachmentDownloadStage,
    val statusText: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val pendingCount: Int = 0,
    val savedUri: Uri? = null,
    val savedMimeType: String? = null,
    val resultMessage: String? = null,
) {
    val isActive: Boolean
        get() = stage != AttachmentDownloadStage.COMPLETED && stage != AttachmentDownloadStage.FAILED

    val progressFraction: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

private data class SavedMediaOutcome(
    val success: Boolean,
    val message: String,
    val fileName: String? = null,
    val copiedBytes: Long = 0L,
    val savedUri: Uri? = null,
    val mimeType: String? = null,
)

/**
 * 进程级附件下载管理器：独立于单个话题页生命周期运行，切出话题或切换 Tab 仍继续后台下载，
 * 并通过全局 [state] 驱动 AppShell 顶层悬浮进度胶囊实时展示进度、网速、打开与重试操作。
 */
internal object AttachmentDownloadManager {
    private data class QueuedTask(
        val id: Long,
        val url: String,
        val suggestedName: String?,
        val initialFileName: String,
    )

    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val queue = ArrayDeque<QueuedTask>()
    private var nextTaskId = 1L
    private var activeTask: QueuedTask? = null
    private var activeJob: Job? = null
    private var autoDismissJob: Job? = null

    private val _state = kotlinx.coroutines.flow.MutableStateFlow<AttachmentDownloadUiState?>(null)
    val state: kotlinx.coroutines.flow.StateFlow<AttachmentDownloadUiState?> = _state

    private fun initialDisplayName(url: String, suggestedName: String?): String {
        val cleanSuggested = suggestedName
            ?.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
            ?.trim()
            ?.takeIf { it.isNotBlank() && it.length <= 120 }
        if (cleanSuggested != null) return cleanSuggested
        val fromUrl = runCatching { Uri.parse(url).lastPathSegment?.trim() }
            .getOrNull()?.takeIf { it.isNotBlank() }
        return fromUrl ?: "附件文件"
    }

    fun enqueue(context: Context, url: String, suggestedName: String?) {
        val appContext = context.applicationContext
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val startImmediately: QueuedTask? = synchronized(lock) {
            // 同一 URL 正在下载或已在队列中时直接去重，避免重复点击产生多份副本
            if (activeTask?.url == cleanUrl && activeJob?.isActive == true) {
                return
            }
            if (queue.any { it.url == cleanUrl }) {
                return
            }
            val task = QueuedTask(
                id = nextTaskId++,
                url = cleanUrl,
                suggestedName = suggestedName?.trim()?.takeIf { it.isNotBlank() },
                initialFileName = initialDisplayName(cleanUrl, suggestedName),
            )
            if (activeJob?.isActive == true) {
                queue.addLast(task)
                val pending = queue.size
                _state.value = _state.value?.copy(pendingCount = pending)
                null
            } else {
                autoDismissJob?.cancel()
                autoDismissJob = null
                activeTask = task
                task
            }
        }
        if (startImmediately != null) {
            launchTask(appContext, startImmediately)
        }
    }

    fun retryLast(context: Context) {
        val current = _state.value ?: return
        if (current.isActive) return
        enqueue(context, current.url, current.suggestedName)
    }

    fun cancelCurrent(context: Context) {
        val appContext = context.applicationContext
        val nextTask: QueuedTask? = synchronized(lock) {
            autoDismissJob?.cancel()
            autoDismissJob = null
            activeJob?.cancel()
            activeJob = null
            activeTask = null
            val next = queue.removeFirstOrNull()
            if (next != null) {
                activeTask = next
            } else {
                _state.value = null
            }
            next
        }
        if (nextTask != null) {
            launchTask(appContext, nextTask)
        }
    }

    fun dismiss() {
        synchronized(lock) {
            val current = _state.value ?: return
            if (current.isActive) return
            autoDismissJob?.cancel()
            autoDismissJob = null
            _state.value = null
        }
    }

    private fun launchTask(appContext: Context, task: QueuedTask) {
        val pendingCount = synchronized(lock) { queue.size }
        _state.value = AttachmentDownloadUiState(
            id = task.id,
            url = task.url,
            suggestedName = task.suggestedName,
            fileName = task.initialFileName,
            stage = AttachmentDownloadStage.CONNECTING,
            statusText = "正在连接服务器…",
            pendingCount = pendingCount,
        )
        val job = downloadScope.launch {
            var lastSpeedAt = android.os.SystemClock.elapsedRealtime()
            var lastSpeedBytes = 0L
            var smoothedSpeed = 0L
            fun updateIfCurrent(transform: (AttachmentDownloadUiState) -> AttachmentDownloadUiState) {
                val cur = _state.value
                if (cur != null && cur.id == task.id) {
                    _state.value = transform(cur)
                }
            }
            try {
                val outcome = saveMediaToPublicStorageInternal(
                    context = appContext,
                    url = task.url,
                    suggestedName = task.suggestedName,
                    asImage = false,
                    onFileNameResolved = { resolvedName ->
                        if (resolvedName.isNotBlank()) {
                            updateIfCurrent { it.copy(fileName = resolvedName) }
                        }
                    },
                    onStage = { stage, statusText ->
                        if (stage == AttachmentDownloadStage.CONNECTING ||
                            stage == AttachmentDownloadStage.SWITCHING_CHANNEL ||
                            stage == AttachmentDownloadStage.VERIFYING
                        ) {
                            lastSpeedAt = android.os.SystemClock.elapsedRealtime()
                            lastSpeedBytes = 0L
                            smoothedSpeed = 0L
                        }
                        updateIfCurrent {
                            it.copy(
                                stage = stage,
                                statusText = statusText,
                                downloadedBytes = if (stage == AttachmentDownloadStage.SWITCHING_CHANNEL || stage == AttachmentDownloadStage.VERIFYING) 0L else it.downloadedBytes,
                                totalBytes = if (stage == AttachmentDownloadStage.SWITCHING_CHANNEL || stage == AttachmentDownloadStage.VERIFYING) -1L else it.totalBytes,
                                speedBytesPerSec = if (stage == AttachmentDownloadStage.DOWNLOADING) it.speedBytesPerSec else 0L,
                            )
                        }
                    },
                    onProgress = { copiedBytes, totalBytes ->
                        val now = android.os.SystemClock.elapsedRealtime()
                        val deltaMs = now - lastSpeedAt
                        if (copiedBytes < lastSpeedBytes) {
                            lastSpeedBytes = copiedBytes
                            lastSpeedAt = now
                            smoothedSpeed = 0L
                        } else if (deltaMs >= 350L) {
                            val instant = ((copiedBytes - lastSpeedBytes) * 1000L) / deltaMs
                            smoothedSpeed = if (smoothedSpeed <= 0L) instant else (smoothedSpeed * 7L + instant * 3L) / 10L
                            lastSpeedBytes = copiedBytes
                            lastSpeedAt = now
                        }
                        updateIfCurrent {
                            it.copy(
                                stage = AttachmentDownloadStage.DOWNLOADING,
                                statusText = "正在下载",
                                downloadedBytes = copiedBytes,
                                totalBytes = totalBytes,
                                speedBytesPerSec = smoothedSpeed,
                            )
                        }
                    },
                )
                val nextQueued: QueuedTask? = synchronized(lock) {
                    if (activeTask?.id == task.id) {
                        activeTask = null
                        activeJob = null
                    }
                    queue.removeFirstOrNull()?.also { activeTask = it }
                }
                val remainingPending = synchronized(lock) { queue.size }
                if (outcome.success) {
                    val finalBytes = outcome.copiedBytes.coerceAtLeast(_state.value?.downloadedBytes ?: 0L)
                    updateIfCurrent {
                        it.copy(
                            fileName = outcome.fileName?.takeIf(String::isNotBlank) ?: it.fileName,
                            stage = AttachmentDownloadStage.COMPLETED,
                            statusText = "已保存到系统「下载/LinuxDo」",
                            downloadedBytes = finalBytes,
                            totalBytes = if (finalBytes > 0L) finalBytes else it.totalBytes,
                            speedBytesPerSec = 0L,
                            pendingCount = remainingPending,
                            savedUri = outcome.savedUri,
                            savedMimeType = outcome.mimeType,
                            resultMessage = outcome.message,
                        )
                    }
                } else {
                    updateIfCurrent {
                        it.copy(
                            stage = AttachmentDownloadStage.FAILED,
                            statusText = outcome.message,
                            speedBytesPerSec = 0L,
                            pendingCount = remainingPending,
                            resultMessage = outcome.message,
                        )
                    }
                }
                if (nextQueued != null) {
                    delay(1_200L)
                    launchTask(appContext, nextQueued)
                } else if (outcome.success) {
                    scheduleAutoDismiss(task.id, delayMs = 4_500L)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (err: Throwable) {
                val nextQueued: QueuedTask? = synchronized(lock) {
                    if (activeTask?.id == task.id) {
                        activeTask = null
                        activeJob = null
                    }
                    queue.removeFirstOrNull()?.also { activeTask = it }
                }
                val remainingPending = synchronized(lock) { queue.size }
                updateIfCurrent {
                    it.copy(
                        stage = AttachmentDownloadStage.FAILED,
                        statusText = "保存失败：${err.message ?: "网络异常"}",
                        speedBytesPerSec = 0L,
                        pendingCount = remainingPending,
                    )
                }
                if (nextQueued != null) {
                    delay(1_200L)
                    launchTask(appContext, nextQueued)
                }
            }
        }
        synchronized(lock) {
            if (activeTask?.id == task.id) {
                activeJob = job
            }
        }
    }

    private fun scheduleAutoDismiss(taskId: Long, delayMs: Long) {
        synchronized(lock) {
            autoDismissJob?.cancel()
            autoDismissJob = downloadScope.launch {
                delay(delayMs)
                synchronized(lock) {
                    val cur = _state.value
                    if (cur != null && cur.id == taskId && !cur.isActive) {
                        _state.value = null
                    }
                }
            }
        }
    }
}

private class MediaDownloadBodyReadException(
    val copiedBytes: Long,
    val expectedBytes: Long,
    cause: java.io.IOException,
) : java.io.IOException(
    "读取响应体中断($copiedBytes/${if (expectedBytes > 0L) expectedBytes.toString() else "?"}B): ${cause.message ?: cause.javaClass.simpleName}",
    cause,
)

private class MediaDownloadLengthMismatchException(
    val copiedBytes: Long,
    val expectedBytes: Long,
) : java.io.IOException("响应体不完整($copiedBytes/${expectedBytes}B)")

private suspend fun copyMediaStreamChecked(
    inputStream: java.io.InputStream,
    outputStream: java.io.OutputStream,
    expectedBytes: Long,
    onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
): Long {
    val buffer = ByteArray(32 * 1024)
    var copied = 0L
    var lastProgressAt = 0L
    onProgress?.invoke(0L, expectedBytes)
    while (true) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val read = try {
            inputStream.read(buffer)
        } catch (err: java.io.IOException) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            throw MediaDownloadBodyReadException(copied, expectedBytes, err)
        }
        if (read < 0) break
        if (read == 0) continue
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        outputStream.write(buffer, 0, read)
        copied += read
        val now = android.os.SystemClock.elapsedRealtime()
        if (onProgress != null && now - lastProgressAt >= 80L) {
            lastProgressAt = now
            onProgress(copied, expectedBytes)
        }
    }
    outputStream.flush()
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    if (expectedBytes > 0L && copied < expectedBytes) {
        throw MediaDownloadLengthMismatchException(copied, expectedBytes)
    }
    onProgress?.invoke(copied, if (expectedBytes > 0L) expectedBytes else copied)
    return copied
}

private suspend fun saveMediaToPublicStorage(
    context: Context,
    url: String,
    suggestedName: String?,
    asImage: Boolean,
): String = saveMediaToPublicStorageInternal(
    context = context,
    url = url,
    suggestedName = suggestedName,
    asImage = asImage,
).message

private suspend fun saveMediaToPublicStorageInternal(
    context: Context,
    url: String,
    suggestedName: String?,
    asImage: Boolean,
    onFileNameResolved: ((String) -> Unit)? = null,
    onStage: ((AttachmentDownloadStage, String) -> Unit)? = null,
    onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
): SavedMediaOutcome {
    val app = context.applicationContext as App
    val container = app.container
    withContext(Dispatchers.Main) { container.sessionStore.syncFromWebView() }
    fun buildDownloadRequest(targetUrl: String = url): Request {
        val activeTag = org.linuxdo.android.net.ActiveSessionRequest(
            generation = container.sessionStore.sessionGeneration,
            sendCookies = true,
        )
        return Request.Builder()
            .url(targetUrl)
            .get()
            .tag(org.linuxdo.android.net.ActiveSessionRequest::class.java, activeTag)
            .tag(SiteImageGateInterceptor.ExplicitDownloadRequest::class.java, SiteImageGateInterceptor.ExplicitDownloadRequest)
            .build()
    }
    suspend fun writeStreamToPublicStorage(
        inputStream: java.io.InputStream,
        disposition: String?,
        finalUrl: String,
        contentType: String?,
        expectedBytes: Long = -1L,
        reportProgress: Boolean = true,
    ): SavedMediaOutcome {
        val headerMime = contentType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        val fileName = resolveDownloadFileName(
            disposition = disposition,
            finalUrl = finalUrl,
            suggestedName = suggestedName,
            mimeType = headerMime,
            asImage = asImage,
        )
        onFileNameResolved?.invoke(fileName)
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val resolvedMime = headerMime
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (asImage) "image/jpeg" else "application/octet-stream"

        val saveAsPicture = asImage && resolvedMime.startsWith("image/")
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (saveAsPicture) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val relativeDir = if (saveAsPicture) {
                Environment.DIRECTORY_PICTURES + "/LinuxDo"
            } else {
                Environment.DIRECTORY_DOWNLOADS + "/LinuxDo"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(collection, values)
                ?: throw java.io.IOException("无法创建本地文件")
            val copied = try {
                val out = resolver.openOutputStream(itemUri)
                    ?: throw java.io.IOException("无法写入本地文件")
                out.use { output ->
                    inputStream.use { input ->
                        copyMediaStreamChecked(
                            inputStream = input,
                            outputStream = output,
                            expectedBytes = expectedBytes,
                            onProgress = if (reportProgress) onProgress else null,
                        )
                    }
                }
            } catch (e: Throwable) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw e
            }
            val doneValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, doneValues, null, null)
            val msg = if (saveAsPicture) "已保存到系统相册 (Pictures/LinuxDo)" else "已保存到系统「下载/LinuxDo」：$fileName"
            SavedMediaOutcome(
                success = true,
                message = msg,
                fileName = fileName,
                copiedBytes = copied,
                savedUri = itemUri,
                mimeType = resolvedMime,
            )
        } else {
            val baseDir = context.getExternalFilesDir(
                if (saveAsPicture) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS,
            ) ?: context.filesDir
            if (!baseDir.exists()) baseDir.mkdirs()
            val outFile = File(baseDir, fileName)
            val partFile = File(baseDir, "$fileName.part.${System.nanoTime()}")
            val copied = try {
                partFile.outputStream().use { output ->
                    inputStream.use { input ->
                        copyMediaStreamChecked(
                            inputStream = input,
                            outputStream = output,
                            expectedBytes = expectedBytes,
                            onProgress = if (reportProgress) onProgress else null,
                        )
                    }
                }
            } catch (e: Throwable) {
                runCatching { partFile.delete() }
                throw e
            }
            if (outFile.exists()) runCatching { outFile.delete() }
            if (!partFile.renameTo(outFile)) {
                try {
                    partFile.copyTo(outFile, overwrite = true)
                } finally {
                    runCatching { partFile.delete() }
                }
            }
            SavedMediaOutcome(
                success = true,
                message = "已保存到：${outFile.absolutePath}",
                fileName = fileName,
                copiedBytes = copied,
                savedUri = null,
                mimeType = resolvedMime,
            )
        }
    }
    return withContext(Dispatchers.IO) {
        val activeCallRef = java.util.concurrent.atomic.AtomicReference<okhttp3.Call?>(null)
        try {
            val requestHost = runCatching { android.net.Uri.parse(url).host.orEmpty() }.getOrDefault("")
            if (!asImage) {
                container.diagnostics.log("开始下载附件: ${org.linuxdo.android.net.gecko.GeckoManager.diagnosticUrl(url)}")
                onStage?.invoke(AttachmentDownloadStage.CONNECTING, "正在连接服务器…")
            }
            val baseClient = container.httpClient
            val activeClient = org.linuxdo.android.net.buildActiveMediaDownloadClient(baseClient)
            var systemClient: okhttp3.OkHttpClient? = null
            fun getSystemClient(): okhttp3.OkHttpClient =
                systemClient ?: org.linuxdo.android.net.buildSystemMediaDownloadClient(baseClient).also { systemClient = it }

            var useSystemTransport = false
            var preferredDirectUrl: String? = null
            var triedDirectUrlOnSystem = false
            var fallbackReason: String? = null
            var failedHost = requestHost.ifBlank { Config.HOST }
            var failedFp = "-"
            var lastError: Throwable? = null
            val maxAttempts = 3

            for (attempt in 1..maxAttempts) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val modeLabel = if (useSystemTransport) "system" else "active"
                val client = if (useSystemTransport) getSystemClient() else activeClient
                val usingDirectUrl = useSystemTransport && !preferredDirectUrl.isNullOrBlank()
                val attemptUrl = if (usingDirectUrl) preferredDirectUrl!! else url
                if (usingDirectUrl) triedDirectUrlOnSystem = true
                val request = buildDownloadRequest(attemptUrl)
                var stage = "connect"
                var resolvedUrlInAttempt: String? = null
                try {
                    val attemptHost = runCatching { attemptUrl.toHttpUrlOrNull()?.host.orEmpty() }.getOrDefault("")
                    val canUseRustFetch = !useSystemTransport &&
                        container.dohCoordinator.currentEpoch.get().transport != null &&
                        org.linuxdo.android.net.RustEchDownloader.isManagedSiteOrCdnHost(attemptHost)
                    if (canUseRustFetch) {
                        val rustTmpDir = File(context.cacheDir, "rust_img_tmp").apply { mkdirs() }
                        val rustTempFile = File(rustTmpDir, "dl_${org.linuxdo.android.net.RustEchDownloader.allocateTokenId()}.tmp")
                        try {
                            val rustResult = org.linuxdo.android.net.RustEchDownloader.fetchToFile(
                                url = attemptUrl,
                                tempFile = rustTempFile,
                                coordinator = container.dohCoordinator,
                                anycastPool = container.anycastPool,
                                sessionStore = container.sessionStore,
                                userAgent = container.userAgent,
                                isExplicitViewer = asImage,
                                isAttachment = !asImage,
                                onProgress = if (!asImage && onProgress != null) {
                                    { done, total -> onProgress(done, total) }
                                } else null,
                            )
                            if (rustResult.finalUrl.isNotBlank()) {
                                resolvedUrlInAttempt = rustResult.finalUrl
                            }
                            if (!rustResult.ok) {
                                if (rustResult.errorCode == "cancelled") {
                                    throw kotlinx.coroutines.CancellationException("下载已取消")
                                }
                                if (rustResult.statusCode > 0) {
                                    val isHtmlPayload = rustResult.contentType?.contains("text/html", ignoreCase = true) == true
                                    val isChallenged = rustResult.statusCode in setOf(403, 429, 503) &&
                                        (rustResult.cfMitigated != null || (!asImage && isHtmlPayload))
                                    val needAttachmentFallback = !asImage && (isChallenged || isHtmlPayload)
                                    if (isChallenged || needAttachmentFallback) {
                                        failedHost = rustResult.finalUrl.toHttpUrlOrNull()?.host ?: failedHost
                                        fallbackReason = "HTTP ${rustResult.statusCode}${if (isHtmlPayload) " (HTML)" else ""}"
                                        break
                                    }
                                    return@withContext SavedMediaOutcome(false, "下载失败 (HTTP ${rustResult.statusCode})")
                                }
                                throw java.io.IOException(
                                    "RustFetch(${rustResult.errorStage}/${rustResult.errorCode}): " +
                                        (rustResult.errorDetail ?: "connection_failed"),
                                )
                            }
                            val isHtmlPayload = rustResult.contentType?.contains("text/html", ignoreCase = true) == true
                            if (!asImage && isHtmlPayload) {
                                failedHost = rustResult.finalUrl.toHttpUrlOrNull()?.host ?: failedHost
                                fallbackReason = "HTTP ${rustResult.statusCode} (HTML)"
                                break
                            }
                            if (!asImage) {
                                container.diagnostics.log(
                                    "附件下载(Rust异步)[attempt $attempt/$maxAttempts] HTTP ${rustResult.statusCode} " +
                                        "host=${rustResult.finalUrl.toHttpUrlOrNull()?.host ?: attemptHost} " +
                                        "bytes=${rustResult.bytesWritten} ip=${rustResult.usedIp ?: "-"} proto=${rustResult.protocol ?: "-"}",
                                )
                                onStage?.invoke(AttachmentDownloadStage.DOWNLOADING, "正在保存文件…")
                            }
                            stage = "copy"
                            val outcome = rustTempFile.inputStream().use { input ->
                                writeStreamToPublicStorage(
                                    inputStream = input,
                                    disposition = rustResult.contentDisposition,
                                    finalUrl = rustResult.finalUrl,
                                    contentType = rustResult.contentType,
                                    expectedBytes = rustTempFile.length(),
                                    reportProgress = false,
                                )
                            }
                            if (!asImage) {
                                container.diagnostics.log("附件保存成功[mode=rust-async, copied=${outcome.copiedBytes}B]: ${outcome.message}")
                            }
                            return@withContext outcome
                        } finally {
                            runCatching { rustTempFile.delete() }
                        }
                    }

                    val call = client.newCall(request)
                    activeCallRef.set(call)
                    val response = try {
                        call.execute()
                    } finally {
                        activeCallRef.compareAndSet(call, null)
                    }
                    response.use { resp ->
                        stage = "headers"
                        val contentType = resp.header("Content-Type")
                        val isHtmlPayload = contentType?.contains("text/html", ignoreCase = true) == true
                        val isChallenged = resp.code in setOf(403, 429, 503) &&
                            (resp.header("cf-mitigated") != null || (!asImage && isHtmlPayload))
                        val needAttachmentFallback = !asImage && (isChallenged || !resp.isSuccessful || isHtmlPayload)
                        if (isChallenged || needAttachmentFallback) {
                            failedHost = resp.request.url.host
                            failedFp = request.tag(org.linuxdo.android.net.ActiveSessionRequest::class.java)?.sentClearanceFp ?: "-"
                            val reason = "HTTP ${resp.code}${if (isHtmlPayload) " (HTML)" else ""}"
                            if (usingDirectUrl && attempt < maxAttempts) {
                                // 直链签名失效或拒访时回退原始短链再试
                                preferredDirectUrl = null
                                if (!asImage) {
                                    container.diagnostics.log("附件直链下载受阻[attempt $attempt/$maxAttempts, mode=$modeLabel]: $reason，回退原始地址重试")
                                }
                                return@use
                            }
                            fallbackReason = reason
                            return@use
                        }
                        if (!resp.isSuccessful) {
                            return@withContext SavedMediaOutcome(false, "下载失败 (HTTP ${resp.code})")
                        }
                        val body = resp.body ?: return@withContext SavedMediaOutcome(false, "下载失败：响应内容为空")
                        val finalUrl = resp.request.url.toString()
                        resolvedUrlInAttempt = finalUrl
                        val expectedBytes = body.contentLength()
                        if (!asImage) {
                            container.diagnostics.log(
                                "附件下载[attempt $attempt/$maxAttempts, mode=$modeLabel] HTTP ${resp.code} " +
                                    "host=${resp.request.url.host} expected=${if (expectedBytes > 0L) expectedBytes else -1}B",
                            )
                            onStage?.invoke(AttachmentDownloadStage.DOWNLOADING, "正在下载")
                        }
                        stage = "copy"
                        val outcome = writeStreamToPublicStorage(
                            inputStream = body.byteStream(),
                            disposition = resp.header("Content-Disposition"),
                            finalUrl = finalUrl,
                            contentType = contentType,
                            expectedBytes = expectedBytes,
                        )
                        if (!asImage) {
                            container.diagnostics.log("附件保存成功[mode=$modeLabel, copied=${outcome.copiedBytes}B]: ${outcome.message}")
                        }
                        return@withContext outcome
                    }
                    if (fallbackReason != null) break
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    activeCallRef.getAndSet(null)?.cancel()
                    throw cancelled
                } catch (err: Throwable) {
                    lastError = err
                    failedFp = request.tag(org.linuxdo.android.net.ActiveSessionRequest::class.java)?.sentClearanceFp ?: failedFp
                    val retryableNetworkOrBody = err is MediaDownloadBodyReadException ||
                        err is MediaDownloadLengthMismatchException ||
                        err is java.io.IOException
                    if (!asImage) {
                        container.diagnostics.log(
                            "附件下载中断[attempt $attempt/$maxAttempts, mode=$modeLabel, stage=$stage]: " +
                                "${err.javaClass.simpleName}: ${err.message}",
                        )
                    }
                    if (!retryableNetworkOrBody) throw err
                    if (!resolvedUrlInAttempt.isNullOrBlank() && resolvedUrlInAttempt != url && !triedDirectUrlOnSystem) {
                        preferredDirectUrl = resolvedUrlInAttempt
                    } else if (usingDirectUrl) {
                        preferredDirectUrl = null
                    }
                    if (!useSystemTransport) {
                        useSystemTransport = true
                        if (!asImage) {
                            container.diagnostics.log(
                                "附件下载切换通道: active -> system (reason=$stage, direct=${preferredDirectUrl != null})",
                            )
                            onStage?.invoke(AttachmentDownloadStage.SWITCHING_CHANNEL, "正在切换系统高速通道…")
                        }
                    } else if (!asImage && attempt < maxAttempts) {
                        onStage?.invoke(AttachmentDownloadStage.SWITCHING_CHANNEL, "连接中断，正在重试…")
                    }
                    if (attempt < maxAttempts) {
                        kotlinx.coroutines.delay(250L * attempt)
                        continue
                    }
                    fallbackReason = "${err.javaClass.simpleName}: ${err.message ?: "连接异常"}"
                }
            }

            if (fallbackReason != null) {
                if (!asImage) {
                    container.diagnostics.log("附件 OkHttp 多通道未完成($fallbackReason)，切换后台 Gecko 通道")
                    if (onStage != null) {
                        onStage.invoke(AttachmentDownloadStage.VERIFYING, "正在后台安全验证并下载…")
                    } else {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "正在后台安全验证并下载，请稍候…", Toast.LENGTH_SHORT).show()
                        }
                    }
                    val prewarm = container.browser.prewarmAttachmentDownload(
                        url = url,
                        failedClearanceFp = failedFp,
                        requestHost = failedHost,
                        onProgress = onProgress,
                    )
                    if (!prewarm.cleared) {
                        container.diagnostics.log("附件后台 Gecko 下载未能取得凭据或直链")
                        val failMsg = if (lastError != null) {
                            "保存失败：多通道下载均中断，请稍后重试"
                        } else {
                            "下载被安全校验拦截，请重试"
                        }
                        return@withContext SavedMediaOutcome(false, failMsg)
                    }
                    val cachedTempFile = prewarm.tempFile
                    if (cachedTempFile != null) {
                        try {
                            if (cachedTempFile.exists() && cachedTempFile.length() > 0L) {
                                onStage?.invoke(AttachmentDownloadStage.SAVING, "正在写入系统下载目录…")
                                val tempLen = cachedTempFile.length()
                                val outcome = cachedTempFile.inputStream().use { input ->
                                    writeStreamToPublicStorage(
                                        inputStream = input,
                                        disposition = prewarm.contentDisposition,
                                        finalUrl = prewarm.resolvedUrl ?: url,
                                        contentType = prewarm.contentType,
                                        expectedBytes = tempLen,
                                        reportProgress = false,
                                    )
                                }
                                container.diagnostics.log("附件通过 Gecko 流式保存成功[copied=${outcome.copiedBytes}B]: ${outcome.message}")
                                return@withContext outcome
                            }
                        } finally {
                            runCatching { cachedTempFile.delete() }
                        }
                    }
                    withContext(Dispatchers.Main) {
                        CookieManager.getInstance().flush()
                        container.sessionStore.syncFromWebView()
                    }
                    val retryTarget = prewarm.resolvedUrl ?: url
                    val postGeckoClients = listOf("system" to getSystemClient(), "active" to activeClient)
                    var postError: Throwable? = null
                    for ((modeLabel, client) in postGeckoClients) {
                        val req = buildDownloadRequest(retryTarget)
                        try {
                            onStage?.invoke(AttachmentDownloadStage.DOWNLOADING, "正在下载")
                            val call = client.newCall(req)
                            activeCallRef.set(call)
                            val resp = try {
                                call.execute()
                            } finally {
                                activeCallRef.compareAndSet(call, null)
                            }
                            resp.use { r ->
                                if (!r.isSuccessful) {
                                    container.diagnostics.log("附件 Gecko 后重下失败[mode=$modeLabel]: HTTP ${r.code}")
                                    postError = java.io.IOException("HTTP ${r.code}")
                                    return@use
                                }
                                val body = r.body ?: throw java.io.IOException("响应内容为空")
                                val expectedBytes = body.contentLength()
                                val outcome = writeStreamToPublicStorage(
                                    inputStream = body.byteStream(),
                                    disposition = r.header("Content-Disposition"),
                                    finalUrl = r.request.url.toString(),
                                    contentType = r.header("Content-Type"),
                                    expectedBytes = expectedBytes,
                                )
                                container.diagnostics.log("附件 Gecko 后重下成功[mode=$modeLabel, copied=${outcome.copiedBytes}B]: ${outcome.message}")
                                return@withContext outcome
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            activeCallRef.getAndSet(null)?.cancel()
                            throw cancelled
                        } catch (err: Throwable) {
                            postError = err
                            container.diagnostics.log("附件 Gecko 后重下中断[mode=$modeLabel]: ${err.javaClass.simpleName}: ${err.message}")
                        }
                    }
                    return@withContext SavedMediaOutcome(false, "保存失败：${postError?.message ?: fallbackReason}")
                } else {
                    val cleared = container.browser.clearChallenge(
                        reason = "download-image",
                        failedClearanceFp = failedFp,
                        requestHost = failedHost,
                    )
                    if (!cleared) {
                        return@withContext SavedMediaOutcome(false, "下载被安全校验拦截，请重试")
                    }
                    withContext(Dispatchers.Main) {
                        CookieManager.getInstance().flush()
                        container.sessionStore.syncFromWebView()
                    }
                    val postImageClients = listOf(activeClient, getSystemClient())
                    var postError: Throwable? = null
                    for (client in postImageClients) {
                        val req = buildDownloadRequest()
                        try {
                            val call = client.newCall(req)
                            activeCallRef.set(call)
                            val resp = try {
                                call.execute()
                            } finally {
                                activeCallRef.compareAndSet(call, null)
                            }
                            resp.use { r ->
                                if (!r.isSuccessful) {
                                    postError = java.io.IOException("HTTP ${r.code}")
                                    return@use
                                }
                                val body = r.body ?: throw java.io.IOException("响应内容为空")
                                val outcome = writeStreamToPublicStorage(
                                    inputStream = body.byteStream(),
                                    disposition = r.header("Content-Disposition"),
                                    finalUrl = r.request.url.toString(),
                                    contentType = r.header("Content-Type"),
                                    expectedBytes = body.contentLength(),
                                )
                                return@withContext outcome
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            activeCallRef.getAndSet(null)?.cancel()
                            throw cancelled
                        } catch (err: Throwable) {
                            postError = err
                        }
                    }
                    return@withContext SavedMediaOutcome(false, "保存失败：${postError?.message ?: "网络异常"}")
                }
            }
            SavedMediaOutcome(false, "保存失败：${lastError?.message ?: "未收到响应"}")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            activeCallRef.getAndSet(null)?.cancel()
            throw cancelled
        } catch (err: Throwable) {
            if (!asImage) container.diagnostics.log("附件保存异常: ${err.javaClass.simpleName}: ${err.message}")
            SavedMediaOutcome(false, "保存失败：${err.message ?: "网络异常"}")
        } finally {
            activeCallRef.getAndSet(null)?.cancel()
        }
    }
}

private fun resolveDownloadFileName(
    disposition: String?,
    finalUrl: String,
    suggestedName: String?,
    mimeType: String?,
    asImage: Boolean,
): String {
    val fromDisposition = disposition?.let { header ->
        val utf8Match = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)
        val stdMatch = Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)
        val raw = utf8Match?.groupValues?.getOrNull(1) ?: stdMatch?.groupValues?.getOrNull(1)
        raw?.let { runCatching { URLDecoder.decode(it.trim(), "UTF-8") }.getOrDefault(it.trim()) }
    }?.takeIf { it.isNotBlank() }

    val fromUrl = runCatching {
        Uri.parse(finalUrl).lastPathSegment?.trim()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    val cleanSuggested = suggestedName
        ?.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
        ?.trim()
        ?.takeIf { it.isNotBlank() && '.' in it && it.length <= 120 }

    var base = (fromDisposition ?: cleanSuggested ?: fromUrl ?: "linuxdo_${System.currentTimeMillis()}")
        .replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
        .trim()

    if ('.' !in base) {
        val ext = mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?: when (mimeType) {
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                else -> if (asImage) "jpg" else "bin"
            }
        base = "$base.$ext"
    }
    return base
}

// 全角字符按 2 个宽度计，近似视觉宽度，避免中文标签被误判为“短”。
private fun tagDisplayWidth(tag: String): Int =
    tag.fold(0) { width, char -> width + if (char.code >= 0x2E80) 2 else 1 }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicTagSelector(
    tags: List<String>,
    onOpenTag: (String) -> Unit,
) {
    val primaryTag = remember(tags) { tags.minBy(::tagDisplayWidth) }
    val hasMore = tags.size > 1
    var expanded by remember(tags) { mutableStateOf(false) }
    val isDark = IosTheme.colors.isDark
    val shape = RoundedCornerShape(8.dp)
    val pillBg = if (isDark) Color(0xFF2C2C2E) else IosTheme.colors.fieldBackground
    val borderColor = if (isDark) Color(0xFF48484A) else Color(0xFFD1D1D6)
    val textColor = IosTheme.colors.secondaryLabel
    val textStyle = IosTheme.type.footnote.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium)

    Box {
        Row(
            modifier = Modifier
                .height(IntrinsicSize.Min)
                .clip(shape)
                .border(0.75.dp, borderColor, shape)
                .background(pillBg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clickable { onOpenTag(primaryTag) }
                    .padding(start = 7.dp, end = if (hasMore) 5.dp else 7.dp, top = 2.5.dp, bottom = 2.5.dp)
                    .widthIn(max = 112.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("#", style = textStyle, color = IosTheme.colors.tertiaryLabel)
                Spacer(Modifier.width(2.dp))
                Text(
                    text = primaryTag,
                    style = textStyle,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (hasMore) {
                Box(
                    Modifier
                        .width(0.75.dp)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp)
                        .background(borderColor),
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 7.dp)
                        .semantics { contentDescription = "展开全部 ${tags.size} 个标签" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (expanded) "▴" else "▾", style = textStyle, color = textColor)
                }
            }
        }

        if (hasMore) {
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.background(IosTheme.colors.card),
            ) {
                FlowRow(
                    modifier = Modifier
                        .widthIn(max = 260.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { tag ->
                        val isCurrent = tag == primaryTag
                        Text(
                            text = "# $tag",
                            style = textStyle,
                            color = if (isCurrent) IosTheme.colors.accent else IosTheme.colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 236.dp)
                                .clip(shape)
                                .background(if (isCurrent) IosTheme.colors.accent.copy(alpha = 0.12f) else pillBg)
                                .border(
                                    0.75.dp,
                                    if (isCurrent) IosTheme.colors.accent.copy(alpha = 0.35f) else borderColor,
                                    shape,
                                )
                                .clickable {
                                    expanded = false
                                    onOpenTag(tag)
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicNotificationSelector(
    currentLevel: TopicNotificationLevel,
    onSelectLevel: (TopicNotificationLevel) -> Unit,
    enabled: Boolean,
) {
    var expanded by remember { mutableStateOf(false) }
    val isDark = IosTheme.colors.isDark
    val pillBg = if (isDark) Color(0xFF2C2C2E) else IosTheme.colors.fieldBackground
    val pillTextColor = if (isDark) Color(0xFFE5E5EA) else IosTheme.colors.label
    val selectorShape = RoundedCornerShape(8.dp)
    val selectorBorder = if (isDark) Color(0xFF48484A) else Color(0xFFD1D1D6)

    Box {
        Row(
            modifier = Modifier
                .height(26.dp)
                .clip(selectorShape)
                .background(pillBg)
                .border(0.75.dp, selectorBorder, selectorShape)
                .clickable(enabled = enabled) { expanded = true }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val dotColor = when (currentLevel) {
                TopicNotificationLevel.Watching -> Color(0xFF007AFF) // 蓝
                TopicNotificationLevel.Tracking -> Color(0xFF34C759) // 绿
                TopicNotificationLevel.Regular -> Color(0xFF8E8E93)  // 灰
                TopicNotificationLevel.Muted -> Color(0xFFFF3B30)    // 红
            }
            Box(Modifier.size(6.dp).background(dotColor, CircleShape))
            Text(
                text = "${currentLevel.badgeLabel} ▾",
                style = IosTheme.type.footnote.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                color = pillTextColor,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(IosTheme.colors.card),
        ) {
            TopicNotificationLevel.entries.forEach { level ->
                val isSelected = level == currentLevel
                DropdownMenuItem(
                    modifier = if (isSelected) Modifier.background(IosTheme.colors.accent.copy(alpha = 0.12f)) else Modifier,
                    text = {
                        Column(modifier = Modifier.padding(vertical = 2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TopicNotificationIcon(level)
                                Text(
                                    level.title,
                                    style = IosTheme.type.subheadline,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) IosTheme.colors.accent else IosTheme.colors.label,
                                )
                                if (isSelected) {
                                    Text("✓", style = IosTheme.type.caption, color = IosTheme.colors.accent, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(
                                level.description,
                                style = IosTheme.type.caption,
                                color = if (isDark) Color(0xFFB0B0B5) else IosTheme.colors.secondaryLabel,
                                maxLines = 2,
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelectLevel(level)
                    },
                )
            }
        }
    }
}

@Composable
private fun FlagDialog(
    post: Post,
    submitting: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (reasonId: Int, message: String?) -> Unit,
) {
    var selectedReason by remember(post.id) { mutableStateOf(PostFlagReason.Spam) }
    var customMessage by rememberSaveable(post.id) { mutableStateOf("") }

    Dialog(onDismissRequest = { if (!submitting) onDismiss() }) {
        Column(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 360.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(IosTheme.colors.card)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "举报楼层 #${post.postNumber}",
                style = IosTheme.type.headline,
                fontWeight = FontWeight.SemiBold,
                color = IosTheme.colors.label,
            )
            Text(
                "请选择举报原因，以便社区版主尽快核实处理：",
                style = IosTheme.type.footnote,
                color = IosTheme.colors.secondaryLabel,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PostFlagReason.entries.forEach { reason ->
                    val isSelected = selectedReason == reason
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) IosTheme.colors.fieldBackground else Color.Transparent)
                            .clickable(enabled = !submitting) { selectedReason = reason }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .border(
                                    1.5.dp,
                                    if (isSelected) IosTheme.colors.accent else IosTheme.colors.tertiaryLabel,
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(IosTheme.colors.accent, CircleShape)
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(reason.title, style = IosTheme.type.subheadline, fontWeight = FontWeight.Medium)
                            Text(reason.description, style = IosTheme.type.caption, color = IosTheme.colors.secondaryLabel)
                        }
                    }
                }
            }

            if (selectedReason.requiresMessage) {
                BasicTextField(
                    value = customMessage,
                    enabled = !submitting,
                    onValueChange = { customMessage = it },
                    textStyle = IosTheme.type.subheadline.copy(color = IosTheme.colors.label),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .padding(8.dp),
                    decorationBox = { innerTextField ->
                        if (customMessage.isEmpty()) {
                            Text("请详细说明需要版主处理的问题...", style = IosTheme.type.subheadline, color = IosTheme.colors.tertiaryLabel)
                        }
                        innerTextField()
                    }
                )
            }
            error?.let { Text(it, style = IosTheme.type.footnote, color = IosTheme.colors.destructive) }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(IosTheme.colors.fieldBackground)
                        .clickable(enabled = !submitting, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消", style = IosTheme.type.subheadline, color = IosTheme.colors.secondaryLabel)
                }
                val canSubmit = !submitting && (!selectedReason.requiresMessage || customMessage.isNotBlank())
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (canSubmit) IosTheme.colors.accent else IosTheme.colors.accent.copy(alpha = 0.4f))
                        .clickable(enabled = canSubmit) {
                            onSubmit(selectedReason.id, customMessage.trim().takeIf { selectedReason.requiresMessage })
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (submitting) "提交中…" else "提交", style = IosTheme.type.subheadline.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                }
            }
        }
    }
}

private data class PreparedPostBody(
    val source: Post,
    val blocks: List<CookedBlock>,
    val parts: List<List<CookedBlock>>,
    val images: List<ImageViewerItem>,
    val headings: List<CookedBlock.Heading>,
) {
    fun matches(post: Post): Boolean =
        source.cooked == post.cooked && source.polls == post.polls && source.pollsVotes == post.pollsVotes
}

private data class PostContentSlice(val row: TreePost, val body: PreparedPostBody?, val partIndex: Int) {
    val first: Boolean get() = partIndex == 0
    val last: Boolean get() = partIndex == (body?.parts?.lastIndex ?: 0)
    val key: Any get() = if (first) row.post.id else "part/${row.post.id}/$partIndex"
    val blocks: List<CookedBlock> get() = body?.parts?.getOrNull(partIndex).orEmpty()
}

/**
 * 顶栏浮在列表上方后，列表顶部留有等高的内容边距；完全落在这段边距里（被顶栏挡住）的条目不算可见，
 * 可见判定与顶栏独占一行时完全相同。
 */
private fun androidx.compose.foundation.lazy.LazyListLayoutInfo.itemsBelowTopInset(): List<androidx.compose.foundation.lazy.LazyListItemInfo> {
    val top = viewportStartOffset + beforeContentPadding
    return visibleItemsInfo.filter { it.offset + it.size > top }
}

private fun postIdFromListKey(key: Any?): Long? = when (key) {
    is Long -> key
    is String -> if (key.startsWith("part/")) key.substringAfter("part/").substringBefore('/').toLongOrNull() else null
    else -> null
}

private fun partIndexFromListKey(key: Any?): Int =
    if (key is String && key.startsWith("part/")) key.substringAfterLast('/').toIntOrNull() ?: 0 else 0

private fun containsHeading(blocks: List<CookedBlock>, anchor: String): Boolean = blocks.any {
    when (it) {
        is CookedBlock.Heading -> it.anchor == anchor
        is CookedBlock.Quote -> containsHeading(it.blocks, anchor)
        is CookedBlock.Details -> containsHeading(it.blocks, anchor)
        is CookedBlock.Spoiler -> containsHeading(it.blocks, anchor)
        is CookedBlock.Table -> it.rows.any { row -> row.any { cell -> containsHeading(cell.blocks, anchor) } }
        is CookedBlock.ListBlock -> it.entries.any { entry -> containsHeading(entry, anchor) }
        else -> false
    }
}

private fun collectHeadings(blocks: List<CookedBlock>): List<CookedBlock.Heading> = blocks.flatMap {
    when (it) {
        is CookedBlock.Heading -> listOf(it)
        is CookedBlock.Quote -> collectHeadings(it.blocks)
        is CookedBlock.Details -> collectHeadings(it.blocks)
        is CookedBlock.Spoiler -> collectHeadings(it.blocks)
        is CookedBlock.Table -> it.rows.flatMap { row -> row.flatMap { cell -> collectHeadings(cell.blocks) } }
        is CookedBlock.ListBlock -> it.entries.flatMap(::collectHeadings)
        else -> emptyList()
    }
}

@Composable
private fun PreparingPostBody() {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(3) { index ->
            Box(Modifier.fillMaxWidth(if (index == 2) 0.68f else 1f).height(9.dp)
                .clip(RoundedCornerShape(5.dp)).background(IosTheme.colors.separator.copy(alpha = 0.35f)))
        }
    }
}

private val SVG_OPEN_TAG_REGEX = Regex("<svg\\b([^>]*)>", RegexOption.IGNORE_CASE)
private val SVG_ATTR_WIDTH_REGEX = Regex("\\bwidth\\s*=\\s*[\"']\\s*([0-9]+(?:\\.[0-9]+)?)(?:px)?\\s*[\"']", RegexOption.IGNORE_CASE)
private val SVG_ATTR_HEIGHT_REGEX = Regex("\\bheight\\s*=\\s*[\"']\\s*([0-9]+(?:\\.[0-9]+)?)(?:px)?\\s*[\"']", RegexOption.IGNORE_CASE)

private fun extractSvgIntrinsicDp(svg: String): Pair<Float, Float>? {
    val attrs = SVG_OPEN_TAG_REGEX.find(svg)?.groupValues?.getOrNull(1) ?: return null
    val width = SVG_ATTR_WIDTH_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.takeIf { it > 0f } ?: return null
    val height = SVG_ATTR_HEIGHT_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.takeIf { it > 0f } ?: return null
    return width to height
}

internal sealed interface SignatureMediaState {
    data object Loading : SignatureMediaState
    data class Svg(
        val sanitizedMarkup: String,
        val aspectRatio: Float?,
        val intrinsicWidthDp: Float?,
        val intrinsicHeightDp: Float?,
    ) : SignatureMediaState
    data class Raster(val bytes: ByteArray) : SignatureMediaState
    data class Cooldown(val untilElapsedMs: Long, val retryWhenReady: Boolean = false) : SignatureMediaState
}

/**
 * 签名媒体单飞缓存与 429 防护加载器：
 * 1. 同帖/跨帖相同签名 URL 共享单飞请求与内存 LRU 缓存，避免列表滑动与多楼层重复发起 HTTP 请求；
 * 2. SVG 与位图都只下载一次，分别交给 InlineSvgView 或 Coil 解码，重定向及取消遵循同一规则；
 * 3. 冷请求限制 2 并发与 60ms 节拍；只有发送前门禁暂缓才自动等待，HTTP 失败不主动重试。
 */
internal object SignatureMediaLoader {
    private const val MAX_CACHE_ENTRIES = 128
    private const val MAX_CACHE_BYTES = 8 * 1_048_576
    private const val MAX_SVG_BYTES = 1_048_576
    private const val MAX_MEDIA_BYTES = 4 * 1_048_576
    private const val COLD_PACE_MS = 60L
    private const val DEFAULT_RATE_LIMIT_COOLDOWN_SEC = 60L
    private const val FAILURE_COOLDOWN_MS = 35_000L
    private const val MAIN_SITE_BUSY_DEFER_MS = 3_000L
    private const val MAX_SIGNATURE_REDIRECTS = 3

    private class InFlightEntry(val generation: Long) {
        val deferred = CompletableDeferred<SignatureMediaState>()
        lateinit var job: Job
    }

    private data class DownloadResponse(
        val status: Int,
        val url: okhttp3.HttpUrl,
        val headers: okhttp3.Headers,
        val bytes: ByteArray?,
    )

    private val loaderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val _generationFlow = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val generationFlow: kotlinx.coroutines.flow.StateFlow<Long> = _generationFlow
    private val memoryCache = object : LruCache<String, SignatureMediaState>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: SignatureMediaState): Int {
            val bytes = when (value) {
                is SignatureMediaState.Raster -> value.bytes.size
                is SignatureMediaState.Svg -> value.sanitizedMarkup.length * 2
                else -> 0
            }
            // 每项至少按 64 KiB 计入，缓存同时受 8 MiB 和 128 项约束。
            return bytes.coerceAtLeast(MAX_CACHE_BYTES / MAX_CACHE_ENTRIES)
        }
    }
    private val hostCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap<String, InFlightEntry>()
    private val inFlightLock = Any()
    private val coldSemaphore = Semaphore(permits = 2)
    private val paceMutex = Mutex()
    private var lastColdFetchAtElapsed = 0L

    fun peek(url: String): SignatureMediaState {
        val now = SystemClock.elapsedRealtime()
        val cached = synchronized(inFlightLock) { memoryCache.get(url) }
        if (cached != null) {
            if (cached !is SignatureMediaState.Cooldown || now < cached.untilElapsedMs) {
                return cached
            }
        }
        return activeNetworkCooldown(url, now) ?: SignatureMediaState.Loading
    }

    suspend fun loadOrAwait(
        url: String,
        container: org.linuxdo.android.AppContainer,
        expectedGeneration: Long = cacheGeneration.get(),
    ): SignatureMediaState {
        val entry = synchronized(inFlightLock) {
            if (cacheGeneration.get() != expectedGeneration) return SignatureMediaState.Cooldown(0L)
            val initial = peek(url)
            if (initial !is SignatureMediaState.Loading) return initial
            inFlight[url] ?: InFlightEntry(expectedGeneration).also { created ->
                val sessionGeneration = container.sessionStore.sessionGeneration
                created.job = loaderScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val result = try {
                            fetchOnce(url, container, created.generation, sessionGeneration)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: SiteImageGateInterceptor.ThrottledException) {
                            SignatureMediaState.Cooldown(
                                SystemClock.elapsedRealtime() + MAIN_SITE_BUSY_DEFER_MS,
                                retryWhenReady = true,
                            )
                        } catch (_: Exception) {
                            recordFailureCooldown(url, created.generation, FAILURE_COOLDOWN_MS)
                        }
                        synchronized(inFlightLock) {
                            created.deferred.complete(
                                if (cacheGeneration.get() == created.generation) result else SignatureMediaState.Cooldown(0L),
                            )
                        }
                    } finally {
                        synchronized(inFlightLock) {
                            created.deferred.complete(SignatureMediaState.Cooldown(0L))
                            if (inFlight[url] === created) inFlight.remove(url)
                        }
                    }
                }
                inFlight[url] = created
            }
        }
        entry.job.start()
        return entry.deferred.await()
    }

    fun markRasterError(url: String, expectedGeneration: Long) {
        recordFailureCooldown(url, expectedGeneration, FAILURE_COOLDOWN_MS)
    }

    fun clearAccountScopedCache() {
        val cancelledEntries = synchronized(inFlightLock) {
            val nextGen = cacheGeneration.incrementAndGet()
            memoryCache.evictAll()
            val list = inFlight.values.toList()
            inFlight.clear()
            _generationFlow.value = nextGen
            list
        }
        val fallback = SignatureMediaState.Cooldown(0L)
        cancelledEntries.forEach { entry ->
            entry.job.cancel()
            entry.deferred.complete(fallback)
        }
    }

    private fun activeNetworkCooldown(url: String, nowElapsed: Long): SignatureMediaState.Cooldown? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        val host = parsed.host.lowercase()
        val perHost = hostCooldownUntilMs[host]?.takeIf { nowElapsed < it } ?: 0L
        if (perHost > 0L) return SignatureMediaState.Cooldown(perHost)
        if (!SignaturePolicy.isSiteHostUrl(url)) return null
        val siteWait = SiteImageGateInterceptor.cooldownRemainingMs()
        return if (siteWait > 0L) SignatureMediaState.Cooldown(nowElapsed + siteWait, retryWhenReady = true) else null
    }

    private suspend fun executeCancellable(
        callFactory: okhttp3.Call.Factory,
        request: Request,
    ): DownloadResponse = suspendCancellableCoroutine { continuation ->
        val call = callFactory.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                if (!continuation.isActive) {
                    response.close()
                    return
                }
                // 响应体在回调内读完并关闭，取消同时覆盖等待响应头和读取 body 的阶段。
                val result = runCatching {
                    response.use {
                        DownloadResponse(
                            status = response.code,
                            url = response.request.url,
                            headers = response.headers,
                            bytes = if (response.isSuccessful) readBoundedBytes(response.body) else null,
                        )
                    }
                }
                if (continuation.isActive) continuation.resumeWith(result)
            }
        })
    }

    private suspend fun fetchOnce(
        url: String,
        container: org.linuxdo.android.AppContainer,
        expectedGen: Long,
        expectedSessionGeneration: Long,
    ): SignatureMediaState = coldSemaphore.withPermit {
        val recheck = peek(url)
        if (recheck !is SignatureMediaState.Loading) return recheck

        paceMutex.withLock {
            val now = SystemClock.elapsedRealtime()
            val wait = COLD_PACE_MS - (now - lastColdFetchAtElapsed)
            if (wait > 0L) delay(wait)
            lastColdFetchAtElapsed = SystemClock.elapsedRealtime()
        }

        val postPace = peek(url)
        if (postPace !is SignatureMediaState.Loading) return postPace

        var currentUrl = url.toHttpUrlOrNull() ?: return recordFailureCooldown(url, expectedGen, FAILURE_COOLDOWN_MS)
        repeat(MAX_SIGNATURE_REDIRECTS + 1) { redirects ->
            currentCoroutineContext().ensureActive()
            if (cacheGeneration.get() != expectedGen) {
                return SignatureMediaState.Cooldown(0L)
            }
            if (!SignaturePolicy.isAllowedImageUrl(currentUrl)) {
                return recordFailureCooldown(url, expectedGen, 300_000L)
            }
            val isSite = SignaturePolicy.isSiteHostUrl(currentUrl.toString())
            if (container.sessionStore.sessionGeneration != expectedSessionGeneration ||
                container.sessionStore.sessionChanging || container.sessionStore.isSessionRecoveryPending() ||
                (isSite && container.sessionStore.isClearanceRecoveryInProgress())
            ) {
                return SignatureMediaState.Cooldown(
                    SystemClock.elapsedRealtime() + MAIN_SITE_BUSY_DEFER_MS,
                    retryWhenReady = true,
                )
            }
            activeNetworkCooldown(currentUrl.toString(), SystemClock.elapsedRealtime())?.let { return it }
            val factory: okhttp3.Call.Factory = if (isSite) {
                container.imageHttpClient.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .retryOnConnectionFailure(false)
                    .callTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                    .apply {
                        // 故障拦截器会换用另一个客户端重发，不能让它绕过逐跳校验或当前 Call 的取消。
                        interceptors().removeAll { it is org.linuxdo.android.net.DohFailoverInterceptor }
                    }
                    .build()
            } else {
                externalNoRedirectCallFactory
            }
            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", container.sessionStore.userAgentOrNull() ?: container.userAgent)
                .header("Accept", "image/svg+xml,image/*;q=0.9,*/*;q=0.1")
                .tag(
                    org.linuxdo.android.net.ActiveSessionRequest::class.java,
                    org.linuxdo.android.net.ActiveSessionRequest(expectedSessionGeneration),
                )
                .tag(SiteImageGateInterceptor.SignatureRequest::class.java, SiteImageGateInterceptor.SignatureRequest)
                .build()

            val response = executeCancellable(factory, request)
            currentCoroutineContext().ensureActive()
            if (response.status in setOf(301, 302, 303, 307, 308)) {
                val location = response.headers["Location"]?.trim()?.takeIf { it.isNotEmpty() }
                val target = location?.let { response.url.resolve(it) }
                if (redirects >= MAX_SIGNATURE_REDIRECTS || target == null || !SignaturePolicy.isAllowedImageUrl(target)) {
                    return recordFailureCooldown(url, expectedGen, 300_000L)
                }
                currentUrl = target
            } else {
                val cfChallenge = response.headers["cf-mitigated"]
                    ?.contains("challenge", ignoreCase = true) == true
                if (response.status == 429 || (response.status in setOf(403, 503) && cfChallenge)) {
                    val waitMs = HttpHeaderUtils.rateLimitCooldownMs(
                        HttpHeaderUtils.parseRetryAfter(response.headers["Retry-After"]),
                        DEFAULT_RATE_LIMIT_COOLDOWN_SEC * 1_000L,
                    )
                    return recordHostAndUrlRateLimit(url, expectedGen, waitMs, response.url, cfChallenge)
                }
                if (response.status !in 200..299) {
                    return recordFailureCooldown(url, expectedGen, FAILURE_COOLDOWN_MS)
                }
                val contentType = response.headers["Content-Type"]?.lowercase().orEmpty()
                val bodyBytes = response.bytes?.takeIf { it.isNotEmpty() }
                    ?: return recordFailureCooldown(url, expectedGen, FAILURE_COOLDOWN_MS)
                val prefix = String(bodyBytes, 0, minOf(bodyBytes.size, 2_048), StandardCharsets.UTF_8).trimStart()
                val isSvg = contentType.contains("svg") ||
                    prefix.contains("<svg", ignoreCase = true)
                if (isSvg) {
                    if (bodyBytes.size > MAX_SVG_BYTES) return recordFailureCooldown(url, expectedGen, FAILURE_COOLDOWN_MS)
                    val sanitized = sanitizeSvgMarkup(bodyBytes.toString(StandardCharsets.UTF_8))
                    if (!sanitized.contains("</svg>", ignoreCase = true) || sanitized.length <= 32) {
                        return recordFailureCooldown(url, expectedGen, FAILURE_COOLDOWN_MS)
                    }
                    val intrinsic = extractSvgIntrinsicDp(sanitized)
                    val ratio = extractSvgAspectRatio(sanitized)
                        ?: intrinsic?.let { (w, h) -> if (h > 0f) w / h else null }
                    val state = SignatureMediaState.Svg(
                        sanitizedMarkup = sanitized,
                        aspectRatio = ratio,
                        intrinsicWidthDp = intrinsic?.first,
                        intrinsicHeightDp = intrinsic?.second,
                    )
                    cacheIfCurrent(url, expectedGen, state)
                    return state
                }
                return if (contentType.startsWith("image/") || contentType.isEmpty() || SignaturePolicy.isKnownRasterUrl(url)) {
                    SignatureMediaState.Raster(bodyBytes).also {
                        cacheIfCurrent(url, expectedGen, it)
                    }
                } else {
                    recordFailureCooldown(url, expectedGen, FAILURE_COOLDOWN_MS)
                }
            }
        }
        recordFailureCooldown(url, expectedGen, FAILURE_COOLDOWN_MS)
    }

    private fun readBoundedBytes(body: okhttp3.ResponseBody?): ByteArray? {
        if (body == null) return null
        val contentLength = body.contentLength()
        if (contentLength > MAX_MEDIA_BYTES) return null
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        body.byteStream().use { input ->
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_MEDIA_BYTES) return null
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }

    private fun recordFailureCooldown(url: String, expectedGen: Long, cooldownMs: Long): SignatureMediaState.Cooldown {
        val state = SignatureMediaState.Cooldown(SystemClock.elapsedRealtime() + cooldownMs)
        cacheIfCurrent(url, expectedGen, state)
        return state
    }

    private fun cacheIfCurrent(url: String, expectedGen: Long, state: SignatureMediaState) {
        synchronized(inFlightLock) {
            if (cacheGeneration.get() == expectedGen) memoryCache.put(url, state)
        }
    }

    private fun recordHostAndUrlRateLimit(
        url: String,
        expectedGen: Long,
        waitMs: Long,
        responseUrl: okhttp3.HttpUrl,
        cfChallenge: Boolean,
    ): SignatureMediaState.Cooldown {
        val now = SystemClock.elapsedRealtime()
        val until = now + waitMs
        hostCooldownUntilMs.merge(responseUrl.host.lowercase(), until) { old, incoming -> maxOf(old, incoming) }
        if (SignaturePolicy.isSiteHostUrl(responseUrl.toString())) {
            SiteImageGateInterceptor.recordImageCooldownMs(waitMs, responseUrl.encodedPath, cfChallenge)
        }
        val state = SignatureMediaState.Cooldown(until)
        cacheIfCurrent(url, expectedGen, state)
        return state
    }
}

@Composable
private fun PostSignatureBlock(
    rawSignature: String?,
    maxHeight: Dp,
    compact: Boolean = false,
) {
    val resolvedUrl = remember(rawSignature) { SignaturePolicy.resolveSignatureImageUrl(rawSignature) } ?: return
    val context = LocalContext.current
    val container = remember(context) { (context.applicationContext as App).container }
    val loaderGen by SignatureMediaLoader.generationFlow.collectAsState()
    var mediaState by remember(resolvedUrl, loaderGen) { mutableStateOf(SignatureMediaLoader.peek(resolvedUrl)) }
    var rasterFailed by remember(resolvedUrl, loaderGen) { mutableStateOf(false) }

    LaunchedEffect(resolvedUrl, loaderGen) {
        while (true) {
            val latest = SignatureMediaLoader.loadOrAwait(resolvedUrl, container, loaderGen)
            mediaState = latest
            if (latest !is SignatureMediaState.Cooldown || !latest.retryWhenReady) break
            delay((latest.untilElapsedMs - SystemClock.elapsedRealtime()).coerceIn(250L, 3_000L))
        }
    }

    when (val current = mediaState) {
        is SignatureMediaState.Svg -> {
            val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
            val availWidthDp = (screenWidthDp - if (compact) 56 else 32).coerceAtLeast(120).toFloat()
            val maxH = maxHeight.value.coerceAtLeast(24f)
            val ratio = (current.aspectRatio ?: 4.5f).coerceIn(0.5f, 16f)
            val effectiveWidthDp = current.intrinsicWidthDp?.let { minOf(availWidthDp, it) } ?: availWidthDp
            val fullWidthHeight = effectiveWidthDp / ratio
            val svgModifier = if (fullWidthHeight <= maxH) {
                if (current.intrinsicWidthDp != null && current.intrinsicWidthDp < availWidthDp) {
                    Modifier.width(current.intrinsicWidthDp.dp).aspectRatio(ratio)
                } else {
                    Modifier.fillMaxWidth().aspectRatio(ratio)
                }
            } else {
                Modifier.height(maxHeight).aspectRatio(ratio, matchHeightConstraintsFirst = true)
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                SignatureSeparator(compact = compact)
                InlineSvgView(
                    svgMarkup = current.sanitizedMarkup,
                    modifier = svgModifier,
                )
            }
        }
        is SignatureMediaState.Raster -> {
            if (!rasterFailed) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SignatureSeparator(compact = compact)
                    AsyncImage(
                        model = remember(resolvedUrl, loaderGen, current, context) {
                            ImageRequest.Builder(context)
                                .data(current.bytes)
                                .memoryCacheKey("signature:$loaderGen:$resolvedUrl")
                                .crossfade(false)
                                .build()
                        },
                        contentDescription = "用户签名",
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        onError = {
                            rasterFailed = true
                            SignatureMediaLoader.markRasterError(resolvedUrl, loaderGen)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 700.dp)
                            .heightIn(min = 24.dp, max = maxHeight)
                            .clip(RoundedCornerShape(6.dp)),
                    )
                }
            }
        }
        SignatureMediaState.Loading, is SignatureMediaState.Cooldown -> Unit
    }
}

@Composable
private fun SignatureSeparator(compact: Boolean) {
    Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(IosTheme.colors.separator.copy(alpha = 0.45f)),
    )
    Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
}
