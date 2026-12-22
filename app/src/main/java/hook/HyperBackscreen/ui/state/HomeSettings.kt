package hook.HyperBackscreen.ui.state

import hook.HyperBackscreen.batteryring.BatteryColorOverrides
import hook.HyperBackscreen.batteryring.BatteryPercentPosition
import hook.HyperBackscreen.batteryring.BatteryRingLayout
import hook.HyperBackscreen.bridge.ModulePreferencesSnapshot
import hook.HyperBackscreen.common.AutoWallpaperRotationPolicy
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.PackageListCodec
import hook.HyperBackscreen.lyric.LyricSourceMode
import hook.HyperBackscreen.model.AutoWallpaperOrder
import hook.HyperBackscreen.model.RearScreenOffTimeout
import hook.HyperBackscreen.model.RearScreenSchedulePrefs
import hook.HyperBackscreen.rearmusic.RearMusicCardColor
import hook.HyperBackscreen.ui.battery.batteryPercentColorsOf
import hook.HyperBackscreen.ui.battery.batteryRingColorsOf
import hook.HyperBackscreen.ui.function.RearMediaSwitches
import hook.HyperBackscreen.ui.function.countEnabledFunctions
import hook.HyperBackscreen.ui.theme.BottomBarStyle
import hook.HyperBackscreen.ui.util.AppLanguage

/** 外观与应用自身的设置：只存在本机，不进远程偏好，也不在偏好快照里。 */
internal data class AppSettings(
    val bottomBarStyle: BottomBarStyle,
    val bottomBarBlur: Boolean,
    val showFunctionCount: Boolean,
    val appLanguage: AppLanguage,
    val checkUpdates: Boolean,
    val launcherIconHidden: Boolean = false,
)

