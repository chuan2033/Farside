package hook.HyperBackscreen.bridge;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import hook.HyperBackscreen.common.AutoWallpaperRotationPolicy;
import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.common.PackageListCodec;
import hook.HyperBackscreen.common.RearDesktopAppList;
import hook.HyperBackscreen.common.RearDesktopPolicy;
import hook.HyperBackscreen.common.RearScreenSchedule;
import hook.HyperBackscreen.common.RearWidgetList;
import hook.HyperBackscreen.lyric.LyricAppSetting;
import hook.HyperBackscreen.lyric.LyricAppSettings;
import hook.HyperBackscreen.lyric.LyricSourceMode;
import hook.HyperBackscreen.lyric.LyricStyle;
import hook.HyperBackscreen.rearmusic.RearMusicCardColor;

/**
 * 全部偏好键的登记表。待同步值补交、服务就绪时的同步、配置备份与恢复、界面监听和反馈诊断
 * 都遍历这张表，新增偏好只在这里登记一次。
 *
 * <p>{@code Constants} 里每个 {@code KEY_*} 都要出现在 {@link #SPECS} 或 {@link #APP_STATE_KEYS}，
 * 由 {@code PrefRegistryTest} 检查。
 */
final class PrefRegistry {

    /** 服务就绪时本地与远程之间的同步方式。 */
    enum Sync {
        /** 远程有值时以远程为准；远程没有时迁移本地值；两边都没有时写入默认值。 */
        FILL_DEFAULT,
        /** 与上面相同，但两边都没有时不写默认值，由读取方处理。 */
        SAVED_ONLY,
        /** 人脸兼容：新键没写过时沿用旧开关的值，见 {@link PreferenceSync}。 */
        FACE_ENROLLMENT,
        /** 只在模块 App 本地使用，不进远程偏好。 */
        LOCAL,
    }

    static final class Spec {
        @NonNull final String key;
        /** 只会是 Boolean 或 String，同时决定偏好的类型。 */
        @NonNull final Object defaultValue;
        @NonNull final Sync sync;
        /** 恢复备份时的取值校验，返回 null 表示跳过；布尔偏好没有。 */
        @Nullable final UnaryOperator<String> normalizer;
        boolean backedUp = true;
        boolean observed;
        boolean panelWritable;
        boolean privateValue;

        private Spec(@NonNull String key, @NonNull Object defaultValue, @NonNull Sync sync,
                     @Nullable UnaryOperator<String> normalizer) {
            this.key = key;
            this.defaultValue = defaultValue;
            this.sync = sync;
            this.normalizer = normalizer;
        }

        /** 不进配置备份：一次性请求与只读的历史键。 */
        private Spec notBackedUp() {
            backedUp = false;
            return this;
        }

        /** 收进 {@link ModulePreferencesSnapshot}，变化时刷新主界面。 */
        private Spec observed() {
            observed = true;
            return this;
        }

        /** 背屏快捷面板可以直接改的开关。 */
        private Spec panelWritable() {
            panelWritable = true;
            return this;
        }

        /** 含有使用记录，反馈诊断里只写长度。 */
        private Spec privateValue() {
            privateValue = true;
            return this;
        }

        boolean isBoolean() {
            return defaultValue instanceof Boolean;
        }
    }

    /** 模块 App 的内部状态：由各自的功能读写，不同步、不备份、不进诊断。 */
    static final Set<String> APP_STATE_KEYS = Set.of(
            Constants.KEY_AEGIS_DEVICE_ID,
            Constants.KEY_AEGIS_PENDING_INSTALL,
            Constants.KEY_NOTICE_READ_MARKS,
            Constants.KEY_NOTICE_MUTED_IDS,
            Constants.KEY_NOTICE_LAST_DIALOG_AT);

    /** 顺序就是同步与备份的顺序。 */
    static final List<Spec> SPECS;
    private static final Map<String, Spec> BY_KEY = new LinkedHashMap<>();
    /** 主界面监听的键。 */
    static final Set<String> OBSERVED_KEYS;

