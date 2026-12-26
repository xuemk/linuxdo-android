package org.linuxdo.android.ui.screen

import android.content.Context
import android.os.Build
import android.content.Intent
import android.content.SharedPreferences
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.net.toUri
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.linuxdo.android.App
import org.linuxdo.android.Config
import org.linuxdo.android.data.MiniAppDirectoryPage
import org.linuxdo.android.data.NativeMailCredentials
import org.linuxdo.android.data.NativeMailSummary
import org.linuxdo.android.data.NativeMailBody
import org.linuxdo.android.data.NativeMailDraft
import org.linuxdo.android.data.NativeMailRepository
import org.linuxdo.android.data.describeNativeMailError
import org.linuxdo.android.data.MiniAppEntry
import org.linuxdo.android.data.MiniAppLibraryState
import org.linuxdo.android.data.MiniAppSort
import org.linuxdo.android.net.gecko.GeckoAuthBridge
import org.linuxdo.android.net.gecko.LINKED_H5_CONTEXT_PREFIX
import org.linuxdo.android.net.NeedsInteractiveVerification
import org.linuxdo.android.net.gecko.GeckoManager
import org.linuxdo.android.ui.design.IosTheme
import org.linuxdo.android.ui.design.appGlassEffect
import org.linuxdo.android.ui.design.FullscreenDialog
import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val IN_APP_BOOTSTRAP_PATH = "/robots.txt"
private const val IN_APP_BOOTSTRAP_URL = "${Config.BASE_URL}$IN_APP_BOOTSTRAP_PATH"
const val LINUXDO_APPS_PLAZA_URL = "${Config.BASE_URL}/apps"

internal enum class ProfileWebApp(val url: String, val title: String) {
    Store("https://ldcstore.com/", "LDCstore"),
    Mail("https://webmail.linux.do/", "专属邮箱");

    fun contextId(accountId: Long): String = "$LINKED_H5_CONTEXT_PREFIX${name.lowercase()}-${accountId.coerceAtLeast(0L)}"

    companion object {
        fun fromUrl(value: String?): ProfileWebApp? {
            val parsed = value?.toHttpUrlOrNull() ?: return null
            if (!parsed.isHttps || parsed.port != 443 || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
            return entries.firstOrNull { it.url.toHttpUrlOrNull()?.host == parsed.host }
        }

        fun isServiceHost(host: String?): Boolean = entries.any {
            it.url.toHttpUrlOrNull()?.host == host?.lowercase()?.trimEnd('.')
        }
    }
}

internal object InAppViewport {
    fun isBootstrapUrl(value: String?): Boolean {
        val url = value?.toHttpUrlOrNull() ?: return false
        return url.scheme == "https" && url.host == Config.HOST && url.encodedPath == IN_APP_BOOTSTRAP_PATH
    }

    fun isChallengeTitle(title: String): Boolean = Regex(
        "^(just a moment|checking your browser|verifying you are human|请稍候|请稍等|正在验证(?:您的浏览器|您是否是真人|$)|attention required)",
        RegexOption.IGNORE_CASE,
    ).containsMatchIn(title.trim())

    fun canRevealTarget(url: String?): Boolean {
        val parsed = url?.toHttpUrlOrNull() ?: return false
        val appPage = isTrustedForumHost(parsed.host) && isMiniAppPath(parsed.encodedPath)
        return !isBootstrapUrl(url) && !appPage
    }

    fun shouldShowPage(
        bootstrapping: Boolean,
        ready: Boolean,
        challenge: Boolean,
        url: String?,
        revealTarget: Boolean = false,
    ): Boolean = challenge || (!isBootstrapUrl(url) &&
        ((!bootstrapping && ready) || (revealTarget && canRevealTarget(url))))

    fun bottomClipping(viewTop: Int, viewHeight: Int, visibleBottom: Int): Int {
        val height = viewHeight.coerceAtLeast(0).toLong()
        return (viewTop.toLong() + height - visibleBottom).coerceIn(0L, height).toInt()
    }
}

private fun isAppsPlazaUrl(value: String): Boolean = isTrustedForumUrl(value) &&
    value.toUri().path?.trimEnd('/') == "/apps"

private class MiniAppLibrary(
    private val preferences: SharedPreferences,
    private val accountId: Long,
    private val currentAccountId: () -> Long,
) {
    private val key = "mini_apps_library_$accountId"
    private val json = Json { ignoreUnknownKeys = true }
    var state by mutableStateOf(read())
        private set
    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
        if (changed == key || changed == null) state = read()
    }

    private fun read(): MiniAppLibraryState = runCatching {
        json.decodeFromString<MiniAppLibraryState>(preferences.getString(key, null) ?: "{}")
    }.getOrDefault(MiniAppLibraryState())

    fun update(change: (MiniAppLibraryState) -> MiniAppLibraryState) {
        if (currentAccountId() != accountId) return
        state = change(read())
        preferences.edit().putString(key, json.encodeToString(state)).apply()
    }
}

@Composable
private fun rememberMiniAppLibrary(): MiniAppLibrary {
    val app = LocalContext.current.applicationContext as App
    val preferences = app.container.preferences
    val store = app.container.sessionStore
    val accountId = store.currentUserId()
    val library = remember(preferences, accountId) { MiniAppLibrary(preferences, accountId, store::currentUserId) }
    DisposableEffect(library) {
        preferences.registerOnSharedPreferenceChangeListener(library.listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(library.listener) }
    }
    return library
}