/** 主界面各页要显示的模块设置，由偏好快照换算而来；修改走 [HomeController]。 */
internal data class HomeSettings(
    val enable18ProFeatures: Boolean,
    val enableBatteryRing: Boolean,
    /** 电量环与百分比数字各一套三态颜色：环的空串跟随系统，数字的空串跟随电量环。 */
    val batteryRingColors: BatteryColorOverrides,
    val batteryPercentColors: BatteryColorOverrides,
    val batteryPercentPosition: BatteryPercentPosition,
    val batteryLayout: BatteryRingLayout,
    val autoWallpaperInterval: Int,
    val autoWallpaperOrder: AutoWallpaperOrder,
    val rearScreenOffTimeout: RearScreenOffTimeout,
    val rearScreenSchedule: RearScreenSchedulePrefs,
    val disableLongPress: Boolean,
    val removeWallpaperLimit: Boolean,
    val enableAppCard: Boolean,
    val removeAppCardLimit: Boolean,
    val fixRearScreenApply: Boolean,
    val faceEnrollmentCompat: Boolean,
    val keepRearScreenOnInGame: Boolean,
    val rearMedia: RearMediaSwitches,
    val disableRearScreenCover: Boolean,
    val themeSettingsShortcut: Boolean,
    val settingsEntry: String,
    val disableDoubleTapWake: Boolean,
    val doubleTapWakeDisabledPackages: String,
    val doubleTapSleepDisabledPackages: String,
    val musicWidgetWhitelistPackages: String,
) {
    /** 主界面「已开启功能数」。系统已原生支持的解锁项置灰，不计入。 */
    fun enabledFunctionCount(batteryRingSupported: Boolean, native18ProFeatures: Boolean): Int =
        countEnabledFunctions(
            enableBatteryRing = enableBatteryRing,
            batteryRingSupported = batteryRingSupported,
            enable18ProFeatures = enable18ProFeatures && !native18ProFeatures,
            disableLongPress = disableLongPress,
            removeWallpaperLimit = removeWallpaperLimit,
            removeAppCardLimit = removeAppCardLimit,
            autoWallpaperEnabled = autoWallpaperInterval != 0,
            rearScreenOffTimeoutActive = rearScreenOffTimeout != RearScreenOffTimeout.SYSTEM
                    || rearScreenSchedule.enabled,
            keepRearScreenOnInGame = keepRearScreenOnInGame,
            fixRearScreenApply = fixRearScreenApply,
            faceEnrollmentCompat = faceEnrollmentCompat && !native18ProFeatures,
            disableRearScreenCover = disableRearScreenCover,
            disableDoubleTapWake = disableDoubleTapWake,
            doubleTapSleepFilterActive = PackageListCodec.parse(doubleTapSleepDisabledPackages).isNotEmpty(),
            musicWidgetWhitelistActive = PackageListCodec.parse(musicWidgetWhitelistPackages).isNotEmpty(),
            rearMedia = rearMedia,
        )

    companion object {
        fun of(values: ModulePreferencesSnapshot): HomeSettings {
            val position = BatteryPercentPosition.fromPref(values.batteryPercentPosition)
            return HomeSettings(
                enable18ProFeatures = values.enable18ProFeatures,
                enableBatteryRing = values.enableBatteryRing,
                batteryRingColors = batteryRingColorsOf(values),
                batteryPercentColors = batteryPercentColorsOf(values),
                batteryPercentPosition = position,
                batteryLayout = batteryLayoutOf(position, values),
                autoWallpaperInterval = AutoWallpaperRotationPolicy.parseIntervalMinutes(values.autoWallpaperIntervalMinutes),
                autoWallpaperOrder = AutoWallpaperOrder.fromPref(values.autoWallpaperOrder),
                rearScreenOffTimeout = RearScreenOffTimeout.fromPref(values.rearScreenOffTimeout),
                rearScreenSchedule = RearScreenSchedulePrefs(
                    enabled = values.rearScreenScheduleEnabled,
                    start = values.rearScreenScheduleStart,
                    end = values.rearScreenScheduleEnd,
                    mode = values.rearScreenScheduleMode,
                ),
                disableLongPress = values.disableLongPress,
                removeWallpaperLimit = values.removeWallpaperLimit,
                enableAppCard = values.enableAppCard,
                removeAppCardLimit = values.removeAppCardLimit,
                fixRearScreenApply = values.fixRearScreenApply,
                faceEnrollmentCompat = values.faceEnrollmentCompat,
                keepRearScreenOnInGame = values.keepRearScreenOnInGame,
                rearMedia = RearMediaSwitches(
                    videoResume = values.rearVideoResume,
                    videoUnlockLimits = values.rearVideoUnlockLimits,
                    videoKeepAudio = values.rearVideoKeepAudio,
                    rearLyric = values.enableRearLyric,
                    rearLyricInAod = values.rearLyricInAod,
                    rearLyricSource = LyricSourceMode.fromPref(values.rearLyricSource),
                    rearMusicCard = values.rearMusicCard,
                    musicCardColor = RearMusicCardColor.fromPref(values.rearMusicCardColor),
                    musicCardProgress = values.rearMusicCardProgress,
                ),
                disableRearScreenCover = values.disableRearScreenCover,
                themeSettingsShortcut = values.themeSettingsShortcut,
                settingsEntry = values.settingsEntry,
                disableDoubleTapWake = values.disableDoubleTapWake,
                doubleTapWakeDisabledPackages = values.doubleTapWakeDisabledPackages,
                doubleTapSleepDisabledPackages = values.doubleTapSleepDisabledPackages,
                musicWidgetWhitelistPackages = values.musicWidgetWhitelistPackages,
            )
        }

        /** 从偏好快照组装电量环布局；水平偏移的兜底跟着 [position] 走。 */
        fun batteryLayoutOf(
            position: BatteryPercentPosition,
            values: ModulePreferencesSnapshot,
        ): BatteryRingLayout = BatteryRingLayout.of(
            position,
            mapOf(
                Constants.KEY_BATTERY_PERCENT_OFFSET_X to values.batteryPercentOffsetX,
                Constants.KEY_BATTERY_PERCENT_OFFSET_X_LEFT to values.batteryPercentOffsetXLeft,
                Constants.KEY_BATTERY_PERCENT_OFFSET_X_RIGHT to values.batteryPercentOffsetXRight,
                Constants.KEY_BATTERY_PERCENT_OFFSET_Y to values.batteryPercentOffsetY,
                Constants.KEY_BATTERY_RING_SCALE to values.batteryRingScale,
                Constants.KEY_BATTERY_RING_STROKE to values.batteryRingStroke,
                Constants.KEY_BATTERY_PERCENT_TEXT_SIZE to values.batteryPercentTextSize,
                Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT to values.batteryPercentTextWeight,
                Constants.KEY_BATTERY_RING_TRACK to values.batteryRingTrack,
                Constants.KEY_BATTERY_RING_STYLE to values.batteryRingStyle,
                Constants.KEY_BATTERY_LOW_THRESHOLD to values.batteryLowThreshold,
                Constants.KEY_BATTERY_CHARGE_SWEEP to values.batteryChargeSweep,
                Constants.KEY_BATTERY_PERCENT_SHADOW to values.batteryPercentShadow,
                Constants.KEY_BATTERY_MUSIC_COLOR to values.batteryMusicColor,
                Constants.KEY_BATTERY_MUSIC_COLOR_CHARGING to values.batteryMusicColorCharging,
                Constants.KEY_BATTERY_RING_AOD to values.batteryRingAod,
                Constants.KEY_BATTERY_RING_AOD_STROKE to values.batteryRingAodStroke,
            )::get
        )
    }
}
