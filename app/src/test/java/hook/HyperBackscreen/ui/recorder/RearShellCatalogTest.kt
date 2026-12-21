package hook.HyperBackscreen.ui.recorder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RearShellCatalogTest {
    // popsicle 黑色外壳包里的 full_shell.json / half_shell.json 原文。
    private val fullJson = """{"with": 976.0, "height": 596.0, "leftMargin": 122.0, "topMargin": 108.0, "rightMargin": 112.0, "bottomMargin": 1806.0}"""
    private val halfJson = """{"with": 976.0, "height": 596.0, "leftMargin": 125.0, "topMargin": 926.0, "rightMargin": 113.0, "bottomMargin": 1108.0}"""

    @Test
    fun seventeenProMaxHasFourBackColors() {
        assertEquals(listOf("BK", "WH", "PU", "LG"), RearShellCatalog.colors("popsicle"))
        assertEquals(25000238622966048L, RearShellCatalog.resourceId("popsicle", "BK"))
        assertEquals(25000242116493312L, RearShellCatalog.resourceId("popsicle", "WH"))
        assertEquals(25000241377443904L, RearShellCatalog.resourceId("popsicle", "PU"))
        assertEquals(25000240442638464L, RearShellCatalog.resourceId("popsicle", "LG"))
        assertEquals(listOf("BK", "WH", "PU", "LG"), RearShellCatalog.colors("pandora"))
        assertTrue(RearShellCatalog.colors("unknown").isEmpty())
    }

    @Test
    fun colorFallsBackToThisPhoneThenFirst() {
        assertEquals("PU", RearShellCatalog.resolveColor("popsicle", "PU", "BK"))
        assertEquals("WH", RearShellCatalog.resolveColor("popsicle", "", "WH"))
        assertEquals("WH", RearShellCatalog.resolveColor("popsicle", "ZZ", "WH"))
        assertEquals("BK", RearShellCatalog.resolveColor("popsicle", "", null))
        assertNull(RearShellCatalog.resolveColor("unknown", "BK", "BK"))
    }

    @Test
    fun parsesSystemShellGeometry() {
        val full = RearShellGeometry.parse(fullJson)
        assertEquals(1210f, full.shellWidth)
        assertEquals(2510f, full.shellHeight)
        val half = RearShellGeometry.parse(halfJson)
        assertEquals(1214f, half.shellWidth)
        assertEquals(2630f, half.shellHeight)
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsGeometryWithoutContent() {
        RearShellGeometry.parse("""{"with": 0, "height": 596, "leftMargin": 1, "topMargin": 1, "rightMargin": 1, "bottomMargin": 1}""")
    }

    @Test
    fun rearVideoFillsTheContentAreaExactly() {
        val layout = RearShellGeometry.parse(fullJson).layout(976, 596)
        assertEquals(1210, layout.width)
        assertEquals(2510, layout.height)
        assertEquals(ShellRect(122f, 108f, 1098f, 704f), layout.content)
        assertEquals(layout.content, layout.video)
    }

    @Test
    fun shorterVideoSitsAtTheBottomOfTheContentArea() {
        val layout = RearShellGeometry.parse(fullJson).layout(976, 488)
        assertEquals(ShellRect(122f, 216f, 1098f, 704f), layout.video)
    }

    @Test
    fun scaledLayoutKeepsEvenSize() {
        val layout = RearShellGeometry.parse(halfJson).layout(976, 596, 0.75f)
        assertEquals(0, layout.width % 2)
        assertEquals(0, layout.height % 2)
        assertEquals(910, layout.width)
        assertEquals(1972, layout.height)
    }

    @Test
    fun rotatedVideoSamplesTheMatchingCorners() {
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f), RearShellVideoComposer.videoTexCoords(0), 0f)
        assertArrayEquals(floatArrayOf(1f, 0f, 1f, 1f, 0f, 0f, 0f, 1f), RearShellVideoComposer.videoTexCoords(90), 0f)
        assertArrayEquals(floatArrayOf(1f, 1f, 0f, 1f, 1f, 0f, 0f, 0f), RearShellVideoComposer.videoTexCoords(180), 0f)
        assertArrayEquals(floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, 1f, 0f), RearShellVideoComposer.videoTexCoords(270), 0f)
    }

    @Test
    fun styleFromPreference() {
        assertEquals(RearShellStyle.HALF, RearShellStyle.fromPref("half"))
        assertEquals(RearShellStyle.FULL, RearShellStyle.fromPref("full"))
        assertEquals(RearShellStyle.FULL, RearShellStyle.fromPref(null))
    }
}
