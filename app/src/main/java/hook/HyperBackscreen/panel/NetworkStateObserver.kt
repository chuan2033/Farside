package hook.HyperBackscreen.panel

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.view.View
import hook.HyperBackscreen.common.Constants

/** 卡片在屏幕上期间监听 Wi-Fi 或移动数据开关的变化，变化时调用 [refresh]；离开屏幕即注销。 */
internal class NetworkStateObserver(
    private val host: Activity,
    private val type: String,
    private val refresh: () -> Unit,
) : View.OnAttachStateChangeListener {
    private var unregister: (() -> Unit)? = null

    override fun onViewAttachedToWindow(view: View) {
        refresh()
        try {
            unregister = when (type) {
                Constants.PANEL_NETWORK_WIFI -> observeWifi()
                Constants.PANEL_NETWORK_MOBILE_DATA -> observeMobileData()
                else -> null
            }
        } catch (error: Throwable) {
            Log.w(Constants.LOG_TAG, "Rear network state observer unavailable: $type", error)
        }
    }

    override fun onViewDetachedFromWindow(view: View) {
        try {
            unregister?.invoke()
        } catch (_: Throwable) {
            // 已经注销过或服务不可用，没有可清理的内容。
        }
        unregister = null
    }

    private fun observeWifi(): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        host.registerReceiver(receiver, IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION))
        return { host.unregisterReceiver(receiver) }
    }

    private fun observeMobileData(): (() -> Unit)? {
        val subId = SubscriptionManager.getDefaultDataSubscriptionId()
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) return null
        val manager = host.getSystemService(TelephonyManager::class.java)
            ?.createForSubscriptionId(subId) ?: return null
        val callback = object : TelephonyCallback(), TelephonyCallback.UserMobileDataStateListener {
            override fun onUserMobileDataStateChanged(enabled: Boolean) = refresh()
        }
        manager.registerTelephonyCallback(host.mainExecutor, callback)
        return { manager.unregisterTelephonyCallback(callback) }
    }
}