@Composable
internal fun rememberMiniAppName(url: String): String? {
    if (isAppsPlazaUrl(url)) return "应用广场"
    val id = remember(url) { MiniAppEntry.idFromUrl(url) } ?: return null
    val app = LocalContext.current.applicationContext as App
    val store = app.container.sessionStore
    val accountId = store.currentUserId()
    val generation = store.sessionGeneration
    val library = rememberMiniAppLibrary()
    val cachedName = (library.state.recent + library.state.favorites)
        .firstOrNull { it.id == id && it.name.isNotBlank() && it.name != "小程序" }?.name
    var fetchedName by remember(id, accountId, generation) { mutableStateOf<String?>(null) }
    LaunchedEffect(id, accountId, generation) {
        val repository = app.container.topicRepository
        if (cachedName != null || repository.isRateLimitCoolingDown() || repository.isSilentPrefetchBackingOff()) {
            return@LaunchedEffect
        }
        try {
            val info = withContext(Dispatchers.IO) { repository.fetchMiniAppInfo(id, present = false) }
            if (store.currentUserId() == accountId && store.sessionGeneration == generation) {
                fetchedName = info?.name
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 名称仅用于提示，查询失败时保留链接，不打断用户或启动小程序。
        }
    }
    return fetchedName ?: cachedName
}

private enum class MiniAppSection(val title: String) {
    Home("应用广场"), Recent("最近使用的小程序"), Favorites("我的小程序"), Directory("应用广场");
}

private enum class MiniAppDragSource {
    Recent, Favorites
}

private enum class MiniAppDropZone {
    None, AddToFavorites, Delete
}

private class MiniAppDragSession(
    val source: MiniAppDragSource,
    val app: MiniAppEntry,
    initialFingerInRoot: Offset,
) {
    var fingerInRoot by mutableStateOf(initialFingerInRoot)
    var hoverZone by mutableStateOf(MiniAppDropZone.None)
}

@Composable
private fun MiniAppLauncher(onDismiss: () -> Unit, onOpen: (MiniAppEntry) -> Unit, onVerify: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as App
    val accountId = app.container.sessionStore.currentUserId()
    val library = rememberMiniAppLibrary()
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current

    var section by rememberSaveable { mutableStateOf(MiniAppSection.Home) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(MiniAppSort.Latest) }
    var plazaGridMode by rememberSaveable { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var dragSession by remember { mutableStateOf<MiniAppDragSession?>(null) }

    val directoryVisible = section == MiniAppSection.Directory
    var directoryApps by remember(accountId, query, sort) { mutableStateOf<List<MiniAppEntry>>(emptyList()) }
    var page by remember(accountId, query, sort) { mutableStateOf(0) }
    var hasMore by remember(accountId, query, sort) { mutableStateOf(false) }
    var loading by remember(accountId, query, sort) { mutableStateOf(true) }
    var failure by remember(accountId, query, sort) { mutableStateOf<String?>(null) }
    var needsVerification by remember(accountId, query, sort) { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    val listState = rememberLazyListState()

    var rootOriginInWindow by remember { mutableStateOf(Offset.Zero) }
    var rootSizePx by remember { mutableStateOf(Size.Zero) }
    val recentSlotRects = remember { mutableMapOf<Int, Rect>() }
    val favoriteSlotRects = remember { mutableMapOf<Int, Rect>() }
    val dropBarHeightPx = with(density) { 60.dp.toPx() }
    val screenHeightPx = remember(context) {
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
            .defaultDisplay.getRealMetrics(metrics)
        metrics.heightPixels
    }
    var bottomOverflowPx by remember { mutableStateOf(0) }

    fun back() {
        when {
            showFilterSheet -> showFilterSheet = false
            dragSession != null -> dragSession = null
            section == MiniAppSection.Directory -> {
                query = ""
                focusManager.clearFocus()
                section = MiniAppSection.Home
            }
            section != MiniAppSection.Home -> section = MiniAppSection.Home
            else -> onDismiss()
        }
    }

    fun open(appEntry: MiniAppEntry) {
        library.update { it.visit(appEntry) }
        onOpen(appEntry)
    }

    fun handleDragMove(session: MiniAppDragSession, newFingerInRoot: Offset) {
        session.fingerInRoot = newFingerInRoot
        val fingerLocal = newFingerInRoot - rootOriginInWindow
        val visibleBottom = rootSizePx.height - bottomOverflowPx
        val inBottomDrop = rootSizePx.height > 0f && fingerLocal.y >= (visibleBottom - dropBarHeightPx)
        val newZone = when {
            !inBottomDrop -> MiniAppDropZone.None
            session.source == MiniAppDragSource.Recent -> {
                if (fingerLocal.x < rootSizePx.width / 2f) MiniAppDropZone.AddToFavorites
                else MiniAppDropZone.Delete
            }
            else -> MiniAppDropZone.Delete
        }
        if (newZone != session.hoverZone) {
            session.hoverZone = newZone
            if (newZone != MiniAppDropZone.None) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
        if (!inBottomDrop) {
            val slots = if (session.source == MiniAppDragSource.Recent) recentSlotRects else favoriteSlotRects
            val currentList = if (session.source == MiniAppDragSource.Recent) library.state.recent else library.state.favorites
            val fromIndex = currentList.indexOfFirst { it.id == session.app.id }
            val targetEntry = slots.entries.firstOrNull { (_, rect) -> rect.contains(newFingerInRoot) }
            val toIndex = targetEntry?.key ?: -1
            if (fromIndex >= 0 && toIndex in currentList.indices && toIndex != fromIndex) {
                library.update { state ->
                    if (session.source == MiniAppDragSource.Recent) state.reorderRecent(fromIndex, toIndex)
                    else state.reorderFavorite(fromIndex, toIndex)
                }
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    fun handleDragEnd(session: MiniAppDragSession) {
        when (session.hoverZone) {
            MiniAppDropZone.AddToFavorites -> {
                val alreadyExists = library.state.favorites.any { it.id == session.app.id }
                library.update { it.addFavorite(session.app) }
                Toast.makeText(
                    context,
                    if (alreadyExists) "已在我的小程序中" else "已添加到我的小程序",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            MiniAppDropZone.Delete -> {
                library.update { state ->
                    if (session.source == MiniAppDragSource.Recent) state.removeRecent(session.app.id)
                    else state.removeFavorite(session.app.id)
                }
                Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
            }
            MiniAppDropZone.None -> Unit
        }
        dragSession = null
    }

    LaunchedEffect(section, query, sort) { listState.scrollToItem(0) }
    LaunchedEffect(directoryVisible, accountId, query, sort, page, retry) {
        if (!directoryVisible) return@LaunchedEffect
        loading = true
        failure = null
        needsVerification = false
        try {
            if (query.isNotBlank() && page == 0) delay(280)
            val result: MiniAppDirectoryPage = withContext(Dispatchers.IO) {
                app.container.topicRepository.fetchMiniApps(query, page, sort)
            }
            if (app.container.sessionStore.currentUserId() != accountId) return@LaunchedEffect
            directoryApps = (if (page == 0) result.apps else directoryApps + result.apps).distinctBy { it.id }
            hasMore = result.hasMore
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            needsVerification = error is NeedsInteractiveVerification
            failure = if (needsVerification) "完成安全验证" else "小程序加载失败，请重试"
        } finally {
            loading = false
        }
    }

    FullscreenDialog(onDismissRequest = ::back, darkSystemBars = true) {
        BackHandler(onBack = ::back)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1E1E29), Color(0xFF252433), Color(0xFF2E2C3E))))
                .safeDrawingPadding()
                .onGloballyPositioned { coords ->
                    rootOriginInWindow = coords.positionInRoot()
                    rootSizePx = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                },
        ) {
            // 部分机型上 Dialog 窗口整体下移了状态栏高度、底部被挤出屏幕，这里实测溢出量并补到底部，
            // 保证底部的收起条 / 拖拽操作栏完整可见；没有溢出时补偿为 0。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        val bottomOnScreen = coords.positionOnScreen().y + coords.size.height
                        bottomOverflowPx = (bottomOnScreen - screenHeightPx).roundToInt().coerceAtLeast(0)
                    },
            ) {
            Column(Modifier.fillMaxSize().padding(bottom = with(density) { bottomOverflowPx.toDp() })) {
                if (directoryVisible) {
                    MiniAppPlazaTopBar(
                        query = query,
                        onBack = ::back,
                        onOpenFilter = {
                            focusManager.clearFocus()
                            showFilterSheet = true
                        },
                        onQueryChange = { query = it },
                    )
                } else {
                    // 微信风格顶部标题栏：主界面居中显示「应用广场」，二级列表左上角带返回箭头
                    Box(Modifier.fillMaxWidth().height(52.dp)) {
                        if (section != MiniAppSection.Home) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 8.dp)
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable { back() }
                                    .semantics { contentDescription = "返回" },
                                contentAlignment = Alignment.Center,
                            ) {
                                WeChatBackChevron(Color.White.copy(alpha = 0.85f))
                            }
                        }
                        Text(
                            text = section.title,
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    // 点击搜索：进入「所有小程序」列表并直接聚焦搜索框
                    MiniAppSearchEntry(
                        onClick = {
                            query = ""
                            section = MiniAppSection.Directory
                        },
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    userScrollEnabled = dragSession == null,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 6.dp,
                        bottom = 24.dp,
                    ),
                ) {
                    if (directoryVisible) {
                        val favoriteIds = library.state.favorites.map { it.id }.toSet()
                        if (plazaGridMode) {
                            items(directoryApps.chunked(3), key = { row -> "plaza_grid_${row.first().id}" }) { row ->
                                MiniAppPlazaGridRow(
                                    apps = row,
                                    favorites = favoriteIds,
                                    onOpen = ::open,
                                    onToggleFavorite = { entry ->
                                        val added = entry.id !in favoriteIds
                                        library.update { it.toggleFavorite(entry) }
                                        Toast.makeText(
                                            context,
                                            if (added) "已添加到我的小程序" else "已从我的小程序移除",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                )
                            }
                        } else {
                            items(directoryApps, key = { item -> "plaza_list_${item.id}" }) { item ->
                                MiniAppPlazaListRow(
                                    app = item,
                                    isFavorite = item.id in favoriteIds,
                                    onOpen = { open(item) },
                                    onToggleFavorite = {
                                        val added = item.id !in favoriteIds
                                        library.update { it.toggleFavorite(item) }
                                        Toast.makeText(
                                            context,
                                            if (added) "已添加到我的小程序" else "已从我的小程序移除",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                )
                            }
                        }
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                when {
                                    loading -> CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        color = Color.White.copy(alpha = 0.85f),
                                        strokeWidth = 2.dp,
                                    )
                                    failure != null -> TextButton(onClick = { if (needsVerification) onVerify() else retry++ }) {
                                        Text(failure.orEmpty(), color = Color.White)
                                    }
                                    hasMore -> TextButton(onClick = { page++ }) {
                                        Text("加载更多小程序", color = Color.White.copy(alpha = 0.8f))
                                    }
                                    directoryApps.isEmpty() -> Text(
                                        text = if (sort == MiniAppSort.Favorites) "暂无已收藏的小程序" else "没有找到匹配的小程序",
                                        color = Color.White.copy(alpha = 0.5f),
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                        }
                    } else {
                        // 主界面：最近使用 / 我的小程序各展示前 8 个；点「更多」进入对应的完整列表页
                        val showHeaders = section == MiniAppSection.Home
                        if (section != MiniAppSection.Favorites) {
                            if (showHeaders) {
                                item {
                                    MiniAppSectionHeader(
                                        title = "最近使用的小程序",
                                        onMore = { section = MiniAppSection.Recent },
                                    )
                                }
                            }
                            val recent = if (showHeaders) library.state.recent.take(8) else library.state.recent
                            if (recent.isEmpty()) {
                                item {
                                    MiniAppEmptyRow(
                                        message = "暂未使用过小程序，点击上方搜索浏览全部小程序",
                                        onClick = { section = MiniAppSection.Directory },
                                    )
                                }
                            } else {
                                val rows = recent.withIndex().chunked(4)
                                items(rows.size, key = { rowIndex -> "recent_row_$rowIndex" }) { rowIndex ->
                                    val row = rows[rowIndex]
                                    MiniAppDraggableGridRow(
                                        items = row,
                                        source = MiniAppDragSource.Recent,
                                        draggedAppId = dragSession?.app?.id,
                                        rootOrigin = rootOriginInWindow,
                                        slotRects = recentSlotRects,
                                        onOpen = ::open,
                                        onDragStart = { entry, fingerInRoot ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragSession = MiniAppDragSession(MiniAppDragSource.Recent, entry, fingerInRoot)
                                        },
                                        onDragMove = { delta ->
                                            dragSession?.let { session ->
                                                handleDragMove(session, session.fingerInRoot + delta)
                                            }
                                        },
                                        onDragEnd = {
                                            dragSession?.let(::handleDragEnd)
                                        },
                                        onDragCancel = { dragSession = null },
                                    )
                                }
                            }
                        }
                        if (section != MiniAppSection.Recent) {
                            if (showHeaders) {
                                item {
                                    MiniAppSectionHeader(
                                        title = "我的小程序",
                                        onMore = { section = MiniAppSection.Favorites },
                                    )
                                }
                            }
                            val favorites = if (showHeaders) library.state.favorites.take(8) else library.state.favorites
                            if (favorites.isEmpty()) {
                                item {
                                    MiniAppEmptyRow(
                                        message = "长按拖动最近使用的小程序到底部，或在搜索里添加常用小程序",
                                        onClick = { section = MiniAppSection.Directory },
                                    )
                                }
                            } else {
                                val rows = favorites.withIndex().chunked(4)
                                items(rows.size, key = { rowIndex -> "favorite_row_$rowIndex" }) { rowIndex ->
                                    val row = rows[rowIndex]
                                    MiniAppDraggableGridRow(
                                        items = row,
                                        source = MiniAppDragSource.Favorites,
                                        draggedAppId = dragSession?.app?.id,
                                        rootOrigin = rootOriginInWindow,
                                        slotRects = favoriteSlotRects,
                                        onOpen = ::open,
                                        onDragStart = { entry, fingerInRoot ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragSession = MiniAppDragSession(MiniAppDragSource.Favorites, entry, fingerInRoot)
                                        },
                                        onDragMove = { delta ->
                                            dragSession?.let { session ->
                                                handleDragMove(session, session.fingerInRoot + delta)
                                            }
                                        },
                                        onDragEnd = {
                                            dragSession?.let(::handleDragEnd)
                                        },
                                        onDragCancel = { dragSession = null },
                                    )
                                }
                            }
                        }
                    }
                }

                // 底部区域：拖拽时显示微信同款底栏（添加为我的小程序 / 删除），常态显示微信式圆角收起条
                val activeDrag = dragSession
                if (activeDrag != null) {
                    WeChatDragBottomBar(
                        source = activeDrag.source,
                        hoverZone = activeDrag.hoverZone,
                        alreadyFavorited = library.state.favorites.any { it.id == activeDrag.app.id },
                    )
                } else if (section == MiniAppSection.Home) {
                    var upwardDrag by remember { mutableFloatStateOf(0f) }
                    val closeThreshold = with(density) { 36.dp.toPx() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                            .background(Color(0xFF3A3949).copy(alpha = 0.92f))
                            .pointerInput(closeThreshold) {
                                detectVerticalDragGestures(
                                    onDragStart = { upwardDrag = 0f },
                                    onDragEnd = { if (upwardDrag < -closeThreshold) onDismiss() },
                                    onVerticalDrag = { change, amount ->
                                        upwardDrag += amount
                                        change.consume()
                                    },
                                )
                            }
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "LINUX DO",
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            }

            // 自由拖拽时跟随手指悬浮放大的小程序图标（微信同款）
            dragSession?.let { active ->
                val iconSizeDp = 62.dp
                val halfSizePx = with(density) { (iconSizeDp / 2).toPx() }
                val localFinger = active.fingerInRoot - rootOriginInWindow
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (localFinger.x - halfSizePx).roundToInt(),
                                y = (localFinger.y - halfSizePx).roundToInt(),
                            )
                        }
                        .size(iconSizeDp)
                        .graphicsLayer {
                            scaleX = 1.12f
                            scaleY = 1.12f
                            alpha = 0.95f
                        }
                        .shadow(16.dp, CircleShape),
                ) {
                    MiniAppIcon(active.app, Modifier.fillMaxSize())
                }
            }

            // 应用广场底部「筛选应用」面板（对齐截图：最热、最新上线、评分最高、使用最多、已收藏）
            if (showFilterSheet) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { showFilterSheet = false },
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                        .background(IosTheme.colors.card)
                        .clickable(enabled = false) {}
                        .padding(top = 10.dp, bottom = 20.dp + with(density) { bottomOverflowPx.toDp() }),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(IosTheme.colors.secondaryLabel.copy(alpha = 0.35f)),
                    )
                    Text(
                        text = "筛选应用",
                        color = IosTheme.colors.label,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 14.dp, bottom = 10.dp),
                    )
                    MiniAppSort.entries.forEach { option ->
                        val selected = sort == option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    sort = option
                                    page = 0
                                    showFilterSheet = false
                                }
                                .padding(horizontal = 24.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = option.label,
                                color = IosTheme.colors.label,
                                fontSize = 16.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Canvas(Modifier.size(18.dp)) {
                                    val path = Path().apply {
                                        moveTo(size.width * 0.16f, size.height * 0.52f)
                                        lineTo(size.width * 0.42f, size.height * 0.78f)
                                        lineTo(size.width * 0.85f, size.height * 0.24f)
                                    }
                                    drawPath(
                                        path = path,
                                        color = Color(0xFFF59E0B),
                                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                    )
                                }
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp)
                            .height(0.5.dp)
                            .background(IosTheme.colors.separator),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                plazaGridMode = !plazaGridMode
                                showFilterSheet = false
                            }
                            .padding(horizontal = 24.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (plazaGridMode) "切换为列表视图" else "切换为宫格视图",
                            color = IosTheme.colors.label,
                            fontSize = 16.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniAppSectionHeader(title: String, onMore: (() -> Unit)?, moreLabel: String = "更多 ›") {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (onMore != null) Text(moreLabel, color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onMore).padding(horizontal = 4.dp, vertical = 8.dp))
    }
}

@Composable
private fun MiniAppEmptyRow(message: String, onClick: (() -> Unit)? = null) {
    Text(message, color = Color.White.copy(alpha = 0.4f), fontSize = 13.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 22.dp, horizontal = 8.dp), textAlign = TextAlign.Center)
}

/**
 * 微信风格 4 列图标行：长按后图标脱离原位并跟随手指，移动时在同一分区内实时换位，
 * 拖到底部操作栏松手则添加到「我的小程序」或删除。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniAppDraggableGridRow(
    items: List<IndexedValue<MiniAppEntry>>,
    source: MiniAppDragSource,
    draggedAppId: String?,
    rootOrigin: Offset,
    slotRects: MutableMap<Int, Rect>,
    onOpen: (MiniAppEntry) -> Unit,
    onDragStart: (MiniAppEntry, Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { (index, entry) ->
            var bounds by remember { mutableStateOf(Rect.Zero) }
            val currentEntry by androidx.compose.runtime.rememberUpdatedState(entry)
            androidx.compose.runtime.DisposableEffect(source, index) {
                onDispose { slotRects.remove(index) }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .onGloballyPositioned { coords ->
                        val rect = coords.boundsInRoot()
                        bounds = rect
                        slotRects[index] = rect
                    }
                    .graphicsLayer { alpha = if (entry.id == draggedAppId) 0f else 1f }
                    .pointerInput(source) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { localOffset ->
                                onDragStart(currentEntry, bounds.topLeft + localOffset)
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onDragMove(dragAmount)
                            },
                            onDragEnd = onDragEnd,
                            onDragCancel = onDragCancel,
                        )
                    }
                    .clickable { onOpen(entry) }
                    .semantics { contentDescription = entry.name },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MiniAppIcon(
                    app = entry,
                    modifier = Modifier.size(54.dp).border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = entry.name,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
        repeat(4 - items.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun MiniAppPlazaCircleButton(description: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { icon() }
}

/** 「所有小程序」顶栏：圆形返回 + 展开的搜索框（进入即聚焦）+ 筛选按钮。 */
@Composable
private fun MiniAppPlazaTopBar(
    query: String,
    onBack: () -> Unit,
    onOpenFilter: () -> Unit,
    onQueryChange: (String) -> Unit,
) {
    val tint = Color.White.copy(alpha = 0.92f)
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    Row(
        modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MiniAppPlazaCircleButton("返回", onBack) { WeChatBackChevron(tint) }
        MiniAppSearchField(
            query = query,
            onQueryChange = onQueryChange,
            modifier = Modifier.weight(1f),
            focusRequester = focusRequester,
        )
        MiniAppPlazaCircleButton("筛选应用", onOpenFilter) {
            Canvas(Modifier.size(20.dp)) {
                drawLine(tint, Offset(size.width * 0.15f, size.height * 0.28f), Offset(size.width * 0.85f, size.height * 0.28f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(size.width * 0.28f, size.height * 0.52f), Offset(size.width * 0.72f, size.height * 0.52f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(size.width * 0.42f, size.height * 0.76f), Offset(size.width * 0.58f, size.height * 0.76f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

/** 主界面的搜索入口：只负责点击跳转，占位文字与放大镜整体居中（微信样式）。 */
@Composable
private fun MiniAppSearchEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val hint = Color.White.copy(alpha = 0.45f)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "搜索小程序" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            drawCircle(hint, size.width * 0.34f, Offset(size.width * 0.4f, size.height * 0.4f), style = Stroke(1.4.dp.toPx()))
            drawLine(hint, Offset(size.width * 0.66f, size.height * 0.66f), Offset(size.width, size.height), strokeWidth = 1.4.dp.toPx())
        }
        Spacer(Modifier.width(6.dp))
        Text("搜索小程序", color = hint, fontSize = 15.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniAppPlazaGridRow(
    apps: List<MiniAppEntry>,
    favorites: Set<String>,
    onOpen: (MiniAppEntry) -> Unit,
    onToggleFavorite: (MiniAppEntry) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        apps.forEach { entry ->
            val saved = entry.id in favorites
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(onClick = { onOpen(entry) }, onLongClick = { onToggleFavorite(entry) },
                        onLongClickLabel = if (saved) "从我的小程序移除" else "添加到我的小程序")
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    MiniAppIcon(entry, Modifier.size(68.dp), RoundedCornerShape(16.dp))
                    if (saved) {
                        Box(
                            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(20.dp)
                                .background(Color(0xFF07C160), CircleShape).border(1.5.dp, Color(0xFF252433), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.size(10.dp)) {
                                val path = Path().apply {
                                    moveTo(size.width * 0.1f, size.height * 0.52f)
                                    lineTo(size.width * 0.4f, size.height * 0.82f)
                                    lineTo(size.width * 0.92f, size.height * 0.2f)
                                }
                                drawPath(path, Color.White, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(entry.name, color = Color.White.copy(alpha = 0.92f), fontSize = 12.5.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, lineHeight = 16.sp)
            }
        }
        repeat(3 - apps.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun MiniAppPlazaListRow(
    app: MiniAppEntry,
    isFavorite: Boolean,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniAppIcon(app, Modifier.size(52.dp), RoundedCornerShape(13.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(app.name, color = Color.White.copy(alpha = 0.95f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val stats = buildList {
                app.ratingAverage?.takeIf { (app.ratingCount ?: 0L) > 0L }?.let { add("★ ${"%.1f".format(it)}") }
                app.usageCount?.let { add("${it} 次使用") }
            }.joinToString("  ·  ")
            if (stats.isNotEmpty()) Text(stats, color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, maxLines = 1)
        }
        Text(
            text = if (isFavorite) "已添加" else "添加",
            color = if (isFavorite) Color.White.copy(alpha = 0.5f) else Color(0xFF07C160),
            fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onToggleFavorite)
                .padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

/** 微信同款拖拽底栏：最近分区左侧「添加为我的小程序」灰块 + 右侧红色「删除」，我的分区整条红色删除。 */
@Composable
private fun WeChatDragBottomBar(
    source: MiniAppDragSource,
    hoverZone: MiniAppDropZone,
    alreadyFavorited: Boolean,
) {
    val deleteColor = if (hoverZone == MiniAppDropZone.Delete) Color(0xFFFA5151) else Color(0xFFE64340)
    Row(Modifier.fillMaxWidth().height(60.dp)) {
        if (source == MiniAppDragSource.Recent) {
            val addColor = if (hoverZone == MiniAppDropZone.AddToFavorites) Color(0xFF5E5C72) else Color(0xFF454456)
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().background(addColor),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Canvas(Modifier.size(20.dp)) {
                    val dot = 3.dp.toPx()
                    drawCircle(Color.White, dot, Offset(size.width * 0.28f, size.height * 0.28f))
                    drawCircle(Color.White, dot, Offset(size.width * 0.72f, size.height * 0.28f))
                    drawCircle(Color.White, dot, Offset(size.width * 0.28f, size.height * 0.72f))
                    drawLine(Color.White, Offset(size.width * 0.9f, size.height * 0.9f), Offset(size.width * 0.62f, size.height * 0.62f),
                        strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (alreadyFavorited) "已在我的小程序中" else "拖动到此处添加为我的小程序",
                    color = Color.White, fontSize = 11.5.sp, maxLines = 1,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight().background(deleteColor),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Canvas(Modifier.size(20.dp)) {
                val stroke = 1.7.dp.toPx()
                drawLine(Color.White, Offset(size.width * 0.12f, size.height * 0.24f), Offset(size.width * 0.88f, size.height * 0.24f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(size.width * 0.38f, size.height * 0.1f), Offset(size.width * 0.62f, size.height * 0.1f), strokeWidth = stroke, cap = StrokeCap.Round)
                val body = Path().apply {
                    moveTo(size.width * 0.22f, size.height * 0.24f)
                    lineTo(size.width * 0.28f, size.height * 0.9f)
                    lineTo(size.width * 0.72f, size.height * 0.9f)
                    lineTo(size.width * 0.78f, size.height * 0.24f)
                }
                drawPath(body, Color.White, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawLine(Color.White, Offset(size.width * 0.42f, size.height * 0.42f), Offset(size.width * 0.42f, size.height * 0.72f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(size.width * 0.58f, size.height * 0.42f), Offset(size.width * 0.58f, size.height * 0.72f), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            Spacer(Modifier.height(4.dp))
            Text("删除", color = Color.White, fontSize = 12.sp)
        }
    }
}

@Composable
private fun MiniAppIcon(
    app: MiniAppEntry,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = CircleShape,
) {
    val colors = listOf(Color(0xFF487CE0), Color(0xFF16AC82), Color(0xFFE5794F), Color(0xFF9471CF))
    val color = colors[(app.id.hashCode() and Int.MAX_VALUE) % colors.size]
    val placeholder: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(color), contentAlignment = Alignment.Center) {
            Text(app.name.take(1), fontSize = 20.sp, fontWeight = FontWeight.Medium, color = Color.White)
        }
    }
    coil.compose.SubcomposeAsyncImage(model = app.iconUrl, contentDescription = null, modifier = modifier.clip(shape),
        contentScale = androidx.compose.ui.layout.ContentScale.Crop, loading = { placeholder() }, error = { placeholder() })
}

/** 微信式搜索框：未聚焦且无内容时占位文字与放大镜整体居中，聚焦或输入后左对齐并出现清空按钮。 */
@Composable
private fun MiniAppSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val requester = focusRequester ?: remember { androidx.compose.ui.focus.FocusRequester() }
    val idle = query.isEmpty() && !focused
    val hint = Color.White.copy(alpha = 0.45f)
    BasicTextField(value = query, onValueChange = onQueryChange, singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
        modifier = modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.08f))
            .focusRequester(requester).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = "搜索小程序" },
        decorationBox = { field ->
            Row(
                modifier = Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                ) { requester.requestFocus() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (idle) Arrangement.Center else Arrangement.Start,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    drawCircle(hint, size.width * 0.34f, Offset(size.width * 0.4f, size.height * 0.4f), style = Stroke(1.4.dp.toPx()))
                    drawLine(hint, Offset(size.width * 0.66f, size.height * 0.66f), Offset(size.width, size.height), strokeWidth = 1.4.dp.toPx())
                }
                Spacer(Modifier.width(if (idle) 6.dp else 10.dp))
                if (idle) {
                    Text("搜索小程序", color = hint, fontSize = 15.sp)
                    Box(Modifier.width(1.dp)) { field() }
                } else {
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("搜索小程序", color = hint, fontSize = 15.sp)
                        field()
                    }
                    if (query.isNotEmpty()) Text("×", color = Color.White.copy(alpha = 0.65f), fontSize = 21.sp,
                        modifier = Modifier.clickable { onQueryChange("") }.padding(start = 12.dp).semantics { contentDescription = "清空搜索" })
                }
            }
        })
}

fun normalizeInAppTargetUrl(rawUrl: String?): String? {
    val parsed = rawUrl?.trim()?.takeIf { it.isNotEmpty() }?.toHttpUrlOrNull() ?: return null
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
    val standardPort = (parsed.isHttps && parsed.port == 443) || (parsed.scheme == "http" && parsed.port == 80)
    if (!standardPort) return null
    val candidate = (if (parsed.isHttps) parsed else parsed.newBuilder().scheme("https").port(443).build()).toString()
    return if (ProfileWebApp.fromUrl(candidate) != null || isTrustedForumUrl(candidate)) candidate else null
}

internal fun isMiniAppPath(rawPath: String?): Boolean {
    val path = rawPath?.lowercase().orEmpty()
    return path == "/apps" || path.startsWith("/apps/") ||
        path == "/apps-sandbox" || path.startsWith("/apps-sandbox/")
}

internal fun miniAppInstanceKey(rawUrl: String?): String? {
    MiniAppEntry.idFromUrl(rawUrl)?.let { id ->
        return "${if (MiniAppEntry.isSandboxUrl(rawUrl)) "sandbox" else "app"}:$id"
    }
    val url = rawUrl?.toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.host != Config.HOST || url.port != 443 ||
        url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    val segments = url.pathSegments.dropLastWhile(String::isEmpty)
    return if (segments.size >= 2 && segments[0].equals("apps-sandbox", ignoreCase = true) && segments[1].isNotBlank()) {
        "sandbox:${segments[1]}"
    } else null
}

internal fun isMiniAppInstanceUrl(rawUrl: String?): Boolean = miniAppInstanceKey(rawUrl) != null

fun miniAppBadgeLabelForUrl(rawUrl: String?): String? {
    val normalized = normalizeInAppTargetUrl(rawUrl) ?: return null
    ProfileWebApp.fromUrl(normalized)?.let { return "${it.title} · 小程序" }
    if (MiniAppEntry.isSandboxUrl(normalized)) return "linux.do · 沙箱小程序"
    if (isLinuxDoMiniAppUrl(normalized)) return "linux.do · 小程序"
    return null
}

fun isInAppMiniAppUrl(rawUrl: String?): Boolean = miniAppBadgeLabelForUrl(rawUrl) != null

fun shouldOpenInAppBrowser(rawUrl: String?): Boolean = normalizeInAppTargetUrl(rawUrl) != null

fun isLinuxDoMiniAppUrl(rawUrl: String?): Boolean =
    isTrustedForumUrl(rawUrl) && isMiniAppPath(rawUrl?.toUri()?.path)

private fun defaultMiniAppTitle(url: String, initialTitle: String?): String {
    if (!initialTitle.isNullOrBlank()) return initialTitle
    ProfileWebApp.fromUrl(url)?.let { return it.title }
    val uri = runCatching { url.toUri() }.getOrNull()
    val path = uri?.path?.lowercase().orEmpty()
    return when {
        path == "/apps" || path == "/apps/" -> "小程序"
        path.startsWith("/apps/") -> "小程序"
        path == "/apps-sandbox" || path == "/apps-sandbox/" || path.startsWith("/apps-sandbox/") -> "沙箱小程序"
        else -> uri?.host.orEmpty().ifBlank { "L 站页面" }
    }
}

private fun normalizeMiniAppKey(url: String): String {
    val uri = runCatching { url.toUri() }.getOrNull() ?: return url
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.trimEnd('/').orEmpty()
    return "$host$path"
}

internal fun miniAppLaunchUrl(value: String): String = if (!isMiniAppInstanceUrl(value)) value else
    value.toHttpUrlOrNull()!!.newBuilder().setQueryParameter("embed_mode", "true").build().toString()

private fun miniAppPublicUrl(value: String): String = if (!isMiniAppInstanceUrl(value)) value else
    value.toHttpUrlOrNull()!!.newBuilder().removeAllQueryParameters("embed_mode").build().toString()

/**
 * L 站小程序/轻应用单实例热保活池与全局浮窗状态管理。
 *
 * - 关闭小程序时默认保留 GeckoSession 5 分钟（KEEP_ALIVE_MS），5 分钟内再次打开同一应用可 0 秒热启动，
 *   无需重新请求 /robots.txt，也避免重复触发 CF 校验；
 * - 开启「浮窗」后不自动过期，在宿主 App 任意页面展示侧边悬浮胶囊，点击即可 0 秒回到原对局/应用现场。
 */
object MiniAppSessionPool {
    private const val KEEP_ALIVE_MS = 5 * 60 * 1000L
    private val poolScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var expireJob: Job? = null

    class HeldSession(
        val key: String,
        val entryUrl: String,
        val session: GeckoSession,
        val accountId: Long,
        val accountGeneration: Long,
    ) {
        var bridge: GeckoAuthBridge? = null
        var initializationJob: Job? = null
        var title by mutableStateOf(defaultMiniAppTitle(entryUrl, null))
        var currentUrl by mutableStateOf(entryUrl)
        var progress by mutableFloatStateOf(0.05f)
        var canGoBack by mutableStateOf(false)
        var bootstrapping by mutableStateOf(true)
        var bootstrapDone by mutableStateOf(false)
        var hasRenderedFirstPage by mutableStateOf(false)
        var contentReady by mutableStateOf(false)
        var targetPainted = false
        var showChallenge by mutableStateOf(false)
        var revealTarget by mutableStateOf(false)
        var documentTitle = ""
        var loadEpoch by mutableStateOf(0)
        var documentUrl by mutableStateOf("")
        var documentId: String? = null
        var bootstrapPreparing = false
        var appInfo by mutableStateOf<MiniAppEntry?>(null)
        var mainFrameError by mutableStateOf<String?>(null)
        var customNavMode by mutableStateOf(false)
        var desktopMode by mutableStateOf(false)
            private set
        var injectCss: String? = null
        var webmailAutoLoginAttempted = false
        var webmailManualLogout = false
        var lastWebmailFillDocId: String? = null
        var webmailFillingDocId: String? = null
        var lastWebmailDiagSig: String = ""
        /** 安全验证页循环检测：按目标路径记录窗口内进入验证页时间，同路径反复未通过才停止自动刷新。 */
        val challengeLoadTimes = LinkedHashMap<String, ArrayDeque<Long>>()
        var challengeCountedEpoch = -1
        /** 页面脚本按 DOM 判定为验证页的加载代次；标题不匹配时也据此保持验证状态，避免被标题事件刷掉。 */
        var challengeDomEpoch = -1
        var challengeShownAt by mutableStateOf(0L)
        var challengeWidgetSeen = false
        var challengeHaltMessage: String? = null

        fun toggleDesktopMode() {
            val useDesktop = !desktopMode
            session.settings.userAgentMode = if (useDesktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            session.settings.viewportMode = if (useDesktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            desktopMode = useDesktop
            // 初始化尚未完成时，目标页面会直接采用新模式，避免重载打断 Cookie 准备。
            if (bootstrapDone) {
                mainFrameError = null
                progress = 0.08f
                session.reload()
            }
        }
    }

    var activeHolder by mutableStateOf<HeldSession?>(null)
        private set

    var isFloating by mutableStateOf(false)
        private set

    var isContainerVisible by mutableStateOf(false)
        private set

    var requestedMiniAppUrl by mutableStateOf<String?>(null)
        private set

    var floatXOnRight by mutableStateOf(true)
    var floatYRatio by mutableFloatStateOf(0.72f)

    fun requestOpen(url: String) {
        if (url.isNotBlank()) {
            requestedMiniAppUrl = url
        }
    }

    fun clearRequest() {
        requestedMiniAppUrl = null
    }

    fun canReuse(url: String): Boolean {
        val current = activeHolder ?: return false
        return current.key == normalizeMiniAppKey(url)
    }

    internal fun resolveAccountId(context: Context): Long {
        val container = (context.applicationContext as? App)?.container
        return (container?.sessionStore?.currentUserId() ?: 0L).takeIf { it > 0L }
            ?: runCatching { container?.accountManager?.activeUserId() ?: 0L }.getOrDefault(0L)
    }

    fun acquireOrCreate(
        context: Context,
        url: String,
        initialTitle: String?,
        injectCss: String?,
    ): Pair<HeldSession, Boolean> {
        val appContext = context.applicationContext ?: context
        expireJob?.cancel()
        expireJob = null
        val targetKey = normalizeMiniAppKey(url)
        val existing = activeHolder
        val store = (appContext as? App)?.container?.sessionStore
        if (existing != null && existing.key == targetKey &&
            existing.accountId == resolveAccountId(appContext) &&
            existing.accountGeneration == (store?.sessionGeneration ?: 0L) &&
            existing.session.isOpen()) {
            if (!initialTitle.isNullOrBlank() && existing.title == defaultMiniAppTitle(existing.entryUrl, null)) {
                existing.title = initialTitle
            }
            existing.injectCss = injectCss
            existing.session.setActive(true)
            return existing to true
        }
        // 若切换到不同小程序，先释放旧实例
        destroyCurrentInternal()
        val holder = createNewSession(appContext, targetKey, url, initialTitle, injectCss)
        activeHolder = holder
        isFloating = false
        holder.initializationJob?.start()
        return holder to false
    }

    fun markContainerEntered() {
        expireJob?.cancel()
        expireJob = null
        isContainerVisible = true
    }

    fun markContainerExited(expectedHolder: HeldSession, keepFloating: Boolean) {
        if (activeHolder !== expectedHolder) return
        isContainerVisible = false
        val holder = activeHolder ?: return
        if (holder.session.isOpen()) {
            holder.session.setActive(false)
        }
        if (keepFloating) {
            isFloating = true
            expireJob?.cancel()
            expireJob = null
        } else {
            scheduleExpiration()
        }
    }

    fun toggleFloatingState(enable: Boolean) {
        isFloating = enable
        if (enable) {
            expireJob?.cancel()
            expireJob = null
        } else if (!isContainerVisible) {
            scheduleExpiration()
        }
    }

    fun relaunchCurrent(targetUrl: String? = null) {
        val holder = activeHolder ?: return
        val loadTarget = targetUrl ?: holder.entryUrl
        holder.challengeHaltMessage = null
        holder.challengeLoadTimes.clear()
        holder.challengeShownAt = 0L
        holder.challengeDomEpoch = -1
        holder.showChallenge = false
        holder.mainFrameError = null
        holder.progress = 0.08f
        if (!holder.bootstrapDone && holder.bridge != null) {
            holder.bootstrapPreparing = false
            holder.bootstrapping = true
            holder.session.loadUri(IN_APP_BOOTSTRAP_URL)
        } else {
            holder.session.loadUri(miniAppLaunchUrl(loadTarget))
        }
    }

    private const val CHALLENGE_LOOP_WINDOW_MS = 3 * 60_000L
    private const val CHALLENGE_LOOP_LIMIT = 3
    const val CHALLENGE_STALL_HINT_MS = 20_000L

    /** 停止安全验证页的自动刷新循环：卸载页面并给出提示，用户点「重新加载」才会再次尝试。 */
    fun haltChallengeLoop(holder: HeldSession, reason: String, userInitiated: Boolean = false) {
        if (activeHolder !== holder) return
        holder.challengeLoadTimes.clear()
        holder.challengeShownAt = 0L
        holder.challengeHaltMessage = if (userInitiated) {
            "已停止安全验证。可稍后点击重新加载，或切换网络后再试"
        } else {
            "安全验证多次未完成，已停止自动刷新。请稍后点击重新加载，或切换网络后再试"
        }
        holder.showChallenge = false
        holder.mainFrameError = holder.challengeHaltMessage
        org.linuxdo.android.net.NetDiagnostics.log(
            "H5 容器停止安全验证循环: $reason (验证组件出现=${holder.challengeWidgetSeen}，仅供参考) url=${holder.documentUrl.take(80)}",
        )
        runCatching { holder.session.stop() }
        runCatching { holder.session.loadUri("about:blank") }
    }

    private fun challengeLoopTargetKey(rawUrl: String): String {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return rawUrl.substringBefore('?').take(120)
        val path = parsed.encodedPath.trimEnd('/').ifEmpty { "/" }
        return "${parsed.host.lowercase()}$path"
    }

    /** 每次加载最多计一次进入验证页；按归一化目标路径分桶计数，避免跨站 OAuth 多跳误触发循环拦截。 */
    internal fun noteChallengeState(holder: HeldSession) {
        if (activeHolder !== holder) return
        if (!holder.showChallenge || holder.contentReady || holder.hasRenderedFirstPage) {
            if (holder.challengeShownAt != 0L) holder.challengeShownAt = 0L
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        // 同一次加载内验证状态短暂抖动后恢复时，重新开始 20 秒停滞计时，但不重复计次。
        if (holder.challengeShownAt == 0L) holder.challengeShownAt = now
        if (holder.challengeCountedEpoch == holder.loadEpoch) return
        holder.challengeCountedEpoch = holder.loadEpoch
        holder.challengeShownAt = now
        val targetKey = challengeLoopTargetKey(holder.documentUrl.ifBlank { holder.currentUrl })
        if (targetKey !in holder.challengeLoadTimes && holder.challengeLoadTimes.size >= 8) {
            holder.challengeLoadTimes.entries.iterator().let { iter ->
                if (iter.hasNext()) {
                    iter.next()
                    iter.remove()
                }
            }
        }
        val times = holder.challengeLoadTimes.getOrPut(targetKey) { ArrayDeque() }
        times.addLast(now)
        while (times.isNotEmpty() && now - times.first() > CHALLENGE_LOOP_WINDOW_MS) times.removeFirst()
        org.linuxdo.android.net.NetDiagnostics.log(
            "H5 容器进入安全验证页($targetKey ${CHALLENGE_LOOP_WINDOW_MS / 60_000L} 分钟内第 ${times.size} 次) " +
                "url=${holder.documentUrl.take(80)}",
        )
        if (times.size >= CHALLENGE_LOOP_LIMIT) {
            haltChallengeLoop(holder, "$targetKey ${CHALLENGE_LOOP_WINDOW_MS / 60_000L} 分钟内 ${times.size} 次进入验证页且期间未正常打开页面")
        }
    }

    fun destroyCurrent() {
        expireJob?.cancel()
        expireJob = null
        isFloating = false
        isContainerVisible = false
        destroyCurrentInternal()
    }

    private fun scheduleExpiration() {
        expireJob?.cancel()
        expireJob = poolScope.launch {
            delay(KEEP_ALIVE_MS)
            if (!isContainerVisible && !isFloating) {
                destroyCurrentInternal()
            }
        }
    }

    private fun destroyCurrentInternal() {
        val old = activeHolder ?: return
        activeHolder = null
        old.initializationJob?.cancel()
        runCatching { old.bridge?.close() }
        old.bridge = null
        runCatching { old.session.setActive(false) }
        runCatching { old.session.stop() }
        runCatching { old.session.close() }
    }

    /** 退后台或系统内存告警时，立即释放已关闭且未开启浮窗的空闲小程序 GeckoSession，压低 :tab2 后台驻留内存。 */
    fun trimIdleOnBackground() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            poolScope.launch { trimIdleOnBackground() }
            return
        }
        if (!isContainerVisible && !isFloating && activeHolder != null) {
            expireJob?.cancel()
            expireJob = null
            destroyCurrentInternal()
        }
    }

    private fun createNewSession(
        appContext: Context,
        key: String,
        url: String,
        initialTitle: String?,
        injectCss: String?,
    ): HeldSession {
        val container = (appContext as? App)?.container
        val sessionStore = container?.sessionStore
        val browserSession = container?.browser
        val accountId = resolveAccountId(appContext)
        val accountGeneration = sessionStore?.sessionGeneration ?: 0L
        val webApp = ProfileWebApp.fromUrl(url)
        val isolatedContextId = isolatedH5ContextId(url, accountId)
        val oneWayAuth = isolatedContextId != null

        lateinit var holder: HeldSession

        fun isBootstrapLocation(raw: String?): Boolean {
            return InAppViewport.isBootstrapUrl(raw)
        }

        fun isCurrentHolder(): Boolean = activeHolder === holder &&
            resolveAccountId(appContext) == holder.accountId &&
            (sessionStore?.sessionGeneration ?: 0L) == holder.accountGeneration

        fun syncClearanceBack(pageUrl: String) {
            // 子站及隔离容器的授权链只单向接收主站登录态，bootstrap 和子站回跳均不回传 Cookie。
            if (oneWayAuth || !isCurrentHolder() || !isMainForumSyncUrl(pageUrl)) return
            poolScope.launch {
                val clearanceExpiries = runCatching { holder.bridge?.readCfClearanceExpiries() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?: withContext(Dispatchers.IO) { GeckoManager.cfClearanceExpiriesFromDb(appContext) }
                if (isCurrentHolder()) {
                    browserSession?.syncFreshClearanceFromInAppGecko(
                        clearanceExpiries.keys,
                        "小程序容器",
                        holder.session,
                        clearanceExpiries,
                    )
                    val pageHost = runCatching { android.net.Uri.parse(pageUrl).host }.getOrNull().orEmpty()
                    org.linuxdo.android.net.NetDiagnostics.log(
                        "小程序容器页面完成(Gecko) host=$pageHost title=${holder.title.take(30)} Cookie清单: " +
                            (sessionStore?.let { runCatching { it.cookieInventory() }.getOrNull() } ?: "-"),
                    )
                }
            }
        }

        fun continueAfterBootstrap() {
            if (!isCurrentHolder() || holder.bootstrapDone || holder.bootstrapPreparing || holder.showChallenge) return
            holder.bootstrapPreparing = true
            val epoch = holder.loadEpoch
            poolScope.launch {
                try {
                    val cookies = sessionStore?.syncFromWebView().orEmpty()
                    val challenged = sessionStore?.cfClearancesForVerification()
                        ?.filterTo(mutableSetOf()) { sessionStore.isClearanceChallenged(it) }.orEmpty()
                    val cfExpiresAtMs = sessionStore?.currentCfClearanceExpiryMs() ?: 0L
                    if (isCurrentHolder() && holder.loadEpoch == epoch) {
                        holder.bridge?.prepareInAppSessionCookies(cookies, challenged, cfExpiresAtMs)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The destination can still use cookies already held by Gecko.
                } finally {
                    holder.bootstrapPreparing = false
                }
                if (isCurrentHolder() && holder.loadEpoch == epoch) {
                    holder.bootstrapDone = true
                    holder.session.load(GeckoSession.Loader().uri(miniAppLaunchUrl(url)).flags(GeckoSession.LOAD_FLAGS_REPLACE_HISTORY))
                }
            }
        }

        fun isSameContainerHost(urlA: String?, urlB: String?): Boolean {
            if (isBootstrapLocation(urlA) != isBootstrapLocation(urlB)) return false
            val hostA = urlA?.toHttpUrlOrNull()?.host ?: return false
            val hostB = urlB?.toHttpUrlOrNull()?.host ?: return false
            return hostA.equals(hostB, ignoreCase = true) || (isTrustedForumHost(hostA) && isTrustedForumHost(hostB))
        }

        fun applyDocumentState(state: JSONObject, bindDocument: Boolean = false) {
            if (!isCurrentHolder()) return
            if (holder.challengeHaltMessage != null && holder.documentUrl.startsWith("about:")) return
            val documentUrl = state.optString("url")
            val documentId = state.optString("documentId").takeIf { it.isNotBlank() } ?: return
            val canAutoBind = holder.documentId == null && documentUrl.isNotBlank() &&
                (holder.documentUrl.isBlank() || isSameContainerHost(documentUrl, holder.documentUrl))
            if (bindDocument || canAutoBind) {
                if (documentUrl.isNotBlank() && holder.documentUrl != documentUrl) {
                    holder.documentUrl = documentUrl
                    if (!isBootstrapLocation(documentUrl)) holder.currentUrl = documentUrl
                }
                holder.documentId = documentId
            }
            if (holder.documentId != documentId) return
            if (documentUrl.isNotBlank() && documentUrl != holder.documentUrl) {
                if (isSameContainerHost(documentUrl, holder.documentUrl)) {
                    holder.documentUrl = documentUrl
                    if (!isBootstrapLocation(documentUrl)) holder.currentUrl = documentUrl
                } else {
                    return
                }
            }
            if (state.has("title")) {
                holder.documentTitle = state.optString("title")
            }
            val phase = state.optString("phase")
            val contentReady = !isBootstrapLocation(documentUrl) && (phase == "ready" || phase == "permission")
            holder.contentReady = contentReady
            holder.challengeDomEpoch = if (!contentReady && phase == "challenge") holder.loadEpoch else -1
            holder.showChallenge = !contentReady && phase == "challenge"
            if ((contentReady || holder.showChallenge) && holder.challengeHaltMessage == null) {
                holder.mainFrameError = null
            }
            if (holder.showChallenge && state.optBoolean("challengeWidget") && !holder.challengeWidgetSeen) {
                holder.challengeWidgetSeen = true
                org.linuxdo.android.net.NetDiagnostics.log("H5 容器验证组件已出现 url=${documentUrl.take(80)}")
            }
            if (isBootstrapLocation(documentUrl)) {
                holder.hasRenderedFirstPage = false
                noteChallengeState(holder)
                if (phase == "bootstrap") continueAfterBootstrap()
                return
            }
            if (contentReady) {
                holder.challengeLoadTimes.clear()
                holder.bootstrapping = false
            }
            holder.hasRenderedFirstPage = contentReady && (holder.targetPainted || holder.progress >= 1f)
            noteChallengeState(holder)
            if (phase == "error" || phase == "unavailable") {
                holder.mainFrameError = state.optString("detail").ifBlank { "小程序暂时无法启动，请稍后重试" }
            }
            val documentHost = documentUrl.toHttpUrlOrNull()?.host
            if (webApp == ProfileWebApp.Mail && !isBootstrapLocation(documentUrl)) {
                val loginFlag = state.optBoolean("webmailLogin")
                val authFlag = state.optBoolean("webmailAuthenticated")
                val logoutFlag = state.optBoolean("webmailLogout")
                val errFlag = state.optBoolean("webmailLoginError")
                val diagSig = "$documentId|$phase|$contentReady|$loginFlag|$authFlag|$logoutFlag|$errFlag|${holder.webmailManualLogout}|${holder.webmailAutoLoginAttempted}|${holder.accountId}"
                if (holder.lastWebmailDiagSig != diagSig) {
                    holder.lastWebmailDiagSig = diagSig
                    org.linuxdo.android.net.NetDiagnostics.log(
                        "专属邮箱页面状态 phase=$phase ready=$contentReady login=$loginFlag err=$errFlag " +
                            "auth=$authFlag logout=$logoutFlag manualLogout=${holder.webmailManualLogout} " +
                            "autoAttempted=${holder.webmailAutoLoginAttempted} uid=${holder.accountId} host=${documentHost.orEmpty()}",
                    )
                }
            }
            if (webApp == ProfileWebApp.Mail && holder.contentReady &&
                (documentHost == "webmail.linux.do" || documentHost == "mail.linux.do")) {
                if (state.optBoolean("webmailLogout")) {
                    holder.webmailManualLogout = true
                    holder.webmailAutoLoginAttempted = true
                } else if (state.optBoolean("webmailAuthenticated")) {
                    if (!holder.webmailManualLogout) {
                        holder.webmailAutoLoginAttempted = false
                    }
                } else if (state.optBoolean("webmailLogin") &&
                    holder.lastWebmailFillDocId != documentId &&
                    holder.webmailFillingDocId != documentId &&
                    holder.accountId > 0L) {
                    if (holder.webmailManualLogout) {
                        holder.lastWebmailFillDocId = documentId
                    } else {
                        holder.webmailFillingDocId = documentId
                        val hasLoginError = state.optBoolean("webmailLoginError")
                        poolScope.launch {
                            try {
                                val creds = withContext(Dispatchers.IO) {
                                    runCatching { container?.accountManager?.nativeMailCredentials(holder.accountId) }.getOrNull()
                                }
                                if (creds == null || creds.address.isBlank() || creds.password.isBlank()) {
                                    if (isCurrentHolder() && holder.documentId == documentId) {
                                        holder.lastWebmailFillDocId = documentId
                                        org.linuxdo.android.net.NetDiagnostics.log(
                                            "专属邮箱检测到登录页，但本地尚无已保存凭据 (uid=${holder.accountId})",
                                        )
                                    }
                                } else if (isCurrentHolder() && holder.documentId == documentId && !holder.webmailManualLogout) {
                                    val autoSubmit = !holder.webmailAutoLoginAttempted && !hasLoginError
                                    val fillAttempt = runCatching {
                                        holder.bridge?.fillWebmailLogin(creds.address, creds.password, autoSubmit)
                                    }
                                    fillAttempt.onFailure {
                                        org.linuxdo.android.net.NetDiagnostics.log(
                                            "专属邮箱自动填充调用失败: ${it.message?.take(80) ?: it.javaClass.simpleName}",
                                        )
                                    }
                                    val res = fillAttempt.getOrNull()
                                    if (res?.filled == true) {
                                        holder.lastWebmailFillDocId = documentId
                                    }
                                    if (res?.submitted == true) {
                                        holder.webmailAutoLoginAttempted = true
                                    }
                                    org.linuxdo.android.net.NetDiagnostics.log(
                                        "专属邮箱登录页自动处理 (filled=${res?.filled == true}, autoSubmit=$autoSubmit, submitted=${res?.submitted == true})",
                                    )
                                }
                            } finally {
                                if (holder.webmailFillingDocId == documentId) {
                                    holder.webmailFillingDocId = null
                                }
                            }
                        }
                    }
                }
            }
        }

        val session = GeckoManager.createChallengeSession(
            context = appContext,
            contextId = isolatedContextId,
            onLocationChanged = { navUrl ->
                holder.documentUrl = navUrl
                val parsedNav = navUrl.toHttpUrlOrNull()
                if (!isBootstrapLocation(navUrl) && !navUrl.startsWith("about:") && parsedNav != null) {
                    org.linuxdo.android.net.ZoneRequestLedger.record(parsedNav)
                }
                // 内置浏览器里走 connect OAuth（如 LD士多 登录）同样会让主站随后被挑战，App 主站请求一并静默。
                if (parsedNav?.let { it.host == "connect.linux.do" && it.encodedPath.startsWith("/oauth2/") } == true) {
                    org.linuxdo.android.data.TopicRepository.enterPostOAuthQuietWindow("内置浏览器 connect OAuth")
                }
                // about:blank 只在停止验证循环时出现，保留原页面地址供「重新加载 / 外部打开」使用。
                if (!isBootstrapLocation(navUrl) && !navUrl.startsWith("about:")) {
                    holder.currentUrl = navUrl
                }
            },
            onPageStarted = { startUrl ->
                if (!isCurrentHolder()) return@createChallengeSession
                if (!isBootstrapLocation(startUrl) && !startUrl.startsWith("about:")) {
                    startUrl.toHttpUrlOrNull()?.let { org.linuxdo.android.net.ZoneRequestLedger.record(it) }
                }
                holder.loadEpoch++
                holder.documentId = null
                holder.challengeDomEpoch = -1
                holder.documentUrl = startUrl
                holder.hasRenderedFirstPage = false
                holder.contentReady = false
                holder.targetPainted = false
                holder.showChallenge = false
                holder.revealTarget = false
                holder.documentTitle = ""
                holder.bootstrapping = isBootstrapLocation(startUrl)
                if (!isBootstrapLocation(startUrl) && !startUrl.startsWith("about:")) {
                    holder.currentUrl = startUrl
                }
                holder.progress = 0.08f
                holder.challengeWidgetSeen = false
                // 停止验证循环时会加载 about:blank，此时保留提示，不能被新页面开始事件清掉。
                holder.mainFrameError = if (startUrl.startsWith("about:")) holder.challengeHaltMessage else null
                noteChallengeState(holder)
            },
            onProgressChanged = { newProgress ->
                if (!isBootstrapLocation(holder.documentUrl)) {
                    holder.progress = (newProgress / 100f).coerceIn(0.05f, 1f)
                }
            },
            onTitleChanged = { newTitle ->
                if (!isCurrentHolder()) return@createChallengeSession
                holder.documentTitle = newTitle
                val domConfirmedReady = holder.documentId != null && holder.contentReady && holder.challengeDomEpoch != holder.loadEpoch
                val titleChallenge = !domConfirmedReady && InAppViewport.isChallengeTitle(newTitle)
                // 页面脚本已按 DOM 判定为验证页时，标题不匹配也不能刷掉验证状态；脚本已确认业务页就绪时也不被普通标题误触。
                holder.showChallenge = titleChallenge || holder.challengeDomEpoch == holder.loadEpoch
                if (titleChallenge) {
                    holder.contentReady = false
                    holder.hasRenderedFirstPage = false
                }
                noteChallengeState(holder)
                val allowWebTitle = !isMiniAppInstanceUrl(holder.entryUrl) ||
                    MiniAppEntry.isSandboxUrl(holder.entryUrl) ||
                    holder.appInfo == null || holder.appInfo?.name == "小程序"
                if (!holder.bootstrapping && !isBootstrapLocation(holder.documentUrl) &&
                    allowWebTitle && newTitle.isNotBlank()) {
                    val cleaned = newTitle
                        .removeSuffix(" - LINUX DO")
                        .removeSuffix(" - Linux Do")
                        .trim()
                    holder.title = cleaned.ifBlank { newTitle }
                }
            },
            onCanGoBackChanged = { back ->
                holder.canGoBack = back && !holder.bootstrapping
            },
            onPageFinished = { finishedUrl ->
                if (isBootstrapLocation(finishedUrl) || (finishedUrl.startsWith("about:") && holder.challengeHaltMessage != null)) {
                    return@createChallengeSession
                }
                holder.bootstrapping = false
                holder.currentUrl = finishedUrl
                holder.progress = 1f
                if (!isMiniAppInstanceUrl(finishedUrl)) {
                    if (!holder.showChallenge && holder.challengeDomEpoch != holder.loadEpoch) {
                        holder.contentReady = true
                        holder.hasRenderedFirstPage = holder.targetPainted
                        // 非 *.linux.do 页面（如 LD士多）没有页面脚本回报状态，正常页面加载完成即视为验证已通过，清空循环计数。
                        holder.challengeLoadTimes.clear()
                        noteChallengeState(holder)
                    }
                } else if (holder.bridge == null) {
                    holder.mainFrameError = "小程序加载组件未就绪，请重试"
                }
                syncClearanceBack(finishedUrl)
                holder.injectCss?.let { css ->
                    val encodedCss = JSONObject.quote(css)
                    holder.bridge?.evaluateJavascript(
                        "(function(){var s=document.getElementById('linuxdo-native-websheet-style');if(!s){s=document.createElement('style');s.id='linuxdo-native-websheet-style';document.head.appendChild(s);}s.textContent=$encodedCss;})();",
                    )
                }
            },
            onPageError = { failedUrl, error ->
                if (isBootstrapLocation(failedUrl)) {
                    holder.bootstrapDone = true
                    if (isCurrentHolder()) holder.session.load(GeckoSession.Loader().uri(miniAppLaunchUrl(url)).flags(GeckoSession.LOAD_FLAGS_REPLACE_HISTORY))
                } else {
                    holder.bootstrapping = false
                    holder.currentUrl = failedUrl.ifBlank { holder.currentUrl }
                    holder.mainFrameError = describeGeckoLoadError(error)
                }
            },
            onExternalRequest = { targetUri ->
                val target = targetUri.toUri()
                val scheme = target.scheme?.lowercase().orEmpty()
                val targetKey = miniAppInstanceKey(targetUri)
                if (!oneWayAuth && isolatedH5ContextId(targetUri, accountId) != null) {
                    requestOpen(targetUri)
                    true
                } else if (isAppsPlazaUrl(targetUri) || (targetKey != null && targetKey != miniAppInstanceKey(holder.entryUrl))) {
                    requestOpen(miniAppPublicUrl(targetUri))
                    true
                } else if (targetKey != null && target.getQueryParameter("embed_mode") != "true") {
                    holder.session.loadUri(miniAppLaunchUrl(targetUri))
                    true
                } else if (scheme !in setOf("http", "https", "blob", "data", "about")) {
                    openExternal(appContext, targetUri)
                    true
                } else {
                    false
                }
            },
            onExternalResponse = { response ->
                saveExternalResponse(appContext, response)
            },
            returnErrorPageHtml = false,
            onContentPainted = { paintedUrl ->
                if (!isBootstrapLocation(paintedUrl)) {
                    holder.targetPainted = true
                    if (!isMiniAppInstanceUrl(paintedUrl) &&
                        !holder.showChallenge && holder.challengeDomEpoch != holder.loadEpoch) {
                        holder.contentReady = true
                    }
                    holder.hasRenderedFirstPage = holder.contentReady
                }
            },
            onDiagnostic = { message ->
                // 加载进度档位对排查价值低且占行数，开始/结束/挑战等事件已足够还原时间线。
                if (isCurrentHolder() && !message.startsWith("加载进度")) org.linuxdo.android.net.NetDiagnostics.log(
                    "H5 容器 epoch=${holder.loadEpoch} challenge=${holder.showChallenge} " +
                        "ready=${holder.hasRenderedFirstPage} $message " + GeckoManager.runtimeNetworkSummary(appContext),
                )
            },
            onContentProcessGone = { isCrash ->
                org.linuxdo.android.net.NetDiagnostics.log(
                    "内置浏览器 Gecko 内容进程退出(crash=$isCrash, visible=$isContainerVisible)",
                )
                if (activeHolder === holder) {
                    if (!isContainerVisible) {
                        destroyCurrentInternal()
                    } else {
                        holder.bootstrapping = false
                        holder.mainFrameError = if (isCrash) {
                            "页面渲染进程异常退出，请关闭后重新打开"
                        } else {
                            "页面进程已被系统回收，请关闭后重新打开"
                        }
                    }
                }
            },
        )

        holder = HeldSession(
            key = key,
            entryUrl = url,
            session = session,
            accountId = accountId,
            accountGeneration = accountGeneration,
        ).apply {
            this.title = defaultMiniAppTitle(url, initialTitle)
            this.injectCss = injectCss
        }

        // Publish the holder before a cached bridge can complete synchronously.
        holder.initializationJob = poolScope.launch(start = CoroutineStart.LAZY) {
            val bridge = runCatching {
                GeckoAuthBridge.create(
                    context = appContext,
                    session = session,
                    onReady = { readyUrl ->
                        if (activeHolder !== holder) return@create
                        poolScope.launch ready@ {
                            val state = runCatching { holder.bridge?.observeInAppPage() }.getOrNull()
                            if (!isCurrentHolder() || (holder.challengeHaltMessage != null && holder.documentUrl.startsWith("about:"))) return@ready
                            state?.let { applyDocumentState(it, bindDocument = true) }
                            if (isBootstrapLocation(readyUrl)) continueAfterBootstrap() else syncClearanceBack(readyUrl)
                        }
                    },
                    onCallback = { name, payload ->
                        if (name == "onInAppPageState") {
                            runCatching { JSONObject(payload) }.getOrNull()?.let { applyDocumentState(it) }
                        } else if (name == "onWebmailLogout" && webApp == ProfileWebApp.Mail && isCurrentHolder()) {
                            holder.webmailManualLogout = true
                            holder.webmailAutoLoginAttempted = true
                        } else if (name == "onWebmailCredentials" && webApp == ProfileWebApp.Mail && isCurrentHolder() && holder.accountId > 0L) {
                            val creds = runCatching { JSONObject(payload) }.getOrNull()
                            val address = creds?.optString("address")?.trim().orEmpty()
                            val password = creds?.optString("password").orEmpty()
                            if (address.isNotBlank() && password.isNotBlank()) {
                                val targetAccountId = holder.accountId
                                holder.webmailManualLogout = false
                                holder.webmailAutoLoginAttempted = true
                                holder.lastWebmailFillDocId = null
                                poolScope.launch(Dispatchers.IO) {
                                    runCatching {
                                        container?.accountManager?.saveNativeMailCredentials(
                                            targetAccountId,
                                            NativeMailCredentials(address, address, password),
                                        )
                                        org.linuxdo.android.net.NetDiagnostics.log("专属邮箱已保存登录凭据到本地安全存储")
                                    }.onFailure {
                                        org.linuxdo.android.net.NetDiagnostics.log(
                                            "专属邮箱保存凭据失败: ${it.javaClass.simpleName}",
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }.getOrNull()
            if (activeHolder !== holder) {
                bridge?.close()
                return@launch
            }
            holder.bridge = bridge
            if (bridge != null) {
                session.loadUri(IN_APP_BOOTSTRAP_URL)
                delay(12_000)
                if (isCurrentHolder() && !holder.bootstrapDone && !holder.bootstrapPreparing &&
                    !holder.showChallenge && holder.mainFrameError == null) {
                    holder.bootstrapDone = true
                    session.load(GeckoSession.Loader().uri(miniAppLaunchUrl(url)).flags(GeckoSession.LOAD_FLAGS_REPLACE_HISTORY))
                }
            } else {
                holder.bootstrapDone = true
                session.loadUri(miniAppLaunchUrl(url))
            }
        }
        return holder
    }

    private val GALLERY_IMAGE_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif",
    )

    private val IMAGE_MIME_EXTENSION_MAP = mapOf(
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/png" to "png",
        "image/webp" to "webp",
        "image/gif" to "gif",
        "image/bmp" to "bmp",
        "image/x-ms-bmp" to "bmp",
        "image/avif" to "avif",
        "image/heic" to "heic",
        "image/heif" to "heif",
    )

    private val EXTENSION_IMAGE_MIME_MAP = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "bmp" to "image/bmp",
        "avif" to "image/avif",
        "heic" to "image/heic",
        "heif" to "image/heif",
    )

    private fun saveExternalResponse(appContext: Context, response: WebResponse) {
        val statusCode = response.statusCode
        val respUri = response.uri.orEmpty()
        val rawBody = response.body
        val diagUrl = GeckoManager.diagnosticUrl(respUri)

        // GeckoView 对 blob:/data: 等非 HTTP 下载通道通常返回 statusCode=0，仅拦截 >= 400 的服务端错误。
        if (statusCode >= 400) {
            runCatching { rawBody?.close() }
            org.linuxdo.android.net.NetDiagnostics.log("H5 容器下载响应失败 status=$statusCode $diagUrl")
            poolScope.launch(Dispatchers.Main) {
                Toast.makeText(appContext, "保存失败 (HTTP $statusCode)", Toast.LENGTH_SHORT).show()
            }
            return
        }

        val headerType = response.headers.entries
            .firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value
        val headerDisp = response.headers.entries
            .firstOrNull { it.key.equals("content-disposition", ignoreCase = true) }?.value
        runCatching { response.setReadTimeoutMillis(30_000L) }

        poolScope.launch(Dispatchers.IO) {
            try {
                val dataUriMime = extractDataUriMime(respUri)
                val sourceStream = rawBody ?: decodeDataUriBytes(respUri)?.let(::ByteArrayInputStream)
                if (sourceStream == null) {
                    org.linuxdo.android.net.NetDiagnostics.log("H5 容器下载内容为空 status=$statusCode $diagUrl")
                    withContext(Dispatchers.Main) {
                        Toast.makeText(appContext, "保存失败：响应内容为空", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                val buffered = BufferedInputStream(sourceStream, 32 * 1024)
                val toastMessage = buffered.use { input ->
                    saveBufferedResponse(
                        appContext = appContext,
                        input = input,
                        respUri = respUri,
                        diagUrl = diagUrl,
                        headerType = headerType,
                        headerDisp = headerDisp,
                        dataUriMime = dataUriMime,
                    )
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, toastMessage, Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Throwable) {
                org.linuxdo.android.net.NetDiagnostics.log(
                    "H5 容器保存文件失败 $diagUrl: ${err.javaClass.simpleName}: ${err.message}",
                )
                withContext(Dispatchers.Main) {
                    val reason = err.message?.take(40)?.ifBlank { null } ?: "请稍后重试"
                    Toast.makeText(appContext, "保存失败：$reason", Toast.LENGTH_SHORT).show()
                }
            } finally {
                runCatching { rawBody?.close() }
            }
        }
    }

    private fun extractDataUriMime(dataUri: String): String? {
        if (!dataUri.startsWith("data:", ignoreCase = true)) return null
        val commaIndex = dataUri.indexOf(',')
        if (commaIndex <= 5) return null
        val firstToken = dataUri.substring(5, commaIndex)
            .substringBefore(';')
            .trim()
            .lowercase()
        return firstToken.takeIf { '/' in it && it != "application/octet-stream" }
    }

    private fun decodeDataUriBytes(dataUri: String): ByteArray? {
        if (!dataUri.startsWith("data:", ignoreCase = true)) return null
        val commaIndex = dataUri.indexOf(',')
        if (commaIndex < 5) return null
        val meta = dataUri.substring(5, commaIndex)
        val payload = dataUri.substring(commaIndex + 1)
        val isBase64 = meta.split(';').any { it.trim().equals("base64", ignoreCase = true) }
        return if (isBase64) {
            val normalized = (if ('%' in payload) Uri.decode(payload) else payload)
                .filterNot(Char::isWhitespace)
            if (normalized.isEmpty()) return null
            runCatching { Base64.decode(normalized, Base64.DEFAULT) }
                .getOrElse { Base64.decode(normalized, Base64.URL_SAFE) }
        } else {
            Uri.decode(payload).toByteArray(Charsets.UTF_8).takeIf { it.isNotEmpty() }
        }
    }

    private fun sniffStrongImageMime(input: BufferedInputStream): String? {
        input.mark(16)
        val header = ByteArray(16)
        var total = 0
        return try {
            while (total < header.size) {
                val read = input.read(header, total, header.size - total)
                if (read < 0) break
                if (read == 0) continue
                total += read
            }
            when {
                total >= 8 &&
                    header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
                    header[2] == 0x4E.toByte() && header[3] == 0x47.toByte() &&
                    header[4] == 0x0D.toByte() && header[5] == 0x0A.toByte() &&
                    header[6] == 0x1A.toByte() && header[7] == 0x0A.toByte() -> "image/png"
                total >= 3 &&
                    header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() &&
                    header[2] == 0xFF.toByte() -> "image/jpeg"
                total >= 6 &&
                    header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() &&
                    header[2] == 'F'.code.toByte() && header[3] == '8'.code.toByte() &&
                    (header[4] == '7'.code.toByte() || header[4] == '9'.code.toByte()) &&
                    header[5] == 'a'.code.toByte() -> "image/gif"
                total >= 12 &&
                    header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                    header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                    header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
                    header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte() -> "image/webp"
                else -> null
            }
        } finally {
            input.reset()
        }
    }

    private fun extractBaseFileName(disposition: String?, respUri: String): String {
        val fromDisposition = disposition?.let { header ->
            val utf8Match = Regex("""filename\*\s*=\s*(?:utf-8|UTF-8)?'[^']*'([^;\r\n]+)""", RegexOption.IGNORE_CASE).find(header)
            val quotedMatch = Regex("""filename\s*=\s*"([^"\r\n]+)"""", RegexOption.IGNORE_CASE).find(header)
            val plainMatch = Regex("""filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE).find(header)
            val rawUtf8 = utf8Match?.groupValues?.getOrNull(1)?.trim()?.trim('"', '\'')
            val rawStd = (quotedMatch?.groupValues?.getOrNull(1) ?: plainMatch?.groupValues?.getOrNull(1))
                ?.trim()?.trim('"', '\'')
            when {
                !rawUtf8.isNullOrBlank() -> runCatching { Uri.decode(rawUtf8) }.getOrDefault(rawUtf8)
                !rawStd.isNullOrBlank() -> rawStd
                else -> null
            }
        }?.takeIf { it.isNotBlank() }

        val fromHttpUri = if (respUri.startsWith("http://", ignoreCase = true) ||
            respUri.startsWith("https://", ignoreCase = true)
        ) {
            runCatching { Uri.parse(respUri).lastPathSegment?.trim() }.getOrNull()?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        val rawCandidate = fromDisposition ?: fromHttpUri ?: "linuxdo_${System.currentTimeMillis()}"
        val sanitized = rawCandidate
            .replace(Regex("""[\\/:*?"<>|\r\n\u0000-\u001F]"""), "_")
            .trim()
            .trimStart('.')
            .trimEnd('.', ' ')
        val safeName = if (sanitized.isBlank() || sanitized == "." || sanitized == "..") {
            "linuxdo_${System.currentTimeMillis()}"
        } else {
            sanitized
        }
        if (safeName.length <= 120) return safeName
        val dot = safeName.lastIndexOf('.')
        return if (dot in 1 until safeName.length - 1 && safeName.length - dot <= 16) {
            val ext = safeName.substring(dot)
            val stemMax = (120 - ext.length).coerceAtLeast(16)
            safeName.take(stemMax) + ext
        } else {
            safeName.take(120)
        }
    }

    private suspend fun saveBufferedResponse(
        appContext: Context,
        input: BufferedInputStream,
        respUri: String,
        diagUrl: String,
        headerType: String?,
        headerDisp: String?,
        dataUriMime: String?,
    ): String {
        val cleanedHeaderMime = headerType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        val preliminaryMime = cleanedHeaderMime ?: dataUriMime
        val baseName = extractBaseFileName(headerDisp, respUri)
        val rawExt = baseName.substringAfterLast('.', "").lowercase()
            .takeIf { '.' in baseName && it.isNotBlank() }
        val extMime = rawExt?.let {
            EXTENSION_IMAGE_MIME_MAP[it] ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(it)
        }?.lowercase()?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        val sniffedMime = if (preliminaryMime == null && extMime == null) {
            sniffStrongImageMime(input)
        } else {
            null
        }
        val initialMime = preliminaryMime ?: extMime ?: sniffedMime
        val fileName = if (rawExt != null) {
            baseName
        } else {
            val inferredExt = initialMime?.let { mime ->
                IMAGE_MIME_EXTENSION_MAP[mime] ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            }?.takeIf { it.isNotBlank() } ?: "bin"
            "$baseName.$inferredExt"
        }
        val finalExt = fileName.substringAfterLast('.', "").lowercase()
        val isGalleryImage = (initialMime?.startsWith("image/") == true && initialMime != "image/svg+xml") ||
            finalExt in GALLERY_IMAGE_EXTENSIONS
        val rawResolvedMime = initialMime
            ?: EXTENSION_IMAGE_MIME_MAP[finalExt]
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(finalExt)
            ?: "application/octet-stream"
        val resolvedMime = if (isGalleryImage && (!rawResolvedMime.startsWith("image/") || rawResolvedMime == "image/svg+xml")) {
            EXTENSION_IMAGE_MIME_MAP[finalExt] ?: "image/png"
        } else {
            rawResolvedMime
        }

        val (savedLocation, copiedBytes) = writeStreamToDeviceStorage(
            appContext = appContext,
            input = input,
            fileName = fileName,
            resolvedMime = resolvedMime,
            isGalleryImage = isGalleryImage,
        )
        org.linuxdo.android.net.NetDiagnostics.log(
            "H5 容器已保存文件 file=$fileName mime=$resolvedMime bytes=$copiedBytes dest=$savedLocation src=$diagUrl",
        )
        return when {
            savedLocation == "app" -> "已保存到应用目录：$fileName"
            isGalleryImage -> "已保存图片到相册"
            else -> "已保存到下载目录"
        }
    }

    private suspend fun writeStreamToDeviceStorage(
        appContext: Context,
        input: InputStream,
        fileName: String,
        resolvedMime: String,
        isGalleryImage: Boolean,
    ): Pair<String, Long> {
        val baseDirName = if (isGalleryImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isGalleryImage) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$baseDirName/LinuxDo")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val itemUri = resolver.insert(collection, values)
                ?: throw IOException("无法创建系统媒体记录")
            val copied = try {
                val out = resolver.openOutputStream(itemUri)
                    ?: throw IOException("无法写入目标文件")
                val written = out.use { output -> copyStreamChecked(input, output) }
                if (written <= 0L) throw IOException("文件内容为空")
                resolver.update(
                    itemUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
                written
            } catch (t: Throwable) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw t
            }
            return (if (isGalleryImage) "gallery" else "downloads") to copied
        }

        val hasLegacyWritePerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasLegacyWritePerm) {
            @Suppress("DEPRECATION")
            val publicDir = File(Environment.getExternalStoragePublicDirectory(baseDirName), "LinuxDo")
            val written = runCatching {
                val (outFile, copied) = writeStreamToDirectory(input, publicDir, fileName)
                MediaScannerConnection.scanFile(
                    appContext,
                    arrayOf(outFile.absolutePath),
                    arrayOf(resolvedMime),
                    null,
                )
                copied
            }
            if (written.isSuccess) {
                return (if (isGalleryImage) "gallery" else "downloads") to written.getOrThrow()
            }
            val err = written.exceptionOrNull()!!
            if (err !is SecurityException) throw err
        }

        val fallbackDir = appContext.getExternalFilesDir(baseDirName) ?: appContext.filesDir
        val (_, copied) = writeStreamToDirectory(input, fallbackDir, fileName)
        return "app" to copied
    }

    private suspend fun writeStreamToDirectory(
        input: InputStream,
        targetDir: File,
        fileName: String,
    ): Pair<File, Long> {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("无法创建保存目录")
        }
        val outFile = createUniqueFile(targetDir, fileName)
        val partFile = File(targetDir, "${outFile.name}.part.${System.nanoTime()}")
        val copied = try {
            val written = partFile.outputStream().use { output -> copyStreamChecked(input, output) }
            if (written <= 0L) throw IOException("文件内容为空")
            written
        } catch (t: Throwable) {
            runCatching { partFile.delete() }
            throw t
        }
        if (!partFile.renameTo(outFile)) {
            try {
                partFile.copyTo(outFile, overwrite = true)
            } finally {
                runCatching { partFile.delete() }
            }
        }
        return outFile to copied
    }

    private fun createUniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        for (index in 1..999) {
            candidate = File(dir, "$stem ($index)$ext")
            if (!candidate.exists()) return candidate
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
    }

    private suspend fun copyStreamChecked(input: InputStream, output: OutputStream): Long {
        val buffer = ByteArray(32 * 1024)
        var copied = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            output.write(buffer, 0, read)
            copied += read
        }
        output.flush()
        return copied
    }
}

/**
 * 1:1 复刻微信小程序风格的 L 站轻应用与同域网页容器。
 *
 * 核心视觉与交互特性：
 * 1. 右上角恒定置顶悬浮胶囊按钮 `[ ··· | (O) ]`（宽 87dp，高 32dp，圆角 16dp，距右边缘 7dp，0.5dp 描边与 0.5dp×18dp 中间分割线）；
 * 2. 原生 44dp 导航栏（支持 `default` 标准导航栏与 `custom` 沉浸全屏模式切换，沉浸模式下胶囊依然置顶悬浮）；
 * 3. 原生居中加载页，目标页面就绪后显示内容，内部 Cookie 同步页不参与展示；
 * 4. 底部双排横向滚动图标菜单 ActionSheet（支持浮窗挂起、重新进入、直达应用广场、沉浸切换、复制链接、分享等）；
 * 5. 5 分钟热保活缓存池与全局侧边吸附悬浮窗（五子棋对局或工具应用切出后 0 秒秒回，不丢失状态且零额外 CF 请求）。
 */
@Composable
fun InAppBrowserSheet(
    url: String,
    onDismiss: () -> Unit,
    initialTitle: String? = null,
    injectCss: String? = null,
    preferNativeMail: Boolean = false,
) {
    val initialNormalizedUrl = remember(url) { normalizeInAppTargetUrl(url) ?: url }
    val entry = initialNormalizedUrl.toHttpUrlOrNull()
    if (preferNativeMail && ProfileWebApp.fromUrl(initialNormalizedUrl) == ProfileWebApp.Mail &&
        entry?.encodedPath == "/" && entry.encodedQuery == null && entry.encodedFragment == null) {
        NativeMailboxSheet(onDismiss)
        return
    }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var activeTargetUrl by remember(initialNormalizedUrl) { mutableStateOf(initialNormalizedUrl) }
    var targetTitle by remember(initialNormalizedUrl) { mutableStateOf(initialTitle) }
    var returnToLauncher by remember(url) { mutableStateOf(isAppsPlazaUrl(url)) }
    var actionSheetVisible by remember(activeTargetUrl) { mutableStateOf(false) }
    var keepFloatingOnExit by remember(activeTargetUrl) { mutableStateOf(false) }
    val launcherState = rememberSaveableStateHolder()

    if (isAppsPlazaUrl(activeTargetUrl)) {
        launcherState.SaveableStateProvider("mini_app_launcher") {
            MiniAppLauncher(onDismiss = onDismiss, onOpen = { entry ->
                returnToLauncher = true
                targetTitle = entry.name
                activeTargetUrl = entry.url
            }, onVerify = {
                returnToLauncher = true
                targetTitle = "安全验证"
                activeTargetUrl = "${Config.BASE_URL}/challenge"
            })
        }
        return
    }

    val closeApp: () -> Unit = {
        actionSheetVisible = false
        if (returnToLauncher) activeTargetUrl = LINUXDO_APPS_PLAZA_URL else onDismiss()
    }

    val uri = remember(activeTargetUrl) { runCatching { activeTargetUrl.toUri() }.getOrNull() }
    val validInAppUrl = remember(activeTargetUrl) {
        uri != null && uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() &&
            if (ProfileWebApp.isServiceHost(uri.host)) ProfileWebApp.fromUrl(activeTargetUrl) != null
            else isTrustedForumUrl(activeTargetUrl)
    }

    LaunchedEffect(activeTargetUrl, validInAppUrl) {
        if (!validInAppUrl) {
            if (uri == null || uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
                Toast.makeText(context, "无法打开此链接", Toast.LENGTH_SHORT).show()
            } else {
                openExternal(context, activeTargetUrl)
            }
            onDismiss()
        }
    }

    if (!validInAppUrl) return

    val (holder, _) = remember(activeTargetUrl) {
        MiniAppSessionPool.acquireOrCreate(
            context = context,
            url = activeTargetUrl,
            initialTitle = targetTitle,
            injectCss = injectCss,
        )
    }

    val geckoView = remember(holder) {
        GeckoManager.createGeckoView(context, allowTouchInterceptOverride = true)
    }
    val library = rememberMiniAppLibrary()
    LaunchedEffect(holder) {
        if (MiniAppEntry.isSandboxUrl(holder.entryUrl)) {
            if (!targetTitle.isNullOrBlank()) holder.title = targetTitle!!
            return@LaunchedEffect
        }
        val id = MiniAppEntry.idFromUrl(holder.entryUrl) ?: return@LaunchedEffect
        val cached = (library.state.recent + library.state.favorites).firstOrNull { it.id == id }
        val entry = cached ?: MiniAppEntry(id, targetTitle ?: "小程序")
        holder.appInfo = entry
        holder.title = entry.name
        library.update { it.visit(entry) }
        try {
            val info = withContext(Dispatchers.IO) {
                (context.applicationContext as App).container.topicRepository.fetchMiniAppInfo(id)
            }
            if (info != null && MiniAppSessionPool.activeHolder === holder) {
                holder.appInfo = info
                holder.title = info.name
                library.update { it.updateEntry(info) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Cached identity remains usable when the information endpoint is unavailable.
        }
    }

    val showPage = InAppViewport.shouldShowPage(
        holder.bootstrapping, holder.hasRenderedFirstPage, holder.showChallenge, holder.documentUrl,
        holder.revealTarget,
    )
    LaunchedEffect(holder, holder.loadEpoch, holder.documentUrl) {
        val epoch = holder.loadEpoch
        val documentUrl = holder.documentUrl
        if (InAppViewport.canRevealTarget(documentUrl)) {
            delay(2_000)
            val store = (context.applicationContext as? App)?.container?.sessionStore
            if (MiniAppSessionPool.activeHolder === holder && holder.loadEpoch == epoch &&
                holder.documentUrl == documentUrl && holder.mainFrameError == null &&
                MiniAppSessionPool.resolveAccountId(context) == holder.accountId &&
                (store?.sessionGeneration ?: 0L) == holder.accountGeneration) {
                // 普通网页的挑战可能没有主站脚本回报；显示页面供用户验证，内部准备页仍隐藏。
                holder.revealTarget = true
            }
        }
    }
    val pageUsable = holder.contentReady || holder.hasRenderedFirstPage
    var isTimeout by remember(holder) { mutableStateOf(false) }
    var challengeStalled by remember(holder) { mutableStateOf(false) }
    var dismissedChallengeShownAt by remember(holder) { mutableStateOf(0L) }
    LaunchedEffect(holder, holder.challengeShownAt, holder.showChallenge, pageUsable, holder.mainFrameError) {
        challengeStalled = false
        val shownAt = holder.challengeShownAt
        if (shownAt > 0L && holder.showChallenge && !pageUsable && holder.mainFrameError == null) {
            delay(MiniAppSessionPool.CHALLENGE_STALL_HINT_MS)
            if (holder.challengeShownAt == shownAt && holder.showChallenge &&
                !holder.contentReady && !holder.hasRenderedFirstPage && holder.mainFrameError == null) {
                challengeStalled = true
                org.linuxdo.android.net.NetDiagnostics.log(
                    "H5 容器安全验证 ${MiniAppSessionPool.CHALLENGE_STALL_HINT_MS / 1_000L}s 未完成 " +
                        "(验证组件出现=${holder.challengeWidgetSeen}，仅供参考)，提示用户",
                )
            }
        }
    }
    LaunchedEffect(holder, holder.loadEpoch, holder.hasRenderedFirstPage, holder.showChallenge, holder.mainFrameError) {
        isTimeout = false
        if (!holder.hasRenderedFirstPage && !holder.showChallenge && holder.mainFrameError == null) {
            delay(15_000)
            isTimeout = true
        }
    }

    DisposableEffect(holder, geckoView) {
        MiniAppSessionPool.markContainerEntered()
        // 内置浏览器可见期间暂停未读轮询、新话题探测与摘要预取，关闭后随机静默 3~5 秒再恢复。
        org.linuxdo.android.data.ApiQuotaPool.onInAppBrowserVisible(true)
        (geckoView.parent as? ViewGroup)?.removeView(geckoView)
        geckoView.alpha = if (showPage) 1f else 0f
        geckoView.setSession(holder.session)
        holder.session.setActive(true)

        val visibleBounds = android.graphics.Rect()
        val visibleFrame = android.graphics.Rect()
        val screenLocation = IntArray(2)
        val rootLocation = IntArray(2)
        var lastClipping = -1
        var disposed = false
        fun updateVisibleViewport() {
            if (disposed || geckoView.height <= 0 || !geckoView.getGlobalVisibleRect(visibleBounds)) return
            geckoView.getLocationOnScreen(screenLocation)
            geckoView.rootView.getLocationOnScreen(rootLocation)
            visibleBounds.offset(rootLocation[0], rootLocation[1])
            geckoView.getWindowVisibleDisplayFrame(visibleFrame)
            val rootInsets = ViewCompat.getRootWindowInsets(geckoView)
            val safeBottom = if (Build.VERSION.SDK_INT >= 30 && rootInsets != null) {
                val manager = geckoView.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val bottomInset = rootInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
                ).bottom
                manager.currentWindowMetrics.bounds.bottom - bottomInset
            } else visibleFrame.bottom
            val clipping = InAppViewport.bottomClipping(
                screenLocation[1], geckoView.height, minOf(visibleBounds.bottom, safeBottom),
            )
            if (clipping != lastClipping) {
                geckoView.setVerticalClipping(clipping)
                lastClipping = clipping
            }
        }
        val layoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener { updateVisibleViewport() }
        geckoView.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        geckoView.addWindowInsetsListener("linuxdo-in-app-viewport") { _, insets ->
            geckoView.post { updateVisibleViewport() }
            insets
        }
        ViewCompat.requestApplyInsets(geckoView)

        onDispose {
            disposed = true
            org.linuxdo.android.data.ApiQuotaPool.onInAppBrowserVisible(false)
            if (geckoView.viewTreeObserver.isAlive) geckoView.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
            geckoView.removeWindowInsetsListener("linuxdo-in-app-viewport")
            geckoView.setVerticalClipping(0)
            runCatching { geckoView.releaseSession() }
            MiniAppSessionPool.markContainerExited(
                expectedHolder = holder,
                keepFloating = keepFloatingOnExit || MiniAppSessionPool.isFloating,
            )
        }
    }

    val showColdStartOverlay = holder.mainFrameError == null && !showPage

    FullscreenDialog(
        onDismissRequest = closeApp,
    ) {
        BackHandler {
            when {
                actionSheetVisible -> actionSheetVisible = false
                holder.canGoBack -> holder.session.goBack()
                else -> closeApp()
            }
        }

        val isDark = IosTheme.colors.isDark
        val navBarBg = if (isDark) Color(0xFF191919) else Color(0xFFFFFFFF)
        val density = LocalDensity.current
        val dialogView = LocalView.current
        var bottomOverflowPx by remember { mutableStateOf(0) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(navBarBg)
                // 独立窗口按自己的安全区布局，避免复用主界面已消费的 Insets。
                .safeDrawingPadding(),
        ) {
            // 部分机型（如鸿蒙 / 卓易通容器）上 Dialog 窗口会整体下移状态栏高度，导致 MATCH_PARENT 底部溢出屏幕。
            // 这里对比安全区内测量底边与屏幕可用底边，有溢出时收缩内层容器，避免 GeckoView 底部内容被截断。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        val manager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                        val screenBottomPx = if (Build.VERSION.SDK_INT >= 30) {
                            manager.currentWindowMetrics.bounds.bottom
                        } else {
                            val metrics = android.util.DisplayMetrics()
                            @Suppress("DEPRECATION")
                            manager.defaultDisplay.getRealMetrics(metrics)
                            metrics.heightPixels
                        }
                        val bottomInset = ViewCompat.getRootWindowInsets(dialogView)?.getInsets(
                            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
                        )?.bottom ?: 0
                        val bottomOnScreen = coords.positionOnScreen().y + coords.size.height
                        val overflow = (bottomOnScreen - (screenBottomPx - bottomInset)).roundToInt().coerceAtLeast(0)
                        if (bottomOverflowPx != overflow) bottomOverflowPx = overflow
                    },
            ) {
            Box(Modifier.fillMaxSize().padding(bottom = with(density) { bottomOverflowPx.toDp() })) {
            Column(Modifier.fillMaxSize()) {
                // 1. 原生导航栏 (44dp) —— default 模式下显示完整顶栏，custom 模式下隐藏顶栏让视图置顶
                if (!holder.customNavMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .background(navBarBg),
                    ) {
                        // 左侧返回箭头与小程序标题
                        Row(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 6.dp, end = 102.dp)
                                .fillMaxHeight(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (holder.canGoBack) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .clickable { holder.session.goBack() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WeChatBackChevron(tint = if (isDark) Color(0xFFF0F0F0) else Color(0xFF191919))
                                }
                                Spacer(Modifier.width(2.dp))
                            } else {
                                Spacer(Modifier.width(8.dp))
                            }

                            // 小程序微光标识点
                            val info = holder.appInfo
                            if (info != null && info.name != "小程序") MiniAppIcon(info, Modifier.size(22.dp))
                            else MiniAppGridGlyph(if (isDark) Color.White else Color(0xFF191919), Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))

                            Text(
                                text = holder.title.ifBlank { defaultMiniAppTitle(holder.currentUrl, initialTitle) },
                                color = if (isDark) Color(0xFFF2F2F2) else Color(0xFF191919),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // 底部分割细线
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(
                                    if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f),
                                ),
                        )
                    }
                }

                // 顶部细微加载进度条 (仅在非冷启动遮罩期显示)
                if (holder.progress < 1f && !showColdStartOverlay) {
                    LinearProgressIndicator(
                        progress = { holder.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = Color(0xFF07C160), // 微信绿进度指示
                        trackColor = Color.Transparent,
                    )
                }

                // 加载慢提示横幅
                if (isTimeout && holder.mainFrameError == null && !showColdStartOverlay) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isDark) Color(0xFF33260D) else Color(0xFFFEF3C7))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "应用响应较慢，可尝试重新进入或切换网络",
                            color = if (isDark) Color(0xFFFCD34D) else Color(0xFF92400E),
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { MiniAppSessionPool.relaunchCurrent(holder.currentUrl) }) {
                            Text("重进", fontSize = 12.sp, color = IosTheme.colors.accent)
                        }
                        TextButton(onClick = { openExternal(context, holder.currentUrl) }) {
                            Text("外部打开", fontSize = 12.sp, color = IosTheme.colors.accent)
                        }
                    }
                }

                // 2. 小程序渲染视图区域 (GeckoView)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(IosTheme.colors.groupedBackground),
                ) {
                    if (holder.mainFrameError != null) {
                        MiniAppErrorView(
                            errorMessage = holder.mainFrameError.orEmpty(),
                            onRetry = {
                                MiniAppSessionPool.relaunchCurrent()
                            },
                            onOpenExternal = { openExternal(context, holder.currentUrl) },
                        )
                    } else {
                        AndroidView(
                            factory = { geckoView },
                            modifier = Modifier.fillMaxSize().clipToBounds(),
                            update = { view ->
                                view.alpha = if (showPage) 1f else org.linuxdo.android.net.BrowserSession.HIDDEN_ACTIVE_VIEW_ALPHA
                            },
                        )
                    }

                    if (challengeStalled && holder.showChallenge && !pageUsable &&
                        holder.mainFrameError == null && dismissedChallengeShownAt != holder.challengeShownAt) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 16.dp, vertical = 20.dp)
                                .fillMaxWidth()
                                .background(Color(0xE6202020), RoundedCornerShape(12.dp))
                                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "安全验证较慢，若未出现验证框可刷新重试或切换网络",
                                color = Color.White,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { MiniAppSessionPool.relaunchCurrent(holder.currentUrl) }) {
                                Text("刷新", color = Color(0xFFFFD60A), fontSize = 13.sp)
                            }
                            TextButton(onClick = { dismissedChallengeShownAt = holder.challengeShownAt }) {
                                Text("关闭", color = Color(0xB3FFFFFF), fontSize = 13.sp)
                            }
                        }
                    }

                    if (showColdStartOverlay) {
                        MiniAppColdStartOverlay(
                            slow = isTimeout,
                            onRetry = { MiniAppSessionPool.relaunchCurrent() },
                        )
                    }
                }
            }

            // Custom 沉浸模式下，若可后退，在左上角提供半透明胶囊返回键
            if (holder.customNavMode && holder.canGoBack) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 10.dp, top = 6.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (isDark) Color(0x66000000) else Color(0xCCFFFFFF))
                        .border(
                            0.5.dp,
                            if (isDark) Color(0x26FFFFFF) else Color(0x1A000000),
                            CircleShape,
                        )
                        .clickable { holder.session.goBack() },
                    contentAlignment = Alignment.Center,
                ) {
                    WeChatBackChevron(tint = if (isDark) Color(0xFFF2F2F2) else Color(0xFF191919))
                }
            }

            // 3. 右上角恒定置顶悬浮的微信同款胶囊按钮 [ ··· | (O) ]
            // 严格对齐规范：宽 87dp，高 32dp，距右边缘 7dp，垂直居中于 44dp 导航栏内（上下边距各 6dp）
            WeChatCapsuleButton(
                isDark = isDark,
                onMoreClick = { actionSheetVisible = true },
                onCloseClick = closeApp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 7.dp),
            )

            // 4. 微信同款底部双排横向滚动菜单 (ActionSheet)
            AnimatedVisibility(
                visible = actionSheetVisible,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { actionSheetVisible = false },
                )
            }

            AnimatedVisibility(
                visible = actionSheetVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(160)),
            ) {
                MiniAppActionSheet(
                    title = holder.title.ifBlank { defaultMiniAppTitle(holder.currentUrl, initialTitle) },
                    currentUrl = holder.currentUrl,
                    isFloating = MiniAppSessionPool.isFloating,
                    customNavMode = holder.customNavMode,
                    desktopMode = holder.desktopMode,
                    canGoBack = holder.canGoBack,
                    isFavorite = library.state.favorites.any { it.id == holder.appInfo?.id },
                    onToggleFavorite = holder.appInfo?.let { info ->
                        { library.update { it.toggleFavorite(info) }; actionSheetVisible = false }
                    },
                    onToggleFloat = {
                        actionSheetVisible = false
                        if (MiniAppSessionPool.isFloating) {
                            MiniAppSessionPool.toggleFloatingState(false)
                            Toast.makeText(context, "已取消浮窗", Toast.LENGTH_SHORT).show()
                        } else {
                            keepFloatingOnExit = true
                            MiniAppSessionPool.toggleFloatingState(true)
                            Toast.makeText(context, "已最小化为浮窗，点击侧边气泡可秒回", Toast.LENGTH_SHORT).show()
                            closeApp()
                        }
                    },
                    onRelaunch = {
                        actionSheetVisible = false
                        MiniAppSessionPool.relaunchCurrent(holder.currentUrl)
                    },
                    onToggleCustomNav = {
                        actionSheetVisible = false
                        holder.customNavMode = !holder.customNavMode
                    },
                    onToggleDesktopMode = {
                        actionSheetVisible = false
                        holder.toggleDesktopMode()
                    },
                    onGoBack = {
                        actionSheetVisible = false
                        if (holder.canGoBack) holder.session.goBack()
                    },
                    onCopyLink = {
                        actionSheetVisible = false
                        clipboard.setText(AnnotatedString(miniAppPublicUrl(holder.currentUrl)))
                        Toast.makeText(context, "小程序链接已复制", Toast.LENGTH_SHORT).show()
                    },
                    onShare = {
                        actionSheetVisible = false
                        shareMiniAppLink(context, holder.title, miniAppPublicUrl(holder.currentUrl))
                    },
                    onOpenExternal = {
                        actionSheetVisible = false
                        openExternal(context, holder.currentUrl)
                    },
                    onDestroyAndExit = {
                        actionSheetVisible = false
                        MiniAppSessionPool.destroyCurrent()
                        closeApp()
                    },
                    onDismiss = { actionSheetVisible = false },
                )
            }
            }
            }
        }
    }
}

/**
 * 1:1 复刻微信小程序右上角胶囊按钮 `[ ··· | (O) ]`
 *
 * 尺寸参数：
 * - 宽 `87dp`，高 `32dp`，圆角半径 `16dp`，边框 `0.5dp`
 * - 浅色模式：背景 `#CCFFFFFF`，边框 `#1A000000`，分割线 `#26000000`
 * - 深色模式：背景 `#40000000`，边框 `#26FFFFFF`，分割线 `#33FFFFFF`
 * - 中间分割线：宽 `0.5dp`，高 `18dp`
 */
@Composable
fun WeChatCapsuleButton(
    isDark: Boolean,
    onMoreClick: () -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val capsuleShape = RoundedCornerShape(16.dp)
    val bgColor = if (isDark) Color(0x52000000) else Color(0xCCFFFFFF)
    val borderColor = if (isDark) Color(0x26FFFFFF) else Color(0x1A000000)
    val dividerColor = if (isDark) Color(0x33FFFFFF) else Color(0x26000000)
    val iconColor = if (isDark) Color(0xFFF5F5F5) else Color(0xFF191919)

    Row(
        modifier = modifier
            .width(87.dp)
            .height(32.dp)
            .shadow(
                elevation = 1.dp,
                shape = capsuleShape,
                ambientColor = Color.Black.copy(alpha = 0.05f),
                spotColor = Color.Black.copy(alpha = 0.08f),
            )
            .clip(capsuleShape)
            .background(bgColor)
            .border(0.5.dp, borderColor, capsuleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左半区：··· 更多菜单按钮 (43.25dp)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clickable(onClick = onMoreClick),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(20.dp)) {
                val cy = size.height / 2f
                val sideRadius = 1.65.dp.toPx()
                val centerRadius = 2.25.dp.toPx() // 微信规范：中间圆点略大于两侧圆点
                drawCircle(iconColor, sideRadius, Offset(size.width * 0.20f, cy))
                drawCircle(iconColor, centerRadius, Offset(size.width * 0.50f, cy))
                drawCircle(iconColor, sideRadius, Offset(size.width * 0.80f, cy))
            }
        }

        // 中间分割线：宽 0.5dp，高 18dp
        Box(
            modifier = Modifier
                .width(0.5.dp)
                .height(18.dp)
                .background(dividerColor),
        )

        // 右半区：(O) 靶心关闭按钮 (43.25dp)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clickable(onClick = onCloseClick),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(20.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerRadius = 7.4.dp.toPx()
                val innerRadius = 2.4.dp.toPx()
                drawCircle(
                    color = iconColor,
                    radius = outerRadius,
                    center = center,
                    style = Stroke(width = 1.65.dp.toPx()),
                )
                drawCircle(
                    color = iconColor,
                    radius = innerRadius,
                    center = center,
                )
            }
        }
    }
}

@Composable
private fun MiniAppColdStartOverlay(
    slow: Boolean,
    onRetry: () -> Unit,
) {
    val isDark = IosTheme.colors.isDark
    val bgColor = if (isDark) Color(0xFF191919) else Color(0xFFFFFFFF)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .pointerInput(Unit) { detectTapGestures(onTap = {}) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.offset(y = (-22).dp),
        ) {
            CircularProgressIndicator(Modifier.size(26.dp), color = if (isDark) Color.White else Color(0xFF333333),
                trackColor = if (isDark) Color(0xFF444444) else Color(0xFFEAEAEA), strokeWidth = 2.dp)
            Spacer(Modifier.height(16.dp))
            Text(if (slow) "加载时间较长" else "加载中…", color = IosTheme.colors.secondaryLabel, fontSize = 14.sp)
            if (slow) TextButton(onClick = onRetry) { Text("重新加载", color = IosTheme.colors.accent) }
        }
    }
}

@Composable
private fun MiniAppGridGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.width / 5f
        repeat(3) { row -> repeat(3) { column ->
            drawRect(tint, Offset(column * unit * 1.7f, row * unit * 1.7f), Size(unit, unit))
        } }
    }
}

/**
 * 微信同款三圆点水平排列交替缩放呼吸加载动画。
 */
@Composable
fun WeChatThreeDotsLoader(
    modifier: Modifier = Modifier,
    dotColor: Color = Color(0xFF07C160),
) {
    val transition = rememberInfiniteTransition(label = "wechat-dots")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 960, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "dots-phase",
    )

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            val distance = kotlin.math.abs(phase - index - 0.5f)
            val activeFactor = (1f - (distance / 1.2f).coerceIn(0f, 1f))
            val scale = 0.65f + 0.45f * activeFactor
            val alpha = 0.32f + 0.68f * activeFactor
            Box(
                modifier = Modifier
                    .size(7.5.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    }
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
    }
}

/**
 * 点击胶囊左侧 `···` 弹出的微信风格双排横向滚动抽屉菜单 (`ActionSheet`)。
 */
@Composable
private fun MiniAppActionSheet(
    title: String,
    currentUrl: String,
    isFloating: Boolean,
    customNavMode: Boolean,
    desktopMode: Boolean,
    canGoBack: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onToggleFloat: () -> Unit,
    onRelaunch: () -> Unit,
    onToggleCustomNav: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onGoBack: () -> Unit,
    onCopyLink: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit,
    onDestroyAndExit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = IosTheme.colors.isDark
    val sheetBg = if (isDark) Color(0xFF1F1F1F) else Color(0xFFF7F7F7)
    val cardBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFFFFFFF)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(sheetBg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {},
    ) {
        // 顶部小程序身份头栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(cardBg)
                    .border(1.dp, Color(0xFF07C160).copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                MiniAppTinyEmblem(isMiniApp = true, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = title,
                        color = IosTheme.colors.label,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF07C160).copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "轻应用",
                            color = Color(0xFF07C160),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = currentUrl,
                    color = IosTheme.colors.secondaryLabel,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(Modifier.fillMaxWidth().height(0.5.dp).background(dividerColor))

        // 第一排：核心容器操作（浮窗、沉浸全屏、电脑手机模式切换、重新进入、移出我的）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            ActionSheetItem(
                label = if (isFloating) "取消浮窗" else "浮窗",
                iconBg = cardBg,
                badgeColor = if (isFloating) Color(0xFF07C160) else null,
                onClick = onToggleFloat,
            ) {
                MiniActionIconFloat(tint = if (isFloating) Color(0xFF07C160) else IosTheme.colors.label)
            }

            ActionSheetItem(
                label = if (customNavMode) "标准顶栏" else "沉浸全屏",
                iconBg = cardBg,
                badgeColor = if (customNavMode) Color(0xFF0284C7) else null,
                onClick = onToggleCustomNav,
            ) {
                MiniActionIconFullscreen(tint = if (customNavMode) Color(0xFF0284C7) else IosTheme.colors.label)
            }

            ActionSheetItem(
                label = if (desktopMode) "访问手机版" else "访问电脑版",
                iconBg = cardBg,
                badgeColor = if (desktopMode) Color(0xFF0284C7) else null,
                onClick = onToggleDesktopMode,
                itemWidth = 80.dp,
            ) {
                MiniActionIconDevice(desktop = !desktopMode, tint = IosTheme.colors.label)
            }

            ActionSheetItem(
                label = "重新进入",
                iconBg = cardBg,
                onClick = onRelaunch,
            ) {
                MiniActionIconRefresh(tint = IosTheme.colors.label)
            }

            if (onToggleFavorite != null) {
                ActionSheetItem(
                    label = if (isFavorite) "移出我的" else "添加到我的",
                    iconBg = cardBg,
                    badgeColor = if (isFavorite) Color(0xFF07C160) else null,
                    onClick = onToggleFavorite,
                ) { Text(if (isFavorite) "✓" else "+", color = Color(0xFF07C160), fontSize = 28.sp) }
            }

            if (canGoBack) {
                ActionSheetItem(
                    label = "返回上页",
                    iconBg = cardBg,
                    onClick = onGoBack,
                ) {
                    WeChatBackChevron(tint = IosTheme.colors.label, modifier = Modifier.size(22.dp))
                }
            }
        }

        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.5.dp).background(dividerColor))

        // 第二排：分享与系统级操作（转发分享、复制链接、外部浏览器、彻底关闭）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            ActionSheetItem(
                label = "转发分享",
                iconBg = cardBg,
                onClick = onShare,
            ) {
                MiniActionIconShare(tint = Color(0xFF07C160))
            }

            ActionSheetItem(
                label = "复制链接",
                iconBg = cardBg,
                onClick = onCopyLink,
            ) {
                MiniActionIconCopy(tint = IosTheme.colors.label)
            }

            ActionSheetItem(
                label = "浏览器打开",
                iconBg = cardBg,
                onClick = onOpenExternal,
            ) {
                MiniActionIconBrowser(tint = Color(0xFF0284C7))
            }

            ActionSheetItem(
                label = "关闭小程序",
                iconBg = cardBg,
                onClick = onDestroyAndExit,
            ) {
                MiniActionIconPowerOff(tint = Color(0xFFFF4D4F))
            }
        }

        Spacer(Modifier.height(6.dp))

        // 底部取消按钮
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(cardBg)
                .clickable(onClick = onDismiss)
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "取消",
                color = IosTheme.colors.label,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ActionSheetItem(
    label: String,
    iconBg: Color,
    badgeColor: Color? = null,
    onClick: () -> Unit,
    itemWidth: androidx.compose.ui.unit.Dp = 64.dp,
    icon: @Composable () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(itemWidth)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(iconBg)
                .then(
                    if (badgeColor != null) {
                        Modifier.border(1.2.dp, badgeColor.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = label,
            color = IosTheme.colors.secondaryLabel,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 全局侧边吸附的微信小程序浮窗气泡 (`MiniAppFloatingPill`)。
 *
 * 当用户在小程序内选择「浮窗」后，悬浮在宿主 App 侧边，支持上下拖动与左右贴边吸附，
 * 点击即可 0 秒热启动回到刚才正在运行的五子棋或轻应用现场。
 */
@Composable
fun MiniAppFloatingPill(
    onRestore: (url: String) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: dev.chrisbanes.haze.HazeState? = null,
) {
    val holder = MiniAppSessionPool.activeHolder
    val visible = holder != null && MiniAppSessionPool.isFloating && !MiniAppSessionPool.isContainerVisible
    if (!visible || holder == null) return

    val density = LocalDensity.current
    val isDark = IosTheme.colors.isDark

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val maxHeightPx = with(density) { maxHeight.toPx() }
        val pillWidthPx = with(density) { 148.dp.toPx() }
        val pillHeightPx = with(density) { 44.dp.toPx() }
        val edgeMarginPx = with(density) { 10.dp.toPx() }
        val minYPx = with(density) { 88.dp.toPx() }
        val maxYPx = (maxHeightPx - pillHeightPx - with(density) { 110.dp.toPx() }).coerceAtLeast(minYPx)

        var currentX by remember(maxWidthPx) {
            mutableFloatStateOf(
                if (MiniAppSessionPool.floatXOnRight) {
                    (maxWidthPx - pillWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                } else {
                    edgeMarginPx
                },
            )
        }
        var currentY by remember(maxHeightPx) {
            mutableFloatStateOf(
                (minYPx + (maxYPx - minYPx) * MiniAppSessionPool.floatYRatio).coerceIn(minYPx, maxYPx),
            )
        }

        val pillShape = RoundedCornerShape(22.dp)
        // 拖动时不挂实时模糊，松手后恢复磨玻璃。
        var dragging by remember { mutableStateOf(false) }
        val bgBrush = if (isDark) {
            Brush.horizontalGradient(listOf(Color(0xEE222631), Color(0xEE1A1D26)))
        } else {
            Brush.horizontalGradient(listOf(Color(0xF5FFFFFF), Color(0xF5F0FDF4)))
        }

        Row(
            modifier = Modifier
                .offset { IntOffset(currentX.roundToInt(), currentY.roundToInt()) }
                .height(44.dp)
                .widthIn(min = 124.dp, max = 168.dp)
                .shadow(10.dp, pillShape, ambientColor = Color(0xFF07C160).copy(alpha = 0.25f))
                .clip(pillShape)
                .then(
                    if (!dragging && hazeState != null && org.linuxdo.android.ui.design.AppGlass.active) {
                        Modifier.appGlassEffect(hazeState, pillShape, highlightBorder = false)
                    } else {
                        Modifier.background(bgBrush)
                    },
                )
                .border(
                    1.dp,
                    if (isDark) Color(0x5507C160) else Color(0x6607C160),
                    pillShape,
                )
                .pointerInput(maxWidthPx, maxHeightPx) {
                    detectDragGestures(
                        onDragStart = { dragging = true },
                        onDragCancel = { dragging = false },
                        onDragEnd = {
                            dragging = false
                            val centerX = currentX + pillWidthPx / 2f
                            val snapRight = centerX >= maxWidthPx / 2f
                            MiniAppSessionPool.floatXOnRight = snapRight
                            currentX = if (snapRight) {
                                (maxWidthPx - pillWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                            } else {
                                edgeMarginPx
                            }
                            if (maxYPx > minYPx) {
                                MiniAppSessionPool.floatYRatio = ((currentY - minYPx) / (maxYPx - minYPx)).coerceIn(0f, 1f)
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            currentX = (currentX + dragAmount.x).coerceIn(
                                edgeMarginPx,
                                (maxWidthPx - pillWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx),
                            )
                            currentY = (currentY + dragAmount.y).coerceIn(minYPx, maxYPx)
                        },
                    )
                }
                .clickable { onRestore(holder.currentUrl) }
                .padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF07C160).copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                MiniAppTinyEmblem(isMiniApp = true, modifier = Modifier.size(17.dp))
            }

            Spacer(Modifier.width(7.dp))

            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = holder.title.ifBlank { "L 站轻应用" },
                    color = IosTheme.colors.label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "点击回到小程序",
                    color = Color(0xFF07C160),
                    fontSize = 9.5.sp,
                    maxLines = 1,
                )
            }

            Spacer(Modifier.width(6.dp))

            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable { MiniAppSessionPool.destroyCurrent() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "✕",
                    color = IosTheme.colors.secondaryLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun MiniAppErrorView(
    errorMessage: String,
    onRetry: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(IosTheme.colors.groupedBackground)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MiniAppTinyEmblem(isMiniApp = true, modifier = Modifier.size(44.dp))
            Text(
                text = "小程序页面加载未完成",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = IosTheme.colors.label,
            )
            Text(
                text = errorMessage,
                fontSize = 13.5.sp,
                color = IosTheme.colors.secondaryLabel,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF07C160))
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 20.dp, vertical = 9.dp),
                ) {
                    Text("重新加载", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(IosTheme.colors.card)
                        .border(0.5.dp, IosTheme.colors.separator, RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenExternal)
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Text("外部浏览器", color = IosTheme.colors.label, fontSize = 13.5.sp)
                }
            }
        }
    }
}

/**
 * 小程序 S 形双环/四叶魔方微光徽章图标。
 */
@Composable
fun MiniAppTinyEmblem(
    isMiniApp: Boolean = true,
    modifier: Modifier = Modifier.size(20.dp),
) {
    val primary = if (isMiniApp) Color(0xFF07C160) else Color(0xFF0284C7)
    val secondary = if (isMiniApp) Color(0xFF0284C7) else Color(0xFF38BDF8)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = (w * 0.11f).coerceAtLeast(2f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // 左上与右下交织的双胶囊环（致敬微信小程序 S 环与 L 站极客积木）
        drawArc(
            color = primary,
            startAngle = 120f,
            sweepAngle = 250f,
            useCenter = false,
            topLeft = Offset(w * 0.14f, h * 0.14f),
            size = Size(w * 0.48f, h * 0.48f),
            style = stroke,
        )
        drawArc(
            color = secondary,
            startAngle = -60f,
            sweepAngle = 250f,
            useCenter = false,
            topLeft = Offset(w * 0.38f, h * 0.38f),
            size = Size(w * 0.48f, h * 0.48f),
            style = stroke,
        )
    }
}

@Composable
private fun WeChatBackChevron(
    tint: Color,
    modifier: Modifier = Modifier.size(20.dp),
) {
    Canvas(modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.65f, size.height * 0.20f)
            lineTo(size.width * 0.32f, size.height * 0.50f)
            lineTo(size.width * 0.65f, size.height * 0.80f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun MiniActionIconFloat(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.16f, size.height * 0.16f),
            size = Size(size.width * 0.68f, size.height * 0.68f),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            style = stroke,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.46f, size.height * 0.46f),
            size = Size(size.width * 0.30f, size.height * 0.30f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
        )
    }
}

