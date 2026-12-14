package hook.HyperBackscreen.scene

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.BatteryManager
import android.os.Handler
import hook.HyperBackscreen.common.SceneSignals
import hook.HyperBackscreen.common.SceneState
import java.util.Calendar

/**
 * 监听场景用到的环境信号，状态变化时在 [handler] 线程回调 [onChanged]。只注册 [update] 要求的几项，
 * 不需要的信号不注册。全部方法在 [handler] 线程调用；注册失败只让那一项保持 false。
 */
internal class SceneMonitor(
    private val context: Context,
    private val handler: Handler,
    private val log: (String, Throwable?) -> Unit,
    private val onChanged: (SceneState) -> Unit,
) {
    private var signals = SceneSignals.NONE
    var state = SceneState()
        private set

    private val audio: AudioManager? by lazy { context.getSystemService(AudioManager::class.java) }

    private var timeReceiver: BroadcastReceiver? = null
    private var batteryReceiver: BroadcastReceiver? = null
    private var deviceCallback: AudioDeviceCallback? = null
    private var playbackCallback: AudioManager.AudioPlaybackCallback? = null
    private val musicCheck = Runnable { refresh() }

    fun update(next: SceneSignals) {
        if (next == signals) {
            refresh()
            return
        }
        signals = next
        if (next.time) registerTime() else unregister(timeReceiver).also { timeReceiver = null }
        if (next.charging) registerBattery() else unregister(batteryReceiver).also { batteryReceiver = null }
        if (next.audioDevice) registerDevices() else unregisterDevices()
        if (next.musicPlaying) registerPlayback() else unregisterPlayback()
        refresh()
    }

    fun stop() = update(SceneSignals.NONE)

    /** 重新读一遍各项状态；有变化时回调。 */
    fun refresh() {
        val next = SceneState(
            minuteOfDay = if (signals.time) minuteOfDay() else null,
            charging = signals.charging && charging(),
            audioDevice = signals.audioDevice && audioDeviceConnected(),
            musicPlaying = signals.musicPlaying && musicActive(),
        )
        if (next == state) return
        state = next
        onChanged(next)
    }

    private fun minuteOfDay(): Int {
        val now = Calendar.getInstance()
        return now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    }

    private fun charging(): Boolean = runCatching {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }.getOrDefault(false)

    private fun audioDeviceConnected(): Boolean = runCatching {
        audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in AUDIO_OUTPUT_TYPES } == true
    }.getOrDefault(false)

    private fun musicActive(): Boolean = runCatching { audio?.isMusicActive == true }.getOrDefault(false)

    private fun registerTime() {
        if (timeReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        if (register(receiver, filter)) timeReceiver = receiver
    }

    private fun registerBattery() {
        if (batteryReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (register(receiver, filter)) batteryReceiver = receiver
    }

    private fun register(receiver: BroadcastReceiver, filter: IntentFilter): Boolean = try {
        context.registerReceiver(receiver, filter, null, handler, Context.RECEIVER_NOT_EXPORTED)
        true
    } catch (error: Throwable) {
        log("scene receiver unavailable", error)
        false
    }

    private fun unregister(receiver: BroadcastReceiver?) {
        receiver ?: return
        runCatching { context.unregisterReceiver(receiver) }
    }

    private fun registerDevices() {
        if (deviceCallback != null) return
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refresh()
        }
        try {
            audio?.registerAudioDeviceCallback(callback, handler) ?: return
            deviceCallback = callback
        } catch (error: Throwable) {
            log("audio device callback unavailable", error)
        }
    }

    private fun unregisterDevices() {
        val callback = deviceCallback ?: return
        deviceCallback = null
        runCatching { audio?.unregisterAudioDeviceCallback(callback) }
    }

    private fun registerPlayback() {
        if (playbackCallback != null) return
        val callback = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                // 播放器状态变化和音频流实际开始或停止之间有一点延迟，稍后再读一次是否在播放音乐。
                handler.removeCallbacks(musicCheck)
                handler.postDelayed(musicCheck, MUSIC_SETTLE_MS)
            }
        }
        try {
            audio?.registerAudioPlaybackCallback(callback, handler) ?: return
            playbackCallback = callback
        } catch (error: Throwable) {
            log("audio playback callback unavailable", error)
        }
    }

    private fun unregisterPlayback() {
        handler.removeCallbacks(musicCheck)
        val callback = playbackCallback ?: return
        playbackCallback = null
        runCatching { audio?.unregisterAudioPlaybackCallback(callback) }
    }

    companion object {
        private const val MUSIC_SETTLE_MS = 600L

        /** 算作「耳机或蓝牙音频」的输出设备。 */
        @JvmField
        val AUDIO_OUTPUT_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
    }
}
