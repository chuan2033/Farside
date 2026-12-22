package hook.HyperBackscreen.bridge;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.function.BiConsumer;

import hook.HyperBackscreen.bridge.PrefRegistry.Spec;
import hook.HyperBackscreen.bridge.PrefRegistry.Sync;
import hook.HyperBackscreen.common.Constants;

/**
 * 模块服务就绪时让本地缓存与 LSPosed 远程偏好一致：先补交待同步值，再按登记的方式同步。
 * 逐键处理，一个键失败不影响其余键；补交失败的待同步值保留到下次。
 */
final class PreferenceSync {
    private PreferenceSync() {
    }

    /**
     * [onRearWidgetsFlushed] 在背屏小部件的待同步值补交成功后调用一次；
     * [onFailure] 收到同步失败的键与原因。
     */
    static void run(@NonNull SharedPreferences localPrefs,
                    @NonNull SharedPreferences remotePrefs,
                    @NonNull Runnable onRearWidgetsFlushed,
                    @NonNull BiConsumer<String, Throwable> onFailure) {
        dropOrphanInstallRequestId(localPrefs);
        String pendingWidgets = PrefsBridge.PENDING_UI_PREFIX + Constants.KEY_REAR_APP_WIDGETS;
        boolean widgetsWerePending = localPrefs.contains(pendingWidgets);
        for (Spec spec : PrefRegistry.SPECS) {
            if (spec.sync == Sync.LOCAL) continue;
            guarded(spec.key, onFailure, () -> flushPending(localPrefs, remotePrefs, spec));
        }
        if (widgetsWerePending && !localPrefs.contains(pendingWidgets)) onRearWidgetsFlushed.run();
        for (Spec spec : PrefRegistry.SPECS) {
            if (spec.sync == Sync.LOCAL) continue;
            guarded(spec.key, onFailure, () -> reconcile(localPrefs, remotePrefs, spec));
        }
    }

    private static void guarded(@NonNull String key,
                                @NonNull BiConsumer<String, Throwable> onFailure,
                                @NonNull Runnable action) {
        try {
            action.run();
        } catch (Throwable error) {
            onFailure.accept(key, error);
        }
    }

    /** 安装请求已提交过时，单独留下的待同步编号属于更早的请求，补交会让宿主再次插入卡片。 */
    private static void dropOrphanInstallRequestId(@NonNull SharedPreferences localPrefs) {
        String pendingId = PrefsBridge.PENDING_UI_PREFIX + Constants.KEY_APP_CARD_INSTALL_REQUEST_ID;
        String pendingRequest = PrefsBridge.PENDING_UI_PREFIX + Constants.KEY_APP_CARD_INSTALL_REQUEST;
        if (localPrefs.contains(pendingId) && !localPrefs.contains(pendingRequest)) {
            localPrefs.edit().remove(pendingId).commit();
        }
    }

    private static void flushPending(@NonNull SharedPreferences localPrefs,
                                     @NonNull SharedPreferences remotePrefs,
                                     @NonNull Spec spec) {
        if (spec.panelWritable) {
            flush(localPrefs, remotePrefs, spec, PrefsBridge.PENDING_PANEL_PREFIX + spec.key);
        }
        flush(localPrefs, remotePrefs, spec, PrefsBridge.PENDING_UI_PREFIX + spec.key);
    }

    private static void flush(@NonNull SharedPreferences localPrefs,
                              @NonNull SharedPreferences remotePrefs,
                              @NonNull Spec spec,
                              @NonNull String pendingKey) {
        if (!localPrefs.contains(pendingKey)) return;
        Object value = read(localPrefs, pendingKey, spec);
        if (put(remotePrefs.edit(), spec, value).commit()) {
            put(localPrefs.edit(), spec, value).remove(pendingKey).commit();
        }
    }

    private static void reconcile(@NonNull SharedPreferences localPrefs,
                          @NonNull SharedPreferences remotePrefs,
                          @NonNull Spec spec) {
        // 待同步值没补交成功：保留它，不用远程旧值覆盖。
        if (localPrefs.contains(PrefsBridge.PENDING_UI_PREFIX + spec.key)) return;
        if (remotePrefs.contains(spec.key)) {
            put(localPrefs.edit(), spec, read(remotePrefs, spec.key, spec)).apply();
            return;
        }
        if (spec.sync == Sync.FACE_ENROLLMENT) {
            writeBoth(localPrefs, remotePrefs, spec, legacyFaceEnrollment(localPrefs, remotePrefs));
        } else if (localPrefs.contains(spec.key)) {
            put(remotePrefs.edit(), spec, read(localPrefs, spec.key, spec)).apply();
        } else if (spec.sync == Sync.FILL_DEFAULT) {
            writeBoth(localPrefs, remotePrefs, spec, spec.defaultValue);
        }
    }

    /**
     * 人脸兼容的首次同步：新键从未写过时，把旧开关（fix_rear_screen_apply）的值抄过来，
     * 老用户升级后已开的人脸兼容保持开启。
     */
    private static boolean legacyFaceEnrollment(@NonNull SharedPreferences localPrefs,
                                                @NonNull SharedPreferences remotePrefs) {
        String legacyKey = Constants.KEY_FIX_REAR_SCREEN_APPLY;
        if (remotePrefs.contains(legacyKey)) {
            return remotePrefs.getBoolean(legacyKey, PrefsBridge.DEFAULT_FIX_REAR_SCREEN_APPLY);
        }
        if (localPrefs.contains(legacyKey)) {
            return localPrefs.getBoolean(legacyKey, PrefsBridge.DEFAULT_FIX_REAR_SCREEN_APPLY);
        }
        return PrefsBridge.DEFAULT_FACE_ENROLLMENT_COMPAT;
    }

    private static void writeBoth(@NonNull SharedPreferences localPrefs,
                                  @NonNull SharedPreferences remotePrefs,
                                  @NonNull Spec spec,
                                  @NonNull Object value) {
        put(remotePrefs.edit(), spec, value).apply();
        put(localPrefs.edit(), spec, value).apply();
    }

    @NonNull
    private static Object read(@NonNull SharedPreferences preferences, @NonNull String key, @NonNull Spec spec) {
        if (spec.isBoolean()) return preferences.getBoolean(key, (Boolean) spec.defaultValue);
        String value = preferences.getString(key, (String) spec.defaultValue);
        return value == null ? spec.defaultValue : value;
    }

    @NonNull
    private static SharedPreferences.Editor put(@NonNull SharedPreferences.Editor editor,
                                                @NonNull Spec spec,
                                                @NonNull Object value) {
        return spec.isBoolean()
                ? editor.putBoolean(spec.key, (Boolean) value)
                : editor.putString(spec.key, (String) value);
    }
}