@Composable
private fun MiniActionIconRefresh(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = 35f,
            sweepAngle = 285f,
            useCenter = false,
            topLeft = Offset(size.width * 0.18f, size.height * 0.18f),
            size = Size(size.width * 0.64f, size.height * 0.64f),
            style = stroke,
        )
        val arrow = Path().apply {
            moveTo(size.width * 0.62f, size.height * 0.12f)
            lineTo(size.width * 0.82f, size.height * 0.24f)
            lineTo(size.width * 0.66f, size.height * 0.38f)
        }
        drawPath(arrow, tint, style = stroke)
    }
}

@Composable
private fun MiniActionIconDevice(desktop: Boolean, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * if (desktop) 0.08f else 0.28f, size.height * 0.12f),
            size = Size(size.width * if (desktop) 0.84f else 0.44f, size.height * if (desktop) 0.58f else 0.76f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = stroke,
        )
        if (desktop) {
            drawLine(tint, Offset(size.width * 0.5f, size.height * 0.70f), Offset(size.width * 0.5f, size.height * 0.88f), stroke.width)
            drawLine(tint, Offset(size.width * 0.32f, size.height * 0.88f), Offset(size.width * 0.68f, size.height * 0.88f), stroke.width)
        } else {
            drawCircle(tint, 1.dp.toPx(), Offset(size.width * 0.5f, size.height * 0.77f))
        }
    }
}

