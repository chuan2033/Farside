package hook.HyperBackscreen.ui.search

import androidx.annotation.StringRes
import hook.HyperBackscreen.R
import hook.HyperBackscreen.ui.navigation.HomeRoute
import hook.HyperBackscreen.ui.navigation.HomeRoute.BatteryColor
import hook.HyperBackscreen.ui.navigation.HomeRoute.RearContent
import hook.HyperBackscreen.ui.navigation.HomeRoute.RearDesktop
import hook.HyperBackscreen.ui.navigation.HomeRoute.RearLyricDisplay
import hook.HyperBackscreen.ui.navigation.HomeRoute.RearScreenTiming
import hook.HyperBackscreen.ui.navigation.HomeRoute.RearWallpaper
import hook.HyperBackscreen.ui.navigation.HomeRoute.Settings
import hook.HyperBackscreen.ui.navigation.HomeRoute.Theme

/**
 * 功能页搜索能找到的设置项。[path] 是从主界面依次进入的页面（空表示就在功能页上），
 * 页面里对应的那一行用 `Modifier.searchAnchor(target)` 标出，跳转后滚动到它并高亮。
 *
 * [anchored] 为 false 的是整页入口，只打开页面。新增设置项时在这里登记，并给那一行加上锚点。
 */
internal enum class SearchTarget(
    val path: List<HomeRoute>,
    @get:StringRes val titleRes: Int,
    @get:StringRes val summaryRes: Int? = null,
    val anchored: Boolean = true,
) {
    ENABLE_18_PRO(emptyList(), R.string.home_enable_18_pro_features_title),

    REAR_SCREEN_TIMING(listOf(RearScreenTiming), R.string.rear_screen_timing_title, anchored = false),
    SCREEN_OFF_TIMEOUT(listOf(RearScreenTiming), R.string.rear_screen_off_timeout_title),
    KEEP_ON_IN_GAME(listOf(RearScreenTiming), R.string.keep_rear_screen_on_in_game_title),
    SCREEN_SCHEDULE(listOf(RearScreenTiming), R.string.rear_screen_schedule_title),
    DOUBLE_TAP_WAKE(listOf(RearScreenTiming), R.string.rear_double_tap_wake_section),
    DOUBLE_TAP_SLEEP(listOf(RearScreenTiming), R.string.rear_double_tap_sleep_section),

    REAR_WALLPAPER(listOf(RearWallpaper), R.string.rear_wallpaper_title, anchored = false),
    DISABLE_LONG_PRESS(listOf(RearWallpaper), R.string.home_disable_long_press_title),
    AUTO_WALLPAPER(listOf(RearWallpaper), R.string.auto_wallpaper_interval_title),
    REMOVE_WALLPAPER_LIMIT(listOf(RearWallpaper), R.string.home_remove_wallpaper_limit_title),
    FIX_APPLY(listOf(RearWallpaper), R.string.home_fix_apply_title),
    VIDEO_RESUME(listOf(RearWallpaper), R.string.rear_video_resume_title),
    VIDEO_UNLOCK_LIMITS(listOf(RearWallpaper), R.string.rear_video_unlock_limits_title, R.string.rear_video_unlock_limits_summary),
    VIDEO_KEEP_AUDIO(listOf(RearWallpaper), R.string.rear_video_keep_audio_title, R.string.rear_video_keep_audio_summary),

    REAR_CONTENT(listOf(RearContent), R.string.rear_content_title, R.string.rear_content_summary, anchored = false),
    REMOVE_APP_CARD_LIMIT(listOf(RearContent), R.string.home_remove_app_card_limit_title),
    DISABLE_REAR_COVER(listOf(RearContent), R.string.config_disable_rear_cover_title),
    FACE_ENROLLMENT_COMPAT(listOf(RearContent), R.string.face_enrollment_compat_title, R.string.face_enrollment_compat_summary),
    MUSIC_CARD(listOf(RearContent), R.string.rear_music_card_title, R.string.rear_music_card_summary),
    MUSIC_CARD_COVER_COLOR(listOf(RearContent), R.string.rear_music_card_cover_color_title, R.string.rear_music_card_cover_color_summary),
    MUSIC_CARD_PROGRESS(listOf(RearContent), R.string.rear_music_card_progress_title, R.string.rear_music_card_progress_summary),
    MUSIC_WHITELIST(listOf(RearContent), R.string.music_widget_whitelist_title),
    REAR_LYRIC(listOf(RearContent), R.string.rear_lyric_title, R.string.rear_lyric_summary),
    LYRIC_SOURCE(listOf(RearContent), R.string.rear_lyric_source_title),
    LYRIC_IN_AOD(listOf(RearContent), R.string.rear_lyric_in_aod_title, R.string.rear_lyric_in_aod_summary),
    LIVE_UPDATE(listOf(RearContent), R.string.rear_live_update_title),
    REAR_WIDGETS(listOf(RearContent), R.string.rear_widgets_title),

    LYRIC_DISPLAY(listOf(RearContent, RearLyricDisplay), R.string.rear_lyric_display_title, R.string.rear_lyric_display_summary, anchored = false),
    LYRIC_SUBTITLE(listOf(RearContent, RearLyricDisplay), R.string.rear_lyric_subtitle_title, R.string.rear_lyric_subtitle_auto_summary),
    LYRIC_SIZE(listOf(RearContent, RearLyricDisplay), R.string.rear_lyric_size_title),
    LYRIC_ALIGN(listOf(RearContent, RearLyricDisplay), R.string.rear_lyric_align_title),
    LYRIC_EMPTY(listOf(RearContent, RearLyricDisplay), R.string.rear_lyric_empty_title),
    LYRIC_APPS(listOf(RearContent, RearLyricDisplay), R.string.rear_lyric_apps_choose, R.string.rear_lyric_offset_title),

    REAR_DESKTOP(listOf(RearDesktop), R.string.rear_apps_title, R.string.rear_apps_summary, anchored = false),
    DESKTOP_DENSITY(listOf(RearDesktop), R.string.rear_desktop_density_title, R.string.rear_desktop_density_summary),
    CAST_DENSITY(listOf(RearDesktop), R.string.rear_cast_density_title, R.string.rear_cast_density_summary),
    AVOID_CAMERA(listOf(RearDesktop), R.string.rear_avoid_camera_title, R.string.rear_avoid_camera_summary),
    DISPLAY_RESET(listOf(RearDesktop), R.string.rear_display_reset_title, R.string.rear_display_reset_summary),
    REAR_CAST(listOf(RearDesktop), R.string.rear_cast_title, R.string.rear_cast_tile_usage_summary),
    CAST_SLEEP_MAIN(listOf(RearDesktop), R.string.rear_cast_sleep_main_title, R.string.rear_cast_sleep_main_summary),
    REAR_RECORD(listOf(RearDesktop), R.string.rear_record_title),
    REAR_RECORD_SHELL(listOf(RearDesktop), R.string.rear_record_shell_title, R.string.rear_record_shell_summary),

    BATTERY_RING(listOf(BatteryColor), R.string.function_battery_color_title, anchored = false),

    MODULE_ENTRY(listOf(Settings), R.string.config_module_entry_title),
    APP_CARD_ENTRY(listOf(Settings), R.string.config_enable_app_card_title, R.string.config_enable_app_card_summary),
    HIDE_LAUNCHER_ICON(listOf(Settings), R.string.config_hide_launcher_icon),
    LANGUAGE(listOf(Settings), R.string.config_language_title),
    BACKUP(listOf(Settings), R.string.config_backup_action_title),
    RESTORE(listOf(Settings), R.string.config_restore_action_title, R.string.config_restore_action_summary),

    THEME(listOf(Settings, Theme), R.string.theme_title, anchored = false),
    MONET(listOf(Settings, Theme), R.string.theme_monet_title, R.string.theme_monet_summary),
    KEY_COLOR(listOf(Settings, Theme), R.string.theme_key_color_title),
    TOP_BAR_BLUR(listOf(Settings, Theme), R.string.theme_top_bar_blur_title, R.string.theme_top_bar_blur_summary),
    BOTTOM_BAR_STYLE(listOf(Settings, Theme), R.string.config_bottom_bar_style_title),
    BOTTOM_BAR_BLUR(listOf(Settings, Theme), R.string.config_bottom_bar_blur_title),
    FUNCTION_COUNT(listOf(Settings, Theme), R.string.config_show_function_count_title, R.string.config_show_function_count_summary),
    SWIPE_BACK(listOf(Settings, Theme), R.string.theme_swipe_back_title, R.string.theme_swipe_back_summary),
    PAGE_SCALE(listOf(Settings, Theme), R.string.theme_page_scale_title, R.string.theme_page_scale_summary);

    /** 这一项所在的页面；就在功能页上时是 [HomeRoute.Main]。 */
    val page: HomeRoute get() = path.lastOrNull() ?: HomeRoute.Main

    /**
     * 这一行只在某个开关打开时出现（音乐卡片、歌词、Monet 开关下的子选项）：找不到它时改为高亮这个开关。
     */
    val fallback: SearchTarget?
        get() = when (this) {
            MUSIC_CARD_COVER_COLOR, MUSIC_CARD_PROGRESS -> MUSIC_CARD
            LYRIC_SOURCE, LYRIC_IN_AOD -> REAR_LYRIC
            KEY_COLOR -> MONET
            else -> null
        }

    companion object {
        /** 路径里每一页的标题，用来显示「背屏内容 › 歌词显示」。 */
        @StringRes
        fun pageTitleRes(route: HomeRoute): Int? = when (route) {
            RearScreenTiming -> R.string.rear_screen_timing_title
            RearWallpaper -> R.string.rear_wallpaper_title
            RearContent -> R.string.rear_content_title
            RearLyricDisplay -> R.string.rear_lyric_display_title
            RearDesktop -> R.string.rear_apps_title
            BatteryColor -> R.string.function_battery_color_title
            Settings -> R.string.settings_title
            Theme -> R.string.theme_title
            else -> null
        }
    }
}
