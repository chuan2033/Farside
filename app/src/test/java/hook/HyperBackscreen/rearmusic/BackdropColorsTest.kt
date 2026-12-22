package hook.HyperBackscreen.rearmusic

import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropColorsTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val gray = 0xFF808080.toInt()
    private val red = 0xFFC03028.toInt()
    private val navy = 0xFF203060.toInt()
    private val teal = 0xFF1F8A8A.toInt()
    private val paleBlue = 0xFFB8C8D8.toInt()

    /** 按份数铺满一张 100×100 的封面。 */
    private fun cover(vararg shares: Pair<Int, Int>): IntArray {
        assertEquals(100, shares.sumOf { it.second })
        return shares.flatMap { (color, percent) -> List(percent * 100) { color } }.toIntArray()
    }

    private fun colorsOf(vararg shares: Pair<Int, Int>): BackdropColors {
        val colors = BackdropColors.of(cover(*shares))
        assertNotNull(colors)
        return colors!!
    }

    private fun BackdropColors.all() = listOf(light, middle, deep, accent)

    private fun assertHue(expected: Int, actual: Int, tolerance: Double = 8.0) {
        val difference = BackdropColors.hueDistance(Hct.fromInt(expected).hue, Hct.fromInt(actual).hue)
        assertTrue("hue differs by $difference", difference <= tolerance)
    }

    /** WCAG 对比度：白字在 [background] 上。 */
    private fun whiteContrast(background: Int): Double {
        fun linear(channel: Int): Double {
            val value = channel / 255.0
            return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        val luminance = 0.2126 * linear(background shr 16 and 0xFF) +
            0.7152 * linear(background shr 8 and 0xFF) + 0.0722 * linear(background and 0xFF)
        return 1.05 / (luminance + 0.05)
    }

    @Test fun hueDistanceWrapsAroundTheCircle() {
        assertEquals(20.0, BackdropColors.hueDistance(350.0, 10.0), 1e-9)
        assertEquals(180.0, BackdropColors.hueDistance(0.0, 180.0), 1e-9)
        assertEquals(0.0, BackdropColors.hueDistance(42.0, 42.0), 1e-9)
    }

    @Test fun everyShadeKeepsTheCoverHue() {
        for (color in listOf(red, teal, 0xFF7A3FB0.toInt())) {
            colorsOf(color to 100).all().forEach { assertHue(color, it) }
        }
    }

    @Test fun brightnessIsTheSameForEveryCover() {
        val covers = listOf(red, navy, teal, paleBlue, white, black, gray, 0xFFFFE000.toInt(), 0xFFFF66CC.toInt())
        for (color in covers) {
            val colors = colorsOf(color to 100)
            assertEquals(BackdropColors.TONE_LIGHT, Hct.fromInt(colors.light).tone, 1.0)
            assertEquals(BackdropColors.TONE_MIDDLE, Hct.fromInt(colors.middle).tone, 1.0)
            assertEquals(BackdropColors.TONE_DEEP, Hct.fromInt(colors.deep).tone, 1.0)
            assertTrue(whiteContrast(colors.light) >= 4.5)
            assertTrue(Hct.fromInt(colors.accent).tone >= BackdropColors.TONE_ACCENT - 1.0)
        }
    }

    @Test fun picksTheSubjectOverALargeGrayBackground() {
        assertHue(red, colorsOf(white to 60, gray to 20, red to 20).middle)
    }

    @Test fun picksTheLargerColorOverASmallBrightSpot() {
        assertHue(teal, colorsOf(teal to 96, 0xFFFF0000.toInt() to 4).middle)
    }

    @Test fun blackAndWhiteCoversStayNearlyGray() {
        for (colors in listOf(
            colorsOf(white to 100), colorsOf(black to 100), colorsOf(white to 50, black to 50),
            colorsOf(gray to 98, red to 2),
        )) {
            colors.all().forEach { assertTrue(Hct.fromInt(it).chroma <= 8.0) }
        }
    }

    @Test fun batteryRingSharesTheBackdropColor() {
        for (color in listOf(red, navy, teal, paleBlue)) {
            val colors = colorsOf(color to 100)
            val ring = colors.ring
            assertEquals(colors.middle, ring.base)
            assertEquals(colors.accent, ring.highlight)
            val backdrop = Hct.fromInt(colors.light)
            for (line in listOf(ring.main, ring.second)) {
                assertHue(colors.light, line)
                assertEquals(backdrop.chroma, Hct.fromInt(line).chroma, 6.0)
            }
        }
    }

    @Test fun batteryRingLineIsBrighterThanItsTrackAndTheBackdrop() {
        for (color in listOf(red, navy, teal, paleBlue, white, black, gray)) {
            val colors = colorsOf(color to 100)
            val main = Hct.fromInt(colors.ring.main).tone
            val second = Hct.fromInt(colors.ring.second).tone
            assertTrue(main > second)
            assertTrue(second > Hct.fromInt(colors.light).tone)
            assertTrue(second - Hct.fromInt(colors.ring.base).tone >= 25.0)
        }
    }

    @Test fun murkyYellowGreenBecomesGolden() {
        val hue = Hct.fromInt(colorsOf(0xFF8A8A1A.toInt() to 100).middle).hue
        assertEquals(82.0, hue, 6.0)
    }

    @Test fun ignoresTransparentPixels() {
        assertNull(BackdropColors.of(IntArray(0)))
        assertNull(BackdropColors.of(IntArray(100)))
        val pixels = IntArray(5_000) { 0x00FF0000 } + IntArray(5_000) { teal }
        assertHue(teal, BackdropColors.of(pixels)!!.middle)
    }

    /** 设备上主色 `#681828` 的 primary、tertiary 方案，黑白封面 `#808080` 的 neutral 方案，按档位取到的颜色。 */
    private val miColors = mapOf(
        MiPaletteAccent.SCHEME_PRIMARY to mapOf(1 to 0x270007, 7 to 0x650620, 9 to 0xA3394B, 11 to 0xE36A7B, 13 to 0xFFB2B9),
        MiPaletteAccent.SCHEME_TERTIARY to mapOf(9 to 0x775930, 12 to 0xCBA575),
        MiPaletteAccent.SCHEME_NEUTRAL to mapOf(1 to 0x0B0F0F, 7 to 0x2E3132, 9 to 0x5C5F5F, 12 to 0xA9ACAC, 13 to 0xC4C7C7),
    )

    private fun miColors(color: Int, gray: Boolean) =
        BackdropColors.miPalette(color, gray) { _, scheme, tone -> miColors.getValue(scheme).getValue(tone) }

    @Test fun miPaletteUsesTheStockCardColors() {
        val colors = miColors(0xFF681828.toInt(), gray = false)
        assertEquals(
            listOf(0xFFA3394B.toInt(), 0xFF650620.toInt(), 0xFF270007.toInt(), 0xFFFFB2B9.toInt()),
            colors.all(),
        )
        assertEquals(0xFF775930.toInt(), colors.tint)
        assertEquals(
            RearMusicAccent.Palette(
                base = colors.middle, main = 0xFFE36A7B.toInt(), second = 0xFFCBA575.toInt(), highlight = colors.accent,
            ),
            colors.ring,
        )
    }

    @Test fun miPaletteKeepsBlackAndWhiteCoversGrayWithoutTint() {
        val colors = miColors(gray, gray = true)
        assertNull(colors.tint)
        colors.all().forEach { assertTrue(Hct.fromInt(it).chroma <= 8.0) }
        assertEquals(colors.middle, colors.ring.base)
    }

    @Test fun whiteTextStaysReadableOnMiPalette() {
        for (colors in listOf(miColors(0xFF681828.toInt(), gray = false), miColors(gray, gray = true))) {
            assertTrue(whiteContrast(colors.light) >= 4.5)
            colors.tint?.let { assertTrue(whiteContrast(it) >= 4.5) }
        }
    }

    @Test fun coverMainColorHasNoTint() {
        assertNull(colorsOf(red to 100).tint)
        assertNull(BackdropColors.DEFAULT.tint)
    }

    @Test fun defaultColorsShareOneHue() {
        BackdropColors.DEFAULT.all().forEach { assertHue(BackdropColors.DEFAULT.light, it) }
    }
}
