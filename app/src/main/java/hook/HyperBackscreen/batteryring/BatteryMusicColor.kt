package hook.HyperBackscreen.batteryring

import androidx.annotation.StringRes
import hook.HyperBackscreen.R
import hook.HyperBackscreen.rearmusic.RearMusicAccent

/**
 * 听歌时电量环的封面取色方式；用 Farside 音乐卡片时改和卡片同色，见 [ringAccent]。偏好值沿用原来的开关键（`battery_music_color`）：
 * 旧版本存的 "0" / "1" 分别落在 [OFF] / [VIVID]，升级后观感不变。
 *
 * - [VIVID]：从封面里挑最鲜艳的颜色，亮度拉满（`RearMusicBackdrop.vivid`）。
 * - [MIPALETTE]：和背屏自带音乐卡片同一套小米取色配色：深色底轨、主色到邻近色的渐变线条、亮色数字，
 *   见 `HostMiPalette` 与 [RingColors.of]。
 */
internal enum class BatteryMusicColor(
    val prefValue: String,
    @get:StringRes val labelRes: Int,
) {
    OFF("0", R.string.battery_music_color_off),
    VIVID("1", R.string.battery_music_color_vivid),
    MIPALETTE("2", R.string.battery_music_color_mipalette);

    companion object {
        val DEFAULT = VIVID

        /** 空值（旧版本没有这个键）落在默认值；只有明确的 "0" 才关。 */
        fun fromPref(value: String?): BatteryMusicColor =
            entries.firstOrNull { it.prefValue == value?.trim() } ?: DEFAULT
    }
}

/**
 * 听歌时电量环用哪个封面颜色：正在用 Farside 音乐卡片（[RearMusicAccent.Colors.card] 不为 null）时用卡片背景的配色，
 * 其它情况按「取色方式」。
 *
 * 小米取色要等宿主卡片取完色再算（约 2.5 秒）：换歌时先保持上一首的颜色（[previous]），算好再换，不在中间闪一下
 * 鲜艳色。宿主没有小米取色库（[miPaletteAvailable] 为 false）时用鲜艳色。
 */
internal fun ringAccent(
    colors: RearMusicAccent.Colors?,
    musicColor: BatteryMusicColor,
    previous: RingColors?,
    miPaletteAvailable: Boolean,
): RingColors? = when {
    colors == null -> null
    colors.card != null -> RingColors.of(colors.card)
    musicColor == BatteryMusicColor.MIPALETTE ->
        colors.miPalette?.let(RingColors::of) ?: previous.takeIf { miPaletteAvailable } ?: RingColors.solid(colors.vivid)
    else -> RingColors.solid(colors.vivid)
}

/**
 * 电量环的颜色：听歌时（[accent] 不为 null）普通状态改用封面颜色；低电量始终用状态色；
 * 充电时只有打开「充电时也跟随」（[whileCharging]）才用封面颜色。亮屏与 AOD 共用这条规则，AOD 在此基础上压暗。
 */
internal fun ringColors(
    stateColor: Int,
    accent: RingColors?,
    musicColor: BatteryMusicColor,
    whileCharging: Boolean,
    state: BatteryRingState,
): RingColors {
    if (accent == null || musicColor == BatteryMusicColor.OFF || state.isLow) return RingColors.solid(stateColor)
    if (state.charging && !whileCharging) return RingColors.solid(stateColor)
    return accent
}
