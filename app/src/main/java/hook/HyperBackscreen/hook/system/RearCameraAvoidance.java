package hook.HyperBackscreen.hook.system;

import static hook.HyperBackscreen.hook.util.HookReflection.findClass;
import static hook.HyperBackscreen.hook.util.HookReflection.findDeclaredMethod;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import hook.HyperBackscreen.bridge.PrefsBridge;
import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.common.RearCameraPolicy;
import hook.HyperBackscreen.common.RearNativeApps;
import hook.HyperBackscreen.hook.ModuleMain;

/**
 * 「背屏应用避开摄像头」：在 {@code DisplayPolicy#layoutWindowLw} 之前改写背屏应用窗口的 cutout 设置。
 *
 * <p>布局用的是 {@code WindowState.mAttrs}（system_server 里的那份），MIUI 在
 * {@code WindowLayoutStubImpl#getLayoutInDisplayCutoutMode} 里先看 {@code miuiAlwaysDisplayInCutout}，
 * 为 true 时按 ALWAYS 处理，否则取 {@code layoutInDisplayCutoutMode}。开关打开时把背屏应用窗口的这两项改成
 * NEVER / false，窗口就排在摄像头右侧，摄像头下方由系统的 cutout 黑边补上。原值按窗口记下：
 * 窗口在别的屏布局、或开关关闭后的下一次布局时改回原值。应用自己更新窗口参数时 mAttrs 会被整体覆盖，
 * 下一次在背屏布局时重新改写并记下新的原值。
 *
 * <p>系统预装应用（含更新过的，如相机取景、相册背屏预览）和 ROM 认定为原生适配背屏的应用
 * （内置名单或清单 {@code miui.rear.policy}）自己按摄像头位置排版，不改写。判定所需的预装标记与清单声明
 * 在系统就绪后由投放线程建成 {@link RearNativeApps} 快照，应用安装、更新、卸载时按包更新；
 * 布局回调只读快照，不访问 PackageManager。
 *
 * <p>回调在 WindowManager 全局锁内、每个窗口每次布局都会进来：先比 display id，只有背屏窗口才读偏好；
 * 异常只记一次日志，照常交给原方法。
 */
final class RearCameraAvoidance {
    private static final String TAG = Constants.LOG_TAG;
    private static final String LOG_LABEL = "Rear camera avoidance";
    private static final int PACKAGE_FLAGS = PackageManager.GET_ACTIVITIES | PackageManager.GET_META_DATA
            | PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_UNINSTALLED_PACKAGES;

    /** 改写前的设置，按 WindowState 记；窗口销毁后随弱引用回收。只在 WM 全局锁内访问，再加一层自己的锁。 */
    private static final Map<Object, Saved> SAVED = new WeakHashMap<>();

    private static volatile boolean failureLogged;
    @Nullable
    private static volatile String lastAppliedPackage;
    @Nullable
    private static volatile String lastNativePackage;

    /** 原生适配背屏的应用；只在投放线程上整体替换。 */
    @NonNull
    private static volatile RearNativeApps nativeApps = RearNativeApps.EMPTY;
    /** WindowState.mActivityRecord 与 ActivityRecord.info；缺失时只按 application 级声明判断。 */
    @Nullable
    private static volatile Field windowActivityField;
    @Nullable
    private static volatile Field activityInfoField;
    /** ActivityRecord#getTask() 与 Task.realActivity；缺失时不看任务根组件。 */
    @Nullable
    private static volatile Method taskMethod;
    @Nullable
    private static volatile Field taskRealActivityField;
    /** ActivityStarterImpl，用来读 ROM 内置名单。 */
    @Nullable
    private static volatile Class<?> starterClass;
    private static volatile boolean layoutHookInstalled;

    private RearCameraAvoidance() {
    }

    private static final class Saved {
        final int cutoutMode;
        final boolean miuiAlwaysInCutout;

        Saved(int cutoutMode, boolean miuiAlwaysInCutout) {
            this.cutoutMode = cutoutMode;
            this.miuiAlwaysInCutout = miuiAlwaysInCutout;
        }
    }

