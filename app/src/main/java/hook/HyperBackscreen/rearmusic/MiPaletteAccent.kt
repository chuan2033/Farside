package hook.HyperBackscreen.rearmusic

import kotlin.math.floor
import kotlin.math.sqrt

/**
 * 小米取色（MiPalette）给电量环用的纯逻辑部分，不依赖 Android，单元测试直接覆盖；调用宿主原生库的部分在 [HostMiPalette]。
 *
 * 宿主的 MiPalette 有两个问题，模块的处理：
 * - 封面接近黑白（灰、黑白、白、米色等色彩很淡的封面）时取不出主色，原样返回内置的默认蓝 `#407EBF`，
 *   整套配色变成蓝色。认出这个默认值后按黑白封面处理：自带卡片改用封面平均色的 [NEUTRAL_SCHEME] 色调板，
 *   电量环用和「鲜艳色」一样的浅灰 [GRAY]。
 * - 原生取色不能并发：同一张封面并行取色也有约 1.5% 的结果不对（宿主五个取色任务同时跑）。
 *   宿主和模块的取色都放进同一把锁（[HostMiPalette.LOCK]）；锁的 Hook 没装上时，
 *   电量环取色多算几次，有两次结果一致才采用（[agreed]）。
 */
internal object MiPaletteAccent {
    /** 宿主 `getPaletteColor` 的配色方案下标：primary。 */
    const val SCHEME_PRIMARY = 0
    /** 电量环用的色调档位：primary 第 12 档，亮而不发白（红封面 #FF8983、蓝 #97A5FF、绿 #22C54D）。 */
    const val RING_TONE = 12
    /** 宿主取色前把封面缩到的最大面积（`MiPalette.MAX_AREA`）。 */
    const val MAX_AREA = 12544
    /** 黑白封面的电量环颜色，和「鲜艳色」的黑白封面一致（HSV 亮度 0.94）。 */
    const val GRAY = 0xFFF0F0F0.toInt()
    /** 最多取几次主色。 */
    const val MAX_SAMPLES = 5

    /** 主色就是 MiPalette 的默认色：封面取不出颜色。 */
    fun isFallback(main: Int, defaultColor: Int): Boolean = (main and 0xFFFFFF) == (defaultColor and 0xFFFFFF)

    /** 几次取色结果里出现过两次的那个；还没有返回 null（再取一次）。 */
    fun agreed(samples: List<Int>): Int? = samples.groupingBy { it }.eachCount().entries
        .firstOrNull { it.value >= 2 }?.key

    /** 缩到面积不超过 [maxArea] 的尺寸（和宿主一样按面积等比缩小）；本来就不大时原样返回。 */
    fun scaledSize(width: Int, height: Int, maxArea: Int = MAX_AREA): Pair<Int, Int> {
        val area = width.toLong() * height
        if (area <= maxArea) return width to height
        val scale = sqrt(maxArea.toDouble() / area)
        // 向下取整：面积一定放得下，宽高比不变形。极端长条时短边至少 1 像素，长边再按面积收回。
        val h = floor(height * scale).toInt().coerceAtLeast(1)
        val w = floor(width * scale).toInt().coerceAtLeast(1).coerceAtMost(maxArea / h)
        return w to h
    }

    /** 色调板给的颜色补上不透明度。 */
    fun opaque(color: Int): Int = color or 0xFF000000.toInt()

    /** 宿主配色方案名：取不出主色（黑白封面）时改用的灰色系方案（CorePalette 的 neutral，色度 4）。 */
    const val NEUTRAL_SCHEME = "neutral"

    /** 像素的平均颜色（不透明）：黑白封面改用灰色系时，用它的色相让米色封面偏暖、冷色封面偏冷。 */
    fun averageColor(pixels: IntArray, count: Int = pixels.size): Int {
        if (count <= 0) return 0xFF000000.toInt()
        var r = 0L
        var g = 0L
        var b = 0L
        for (index in 0 until count) {
            val pixel = pixels[index]
            r += pixel shr 16 and 0xFF
            g += pixel shr 8 and 0xFF
            b += pixel and 0xFF
        }
        return (0xFF shl 24) or ((r / count).toInt() shl 16) or ((g / count).toInt() shl 8) or (b / count).toInt()
    }
}
