package hook.HyperBackscreen.ui.search

import hook.HyperBackscreen.ui.navigation.HomeRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private fun doc(key: String, title: String, summary: String? = null, vararg path: String) =
        SearchDocument(key, title, summary, path.toList())

    private val documents = listOf(
        doc("lyric_aod", "息屏时也显示歌词", "耗电略高", "功能", "背屏内容"),
        doc("lyric", "背屏实时歌词", null, "功能", "背屏内容"),
        doc("size", "歌词字号", null, "功能", "背屏内容", "歌词显示"),
        doc("blur", "Top bar blur", "Frosted glass", "Settings", "Theme"),
        doc("timing", "背屏息屏时间", null, "功能"),
    )

    private fun keys(query: String) = SettingsSearchMatcher.search(documents, query).map { it.key }

    @Test fun blankQueryFindsNothing() {
        assertEquals(emptyList<String>(), keys(""))
        assertEquals(emptyList<String>(), keys("   "))
    }

    @Test fun titlePrefixRanksFirstThenTitleThenSummaryOrPath() {
        // 「歌词字号」以「歌词」开头排第一；另外两条标题包含「歌词」，按索引顺序。
        assertEquals(listOf("size", "lyric_aod", "lyric"), keys("歌词"))
        // 只在路径里出现的排在标题命中之后。
        assertEquals(listOf("size"), keys("歌词显示"))
        assertEquals(listOf("lyric_aod"), keys("耗电"))
    }

    @Test fun everyWordMustMatchAndCaseIsIgnored() {
        assertEquals(listOf("blur"), keys("BLUR theme"))
        assertEquals(listOf("blur"), keys("glass"))
        assertEquals(emptyList<String>(), keys("blur 歌词"))
        assertEquals(listOf("lyric_aod", "lyric"), keys("背屏内容 歌词").filter { it != "size" })
    }

    @Test fun everyPageOnAPathHasATitleAndFallbacksStayOnTheirPage() {
        SearchTarget.entries.forEach { target ->
            target.path.forEach { route ->
                assertNotNull("$target: $route has no page title", SearchTarget.pageTitleRes(route))
            }
            assertTrue("$target: path must not revisit Main", HomeRoute.Main !in target.path)
            target.fallback?.let { fallback ->
                assertEquals("$target fallback page", target.page, fallback.page)
                assertTrue("$target fallback must be anchored", fallback.anchored)
                assertEquals("$target fallback must not chain", null, fallback.fallback)
            }
        }
    }

    @Test fun pageEntriesOpenTheirOwnPage() {
        // 整页入口的标题就是那一页的标题，路径最后一页就是它自己。
        SearchTarget.entries.filter { !it.anchored }.forEach { target ->
            assertEquals("$target", SearchTarget.pageTitleRes(target.page), target.titleRes)
        }
    }
}
