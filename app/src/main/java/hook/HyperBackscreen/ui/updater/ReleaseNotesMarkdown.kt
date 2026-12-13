package hook.HyperBackscreen.ui.updater

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.html.entities.EntityConverter
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.MarkdownParser

/** 行内样式要用到的颜色与字重，由界面层从 miuix 主题取。 */
internal class ReleaseNotesInlineStyle(
    val codeBackground: Color,
    val linkColor: Color,
    /** 加粗、表头用的字重（miuix textStyles.subtitle 的字重）。 */
    val strongWeight: FontWeight?,
)

/**
 * 更新说明里的一个块。界面层每个块排一个 Text，块之间的距离按种类决定；
 * [groupStart] 表示它是一个新的顶层块（标题、段落、整个列表的第一项……），前面要留出段落间距。
 */
internal sealed interface NotesBlock {
    val groupStart: Boolean

    /** [level] 从 1 开始。 */
    class Heading(val level: Int, val text: AnnotatedString, override val groupStart: Boolean) : NotesBlock

    /**
     * 正文段落或列表项。[marker] 是列表符号（「•」「◦」「1.」「☐」），只在列表项的第一段有；
     * [depth] 是缩进层数（列表嵌套、列表项里的后续段落）；[quoted] 表示在引用里。
     */
    class Text(
        val text: AnnotatedString,
        val depth: Int,
        val marker: String?,
        val quoted: Boolean,
        override val groupStart: Boolean,
    ) : NotesBlock

    class Code(val code: String, val depth: Int, override val groupStart: Boolean) : NotesBlock

    class Rule(override val groupStart: Boolean) : NotesBlock

    class TableRow(val cells: List<AnnotatedString>, val header: Boolean, override val groupStart: Boolean) : NotesBlock
}

/**
 * 更新说明的 Markdown 解析：JetBrains markdown（GFM 方言）生成语法树，这里只把节点整理成 [NotesBlock] 列表，
 * 行内的强调、代码、删除线、链接写成 [AnnotatedString] 样式；链接带 [LinkAnnotation]，在 Text 里可以直接点开。
 */
internal object ReleaseNotesMarkdown {
    private val flavour = GFMFlavourDescriptor()

    private fun parse(markdown: String): ASTNode =
        MarkdownParser(flavour, true, CancellationToken.NonCancellable)
            .buildMarkdownTreeFromString(markdown as CharSequence)

    fun blocks(markdown: String, style: ReleaseNotesInlineStyle): List<NotesBlock> =
        BlockCollector(markdown, style).apply { collect(parse(markdown)) }.blocks

    /** 列表页的两行预览：跳过标题、代码与分隔线，取前 [maxLines] 行正文的纯文字。 */
    fun preview(markdown: String, maxLines: Int = 2): String {
        val lines = blocks(markdown, PlainStyle)
            .flatMap { block ->
                when (block) {
                    is NotesBlock.Text -> block.text.text.split('\n')
                    is NotesBlock.TableRow -> listOf(block.cells.joinToString("   ") { it.text })
                    else -> emptyList()
                }
            }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(maxLines)
        return lines.joinToString("\n").ifEmpty { markdown.trim().take(60) }
    }

    private val PlainStyle = ReleaseNotesInlineStyle(Color.Unspecified, Color.Unspecified, null)
}

/**
 * Markdown 文本节点转成显示用的纯文字：实体（`&amp;`、`&#169;`）和反斜杠转义交给库的 [EntityConverter]。
 * 它是给 HTML 输出准备的，结果里 `" & < >` 会被写成 `&quot; &amp; &lt; &gt;`，这里只把这四个还原；
 * `&amp;` 放在最后，原文里的字面量 `&lt;`（输出为 `&amp;lt;`）才不会被多还原一次。
 */
private fun plainText(value: CharSequence): String =
    EntityConverter.replaceEntities(value, true, true)
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")

