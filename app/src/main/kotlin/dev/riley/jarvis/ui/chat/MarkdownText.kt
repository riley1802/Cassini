package dev.riley.jarvis.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.ui.theme.JarvisTheme

/** A chat reply with its markdown drawn: bold, italic, code, lists, headings and code blocks. */
@Composable
fun MarkdownText(text: String, color: Color, modifier: Modifier = Modifier, style: TextStyle = JarvisTheme.type.body) {
    val c = JarvisTheme.colors
    val blocks = remember(text) { MarkdownParse.blocks(text) }
    val codeBackground = c.surface
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Paragraph -> Text(styled(block.runs, codeBackground), style = style, color = color)
                is MdBlock.Heading -> Text(
                    styled(block.runs, codeBackground),
                    style = style.copy(fontWeight = FontWeight.SemiBold),
                    color = color,
                )
                is MdBlock.Bullet -> Item("•", block.depth, block.runs, style, color, codeBackground)
                is MdBlock.Numbered -> Item("${block.number}.", block.depth, block.runs, style, color, codeBackground)
                is MdBlock.Code -> Text(
                    block.text,
                    style = style.copy(fontFamily = FontFamily.Monospace),
                    color = color,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(codeBackground)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun Item(marker: String, depth: Int, runs: List<Run>, style: TextStyle, color: Color, codeBackground: Color) {
    Row(Modifier.padding(start = (depth * 14).dp)) {
        Text(marker, style = style, color = color, modifier = Modifier.widthIn(min = 22.dp))
        Text(styled(runs, codeBackground), style = style, color = color)
    }
}

private fun styled(runs: List<Run>, codeBackground: Color): AnnotatedString = buildAnnotatedString {
    for (run in runs) {
        val span = SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            fontFamily = if (run.code) FontFamily.Monospace else null,
            background = if (run.code) codeBackground else Color.Unspecified,
        )
        withStyle(span) { append(run.text) }
    }
}
