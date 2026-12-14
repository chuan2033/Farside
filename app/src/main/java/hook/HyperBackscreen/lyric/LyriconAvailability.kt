package hook.HyperBackscreen.lyric

import android.content.Context
import android.content.pm.PackageManager
import io.github.proify.lyricon.subscriber.ConnectionListener
import io.github.proify.lyricon.subscriber.LyriconFactory
import io.github.proify.lyricon.subscriber.LyriconSubscriber
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 模块 App 里检测词幕是否可用（界面提示与反馈日志用）。
 *
 * 词幕中心服务对订阅方不做限制，模块 App 能连上，背屏中心也能连上。检测时真的注册一次订阅端，
 * 等到连上或超时（库内 3 秒）后销毁。会阻塞几秒，调用方放后台线程。
 */
internal enum class LyriconAvailability {
    /** 没装词幕。 */
    NOT_INSTALLED,

    /** 装了但连不上中心服务：没在 LSPosed 里启用、没勾系统界面，或还没重启系统界面。 */
    SERVICE_UNAVAILABLE,

    CONNECTED;

    companion object {
        const val PACKAGE = "io.github.proify.lyricon"

        /** 比库内的连接超时（3 秒）多留一点。 */
        private const val WAIT_SECONDS = 5L

        fun detect(context: Context): LyriconAvailability {
            val installed = runCatching {
                context.packageManager.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
            }.isSuccess
            return from(installed, connects(context.applicationContext))
        }

        /** 纯判定：连得上就以连接为准（中心服务也可能由其他应用提供），否则看有没有安装。 */
        fun from(installed: Boolean, connected: Boolean): LyriconAvailability = when {
            connected -> CONNECTED
            installed -> SERVICE_UNAVAILABLE
            else -> NOT_INSTALLED
        }

        private fun connects(context: Context): Boolean {
            val done = CountDownLatch(1)
            var connected = false
            val subscriber = LyriconFactory.createSubscriber(context)
            subscriber.addConnectionListener(object : ConnectionListener {
                override fun onConnected(subscriber: LyriconSubscriber) {
                    connected = true
                    done.countDown()
                }

                override fun onReconnected(subscriber: LyriconSubscriber) = onConnected(subscriber)

                override fun onDisconnected(subscriber: LyriconSubscriber) = Unit

                override fun onConnectTimeout(subscriber: LyriconSubscriber) = done.countDown()
            })
            return try {
                subscriber.register()
                done.await(WAIT_SECONDS, TimeUnit.SECONDS)
                connected
            } finally {
                subscriber.destroy()
            }
        }
    }
}
