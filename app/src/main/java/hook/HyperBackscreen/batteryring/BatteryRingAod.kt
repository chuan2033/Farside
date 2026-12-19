package hook.HyperBackscreen.batteryring

/**
 * 背屏息屏显示（AOD）时电量环的画法。
 *
 * AOD 一次常挂几个小时，固定位置、固定亮度的线条最容易在 OLED 上留下残影。和系统 AOD 时钟的做法一样，
 * 这里做两件事：定时把整体平移几个像素，轮流点亮相邻的像素；降低每个像素的负担——线条和底轨一起降低透明度，
 * 线条按用户设的息屏粗细画，默认等于平移总范围，不留一条始终点亮的中线。
 */
internal object BatteryRingAod {
    /** 平移的步进间隔。 */
    const val SHIFT_INTERVAL_MS = 2 * 60 * 1000L

    /** 平移幅度（背屏像素）。线条默认粗 10，偏 3 像素后新旧两条仍大半重合，看不出跳动。 */
    const val SHIFT_PX = 3

    /** 线条与数字的透明度乘这个系数。 */
    const val ALPHA_SCALE = 0.6f

    /**
     * 轮流使用的偏移：原点和周围八个方向，按环形顺序排列，相邻两步只差一个方向上的 [SHIFT_PX]，
     * 不会一下从左上跳到右下。
     */
    private val SHIFTS: List<Pair<Int, Int>> = listOf(
        0 to 0,
        SHIFT_PX to 0,
        SHIFT_PX to SHIFT_PX,
        0 to SHIFT_PX,
        -SHIFT_PX to SHIFT_PX,
        -SHIFT_PX to 0,
        -SHIFT_PX to -SHIFT_PX,
        0 to -SHIFT_PX,
        SHIFT_PX to -SHIFT_PX,
    )

    val stepCount: Int get() = SHIFTS.size

    /** 第 [step] 步的平移量（x, y）。步数任意，按轮次取模；负数也落在合法下标上。 */
    fun shift(step: Int): Pair<Int, Int> = SHIFTS[Math.floorMod(step, SHIFTS.size)]

    /**
     * AOD 下的线条粗细：用户设的息屏粗细，亮屏线条更细时取亮屏的值，免得息屏反而变粗。
     * 不超过平移总范围（2 × [SHIFT_PX]）时，平移一轮下来没有始终点亮的像素。
     */
    fun strokeWidth(stroke: Int, aodStroke: Int): Int = minOf(stroke, aodStroke)

    /** AOD 下的颜色：色相不变，透明度乘 [ALPHA_SCALE]。 */
    fun dimmed(argb: Int): Int {
        val alpha = ((argb ushr 24) * ALPHA_SCALE).toInt()
        return (argb and 0x00FFFFFF) or (alpha shl 24)
    }
}