    static void install(@NonNull ModuleMain module, @NonNull ClassLoader loader) {
        try {
            Class<?> policyClass = findClass(Constants.SYSTEM_DISPLAY_POLICY_CLASS, loader);
            Class<?> windowClass = findClass(Constants.SYSTEM_WINDOW_STATE_CLASS, loader);
            Class<?> framesClass = findClass(Constants.SYSTEM_DISPLAY_FRAMES_CLASS, loader);
            if (policyClass == null || windowClass == null || framesClass == null) {
                module.log(Log.WARN, TAG, LOG_LABEL + ": window layout classes missing");
                return;
            }
            Method layout = findDeclaredMethod(policyClass, Constants.SYSTEM_LAYOUT_WINDOW_METHOD,
                    windowClass, windowClass, framesClass);
            Method displayId = findDeclaredMethod(policyClass, Constants.SYSTEM_DISPLAY_POLICY_DISPLAY_ID_METHOD);
            Field attrs = declaredField(windowClass, Constants.SYSTEM_WINDOW_STATE_ATTRS_FIELD,
                    WindowManager.LayoutParams.class);
            if (layout == null || displayId == null || displayId.getReturnType() != int.class || attrs == null) {
                module.log(Log.WARN, TAG, LOG_LABEL + ": layout=" + (layout != null)
                        + " displayId=" + (displayId != null) + " attrs=" + (attrs != null) + ", feature disabled");
                return;
            }
            // MIUI 扩展字段，AOSP 上没有：缺失时只改 layoutInDisplayCutoutMode。
            Field miuiAlways = declaredField(WindowManager.LayoutParams.class,
                    Constants.SYSTEM_MIUI_ALWAYS_DISPLAY_IN_CUTOUT_FIELD, boolean.class);
            Class<?> recordClass = findClass(Constants.SYSTEM_ACTIVITY_RECORD_CLASS, loader);
            if (recordClass != null) {
                windowActivityField = declaredField(windowClass,
                        Constants.SYSTEM_WINDOW_STATE_ACTIVITY_RECORD_FIELD, recordClass);
                activityInfoField = declaredField(recordClass,
                        Constants.SYSTEM_ACTIVITY_RECORD_INFO_FIELD, ActivityInfo.class);
                Class<?> taskClass = findClass(Constants.SYSTEM_TASK_CLASS, loader);
                Method getTask = findDeclaredMethod(recordClass, Constants.SYSTEM_ACTIVITY_RECORD_GET_TASK_METHOD);
                if (taskClass != null && getTask != null && getTask.getReturnType() == taskClass) {
                    taskMethod = getTask;
                    taskRealActivityField = declaredField(taskClass,
                            Constants.SYSTEM_TASK_REAL_ACTIVITY_FIELD, ComponentName.class);
                }
            }
            starterClass = findClass(Constants.SYSTEM_ACTIVITY_STARTER_IMPL_CLASS, loader);
            // 预热远程偏好：首次读取可能走 Binder，不要发生在 WM 锁内。
            PrefsBridge.shouldAvoidRearCamera(module);
            layoutHookInstalled = module.hookMethodIfPresent(layout,
                    Constants.SYSTEM_DISPLAY_POLICY_CLASS + "#" + Constants.SYSTEM_LAYOUT_WINDOW_METHOD,
                    chain -> {
                        try {
                            adjust(module, displayId, attrs, miuiAlways, chain.getThisObject(),
                                    chain.getArgs().isEmpty() ? null : chain.getArgs().get(0));
                        } catch (Throwable error) {
                            if (!failureLogged) {
                                failureLogged = true;
                                module.log(Log.WARN, TAG, LOG_LABEL + ": adjust failed", error);
                            }
                        }
                        return chain.proceed();
                    });
            module.log(Log.INFO, TAG, LOG_LABEL + ": installed, miuiAlwaysDisplayInCutout="
                    + (miuiAlways != null) + " activityInfo="
                    + (windowActivityField != null && activityInfoField != null)
                    + " taskRoot=" + (taskMethod != null && taskRealActivityField != null));
        } catch (Throwable error) {
            module.log(Log.WARN, TAG, LOG_LABEL + ": install failed", error);
        }
    }

