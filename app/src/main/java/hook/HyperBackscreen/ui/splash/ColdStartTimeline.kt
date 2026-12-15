package hook.HyperBackscreen.ui.splash

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing

/**
 * 启动动画的时间轴，数值与 AE 工程「Farside Cold Start」的关键帧一致。
 *
 * 时间单位为秒，坐标单位为启动图标矢量的 108 视口单位。AE 关键帧的缓动（速度 0，
 * 出影响 a%、入影响 b%）等价于三次贝塞尔 (a/100, 0, 1 - b/100, 1)。
 */
internal object ColdStartTimeline {

    /** 整段动画时长，最后一帧与启动图标前景一致。 */
    const val DURATION_SECONDS = 2.0f

    /** 动画播完后启动画面整体淡出的时长。 */
    const val EXIT_FADE_MILLIS = 300

    /** 一段从 [start] 到 [end] 的关键帧区间，[from] 和 [to] 是两端的数值。 */
    class Track(
        private val start: Float,
        private val end: Float,
        private val from: Float,
        private val to: Float,
        private val easing: Easing,
    ) {
        fun valueAt(seconds: Float): Float {
            val linear = ((seconds - start) / (end - start)).coerceIn(0f, 1f)
            return from + (to - from) * easing.transform(linear)
        }
    }

    private fun aeEase(outInfluence: Float, inInfluence: Float): Easing =
        CubicBezierEasing(outInfluence / 100f, 0f, 1f - inInfluence / 100f, 1f)

    private val drawEase = aeEase(25f, 85f)
    private val wipeEase = aeEase(50f, 65f)

    /** Logo 整体缩放，围绕 Logo 中心。 */
    val rigScale = Track(0f, 1.6f, 0.9f, 1f, aeEase(30f, 85f))

    /** 三段描边的绘制进度（0 到 1）。 */
    val trimTop = Track(0f, 0.85f, 0f, 1f, drawEase)
    val trimStem = Track(0.1f, 0.9f, 0f, 1f, drawEase)
    val trimBlue = Track(0.22f, 0.95f, 0f, 1f, drawEase)

    /** 填色完成时描边淡出。 */
    val outlineAlpha = Track(1.2f, 1.6f, 1f, 0f, aeEase(40f, 70f))

    /**
     * 三块填色的擦除前沿，取值为 x + y：前沿左上方完全显示，右下方完全隐藏，
     * 中间 [WIPE_FEATHER] 宽的区域渐隐。AE 里对应线性擦除 315°，进度按图层空间换算。
     */
    val wipeTop = Track(0.72f, 1.24f, 66.45f, 116.13f, wipeEase)
    val wipeStem = Track(0.82f, 1.34f, 79.4f, 129.1f, wipeEase)
    val wipeBlue = Track(0.94f, 1.42f, 95.5f, 137.9f, wipeEase)
    const val WIPE_FEATHER = 12.7f
    const val WIPE_FEATHER_BLUE = 8.5f

    /** 高光条相对 Logo 中心的横向位置。 */
    val sheenOffsetX = Track(1.35f, 1.9f, -32f, 32f, aeEase(55f, 70f))
}
