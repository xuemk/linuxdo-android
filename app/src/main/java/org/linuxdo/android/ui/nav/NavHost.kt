package org.linuxdo.android.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** iOS 转场曲线:起步快、收尾慢,和 UIKit 的 push/pop 手感接近。 */
private val IosEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
private val PushSpec = tween<Float>(durationMillis = 350, easing = IosEasing)
private val PopSpec = tween<Float>(durationMillis = 320, easing = IosEasing)

/** 上一页在转场中最多左移屏宽的这个比例,iOS 约 30%。 */
private const val BelowShift = 0.3f

/** 左边缘可起手返回的宽度。 */
private val EdgeWidth = 24.dp

/** 当前页左侧的投影宽度。 */
private val ShadowWidth = 8.dp

/** 分栏分隔条的触控宽度；可见线只有 1dp，热区与右栏的边缘返回手势错开。 */
private val DividerTouchWidth = 16.dp

/** 分栏模式下右栏还没打开话题时，左栏居中限宽，避免大屏上内容缩在一角、右侧大片留白。 */
private val CenteredMaxWidth = 760.dp

/** 窗口宽度达到这个值（平板横屏、折叠屏展开）才启用左右分栏；手机竖屏都小于它。 */
const val SPLIT_LAYOUT_MIN_WIDTH_DP = 680
const val DEFAULT_SPLIT_FRACTION = 0.42f
const val MIN_SPLIT_FRACTION = 0.30f
const val MAX_SPLIT_FRACTION = 0.65f

/** 单个栏位的转场状态：position 表示当前停留的栈深度。 */
private class PaneTransition(initial: List<NavEntry>) {
    val position = Animatable(initial.lastIndex.toFloat())
    var rendered by mutableStateOf(initial)
}

/** 两栏在给定总宽度下的水平位置与宽度（像素）。 */
private data class SplitGeometry(val primaryLeft: Int, val primaryWidth: Int, val secondaryLeft: Int, val secondaryWidth: Int)

private fun splitGeometry(fullWidth: Int, showSecondary: Boolean, fraction: Float, centeredMaxPx: Int): SplitGeometry {
    if (!showSecondary) {
        val width = minOf(fullWidth, centeredMaxPx).coerceAtLeast(1)
        return SplitGeometry((fullWidth - width) / 2, width, fullWidth, 1)
    }
    val primary = (fullWidth * fraction).roundToInt().coerceIn(1, (fullWidth - 1).coerceAtLeast(1))
    return SplitGeometry(0, primary, primary, (fullWidth - primary).coerceAtLeast(1))
}

/**
 * iOS 风格导航容器。
 *
 * position 表示当前停留的栈深度:push 从 n 到 n+1,pop 从 n 到 n-1。
 * 出栈后不再重置动画值,避免绘制层读到新进度、组合层仍沿用旧页面角色时闪屏。
 *
 * [split] 为 true 时同一个栈按 [PaneNavigator] 分成左右两栏：第一个话题详情及其上方的页面在右栏。
 * 两栏的页面在同一个 key 循环里组合，折叠屏开合只是改变页面所在的栏位，Compose 移动而不是重建它们，
 * 滚动位置、输入草稿等页面状态都保留。split 为 false 时与原单栏导航的布局和手势完全一致。
 *
 * 注意:全局单例 WebView 不能放进这里 —— 它必须挂在导航之外的最外层,否则出栈会把它卸载,
 * Cloudflare 挑战就再也没法渲染。
 */