    static {
        List<Spec> specs = new ArrayList<>();

        // 编号排在请求前面：宿主看到请求时已经能读到新编号。
        specs.add(text(Constants.KEY_APP_CARD_INSTALL_REQUEST_ID, "", Sync.SAVED_ONLY, null).notBackedUp());
        specs.add(toggle(Constants.KEY_APP_CARD_INSTALL_REQUEST, false).notBackedUp());

        specs.add(toggle(Constants.KEY_ENABLE_18_PRO_FEATURES,
                PrefsBridge.DEFAULT_ENABLE_18_PRO_FEATURES).observed());
        specs.add(toggle(Constants.KEY_ENABLE_APP_CARD, PrefsBridge.DEFAULT_ENABLE_APP_CARD).observed());
        specs.add(toggle(Constants.KEY_DISABLE_LONG_PRESS_EDIT,
                PrefsBridge.DEFAULT_DISABLE_LONG_PRESS_EDIT).observed().panelWritable());
        specs.add(toggle(Constants.KEY_REMOVE_WALLPAPER_LIMIT,
                PrefsBridge.DEFAULT_REMOVE_WALLPAPER_LIMIT).observed().panelWritable());
        specs.add(toggle(Constants.KEY_REMOVE_APP_CARD_LIMIT,
                PrefsBridge.DEFAULT_REMOVE_APP_CARD_LIMIT).observed().panelWritable());
        specs.add(toggle(Constants.KEY_ENABLE_BATTERY_RING,
                PrefsBridge.DEFAULT_ENABLE_BATTERY_RING).observed().panelWritable());
        specs.add(toggle(Constants.KEY_FIX_REAR_SCREEN_APPLY,
                PrefsBridge.DEFAULT_FIX_REAR_SCREEN_APPLY).observed());
        specs.add(new Spec(Constants.KEY_FACE_ENROLLMENT_COMPAT,
                PrefsBridge.DEFAULT_FACE_ENROLLMENT_COMPAT, Sync.FACE_ENROLLMENT, null).observed());
        specs.add(toggle(Constants.KEY_KEEP_REAR_SCREEN_ON_IN_GAME,
                PrefsBridge.DEFAULT_KEEP_REAR_SCREEN_ON_IN_GAME).observed());
        specs.add(toggle(Constants.KEY_REAR_SCREEN_SCHEDULE_ENABLED,
                PrefsBridge.DEFAULT_REAR_SCREEN_SCHEDULE_ENABLED).observed());
        specs.add(toggle(Constants.KEY_DISABLE_REAR_SCREEN_COVER,
                PrefsBridge.DEFAULT_DISABLE_REAR_SCREEN_COVER).observed());
        specs.add(toggle(Constants.KEY_DISABLE_DOUBLE_TAP_WAKE,
                PrefsBridge.DEFAULT_DISABLE_DOUBLE_TAP_WAKE).observed());
        specs.add(toggle(Constants.KEY_THEME_SETTINGS_SHORTCUT,
                PrefsBridge.DEFAULT_THEME_SETTINGS_SHORTCUT).observed());
        specs.add(toggle(Constants.KEY_REAR_VIDEO_RESUME, PrefsBridge.DEFAULT_REAR_VIDEO_RESUME).observed());
        specs.add(toggle(Constants.KEY_REAR_VIDEO_UNLOCK_LIMITS,
                PrefsBridge.DEFAULT_REAR_VIDEO_UNLOCK_LIMITS).observed());
        specs.add(toggle(Constants.KEY_REAR_VIDEO_KEEP_AUDIO,
                PrefsBridge.DEFAULT_REAR_VIDEO_KEEP_AUDIO).observed());
        specs.add(toggle(Constants.KEY_ENABLE_REAR_LYRIC,
                PrefsBridge.DEFAULT_ENABLE_REAR_LYRIC).observed().panelWritable());
        specs.add(toggle(Constants.KEY_REAR_LYRIC_IN_AOD,
                PrefsBridge.DEFAULT_REAR_LYRIC_IN_AOD).observed().panelWritable());
        specs.add(toggle(Constants.KEY_REAR_MUSIC_CARD, PrefsBridge.DEFAULT_REAR_MUSIC_CARD).observed());
        specs.add(toggle(Constants.KEY_REAR_MUSIC_CARD_PROGRESS,
                PrefsBridge.DEFAULT_REAR_MUSIC_CARD_PROGRESS).observed());
        specs.add(toggle(Constants.KEY_REAR_CAST_DENSITY, PrefsBridge.DEFAULT_REAR_CAST_DENSITY));
        specs.add(toggle(Constants.KEY_REAR_CAST_SLEEP_MAIN, PrefsBridge.DEFAULT_REAR_CAST_SLEEP_MAIN));
        specs.add(toggle(Constants.KEY_REAR_AVOID_CAMERA, PrefsBridge.DEFAULT_REAR_AVOID_CAMERA));
        specs.add(localToggle(Constants.KEY_CHECK_UPDATES, PrefsBridge.DEFAULT_CHECK_UPDATES));
        specs.add(localToggle(Constants.KEY_FLOATING_NAV_BAR, PrefsBridge.DEFAULT_FLOATING_NAV_BAR));
        specs.add(localToggle(Constants.KEY_LIQUID_GLASS, PrefsBridge.DEFAULT_LIQUID_GLASS));
        specs.add(localToggle(Constants.KEY_BOTTOM_BAR_BLUR, PrefsBridge.DEFAULT_BOTTOM_BAR_BLUR));
        specs.add(localToggle(Constants.KEY_SHOW_FUNCTION_COUNT, PrefsBridge.DEFAULT_SHOW_FUNCTION_COUNT));
        specs.add(localToggle(Constants.KEY_REAR_RECORD_SHELL, PrefsBridge.DEFAULT_REAR_RECORD_SHELL));

        for (String key : new String[]{
                Constants.KEY_BATTERY_COLOR_IDLE,
                Constants.KEY_BATTERY_COLOR_CHARGING,
                Constants.KEY_BATTERY_COLOR_LOW,
                Constants.KEY_BATTERY_PERCENT_COLOR_IDLE,
                Constants.KEY_BATTERY_PERCENT_COLOR_CHARGING,
                Constants.KEY_BATTERY_PERCENT_COLOR_LOW}) {
            specs.add(text(key, PrefsBridge.DEFAULT_BATTERY_COLOR,
                    matching("(#?([0-9a-fA-F]{6}|[0-9a-fA-F]{8}))?")).observed());
        }
        specs.add(text(Constants.KEY_BATTERY_PERCENT_POSITION, PrefsBridge.DEFAULT_BATTERY_PERCENT_POSITION,
                oneOf("off", "left", "right")).observed());
        specs.add(text(Constants.KEY_REAR_LYRIC_SOURCE, PrefsBridge.DEFAULT_REAR_LYRIC_SOURCE,
                value -> LyricSourceMode.fromPref(value).getPrefValue().equals(value) ? value : null).observed());
        specs.add(text(Constants.KEY_REAR_LYRIC_STYLE, PrefsBridge.DEFAULT_REAR_LYRIC_STYLE,
                PrefRegistry::normalizeLyricStyle).observed());
        specs.add(text(Constants.KEY_REAR_LYRIC_APPS, PrefsBridge.DEFAULT_REAR_LYRIC_APPS,
                PrefRegistry::normalizeLyricApps).observed());
        specs.add(text(Constants.KEY_REAR_MUSIC_CARD_COLOR, PrefsBridge.DEFAULT_REAR_MUSIC_CARD_COLOR,
                value -> RearMusicCardColor.fromPref(value).getPrefValue().equals(value) ? value : null).observed());
        // 历史键：只在两个分侧键都没写过时读一次。
        specs.add(text(Constants.KEY_BATTERY_PERCENT_OFFSET_X, PrefsBridge.DEFAULT_BATTERY_PERCENT_OFFSET_X,
                null).notBackedUp().observed());
        // 空串表示「该侧没调过」，是合法值。
        specs.add(text(Constants.KEY_BATTERY_PERCENT_OFFSET_X_LEFT, PrefsBridge.DEFAULT_BATTERY_PERCENT_OFFSET_X,
                matching("(-?\\d{1,4})?")).observed());
        specs.add(text(Constants.KEY_BATTERY_PERCENT_OFFSET_X_RIGHT, PrefsBridge.DEFAULT_BATTERY_PERCENT_OFFSET_X,
                matching("(-?\\d{1,4})?")).observed());
        specs.add(number(Constants.KEY_BATTERY_PERCENT_OFFSET_Y, PrefsBridge.DEFAULT_BATTERY_PERCENT_OFFSET_Y));
        specs.add(number(Constants.KEY_BATTERY_RING_SCALE, PrefsBridge.DEFAULT_BATTERY_RING_SCALE));
        specs.add(number(Constants.KEY_BATTERY_RING_STROKE, PrefsBridge.DEFAULT_BATTERY_RING_STROKE));
        specs.add(number(Constants.KEY_BATTERY_PERCENT_TEXT_SIZE, PrefsBridge.DEFAULT_BATTERY_PERCENT_TEXT_SIZE));
        specs.add(number(Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT,
                PrefsBridge.DEFAULT_BATTERY_PERCENT_TEXT_WEIGHT));
        specs.add(text(Constants.KEY_BATTERY_RING_TRACK, PrefsBridge.DEFAULT_BATTERY_RING_TRACK,
                oneOf("0", "1")).observed());
        specs.add(text(Constants.KEY_BATTERY_RING_STYLE, PrefsBridge.DEFAULT_BATTERY_RING_STYLE,
                oneOf("contour", "twin")).observed());
        specs.add(number(Constants.KEY_BATTERY_LOW_THRESHOLD, PrefsBridge.DEFAULT_BATTERY_LOW_THRESHOLD));
        specs.add(text(Constants.KEY_BATTERY_CHARGE_SWEEP, PrefsBridge.DEFAULT_BATTERY_CHARGE_SWEEP,
                oneOf("0", "1")).observed());
        specs.add(text(Constants.KEY_BATTERY_PERCENT_SHADOW, PrefsBridge.DEFAULT_BATTERY_PERCENT_SHADOW,
                oneOf("0", "1")).observed());
        // 关 / 鲜艳色 / 小米取色，见 BatteryMusicColor。
        specs.add(text(Constants.KEY_BATTERY_MUSIC_COLOR, PrefsBridge.DEFAULT_BATTERY_MUSIC_COLOR,
                oneOf("0", "1", "2")).observed());
        specs.add(text(Constants.KEY_BATTERY_MUSIC_COLOR_CHARGING,
                PrefsBridge.DEFAULT_BATTERY_MUSIC_COLOR_CHARGING, oneOf("0", "1")).observed());
        specs.add(text(Constants.KEY_BATTERY_RING_AOD, PrefsBridge.DEFAULT_BATTERY_RING_AOD,
                oneOf("0", "1")).observed());
        specs.add(number(Constants.KEY_BATTERY_RING_AOD_STROKE, PrefsBridge.DEFAULT_BATTERY_RING_AOD_STROKE));
        specs.add(text(Constants.KEY_AUTO_WALLPAPER_INTERVAL_MINUTES,
                PrefsBridge.DEFAULT_AUTO_WALLPAPER_INTERVAL_MINUTES,
                value -> PrefsBridge.normalizePanelStringValue(
                        Constants.KEY_AUTO_WALLPAPER_INTERVAL_MINUTES, value)).observed());
        specs.add(text(Constants.KEY_AUTO_WALLPAPER_ORDER, PrefsBridge.DEFAULT_AUTO_WALLPAPER_ORDER,
                AutoWallpaperRotationPolicy::normalizeOrder).observed());
        specs.add(text(Constants.KEY_REAR_SCREEN_OFF_TIMEOUT, PrefsBridge.DEFAULT_REAR_SCREEN_OFF_TIMEOUT,
                value -> PrefsBridge.normalizePanelStringValue(
                        Constants.KEY_REAR_SCREEN_OFF_TIMEOUT, value)).observed());
        specs.add(text(Constants.KEY_SETTINGS_ENTRY, PrefsBridge.DEFAULT_SETTINGS_ENTRY,
                value -> PrefsBridge.normalizeSettingsEntry(value).equals(value) ? value : null).observed());
        specs.add(localText(Constants.KEY_BOTTOM_BAR_STYLE, PrefsBridge.DEFAULT_BOTTOM_BAR_STYLE,
                oneOf("standard", "floating", "liquid", "glass")));
        specs.add(text(Constants.KEY_REAR_DESKTOP_DENSITY, String.valueOf(RearDesktopPolicy.DEFAULT_DENSITY),
                Sync.SAVED_ONLY, RearDesktopPolicy::normalizeDensity));
        specs.add(text(Constants.KEY_REAR_SCREEN_SCHEDULE_START, PrefsBridge.DEFAULT_REAR_SCREEN_SCHEDULE_START,
                PrefRegistry::normalizeTime).observed());
        specs.add(text(Constants.KEY_REAR_SCREEN_SCHEDULE_END, PrefsBridge.DEFAULT_REAR_SCREEN_SCHEDULE_END,
                PrefRegistry::normalizeTime).observed());
        specs.add(text(Constants.KEY_REAR_SCREEN_SCHEDULE_MODE, PrefsBridge.DEFAULT_REAR_SCREEN_SCHEDULE_MODE,
                PrefsBridge::normalizeRearScreenScheduleMode).observed());
        specs.add(packages(Constants.KEY_DOUBLE_TAP_WAKE_DISABLED_PACKAGES,
                PrefsBridge.DEFAULT_DOUBLE_TAP_WAKE_DISABLED_PACKAGES));
        specs.add(packages(Constants.KEY_DOUBLE_TAP_SLEEP_DISABLED_PACKAGES,
                PrefsBridge.DEFAULT_DOUBLE_TAP_SLEEP_DISABLED_PACKAGES));
        specs.add(packages(Constants.KEY_MUSIC_WIDGET_WHITELIST_PACKAGES,
                PrefsBridge.DEFAULT_MUSIC_WIDGET_WHITELIST_PACKAGES));
        specs.add(text(Constants.KEY_REAR_APP_WIDGETS, PrefsBridge.DEFAULT_REAR_APP_WIDGETS,
                value -> RearWidgetList.encode(RearWidgetList.parse(value))).observed());
        specs.add(desktopApps(Constants.KEY_REAR_DESKTOP_FAVORITES, RearDesktopAppList.MAX_FAVORITES));
        specs.add(desktopApps(Constants.KEY_REAR_DESKTOP_RECENTS, RearDesktopAppList.MAX_RECENTS));
        specs.add(localText(Constants.KEY_REAR_RECORD_SHELL_STYLE, PrefsBridge.DEFAULT_REAR_RECORD_SHELL_STYLE,
                oneOf("full", "half")));
        // 空串表示跟随本机背壳颜色；颜色代码是两位大写字母，不认识的代码读取时回退到本机颜色。
        specs.add(localText(Constants.KEY_REAR_RECORD_SHELL_COLOR, PrefsBridge.DEFAULT_REAR_RECORD_SHELL_COLOR,
                matching("([A-Z]{2})?")));

        Set<String> observed = new LinkedHashSet<>();
        for (Spec spec : specs) {
            if (BY_KEY.put(spec.key, spec) != null) {
                throw new IllegalStateException("Duplicate preference key: " + spec.key);
            }
            if (spec.observed) observed.add(spec.key);
        }
        SPECS = Collections.unmodifiableList(specs);
        OBSERVED_KEYS = Collections.unmodifiableSet(observed);
    }