@Composable
private fun MiniActionIconFullscreen(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val l = size.width * 0.20f
        val r = size.width * 0.80f
        val t = size.height * 0.20f
        val b = size.height * 0.80f
        val d = size.width * 0.18f
        val p = Path().apply {
            moveTo(l, t + d); lineTo(l, t); lineTo(l + d, t)
            moveTo(r - d, t); lineTo(r, t); lineTo(r, t + d)
            moveTo(l, b - d); lineTo(l, b); lineTo(l + d, b)
            moveTo(r - d, b); lineTo(r, b); lineTo(r, b - d)
        }
        drawPath(p, tint, style = stroke)
    }
}

@Composable
private fun MiniActionIconShare(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p = Path().apply {
            moveTo(size.width * 0.50f, size.height * 0.16f)
            lineTo(size.width * 0.50f, size.height * 0.62f)
            moveTo(size.width * 0.34f, size.height * 0.32f)
            lineTo(size.width * 0.50f, size.height * 0.16f)
            lineTo(size.width * 0.66f, size.height * 0.32f)
            moveTo(size.width * 0.22f, size.height * 0.48f)
            lineTo(size.width * 0.22f, size.height * 0.80f)
            lineTo(size.width * 0.78f, size.height * 0.80f)
            lineTo(size.width * 0.78f, size.height * 0.48f)
        }
        drawPath(p, tint, style = stroke)
    }
}

