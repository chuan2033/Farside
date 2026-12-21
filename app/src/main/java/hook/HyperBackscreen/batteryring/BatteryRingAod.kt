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

    // ---- 进出 AOD 的过渡 ----

    /**
     * 宿主音乐卡片模板的进出息屏曲线：Folme `-2, 1, 0.72` 与 `-2, 1, 0.5`（临界阻尼，响应时间秒），
     * 和 Farside 音乐卡片用的是同一条，电量环和卡片一起变化。
     */
    private const val ENTER_RESPONSE_S = 0.72
    private const val EXIT_RESPONSE_S = 0.5

    /** 离终点不到这么多就算走完。 */
    private const val SETTLE = 0.002

    /** 临界阻尼曲线走完所需的 ω·t：(1 + x)·e^(−x) 降到 [SETTLE] 时的 x。 */
    private val SETTLE_X: Double by lazy {
        var x = 0.0
        while ((1.0 + x) * kotlin.math.exp(-x) > SETTLE) x += 0.01
        x
    }

    private fun omega(entering: Boolean): Double = 2.0 * Math.PI / (if (entering) ENTER_RESPONSE_S else EXIT_RESPONSE_S)

    /** 过渡时长（毫秒）。 */
    fun transitionMs(entering: Boolean): Long = (SETTLE_X / omega(entering) * 1000.0).toLong()

    /**
     * 过渡开始 [elapsedMs] 毫秒后走过的比例（0 到 1）。临界阻尼曲线 1 − (1 + x)·e^(−x) 在 [transitionMs] 时
     * 还差 [SETTLE]，按到那时的值归一，最后一帧正好落在 1。
     */
    fun transitionFraction(elapsedMs: Long, entering: Boolean): Float {
        val total = transitionMs(entering)
        if (elapsedMs <= 0) return 0f
        if (elapsedMs >= total) return 1f
        fun eased(ms: Double): Double {
            val x = omega(entering) * ms / 1000.0
            return 1.0 - (1.0 + x) * kotlin.math.exp(-x)
        }
        return (eased(elapsedMs.toDouble()) / eased(total.toDouble())).toFloat().coerceIn(0f, 1f)
    }

    /** [aod]（0 亮屏，1 息屏）处的线条粗细：在亮屏粗细和 [strokeWidth] 之间过渡。 */
    fun strokeAt(stroke: Int, aodStroke: Int, aod: Float): Float {
        val target = strokeWidth(stroke, aodStroke)
        return stroke + (target - stroke) * aod.coerceIn(0f, 1f)
    }

    /** 两个 ARGB 颜色按 [fraction] 逐通道混合（含透明度）。 */
    fun blend(from: Int, to: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        if (t <= 0f) return from
        if (t >= 1f) return to
        fun channel(shift: Int): Int {
            val a = from ushr shift and 0xFF
            val b = to ushr shift and 0xFF
            return (a + (b - a) * t + 0.5f).toInt().coerceIn(0, 255) shl shift
        }
        return channel(24) or channel(16) or channel(8) or channel(0)
    }

    /** 透明度乘 [scale]（0 到 1），用于「AOD 不显示电量环」时整体淡出。 */
    fun fade(argb: Int, scale: Float): Int {
        val alpha = ((argb ushr 24) * scale.coerceIn(0f, 1f) + 0.5f).toInt().coerceIn(0, 255)
        return (argb and 0x00FFFFFF) or (alpha shl 24)
    }
}
