package hook.HyperBackscreen.ui.theme

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class BottomBarMetricsTest {

    @Test
    fun standardBarFollowsMiuixInsetPadding() {
        // 隐藏手势线：条目 56dp + 底部留白下限 24dp，全部在 inset 之上。
        assertEquals(80.dp, BottomBarMetrics.standardBarExtent(0.dp))
        // 手势线 16dp：留白仍是 24dp，其中 16dp 与 inset 重合。
        assertEquals(64.dp, BottomBarMetrics.standardBarExtent(16.dp))
        // 留白恰好等于 inset 时不再压低条目。
        assertEquals(56.dp, BottomBarMetrics.standardBarExtent(24.dp))
        // 三键导航 48dp：条目最多压低 8dp，留白等于 inset。
        assertEquals(48.dp, BottomBarMetrics.standardBarExtent(48.dp))
    }

    @Test
    fun floatingBarsSitOneGapAboveInset() {
        assertEquals(56.dp, BottomBarMetrics.barExtent(BottomBarStyle.FLOATING, 16.dp))
        assertEquals(68.dp, BottomBarMetrics.barExtent(BottomBarStyle.LIQUID, 16.dp))
        assertEquals(58.dp, BottomBarMetrics.barExtent(BottomBarStyle.GLASS, 16.dp))
    }

    @Test
    fun snackbarLeavesGapAboveBarOnlyOnMainPage() {
        assertEquals(92.dp, BottomBarMetrics.snackbarBottomPadding(true, BottomBarStyle.STANDARD, 0.dp))
        assertEquals(12.dp, BottomBarMetrics.snackbarBottomPadding(false, BottomBarStyle.STANDARD, 0.dp))
    }
}