@Composable
private fun MiniActionIconCopy(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.32f, size.height * 0.32f),
            size = Size(size.width * 0.50f, size.height * 0.50f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = stroke,
        )
        val back = Path().apply {
            moveTo(size.width * 0.26f, size.height * 0.64f)
            lineTo(size.width * 0.18f, size.height * 0.64f)
            lineTo(size.width * 0.18f, size.height * 0.18f)
            lineTo(size.width * 0.64f, size.height * 0.18f)
            lineTo(size.width * 0.64f, size.height * 0.26f)
        }
        drawPath(back, tint, style = stroke)
    }
}

@Composable
private fun MiniActionIconBrowser(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.width * 0.34f
        drawCircle(tint, radius, center, style = stroke)
        drawLine(tint, Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), strokeWidth = 1.5.dp.toPx())
        drawOval(
            color = tint,
            topLeft = Offset(center.x - radius * 0.5f, center.y - radius),
            size = Size(radius, radius * 2f),
            style = stroke,
        )
    }
}

@Composable
private fun MiniActionIconPowerOff(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(
            color = tint,
            start = Offset(size.width * 0.50f, size.height * 0.16f),
            end = Offset(size.width * 0.50f, size.height * 0.50f),
            strokeWidth = 1.9.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawArc(
            color = tint,
            startAngle = -55f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(size.width * 0.20f, size.height * 0.22f),
            size = Size(size.width * 0.60f, size.height * 0.60f),
            style = stroke,
        )
    }
}

