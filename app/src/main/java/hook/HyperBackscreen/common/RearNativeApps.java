package hook.HyperBackscreen.common;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 原生适配背屏的应用索引：ROM 内置名单，加上各应用清单里声明的 {@code miui.rear.policy}。
 *
 * <p>不可变快照：system_server 在后台线程建好或按包更新后整体替换，窗口布局回调（WM 全局锁内）只读查询。
 * 只记录声明了 {@code miui.rear.policy} 的应用，判定规则见 {@link RearCameraPolicy#isRearNative}。
 */
public final class RearNativeApps {
    /** 一个应用的声明：application 级取值与各 Activity 的取值（只含声明了的 Activity）。 */
    public static final class Declared {
        final int appPolicy;
        @NonNull final Map<String, Integer> activityPolicies;

        public Declared(int appPolicy, @NonNull Map<String, Integer> activityPolicies) {
            this.appPolicy = appPolicy;
            this.activityPolicies = Collections.unmodifiableMap(new HashMap<>(activityPolicies));
        }

        boolean isEmpty() {
            return appPolicy == RearCameraPolicy.REAR_POLICY_UNSET && activityPolicies.isEmpty();
        }
    }

    public static final RearNativeApps EMPTY = new RearNativeApps(Collections.emptySet(), Collections.emptyMap());

    @NonNull private final Set<String> whitelist;
    @NonNull private final Map<String, Declared> declared;

    private RearNativeApps(@NonNull Set<String> whitelist, @NonNull Map<String, Declared> declared) {
        this.whitelist = whitelist;
        this.declared = declared;
    }

    /** 由 ROM 内置名单与全部已声明的应用建索引；没有任何声明的条目不收。 */
    @NonNull
    public static RearNativeApps of(@NonNull Set<String> whitelist, @NonNull Map<String, Declared> declared) {
        Map<String, Declared> kept = new HashMap<>();
        for (Map.Entry<String, Declared> entry : declared.entrySet()) {
            if (!entry.getValue().isEmpty()) kept.put(entry.getKey(), entry.getValue());
        }
        return new RearNativeApps(Collections.unmodifiableSet(new HashSet<>(whitelist)),
                Collections.unmodifiableMap(kept));
    }

    /** 某个应用安装、更新或卸载后的新索引；{@code value} 为 null 表示应用已不存在。 */
    @NonNull
    public RearNativeApps withPackage(@NonNull String packageName, @Nullable Declared value) {
        Map<String, Declared> next = new HashMap<>(declared);
        if (value == null || value.isEmpty()) {
            next.remove(packageName);
        } else {
            next.put(packageName, value);
        }
        return new RearNativeApps(whitelist, Collections.unmodifiableMap(next));
    }

    /**
     * 窗口所属的应用是否原生适配背屏。{@code activityName} 为窗口所在 Activity 的类名，
     * 窗口不属于 Activity 时为 null，只看名单与 application 级声明。
     */
    public boolean isRearNative(@Nullable String packageName, @Nullable String activityName) {
        if (packageName == null) return false;
        Declared value = declared.get(packageName);
        int appPolicy = value == null ? RearCameraPolicy.REAR_POLICY_UNSET : value.appPolicy;
        Integer activityPolicy = value == null || activityName == null
                ? null : value.activityPolicies.get(activityName);
        return RearCameraPolicy.isRearNative(whitelist.contains(packageName),
                activityPolicy == null ? RearCameraPolicy.REAR_POLICY_UNSET : activityPolicy, appPolicy);
    }

    public int declaredCount() {
        return declared.size();
    }

    public int whitelistCount() {
        return whitelist.size();
    }
}