private class BlockCollector(
    private val source: String,
    private val style: ReleaseNotesInlineStyle,
) {
    val blocks = mutableListOf<NotesBlock>()

    /** 下一个加入的块是否开启新的顶层块。 */
    private var groupStart = true

    fun collect(root: ASTNode) {
        root.children.forEach { child ->
            groupStart = true
            block(child, depth = 0, marker = null, quoted = false)
        }
    }

    private fun take(): Boolean = groupStart.also { groupStart = false }

    private fun block(node: ASTNode, depth: Int, marker: String?, quoted: Boolean) {
        when (node.type) {
            MarkdownElementTypes.PARAGRAPH ->
                blocks += NotesBlock.Text(inline(node), depth, marker, quoted, take())

            MarkdownElementTypes.ATX_1, MarkdownElementTypes.SETEXT_1 -> heading(node, 1)
            MarkdownElementTypes.ATX_2, MarkdownElementTypes.SETEXT_2 -> heading(node, 2)
            MarkdownElementTypes.ATX_3 -> heading(node, 3)
            MarkdownElementTypes.ATX_4 -> heading(node, 4)
            MarkdownElementTypes.ATX_5 -> heading(node, 5)
            MarkdownElementTypes.ATX_6 -> heading(node, 6)

            MarkdownElementTypes.UNORDERED_LIST, MarkdownElementTypes.ORDERED_LIST ->
                node.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }
                    .forEach { listItem(it, depth, quoted) }

            MarkdownElementTypes.BLOCK_QUOTE ->
                node.children.forEach { block(it, depth, null, quoted = true) }

            MarkdownElementTypes.CODE_FENCE -> code(node, depth, MarkdownTokenTypes.CODE_FENCE_CONTENT)
            MarkdownElementTypes.CODE_BLOCK -> code(node, depth, MarkdownTokenTypes.CODE_LINE)

            MarkdownTokenTypes.HORIZONTAL_RULE -> blocks += NotesBlock.Rule(take())

            GFMElementTypes.TABLE -> node.children.forEach { row ->
                when (row.type) {
                    GFMElementTypes.HEADER -> tableRow(row, header = true)
                    GFMElementTypes.ROW -> tableRow(row, header = false)
                }
            }
            // 链接定义、HTML 块、空行等不显示。
        }
    }

    private fun heading(node: ASTNode, level: Int) {
        val content = node.findChildOfType(MarkdownTokenTypes.ATX_CONTENT)
            ?: node.findChildOfType(MarkdownTokenTypes.SETEXT_CONTENT)
            ?: return
        val text = buildAnnotatedString { InlineWriter(this).children(content) }.trimmed()
        if (text.isNotEmpty()) blocks += NotesBlock.Heading(level, text, take())
    }

    private fun listItem(item: ASTNode, depth: Int, quoted: Boolean) {
        val ordered = item.parent?.type == MarkdownElementTypes.ORDERED_LIST
        val checkBox = item.findChildOfType(GFMTokenTypes.CHECK_BOX)?.getTextInNode(source)?.toString()
        val marker = when {
            checkBox != null -> if (checkBox.contains('x', ignoreCase = true)) "☑" else "☐"
            ordered -> item.findChildOfType(MarkdownTokenTypes.LIST_NUMBER)
                ?.getTextInNode(source)?.trim()?.toString() ?: "•"
            depth == 0 -> "•"
            else -> "◦"
        }
        var pendingMarker: String? = marker
        for (child in item.children) {
            if (!isBlock(child.type)) continue
            val current = pendingMarker
            when {
                // 列表项的第一段与列表符号同一行。
                child.type == MarkdownElementTypes.PARAGRAPH && current != null ->
                    block(child, depth, current, quoted)
                // 同一列表项的后续段落、嵌套列表：缩进一层，排在列表文字下方。
                else -> {
                    if (current != null) blocks += NotesBlock.Text(AnnotatedString(""), depth, current, quoted, take())
                    block(child, depth + 1, null, quoted)
                }
            }
            pendingMarker = null
        }
        // 空列表项只有符号。
        pendingMarker?.let { blocks += NotesBlock.Text(AnnotatedString(""), depth, it, quoted, take()) }
    }

    private fun code(node: ASTNode, depth: Int, contentType: IElementType) {
        val text = buildString {
            var lineStarted = false
            node.children.forEach { child ->
                when (child.type) {
                    contentType -> {
                        append(child.getTextInNode(source))
                        lineStarted = true
                    }
                    MarkdownTokenTypes.EOL -> if (lineStarted) append('\n')
                }
            }
        }.trimEnd('\n')
        if (text.isNotEmpty()) blocks += NotesBlock.Code(text, depth, take())
    }

    private fun tableRow(row: ASTNode, header: Boolean) {
        // 单元格两侧的空格是表格语法的一部分，只保留内容。
        val cells = row.children.filter { it.type == GFMTokenTypes.CELL }
            .map { cell -> buildAnnotatedString { InlineWriter(this).children(cell) }.trimmed() }
        if (cells.isNotEmpty()) blocks += NotesBlock.TableRow(cells, header, take())
    }

    private fun inline(node: ASTNode): AnnotatedString =
        buildAnnotatedString { InlineWriter(this).children(node) }.trimmed()

    private fun AnnotatedString.trimmed(): AnnotatedString {
        val start = text.indexOfFirst { !it.isWhitespace() }
        if (start < 0) return AnnotatedString("")
        val end = text.indexOfLast { !it.isWhitespace() } + 1
        return subSequence(start, end)
    }

    private fun isBlock(type: IElementType): Boolean = type == MarkdownElementTypes.PARAGRAPH ||
        type == MarkdownElementTypes.UNORDERED_LIST || type == MarkdownElementTypes.ORDERED_LIST ||
        type == MarkdownElementTypes.BLOCK_QUOTE || type == MarkdownElementTypes.CODE_FENCE ||
        type == MarkdownElementTypes.CODE_BLOCK || type == GFMElementTypes.TABLE ||
        type == MarkdownTokenTypes.HORIZONTAL_RULE ||
        type == MarkdownElementTypes.ATX_1 || type == MarkdownElementTypes.ATX_2 ||
        type == MarkdownElementTypes.ATX_3 || type == MarkdownElementTypes.ATX_4 ||
        type == MarkdownElementTypes.ATX_5 || type == MarkdownElementTypes.ATX_6 ||
        type == MarkdownElementTypes.SETEXT_1 || type == MarkdownElementTypes.SETEXT_2

    /** 行内节点写进 [out]：强调、代码、删除线、链接；语法符号本身不输出。 */
    private inner class InlineWriter(private val out: AnnotatedString.Builder) {
        /** 刚换行（或刚开始）时跳过行首空白：续行缩进、列表项里的前导空格都不该显示。 */
        private var atLineStart = true

        fun children(node: ASTNode) {
            node.children.forEach { write(it) }
        }

        private fun text(value: CharSequence) {
            if (value.isEmpty()) return
            out.append(plainText(value))
            atLineStart = false
        }

        private fun write(node: ASTNode) {
            when (node.type) {
                MarkdownElementTypes.STRONG ->
                    out.withStyle(SpanStyle(fontWeight = style.strongWeight)) { skipping(node, MarkdownTokenTypes.EMPH) }
                MarkdownElementTypes.EMPH ->
                    out.withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { skipping(node, MarkdownTokenTypes.EMPH) }
                GFMElementTypes.STRIKETHROUGH ->
                    out.withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { skipping(node, GFMTokenTypes.TILDE) }
                MarkdownElementTypes.CODE_SPAN -> {
                    val code = node.children
                        .filter { it.type != MarkdownTokenTypes.BACKTICK }
                        .joinToString("") { it.getTextInNode(source) }
                        .trim()
                    out.withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = style.codeBackground)) {
                        append(code)
                    }
                    atLineStart = false
                }
                MarkdownElementTypes.INLINE_LINK, MarkdownElementTypes.FULL_REFERENCE_LINK,
                MarkdownElementTypes.SHORT_REFERENCE_LINK -> link(node)
                MarkdownElementTypes.IMAGE -> {
                    // 图片显示替代文字。
                    node.children.firstOrNull { it.type == MarkdownElementTypes.INLINE_LINK }
                        ?.findChildOfType(MarkdownElementTypes.LINK_TEXT)
                        ?.let { linkText(it) }
                }
                MarkdownElementTypes.AUTOLINK -> {
                    val url = node.getTextInNode(source).toString().trim('<', '>')
                    url(url)
                }
                GFMTokenTypes.GFM_AUTOLINK -> url(node.getTextInNode(source).toString())
                MarkdownTokenTypes.EOL, MarkdownTokenTypes.HARD_LINE_BREAK -> {
                    out.append('\n')
                    atLineStart = true
                }
                MarkdownTokenTypes.WHITE_SPACE -> if (!atLineStart) text(node.getTextInNode(source))
                // 引用每行开头的「>」、内联 HTML 标签不显示。
                MarkdownTokenTypes.BLOCK_QUOTE, MarkdownTokenTypes.HTML_TAG -> Unit
                else -> if (node.children.isEmpty()) text(node.getTextInNode(source)) else children(node)
            }
        }

        private fun skipping(node: ASTNode, syntax: IElementType) {
            node.children.forEach { if (it.type != syntax) write(it) }
        }

        private fun link(node: ASTNode) {
            val label = node.findChildOfType(MarkdownElementTypes.LINK_TEXT) ?: run { children(node); return }
            val destination = node.findChildOfType(MarkdownElementTypes.LINK_DESTINATION)
                ?.getTextInNode(source)?.toString()?.trim('<', '>')
            if (destination.isNullOrBlank()) {
                linkText(label)
            } else {
                out.withLink(LinkAnnotation.Url(destination, TextLinkStyles(SpanStyle(color = style.linkColor)))) {
                    linkText(label)
                }
            }
        }

        private fun linkText(label: ASTNode) {
            label.children.forEach {
                if (it.type != MarkdownTokenTypes.LBRACKET && it.type != MarkdownTokenTypes.RBRACKET) write(it)
            }
        }

        private fun url(url: String) {
            out.withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = style.linkColor)))) {
                append(url)
            }
            atLineStart = false
        }
    }
}
