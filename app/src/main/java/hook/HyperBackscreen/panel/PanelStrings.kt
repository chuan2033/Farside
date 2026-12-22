package hook.HyperBackscreen.panel

import android.content.Context
import hook.HyperBackscreen.R
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RearCastPolicy

/**
 * 面板的文案。优先读模块自己的字符串资源；模块被替换后旧进程不能用新 APK 的资源编号，
 * 此时 [allowModuleResources] 传 false，按系统语言使用内置的中英文。
 */
internal class PanelStrings(context: Context, allowModuleResources: Boolean) {
    private val chinese = context.resources.configuration.locales[0]?.language == "zh"
    private val moduleContext = if (allowModuleResources) try {
        context.createPackageContext(Constants.MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
            .createConfigurationContext(context.resources.configuration)
    } catch (_: Throwable) {
        null
    } else null

    private fun get(id: Int, zh: String, en: String): String = try {
        moduleContext?.getString(id) ?: if (chinese) zh else en
    } catch (_: Throwable) {
        if (chinese) zh else en
    }

    /** 枚举取值的显示文字（与主 App 同一份字符串资源）。 */
    fun label(id: Int, fallback: String): String = try {
        moduleContext?.getString(id) ?: fallback
    } catch (_: Throwable) {
        fallback
    }

    fun customIntervalLabel(minutes: Int): String = try {
        moduleContext?.getString(R.string.auto_wallpaper_interval_custom_value, minutes)
            ?: if (chinese) "自定义 · $minutes 分钟" else "Custom · $minutes minutes"
    } catch (_: Throwable) {
        if (chinese) "自定义 · $minutes 分钟" else "Custom · $minutes minutes"
    }

    val restartRequired = get(R.string.panel_restart_required, "请重启背屏作用域", "Please restart the rear screen scope")
    val saveFailed = get(R.string.panel_save_failed, "保存失败，请在主应用中修改", "Save failed, change it in the app")
    val longPressTitle = get(R.string.panel_tile_long_press, "长按换壁纸", "Long-press switch")
    val longPressOn = get(R.string.panel_tile_long_press_on, "已禁用", "Disabled")
    val longPressOff = get(R.string.panel_tile_long_press_off, "原厂行为", "Stock")
    val wallpaperLimitTitle = get(R.string.panel_tile_wallpaper_limit, "壁纸数量上限", "Wallpaper limit")
    val wallpaperLimitOn = get(R.string.panel_tile_wallpaper_limit_on, "已移除", "Removed")
    val wallpaperLimitOff = get(R.string.panel_tile_wallpaper_limit_off, "最多 15 张", "Up to 15")
    val batteryRingTitle = get(R.string.panel_tile_battery, "背屏电量", "Battery ring")
    val batteryRingOn = get(R.string.panel_tile_battery_on, "显示", "Shown")
    val batteryRingOff = get(R.string.panel_tile_battery_off, "隐藏", "Hidden")
    val ringStyleTitle = get(R.string.panel_tile_ring_style, "电量环样式", "Ring style")
    val offTimeoutTitle = get(R.string.panel_tile_off_timeout, "息屏时间", "Screen timeout")
    val autoWallpaperTitle = get(R.string.panel_tile_auto_wallpaper, "定时换壁纸", "Auto wallpaper")
    val appCardLimitTitle = get(R.string.panel_tile_app_card_limit, "应用卡数量上限", "App card limit")
    val appCardLimitOn = get(R.string.panel_tile_app_card_limit_on, "已移除", "Removed")
    val appCardLimitOff = get(R.string.panel_tile_app_card_limit_off, "原厂限制", "Stock")
    val rearLyricTitle = get(R.string.panel_tile_rear_lyric, "实时歌词", "Live lyrics")
    val rearLyricOn = get(R.string.panel_tile_rear_lyric_on, "显示", "Shown")
    val rearLyricOff = get(R.string.panel_tile_rear_lyric_off, "关闭", "Off")
    val lyricInAodTitle = get(R.string.panel_tile_lyric_in_aod, "息屏歌词", "Lyrics in AOD")
    val lyricInAodOn = get(R.string.panel_tile_lyric_in_aod_on, "显示", "Shown")
    val lyricInAodOff = get(R.string.panel_tile_lyric_in_aod_off, "隐藏", "Hidden")
    val castTitle = get(R.string.panel_tile_rear_cast, "投放", "Cast")
    val castToRear = get(R.string.panel_tile_rear_cast_to_rear, "切到背屏", "To rear")
    val castToMain = get(R.string.panel_tile_rear_cast_to_main, "拉回主屏", "Back to main")
    val tabApps = get(R.string.panel_tab_apps, "应用", "Apps")
    val tabSettings = get(R.string.panel_tab_settings, "设置", "Settings")
    val systemSettingsTitle = get(R.string.panel_section_system_settings, "系统设置", "System settings")
    val moduleSettingsTitle = get(R.string.panel_section_module_settings, "模块设置", "Module settings")
    val appsEmpty = get(R.string.panel_apps_empty, "没有应用", "No apps")
    val appsFavorites = get(R.string.panel_apps_favorites, "常用应用", "Favorites")
    val appsRecents = get(R.string.panel_apps_recents, "最近从背屏打开", "Recently opened on rear")
    val appsMainRecents = get(R.string.panel_apps_main_recents, "主屏最近使用", "Recent on main screen")
    val appsMainRecentHint = get(R.string.panel_apps_main_recent_hint, "移到背屏继续使用", "Continue on the rear screen")
    val appsAll = get(R.string.panel_apps_all, "全部应用 · 长按置顶", "All apps · hold to pin")
    val appsPinHint = get(R.string.panel_apps_pin_hint, "长按置顶", "Hold to pin")
    val appsUnpinHint = get(R.string.panel_apps_unpin_hint, "长按取消置顶", "Hold to unpin")
    val appsPinned = get(R.string.panel_apps_pinned, "已置顶", "Pinned")
    val appsUnpinned = get(R.string.panel_apps_unpinned, "已取消置顶", "Unpinned")
    val appsPinLimit = get(R.string.panel_apps_pin_limit, "最多置顶 8 个应用", "Pin up to 8 apps")
    val wifiTitle = get(R.string.panel_tile_wifi, "Wi-Fi", "Wi-Fi")
    val mobileDataTitle = get(R.string.panel_tile_mobile_data, "移动数据", "Mobile data")
    val networkOn = get(R.string.panel_network_on, "已开启", "On")
    val networkOff = get(R.string.panel_network_off, "已关闭", "Off")
    val networkChecking = get(R.string.panel_network_checking, "正在读取", "Checking")
    val networkUnavailable = get(R.string.panel_network_unavailable, "不可用", "Unavailable")
    val networkFailed = get(R.string.panel_network_failed, "网络开关切换失败", "Network toggle failed")

    /** 投放失败的原因（与控制中心磁贴共用同一组字符串）。 */
    fun castMessage(outcome: RearCastPolicy.Outcome): String = when (outcome) {
        RearCastPolicy.Outcome.NO_APP_ON_MAIN ->
            get(R.string.rear_cast_no_app_on_main, "主屏上没有可投放的应用", "No app on the main screen to cast")
        RearCastPolicy.Outcome.NO_APP_ON_REAR ->
            get(R.string.rear_cast_no_app_on_rear, "背屏上没有投放的应用", "No cast app on the rear screen")
        RearCastPolicy.Outcome.API_UNAVAILABLE ->
            get(R.string.rear_cast_api_unavailable, "系统接口不可用", "System API unavailable")
        RearCastPolicy.Outcome.NOT_ACTIVE ->
            get(R.string.rear_cast_not_active, "未生效，请重启手机", "Not active, reboot the phone")
        RearCastPolicy.Outcome.TIMEOUT ->
            get(R.string.rear_cast_timeout, "系统无响应，请稍后再试", "System did not respond, try again")
        RearCastPolicy.Outcome.LOCKED ->
            get(R.string.rear_cast_locked, "请先解锁手机", "Unlock the phone first")
        RearCastPolicy.Outcome.DENIED ->
            get(R.string.rear_cast_denied, "请求被系统拒绝", "Request rejected by the system")
        else -> get(R.string.rear_cast_move_failed, "移动失败", "Move failed")
    }
}
