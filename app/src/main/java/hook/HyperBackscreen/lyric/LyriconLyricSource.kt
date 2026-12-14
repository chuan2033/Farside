package hook.HyperBackscreen.lyric

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.subscriber.ConnectionListener
import io.github.proify.lyricon.subscriber.LyriconFactory
import io.github.proify.lyricon.subscriber.LyriconSubscriber
import io.github.proify.lyricon.subscriber.ProviderInfo
import io.github.proify.lyricon.subscriber.SimpleActivePlayerListener

/**
 * 词幕（Lyricon）订阅（只用在背屏中心进程里）。
 *
 * 词幕的中心服务跑在 SystemUI 里：订阅端发注册广播把自己的 Binder 交过去，中心服务回执远端服务，
 * 之后推送当前活跃播放器、整首歌词（逐字时间、翻译、音译）和纯文本歌词。连上时中心服务会补发一次当前状态。
 *
 * - 只用歌曲和歌词。中心服务在主屏熄屏（`ACTION_SCREEN_OFF`）后停止推送播放进度，而背屏通常在主屏熄灭时使用，
 *   所以进度和播放状态都以背屏卡片自己的 MediaController 为准；
 * - 歌词的发布方取 `ProviderInfo.playerPackageName`，和 SuperLyric 一样按包名与卡片核对；
 * - 连接超时（词幕没装、模块没生效、中心服务还没启动）时注销，不让库在后台一直重试；中心服务启动完成的广播
 *   到达或背屏桌面回到前台时再连。连上以后中心服务重启由库自己重新注册。
 *
 * 回调在库的线程上，[onLine] / [onStop] 由调用方切回主线程。
 */
