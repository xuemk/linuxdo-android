package org.linuxdo.android.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeDefaults
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/**
 * 实时磨玻璃的全局开关与降级判断。
 *
 * 只有系统支持稳定的硬件模糊（与 Haze 默认一致：Android 12L / API 32 起；API 31 存在 RenderNode 失效问题）、
 * 用户开启「毛玻璃效果」、且当前窗口没有 SurfaceView / WebView / GeckoView 这类无法采样的独立 Surface 时才启用；
 * 其余情况一律退回高不透明度实色，不做任何软件模糊。
 */
object AppGlass {
    var userEnabled by mutableStateOf(true)
    private var hardwareSurfaces by mutableIntStateOf(0)

    val supported: Boolean get() = HazeDefaults.blurEnabled()

    /** 读取该值的组合会随开关、系统能力与硬件 Surface 的出现/消失自动重组。 */
    val active: Boolean get() = userEnabled && supported && hardwareSurfaces == 0

    internal fun acquireHardwareSurface() { hardwareSurfaces++ }

    internal fun releaseHardwareSurface() { hardwareSurfaces = (hardwareSurfaces - 1).coerceAtLeast(0) }
}

/**
 * 内嵌视频（SurfaceView）、网页预览（WebView / GeckoView）在组合期间调用：
 * 它们的画面不进 Compose 图层，模糊采样会出现黑块或撕裂，存在期间全局退回实色。
 */
@Composable
fun RegisterGlassHardwareSurface() {
    DisposableEffect(Unit) {
        AppGlass.acquireHardwareSurface()
        onDispose { AppGlass.releaseHardwareSurface() }
    }
}

/** 当前子树里悬浮元素可以采样的背景状态；由各自的页面容器提供，不跨页面复用。 */
val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

/** 列表右下角悬浮球与暂存胶囊的静止态透明度（默认 18%，支持用户在设置中调节）。 */
val LocalFloatingBallIdleAlpha = compositionLocalOf { 0.18f }

/** 顶层互斥安全/熔断提示条占据的底部安全坐标（相对系统状态栏下方，未显示时为 0.dp），供列表页新话题胶囊动态下移避让。 */
val LocalTopOverlayBottomDp = compositionLocalOf { 0.dp }

/** 把这个元素的内容登记为模糊背景源。磨玻璃未启用时不做任何事，避免多余的图层录制。 */
@Composable
fun Modifier.appGlassSource(state: HazeState?): Modifier =
    if (state != null && AppGlass.active) hazeSource(state) else this

/**
 * 当前皮肤下磨玻璃的染色：卡片色里掺入三成多页面底色，玻璃色相跟随皮肤（比奇堡偏暖、空山偏绿、赛博偏冷）。
 * 保持约 46%~52% 的透光度以清晰透出背后滚动的色彩与光影，同时亮色遮罩略厚以保证文字和未读角标可读性。
 */
@Composable
fun glassTintColor(): Color {
    val colors = IosTheme.colors
    val base = lerp(colors.card, colors.groupedBackground, 0.35f)
    return base.copy(alpha = if (colors.isDark) 0.48f else 0.54f)
}

/**
 * 0.5dp 高光描边：上沿是玻璃反光，下沿过渡到浅分隔色，
 * 亮色页面上浅色胶囊也有清晰轮廓；暗色适度提亮反光边界以增强立体层级。
 */
@Composable
fun glassHighlightBrush(): Brush {
    val colors = IosTheme.colors
    return if (colors.isDark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), colors.separator.copy(alpha = 0.42f)))
    }
}

/** 不能模糊时使用的高不透明度实色。 */
@Composable
fun glassFallbackColor(): Color = IosTheme.colors.card.copy(alpha = if (IosTheme.colors.isDark) 0.94f else 0.95f)

