package hook.HyperBackscreen.hook.util;

import androidx.annotation.NonNull;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * 一个作用域要装的全部 Hook，按添加顺序逐步执行。
 *
 * <p>每一步互不影响：某一步抛出异常或目标类缺失，其余步骤照常安装。装好的步骤不再重复执行，
 * 没装好的留到下一次 {@link #run}（宿主可能用另一个 ClassLoader 再次回调）。
 */
public final class HookSteps {
    /** 返回 true 表示这一步已结束；false 表示目标类在这个 ClassLoader 里还看不到，下次再试。 */
    public interface Step {
        boolean install(@NonNull ClassLoader classLoader) throws Throwable;
    }

    /** 自己处理目标缺失、执行一次就结束的步骤。 */
    public interface Installer {
        void install(@NonNull ClassLoader classLoader) throws Throwable;
    }

    private final Map<String, Step> pending = new LinkedHashMap<>();

    @NonNull
    public HookSteps add(@NonNull String name, @NonNull Installer installer) {
        return addWhenReady(name, classLoader -> {
            installer.install(classLoader);
            return true;
        });
    }

    @NonNull
    public synchronized HookSteps addWhenReady(@NonNull String name, @NonNull Step step) {
        if (pending.put(name, step) != null) throw new IllegalArgumentException("Duplicate hook step: " + name);
        return this;
    }

    public synchronized boolean isDone() {
        return pending.isEmpty();
    }

    /** 执行还没装好的步骤；异常交给 [onFailure]（步骤名、原因），不向外抛出。 */
    public synchronized void run(@NonNull ClassLoader classLoader, @NonNull BiConsumer<String, Throwable> onFailure) {
        Iterator<Map.Entry<String, Step>> steps = pending.entrySet().iterator();
        while (steps.hasNext()) {
            Map.Entry<String, Step> step = steps.next();
            try {
                if (step.getValue().install(classLoader)) steps.remove();
            } catch (Throwable error) {
                onFailure.accept(step.getKey(), error);
            }
        }
    }

    /** 还没装好的步骤名，写日志用。 */
    @NonNull
    public synchronized String pendingNames() {
        return String.join(", ", pending.keySet());
    }
}
