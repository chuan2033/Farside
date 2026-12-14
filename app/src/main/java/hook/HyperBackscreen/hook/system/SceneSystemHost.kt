package hook.HyperBackscreen.hook.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.util.Log
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RuntimeStateReporter
import hook.HyperBackscreen.common.SceneRules
import hook.HyperBackscreen.hook.ModuleMain
import hook.HyperBackscreen.scene.SceneEngine

/**
 * system_server 里的场景计算，只负责背屏息屏时间：结果写进 SceneRuntime，超时 Hook（PMS 锁内）只读那个值。
 * 在投放 HandlerThread 上运行，环境信号与规则同步广播都在这条线程上处理；任何异常只记日志。
 *
 * 背屏息屏时间变化后在 PMS 下一次重算超时时生效：插拔电源时系统立刻重算，其它条件在下一次用户操作或
 * 原定的超时检查时生效。
 */
internal object SceneSystemHost {
    private const val LOG_LABEL = "Scene"
    private var engine: SceneEngine? = null

    @JvmStatic
    fun start(module: ModuleMain, context: Context, handler: Handler) {
        if (engine != null) return
        try {
            val created = SceneEngine(
                context = context,
                handler = handler,
                readRules = { SceneRules.decode(PrefsBridge.readSceneRules(module)) },
                log = { message, error ->
                    if (error == null) module.log(Log.WARN, Constants.LOG_TAG, "$LOG_LABEL: $message")
                    else module.log(Log.WARN, Constants.LOG_TAG, "$LOG_LABEL: $message", error)
                },
                onOverridesChanged = { previous, next, state ->
                    if (previous.screenOffTimeoutMs != next.screenOffTimeoutMs) {
                        module.log(Log.INFO, Constants.LOG_TAG,
                            "$LOG_LABEL: rear screen off timeout " + (next.screenOffTimeoutMs ?: "settings"))
                    }
                    RuntimeStateReporter.report(module, "scene.system", SceneRules.describe(state, next))
                },
            )
            engine = created
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context, intent: Intent) {
                    intent.getStringExtra(Constants.EXTRA_PREFERENCE_VALUE)?.let {
                        PrefsBridge.setRemoteStringOverride(Constants.KEY_SCENE_RULES, it)
                    }
                    created.reload()
                }
            }, IntentFilter(Constants.ACTION_SYNC_SCENES), Constants.PERMISSION_SYNC_HOST, handler,
                Context.RECEIVER_EXPORTED)
            created.reload()
            module.log(Log.INFO, Constants.LOG_TAG, "$LOG_LABEL: system host started")
        } catch (error: Throwable) {
            module.log(Log.ERROR, Constants.LOG_TAG, "$LOG_LABEL: system host unavailable", error)
            RuntimeStateReporter.report(module, "scene.system", "disabled: ${error.javaClass.simpleName}")
        }
    }
}