private fun shareMiniAppLink(context: Context, title: String, url: String) {
    runCatching {
        val shareText = if (title.isNotBlank()) "【$title】 $url" else url
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title.ifBlank { "L 站轻应用" })
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        context.startActivity(Intent.createChooser(sendIntent, "分享小程序").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        Toast.makeText(context, "暂时无法调起系统分享", Toast.LENGTH_SHORT).show()
    }
}

internal fun describeGeckoLoadError(error: WebRequestError): String = when (error.code) {
    WebRequestError.ERROR_UNKNOWN_HOST -> "域名解析失败，请检查网络连接 (${error.code})"
    WebRequestError.ERROR_NET_TIMEOUT -> "网络连接超时，请刷新重试 (${error.code})"
    WebRequestError.ERROR_OFFLINE -> "当前网络已断开 (${error.code})"
    WebRequestError.ERROR_NET_RESET, WebRequestError.ERROR_NET_INTERRUPT -> "连接被意外中断，请刷新重试 (${error.code})"
    WebRequestError.ERROR_SECURITY_SSL, WebRequestError.ERROR_SECURITY_BAD_CERT,
    WebRequestError.ERROR_BAD_HSTS_CERT -> "安全连接握手失败 (${error.code})"
    else -> "网络连接异常 (${error.category}/${error.code})"
}

