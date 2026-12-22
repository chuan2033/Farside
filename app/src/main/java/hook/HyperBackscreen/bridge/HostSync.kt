package hook.HyperBackscreen.bridge

import android.content.Context
import android.content.Intent
import hook.HyperBackscreen.common.Constants

/**
 * 通知背屏中心某项偏好已变，让它不重启就生效。
 *
 * 偏好提交到 LSPosed 之后再发；接收端要求发送方持有模块签名权限。
 */
internal object HostSync {
    /** 电量环与长按编辑共用同一条广播。 */
    fun batteryRing(context: Context, key: String, value: Boolean) {
        context.sendBroadcast(intent(Constants.ACTION_SYNC_BATTERY_RING, key).putExtra(Constants.EXTRA_PREFERENCE_VALUE, value))
    }

    /** 歌词和音乐卡片的开关（总开关、AOD 显示、卡片、进度条）。 */
    fun rearLyric(context: Context, key: String, value: Boolean) {
        context.sendBroadcast(intent(Constants.ACTION_SYNC_REAR_LYRIC, key).putExtra(Constants.EXTRA_PREFERENCE_VALUE, value))
    }

    /** 歌词和音乐卡片的字符串偏好（来源、样式、按应用设置、卡片取色）。 */
    fun rearLyric(context: Context, key: String, value: String) {
        context.sendBroadcast(intent(Constants.ACTION_SYNC_REAR_LYRIC, key).putExtra(Constants.EXTRA_PREFERENCE_VALUE, value))
    }

    fun autoWallpaper(context: Context, intervalMinutes: Int) {
        context.sendBroadcast(
            Intent(Constants.ACTION_SYNC_AUTO_WALLPAPER)
                .setPackage(Constants.TARGET_PACKAGE)
                .putExtra(Constants.EXTRA_INTERVAL_MINUTES, intervalMinutes)
        )
    }

    private fun intent(action: String, key: String) = Intent(action)
        .setPackage(Constants.TARGET_PACKAGE)
        .putExtra(Constants.EXTRA_PREFERENCE_KEY, key)
}
