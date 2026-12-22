package hook.HyperBackscreen.bridge;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

import hook.HyperBackscreen.bridge.PrefRegistry.Spec;
import hook.HyperBackscreen.bridge.PrefRegistry.Sync;
import hook.HyperBackscreen.common.Constants;

/** 配置备份与恢复：覆盖 {@link PrefRegistry} 里进备份的键，值统一按字符串保存。 */
final class PreferenceBackup {
    private PreferenceBackup() {
    }

    /** 先布尔后字符串，各自按登记顺序，方便人工比对。 */
    @NonNull
    static Map<String, String> export(@NonNull Context context) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Spec spec : PrefRegistry.SPECS) {
            if (!spec.backedUp || !spec.isBoolean()) continue;
            boolean defaultValue = (Boolean) spec.defaultValue;
            // 本地专用的界面设置远程里没有：走远程读会拿到默认值，还会把默认值写回本地。
            boolean value = spec.sync == Sync.LOCAL
                    ? PrefsBridge.local(context).getBoolean(spec.key, defaultValue)
                    : PrefsBridge.readForUi(context, spec.key, defaultValue);
            values.put(spec.key, String.valueOf(value));
        }
        for (Spec spec : PrefRegistry.SPECS) {
            if (!spec.backedUp || spec.isBoolean()) continue;
            String defaultValue = (String) spec.defaultValue;
            String value;
            if (Constants.KEY_BOTTOM_BAR_STYLE.equals(spec.key)) {
                // 底栏样式要按旧版两个布尔解析，不能直接读原值。
                value = PrefsBridge.readBottomBarStyle(context);
            } else if (spec.sync == Sync.LOCAL) {
                value = PrefsBridge.local(context).getString(spec.key, defaultValue);
            } else {
                value = PrefsBridge.readStringForUi(context, spec.key, defaultValue);
            }
            values.put(spec.key, value);
        }
        return values;
    }

    /**
     * 把备份里的偏好写回（本地 + 远程双写）。文件里缺失或非法的键保持当前值，
     * 所以旧备份不会清掉新版本新增的键。
     *
     * @return 实际写入的键数量
     */
    static int apply(@NonNull Context context, @NonNull Map<String, String> values) {
        int applied = 0;
        for (Spec spec : PrefRegistry.SPECS) {
            if (!spec.backedUp || !spec.isBoolean()) continue;
            Boolean value = parseBoolean(values.get(spec.key));
            if (value == null) continue;
            if (spec.sync == Sync.LOCAL) {
                PrefsBridge.local(context).edit().putBoolean(spec.key, value).apply();
            } else {
                PrefsBridge.writeFromUi(context, spec.key, value);
            }
            applied++;
        }
        for (Spec spec : PrefRegistry.SPECS) {
            if (!spec.backedUp || spec.isBoolean()) continue;
            String value = PrefRegistry.normalizeBackup(spec.key, values.get(spec.key));
            if (value == null) continue;
            if (Constants.KEY_BOTTOM_BAR_STYLE.equals(spec.key)) {
                PrefsBridge.writeBottomBarStyle(context, value);
            } else if (spec.sync == Sync.LOCAL) {
                PrefsBridge.local(context).edit().putString(spec.key, value).apply();
            } else {
                PrefsBridge.writeStringFromUi(context, spec.key, value);
            }
            applied++;
        }
        if (!values.containsKey(Constants.KEY_BOTTOM_BAR_STYLE)
                && (values.containsKey(Constants.KEY_FLOATING_NAV_BAR)
                    || values.containsKey(Constants.KEY_LIQUID_GLASS))) {
            PrefsBridge.writeBottomBarStyle(context,
                    PrefsBridge.readFloatingNavBar(context)
                            ? (PrefsBridge.readLiquidGlass(context) ? "liquid" : "floating")
                            : "standard");
        }
        return applied;
    }

    /** 不认识的值返回 null，保持当前设置。 */
    @Nullable
    static Boolean parseBoolean(@Nullable String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if ("true".equalsIgnoreCase(value) || "1".equals(value)) return true;
        if ("false".equalsIgnoreCase(value) || "0".equals(value)) return false;
        return null;
    }
}
