package hook.HyperBackscreen.rearmusic

import kotlin.math.floor
import kotlin.math.sqrt

/**
 * 小米取色（MiPalette）给电量环和 Farside 音乐卡片用的纯逻辑部分，不依赖 Android，单元测试直接覆盖；调用宿主原生库的部分在 [HostMiPalette]。
 *
 * 宿主的 MiPalette 有两个问题，模块的处理：
 * - 封面接近黑白（灰、黑白、白、米色等色彩很淡的封面）时取不出主色，原样返回内置的默认蓝 `#407EBF`，
 *   整套配色变成蓝色。认出这个默认值后按黑白封面处理：自带卡片和电量环都改用封面平均色的
 *   [NEUTRAL_SCHEME] 色调板。
 * - 原生取色不能并发：同一张封面并行取色也有约 1.5% 的结果不对（宿主五个取色任务同时跑）。
 *   宿主和模块的取色都放进同一把锁（[HostMiPalette.LOCK]）；锁的 Hook 没装上时，
 *   电量环取色多算几次，有两次结果一致才采用（[agreed]）。
 */
internal object MiPaletteAccent {
    /** 宿主 `getPaletteColor` 的配色方案下标。 */
    const val SCHEME_PRIMARY = 0
    const val SCHEME_TERTIARY = 2
    const val SCHEME_NEUTRAL = 3
    /** 宿主取色前把封面缩到的最大面积（`MiPalette.MAX_AREA`）。 */
    const val MAX_AREA = 12544

    /**
     * 按自带卡片用的方案和档位取一套配色：深色作底、主色渐变到邻近色、歌词的亮色。[tone] 是宿主的 `getPaletteColor(颜色, 方案下标, 档位)`。
     * [gray] 是黑白封面：[color] 传封面平均色，全部用 neutral 方案；它没有第二种色相，线条用较亮的 12、13 两档，
     * 细线在壁纸上也看得清。
     */
    inline fun palette(color: Int, gray: Boolean, tone: (color: Int, scheme: Int, tone: Int) -> Int): RearMusicAccent.Palette =
        if (gray) {
            RearMusicAccent.Palette(
                base = opaque(tone(color, SCHEME_NEUTRAL, 7)),
                main = opaque(tone(color, SCHEME_NEUTRAL, 12)),
                second = opaque(tone(color, SCHEME_NEUTRAL, 13)),
                highlight = opaque(tone(color, SCHEME_NEUTRAL, 13)),
            )
        } else {
            RearMusicAccent.Palette(
                base = opaque(tone(color, SCHEME_PRIMARY, 7)),
                main = opaque(tone(color, SCHEME_PRIMARY, 11)),
                second = opaque(tone(color, SCHEME_TERTIARY, 12)),
                highlight = opaque(tone(color, SCHEME_PRIMARY, 13)),
            )
        }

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
