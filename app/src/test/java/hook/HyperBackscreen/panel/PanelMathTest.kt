package hook.HyperBackscreen.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelMathTest {

    @Test
    fun onlyMostlyVerticalUpwardMovementCountsAsSwipe() {
        assertTrue(DismissMath.isUpwardSwipe(dx = 5f, dy = -40f, touchSlop = 20))
        assertFalse("没有超过触摸阈值", DismissMath.isUpwardSwipe(dx = 0f, dy = -20f, touchSlop = 20))
        assertFalse("方向向下", DismissMath.isUpwardSwipe(dx = 0f, dy = 40f, touchSlop = 20))
        assertFalse("以水平方向为主", DismissMath.isUpwardSwipe(dx = 40f, dy = -40f, touchSlop = 20))
    }

    @Test
    fun releaseClosesByDistanceOrFling() {
        // 高 600px、密度 2：距离阈值为 max(64, 72) = 72px；上甩需要 1800px/s 且至少 32px。
        fun closes(distance: Float, velocity: Float) = DismissMath.shouldClose(distance, velocity, 600f, 2f)

        assertTrue(closes(distance = 72f, velocity = 0f))
        assertFalse(closes(distance = 71f, velocity = 1799f))
        assertTrue(closes(distance = 32f, velocity = 1800f))
        assertFalse(closes(distance = 31f, velocity = 5000f))
    }

    @Test
    fun shortPanelStillNeedsTheMinimumDistance() {
        assertFalse(DismissMath.shouldClose(distance = 63f, upwardVelocity = 0f, height = 100f, density = 2f))
        assertTrue(DismissMath.shouldClose(distance = 64f, upwardVelocity = 0f, height = 100f, density = 2f))
    }

    @Test
    fun dragScaleAndRemainingDistanceAreInverse() {
        assertEquals(1f, DismissMath.scaleAt(0f, 600f), 0f)
        assertEquals(DismissMath.MIN_SCALE, DismissMath.scaleAt(1000f, 600f), 0.0001f)

        val full = DismissMath.remainingDistance(1f, 600f)
        assertEquals(full - 50f, DismissMath.remainingDistance(DismissMath.scaleAt(50f, 600f), 600f), 0.01f)
        assertEquals(0f, DismissMath.remainingDistance(DismissMath.MIN_SCALE, 600f), 0.01f)
    }

    @Test
    fun flingDurationFollowsVelocityWithinLimits() {
        assertNull(DismissMath.flingDuration(remaining = 100f, releaseVelocity = 0f))
        assertNull(DismissMath.flingDuration(remaining = 0f, releaseVelocity = 1000f))
        assertEquals(200L, DismissMath.flingDuration(remaining = 100f, releaseVelocity = 1000f))
        assertEquals(120L, DismissMath.flingDuration(remaining = 10f, releaseVelocity = 5000f))
        assertEquals(DismissMath.ANIMATION_MS, DismissMath.flingDuration(remaining = 500f, releaseVelocity = 100f))
    }

    @Test
    fun contentStartsAfterTheCameraCutout() {
        assertEquals("系统报告的安全区加缝隙", 298, PanelLayoutMath.safeLeft(296, 976, 596, 360))
        assertEquals("背屏尺寸上取不到安全区", 298, PanelLayoutMath.safeLeft(0, 976, 596, 360))
        assertEquals("背屏尺寸上安全区偏小", 298, PanelLayoutMath.safeLeft(100, 976, 596, 360))
        assertEquals("其它尺寸按系统报告", 102, PanelLayoutMath.safeLeft(100, 1200, 2600, 360))
        assertEquals("其它尺寸没有挖孔", 0, PanelLayoutMath.safeLeft(0, 1200, 2600, 360))
        assertEquals("内容区不能小于最小宽度", 76, PanelLayoutMath.safeLeft(296, 976, 596, 900))
    }

    @Test
    fun appColumnsNeverDropBelowThree() {
        assertEquals(3, PanelLayoutMath.appColumns(100f, 128f))
        assertEquals(5, PanelLayoutMath.appColumns(650f, 128f))
    }

    @Test
    fun eachAppAppearsInOneSectionOnly() {
        val sections = PanelAppSections.arrange(
            apps = listOf("a/.Main", "b/.Main", "c/.Main", "d/.Main", "e/.Main"),
            favorites = listOf("b/.Main", "gone/.Main"),
            mainRecents = listOf(7 to "b", 8 to "c", 9 to "gone"),
            recents = listOf("c/.Main", "d/.Main", "b/.Main"),
        )

        assertEquals(listOf("b/.Main"), sections.favorites)
        assertEquals(listOf(8 to "c/.Main"), sections.mainRecents)
        assertEquals(listOf("d/.Main"), sections.recents)
        assertEquals(listOf("a/.Main", "e/.Main"), sections.remaining)
    }

    @Test
    fun recentPackageWithSeveralEntriesUsesTheFirstOne() {
        val sections = PanelAppSections.arrange(
            apps = listOf("a/.First", "a/.Second"),
            favorites = emptyList(),
            mainRecents = listOf(3 to "a"),
            recents = emptyList(),
        )

        assertEquals(listOf(3 to "a/.First"), sections.mainRecents)
        assertEquals(listOf("a/.Second"), sections.remaining)
    }

    @Test
    fun cycleTileWrapsAndRecoversFromUnknownValue() {
        val tile = CycleTileSpec("t", listOf("0" to "关", "5" to "5 分钟", "15" to "15 分钟"), { "0" }, { _, _ -> true })

        assertEquals("5", tile.next("0"))
        assertEquals("0", tile.next("15"))
        assertEquals("0", tile.next("unknown"))
        assertEquals("5 分钟", tile.labelOf("5"))
        assertEquals("unknown", tile.labelOf("unknown"))
    }

    @Test
    fun onlyValidNonPresetIntervalsCountAsCustom() {
        assertEquals(42, PanelTileSpecs.customInterval("42"))
        assertNull(PanelTileSpecs.customInterval("5"))
        assertNull(PanelTileSpecs.customInterval("0"))
        assertNull(PanelTileSpecs.customInterval("-3"))
        assertNull(PanelTileSpecs.customInterval(""))
    }
}