    private static void adjust(@NonNull ModuleMain module, @NonNull Method displayIdMethod, @NonNull Field attrsField,
                               @Nullable Field miuiAlwaysField, @Nullable Object policy, @Nullable Object window)
            throws ReflectiveOperationException {
        if (policy == null || window == null) return;
        Object value = attrsField.get(window);
        if (!(value instanceof WindowManager.LayoutParams)) return;
        WindowManager.LayoutParams attrs = (WindowManager.LayoutParams) value;
        int displayId = (Integer) displayIdMethod.invoke(policy);
        String packageName = attrs.packageName;
        synchronized (SAVED) {
            boolean avoid = RearCameraPolicy.appliesTo(displayId, attrs.type, packageName)
                    && !keepsLayout(module, window, packageName)
                    && PrefsBridge.shouldAvoidRearCamera(module);
            if (avoid) {
                boolean miuiAlways = miuiAlwaysField != null && miuiAlwaysField.getBoolean(attrs);
                if (!RearCameraPolicy.needsOverride(attrs.layoutInDisplayCutoutMode, miuiAlways)) return;
                SAVED.put(window, new Saved(attrs.layoutInDisplayCutoutMode, miuiAlways));
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
                if (miuiAlwaysField != null) miuiAlwaysField.setBoolean(attrs, false);
                if (packageName != null && !packageName.equals(lastAppliedPackage)) {
                    lastAppliedPackage = packageName;
                    module.log(Log.INFO, TAG, LOG_LABEL + ": " + packageName + " kept out of camera area");
                }
                return;
            }
            Saved saved = SAVED.remove(window);
            if (saved == null) return;
            // 只改回模块写过的值；期间应用自己更新过参数（已不是 NEVER / false）就保留应用的新值。
            if (attrs.layoutInDisplayCutoutMode == WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER) {
                attrs.layoutInDisplayCutoutMode = saved.cutoutMode;
            }
            if (miuiAlwaysField != null && !miuiAlwaysField.getBoolean(attrs)) {
                miuiAlwaysField.setBoolean(attrs, saved.miuiAlwaysInCutout);
            }
        }
    }

