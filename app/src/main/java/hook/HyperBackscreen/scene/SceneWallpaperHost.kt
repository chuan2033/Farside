package hook.HyperBackscreen.scene

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import hook.HyperBackscreen.common.BackgroundTasks
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.SceneWallpaperPolicy
import java.lang.ref.WeakReference

/**
 * 背屏中心主面板上的场景壁纸：进入替换壁纸的场景时记下原来的壁纸并切换，离开时切回去
 * （规则见 [SceneWallpaperPolicy]）。原来的壁纸记在宿主自己的偏好里，宿主进程重启后仍能恢复。
 * 场景壁纸显示期间暂停定时换壁纸。全部方法在主线程调用。
 */
object SceneWallpaperHost {
    /** 由 Hook 侧实现：读当前壁纸、壁纸列表，切到指定壁纸。 */
    interface Applier {
        fun currentId(panel: View): Int?
        fun ids(panel: View): List<Int>
        /** 发起切换；面板正在编辑、显示快捷面板或不在首页状态时返回 false，稍后再试。 */
        fun switchTo(panel: View, id: Int): Boolean
    }

    private const val PREFS = "farside_scene"
    private const val KEY_SAVED = "wallpaper_saved"
    private const val KEY_APPLIED = "wallpaper_applied"
    /** 发起切换后，宿主提交选中项之前当前壁纸还是旧的；这段时间里不把差异当作用户换了壁纸。 */
    private const val SWITCH_SETTLE_MS = 5_000L

    private var panelRef = WeakReference<View>(null)
    private var applier: Applier? = null
    private var switchedAt = 0L
    private var lastReport: Pair<List<Int>, Int?>? = null
    private var log: (String) -> Unit = {}

    @JvmStatic
    fun setLogger(logger: (String) -> Unit) {
        log = logger
    }

    /** 场景壁纸正在显示：定时换壁纸暂停。 */
    @JvmStatic
    fun holding(): Boolean {
        val panel = panelRef.get() ?: return false
        return prefs(panel.context).contains(KEY_APPLIED)
    }

    /** 主面板恢复、状态变化或提交了选中项时调用。 */
    @JvmStatic
    fun attach(panel: View, applier: Applier) {
        panelRef = WeakReference(panel)
        this.applier = applier
        report(panel, applier)
        sync()
    }

    @JvmStatic
    fun detach(panel: View) {
        if (panelRef.get() === panel) {
            panelRef = WeakReference(null)
            applier = null
        }
    }

    /** 场景变化或面板状态变化后对一次壁纸。 */
    @JvmStatic
    fun sync() {
        val panel = panelRef.get() ?: return
        val applier = applier ?: return
        try {
            val prefs = prefs(panel.context)
            val saved = prefs.getInt(KEY_SAVED, Int.MIN_VALUE).takeIf { prefs.contains(KEY_SAVED) }
            val applied = prefs.getInt(KEY_APPLIED, Int.MIN_VALUE).takeIf { prefs.contains(KEY_APPLIED) }
            val current = applier.currentId(panel)
            val desired = SceneRuntime.overrides.wallpaperId
            if (applied != null && current != applied &&
                SystemClock.elapsedRealtime() - switchedAt < SWITCH_SETTLE_MS) return
            val ids = applier.ids(panel)
            val step = SceneWallpaperPolicy.step(desired, current, saved, applied) { it in ids }
            val target = step.switchTo
            if (target != null) {
                if (!applier.switchTo(panel, target)) return
                switchedAt = SystemClock.elapsedRealtime()
                log("scene wallpaper switch: $current -> $target (desired=$desired)")
            }
            if (step.saved == saved && step.applied == applied) return
            prefs.edit().apply {
                if (step.saved == null) remove(KEY_SAVED) else putInt(KEY_SAVED, step.saved)
                if (step.applied == null) remove(KEY_APPLIED) else putInt(KEY_APPLIED, step.applied)
            }.apply()
        } catch (error: Throwable) {
            log("scene wallpaper sync failed: $error")
        }
    }

    // 背屏中心在用户解锁前就启动，记录放在设备加密存储里，解锁前后都能读写。
    private fun prefs(context: Context) =
        (context.applicationContext ?: context).createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 把壁纸列表报给模块 App（场景设置页按第几张选壁纸）；和上次一样时不报。 */
    private fun report(panel: View, applier: Applier) {
        val ids = runCatching { applier.ids(panel) }.getOrNull() ?: return
        val current = runCatching { applier.currentId(panel) }.getOrNull()
        if (ids.isEmpty() || lastReport == ids to current) return
        lastReport = ids to current
        val app = panel.context.applicationContext ?: panel.context
        runCatching {
            BackgroundTasks.execute {
                runCatching {
                    app.contentResolver.call(
                        Uri.parse("content://${Constants.PANEL_PREFERENCE_AUTHORITY}"),
                        Constants.PANEL_WALLPAPER_METHOD_REPORT, null,
                        Bundle().apply {
                            putIntArray(Constants.EXTRA_REAR_WALLPAPER_IDS, ids.toIntArray())
                            if (current != null) putInt(Constants.EXTRA_REAR_WALLPAPER_CURRENT, current)
                        },
                    )
                }.onFailure { log("rear wallpaper report failed: $it") }
            }
        }
    }
}
