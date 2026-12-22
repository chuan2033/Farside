package hook.HyperBackscreen.rearmusic

/**
 * 背屏中心进程里给电量环用的音乐颜色，由 [RearMusicCardHost] 更新，背屏电量环订阅它。只在背屏中心主线程读写。
 *
 * - [card]：正在用 Farside 音乐卡片时，和卡片此刻的背景配套的颜色；没有用这张卡片时为 null。
 * - [colors]：正在播放的歌曲封面取出的颜色，按背屏自带音乐卡片的播放状态更新；没有在播放、或者封面取不出颜色时为 null。
 */
internal object RearMusicAccent {
    /**
     * 和音乐卡片配套的一套颜色：[base] 是深色底（底轨），线条从 [main] 渐变到 [second]，
     * [highlight] 是亮色（电量数字和充电流光）。
     */
    data class Palette(val base: Int, val main: Int, val second: Int, val highlight: Int)

    /**
     * 一张封面取出的颜色：[vivid] 是封面里最鲜艳的颜色（亮度拉满）；[miPalette] 是自带音乐卡片的小米取色
     * （[HostMiPalette]），只在有订阅者要它时才算，算好之前、或者宿主没有 MiPalette 时为 null。
     */
    data class Colors(val vivid: Int, val miPalette: Palette? = null)

    fun interface Listener {
        /** [card] 或 [colors] 变了。 */
        fun onAccentChanged()
    }

    private val listeners = LinkedHashMap<Listener, Boolean>()

    var card: Palette? = null
        private set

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
        notifyListeners()
    }

    fun publishCard(next: Palette?) {
        if (next == card) return
        card = next
        notifyListeners()
    }

    private fun notifyListeners() {
        listeners.keys.toList().forEach { listener -> runCatching { listener.onAccentChanged() } }
    }
}
