package hook.HyperBackscreen.rearmusic

/**
 * 背屏中心进程里「正在播放的歌曲封面」取出的颜色，由 [RearMusicCardHost] 按背屏自带音乐卡片的播放状态
 * 更新，背屏电量环订阅它。没有在播放、或者封面取不出颜色时为 null。只在背屏中心主线程读写。
 */
internal object RearMusicAccent {
    /**
     * 一张封面的两种取色：[vivid] 是封面里最鲜艳的颜色（亮度拉满），[miPalette] 是小米取色
     * （[HostMiPalette]）；小米取色只在有订阅者要它时才算，算好之前、或者宿主没有 MiPalette 时为 null。
     */
    data class Colors(val vivid: Int, val miPalette: Int? = null)

    fun interface Listener {
        fun onAccentChanged(colors: Colors?)
    }

    private val listeners = LinkedHashMap<Listener, Boolean>()

    var colors: Colors? = null
        private set

    /** 有订阅者要小米取色、当前封面还没算时调用（[RearMusicCardHost] 设置）。 */
    var miPaletteRequest: (() -> Unit)? = null

    /** 有没有订阅者要小米取色。 */
    val wantsMiPalette: Boolean get() = listeners.values.any { it }

    fun addListener(listener: Listener, wantsMiPalette: Boolean = false) {
        listeners[listener] = wantsMiPalette
        if (wantsMiPalette && colors != null && colors?.miPalette == null) {
            runCatching { miPaletteRequest?.invoke() }
        }
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    fun publish(next: Colors?) {
        if (next == colors) return
        colors = next
        listeners.keys.toList().forEach { listener ->
            runCatching { listener.onAccentChanged(next) }
        }
    }
}
