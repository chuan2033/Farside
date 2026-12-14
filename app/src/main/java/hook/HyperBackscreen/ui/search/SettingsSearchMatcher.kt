package hook.HyperBackscreen.ui.search

import java.util.Locale

/** 一条可搜索的设置：显示的标题、副标题，以及所在页面的路径文字（「背屏内容 › 歌词显示」）。 */
internal data class SearchDocument<T>(
    val key: T,
    val title: String,
    val summary: String?,
    val path: List<String>,
)

/**
 * 设置搜索的匹配与排序，纯计算。
 *
 * 关键词按空白分开，每个词都要在标题、副标题或路径里出现（不分大小写）。排序：标题以第一个词开头的最前，
 * 其次标题包含全部词，再次只在副标题或路径里出现；同一档按原索引顺序。
 */
internal object SettingsSearchMatcher {
    fun <T> search(documents: List<SearchDocument<T>>, query: String): List<SearchDocument<T>> {
        val words = query.trim().lowercase(Locale.ROOT).split(WHITESPACE).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return documents.withIndex()
            .mapNotNull { (index, document) -> rank(document, words)?.let { Triple(it, index, document) } }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .map { it.third }
    }

    /** 不匹配返回 null；数字越小越靠前。 */
    private fun rank(document: SearchDocument<*>, words: List<String>): Int? {
        val title = document.title.lowercase(Locale.ROOT)
        val rest = (listOfNotNull(document.summary) + document.path).joinToString("\n").lowercase(Locale.ROOT)
        if (!words.all { title.contains(it) || rest.contains(it) }) return null
        return when {
            title.startsWith(words.first()) && words.all { title.contains(it) } -> 0
            words.all { title.contains(it) } -> 1
            else -> 2
        }
    }

    private val WHITESPACE = Regex("\\s+")
}
