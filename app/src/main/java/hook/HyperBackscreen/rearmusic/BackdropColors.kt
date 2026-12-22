package hook.HyperBackscreen.rearmusic

import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlin.math.abs
import kotlin.math.min

/**
 * Farside 音乐卡片的配色，两种取色方式（[RearMusicCardColor]）各有一种算法：
 * - 封面主色（[of]）：从封面选一个主色，背景的亮、中、暗三档、强调色和电量环都用它的色相和色度，只有明暗不同；
 * - 小米取色（[miPalette]）：和背屏自带音乐卡片同一套配色，比前者的底色更深，另有一团邻近色的亮光。
 *
 * 纯计算，不依赖 Android，单元测试直接覆盖。明暗用 HCT 色彩空间的 tone 定（和人眼感受到的明暗一致），
 * 每张封面的背景明暗都一样，白字对比度也一样。
 */
internal class BackdropColors private constructor(
    /** 背景从亮到暗的三档。 */
    val light: Int,
    val middle: Int,
    val deep: Int,
    /** 进度条的亮色。 */
    val accent: Int,
    /**
     * 背屏电量环的配色：底轨就是背景的中间档；线条和背景一样左上亮、右下暗，整体比背景亮一些，
     * 细线在底轨和壁纸上都看得清。
     */
    val ring: RearMusicAccent.Palette,
    /** 背景里那一团邻近色亮光；整张背景同一色相时为 null。 */
    val tint: Int? = null,
) {
    companion object {
        const val TONE_LIGHT = 42.0
        const val TONE_MIDDLE = 26.0
        const val TONE_DEEP = 10.0
        const val TONE_ACCENT = 80.0
        /** 黑白封面的强调色接近白色。 */
        const val TONE_ACCENT_GRAY = 94.0
        /** 电量环线条左上、右下两端；黑白封面没有色彩可以区分线条和底轨，再亮一些。 */
        const val TONE_RING_LIGHT = 68.0
        const val TONE_RING_DARK = 54.0
        const val TONE_RING_LIGHT_GRAY = 84.0
        const val TONE_RING_DARK_GRAY = 70.0

        private const val MAX_COLORS = 128
        /** 背景色彩比封面略浓，深色也看得出色相；封顶后不刺眼。 */
        private const val CHROMA_BOOST = 1.3
        private const val MAX_CHROMA = 48.0
        /** 黑白封面只留一点冷暖倾向。 */
        private const val MAX_GRAY_CHROMA = 6.0

        /** 色度低于它的像素当作灰色，和 [Score] 的门槛一致。 */
        private const val COLORED_CHROMA = 5.0
        /** 主色附近的颜色至少占封面这么多，更少的是零星亮点，按黑白封面处理。 */
        private const val MIN_SHARE = 0.03
        private const val SAME_HUE_DEGREES = 30.0

        /** 这一段黄绿色压暗后发浊，换成旁边的金黄色。 */
        private val MURKY_HUES = 86.0..112.0
        private const val GOLDEN_HUE = 82.0

        /** 小米取色的档位（宿主 `getPaletteColor` 的档位，括号里是 HCT tone）：暗 1（4）、中 7（20）、亮 9（40）、强调色 13（80）。 */
        const val MI_DEEP = 1
        const val MI_MIDDLE = 7
        const val MI_LIGHT = 9
        const val MI_ACCENT = 13

        /**
         * 小米取色的配色。[color] 是宿主取到的主色，[tone] 是宿主的 `getPaletteColor(颜色, 方案下标, 档位)`；
         * [gray] 是黑白封面：[color] 传封面平均色，全部用 neutral 方案，没有邻近色。
         */
        fun miPalette(color: Int, gray: Boolean, tone: (color: Int, scheme: Int, tone: Int) -> Int): BackdropColors {
            fun of(scheme: Int, level: Int) = MiPaletteAccent.opaque(tone(color, scheme, level))
            val scheme = if (gray) MiPaletteAccent.SCHEME_NEUTRAL else MiPaletteAccent.SCHEME_PRIMARY
            return BackdropColors(
                light = of(scheme, MI_LIGHT),
                middle = of(scheme, MI_MIDDLE),
                deep = of(scheme, MI_DEEP),
                accent = of(scheme, MI_ACCENT),
                ring = MiPaletteAccent.palette(color, gray, tone),
                tint = if (gray) null else of(MiPaletteAccent.SCHEME_TERTIARY, MI_LIGHT),
            )
        }

        /** 没有封面、或者封面取不出颜色时的蓝灰色。 */
        val DEFAULT: BackdropColors by lazy { tinted(Hct.fromInt(0xFF2B3A55.toInt())) }

        /** [pixels] 是缩小后的封面像素（ARGB）；没有不透明的像素时返回 null。 */
        fun of(pixels: IntArray): BackdropColors? {
            val opaque = pixels.filter { it ushr 24 >= 0x80 }.map { it or (0xFF shl 24) }.toIntArray()
            if (opaque.isEmpty()) return null
            val seed = seedOf(opaque) ?: return gray(Hct.fromInt(MiPaletteAccent.averageColor(opaque)))
            return tinted(seed)
        }

        /** 封面主色：按面积与鲜艳程度打分最高的颜色；黑白封面、只有零星颜色的封面返回 null。 */
        private fun seedOf(pixels: IntArray): Hct? {
            val counts = QuantizerCelebi.quantize(pixels, MAX_COLORS)
            val seed = Score.score(counts, desired = 1, fallbackColorArgb = null).firstOrNull()?.let(Hct::fromInt)
                ?: return null
            val near = counts.entries.sumOf { (color, count) ->
                val hct = Hct.fromInt(color)
                val same = hct.chroma >= COLORED_CHROMA &&
                    hueDistance(hct.hue, seed.hue) <= SAME_HUE_DEGREES
                if (same) count else 0
            }
            return seed.takeIf { near >= pixels.size * MIN_SHARE }
        }

        /** 两个色相在色环上的距离，0–180 度。 */
        fun hueDistance(a: Double, b: Double): Double = 180.0 - abs(abs(a - b) - 180.0)

        private fun tinted(seed: Hct): BackdropColors {
            val hue = if (seed.hue in MURKY_HUES) GOLDEN_HUE else seed.hue
            val chroma = min(seed.chroma * CHROMA_BOOST, MAX_CHROMA)
            return tones(hue, chroma, TONE_ACCENT, TONE_RING_LIGHT, TONE_RING_DARK)
        }

        private fun gray(average: Hct): BackdropColors {
            val chroma = min(average.chroma, MAX_GRAY_CHROMA)
            return tones(average.hue, chroma, TONE_ACCENT_GRAY, TONE_RING_LIGHT_GRAY, TONE_RING_DARK_GRAY)
        }

        private fun tones(
            hue: Double, chroma: Double, accentTone: Double, ringLight: Double, ringDark: Double,
        ): BackdropColors {
            val light = Hct.from(hue, chroma, TONE_LIGHT)
            val middle = Hct.from(hue, chroma, TONE_MIDDLE).toInt()
            // 有的色相（青、绿）在背景的明暗下显示不出要的色度，比背景亮的颜色按背景实际达到的色度取，不会比背景艳。
            fun bright(tone: Double) = Hct.from(hue, min(chroma, light.chroma), tone).toInt()
            val accent = bright(accentTone)
            return BackdropColors(
                light = light.toInt(),
                middle = middle,
                deep = Hct.from(hue, chroma, TONE_DEEP).toInt(),
                accent = accent,
                ring = RearMusicAccent.Palette(
                    base = middle, main = bright(ringLight), second = bright(ringDark), highlight = accent,
                ),
            )
        }
    }
}
