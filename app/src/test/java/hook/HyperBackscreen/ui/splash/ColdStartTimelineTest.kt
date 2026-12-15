package hook.HyperBackscreen.ui.splash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColdStartTimelineTest {

    // 各块填色路径上 x + y 的最小值与最大值（视口单位），由 ic_launcher_monochrome.xml 的路径算出，
    // 圆角处取二次曲线中点
    private val topNearest = 73.29f
    private val topFarthest = 109.65f
    private val stemNearest = 92.37f
    private val stemFarthest = 117.82f
    private val blueNearest = 101.69f
    private val blueFarthest = 121.70f

    private val end = ColdStartTimeline.DURATION_SECONDS

    @Test
    fun fillsStayHiddenWhileOutlinesDraw() {
        val t = 0.9f
        val half = ColdStartTimeline.WIPE_FEATHER / 2f
        val halfBlue = ColdStartTimeline.WIPE_FEATHER_BLUE / 2f
        assertTrue(ColdStartTimeline.wipeTop.valueAt(0f) + half <= topNearest)
        assertTrue(ColdStartTimeline.wipeStem.valueAt(t) + half <= stemNearest)
        assertTrue(ColdStartTimeline.wipeBlue.valueAt(t) + halfBlue <= blueNearest)
    }

    @Test
    fun fillsAreCompleteOnLastFrame() {
        val half = ColdStartTimeline.WIPE_FEATHER / 2f
        val halfBlue = ColdStartTimeline.WIPE_FEATHER_BLUE / 2f
        assertTrue(ColdStartTimeline.wipeTop.valueAt(end) - half >= topFarthest)
        assertTrue(ColdStartTimeline.wipeStem.valueAt(end) - half >= stemFarthest)
        assertTrue(ColdStartTimeline.wipeBlue.valueAt(end) - halfBlue >= blueFarthest)
    }

    @Test
    fun outlinesFinishBeforeFading() {
        val fadeStart = 1.2f
        assertEquals(1f, ColdStartTimeline.trimTop.valueAt(fadeStart), 0f)
        assertEquals(1f, ColdStartTimeline.trimStem.valueAt(fadeStart), 0f)
        assertEquals(1f, ColdStartTimeline.trimBlue.valueAt(fadeStart), 0f)
        assertEquals(1f, ColdStartTimeline.outlineAlpha.valueAt(fadeStart), 0f)
        assertEquals(0f, ColdStartTimeline.outlineAlpha.valueAt(end), 0f)
    }

    @Test
    fun outlinesStartFromNothing() {
        assertEquals(0f, ColdStartTimeline.trimTop.valueAt(0f), 0f)
        assertEquals(0f, ColdStartTimeline.trimStem.valueAt(0f), 0f)
        assertEquals(0f, ColdStartTimeline.trimBlue.valueAt(0f), 0f)
    }

    @Test
    fun logoSettlesAtFullSize() {
        assertEquals(0.9f, ColdStartTimeline.rigScale.valueAt(0f), 1e-4f)
        assertEquals(1f, ColdStartTimeline.rigScale.valueAt(end), 1e-4f)
    }

    @Test
    fun easedTracksMoveMonotonically() {
        var previous = ColdStartTimeline.trimTop.valueAt(0f)
        var t = 0f
        while (t <= end) {
            val value = ColdStartTimeline.trimTop.valueAt(t)
            assertTrue(value >= previous - 1e-5f)
            previous = value
            t += 1f / 120f
        }
    }
}