@Composable
private fun NativeMailboxSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container
    val store = container.sessionStore
    val accountId = store.currentUserId() ?: 0L
    val generation = store.sessionGeneration
    val colors = IosTheme.colors
    var showWeb by remember(accountId) { mutableStateOf(false) }
    if (accountId <= 0L) {
        Dialog(onDismissRequest = onDismiss) {
            Column(Modifier.background(colors.card, RoundedCornerShape(16.dp)).padding(22.dp)) {
                Text("请先登录 L 站，再配置专属邮箱", color = colors.label)
                TextButton(onClick = onDismiss) { Text("返回") }
            }
        }
        return
    }
    val repository = remember(accountId, generation) { NativeMailRepository(context, accountId, generation) }
    val initial = remember(accountId, generation) { runCatching { container.accountManager.nativeMailCredentials(accountId) } }
    var credentials by remember(repository) { mutableStateOf(initial.getOrNull()) }
    var storageReadable by remember(repository) { mutableStateOf(initial.isSuccess) }
    var settingsOpen by remember(repository) { mutableStateOf(initial.getOrNull() == null) }
    var address by remember(repository) { mutableStateOf(initial.getOrNull()?.address.orEmpty()) }
    var username by remember(repository) { mutableStateOf(initial.getOrNull()?.username.orEmpty()) }
    var password by remember(repository) { mutableStateOf("") }
    var messages by remember(repository) { mutableStateOf(emptyList<NativeMailSummary>()) }
    var total by remember(repository) { mutableStateOf(0) }
    var nextSequence by remember(repository) { mutableStateOf(0) }
    var uidValidity by remember(repository) { mutableStateOf(0L) }
    var selected by remember(repository) { mutableStateOf<NativeMailBody?>(null) }
    var draft by remember(repository) { mutableStateOf<NativeMailDraft?>(null) }
    var busy by remember(repository) { mutableStateOf("") }
    var notice by remember(repository) { mutableStateOf<String?>(null) }
    var error by remember(repository) { mutableStateOf(if (initial.isFailure) "邮箱配置暂时无法读取，请重试" else null) }
    val scope = rememberCoroutineScope()
    val sending = busy == "发送中"
    fun isOwner(): Boolean = store.currentUserId() == accountId && store.sessionGeneration == generation
    fun perform(label: String, action: suspend () -> Unit) {
        if (busy.isNotEmpty() || !isOwner()) return
        busy = label
        error = null
        notice = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isOwner()) {
                    error = describeNativeMailError(failure) +
                        if (label == "发送中") "；若发送时连接中断，请先查看已发送邮件，再决定是否重试" else ""
                    org.linuxdo.android.net.NetDiagnostics.log("邮箱 $label 失败 type=${failure.javaClass.simpleName}")
                }
            } finally {
                if (isOwner()) busy = ""
            }
        }
    }
    fun applyPage(page: org.linuxdo.android.data.NativeMailPage, append: Boolean) {
        if (!isOwner()) return
        messages = (if (append) messages + page.messages else page.messages).distinctBy { it.uid }
        total = page.total
        nextSequence = page.nextSequence
        uidValidity = page.uidValidity
    }
    fun refresh(append: Boolean = false) {
        val configured = credentials ?: return
        perform("收信中") { applyPage(repository.inbox(configured, if (append) nextSequence else 0, if (append) uidValidity else 0L), append) }
    }
    val back: () -> Unit = {
        if (!sending) {
            when {
                draft != null -> draft = null
                selected != null -> selected = null
                settingsOpen && credentials != null -> { settingsOpen = false; password = "" }
                else -> onDismiss()
            }
        }
    }
    DisposableEffect(repository) { onDispose { repository.close() } }
    LaunchedEffect(repository) {
        if (credentials != null) refresh()
        while (true) {
            delay(400)
            if (!isOwner()) { onDismiss(); break }
        }
    }
    FullscreenDialog(
        onDismissRequest = back,
    ) {
        BackHandler(onBack = back)
        Column(Modifier.fillMaxSize().background(colors.groupedBackground).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().background(colors.card).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = back, enabled = !sending) { Text("返回", color = colors.accent) }
                Text(
                    when { draft != null -> "写邮件"; selected != null -> "邮件"; settingsOpen -> "邮箱配置"; else -> "专属邮箱" },
                    color = colors.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showWeb = true }, enabled = !sending) { Text("网页管理", color = colors.accent) }
                if (credentials != null && draft == null && selected == null) {
                    TextButton(onClick = { settingsOpen = !settingsOpen; password = "" }, enabled = busy.isEmpty()) {
                        Text(if (settingsOpen) "收件箱" else "配置", color = colors.accent)
                    }
                }
            }
            if (busy.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.accent)
                    Text(busy, Modifier.padding(start = 9.dp), color = colors.secondaryLabel, fontSize = 13.sp)
                }
            }
            error?.let { Text(it, color = colors.destructive, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(14.dp)) }
            notice?.let { Text(it, color = colors.secondaryLabel, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(14.dp)) }
            when {
                draft != null -> {
                    val currentDraft = draft!!
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Text("发件人：${credentials?.address.orEmpty()}", color = colors.secondaryLabel, fontSize = 13.sp)
                        NativeMailField("收件人（多个地址用逗号分隔）", currentDraft.recipients, { draft = currentDraft.copy(recipients = it) }, enabled = !sending)
                        NativeMailField("主题", currentDraft.subject, { draft = currentDraft.copy(subject = it) }, enabled = !sending)
                        NativeMailField("正文", currentDraft.text, { draft = currentDraft.copy(text = it) }, minLines = 10, enabled = !sending)
                        TextButton(onClick = {
                            val configured = credentials ?: return@TextButton
                            perform("发送中") {
                                val warning = repository.send(configured, currentDraft)
                                if (isOwner()) {
                                    draft = null
                                    notice = warning ?: "邮件已发送"
                                }
                            }
                        }, enabled = busy.isEmpty() && currentDraft.recipients.isNotBlank() && currentDraft.text.isNotBlank()) { Text("发送邮件", color = colors.accent) }
                    }
                }
                selected != null -> {
                    val body = selected!!
                    Column(Modifier.fillMaxWidth().background(colors.card).padding(16.dp)) {
                        Text(body.summary.subject, color = colors.label, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Text(body.summary.sender, color = colors.secondaryLabel, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        Text("收件人：${body.recipients}", color = colors.secondaryLabel, fontSize = 12.sp)
                        Row {
                            TextButton(onClick = {
                                draft = NativeMailDraft(
                                    body.replyTo,
                                    if (body.summary.subject.startsWith("Re:", true)) body.summary.subject else "Re: ${body.summary.subject}",
                                    "\n\n----- 原邮件 -----\n${body.summary.sender}\n${body.text.take(30_000)}",
                                    body.messageId,
                                    listOfNotNull(body.references, body.messageId).joinToString(" ").takeLast(2000).ifBlank { null },
                                )
                            }, enabled = busy.isEmpty() && body.replyTo.isNotBlank()) { Text("回复", color = colors.accent) }
                        }
                        if (body.attachments.isNotEmpty()) Text("附件：${body.attachments.joinToString()}（可在网页管理中打开）", color = colors.secondaryLabel, fontSize = 12.sp)
                        if (body.truncated) Text("正文较大，已截取显示；完整内容可在网页邮箱查看", color = colors.secondaryLabel, fontSize = 12.sp)
                    }
                    NativeMailReader(body, Modifier.weight(1f).fillMaxWidth())
                }
                settingsOpen -> {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Text("输入邮箱管理中设置的独立邮箱密码，配置会按当前 L 站账号加密保存。", color = colors.secondaryLabel, fontSize = 14.sp)
                        Text("mail.linux.do · IMAP 993 / SMTP 465 · TLS", color = colors.secondaryLabel, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                        NativeMailField("邮箱地址", address, { address = it }, enabled = busy.isEmpty())
                        NativeMailField("登录名（与邮箱地址相同可留空）", username, { username = it }, enabled = busy.isEmpty())
                        NativeMailField(if (credentials == null) "独立邮箱密码" else "密码（不修改可留空）", password, { password = it }, password = true, enabled = busy.isEmpty())
                        Row {
                            TextButton(onClick = {
                                perform("登录中") {
                                    val login = username.trim().ifBlank { address.trim() }
                                    val old = credentials?.takeIf { it.address == address.trim() && it.username == login }
                                    val candidate = NativeMailCredentials(address.trim(), login, password.ifEmpty { old?.password.orEmpty() })
                                    require(candidate.password.isNotBlank() && login.isNotBlank()) { "请填写邮箱密码和登录名" }
                                    jakarta.mail.internet.InternetAddress(candidate.address, true).validate()
                                    val page = repository.inbox(candidate)
                                    if (isOwner()) {
                                        withContext(Dispatchers.IO) { container.accountManager.saveNativeMailCredentials(accountId, candidate) }
                                        if (isOwner()) {
                                            credentials = candidate
                                            settingsOpen = false
                                            password = ""
                                            applyPage(page, false)
                                        }
                                    }
                                }
                            }, enabled = busy.isEmpty() && storageReadable) { Text("登录并保存", color = colors.accent) }
                            TextButton(onClick = { perform("检测中") { val result = repository.probe(); if (isOwner()) notice = result } }, enabled = busy.isEmpty()) {
                                Text("检测连接", color = colors.accent)
                            }
                        }
                        if (!storageReadable) TextButton(onClick = {
                            perform("读取配置") {
                                val loaded = withContext(Dispatchers.IO) { container.accountManager.nativeMailCredentials(accountId) }
                                if (isOwner()) {
                                    credentials = loaded
                                    address = loaded?.address.orEmpty()
                                    username = loaded?.username.orEmpty()
                                    storageReadable = true
                                }
                            }
                        }, enabled = busy.isEmpty()) { Text("重新读取配置", color = colors.accent) }
                        if (credentials != null) TextButton(onClick = {
                            perform("移除配置") {
                                withContext(Dispatchers.IO) { container.accountManager.forgetNativeMailCredentials(accountId) }
                                if (isOwner()) {
                                    credentials = null; password = ""; address = ""; username = ""
                                    messages = emptyList(); total = 0; nextSequence = 0; selected = null; draft = null
                                }
                            }
                        }, enabled = busy.isEmpty()) { Text("移除本机邮箱配置", color = colors.destructive) }
                    }
                }
                else -> {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("收件箱 · $total 封", color = colors.secondaryLabel, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { refresh() }, enabled = busy.isEmpty()) { Text("刷新", color = colors.accent) }
                        TextButton(onClick = { draft = NativeMailDraft("", "", "") }, enabled = busy.isEmpty()) { Text("写信", color = colors.accent) }
                    }
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        if (messages.isEmpty() && busy.isEmpty() && error == null) item {
                            Text("收件箱暂无邮件", color = colors.secondaryLabel, modifier = Modifier.fillMaxWidth().padding(30.dp), textAlign = TextAlign.Center)
                        }
                        items(messages, key = { it.uid }) { message ->
                            Column(Modifier.fillMaxWidth().background(colors.card).clickable(enabled = busy.isEmpty()) {
                                val configured = credentials ?: return@clickable
                                perform("读取中") {
                                    val body = repository.read(configured, message)
                                    if (isOwner()) { selected = body; messages = messages.map { if (it.uid == message.uid) it.copy(seen = true) else it } }
                                }
                            }.padding(horizontal = 16.dp, vertical = 14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!message.seen) Box(Modifier.size(7.dp).background(colors.accent, CircleShape))
                                    Text(message.sender, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (message.seen) FontWeight.Normal else FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f).padding(start = if (message.seen) 0.dp else 8.dp))
                                    if (message.dateMillis > 0) Text(
                                        java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, java.util.Locale.CHINA).format(java.util.Date(message.dateMillis)),
                                        color = colors.tertiaryLabel, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                                Text(message.subject, color = colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                            }
                            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
                        }
                        if (nextSequence > 0) item {
                            TextButton(onClick = { refresh(true) }, enabled = busy.isEmpty(), modifier = Modifier.fillMaxWidth()) { Text("加载更多", color = colors.accent) }
                        }
                    }
                }
            }
        }
    }
    if (showWeb) InAppBrowserSheet(ProfileWebApp.Mail.url, onDismiss = { showWeb = false }, preferNativeMail = false)
}

