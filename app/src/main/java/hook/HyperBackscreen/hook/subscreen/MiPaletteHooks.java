package hook.HyperBackscreen.hook.subscreen;

import static hook.HyperBackscreen.hook.util.HookReflection.findClass;
import static hook.HyperBackscreen.hook.util.HookReflection.findDeclaredMethod;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.util.Log;

import androidx.annotation.NonNull;

import java.lang.reflect.Method;
import java.util.List;

import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.hook.ModuleMain;
import hook.HyperBackscreen.rearmusic.HostMiPalette;

/**
 * 背屏自带音乐卡片的小米取色修正。卡片模板里的 {@code MiPaletteBinder} 都经
 * {@code com.miui.maml.data.palette.PaletteCalculator}（MAML 稳定名）的两个静态方法调用 MiPalette：
 *
 * <ul>
 *   <li>{@code getMainColor(Bitmap, Rect)}：在 {@link HostMiPalette#LOCK} 里执行；不带取样框时先把封面
 *       带过滤缩小再交给宿主（{@link HostMiPalette#prepare}），取到主色后记下是不是默认蓝（黑白封面）；</li>
 *   <li>{@code getPaletteColor(int, String, int)}：同样在锁里执行；主色是默认蓝时改用封面平均色的
 *       neutral 色调板（{@link HostMiPalette#paletteArgs}）。</li>
 * </ul>
 * 宿主五个取色任务并行跑在线程池上，原生库不能并发，加锁后依次执行。方法不存在时跳过，宿主照原样取色。
 */
public final class MiPaletteHooks {
    private static final String CALCULATOR = "com.miui.maml.data.palette.PaletteCalculator";

    private final ModuleMain module;

    public MiPaletteHooks(@NonNull ModuleMain module) {
        this.module = module;
    }

    public void install(@NonNull ClassLoader classLoader) {
        try {
            installHooks(classLoader);
        } catch (Throwable error) {
            module.log(Log.WARN, Constants.LOG_TAG, "MiPalette hooks failed", error);
        }
    }

    private void installHooks(@NonNull ClassLoader classLoader) {
        HostMiPalette.bind(classLoader);
        Class<?> calculator = findClass(CALCULATOR, classLoader);
        Method mainColor = calculator == null ? null
                : findDeclaredMethod(calculator, "getMainColor", Bitmap.class, Rect.class);
        Method paletteColor = calculator == null ? null
                : findDeclaredMethod(calculator, "getPaletteColor", int.class, String.class, int.class);
        boolean main = mainColor != null && mainColor.getReturnType() == int.class
                && module.hookMethodIfPresent(mainColor, CALCULATOR + "#getMainColor", chain -> {
                    List<Object> args = chain.getArgs();
                    Bitmap artwork = args.size() == 2 && args.get(0) instanceof Bitmap bitmap ? bitmap : null;
                    boolean whole = args.size() == 2 && args.get(1) == null;
                    HostMiPalette.Prepared prepared = artwork != null && whole ? HostMiPalette.prepare(artwork) : null;
                    try {
                        synchronized (HostMiPalette.LOCK) {
                            Object result = prepared != null
                                    ? chain.proceed(new Object[]{prepared.bitmap, null})
                                    : chain.proceed();
                            if (result instanceof Integer color) HostMiPalette.noteMainColor(color, prepared);
                            return result;
                        }
                    } finally {
                        if (prepared != null && prepared.bitmap != artwork) prepared.bitmap.recycle();
                    }
                });
        boolean palette = paletteColor != null && paletteColor.getReturnType() == int.class
                && module.hookMethodIfPresent(paletteColor, CALCULATOR + "#getPaletteColor", chain -> {
                    Object[] replaced = HostMiPalette.paletteArgs(chain.getArgs());
                    Object result;
                    synchronized (HostMiPalette.LOCK) {
                        result = replaced != null ? chain.proceed(replaced) : chain.proceed();
                    }
                    if (hook.HyperBackscreen.BuildConfig.DEBUG) {
                        List<Object> args = chain.getArgs();
                        module.log(Log.INFO, Constants.LOG_TAG, "MiPalette card " + args.get(1) + "/" + args.get(2)
                                + " main=" + hex(args.get(0)) + (replaced != null ? " gray avg=" + hex(replaced[0]) : "")
                                + " -> " + hex(result));
                    }
                    return result;
                });
        HostMiPalette.setHostSerialized(main && palette);
        module.log(Log.INFO, Constants.LOG_TAG, "MiPalette hooks: main=" + main + " palette=" + palette);
    }

    private static String hex(Object color) {
        return color instanceof Integer value ? String.format("#%06X", value & 0xFFFFFF) : String.valueOf(color);
    }
}
