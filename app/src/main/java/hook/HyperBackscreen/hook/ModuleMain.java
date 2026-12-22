package hook.HyperBackscreen.hook;

import static hook.HyperBackscreen.hook.util.HookReflection.findDeclaredMethod;

import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import hook.HyperBackscreen.bridge.PrefsBridge;
import hook.HyperBackscreen.BuildConfig;
import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.common.NativeRearFeatures;
import hook.HyperBackscreen.panel.SwipePanelHost;
import hook.HyperBackscreen.hook.target.TargetMembers;
import hook.HyperBackscreen.hook.target.TargetResolver;
import hook.HyperBackscreen.hook.appindex.SubscreenAppIndex;
import hook.HyperBackscreen.hook.assistant.PersonalAssistantHooks;
import hook.HyperBackscreen.hook.subscreen.MiPaletteHooks;
import hook.HyperBackscreen.hook.subscreen.RearAppWidgetHooks;
import hook.HyperBackscreen.hook.subscreen.RearLyricHooks;
import hook.HyperBackscreen.hook.subscreen.RearVideoHooks;
import hook.HyperBackscreen.hook.subscreen.SubScreenCenterHooks;
import hook.HyperBackscreen.hook.system.SystemServerHooks;
import hook.HyperBackscreen.hook.theme.RearVideoImportHooks;
import hook.HyperBackscreen.hook.theme.ThemeManagerHooks;
import hook.HyperBackscreen.hook.theme.ThemeResourceRepair;
import hook.HyperBackscreen.hook.util.HookSteps;

import io.github.libxposed.api.XposedModule;

/**
 * LSPosed 模块入口（{@code META-INF/xposed/java_init.list} 按类名加载，类名与包名不能改）。
 *
 * <p>这里只做两件事：
 * <ul>
 *   <li>按进程分发：system_server → {@link SystemServerHooks}；背屏中心
 *       {@code com.xiaomi.subscreencenter} → {@link SubScreenCenterHooks}；主题商店
 *       {@code com.android.thememanager} → {@link ThemeManagerHooks} 与 {@link ThemeResourceRepair}；
 *       智能助理 {@code com.miui.personalassistant} → {@link PersonalAssistantHooks}。
 *       背屏中心与主题商店共用的 appInfo.json 应用卡索引在 {@link SubscreenAppIndex}。</li>
 *   <li>公共 Hook 设施：{@link #hookMethodIfPresent}（带已安装方法去重）、DexKit 目标定位器初始化、
 *       debug 宿主探针。日志直接用框架的 {@code log}。</li>
 * </ul>
 * LSPosed 每个进程只创建一个本类实例；各作用域对象作为它的字段各建一份，
 * 原来挂在本类上的缓存与状态因此仍是「每进程一份」。
 */
public class ModuleMain extends XposedModule {
    private final Set<Method> installedMethods = new HashSet<>();
    private final Set<Constructor<?>> installedConstructors = new HashSet<>();
    /** 本进程里各宿主包的安装步骤，键为包名。 */
    private final Map<String, HookSteps> packageHooks = new HashMap<>();

    // 各作用域的 Hook 实现，随本实例各建一份（LSPosed 每进程一个 ModuleMain）。
    private final SystemServerHooks systemServerHooks = new SystemServerHooks(this);
    private final SubscreenAppIndex subscreenAppIndex = new SubscreenAppIndex(this);
    private final SubScreenCenterHooks subScreenCenterHooks =
            new SubScreenCenterHooks(this, subscreenAppIndex);
    private final ThemeResourceRepair themeResourceRepair = new ThemeResourceRepair(this);
    private final ThemeManagerHooks themeManagerHooks =
            new ThemeManagerHooks(this, subscreenAppIndex, themeResourceRepair);
    private final PersonalAssistantHooks personalAssistantHooks = new PersonalAssistantHooks(this);
    private final RearVideoHooks rearVideoHooks = new RearVideoHooks(this);
    private final RearLyricHooks rearLyricHooks = new RearLyricHooks(this);
    private final MiPaletteHooks miPaletteHooks = new MiPaletteHooks(this);
    private final RearAppWidgetHooks rearAppWidgetHooks = new RearAppWidgetHooks(this);
    private final RearVideoImportHooks rearVideoImportHooks = new RearVideoImportHooks(this);
    private final hook.HyperBackscreen.hook.settings.SettingsEntryHooks settingsEntryHooks =
            new hook.HyperBackscreen.hook.settings.SettingsEntryHooks(this);

    @Override
    public void onModuleLoaded(@NonNull ModuleLoadedParam param) {
        // 供被 Hook 进程（背屏）内的 PrefsBridge 取远程偏好使用
        PrefsBridge.attachModule(this);
        log(Log.INFO, Constants.LOG_TAG, "onModuleLoaded: " + param.getProcessName());
        if (param.isSystemServer()) {
            ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
            if (contextClassLoader != null) {
                systemServerHooks.installSystemHooksOnce(contextClassLoader);
            }
            systemServerHooks.installSystemHooksOnce(ClassLoader.getSystemClassLoader());
        }
    }

