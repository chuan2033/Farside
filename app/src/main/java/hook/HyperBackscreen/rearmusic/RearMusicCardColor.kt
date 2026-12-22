package hook.HyperBackscreen.rearmusic

/**
 * Farside 音乐卡片背景的取色方式（偏好 `rear_music_card_color`）。
 *
 * - [COVER]：封面主色，整张背景同一色相，只有明暗变化（[BackdropColors.of]）。
 * - [MIPALETTE]：小米取色，和背屏自带音乐卡片同一套配色（[HostMiPalette.cardColors]）；宿主取不了色时用 [COVER]。
 */
internal enum class RearMusicCardColor(val prefValue: String) {
    COVER("cover"),
    MIPALETTE("mipalette");

    companion object {
        /** 空值和不认识的值用默认的封面主色。 */
        @JvmStatic
        fun fromPref(value: String?): RearMusicCardColor = entries.firstOrNull { it.prefValue == value } ?: COVER
    }
}
