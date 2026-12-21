package hook.HyperBackscreen.rearmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiPaletteAccentTest {
    /** 宿主 MiPalette 的默认主色 rgb(64,126,191)。 */
    private val defaultColor = 0xFF407EBF.toInt()

    @Test fun fallbackIsTheDefaultMainColorIgnoringAlpha() {
        assertTrue(MiPaletteAccent.isFallback(0xFF407EBF.toInt(), defaultColor))
        assertTrue(MiPaletteAccent.isFallback(0x00407EBF, defaultColor))
        assertFalse(MiPaletteAccent.isFallback(0xFFC81828.toInt(), defaultColor))
    }

    @Test fun agreedNeedsTwoMatchingSamples() {
        assertNull(MiPaletteAccent.agreed(emptyList()))
        assertNull(MiPaletteAccent.agreed(listOf(1)))
        assertNull(MiPaletteAccent.agreed(listOf(1, 2)))
        assertEquals(1, MiPaletteAccent.agreed(listOf(1, 2, 1)))
        assertEquals(7, MiPaletteAccent.agreed(listOf(7, 7)))
    }

    @Test fun scaledSizeKeepsSmallBitmaps() {
        assertEquals(100 to 100, MiPaletteAccent.scaledSize(100, 100))
        assertEquals(112 to 112, MiPaletteAccent.scaledSize(112, 112))
    }

    @Test fun scaledSizeShrinksToTheHostAreaKeepingAspect() {
        val (w, h) = MiPaletteAccent.scaledSize(1000, 1000)
        assertEquals(112, w)
        assertEquals(112, h)
        val (wide, tall) = MiPaletteAccent.scaledSize(2000, 1000)
        assertTrue(wide.toLong() * tall <= MiPaletteAccent.MAX_AREA)
        assertEquals(2.0, wide.toDouble() / tall, 0.05)
        // 极端长条也不超过面积。
        val (a, b) = MiPaletteAccent.scaledSize(100_000, 3)
        assertTrue(a.toLong() * b <= MiPaletteAccent.MAX_AREA)
        assertTrue(b >= 1)
    }

    @Test fun averageColorIsTheOpaqueMeanOfEachChannel() {
        val pixels = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0x80C4B4A0.toInt(), 0xFFC4B4A0.toInt())
        // (0 + 255 + 196 + 196) / 4 = 161，(0 + 255 + 180 + 180) / 4 = 153，(0 + 255 + 160 + 160) / 4 = 143。
        assertEquals(0xFFA1998F.toInt(), MiPaletteAccent.averageColor(pixels))
        assertEquals(0xFF000000.toInt(), MiPaletteAccent.averageColor(pixels, count = 1))
        assertEquals(0xFF000000.toInt(), MiPaletteAccent.averageColor(IntArray(0)))
    }

    @Test fun opaqueAddsFullAlpha() {
        assertEquals(0xFFFF8983.toInt(), MiPaletteAccent.opaque(0x00FF8983))
    }
}
