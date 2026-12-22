package hook.HyperBackscreen.panel

import kotlin.math.abs
import kotlin.math.max

/** 上滑关闭面板的判定与动画参数。只做计算，不接触 View。 */
internal object DismissMath {
    const val MIN_SCALE = 0.8f
    const val ANIMATION_MS = 340L

    /** 拖动距离折算成缩放进度的分母（相对面板高度）。 */
    private const val DRAG_RANGE = 0.36f
    /** 上滑关闭至少要拖动的距离：面板高度的这一比例，且不少于 [MIN_DISTANCE_DP]。 */
    private const val MIN_DISTANCE_RATIO = 0.12f
    private const val MIN_DISTANCE_DP = 32
    /** 快速上甩时也至少要拖动这么远，避免手指在底边一抖就关闭。 */
    private const val FLING_MIN_DISTANCE_DP = 16
    /** 松手速度超过这个值（向上）时，即使距离不够也直接关闭。 */
    private const val FLING_DP_PER_SECOND = 900
    /** 带速度收尾时动画的最短时长，避免一甩就闪没。 */
    private const val FLING_MIN_MS = 120L

    /** 位移是否已经构成一次以竖直方向为主的上滑。 */
    fun isUpwardSwipe(dx: Float, dy: Float, touchSlop: Int): Boolean =
        dy < -touchSlop && abs(dy) > abs(dx) * 1.15f

    /** 松手时是否关闭：拖够距离，或者往上甩得够快。[density] 为每 dp 的像素数。 */
    fun shouldClose(distance: Float, upwardVelocity: Float, height: Float, density: Float): Boolean {
        val threshold = max(MIN_DISTANCE_DP * density, height * MIN_DISTANCE_RATIO)
        val flung = upwardVelocity >= FLING_DP_PER_SECOND * density && distance >= FLING_MIN_DISTANCE_DP * density
        return distance >= threshold || flung
    }

    /** 拖动 [distance] 像素时的缩放。 */
    fun scaleAt(distance: Float, height: Float): Float {
        val progress = (distance / (height * DRAG_RANGE)).coerceIn(0f, 1f)
        return 1f - (1f - MIN_SCALE) * progress
    }

    /** 从当前缩放 [scale] 到完全关闭还差多少像素的拖动，与 [scaleAt] 互为反算。 */
    fun remainingDistance(scale: Float, height: Float): Float {
        val progress = ((1f - scale) / (1f - MIN_SCALE)).coerceIn(0f, 1f)
        return (1f - progress) * height * DRAG_RANGE
    }

    /**
     * 收尾动画接着松手速度走完所需的时长；没有速度或已经到底时返回 null，按 [ANIMATION_MS] 播放。
     *
     * DecelerateInterpolator 起点斜率是 2：时长 = 2 × 剩余距离 / 速度，动画起速正好等于手指速度。
     */
    fun flingDuration(remaining: Float, releaseVelocity: Float): Long? {
        if (releaseVelocity <= 0f || remaining <= 0f) return null
        return (2f * remaining / releaseVelocity * 1000f).toLong().coerceIn(FLING_MIN_MS, ANIMATION_MS)
    }
}

/** 面板的排版计算。 */
internal object PanelLayoutMath {
    /** 已知背屏尺寸上内容的起始横坐标：挖孔安全区 296px 加 2px 缝隙。 */
    const val KNOWN_SAFE_LEFT_PX = 298
    private const val MIN_APP_COLUMNS = 3

    /**
     * 内容从哪个横坐标开始。[cutoutLeft] 为系统报告的安全区；取不到（0）时仅在
     * 900..1050 x 500..700 的已知背屏尺寸上使用 [KNOWN_SAFE_LEFT_PX]。
     */
    fun safeLeft(cutoutLeft: Int, width: Int, height: Int, minimumPanelWidth: Int): Int {
        val knownBackscreen = width in 900..1050 && height in 500..700
        val desired = when {
            cutoutLeft > 0 -> max(cutoutLeft + 2, if (knownBackscreen) KNOWN_SAFE_LEFT_PX else 0)
            knownBackscreen -> KNOWN_SAFE_LEFT_PX
            else -> 0
        }
        return desired.coerceIn(0, max(0, width - minimumPanelWidth))
    }

    fun appColumns(availableWidth: Float, minimumCellWidth: Float): Int =
        max(MIN_APP_COLUMNS, (availableWidth / minimumCellWidth).toInt())
}

/** 应用区的分组。组件写成「包名/类名」。 */
internal class PanelAppSections(
    val favorites: List<String>,
    /** 主屏最近使用：任务编号 to 组件。 */
    val mainRecents: List<Pair<Int, String>>,
    val recents: List<String>,
    val remaining: List<String>,
) {
    companion object {
        /**
         * 每个应用只出现在一组里，优先顺序为常用、主屏最近使用、最近从背屏打开、全部。
         * [apps] 是已排序的全部桌面入口；其它列表里已经不存在的应用会被略过。
         * [mainRecents] 按包名给出，同一个包有多个入口时取排序最前的。
         */
        fun arrange(
            apps: List<String>,
            favorites: List<String>,
            mainRecents: List<Pair<Int, String>>,
            recents: List<String>,
        ): PanelAppSections {
            val installed = apps.toSet()
            val firstByPackage = LinkedHashMap<String, String>()
            apps.forEach { firstByPackage.putIfAbsent(it.substringBefore('/'), it) }

            val shownFavorites = favorites.filter { it in installed }
            val used = shownFavorites.toMutableSet()
            val shownMainRecents = mainRecents.mapNotNull { (taskId, packageName) ->
                firstByPackage[packageName]?.takeIf { it !in used }?.let { taskId to it }
            }
            shownMainRecents.mapTo(used) { it.second }
            val shownRecents = recents.filter { it in installed && it !in used }
            used += shownRecents
            return PanelAppSections(shownFavorites, shownMainRecents, shownRecents, apps.filter { it !in used })
        }
    }
}
