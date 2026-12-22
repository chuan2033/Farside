package hook.HyperBackscreen.rearmusic

/**
 * 背屏中心进程里「正在播放的歌曲封面」取出的颜色，由 [RearMusicCardHost] 按背屏自带音乐卡片的播放状态
 * 更新，背屏电量环订阅它。没有在播放、或者封面取不出颜色时为 null。只在背屏中心主线程读写。
 */
internal object RearMusicAccent {
    /**
     * 和音乐卡片配套的一套颜色：[base] 是深色底（底轨），线条从 [main] 渐变到 [second]，
     * [highlight] 是亮色（电量数字和充电流光）。
     */
    data class Palette(val base: Int, val main: Int, val second: Int, val highlight: Int)

    /**
     * 一张封面取出的颜色：[vivid] 是封面里最鲜艳的颜色（亮度拉满）；[miPalette] 是自带音乐卡片的小米取色
     * （[HostMiPalette]），只在有订阅者要它时才算，算好之前、或者宿主没有 MiPalette 时为 null；
     * [card] 是 Farside 音乐卡片的配色（[BackdropColors.ring]），显示自带卡片、或者关掉卡片的封面取色时为 null。
     */
    data class Colors(val vivid: Int, val miPalette: Palette? = null, val card: Palette? = null)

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
