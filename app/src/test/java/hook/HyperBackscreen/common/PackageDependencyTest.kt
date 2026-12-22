package hook.HyperBackscreen.common

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 检查各包的依赖方向：共用代码不引用界面与 Hook，模块 App 不引用 Hook。 */
class PackageDependencyTest {

    @Test
    fun sharedPackagesDoNotDependOnUiOrHooks() {
        assertNoImports(from = listOf("common", "model", "bridge"), of = listOf("ui", "hook"))
    }

    @Test
    fun moduleAppDoesNotDependOnHooks() {
        assertNoImports(from = listOf("ui", "app", "tile"), of = listOf("hook"))
    }

    private fun assertNoImports(from: List<String>, of: List<String>) {
        val forbidden = Regex("""^import (static )?hook\.HyperBackscreen\.(${of.joinToString("|")})\.""")
        val violations = from.flatMap { name ->
            val directory = File(SOURCE_ROOT, name)
            assertTrue("缺少源码目录 $directory", directory.isDirectory)
            directory.walk().filter { it.extension == "kt" || it.extension == "java" }.flatMap { file ->
                file.readLines().filter(forbidden::containsMatchIn).map { "${file.relativeTo(SOURCE_ROOT)}: $it" }
            }.toList()
        }
        assertEquals(emptyList<String>(), violations)
    }

    private companion object {
        /** 单测的工作目录是 app/。 */
        val SOURCE_ROOT = File("src/main/java/hook/HyperBackscreen")
    }
}
