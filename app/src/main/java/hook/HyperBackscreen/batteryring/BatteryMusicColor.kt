package hook.HyperBackscreen.batteryring

import androidx.annotation.StringRes
import hook.HyperBackscreen.R

/**
 * 听歌时电量环的封面取色方式。偏好值沿用原来的开关键（`battery_music_color`）：
 * 旧版本存的 "0" / "1" 分别落在 [OFF] / [VIVID]，升级后观感不变。
 *
 * - [VIVID]：从封面里挑最鲜艳的颜色，亮度拉满（`RearMusicBackdrop.vivid`）。
 * - [MIPALETTE]：和背屏自带音乐卡片同一套小米取色（MiPalette 主色 + 色调板），见 `HostMiPalette`。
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
