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
}
