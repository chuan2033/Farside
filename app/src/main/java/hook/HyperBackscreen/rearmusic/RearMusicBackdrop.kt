package hook.HyperBackscreen.rearmusic

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import androidx.palette.graphics.Palette

/**
 * 卡片背景：封面颜色从左上的中等亮度过渡到右下的深色，明暗缓慢流动（[BackdropColors]）。封面主色全程同一色相，
 * 小米取色在右侧另有一团邻近色的亮光。没有封面、或者封面取不出颜色时用默认配色。
 *
 * 只在背屏中心主线程使用；[prepare] 里的取色由调用方放到后台线程。
 */
internal class RearMusicBackdrop {
    /**
     * 后台线程从封面取好的颜色：[colors] 是「封面主色」的背景配色；[vivid] 是封面里最鲜艳的颜色
     * （高亮度、饱和度适中），显示自带音乐卡片时给背屏电量环用。
     */
    class Assets(val colors: BackdropColors, val vivid: Int)

    private val shader = RuntimeShader(FLOW_SHADER)
    private val shaderPaint = Paint(Paint.DITHER_FLAG).apply { this.shader = this@RearMusicBackdrop.shader }

    private var current: BackdropColors = BackdropColors.DEFAULT
    /** 切歌时旧配色淡出：0 = 只有旧的，1 = 只有新的。 */
    private var previous: BackdropColors? = null
    private var crossfade = 1f

    val isTransitioning: Boolean get() = previous != null

    /** 进度条用的强调色：和背景同色相的亮色。 */
    val accentColor: Int get() = current.accent

    /** 和现在的背景配套的电量环颜色，默认配色也有。 */
    val ringPalette: RearMusicAccent.Palette get() = current.ring

    /** [colors] 为 null 时用默认配色。 */
    fun setColors(colors: BackdropColors?, animate: Boolean) {
        val next = colors ?: BackdropColors.DEFAULT
        if (next === current) return
        previous = if (animate) current else null
        crossfade = if (animate) 0f else 1f
        current = next
    }

    /** 推进切歌淡入淡出。 */
    fun step(seconds: Float) {
        if (previous == null) return
        crossfade = (crossfade + seconds / CROSSFADE_SECONDS).coerceAtMost(1f)
        if (crossfade >= 1f) previous = null
    }

    /** [opacity] 是整层背景的不透明度（进息屏时淡出到下面的黑底）。 */
    fun draw(canvas: Canvas, width: Float, height: Float, timeSeconds: Float, opacity: Float = 1f) {
        if (opacity <= 0f) return
        val full = (opacity * 255).toInt()
        val old = previous
        if (old != null) {
            drawLayer(canvas, old, width, height, timeSeconds, full)
            drawLayer(canvas, current, width, height, timeSeconds, (crossfade * full).toInt())
        } else {
            drawLayer(canvas, current, width, height, timeSeconds, full)
        }
    }

    private fun drawLayer(canvas: Canvas, colors: BackdropColors, width: Float, height: Float, time: Float, alpha: Int) {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("time", time)
        setColor("light", colors.light)
        setColor("middle", colors.middle)
        setColor("deep", colors.deep)
        setColor("tint", colors.tint ?: colors.light)
        shader.setFloatUniform("tintAmount", if (colors.tint != null) TINT_AMOUNT else 0f)
        shaderPaint.alpha = alpha
        canvas.drawRect(0f, 0f, width, height, shaderPaint)
    }

    private fun setColor(name: String, color: Int) {
        shader.setFloatUniform(name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
    }

    companion object {
        private const val CROSSFADE_SECONDS = 0.8f
        /** 取色前把封面缩到这个边长。 */
        private const val SAMPLE_EDGE = 96

        /** 邻近色亮光中心的浓度。 */
        private const val TINT_AMOUNT = 0.6f

        /** 后台线程调用：从封面取色。封面为空返回 null（用默认配色）。 */
        fun prepare(artwork: Bitmap?): Assets? {
            if (artwork == null || artwork.isRecycled || artwork.width <= 0 || artwork.height <= 0) return null
            val source = if (artwork.config == Bitmap.Config.HARDWARE) artwork.copy(Bitmap.Config.ARGB_8888, false) else artwork
            source ?: return null
            val sample = Bitmap.createScaledBitmap(source, SAMPLE_EDGE, SAMPLE_EDGE, true)
            val pixels = IntArray(sample.width * sample.height)
            sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
            val palette = Palette.from(sample).maximumColorCount(16).generate()
            if (sample !== source) sample.recycle()
            if (source !== artwork) source.recycle()
            val colors = BackdropColors.of(pixels) ?: return null
            val vividSource = palette.vibrantSwatch?.rgb ?: palette.lightVibrantSwatch?.rgb
                ?: palette.getDominantColor(0xFF2B3A55.toInt())
            return Assets(colors, vivid(vividSource))
        }

        /**
         * 电量环用的颜色：亮度拉满、饱和度收进适中区间，细线条在壁纸上也醒目。封面本身接近黑白时不硬造色相，
         * 给接近白色的浅灰。
         */
        private fun vivid(color: Int): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            if (hsv[1] < GRAY_SATURATION) return Color.HSVToColor(floatArrayOf(hsv[0], 0f, 0.94f))
            hsv[1] = hsv[1].coerceIn(0.4f, 0.8f)
            hsv[2] = hsv[2].coerceAtLeast(0.95f)
            return Color.HSVToColor(hsv)
        }

        /** 饱和度低于它按黑白封面处理。 */
        private const val GRAY_SATURATION = 0.12f

        /**
         * 先算每个像素的明暗（0 最深，1 最亮），再在三档颜色之间取色。明暗由左上到右下的渐变、
         * 一团缓慢漂移的亮光和一团缓慢漂移的暗影叠成。tintAmount 大于 0 时，右侧再叠一团缓慢漂移的邻近色亮光。
         * time 以秒计，周期约一分钟，不会有明显的循环感。
         */
        private const val FLOW_SHADER = """
uniform float2 size;
uniform float time;
uniform float3 light;
uniform float3 middle;
uniform float3 deep;
uniform float3 tint;
uniform float tintAmount;

float spot(float2 uv, float2 center, float aspect, float falloff) {
    float2 d = (uv - center) * float2(aspect, 1.0);
    return exp(-dot(d, d) * falloff);
}

half4 main(float2 coord) {
    float aspect = size.x / size.y;
    float2 uv = coord / size;
    float t = time * 0.11;
    float2 glow = float2(0.34 + 0.20 * sin(t * 1.30), 0.20 + 0.16 * cos(t * 1.10));
    float2 shade = float2(0.80 + 0.14 * cos(t * 0.90), 0.84 + 0.12 * sin(t * 1.50));
    float level = (1.0 - (uv.x + uv.y) * 0.5) * 0.72;
    level += 0.34 * spot(uv, glow, aspect, 2.4);
    level -= 0.22 * spot(uv, shade, aspect, 2.0);
    level += 0.05 * sin(uv.x * 2.6 + uv.y * 1.9 + t * 2.10);
    level = smoothstep(0.0, 1.0, level);
    float3 color = level < 0.5 ? mix(deep, middle, level * 2.0) : mix(middle, light, level * 2.0 - 1.0);
    float2 neighbor = float2(0.84 + 0.10 * sin(t * 1.20), 0.34 + 0.16 * cos(t * 0.80));
    color = mix(color, tint, tintAmount * spot(uv, neighbor, aspect, 3.2));
    return half4(half3(color), 1.0);
}
"""
    }
}