@Composable
fun IosNavHost(
    stack: NavStack,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    split: Boolean = false,
    splitFraction: Float = DEFAULT_SPLIT_FRACTION,
    onSplitFractionChange: (Float) -> Unit = {},
    content: @Composable (Route, PaneNavigator) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val holder = rememberSaveableStateHolder()
    val density = LocalDensity.current
    val centeredMaxPx = with(density) { CenteredMaxWidth.roundToPx() }
    var width by remember { mutableFloatStateOf(1f) }

    val primaryNav = remember(stack, split) { PaneNavigator(stack, Pane.Primary, split) }
    val secondaryNav = remember(stack, split) { PaneNavigator(stack, Pane.Secondary, split) }
    // 切换分栏时按新的划分直接落位，不播放转场。
    val primary = remember(stack, split) { PaneTransition(primaryNav.entries) }
    val secondary = remember(stack, split) { PaneTransition(secondaryNav.entries) }
    PaneTransitionEffect(primary, primaryNav.entries, holder)
    PaneTransitionEffect(secondary, secondaryNav.entries, holder)

    var liveFraction by remember { mutableFloatStateOf(splitFraction.coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION)) }
    var draggingDivider by remember { mutableStateOf(false) }
    LaunchedEffect(splitFraction) {
        if (!draggingDivider) liveFraction = splitFraction.coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION)
    }

    // 右栏退出动画播完才收起，否则左栏会在话题滑出前就抢占整屏。
    fun showSecondary(): Boolean = split && secondary.rendered.isNotEmpty()
    fun geometry(): SplitGeometry = splitGeometry(width.roundToInt(), showSecondary(), liveFraction, centeredMaxPx)

    BackHandler(enabled = interactive && primaryNav.canPop) { primaryNav.pop() }
    // 后声明的返回处理优先：右栏打开时先关右栏。
    BackHandler(enabled = interactive && split && secondaryNav.canPop) { secondaryNav.pop() }

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { if (it.width > 0) width = it.width.toFloat() }
            .pointerInput(primaryNav, secondaryNav, interactive) {
                if (!interactive) return@pointerInput
                val edgePx = EdgeWidth.toPx()
                val dividerHalf = DividerTouchWidth.toPx() / 2f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val x = down.position.x
                    val bounds = if (split) geometry() else null
                    val secondaryEdge = (bounds?.secondaryLeft ?: 0) + dividerHalf
                    val primaryEdge = (bounds?.primaryLeft ?: 0).toFloat()
                    val usePrimary = when {
                        bounds != null && showSecondary() && secondaryNav.canPop &&
                            x >= secondaryEdge && x <= secondaryEdge + edgePx -> false
                        primaryNav.canPop && x >= primaryEdge && x <= primaryEdge + edgePx -> true
                        else -> return@awaitEachGesture
                    }
                    val pane = if (usePrimary) primary else secondary
                    val nav = if (usePrimary) primaryNav else secondaryNav
                    val paneWidth = when {
                        bounds == null -> width
                        usePrimary -> bounds.primaryWidth.toFloat()
                        else -> bounds.secondaryWidth.toFloat()
                    }

                    val tracker = VelocityTracker()
                    var travelled = 0f
                    // 先等横向 slop 判定,避免抢走页面内的垂直滚动。
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        travelled += over
                        change.consume()
                    } ?: return@awaitEachGesture
                    tracker.addPointerInputChange(start)

                    horizontalDrag(start.id) { change ->
                        travelled += change.positionChange().x
                        tracker.addPointerInputChange(change)
                        change.consume()
                        val value = (travelled / paneWidth).coerceIn(0f, 1f)
                        scope.launch { pane.position.snapTo(pane.rendered.lastIndex - value) }
                    }

                    val velocity = tracker.calculateVelocity().x
                    val shouldPop = pane.rendered.lastIndex - pane.position.value > 0.5f || velocity > 400f
                    scope.launch {
                        // 出栈交给 stack,由 PaneTransitionEffect 接着把动画播完,
                        // 这样手势返回和代码返回走同一条路径。
                        if (shouldPop) nav.pop() else pane.position.animateTo(pane.rendered.lastIndex.toFloat(), PopSpec)
                    }
                }
            },
    ) {
        // 只渲染每栏栈顶两层。关键是用 key(entry.id) 包住每一层,且两栏共用这一个循环:
        // 没有它,一个页面从"下层槽位"变成"上层槽位"(或在左右栏之间换位)时 Compose 会当成新节点,
        // 卸载重组一次,列表滚动位置就丢了。节点结构也必须恒定(投影/遮罩靠 alpha 开关,
        // 不靠条件插入),否则内容的组合位置照样会偏移。
        val layers = paneLayers(primary, primaryNav, Pane.Primary) +
            if (split) paneLayers(secondary, secondaryNav, Pane.Secondary) else emptyList()
        layers.forEach { layer ->
            val pane = if (layer.pane == Pane.Primary) primary else secondary
            val nav = if (layer.pane == Pane.Primary) primaryNav else secondaryNav
            key(layer.entry.id) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (split) {
                                // 在布局阶段按分栏比例定位，拖动分隔条只触发重新布局，不重组页面。
                                Modifier
                                    .layout { measurable, constraints ->
                                        val bounds = splitGeometry(constraints.maxWidth, showSecondary(), liveFraction, centeredMaxPx)
                                        val left = if (layer.pane == Pane.Primary) bounds.primaryLeft else bounds.secondaryLeft
                                        val paneWidth = if (layer.pane == Pane.Primary) bounds.primaryWidth else bounds.secondaryWidth
                                        val placeable = measurable.measure(Constraints.fixed(paneWidth, constraints.maxHeight))
                                        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(left, 0) }
                                    }
                                    // 转场中的页面不越过本栏边界画到另一栏上。
                                    .clipToBounds()
                            } else Modifier,
                        )
                        .graphicsLayer {
                            val distance = (layer.index - pane.position.value) / layer.span
                            translationX = distance * size.width * if (distance >= 0f) 1f else BelowShift
                        }
                        .pointerInput(layer.acceptsInput) {
                            // 整页参与命中测试，避免简介、留白等无点击控件的区域穿透到上一页。
                            // 下层只用于返回预览；当前层不消费事件，保留子控件和边缘返回手势。
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (!layer.acceptsInput) event.changes.forEach { it.consume() }
                                }
                            }
                        },
                ) {
                    // 当前页左侧的投影,画在页面之外;页面归位时正好在屏幕外。
                    Box(
                        Modifier
                            .offset(x = -ShadowWidth)
                            .width(ShadowWidth)
                            .fillMaxHeight()
                            .graphicsLayer { alpha = if (layer.isTop && layer.lastIndex > 0) 1f else 0f }
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.10f)),
                                ),
                            ),
                    )

                    holder.SaveableStateProvider(layer.entry.id) { content(layer.entry.route, nav) }

                    // 下层页面在转场中被压暗。
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = 0.12f * ((pane.position.value - layer.index) / layer.span).coerceIn(0f, 1f)
                            }
                            .background(Color.Black),
                    )
                }
            }
        }

        if (split && secondary.rendered.isNotEmpty()) {
            SplitDivider(
                positionOf = { fullWidth -> splitGeometry(fullWidth, true, liveFraction, centeredMaxPx).secondaryLeft },
                onDragStart = { draggingDivider = true },
                onDrag = { dx ->
                    liveFraction = ((width * liveFraction + dx) / width).coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION)
                },
                onDragEnd = {
                    draggingDivider = false
                    onSplitFractionChange(liveFraction)
                },
            )
        }
    }
}