@Composable
private fun NativeMailField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    password: Boolean = false,
    minLines: Int = 1,
    enabled: Boolean = true,
) {
    val colors = IosTheme.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(label, color = colors.secondaryLabel, fontSize = 13.sp, modifier = Modifier.padding(bottom = 7.dp))
        BasicTextField(
            value, onValueChange, enabled = enabled, minLines = minLines,
            singleLine = minLines == 1,
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text),
            textStyle = TextStyle(color = colors.label, fontSize = 16.sp),
            modifier = Modifier.fillMaxWidth().background(colors.fieldBackground, RoundedCornerShape(10.dp)).padding(12.dp),
        )
    }
}

@Composable
private fun NativeMailReader(body: NativeMailBody, modifier: Modifier) {
    var htmlMode by remember(body.summary.uid) { mutableStateOf(body.html != null) }
    var htmlRendererGone by remember(body.summary.uid) { mutableStateOf(false) }
    Column(modifier) {
        if (body.html != null && !htmlRendererGone) TextButton(onClick = { htmlMode = !htmlMode }) {
            Text(if (htmlMode) "纯文本阅读" else "显示格式正文", color = IosTheme.colors.accent)
        }
        if (!htmlMode || htmlRendererGone || body.html == null) SelectionContainer(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(body.text, color = IosTheme.colors.label, fontSize = 16.sp, modifier = Modifier.padding(16.dp))
        } else {
            val context = LocalContext.current
            val colors = IosTheme.colors
            val fontScale = LocalDensity.current.fontScale
            val view = remember(body.summary.uid, colors.isDark) {
                org.linuxdo.android.net.WebViewSafety.createSafeWebView(context, "MailHtml")?.apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.javaScriptEnabled = false
                    settings.blockNetworkLoads = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    settings.textZoom = (fontScale * 100).roundToInt()
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean {
                            if (request.hasGesture() && request.url.scheme in setOf("https", "http", "mailto")) openExternal(context, request.url.toString())
                            return true
                        }

                        override fun onRenderProcessGone(
                            view: android.webkit.WebView?,
                            detail: android.webkit.RenderProcessGoneDetail?,
                        ): Boolean {
                            (context.applicationContext as? App)?.container?.diagnostics
                                ?.log("邮件正文 WebView渲染进程退出(didCrash=${detail?.didCrash()})，已退回纯文本")
                            htmlRendererGone = true
                            destroyWebViewSafely(view)
                            return true
                        }
                    }
                    val textColor = if (colors.isDark) "#eeeeee" else "#222222"
                    loadDataWithBaseURL("https://mail.invalid/", "<!doctype html><html><head><meta name=viewport content='width=device-width,initial-scale=1'>" +
                        "<style>body{padding:12px;font:16px sans-serif;line-height:1.6;color:$textColor;overflow-wrap:anywhere}table{max-width:100%}a{color:#448aff}</style>" +
                        "</head><body>${body.html}</body></html>", "text/html", "UTF-8", null)
                }
            }
            if (view == null) {
                SelectionContainer(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text(body.text, color = IosTheme.colors.label, fontSize = 16.sp, modifier = Modifier.padding(16.dp))
                }
            } else {
                DisposableEffect(view) { onDispose { destroyWebViewSafely(view) } }
                AndroidView(factory = { view }, modifier = Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

fun openExternal(context: android.content.Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure { Toast.makeText(context, "没有可打开此链接的应用", Toast.LENGTH_SHORT).show() }
}

val TRUSTED_FORUM_HOSTS = setOf(Config.HOST, "www.${Config.HOST}")

fun isTrustedForumHost(rawHost: String?): Boolean {
    val host = rawHost?.lowercase()?.trimEnd('.') ?: return false
    return host == Config.HOST || host.endsWith(".${Config.HOST}")
}

fun isTrustedForumUrl(rawUrl: String?): Boolean {
    val host = rawUrl?.toUri()?.host ?: return false
    return isTrustedForumHost(host)
}

internal fun isolatedH5ContextId(rawUrl: String?, accountId: Long): String? {
    ProfileWebApp.fromUrl(rawUrl)?.let { return it.contextId(accountId) }
    val parsed = rawUrl?.toHttpUrlOrNull() ?: return null
    if (!parsed.isHttps || parsed.port != 443 || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
    val host = parsed.host.lowercase().trimEnd('.')
    if (host !in TRUSTED_FORUM_HOSTS && isTrustedForumHost(host)) {
        val sub = host.removeSuffix(".${Config.HOST}").replace('.', '-')
        if (sub.isNotEmpty() && sub.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) {
            return "$LINKED_H5_CONTEXT_PREFIX$sub-${accountId.coerceAtLeast(0L)}"
        }
    }
    return null
}

internal fun isMainForumSyncUrl(rawUrl: String?): Boolean {
    if (InAppViewport.isBootstrapUrl(rawUrl)) return false
    val parsed = rawUrl?.toHttpUrlOrNull() ?: return false
    return parsed.isHttps && parsed.host.lowercase().trimEnd('.') in TRUSTED_FORUM_HOSTS
}
