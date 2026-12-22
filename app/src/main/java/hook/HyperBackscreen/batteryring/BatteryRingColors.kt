package hook.HyperBackscreen.batteryring

import hook.HyperBackscreen.rearmusic.RearMusicAccent

/**
 * 背屏电量显示某一部分（电量环或百分比数字）的三态颜色覆盖值。
 *
 * 空字符串表示「不覆盖」，这是默认状态，只有用户显式改过才生效：
 * 电量环不覆盖时跟随系统（SystemUI 电池资源色），百分比数字不覆盖时跟随电量环。
 * 格式为 `#RRGGBB` 或 `#AARRGGBB`，无法解析时按未设置处理。
 */
internal data class BatteryColorOverrides(
    val idle: String = "",
    val charging: String = "",
    val low: String = "",
) {
    /** 该状态对应的覆盖色；null 表示跟随系统。 */
    fun overrideFor(state: BatteryRingState): Int? = when {
        state.charging -> parseBatteryColor(charging)
        state.isLow -> parseBatteryColor(low)
        else -> parseBatteryColor(idle)
    }

    /** 该状态的覆盖色，没覆盖就用 [inherited]（数字跟随电量环时传环的实际颜色）。 */
    fun resolve(state: BatteryRingState, inherited: Int): Int = overrideFor(state) ?: inherited

    /** 该状态对应的原始覆盖值，供设置页回显。 */
    fun rawFor(state: BatteryRingState): String = when {
        state.charging -> charging
        state.isLow -> low
        else -> idle
    }

    companion object {
        fun from(idle: String, charging: String, low: String) =
            BatteryColorOverrides(idle, charging, low)
    }
}

/** 解析 `#RRGGBB` / `#AARRGGBB`；空值或非法值返回 null。 */
internal fun parseBatteryColor(value: String): Int? {
    val text = value.trim().removePrefix("#")
    if (text.length != 6 && text.length != 8) return null
    val parsed = text.toLongOrNull(16) ?: return null
    return if (text.length == 6) (0xFF000000L or parsed).toInt() else parsed.toInt()
}

/** 百分比数字的投影：背屏绘制与设置页预览共用同一组参数。[strength] 是投影浓度，进出 AOD 时随过渡变化。 */
internal fun applyPercentShadow(paint: android.graphics.Paint, strength: Float = 1f) {
    paint.setShadowLayer(4f, 0f, 1.5f, BatteryRingAod.fade(0x99000000.toInt(), strength))
}

/** 反解成 `#AARRGGBB`。 */
internal fun formatBatteryColor(argb: Int): String = String.format("#%08X", argb)

/**
 * 底轨色：线条颜色按 [BatteryRingLayout.RING_TRACK_ALPHA_SCALE] 压暗。
 *
 * 只动 alpha、不动色相，底轨于是始终和用户选的线条色同色系；线条本身是半透明时底轨
 * 按同比例更淡，不会出现底轨比线条还显眼的情况。
 */
internal fun trackColorOf(argb: Int): Int {
    val alpha = ((argb ushr 24) * BatteryRingLayout.RING_TRACK_ALPHA_SCALE).toInt()
    return (argb and 0x00FFFFFF) or (alpha shl 24)
}

/**
 * 画一帧电量环用到的全部颜色。线条从 [start]（每个环的左上）渐变到 [end]（右下），两者相同就是单色；
 * [track] 是底轨，[text] 是没有单独设颜色时的电量数字，[sweep] 是充电流光。
 */
internal data class RingColors(val start: Int, val end: Int, val track: Int, val text: Int, val sweep: Int) {
    /** 每个颜色各自变换，用于 AOD 压暗和淡出。 */
    inline fun map(transform: (Int) -> Int) =
        RingColors(transform(start), transform(end), transform(track), transform(text), transform(sweep))

    /** 和 [other] 逐个颜色合成，用于换歌、进出 AOD 的过渡。 */
    inline fun zip(other: RingColors, combine: (Int, Int) -> Int) = RingColors(
        combine(start, other.start), combine(end, other.end), combine(track, other.track),
        combine(text, other.text), combine(sweep, other.sweep),
    )

    companion object {
        /** 单色线条：底轨、数字和流光都从 [argb] 派生。 */
        fun solid(argb: Int) = RingColors(argb, argb, trackColorOf(argb), argb, chargeSweepColor(argb))

        /** 和音乐卡片配套的一套颜色：深色作底、线条渐变、亮色给数字和流光。 */
        fun of(palette: RearMusicAccent.Palette) = RingColors(
            start = palette.main,
            end = palette.second,
            track = palette.base,
            text = palette.highlight,
            sweep = chargeSweepColor(palette.highlight),
        )
    }
}
