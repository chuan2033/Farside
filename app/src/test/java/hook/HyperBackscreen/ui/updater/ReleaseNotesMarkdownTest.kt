package hook.HyperBackscreen.ui.updater

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesMarkdownTest {

    private val style = ReleaseNotesInlineStyle(
        codeBackground = Color.Gray,
        linkColor = Color.Blue,
        strongWeight = FontWeight.Bold,
    )

    private fun blocks(markdown: String) = ReleaseNotesMarkdown.blocks(markdown, style)

    /** 每块一行，便于比较：种类、缩进、列表符号、文字、是否开启新的顶层块。 */
    private fun describe(markdown: String): List<String> = blocks(markdown).map { block ->
        val start = if (block.groupStart) "+" else " "
        when (block) {
            is NotesBlock.Heading -> "${start}H${block.level} ${block.text.text}"
            is NotesBlock.Text -> "${start}T${block.depth} ${block.marker ?: "-"} ${block.text.text}" +
                if (block.quoted) " (quote)" else ""
            is NotesBlock.Code -> "${start}C${block.depth} ${block.code}"
            is NotesBlock.Rule -> "${start}R"
            is NotesBlock.TableRow -> "${start}${if (block.header) "TH" else "TR"} " +
                block.cells.joinToString("|") { it.text }
        }
    }

    @Test
    fun aegisReleaseNotesBecomeOneBlockPerLine() {
        // 与发布中心 1.4.1 说明同一结构：三级标题 + 紧凑列表，中间没有空行。
        val markdown = "### 新增\n- 投到背屏时也调整密度\n- 背屏应用避开摄像头\n### 优化\n- 新增两档密度"
        assertEquals(
            listOf(
                "+H3 新增",
                "+T0 • 投到背屏时也调整密度",
                " T0 • 背屏应用避开摄像头",
                "+H3 优化",
                "+T0 • 新增两档密度",
            ),
            describe(markdown),
        )
        // 块的文字里没有换行：块与块之间的距离只由界面层的间距决定。
        assertFalse(blocks(markdown).filterIsInstance<NotesBlock.Text>().any { '\n' in it.text.text })
    }

    @Test
    fun realAegisReleaseNotesHaveNoEmptyBlocks() {
        // 发布中心 1.4.1 的原文（从手机缓存 release_history_aegis.json 取出）。
        val markdown = javaClass.getResource("/release_notes/aegis_1_4_1.md")!!.readText()
        val parsed = blocks(markdown)
        assertEquals(5, parsed.count { it is NotesBlock.Heading })
        val items = parsed.filterIsInstance<NotesBlock.Text>()
        assertEquals(15, items.size)
        assertTrue(items.all { it.marker == "•" && it.text.isNotEmpty() && '\n' !in it.text.text })
    }

    @Test
    fun orderedNestedAndTaskLists() {
        assertEquals(listOf("+T0 1. 打开", " T0 2. 关闭"), describe("1. 打开\n2. 关闭"))
        assertEquals(listOf("+T0 • 外层", " T1 ◦ 内层"), describe("- 外层\n  - 内层"))
        assertEquals(listOf("+T0 ☑ 完成", " T0 ☐ 待办"), describe("- [x] 完成\n- [ ] 待办"))
    }

    @Test
    fun listItemContinuationParagraphIsIndented() {
        assertEquals(listOf("+T0 • 第一段", " T1 - 第二段"), describe("- 第一段\n\n  第二段"))
    }

    @Test
    fun paragraphKeepsSoftLineBreaks() {
        assertEquals(listOf("+T0 - 第一行\n第二行", "+T0 - 另一段"), describe("第一行\n第二行\n\n另一段"))
    }

    @Test
    fun quoteCodeRuleAndTable() {
        assertEquals(listOf("+T0 - 提示 (quote)"), describe("> 提示"))
        assertEquals(listOf("+C0 val a = 1"), describe("```\nval a = 1\n```"))
        assertEquals(listOf("+T0 - 上", "+R", "+T0 - 下"), describe("上\n\n---\n\n下"))
        assertEquals(
            listOf("+TH 项|说明", " TR A|甲"),
            describe("| 项 | 说明 |\n| --- | --- |\n| A | 甲 |"),
        )
    }

    @Test
    fun inlineStylesAreApplied() {
        val text = (blocks("**粗** *斜* `code` ~~删~~").single() as NotesBlock.Text).text
        assertEquals("粗 斜 code 删", text.text)
        fun styleOf(word: String) = text.spanStyles.first { text.text.substring(it.start, it.end) == word }.item
        assertEquals(FontWeight.Bold, styleOf("粗").fontWeight)
        assertEquals(FontStyle.Italic, styleOf("斜").fontStyle)
        assertEquals(FontFamily.Monospace, styleOf("code").fontFamily)
    }

    @Test
    fun linksKeepLabelAndBecomeClickable() {
        val text = (blocks("见 [说明](https://example.com/a_(b)) 页面").single() as NotesBlock.Text).text
        assertEquals("见 说明 页面", text.text)
        val link = text.getLinkAnnotations(0, text.length).single()
        assertEquals("https://example.com/a_(b)", (link.item as LinkAnnotation.Url).url)
        assertEquals("说明", text.text.substring(link.start, link.end))
    }

    @Test
    fun escapesAndEntitiesAreResolved() {
        assertEquals(listOf("+T0 - 1 * 2 & 3 <a>"), describe("1 \\* 2 &amp; 3 &lt;a&gt;"))
    }

    @Test
    fun previewSkipsHeadingsAndCode() {
        val markdown = "## 修复\n\n```\nlog\n```\n\n- 第一条 **重要**\n- 第二条\n- 第三条"
        assertEquals("第一条 重要\n第二条", ReleaseNotesMarkdown.preview(markdown))
    }

    @Test
    fun previewFallsBackToRawTextWhenNothingRemains() {
        assertTrue(ReleaseNotesMarkdown.preview("# 仅标题").isNotEmpty())
    }
}
