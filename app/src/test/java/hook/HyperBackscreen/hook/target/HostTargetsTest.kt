package hook.HyperBackscreen.hook.target

import hook.HyperBackscreen.common.Constants
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 在真实宿主 APK 上逐条验证定位特征：每个目标必须恰好命中一个，成员也能按签名认出来。
 *
 * 样本放在 `.tmp/host/<任意子目录>/`，文件名为 `subscreencenter.apk`、`thememanager.apk`、
 * `personalassistant.apk`；没有样本时跳过。换目录用 `-Dhost.apk.dir=<目录>`。单独运行：
 * `gradlew :app:testDebugUnitTest --tests "hook.HyperBackscreen.hook.target.HostTargetsTest"`
 */
class HostTargetsTest {

    @Test
    fun rearCenterTargetsAreUnique() = forEachHost("subscreencenter.apk") { dex ->
        val found = SubScreenTargets.all.associate { it.id to dex.unique(it) }
        fun owner(target: ClassTarget) = found.getValue(target.id)

        dex.unique(SubScreenTargets.deviceConfigAppWidget(owner(SubScreenTargets.DEVICE_CONFIG).name))
        dex.unique(SubScreenTargets.launcherGesturePrecheck(owner(SubScreenTargets.LAUNCHER_GESTURE).name))

        val entry = owner(SubScreenTargets.LAUNCHER_ENTRY)
        val listManager = owner(SubScreenTargets.APP_LIST_MANAGER)
        assertNotNull("app list", SubScreenMembers.appList(listManager, entry))
        assertNotNull("entry exporter", SubScreenMembers.entryExporter(listManager, entry))
        assertNotNull(
            "list callback",
            SubScreenMembers.appListCallback(owner(SubScreenTargets.APP_LIST_LISTENER), entry)
        )
        assertNotNull("holder entry", SubScreenMembers.holderEntry(owner(SubScreenTargets.LAUNCHER_HOLDER), entry))
        assertNotNull("entry name", SubScreenMembers.entryNameSetter(entry))
        assertNotNull("guide hidden", SubScreenMembers.guideHidden(owner(SubScreenTargets.GUIDE_SETTINGS)))
    }

    @Test
    fun mainPanelAnchorsAreUnique() = forEachHost("subscreencenter.apk") { dex ->
        val signatures = MainPanelAnchors.all.associateWith { dex.signaturesUsing(Constants.HOOK_CLASS_MAIN_PANEL, it) }

        signatures.forEach { (anchor, hits) -> assertEquals("$anchor -> $hits", 1, hits.size) }
        listOf(MainPanelAnchors.RESUME, MainPanelAnchors.PAUSE, MainPanelAnchors.DESTROY).forEach {
            assertEquals(it, listOf("void()"), signatures[it])
        }
        assertEquals(listOf("void(boolean)"), signatures[MainPanelAnchors.AOD_CHANGED])
        assertEquals(listOf("void(int,java.util.List)"), signatures[MainPanelAnchors.SWITCH_WALLPAPER])
    }

    @Test
    fun themeStoreTargetsAreUnique() = forEachHost("thememanager.apk") { dex ->
        ThemeClassTargets.all.forEach { dex.unique(it) }
        ThemeMethodTargets.all.forEach { dex.unique(it) }
        val filters = dex.signaturesUsing(Constants.THEME_REAR_DATA_MANAGER_CLASS, ThemeRearList.DB_LIST_FILTER_LOG)
        assertEquals("rear list filter -> $filters", 1, filters.size)
    }

    @Test
    fun personalAssistantTargetsAreUnique() = forEachHost("personalassistant.apk") { dex ->
        AssistantTargets.all.forEach { dex.unique(it) }
    }

    private fun HostDex.unique(target: ClassTarget): Class<*> {
        val hits = find(target)
        assertEquals("${target.id} -> ${hits.map { it.name }}", 1, hits.size)
        return hits.single()
    }

    private fun HostDex.unique(target: MethodTarget) {
        val hits = find(target)
        // 已知的等价别名取任意一个即可，至少要命中一个。
        val expected = if (target.pickFirstWhenAmbiguous) hits.size.coerceAtLeast(1) else 1
        assertEquals("${target.id} in ${target.ownerClass} -> $hits", expected, hits.size)
    }

    /** 对每个样本执行 [check]，全部跑完再一起报告，方便一次看清哪些版本失配。 */
    private fun forEachHost(fileName: String, check: (HostDex) -> Unit) {
        val apks = File(System.getProperty("host.apk.dir").orEmpty()).walk().filter { it.name == fileName }.toList()
        assumeTrue("没有宿主样本 $fileName", apks.isNotEmpty())
        val failures = apks.mapNotNull { apk ->
            runCatching { check(HostDex(apk)) }.exceptionOrNull()?.let { "${apk.parentFile.name}: $it" }
        }
        if (failures.isNotEmpty()) throw AssertionError(failures.joinToString("\n"))
    }
}
