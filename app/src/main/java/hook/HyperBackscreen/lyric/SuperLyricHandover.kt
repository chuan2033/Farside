package hook.HyperBackscreen.lyric

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.os.IBinder
import android.util.ArrayMap
import hook.HyperBackscreen.bridge.RearCastClient
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RearCastPolicy
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 背屏中心比 SuperLyric 服务先启动时（开机），进程的 ServiceManager 服务缓存里没有 SuperLyric 的两个服务。
 * 这里向 system_server 要它记下的 Binder（见 `SuperLyricRelay`），放进本进程的服务缓存；之后
 * [RearLyricSource] 与 SuperLyric 库照常用 `ServiceManager.getService` 就能拿到。
 *
 * 服务缓存是 `ServiceManager` 里唯一的静态 Map 字段。其它线程读它时不加锁，所以复制一份加上新条目后整体替换，
 * 读的一方看到的总是一份完整的表。
 */
internal object SuperLyricHandover {
    private val requesting = AtomicBoolean(false)
    private val lock = Any()

    /** 同一时间只发一个请求；[onDone] 在主线程回调，参数为是否放进了至少一个服务。 */
    fun request(context: Context, onState: (String) -> Unit, onDone: (Boolean) -> Unit) {
        if (!requesting.compareAndSet(false, true)) return
        RearCastClient.send(context, Constants.REAR_CAST_OP_SUPERLYRIC_BINDER, null) { outcome, _, extras ->
            requesting.set(false)
            val installed = outcome == RearCastPolicy.Outcome.DONE && runCatching { install(extras) }.getOrDefault(false)
            onState(if (installed) "installed" else "not installed: ${outcome.name.lowercase()}")
            onDone(installed)
        }
    }

    private fun install(extras: Bundle?): Boolean {
        if (extras == null) return false
        val additions = mapOf(
            SuperLyricServices.V4 to extras.getBinder(Constants.EXTRA_SUPERLYRIC_V4_BINDER)?.takeIf { it.isBinderAlive },
            SuperLyricServices.LEGACY to extras.getBinder(Constants.EXTRA_SUPERLYRIC_LEGACY_BINDER)?.takeIf { it.isBinderAlive },
        )
        if (additions.values.all { it == null }) return false
        val field = cacheField() ?: return false
        synchronized(lock) {
            @Suppress("UNCHECKED_CAST")
            val current = field.get(null) as? Map<String, IBinder> ?: return false
            // 没有要加的：转交来的服务本进程已经都有。
            val merged = mergeServices(current, additions) ?: return true
            field.set(null, ArrayMap<String, IBinder>(merged.size).apply { putAll(merged) })
        }
        return true
    }

    /**
     * 新表 = 原表加上 [additions] 里非空、原表没有的条目；没有要加的返回 null。原表已有的条目不覆盖。
     */
    fun <V : Any> mergeServices(current: Map<String, V>, additions: Map<String, V?>): Map<String, V>? {
        val missing = additions.filter { (key, value) -> value != null && key !in current }
        if (missing.isEmpty()) return null
        val merged = LinkedHashMap<String, V>(current)
        missing.forEach { (key, value) -> merged[key] = value!! }
        return merged
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun cacheField(): Field? = runCatching {
        Class.forName("android.os.ServiceManager").declaredFields
            .singleOrNull { Modifier.isStatic(it.modifiers) && Map::class.java.isAssignableFrom(it.type) }
            ?.takeIf { !Modifier.isFinal(it.modifiers) }
            ?.apply { isAccessible = true }
    }.getOrNull()
}
