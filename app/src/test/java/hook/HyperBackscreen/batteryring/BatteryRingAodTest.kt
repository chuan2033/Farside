package hook.HyperBackscreen.batteryring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BatteryRingAodTest {
    @Test
    fun shiftStartsAtOriginAndCyclesThroughDistinctOffsets() {
        assertEquals(0 to 0, BatteryRingAod.shift(0))
        val cycle = (0 until BatteryRingAod.stepCount).map(BatteryRingAod::shift)
        assertEquals(cycle.size, cycle.toSet().size)
        assertEquals(BatteryRingAod.shift(0), BatteryRingAod.shift(BatteryRingAod.stepCount))
        assertEquals(BatteryRingAod.shift(BatteryRingAod.stepCount - 1), BatteryRingAod.shift(-1))
    }

    @Test
    fun shiftStaysWithinLimitAndMovesOneNotchPerStep() {
        for (step in 0 until BatteryRingAod.stepCount) {
            val (x, y) = BatteryRingAod.shift(step)
            assertTrue(abs(x) <= BatteryRingAod.SHIFT_PX && abs(y) <= BatteryRingAod.SHIFT_PX)
            // 相邻两步只在一个方向上差一档（从最后一步回到原点除外），不会跨越对角。
            if (step + 1 < BatteryRingAod.stepCount && step > 0) {
                val (nx, ny) = BatteryRingAod.shift(step + 1)
                assertEquals(BatteryRingAod.SHIFT_PX, abs(nx - x) + abs(ny - y))
            }
        }
    }

    @Test
    fun strokeUsesAodWidthUnlessAwakeLineIsThinner() {
        assertEquals(6, BatteryRingAod.strokeWidth(10, 6))
        assertEquals(12, BatteryRingAod.strokeWidth(20, 12))
        // 亮屏线条更细时息屏不会反而变粗。
        assertEquals(5, BatteryRingAod.strokeWidth(5, 6))
    }

    @Test
    fun defaultAodStrokeCoversTheShiftRangeExactly() {
        // 线宽等于平移总范围：平移一轮下来没有始终点亮的像素。
        assertEquals(2 * BatteryRingAod.SHIFT_PX, BatteryRingLayout.DEFAULT_AOD_STROKE)
    }

    @Test
    fun dimmingScalesAlphaAndKeepsHue() {
        assertEquals(0x991DCD3A.toInt(), BatteryRingAod.dimmed(0xFF1DCD3A.toInt()))
        assertEquals(0x4CFFFFFF, BatteryRingAod.dimmed(0x80FFFFFF.toInt()))
        assertEquals(0x00123456, BatteryRingAod.dimmed(0x00123456))
    }

    @Test
    fun transitionFollowsTheCardCurveAndLandsOnTheEnd() {
        for (entering in listOf(true, false)) {
            val total = BatteryRingAod.transitionMs(entering)
            assertEquals(0f, BatteryRingAod.transitionFraction(0, entering), 0f)
            assertEquals(1f, BatteryRingAod.transitionFraction(total, entering), 0f)
            assertEquals(1f, BatteryRingAod.transitionFraction(total + 500, entering), 0f)
            // 临界阻尼：单调上升，不回弹。
            var last = 0f
            for (ms in 0..total step 10) {
                val value = BatteryRingAod.transitionFraction(ms, entering)
                assertTrue(value >= last)
                last = value
            }
        }
    }

    @Test
    fun enteringIsSlowerThanExitingLikeTheHostTemplate() {
        // 响应时间 0.72 s 与 0.5 s，走完分别约 0.96 s 与 0.67 s。
        val enter = BatteryRingAod.transitionMs(true)
        val exit = BatteryRingAod.transitionMs(false)
        assertTrue(enter in 900..1_050)
        assertTrue(exit in 620..730)
        // 响应时间那一刻已经走了大半。
        assertTrue(BatteryRingAod.transitionFraction(720, true) > 0.9f)
        assertTrue(BatteryRingAod.transitionFraction(360, true) in 0.5f..0.9f)
    }

    @Test
    fun strokeMovesFromAwakeToAodWidth() {
        assertEquals(10f, BatteryRingAod.strokeAt(10, 6, 0f), 0f)
        assertEquals(8f, BatteryRingAod.strokeAt(10, 6, 0.5f), 0.001f)
        assertEquals(6f, BatteryRingAod.strokeAt(10, 6, 1f), 0f)
        // 亮屏更细时息屏不变粗，过渡里也不变。
        assertEquals(4f, BatteryRingAod.strokeAt(4, 6, 0.5f), 0f)
    }

    @Test
    fun blendMixesEveryChannelIncludingAlpha() {
        val from = 0xFF1DCD3A.toInt()
        val to = BatteryRingAod.dimmed(0xFFFFFFFF.toInt())
        assertEquals(from, BatteryRingAod.blend(from, to, 0f))
        assertEquals(to, BatteryRingAod.blend(from, to, 1f))
        val middle = BatteryRingAod.blend(0xFF000000.toInt(), 0x80FFFFFF.toInt(), 0.5f)
        assertEquals(0xC0, middle ushr 24)
        assertEquals(0x80, middle ushr 16 and 0xFF)
    }

    @Test
    fun fadeScalesOnlyAlpha() {
        assertEquals(0x801DCD3A.toInt(), BatteryRingAod.fade(0xFF1DCD3A.toInt(), 0.5f))
        assertEquals(0x001DCD3A, BatteryRingAod.fade(0xFF1DCD3A.toInt(), 0f))
        assertEquals(0xFF1DCD3A.toInt(), BatteryRingAod.fade(0xFF1DCD3A.toInt(), 1f))
    }
}
