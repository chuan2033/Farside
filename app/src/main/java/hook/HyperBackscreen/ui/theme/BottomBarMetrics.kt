package hook.HyperBackscreen.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 底栏与 Snackbar 的位置都从这里算，不在调用处写偏移量。
 *
 * 三种悬浮底栏都关掉 miuix 自带的底部 inset 留白，由调用方加导航栏 inset 再留 [FloatingGap]；
 * 非悬浮底栏贴底，高度按 miuix NavigationBar 的实现随 inset 变化。Snackbar 停在底栏上方 [SnackbarGap]。
 */
internal object BottomBarMetrics {
    /** miuix NavigationBarDefaults.ItemHeight：标准底栏一排图标 + 文字的基准高度。 */
    private val StandardItemHeight = 56.dp

    /** miuix NavigationBarDefaults.BottomPadding：inset 很高时标准底栏的条目最多压低这么多。 */
    private val StandardMaxCompaction = 8.dp

    /** miuix 标准底栏底部留白的下限（NavigationBarMinimumBottomPadding）。 */
    private val StandardMinBottomPadding = 24.dp

    /** miuix FloatingNavigationBar 的最小高度（图标 28dp + 上下各 10dp，再取 52dp 下限）。 */
    val FloatingBarHeight = 52.dp

    /** 液态玻璃底栏（FloatingBottomBar）的高度。 */
    val LiquidBarHeight = 64.dp

    /** miuix Glass 底栏的胶囊高度（GlassNavigationBarDefaults.Height）。 */
    val GlassBarHeight = 54.dp

    /** 悬浮底栏底边到导航栏 inset 顶部的距离。 */
    val FloatingGap = 4.dp

    /** Snackbar 与其下方元素（底栏或导航栏）的距离。 */
    val SnackbarGap = 12.dp

    /**
     * miuix 标准底栏在导航栏 inset 之上占的高度。
     *
     * miuix 的实现：底部留白取 max(24dp, inset)；inset 超过 24dp 的部分让条目高度最多减少 8dp。
     */
    fun standardBarExtent(navigationInset: Dp): Dp {
        val compaction = (navigationInset - StandardMinBottomPadding)
            .coerceIn(0.dp, StandardMaxCompaction)
        val bottomPadding = maxOf(StandardMinBottomPadding, navigationInset)
        return StandardItemHeight - compaction + bottomPadding - navigationInset
    }

    /** 底栏在导航栏 inset 之上占的总高度（含悬浮间距）。 */
    fun barExtent(style: BottomBarStyle, navigationInset: Dp): Dp = when (style) {
        BottomBarStyle.STANDARD -> standardBarExtent(navigationInset)
        BottomBarStyle.FLOATING -> FloatingBarHeight + FloatingGap
        BottomBarStyle.LIQUID -> LiquidBarHeight + FloatingGap
        BottomBarStyle.GLASS -> GlassBarHeight + FloatingGap
    }

    /** Snackbar 在导航栏 inset 之上的底部边距；二级页没有底栏，只留 [SnackbarGap]。 */
    fun snackbarBottomPadding(onMainPage: Boolean, style: BottomBarStyle, navigationInset: Dp): Dp =
        if (onMainPage) barExtent(style, navigationInset) + SnackbarGap else SnackbarGap
}
