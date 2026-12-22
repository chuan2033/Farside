package hook.HyperBackscreen.bridge;

import android.content.SharedPreferences;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** 内存里的 SharedPreferences：只支持被测代码用到的读写，调用其它方法会让测试失败。 */
final class MemoryPrefs {
    boolean commitSucceeds = true;
    final Map<String, Object> values = new HashMap<>();
    final SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(
            SharedPreferences.class.getClassLoader(), new Class<?>[]{SharedPreferences.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "contains" -> values.containsKey(args[0]);
                case "getBoolean", "getString" -> values.getOrDefault(args[0], args[1]);
                case "getAll" -> new HashMap<>(values);
                case "edit" -> editor();
                default -> throw new AssertionError(method.getName());
            });

    private SharedPreferences.Editor editor() {
        Map<String, Object> staged = new HashMap<>();
        Set<String> removed = new HashSet<>();
        return (SharedPreferences.Editor) Proxy.newProxyInstance(
                SharedPreferences.Editor.class.getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "putBoolean", "putString" -> { staged.put((String) args[0], args[1]); yield proxy; }
                    case "remove" -> { removed.add((String) args[0]); yield proxy; }
                    case "apply" -> {
                        removed.forEach(values::remove); values.putAll(staged); yield null;
                    }
                    case "commit" -> {
                        if (commitSucceeds) { removed.forEach(values::remove); values.putAll(staged); }
                        yield commitSucceeds;
                    }
                    default -> throw new AssertionError(method.getName());
                });
    }
}