    /** 窗口所属的应用是否保持原布局（系统预装或原生适配背屏）。在 WM 锁内：只读快照与字段。 */
    private static boolean keepsLayout(@NonNull ModuleMain module, @NonNull Object window,
                                       @Nullable String packageName) throws IllegalAccessException {
        String activityName = null;
        ComponentName root = null;
        Field recordField = windowActivityField;
        Field infoField = activityInfoField;
        Object record = recordField == null ? null : recordField.get(window);
        if (record != null && infoField != null) {
            Object info = infoField.get(record);
            if (info instanceof ActivityInfo) activityName = ((ActivityInfo) info).name;
        }
        Method getTask = taskMethod;
        Field realActivity = taskRealActivityField;
        if (record != null && getTask != null && realActivity != null) {
            try {
                Object task = getTask.invoke(record);
                Object value = task == null ? null : realActivity.get(task);
                if (value instanceof ComponentName) root = (ComponentName) value;
            } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
                // 取不到任务根组件时只按窗口自己的应用判断。
            }
        }
        if (!nativeApps.keepsLayout(packageName, activityName,
                root == null ? null : root.getPackageName(), root == null ? null : root.getClassName())) {
            return false;
        }
        if (packageName != null && !packageName.equals(lastNativePackage)) {
            lastNativePackage = packageName;
            module.log(Log.INFO, TAG, LOG_LABEL + ": " + packageName + " is system or rear-native, layout kept");
        }
        return true;
    }

    // ---- 原生适配背屏的应用索引（投放线程） ----

    /** 系统就绪后在投放线程上调用一次：建索引，之后随应用安装、更新、卸载按包更新。 */
    static void start(@NonNull ModuleMain module, @NonNull Context context, @NonNull Handler handler) {
        if (!layoutHookInstalled) return;
        PackageManager packageManager = context.getPackageManager();
        Set<String> whitelist = readWhitelist(module);
        Map<String, RearNativeApps.Declared> declared = new HashMap<>();
        Set<String> system = new HashSet<>();
        try {
            for (PackageInfo info : packageManager.getInstalledPackages(
                    PackageManager.PackageInfoFlags.of(PACKAGE_FLAGS))) {
                RearNativeApps.Declared value = declaredOf(info);
                if (value != null) declared.put(info.packageName, value);
                if (isSystem(info)) system.add(info.packageName);
            }
        } catch (Throwable error) {
            module.log(Log.WARN, TAG, LOG_LABEL + ": package scan failed", error);
        }
        nativeApps = RearNativeApps.of(whitelist, declared, system);
        module.log(Log.INFO, TAG, LOG_LABEL + ": rear-native index ready, whitelist="
                + nativeApps.whitelistCount() + " declared=" + nativeApps.declaredCount()
                + " system=" + nativeApps.systemCount());
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_PACKAGE_ADDED);
            filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
            filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
            filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            filter.addDataScheme("package");
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context receiverContext, Intent intent) {
                    if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                            && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                        return;
                    }
                    Uri data = intent.getData();
                    String packageName = data == null ? null : data.getSchemeSpecificPart();
                    if (packageName != null) refresh(module, packageManager, packageName);
                }
            }, filter, null, handler, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable error) {
            module.log(Log.WARN, TAG, LOG_LABEL + ": package receiver unavailable", error);
        }
    }

    private static void refresh(@NonNull ModuleMain module, @NonNull PackageManager packageManager,
                                @NonNull String packageName) {
        PackageInfo info;
        try {
            info = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PACKAGE_FLAGS));
        } catch (PackageManager.NameNotFoundException gone) {
            info = null;
        } catch (Throwable error) {
            module.log(Log.WARN, TAG, LOG_LABEL + ": package refresh failed: " + packageName, error);
            return;
        }
        nativeApps = nativeApps.withPackage(packageName, declaredOf(info), isSystem(info));
    }

    /** 系统预装应用；从应用商店更新过的预装应用同样带 FLAG_SYSTEM。 */
    private static boolean isSystem(@Nullable PackageInfo info) {
        return info != null && info.applicationInfo != null
                && (info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    /** ROM 内置名单（ActivityStarterImpl 的静态 Set）；读不到时为空，只按清单声明判断。 */
    @NonNull
    private static Set<String> readWhitelist(@NonNull ModuleMain module) {
        Class<?> owner = starterClass;
        if (owner == null) return Collections.emptySet();
        try {
            Field field = owner.getDeclaredField(Constants.SYSTEM_REAR_METADATA_WHITE_LIST_FIELD);
            if (!Modifier.isStatic(field.getModifiers()) || !Set.class.isAssignableFrom(field.getType())) {
                return Collections.emptySet();
            }
            field.setAccessible(true);
            Object value = field.get(null);
            if (!(value instanceof Set)) return Collections.emptySet();
            Set<String> result = new HashSet<>();
            for (Object item : (Set<?>) value) {
                if (item instanceof String) result.add((String) item);
            }
            return result;
        } catch (Throwable error) {
            module.log(Log.WARN, TAG, LOG_LABEL + ": rear whitelist unavailable", error);
            return Collections.emptySet();
        }
    }

    /** 应用清单里的 {@code miui.rear.policy}；没有任何声明时为 null。 */
    @Nullable
    private static RearNativeApps.Declared declaredOf(@Nullable PackageInfo info) {
        if (info == null) return null;
        int appPolicy = policyOf(info.applicationInfo == null ? null : info.applicationInfo.metaData);
        Map<String, Integer> activities = new HashMap<>();
        if (info.activities != null) {
            for (ActivityInfo activity : info.activities) {
                if (activity == null || activity.metaData == null
                        || !activity.metaData.containsKey(RearCameraPolicy.REAR_POLICY_KEY)) continue;
                activities.put(activity.name, policyOf(activity.metaData));
            }
        }
        if (appPolicy == RearCameraPolicy.REAR_POLICY_UNSET && activities.isEmpty()) return null;
        return new RearNativeApps.Declared(appPolicy, activities);
    }

    /** 与 ROM 一样按 int 读取，缺失或类型不符时为「未声明」。 */
    private static int policyOf(@Nullable Bundle metaData) {
        return metaData == null ? RearCameraPolicy.REAR_POLICY_UNSET
                : metaData.getInt(RearCameraPolicy.REAR_POLICY_KEY, RearCameraPolicy.REAR_POLICY_UNSET);
    }

    @Nullable
    private static Field declaredField(@NonNull Class<?> owner, @NonNull String name, @NonNull Class<?> type) {
        try {
            Field field = owner.getDeclaredField(name);
            if (field.getType() != type) return null;
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException missing) {
            return null;
        }
    }
}