    private PrefRegistry() {
    }

    @Nullable
    static Spec find(@Nullable String key) {
        return key == null ? null : BY_KEY.get(key);
    }

    /** 登记过的布尔默认值；键没登记或类型不符属于代码错误，直接抛出。 */
    static boolean defaultBoolean(@NonNull String key) {
        return (Boolean) require(key).defaultValue;
    }

    @NonNull
    static String defaultString(@NonNull String key) {
        return (String) require(key).defaultValue;
    }

    /** 恢复备份时的取值校验：去掉首尾空白后按登记的规则规范化，非法值返回 null。 */
    @Nullable
    static String normalizeBackup(@NonNull String key, @Nullable String raw) {
        Spec spec = find(key);
        if (raw == null || spec == null || !spec.backedUp || spec.normalizer == null) return null;
        return spec.normalizer.apply(raw.trim());
    }

    @NonNull
    private static Spec require(@NonNull String key) {
        Spec spec = BY_KEY.get(key);
        if (spec == null) throw new IllegalArgumentException("Unregistered preference key: " + key);
        return spec;
    }

    private static Spec toggle(String key, boolean defaultValue) {
        return new Spec(key, defaultValue, Sync.FILL_DEFAULT, null);
    }

    private static Spec localToggle(String key, boolean defaultValue) {
        return new Spec(key, defaultValue, Sync.LOCAL, null);
    }

