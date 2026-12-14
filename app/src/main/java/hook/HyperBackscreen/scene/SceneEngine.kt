package hook.HyperBackscreen.scene

import android.content.Context
import android.os.Handler
import hook.HyperBackscreen.common.SceneOverrides
import hook.HyperBackscreen.common.SceneRule
import hook.HyperBackscreen.common.SceneRules
import hook.HyperBackscreen.common.SceneState

/**
 * 一个进程里的场景计算：读规则、按规则监听环境信号、状态或规则变化时重新解析，结果写进 [SceneRuntime]，
 * 有变化时回调 [onOverridesChanged]（旧值, 新值）。全部方法在 [handler] 线程调用。
 */
internal class SceneEngine(
    context: Context,
    private val handler: Handler,
    private val readRules: () -> List<SceneRule>,
    private val log: (String, Throwable?) -> Unit,
    private val onOverridesChanged: (SceneOverrides, SceneOverrides, SceneState) -> Unit,
) {
    private var rules: List<SceneRule> = emptyList()
    private val monitor = SceneMonitor(context, handler, log) { evaluate() }

    /** 启动或规则变化时调用：重新读规则、调整监听、重新解析。 */
    fun reload() {
        rules = try {
            readRules()
        } catch (error: Throwable) {
            log("scene rules unavailable", error)
            emptyList()
        }
        monitor.update(SceneRules.signals(rules))
        evaluate()
    }

    private fun evaluate() {
        val state = monitor.state
        val next = SceneRules.resolve(rules, state)
        val previous = SceneRuntime.overrides
        if (next == previous) return
        SceneRuntime.overrides = next
        try {
            onOverridesChanged(previous, next, state)
        } catch (error: Throwable) {
            log("scene apply failed", error)
        }
    }

    fun post(action: () -> Unit) {
        handler.post(action)
    }
}