/**
 * 磨玻璃背景。启用时对 [state] 登记的背景做实时模糊并叠加皮肤染色；否则画 [fallbackColor]。
 *
 * [restColor] 与 [progress] 用于导航栏：progress 为 0 时完全是不透明的 restColor（与大标题区融为一体），
 * 随滚动折叠过渡到磨玻璃，过程中不会透出清晰的文字。
 */
@OptIn(ExperimentalHazeApi::class)
@Composable
fun Modifier.appGlassEffect(
    state: HazeState?,
    shape: Shape = RectangleShape,
    fallbackColor: Color = glassFallbackColor(),
    highlightBorder: Boolean = true,
    restColor: Color? = null,
    progress: Float = 1f,
): Modifier {
    val enabled = state != null && AppGlass.active
    val clipped = if (shape == RectangleShape) this else this.clip(shape)
    val surface = if (enabled) {
        val glassTint = glassTintColor()
        val tint = if (restColor != null) lerp(restColor.copy(alpha = 1f), glassTint, progress.coerceIn(0f, 1f)) else glassTint
        clipped.hazeEffect(
            state = state!!,
            style = HazeStyle(
                backgroundColor = IosTheme.colors.groupedBackground,
                tint = HazeTint(tint),
                blurRadius = 16.dp,
                noiseFactor = 0.05f,
            ),
        ) {
            blurEnabled = true
            // Haze 默认只画 zIndex 低于「最近祖先 hazeSource」的区域；页面顶栏嵌在主内容源之下，
            // 默认规则会把它自己的列表过滤掉。每个效果只采样自己 state 的背景源，且这些源从不是它的祖先，
            // 所以直接全部绘制。
            canDrawArea = { true }
        }
    } else {
        clipped.background(fallbackColor)
    }
    if (!highlightBorder) return surface
    // 实色降级时沿用原来的浅分隔色描边，保持与改动前一致的轮廓。
    return if (enabled) {
        surface.border(0.5.dp, glassHighlightBrush(), shape)
    } else {
        surface.border(0.5.dp, IosTheme.colors.separator.copy(alpha = 0.5f), shape)
    }
}

/**
 * 悬浮球与悬浮胶囊专用的增强磨玻璃效果：更高模糊半径、通透染色叠加玻璃曲面高光反光与 1dp 双阶描边。
 */
@OptIn(ExperimentalHazeApi::class)
@Composable
fun Modifier.appFloatingGlassEffect(
    state: HazeState?,
    shape: Shape,
    fallbackColor: Color = glassFallbackColor(),
): Modifier {
    val colors = IosTheme.colors
    val enabled = state != null && AppGlass.active
    val clipped = if (shape == RectangleShape) this else this.clip(shape)
    val surface = if (enabled) {
        val base = lerp(colors.card, colors.groupedBackground, 0.30f)
        val tint = base.copy(alpha = if (colors.isDark) 0.40f else 0.46f)
        val sheenBrush = if (colors.isDark) {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.16f),
                    Color.White.copy(alpha = 0.03f),
                    Color.Black.copy(alpha = 0.10f),
                ),
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.42f),
                    Color.White.copy(alpha = 0.08f),
                    colors.separator.copy(alpha = 0.08f),
                ),
            )
        }
        clipped
            .hazeEffect(
                state = state!!,
                style = HazeStyle(
                    backgroundColor = colors.groupedBackground,
                    tint = HazeTint(tint),
                    blurRadius = 22.dp,
                    noiseFactor = 0.06f,
                ),
            ) {
                blurEnabled = true
                canDrawArea = { true }
            }
            .background(sheenBrush, shape)
    } else {
        clipped.background(fallbackColor)
    }
    return if (enabled) {
        val rimBrush = if (colors.isDark) {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.10f)))
        } else {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.96f), colors.separator.copy(alpha = 0.48f)))
        }
        surface.border(1.dp, rimBrush, shape)
    } else {
        surface.border(0.8.dp, colors.separator.copy(alpha = 0.5f), shape)
    }
}
