package hook.HyperBackscreen.ui.splash

import android.app.Activity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** 启动图标矢量 108 视口里 Logo 外接矩形的中心，动画以它为画面中心。 */
private val LogoCenter = Offset(55.578f, 54.0715f)

/** 背景与启动图标背景一致的竖向渐变。 */
private val BackgroundTop = Color(0xFF1E2026)
private val BackgroundBottom = Color(0xFF121317)

/** 描边宽度（视口单位），对应 AE 里 3 px。 */
private const val OutlineWidth = 0.3f

/**
 * Logo 的一块：路径、描边颜色、填色渐变和擦除轨道。
 * 路径数据来自 `ic_launcher_monochrome.xml`，路径起点即描边的起笔位置。
 */
private class LogoPart(
    val path: Path,
    val outlineColor: Color,
    val fill: Brush,
    val trim: ColdStartTimeline.Track,
    val wipe: ColdStartTimeline.Track,
    val wipeFeather: Float,
) {
    private val measure = PathMeasure().apply { setPath(path, false) }
    private val length = measure.length
    private val trimmed = Path()

    /** 返回从起点画到 [progress] 处的描边路径。 */
    fun trimmedPath(progress: Float): Path {
        trimmed.rewind()
        measure.getSegment(0f, length * progress, trimmed, true)
        return trimmed
    }
}

private fun topPath() = Path().apply {
    moveTo(41.091f, 33.345f)
    lineTo(71.069f, 33.345f)
    quadraticTo(72.36f, 33.345f, 71.786f, 34.492f)
    lineTo(67.913f, 41.664f)
    quadraticTo(67.483f, 42.525f, 66.479f, 42.525f)
    lineTo(47.976f, 42.525f)
    lineTo(38.796f, 51.705f)
    lineTo(38.796f, 35.64f)
    quadraticTo(38.796f, 33.345f, 41.091f, 33.345f)
    close()
}

private fun stemPath() = Path().apply {
    moveTo(47.976f, 44.39f)
    lineTo(47.976f, 69.204f)
    quadraticTo(47.976f, 70.208f, 47.115f, 70.639f)
    lineTo(39.943f, 74.225f)
    quadraticTo(38.796f, 74.798f, 38.796f, 73.508f)
    lineTo(38.796f, 53.57f)
    close()
}

private fun bluePath() = Path().apply {
    moveTo(51.705f, 50.414f)
    lineTo(66.049f, 50.414f)
    quadraticTo(67.34f, 50.414f, 66.766f, 51.562f)
    lineTo(62.893f, 58.733f)
    quadraticTo(62.463f, 59.594f, 61.459f, 59.594f)
    lineTo(51.705f, 59.594f)
    quadraticTo(50.844f, 59.594f, 50.844f, 58.733f)
    lineTo(50.844f, 51.275f)
    quadraticTo(50.844f, 50.414f, 51.705f, 50.414f)
    close()
}

private fun logoParts(): List<LogoPart> = listOf(
    LogoPart(
        path = topPath(),
        outlineColor = Color(0.93f, 0.94f, 0.96f),
        fill = Brush.linearGradient(
            colors = listOf(Color(0.985f, 0.985f, 0.975f), Color(0.84f, 0.855f, 0.88f)),
            start = Offset(57.578f, 33.0715f),
            end = Offset(42.578f, 50.0715f),
        ),
        trim = ColdStartTimeline.trimTop,
        wipe = ColdStartTimeline.wipeTop,
        wipeFeather = ColdStartTimeline.WIPE_FEATHER,
    ),
    LogoPart(
        path = stemPath(),
        outlineColor = Color(0.8f, 0.82f, 0.87f),
        fill = Brush.linearGradient(
            colors = listOf(Color(0.86f, 0.875f, 0.905f), Color(0.66f, 0.69f, 0.74f)),
            start = Offset(38.778f, 47.0715f),
            end = Offset(48.578f, 72.0715f),
        ),
        trim = ColdStartTimeline.trimStem,
        wipe = ColdStartTimeline.wipeStem,
        wipeFeather = ColdStartTimeline.WIPE_FEATHER,
    ),
    LogoPart(
        path = bluePath(),
        outlineColor = Color(0.36f, 0.6f, 1f),
        fill = Brush.linearGradient(
            colors = listOf(Color(0.29f, 0.55f, 1f), Color(0.17f, 0.36f, 0.9f)),
            start = Offset(51.578f, 50.0715f),
            end = Offset(65.578f, 60.0715f),
        ),
        trim = ColdStartTimeline.trimBlue,
        wipe = ColdStartTimeline.wipeBlue,
        wipeFeather = ColdStartTimeline.WIPE_FEATHER_BLUE,
    ),
)

