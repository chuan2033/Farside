package hook.HyperBackscreen.hook.system;

import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.reflect.Method;
import java.util.Map;

import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.common.RuntimeStateReporter;
import hook.HyperBackscreen.hook.ModuleMain;
import hook.HyperBackscreen.lyric.SuperLyricServices;
import io.github.libxposed.api.XposedInterface;

/**
 * 在 system_server 里记下 SuperLyric 的两个服务 Binder，转交给比 SuperLyric 服务先启动的背屏中心。
 *
 * <p>SuperLyric 在 {@code ActivityManagerService#systemReady} 返回后才创建服务，再在
 * {@code getCommonServicesLocked} 里把服务放进之后启动的进程的服务缓存表。背屏中心是背屏的桌面进程，
 * 在 systemReady 期间就已启动，进程里一直没有这两个服务，要等进程重启。
 *
 * <p>这里用最高优先级挂同一个方法：拦截链的外层，proceed 拿到的是 SuperLyric 放好服务的表，
 * 从中记下 Binder。SuperLyric 给系统 uid 的进程两代服务都放，开机后陆续启动的系统进程足够让这里拿到。
 * 背屏中心经 {@link RearCastHost} 的通道（{@link Constants#REAR_CAST_OP_SUPERLYRIC_BINDER}）来取。
 * SuperLyric 每次调用仍按调用方 uid 鉴权，转交 Binder 不扩大它的开放范围。
 *
 * <p>稳妥性：挂钩里只读两个表项，任何异常都吞掉，原返回值原样交回。
 */
public final class SuperLyricRelay {
    private static final String TAG = Constants.LOG_TAG;
    private static final String STATE_KEY = "superlyric_relay";

    private static final Object LOCK = new Object();
    private static volatile boolean hookInstalled;
    @Nullable
    private static volatile IBinder v4;
    @Nullable
    private static volatile IBinder legacy;

    private SuperLyricRelay() {
    }

    /** 用传进来的 ClassLoader 找不到 AMS 时静默返回，等下一次再试；找到以后不再重试。 */
    public static void install(@NonNull ModuleMain module, @Nullable ClassLoader classLoader) {
        if (hookInstalled || classLoader == null) return;
        try {
            synchronized (LOCK) {
                if (hookInstalled) return;
                Class<?> amsClass;
                try {
                    amsClass = Class.forName(Constants.SYSTEM_ACTIVITY_MANAGER_SERVICE_CLASS, false, classLoader);
                } catch (Throwable notFound) {
                    return;
                }
                hookInstalled = true;
                int installed = 0;
                for (Method method : amsClass.getDeclaredMethods()) {
                    if (!Constants.SYSTEM_COMMON_SERVICES_METHOD.equals(method.getName())) continue;
                    if (!Map.class.isAssignableFrom(method.getReturnType())) continue;
                    boolean ok = module.hookMethodIfPresent(
                            method,
                            Constants.SYSTEM_ACTIVITY_MANAGER_SERVICE_CLASS + "#" + Constants.SYSTEM_COMMON_SERVICES_METHOD,
                            XposedInterface.PRIORITY_HIGHEST,
                            chain -> {
                                Object result = chain.proceed();
                                capture(module, result);
                                return result;
                            });
                    if (ok) installed++;
                }
                RuntimeStateReporter.report(module, STATE_KEY,
                        installed > 0 ? "waiting" : "disabled: " + Constants.SYSTEM_COMMON_SERVICES_METHOD + " unavailable");
            }
        } catch (Throwable error) {
            module.log(Log.ERROR, TAG, "SuperLyric relay: install failed", error);
        }
    }

    private static void capture(@NonNull ModuleMain module, @Nullable Object result) {
        try {
            if (!(result instanceof Map)) return;
            Map<?, ?> services = (Map<?, ?>) result;
            boolean changed = false;
            Object nextV4 = services.get(SuperLyricServices.V4);
            if (nextV4 instanceof IBinder && nextV4 != v4 && ((IBinder) nextV4).isBinderAlive()) {
                v4 = (IBinder) nextV4;
                changed = true;
            }
            Object nextLegacy = services.get(SuperLyricServices.LEGACY);
            if (nextLegacy instanceof IBinder && nextLegacy != legacy && ((IBinder) nextLegacy).isBinderAlive()) {
                legacy = (IBinder) nextLegacy;
                changed = true;
            }
            if (changed) {
                RuntimeStateReporter.report(module, STATE_KEY,
                        "captured v4=" + (v4 != null) + " legacy=" + (legacy != null));
            }
        } catch (Throwable ignored) {
            // 只是记下 Binder，失败不影响应用启动。
        }
    }

    /** 已记下的 Binder，放进结果 extras；一个都没有时返回 null。 */
    @Nullable
    static Bundle snapshot() {
        IBinder currentV4 = alive(v4);
        IBinder currentLegacy = alive(legacy);
        if (currentV4 == null && currentLegacy == null) return null;
        Bundle extras = new Bundle();
        if (currentV4 != null) extras.putBinder(Constants.EXTRA_SUPERLYRIC_V4_BINDER, currentV4);
        if (currentLegacy != null) extras.putBinder(Constants.EXTRA_SUPERLYRIC_LEGACY_BINDER, currentLegacy);
        return extras;
    }

    @Nullable
    private static IBinder alive(@Nullable IBinder binder) {
        return binder != null && binder.isBinderAlive() ? binder : null;
    }
}
