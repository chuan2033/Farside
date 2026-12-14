package hook.HyperBackscreen.scene

import hook.HyperBackscreen.common.SceneOverrides

/**
 * 本进程当前的场景替换值。由 [SceneEngine] 在锁外算好写入，读的地方（包括 PMS 锁内的超时 Hook）只读这个值。
 */
object SceneRuntime {
    @Volatile
    @JvmStatic
    var overrides: SceneOverrides = SceneOverrides.NONE
        internal set

    /** 背屏息屏时间（毫秒）：场景替换了就用场景的，否则用原设置。 */
    @JvmStatic
    fun screenOffTimeoutMillis(base: Long): Long = overrides.screenOffTimeoutMs ?: base

    @JvmStatic
    fun batteryRing(base: Boolean): Boolean = overrides.batteryRing ?: base

    @JvmStatic
    fun musicCard(base: Boolean): Boolean = overrides.musicCard ?: base
}