    @Override
    public void onSystemServerStarting(@NonNull SystemServerStartingParam param) {
        systemServerHooks.installSystemHooksOnce(param.getClassLoader());
    }

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        String packageName = param.getPackageName();
        if (BuildConfig.DEBUG && (Constants.TARGET_PACKAGE.equals(packageName)
                || Constants.THEME_STORE_PACKAGE.equals(packageName))) {
            hookMethodIfPresent(findDeclaredMethod(Instrumentation.class, "callApplicationOnCreate", Application.class),
                    "debug host probe", chain -> {
                        Object result = chain.proceed();
                        try {
                            Class.forName("hook.HyperBackscreen.hook.DebugHostProbe")
                                    .getMethod("register", Context.class, XposedModule.class, ClassLoader.class)
                                    .invoke(null, chain.getArgs().get(0), this, param.getClassLoader());
                        } catch (Throwable error) {
                            log(Log.WARN, Constants.LOG_TAG, "Debug host probe unavailable", error);
                        }
                        return result;
                    });
        }

        if (Constants.SETTINGS_PACKAGE.equals(packageName)) {
            settingsEntryHooks.installOnce(param.getClassLoader());
            return;
        }

        if (Constants.SYSTEM_PACKAGE.equals(packageName)) {
            systemServerHooks.installSystemHooksOnce(param.getClassLoader());
            return;
        }

