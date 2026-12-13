package hook.HyperBackscreen.ui.updater

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hook.HyperBackscreen.ui.theme.HomeUiTokens
import hook.HyperBackscreen.ui.theme.currentAppColors
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 列表符号占的最小宽度，也是每层缩进的宽度：续行段落、嵌套列表都排在上一层文字的起点。 */
private val MarkerWidth = 20.dp

/**
 * 一个版本的更新说明：有 Markdown 原文时按块排版（每块一个 Text，块间距用 dp）；
 * 只有 HTML（富文本编辑器写的）时交给 Compose 的 HTML 转换；都没有就显示摘要。
 */
@Composable
internal fun ReleaseNotesContent(
    notes: ReleaseNotes,
    textStyle: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val codeBackground = currentAppColors.codeBackground
    val linkColor = MiuixTheme.colorScheme.primary
    val strongWeight = MiuixTheme.textStyles.subtitle.fontWeight
    when {
        notes.markdown.isNotBlank() -> {
            val blocks = remember(notes.markdown, codeBackground, linkColor, strongWeight) {
                ReleaseNotesMarkdown.blocks(
                    notes.markdown,
                    ReleaseNotesInlineStyle(codeBackground, linkColor, strongWeight),
                )
            }
            NotesBlocks(blocks, textStyle, color, codeBackground, modifier)
        }
        notes.html.isNotBlank() -> {
            val text = remember(notes.html, linkColor) {
                AnnotatedString.fromHtml(
                    htmlString = notes.html,
                    linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor)),
                )
            }
            Text(text = text, modifier = modifier, color = color, style = textStyle)
        }
        else -> Text(text = notes.summary, modifier = modifier, color = color, style = textStyle)
    }
}

@Composable
private fun NotesBlocks(
    blocks: List<NotesBlock>,
    textStyle: TextStyle,
    color: Color,
    codeBackground: Color,
    modifier: Modifier,
) {
    val textStyles = MiuixTheme.textStyles
    val secondaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(modifier = modifier) {
        blocks.forEachIndexed { index, block ->
            if (index > 0) Spacer(Modifier.height(spaceBefore(blocks[index - 1], block)))
            when (block) {
                is NotesBlock.Heading -> Text(
                    text = block.text,
                    color = color,
                    style = when (block.level) {
                        1 -> textStyles.title3
                        2 -> textStyles.title4
                        else -> textStyles.headline1
                    },
                    fontWeight = textStyles.subtitle.fontWeight,
                )

                is NotesBlock.Text -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = MarkerWidth * block.depth)
                        .then(if (block.quoted) Modifier.height(IntrinsicSize.Min) else Modifier),
                ) {
                    if (block.quoted) {
                        Spacer(
                            Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(secondaryColor, CircleShape)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    if (block.marker != null) {
                        Text(
                            text = block.marker,
                            modifier = Modifier.widthIn(min = MarkerWidth).padding(end = 4.dp),
                            color = color,
                            style = textStyle,
                        )
                    }
                    if (block.text.isNotEmpty()) {
                        Text(
                            text = block.text,
                            modifier = Modifier.weight(1f),
                            color = if (block.quoted) secondaryColor else color,
                            style = textStyle,
                        )
                    }
                }

                is NotesBlock.Code -> Text(
                    text = block.code,
                    modifier = Modifier
                        .padding(start = MarkerWidth * block.depth)
                        .fillMaxWidth()
                        .squircleBackground(codeBackground, HomeUiTokens.CornerSmall)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    color = color,
                    style = textStyle,
                    fontFamily = FontFamily.Monospace,
                )

                is NotesBlock.Rule -> HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                is NotesBlock.TableRow -> Row(modifier = Modifier.fillMaxWidth()) {
                    block.cells.forEach { cell ->
                        Text(
                            text = cell,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            color = color,
                            style = textStyle,
                            fontWeight = if (block.header) textStyles.subtitle.fontWeight else null,
                        )
                    }
                }
            }
        }
    }
}

/** 块与块之间的距离：标题前留得最多，标题与它下面的内容贴近，列表项之间最紧。 */
private fun spaceBefore(previous: NotesBlock, current: NotesBlock): Dp = when {
    current is NotesBlock.Heading -> 12.dp
    previous is NotesBlock.Heading -> 4.dp
    current.groupStart -> 8.dp
    else -> 4.dp
}
