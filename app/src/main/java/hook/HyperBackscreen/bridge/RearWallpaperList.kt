package hook.HyperBackscreen.bridge

import android.content.Context

/**
 * 背屏中心报告的背屏壁纸列表（壁纸 id，按列表顺序）与当前壁纸，供场景设置页按「第几张」选择。
 * 只是最近一次报告的记录，不是设置，不进备份。
 */
object RearWallpaperList {
    data class Snapshot(val ids: List<Int>, val current: Int?)

    private const val PREFS = "rear_wallpapers"
    private const val KEY_IDS = "ids"
    private const val KEY_CURRENT = "current"
    private const val MAX_WALLPAPERS = 200

    // 背屏中心可能在用户解锁前上报，记录放在设备加密存储里。
    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun store(context: Context, ids: IntArray?, current: Int?): Boolean {
        if (ids == null || ids.isEmpty() || ids.size > MAX_WALLPAPERS) return false
        return prefs(context).edit()
            .putString(KEY_IDS, ids.joinToString(","))
            .apply { if (current == null) remove(KEY_CURRENT) else putInt(KEY_CURRENT, current) }
            .commit()
    }

    @JvmStatic
    fun read(context: Context): Snapshot {
        val prefs = prefs(context)
        val ids = prefs.getString(KEY_IDS, null).orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
        val current = if (prefs.contains(KEY_CURRENT)) prefs.getInt(KEY_CURRENT, 0) else null
        return Snapshot(ids, current)
    }
}
