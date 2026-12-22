package hook.HyperBackscreen.panel

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import hook.HyperBackscreen.common.BackgroundTasks
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RearCastPolicy
import java.text.Collator
import java.util.Locale
import java.util.concurrent.RejectedExecutionException

/** 面板应用区的一项。 */
internal class PanelApp(val component: ComponentName, val label: String, val icon: Bitmap?) {
    /** 「包名/类名」，与偏好里保存的写法相同。 */
    val key: String = component.flattenToString()
}

/**
 * 面板应用列表的加载与缓存。进程启动时预加载，面板打开时直接显示；
 * 应用安装、卸载、变更后标记过期，后台重载完成再刷新正在显示的面板。
 * 缓存字段只在主线程读写。
 */
internal object PanelApps {
    private const val TAG = Constants.LOG_TAG
    const val ICON_DP = 40

    private val mainHandler = Handler(Looper.getMainLooper())
    private var cached: List<PanelApp>? = null
    private var cachedKey: String? = null
    private var stale = true
    private var loading = false
    private val waiters = mutableListOf<(List<PanelApp>) -> Unit>()

    /**
     * 有可用缓存时立即回调；缓存缺失、已过期、语言或图标尺寸变化时后台重载，加载完成后再回调一次。
     * [onReady] 为 null 时只预加载。
     */
    fun request(context: Context, iconPx: Int, onReady: ((List<PanelApp>) -> Unit)?) {
        val key = context.resources.configuration.locales.toLanguageTags() + "|" + iconPx
        val hit = cached?.takeIf { cachedKey == key }
        if (hit != null) onReady?.invoke(hit)
        if (hit != null && !stale) return
        if (onReady != null) waiters += onReady
        if (loading) return
        loading = true
        val packageManager = context.packageManager
        val locale = context.resources.configuration.locales[0]
        try {
            BackgroundTasks.execute {
                val apps = try {
                    load(packageManager, locale, iconPx)
                } catch (t: Throwable) {
                    Log.w(TAG, "Panel app list failed", t)
                    emptyList()
                }
                mainHandler.post {
                    cached = apps
                    cachedKey = key
                    stale = false
                    loading = false
                    Log.d(TAG, "Panel apps loaded: ${apps.size}")
                    notifyWaiters(apps)
                }
            }
        } catch (t: RejectedExecutionException) {
            loading = false
            notifyWaiters(cached ?: emptyList())
        }
    }

    /** 按背屏的显示密度预加载（宿主进程启动、应用变化时调用）。 */
    fun preload(context: Context) {
        try {
            val display = context.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Constants.SYSTEM_SECONDARY_DISPLAY_ID) ?: return
            val rear = context.createDisplayContext(display)
            request(rear, rear.dpPx(ICON_DP), null)
        } catch (t: Throwable) {
            Log.w(TAG, "Panel app preload skipped", t)
        }
    }

    /** 应用安装、卸载或变更：缓存过期并在后台重载。 */
    fun invalidate(context: Context) {
        stale = true
        preload(context)
    }

    private fun notifyWaiters(apps: List<PanelApp>) {
        val pending = waiters.toList()
        waiters.clear()
        pending.forEach { it(apps) }
    }

    /** 当前用户的桌面入口：按组件去重、排除模块与宿主等包、按本地化名称排序，图标按显示尺寸转成位图。 */
    private fun load(packageManager: PackageManager, locale: Locale?, iconPx: Int): List<PanelApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val collator = Collator.getInstance(locale ?: Locale.getDefault())
        return packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            .asSequence()
            .filter { it.activityInfo != null && !RearCastPolicy.isExcludedPackage(it.activityInfo.packageName) }
            .distinctBy { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
            .map { info ->
                val label = runCatching { info.loadLabel(packageManager).toString() }
                    .getOrDefault(info.activityInfo.packageName)
                info to label
            }
            .sortedWith { a, b -> collator.compare(a.second, b.second) }
            .map { (info, label) ->
                PanelApp(
                    ComponentName(info.activityInfo.packageName, info.activityInfo.name),
                    label,
                    runCatching { toBitmap(info.loadIcon(packageManager), iconPx) }.getOrNull(),
                )
            }
            .toList()
    }

    private fun toBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }
}
