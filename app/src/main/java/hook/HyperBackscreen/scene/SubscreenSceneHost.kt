package hook.HyperBackscreen.scene

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.util.Log
import hook.HyperBackscreen.batteryring.BatteryRingHost
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RuntimeStateReporter
import hook.HyperBackscreen.common.SceneRules
import hook.HyperBackscreen.rearmusic.RearMusicCardHost
import io.github.libxposed.api.XposedModule

/**
 * 背屏中心里的场景计算：电量环、Farside 音乐卡片与背屏壁纸。在主线程运行；任何异常只记日志。
 */
object SubscreenSceneHost {
    private const val LOG_LABEL = "Scene"
    private var engine: SceneEngine? = null

    @JvmStatic
    fun start(module: XposedModule, context: Context) {
        if (engine != null) return
        val app = context.applicationContext ?: context
        val log: (String, Throwable?) -> Unit = { message, error ->
            if (error == null) module.log(Log.WARN, Constants.LOG_TAG, "$LOG_LABEL: $message")
            else module.log(Log.WARN, Constants.LOG_TAG, "$LOG_LABEL: $message", error)
        }
        try {
            SceneWallpaperHost.setLogger { module.log(Log.INFO, Constants.LOG_TAG, "$LOG_LABEL: $it") }
            val created = SceneEngine(
                context = app,
                handler = Handler(Looper.getMainLooper()),
                readRules = { SceneRules.decode(PrefsBridge.readSceneRules(module)) },
                log = log,
                onOverridesChanged = { previous, next, state ->
                    val described = SceneRules.describe(state, next)
                    RuntimeStateReporter.report(module, "scene.subscreen", described)
                    module.log(Log.INFO, Constants.LOG_TAG, "$LOG_LABEL: $described")
                    if (previous.batteryRing != next.batteryRing) BatteryRingHost.refreshForScene()
                    if (previous.musicCard != next.musicCard) RearMusicCardHost.refreshForScene()
                    if (previous.wallpaperId != next.wallpaperId) SceneWallpaperHost.sync()
                },
            )
            engine = created
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context, intent: Intent) {
                    intent.getStringExtra(Constants.EXTRA_PREFERENCE_VALUE)?.let {
                        PrefsBridge.setRemoteStringOverride(Constants.KEY_SCENE_RULES, it)
                    }
                    created.reload()
                }
            }, IntentFilter(Constants.ACTION_SYNC_SCENES), Constants.PERMISSION_SYNC_HOST, null,
                Context.RECEIVER_EXPORTED)
            created.reload()
        } catch (error: Throwable) {
            log("subscreen host unavailable", error)
            RuntimeStateReporter.report(module, "scene.subscreen", "disabled: ${error.javaClass.simpleName}")
        }
    }
}
