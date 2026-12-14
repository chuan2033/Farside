package hook.HyperBackscreen.common

import android.util.Log
import io.github.libxposed.api.XposedModule
import java.util.concurrent.ConcurrentHashMap

/**
 * 宿主进程里记录功能运行状态：同一个键的值变化时写一条 [RuntimeStateLog] 格式的 INFO 日志，没变化不写。
 * 正式版也写，反馈日志包据此汇总出 `runtime-state.txt`。任意线程可调用，失败只丢掉这一条。
 */
object RuntimeStateReporter {
    private val last = ConcurrentHashMap<String, String>()

    @JvmStatic
    fun report(module: XposedModule?, key: String, value: String) {
        runCatching {
            val clean = RuntimeStateLog.sanitize(value)
            if (last.put(key, clean) == clean) return
            val message = RuntimeStateLog.format(System.currentTimeMillis(), key, clean)
            if (module != null) module.log(Log.INFO, Constants.LOG_TAG, message)
            else Log.println(Log.INFO, Constants.LOG_TAG, message)
        }
    }
}