    private static Spec text(String key, String defaultValue, UnaryOperator<String> normalizer) {
        return text(key, defaultValue, Sync.FILL_DEFAULT, normalizer);
    }

    private static Spec text(String key, String defaultValue, Sync sync, UnaryOperator<String> normalizer) {
        return new Spec(key, defaultValue, sync, normalizer);
    }

    private static Spec localText(String key, String defaultValue, UnaryOperator<String> normalizer) {
        return new Spec(key, defaultValue, Sync.LOCAL, normalizer);
    }

    /** 电量环的数值项：读取时会再限制到各自区间，这里只挡掉非数字。 */
    private static Spec number(String key, String defaultValue) {
        return text(key, defaultValue, matching("-?\\d{1,4}")).observed();
    }

    /** 包名列表：按同一套编码重新规范化，非法项直接丢掉。 */
    private static Spec packages(String key, String defaultValue) {
        return text(key, defaultValue, value -> PackageListCodec.encode(PackageListCodec.parse(value))).observed();
    }

    private static Spec desktopApps(String key, int limit) {
        return text(key, PrefsBridge.DEFAULT_REAR_DESKTOP_APPS,
                value -> RearDesktopAppList.encode(RearDesktopAppList.parse(value, limit), limit)).privateValue();
    }

    private static UnaryOperator<String> matching(String regex) {
        return value -> value.matches(regex) ? value : null;
    }

    private static UnaryOperator<String> oneOf(String... values) {
        Set<String> allowed = Set.of(values);
        return value -> allowed.contains(value) ? value : null;
    }

    /** 读出来再写回去：未知字段丢掉、越界值限制到范围内；整段读不出来时不恢复这一项。 */
    @Nullable
    private static String normalizeLyricStyle(@NonNull String value) {
        LyricStyle style = LyricStyle.decodeOrNull(value);
        return style == null ? null : LyricStyle.encode(style);
    }

    @Nullable
    private static String normalizeLyricApps(@NonNull String value) {
        Map<String, LyricAppSetting> apps = LyricAppSettings.decodeOrNull(value);
        return apps == null ? null : LyricAppSettings.encode(apps);
    }

    @Nullable
    private static String normalizeTime(@NonNull String value) {
        return value.matches("\\d{1,2}:\\d{2}") ? RearScreenSchedule.normalize(value, value) : null;
    }
}