        installPackageHooks(packageName, param.getClassLoader());
    }

    /** 装上 [packageName] 的全部 Hook；同一进程里重复回调时只补装还没装好的步骤。 */
    private synchronized void installPackageHooks(@NonNull String packageName, @NonNull ClassLoader classLoader) {
        HookSteps steps = packageHooks.get(packageName);
        if (steps == null) {
            steps = createPackageHooks(packageName);
            if (steps == null) return;
            packageHooks.put(packageName, steps);
        }
        if (steps.isDone()) return;
        steps.run(classLoader, (name, error) ->
                log(Log.ERROR, Constants.LOG_TAG, "Hook step failed: " + packageName + " / " + name, error));
        log(Log.INFO, Constants.LOG_TAG, steps.isDone()
                ? "Hooks installed for " + packageName
                : "Hooks installed for " + packageName + " except: " + steps.pendingNames());
        log(Log.INFO, Constants.LOG_TAG, "18 Pro rear features native=" + NativeRearFeatures.isNative());
    }

    /** 各作用域的安装步骤，按顺序执行、互不影响；不认识的包返回 null。目标定位器必须排在用到它的步骤前面。 */
    @Nullable
    private HookSteps createPackageHooks(@NonNull String packageName) {
        HookSteps steps = new HookSteps().add("target resolver", loader -> installTargetResolver(packageName));
        return switch (packageName) {
            case Constants.PERSONAL_ASSISTANT_PACKAGE -> steps
                    .add("widget store", personalAssistantHooks::installPersonalAssistantStoreHooks);
            case Constants.TARGET_PACKAGE -> steps
                    .add("module apk path", loader ->
                            SwipePanelHost.setLoadedModuleApkPath(getModuleApplicationInfo().sourceDir))
                    .add("long press", subScreenCenterHooks::installLongPressHooks)
                    .add("app widget gate", subScreenCenterHooks::installSubscreenAppWidgetGateHooks)
                    .add("app card limit", subScreenCenterHooks::installAppCardLimitHook)
                    .add("module entry click", subScreenCenterHooks::installModuleEntryClickHook)
                    .add("quick panel", subScreenCenterHooks::installQuickPanelDispatchHook)
                    .add("selection sync", subScreenCenterHooks::installRearScreenSelectionSyncHook)
                    .add("auto wallpaper", subScreenCenterHooks::installAutoWallpaperRotationHooks)
                    .add("music whitelist", subScreenCenterHooks::installMusicWidgetWhitelistHooks)
                    .add("rear video", rearVideoHooks::install)
                    .add("rear lyric", rearLyricHooks::install)
                    .add("mi palette", miPaletteHooks::install)
                    .add("rear app widgets", rearAppWidgetHooks::install)
                    .add("launcher touch observer", loader ->
                            subScreenCenterHooks.setLauncherTouchObserver(rearAppWidgetHooks::onLauncherTouch));
            case Constants.THEME_STORE_PACKAGE -> {
                steps.add("wallpaper limit", themeManagerHooks::installWallpaperLimitHook);
                // 18 Pro 系列背屏功能的解锁：系统已原生支持时整组不装，交给系统。
                if (!NativeRearFeatures.isNative()) {
                    steps.add("device identity", themeManagerHooks::installThemeDeviceIdentityHooks)
                            .add("network device", themeManagerHooks::installThemeNetworkDeviceSpoofHook)
                            .add("legacy download", themeManagerHooks::installThemeLegacyDownloadHook)
                            .add("personalization preset", themeManagerHooks::installRearScreenPersonalizationPresetHook)
                            .add("AI app index sync", themeManagerHooks::installThemeAiAppIndexSyncHooks)
                            .add("AI visibility", themeManagerHooks::installThemeSettingsAiVisibilityHooks)
                            // 人脸录入数：原生支持的系统能自己读到录入数，AI 伙伴的人脸检查不需要模块补。
                            .add("face enrollment", themeManagerHooks::installThemeFaceEnrollmentHook);
                }
                yield steps
                        .add("apply fix", themeResourceRepair::installRearScreenApplyFixHook)
                        .add("AI companion reuse", themeManagerHooks::installAiCompanionReuseApplyHook)
                        .add("settings selection sync", themeManagerHooks::installThemeSettingsSelectionSyncHook)
                        .add("settings shortcut", themeManagerHooks::installThemeSettingsShortcutHook)
                        .add("video import", rearVideoImportHooks::install);
            }
            default -> null;
        };
    }

    /** 给宿主进程装上目标定位器：DexKit 桥与按宿主版本保存的定位缓存。 */
    private void installTargetResolver(@NonNull String packageName) {
        Context context = null;
        String apkPath = null;
        long versionCode = 0L;
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object thread = activityThread.getDeclaredMethod("currentActivityThread").invoke(null);
            Object systemContext = thread == null
                    ? null
                    : activityThread.getDeclaredMethod("getSystemContext").invoke(thread);
            Object application = activityThread.getDeclaredMethod("currentApplication").invoke(null);
            context = systemContext instanceof Context ? (Context) systemContext
                    : application instanceof Context ? (Context) application : null;
            if (context != null) {
                android.content.pm.PackageInfo info = context.getPackageManager()
                        .getPackageInfo(packageName, 0);
                apkPath = info.applicationInfo.publicSourceDir != null
                        ? info.applicationInfo.publicSourceDir
                        : info.applicationInfo.sourceDir;
                versionCode = info.getLongVersionCode();
                // 系统 Context 属于 android 包，没有数据目录；缓存要写进宿主自己的 files。
                context = context.createPackageContext(packageName, 0);
            }
        } catch (Throwable error) {
            log(Log.WARN, Constants.LOG_TAG, "Target resolver init failed: " + error);
        }
        TargetResolver.install(context, apkPath, versionCode, message -> {
            // 定位失败与查询变慢是排障入口，按 WARN 记录，避免被 DEBUG 过滤掉。
            boolean problem = message.startsWith("Target not found")
                    || message.startsWith("Slow target query")
                    || message.contains("failed");
            log(problem ? Log.WARN : Log.DEBUG, Constants.LOG_TAG, message);
        });
        log(Log.INFO, Constants.LOG_TAG,
                "Target resolver: " + TargetResolver.state() + ", host version " + versionCode
                        + ", apk " + apkPath);
    }

    public boolean hookMethodIfPresent(
            @NonNull Class<?> targetClass,
            @NonNull String methodName,
            @NonNull Class<?>[] parameterTypes,
            @NonNull String label,
            @NonNull HookCallback callback
    ) {
        return hookMethodIfPresent(findDeclaredMethod(targetClass, methodName, parameterTypes), label, callback);
    }

    public boolean hookMethodIfPresent(
            @Nullable Method method,
            @NonNull String label,
            @NonNull HookCallback callback
    ) {
        return hookMethodIfPresent(method, label, PRIORITY_DEFAULT, callback);
    }

    /** [priority] 越大越先执行：在拦截链的外层，proceed 拿到的是其它模块改过的返回值。 */
    public synchronized boolean hookMethodIfPresent(
            @Nullable Method method,
            @NonNull String label,
            int priority,
            @NonNull HookCallback callback
    ) {
        if (method == null) {
            log(Log.WARN, Constants.LOG_TAG, "Hook target missing: " + label);
            return false;
        }
        if (installedMethods.contains(method)) return true;
        try {
            hook(method)
                    .setPriority(priority)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(callback::onHook);
            installedMethods.add(method);
            log(Log.DEBUG, Constants.LOG_TAG, "Hook installed: " + label);
            return true;
        } catch (Throwable throwable) {
            log(Log.ERROR, Constants.LOG_TAG, "Hook install failed: " + label, throwable);
            return false;
        }
    }

    public synchronized boolean hookConstructorIfPresent(
            @Nullable Constructor<?> constructor,
            @NonNull String label,
            @NonNull HookCallback callback
    ) {
        if (constructor == null) {
            log(Log.WARN, Constants.LOG_TAG, "Hook target missing: " + label);
            return false;
        }
        if (installedConstructors.contains(constructor)) return true;
        try {
            hook(constructor)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(callback::onHook);
            installedConstructors.add(constructor);
            log(Log.DEBUG, Constants.LOG_TAG, "Hook installed: " + label);
            return true;
        } catch (Throwable throwable) {
            log(Log.ERROR, Constants.LOG_TAG, "Hook install failed: " + label, throwable);
            return false;
        }
    }

    public interface HookCallback {
        Object onHook(Chain chain) throws Throwable;
    }
}
