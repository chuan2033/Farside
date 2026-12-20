package hook.HyperBackscreen.common;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 避开摄像头时保持原布局的应用索引：系统预装应用（含更新过的），ROM 内置名单，
 * 加上各应用清单里声明的 {@code miui.rear.policy}。
 *
 * <p>不可变快照：system_server 在后台线程建好或按包更新后整体替换，窗口布局回调（WM 全局锁内）只读查询。
 * 声明只记录写了 {@code miui.rear.policy} 的应用，判定规则见 {@link RearCameraPolicy#isRearNative}。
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

    public static final RearNativeApps EMPTY = new RearNativeApps(Collections.emptySet(), Collections.emptyMap(),
            Collections.emptySet());

    @NonNull private final Set<String> whitelist;
    @NonNull private final Map<String, Declared> declared;
    @NonNull private final Set<String> systemPackages;

    private RearNativeApps(@NonNull Set<String> whitelist, @NonNull Map<String, Declared> declared,
                           @NonNull Set<String> systemPackages) {
        this.whitelist = whitelist;
        this.declared = declared;
        this.systemPackages = systemPackages;
    }

    /** 由 ROM 内置名单、全部已声明的应用和系统预装应用建索引；没有任何声明的条目不收。 */
    @NonNull
    public static RearNativeApps of(@NonNull Set<String> whitelist, @NonNull Map<String, Declared> declared,
                                    @NonNull Set<String> systemPackages) {
        Map<String, Declared> kept = new HashMap<>();
        for (Map.Entry<String, Declared> entry : declared.entrySet()) {
            if (!entry.getValue().isEmpty()) kept.put(entry.getKey(), entry.getValue());
        }
        return new RearNativeApps(Collections.unmodifiableSet(new HashSet<>(whitelist)),
                Collections.unmodifiableMap(kept), Collections.unmodifiableSet(new HashSet<>(systemPackages)));
    }

    /**
     * 某个应用安装、更新或卸载后的新索引；{@code value} 为 null 表示没有声明或应用已不存在，
     * {@code system} 为应用是否系统预装（已不存在时为 false）。
     */
    @NonNull
    public RearNativeApps withPackage(@NonNull String packageName, @Nullable Declared value, boolean system) {
        Map<String, Declared> next = new HashMap<>(declared);
        if (value == null || value.isEmpty()) {
            next.remove(packageName);
        } else {
            next.put(packageName, value);
        }
        Set<String> nextSystem = new HashSet<>(systemPackages);
        if (system) {
            nextSystem.add(packageName);
        } else {
            nextSystem.remove(packageName);
        }
        return new RearNativeApps(whitelist, Collections.unmodifiableMap(next),
                Collections.unmodifiableSet(nextSystem));
    }

    /**
     * 窗口在背屏上是否保持原布局（不避开摄像头）：系统预装应用一律保持，
     * 其余应用看是否原生适配背屏（{@link #isRearNative}）。
     */
    public boolean keepsLayout(@Nullable String packageName, @Nullable String activityName) {
        if (packageName == null) return false;
        return systemPackages.contains(packageName) || isRearNative(packageName, activityName);
    }

    /**
     * 同上，再看窗口所在任务的根组件：根组件保持原布局时，同一任务里由它打开的其它应用界面也保持
     * （例如背屏相机拍照后点缩略图打开的相册预览，ROM 按「从相机打开」放行到背屏）。
     * {@code rootPackage} / {@code rootActivity} 为任务根组件，取不到时为 null。
     */
    public boolean keepsLayout(@Nullable String packageName, @Nullable String activityName,
                               @Nullable String rootPackage, @Nullable String rootActivity) {
        return keepsLayout(packageName, activityName) || keepsLayout(rootPackage, rootActivity);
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

    public int systemCount() {
        return systemPackages.size();
    }
}