/**
 * 启动画面：先画出 Logo 三段描边，再从左上往右下填色，最后一道高光扫过，
 * 播完后整体淡出露出下方的主界面。播放期间吞掉触摸，状态栏图标保持浅色。
 * 系统动画时长缩放为 0 时直接结束。
 */
@Composable
internal fun ColdStartSplash(onFinished: () -> Unit) {
    val parts = remember { logoParts() }
    val logoClip = remember {
        Path().apply { parts.forEach { addPath(it.path) } }
    }
    val wipeLayerPaint = remember { Paint() }
    val clock = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }

    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val lightStatus = controller?.isAppearanceLightStatusBars
        val lightNavigation = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (lightStatus != null) controller.isAppearanceLightStatusBars = lightStatus
            if (lightNavigation != null) controller.isAppearanceLightNavigationBars = lightNavigation
        }
    }

    LaunchedEffect(Unit) {
        clock.animateTo(
            ColdStartTimeline.DURATION_SECONDS,
            tween((ColdStartTimeline.DURATION_SECONDS * 1000).toInt(), easing = LinearEasing),
        )
        exitAlpha.animateTo(0f, tween(ColdStartTimeline.EXIT_FADE_MILLIS, easing = LinearEasing))
        onFinished()
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exitAlpha.value }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            }
    ) {
        val t = clock.value
        drawRect(Brush.verticalGradient(listOf(BackgroundTop, BackgroundBottom)))

        // 108 视口铺满短边，Logo 中心放在画面中心
        val unit = size.minDimension / 108f
        translate(size.width / 2f, size.height / 2f) {
            scale(unit * ColdStartTimeline.rigScale.valueAt(t), pivot = Offset.Zero) {
                translate(-LogoCenter.x, -LogoCenter.y) {
                    drawLogo(parts, logoClip, wipeLayerPaint, t)
                }
            }
        }
    }
}

private fun DrawScope.drawLogo(parts: List<LogoPart>, logoClip: Path, wipeLayerPaint: Paint, t: Float) {
    parts.forEach { drawFill(it, wipeLayerPaint, t) }

    val outlineAlpha = ColdStartTimeline.outlineAlpha.valueAt(t)
    if (outlineAlpha > 0f) {
        val stroke = Stroke(width = OutlineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        parts.forEach { part ->
            val progress = part.trim.valueAt(t)
            if (progress > 0f) {
                drawPath(part.trimmedPath(progress), part.outlineColor, alpha = outlineAlpha, style = stroke)
            }
        }
    }

    drawSheen(logoClip, t)
}

/** 按擦除前沿显示填色：前沿左上方不透明，右下方透明，羽化区内线性过渡。 */
private fun DrawScope.drawFill(part: LogoPart, layerPaint: Paint, t: Float) {
    val front = part.wipe.valueAt(t)
    val bounds = part.path.getBounds()
    val nearest = bounds.left + bounds.top
    val farthest = bounds.right + bounds.bottom
    val half = part.wipeFeather / 2f
    if (front + half <= nearest) return
    if (front - half >= farthest) {
        drawPath(part.path, part.fill)
        return
    }
    val layerBounds = Rect(bounds.left - 1f, bounds.top - 1f, bounds.right + 1f, bounds.bottom + 1f)
    drawContext.canvas.saveLayer(layerBounds, layerPaint)
    drawPath(part.path, part.fill)
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(Color.Black, Color.Transparent),
            start = Offset((front - half) / 2f, (front - half) / 2f),
            end = Offset((front + half) / 2f, (front + half) / 2f),
        ),
        topLeft = layerBounds.topLeft,
        size = layerBounds.size,
        blendMode = BlendMode.DstIn,
    )
    drawContext.canvas.restore()
}

/** 填色完成后一道斜向高光扫过，只显示在 Logo 形状内，叠加方式为相加。 */
private fun DrawScope.drawSheen(logoClip: Path, t: Float) {
    val offsetX = ColdStartTimeline.sheenOffsetX.valueAt(t)
    if (offsetX <= -32f || offsetX >= 32f) return
    val centerX = LogoCenter.x + offsetX
    val bandWidth = 15f
    val highlight = Color.White.copy(alpha = 0.35f)
    clipPath(logoClip) {
        rotate(24f, pivot = Offset(centerX, LogoCenter.y)) {
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.35f to highlight,
                    0.65f to highlight,
                    1f to Color.Transparent,
                    startX = centerX - bandWidth / 2f,
                    endX = centerX + bandWidth / 2f,
                ),
                topLeft = Offset(centerX - bandWidth / 2f, LogoCenter.y - 45f),
                size = Size(bandWidth, 90f),
                blendMode = BlendMode.Plus,
            )
        }
    }
}
