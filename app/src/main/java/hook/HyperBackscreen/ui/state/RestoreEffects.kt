package hook.HyperBackscreen.ui.state

import hook.HyperBackscreen.bridge.ModulePreferencesSnapshot
import hook.HyperBackscreen.common.Constants

/**
 * 恢复配置后要补上的副作用。恢复只写偏好，这里按恢复前后有变化的键，
 * 给出与逐项切换时相同的动作，让宿主和系统设置跟着生效。
 */
internal data class RestoreEffects(
    /** 息屏时间变了：把新值写进系统设置。 */
    val syncRearScreenOffTimeout: Boolean,
    /** 要发给背屏中心的电量环 / 长按编辑开关。 */
    val batteryRingSwitches: Map<String, Boolean>,
    val syncAutoWallpaper: Boolean,
    val reloadRearWidgets: Boolean,
    /** 要发给背屏中心的歌词与音乐卡片设置；歌词不重启背屏中心，和手动切换一样只发广播。 */
    val lyricSwitches: Map<String, Boolean>,
    val lyricValues: Map<String, String>,
    /** 卡片开关从关恢复成开：走与手动开启相同的安装请求，宿主才会真的插入卡片。 */
    val installAppCard: Boolean,
    val restartScopes: Set<String>,
) {
    companion object {
        fun of(before: ModulePreferencesSnapshot, after: ModulePreferencesSnapshot): RestoreEffects {
            fun <T> changed(value: (ModulePreferencesSnapshot) -> T) = value(before) != value(after)
            fun <T> changedValues(vararg entries: Pair<String, (ModulePreferencesSnapshot) -> T>): Map<String, T> =
                entries.filter { (_, value) -> changed(value) }.associate { (key, value) -> key to value(after) }

            // 双击熄屏名单由 system_server 在每次焦点切换时现读，不需要重启任何作用域。
            val restarts = listOf(
                changed { it.enable18ProFeatures } to listOf(
                    Constants.TARGET_PACKAGE, Constants.THEME_STORE_PACKAGE, Constants.PERSONAL_ASSISTANT_PACKAGE
                ),
                changed { it.removeWallpaperLimit } to listOf(Constants.THEME_STORE_PACKAGE),
                changed { it.removeAppCardLimit } to listOf(Constants.TARGET_PACKAGE),
                changed { it.fixRearScreenApply } to listOf(Constants.TARGET_PACKAGE, Constants.THEME_STORE_PACKAGE),
                changed { it.faceEnrollmentCompat } to listOf(Constants.THEME_STORE_PACKAGE),
                changed { it.themeSettingsShortcut } to listOf(Constants.THEME_STORE_PACKAGE),
                changed { it.settingsEntry } to listOf(Constants.SETTINGS_PACKAGE),
                changed { it.enableAppCard } to listOf(Constants.TARGET_PACKAGE),
                changed { it.musicWidgetWhitelistPackages } to listOf(Constants.TARGET_PACKAGE),
                changed { it.rearVideoResume } to listOf(Constants.TARGET_PACKAGE),
                changed { it.rearVideoUnlockLimits } to listOf(Constants.THEME_STORE_PACKAGE),
                changed { it.rearVideoKeepAudio } to listOf(Constants.TARGET_PACKAGE, Constants.THEME_STORE_PACKAGE),
            )
            return RestoreEffects(
                syncRearScreenOffTimeout = changed { it.rearScreenOffTimeout },
                batteryRingSwitches = changedValues<Boolean>(
                    Constants.KEY_ENABLE_BATTERY_RING to { it.enableBatteryRing },
                    Constants.KEY_DISABLE_LONG_PRESS_EDIT to { it.disableLongPress },
                ),
                syncAutoWallpaper = changed { it.autoWallpaperIntervalMinutes },
                reloadRearWidgets = changed { it.rearAppWidgets },
                lyricSwitches = changedValues<Boolean>(
                    Constants.KEY_ENABLE_REAR_LYRIC to { it.enableRearLyric },
                    Constants.KEY_REAR_LYRIC_IN_AOD to { it.rearLyricInAod },
                    Constants.KEY_REAR_MUSIC_CARD to { it.rearMusicCard },
                    Constants.KEY_REAR_MUSIC_CARD_PROGRESS to { it.rearMusicCardProgress },
                ),
                lyricValues = changedValues<String>(
                    Constants.KEY_REAR_LYRIC_SOURCE to { it.rearLyricSource },
                    Constants.KEY_REAR_LYRIC_STYLE to { it.rearLyricStyle },
                    Constants.KEY_REAR_LYRIC_APPS to { it.rearLyricApps },
                    Constants.KEY_REAR_MUSIC_CARD_COLOR to { it.rearMusicCardColor },
                ),
                installAppCard = after.enableAppCard && !before.enableAppCard,
                restartScopes = restarts.filter { it.first }.flatMapTo(linkedSetOf()) { it.second },
            )
        }
    }
}