internal class LyriconLyricSource(
    private val onLine: (LyricLineUpdate) -> Unit,
    private val onStop: (LyricSession) -> Unit,
    private val log: (String) -> Unit,
    /** 连接状态变化（写进运行状态日志）。 */
    private val onState: (String) -> Unit,
) {
    private val lock = Any()
    private var subscriber: LyriconSubscriber? = null
    /** 调用方要订阅（start 之后、stop 之前）。连接超时后仍为 true，中心服务启动时据此重新连接。 */
    private var wanted = false
    private var connecting = false
    private var connected = false
    private var bootReceiver: BroadcastReceiver? = null
    private var provider: ProviderInfo? = null
    private var song: Song? = null
    private var text: String? = null
    /** 同一首歌只转换一次。 */
    private var mappedSong: Song? = null
    private var mapped: LyriconSongMapper.Mapped? = null

    val isActive: Boolean get() = synchronized(lock) { connecting || connected }

    /** 已连接或正在连接时什么都不做。 */
    fun start(context: Context) {
        val appContext = context.applicationContext
        val target = synchronized(lock) {
            wanted = true
            if (connecting || connected) return
            connecting = true
            subscriber ?: create(appContext).also { subscriber = it }
        }
        ensureBootReceiver(appContext)
        runCatching { target.register() }.onFailure {
            synchronized(lock) { connecting = false }
            log("Lyricon register failed: ${it.javaClass.simpleName}: ${it.message}")
            onState("register_failed: ${it.javaClass.simpleName}")
        }
    }

    /**
     * 中心服务启动完成时发 [ACTION_CENTRAL_BOOT_COMPLETED]。开机时背屏中心常常比 SystemUI 里的中心服务先订阅、
     * 连接超时；库只在仍然期望连接时才响应这条广播，而超时后这里已经注销，所以自己监听，收到就重新连接。
     */
    private fun ensureBootReceiver(context: Context) {
        synchronized(lock) {
            if (bootReceiver != null) return
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context, intent: Intent) {
                    if (intent.action != ACTION_CENTRAL_BOOT_COMPLETED) return
                    val retry = synchronized(lock) { wanted && !connecting && !connected }
                    if (!retry) return
                    log("Lyricon central started, registering again")
                    start(context)
                }
            }
            val registered = runCatching {
                context.registerReceiver(receiver, IntentFilter(ACTION_CENTRAL_BOOT_COMPLETED), Context.RECEIVER_EXPORTED)
            }.onFailure { log("Lyricon boot receiver unavailable: ${it.javaClass.simpleName}") }.isSuccess
            if (registered) bootReceiver = receiver
        }
    }

    fun stop() {
        val target = synchronized(lock) {
            wanted = false
            if (!connecting && !connected) return
            connecting = false
            connected = false
            subscriber
        } ?: return
        runCatching { target.unregister() }
        clear()
        log("Lyricon subscriber unregistered")
        onState("unregistered")
    }

    private fun create(context: Context): LyriconSubscriber =
        LyriconFactory.createSubscriber(context).apply {
            subscribeActivePlayer(playerListener)
            addConnectionListener(connectionListener)
        }

    private val connectionListener = object : ConnectionListener {
        override fun onConnected(subscriber: LyriconSubscriber) = onLinked("connected")

        override fun onReconnected(subscriber: LyriconSubscriber) = onLinked("reconnected")

        override fun onDisconnected(subscriber: LyriconSubscriber) {
            val wasConnected = synchronized(lock) {
                val value = connected
                connected = false
                value
            }
            // 自己注销时 stop() 已经处理过；这里只处理中心服务断开（SystemUI 重启等），库会在中心服务起来后重新注册。
            if (!wasConnected) return
            synchronized(lock) { connecting = true }
            clear()
            log("Lyricon central disconnected")
            onState("disconnected (waiting for the central service)")
        }

        override fun onConnectTimeout(subscriber: LyriconSubscriber) {
            val wasConnecting = synchronized(lock) {
                val value = connecting && !connected
                connecting = false
                value
            }
            if (!wasConnecting) return
            runCatching { subscriber.unregister() }
            log("Lyricon central not reachable")
            onState("unavailable (connect timeout: Lyricon not installed or its System UI scope is not active)")
        }
    }

    private fun onLinked(how: String) {
        synchronized(lock) {
            connecting = false
            connected = true
        }
        log("Lyricon subscriber $how")
        onState(how)
    }

    private val playerListener = object : SimpleActivePlayerListener {
        override fun onActiveProviderChanged(providerInfo: ProviderInfo?) {
            val previous = synchronized(lock) {
                val old = provider
                if (old == providerInfo) return
                provider = providerInfo
                song = null
                text = null
                old
            }
            if (previous != null) onStop(LyricSession(previous.playerPackageName, null))
        }

        override fun onSongChanged(song: Song?) {
            synchronized(lock) {
                this@LyriconLyricSource.song = song
                text = null
            }
            emit()
        }

        override fun onReceiveText(text: String?) {
            synchronized(lock) {
                this@LyriconLyricSource.text = text
                song = null
            }
            emit()
        }
    }

    private fun emit() {
        val (player, current, plain) = synchronized(lock) { Triple(provider, song, text) }
        val publisher = player?.playerPackageName ?: return
        if (current == null && plain.isNullOrBlank()) {
            onStop(LyricSession(publisher, null))
            return
        }
        val result = current?.let(::mappedOf)
        onLine(
            LyricLineUpdate(
                session = LyricSession(publisher, current?.id),
                text = plain,
                title = current?.name?.takeIf { it.isNotBlank() },
                timeline = result?.timeline,
                document = result?.document,
            )
        )
    }

    private fun mappedOf(song: Song): LyriconSongMapper.Mapped = synchronized(lock) {
        mapped?.takeIf { mappedSong === song } ?: LyriconSongMapper.map(song).also {
            mappedSong = song
            mapped = it
        }
    }

    private fun clear() {
        val previous = synchronized(lock) {
            val old = provider
            provider = null
            song = null
            text = null
            mappedSong = null
            mapped = null
            old
        }
        if (previous != null) onStop(LyricSession(previous.playerPackageName, null))
    }
}

/** 词幕中心服务启动完成的广播（库内部常量，协议的一部分）。 */
private const val ACTION_CENTRAL_BOOT_COMPLETED = "io.github.proify.lyricon.lyric.bridge.CENTRAL_BOOT_COMPLETED"

/** 词幕的 [Song] 转成背屏用的时间轴和整首歌词。纯逻辑，单元测试直接覆盖。 */
internal object LyriconSongMapper {
    data class Mapped(val timeline: LyricTimeline?, val document: LyricDocument?)

    fun map(song: Song): Mapped {
        val lines = song.lyrics.orEmpty()
        val title = song.name?.takeIf { it.isNotBlank() }
        val timeline = runCatching {
            LyricTimeline.of(lines.map { TimedLine(it.text, it.begin, it.end) }, title)
        }.getOrNull()
        val document = runCatching {
            LyricDocument.of(
                lines.map { line ->
                    RawLyricLine(
                        text = line.text,
                        start = line.begin,
                        end = line.end,
                        words = line.words.orEmpty().map { LyricWord(it.text.orEmpty(), it.begin, it.end) },
                        translation = line.translation,
                        phonetic = line.roma,
                    )
                },
                title,
            )
        }.getOrNull()
        return Mapped(timeline, document)
    }
}
