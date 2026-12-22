package hook.HyperBackscreen.ui.state

import android.content.res.Resources
import hook.HyperBackscreen.R
import hook.HyperBackscreen.app.ModuleApp
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.ui.components.UiFeedback
import hook.HyperBackscreen.ui.util.scopeActionCommands
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 停止（或重启）作用域进程，让宿主重新读取偏好。 */
internal class ScopeRefresher(
    private val scope: CoroutineScope,
    private val feedback: UiFeedback,
    private val resources: () -> Resources,
) {
    /**
     * 偏好的远程写入在 PrefsBridge 的后台队列里异步提交，停止宿主前先在 IO 线程等它写完，
     * 否则宿主重启后可能读到旧值。[afterPreferenceWrite] 为 true（改设置触发）且模块服务未连接时，
     * 新值只暂存在本机、宿主读不到，重启没有意义，改为提示「已暂存」。
     * [announceSuccess] 为 false 时成功不弹提示（例如恢复配置已经有自己的结果提示）。
     */
    fun refresh(
        packageNames: Collection<String>,
        allowSystemReboot: Boolean = false,
        afterPreferenceWrite: Boolean = true,
        announceSuccess: Boolean = true,
    ) {
        val reboot = allowSystemReboot && Constants.SYSTEM_PACKAGE in packageNames
        if (afterPreferenceWrite && ModuleApp.getService() == null) {
            feedback.show(resources().getString(R.string.settings_saved_pending))
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                PrefsBridge.awaitRemoteWrites(RemoteWriteAwaitMillis)
                val commands = scopeActionCommands(packageNames.toList(), allowSystemReboot)
                commands != null && commands.map { execute(it) }.all { it }
            }
            val text = resources()
            if (ok) {
                if (announceSuccess) {
                    feedback.show(text.getString(if (reboot) R.string.restart_device_success else R.string.restart_success))
                }
            } else {
                feedback.show(
                    text.getString(if (reboot) R.string.restart_device_failed else R.string.restart_failed),
                    text.getString(R.string.common_retry),
                ) { refresh(packageNames, allowSystemReboot, afterPreferenceWrite) }
            }
        }
    }

    private fun execute(command: Array<String>): Boolean = try {
        val process = Runtime.getRuntime().exec(command)
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            process.destroy()
            false
        } else {
            process.exitValue() == 0
        }
    } catch (_: Exception) {
        false
    }

    private companion object {
        /** 停止宿主前等待远程偏好写完的上限。 */
        const val RemoteWriteAwaitMillis = 3000L
    }
}