private data class PaneLayer(
    val entry: NavEntry,
    val pane: Pane,
    val index: Int,
    val lastIndex: Int,
    val span: Float,
    val isTop: Boolean,
    val acceptsInput: Boolean,
)

private fun paneLayers(state: PaneTransition, nav: PaneNavigator, pane: Pane): List<PaneLayer> {
    val rendered = state.rendered
    val target = nav.entries
    val lastIndex = rendered.lastIndex
    // 一次返回多层时,下层应直接展示目标页。
    val belowIndex = if (target.size < rendered.size) target.lastIndex else lastIndex - 1
    val span = (lastIndex - belowIndex).coerceAtLeast(1).toFloat()
    return rendered.mapIndexedNotNull { index, entry ->
        if (index != lastIndex && index != belowIndex) return@mapIndexedNotNull null
        val isTop = index == lastIndex
        PaneLayer(
            entry = entry,
            pane = pane,
            index = index,
            lastIndex = lastIndex,
            span = span,
            isTop = isTop,
            acceptsInput = isTop && entry.id == target.lastOrNull()?.id,
        )
    }
}

@Composable
private fun PaneTransitionEffect(state: PaneTransition, target: List<NavEntry>, holder: SaveableStateHolder) {
    // 实际参与渲染的栈。push 立刻跟上真实栈;pop 要等退出动画播完才裁剪,
    // 否则被移除的页面会在动画开始前就消失。
    LaunchedEffect(state, target) {
        val rendered = state.rendered
        when {
            target.size > rendered.size -> {
                state.rendered = target
                state.position.animateTo(target.lastIndex.toFloat(), PushSpec)
            }
            target.size < rendered.size -> {
                val dropped = rendered.filter { entry -> target.none { it.id == entry.id } }
                state.position.animateTo(target.lastIndex.toFloat(), PopSpec)
                state.rendered = target
                dropped.forEach { holder.removeState(it.id) }
            }
            else -> {
                state.rendered = target
                if (state.position.value != target.lastIndex.toFloat()) {
                    state.position.animateTo(target.lastIndex.toFloat(), PopSpec)
                }
            }
        }
    }
}

@Composable
private fun SplitDivider(
    positionOf: (fullWidth: Int) -> Int,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val density = LocalDensity.current
    val touchWidth = with(density) { DividerTouchWidth.roundToPx() }
    Box(
        Modifier
            .zIndex(3f)
            .fillMaxHeight()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints.fixed(touchWidth, constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(positionOf(constraints.maxWidth) - touchWidth / 2, 0)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { onDragStart() },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                ) { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(Color(0x1F8E8E93)),
        )
        Box(
            Modifier
                .size(width = 4.dp, height = 36.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0x668E8E93)),
        )
    }
}
