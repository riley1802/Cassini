package dev.riley.jarvis.ui.chat

/** A run of text with one style. */
internal data class Run(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
)

internal sealed interface MdBlock {
    data class Paragraph(val runs: List<Run>) : MdBlock
    data class Heading(val level: Int, val runs: List<Run>) : MdBlock
    data class Bullet(val depth: Int, val runs: List<Run>) : MdBlock
    data class Numbered(val number: Int, val depth: Int, val runs: List<Run>) : MdBlock
    data class Code(val text: String) : MdBlock
}

/**
 * The few markdown pieces the models use in a chat reply: headings, bullet and numbered lists,
 * fenced code, and **bold**, *italic* and `code` inside a line. Anything else, and any marker
 * that never closes (a reply still being written), stays as plain text. No tables or links.
 */
internal object MarkdownParse {
    private val heading = Regex("""^\s{0,3}(#{1,6})\s+(.*\S)\s*$""")
    private val bullet = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val numbered = Regex("""^(\s*)(\d{1,3})[.)]\s+(.*)$""")

    fun blocks(text: String): List<MdBlock> {
        val out = mutableListOf<MdBlock>()
        val para = mutableListOf<String>()
        fun flush() {
            if (para.isNotEmpty()) out += MdBlock.Paragraph(inline(para.joinToString("\n")))
            para.clear()
        }
        val lines = text.replace("\r\n", "\n").split("\n")
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.trimStart().startsWith("```")) {
                flush()
                val body = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) body += lines[i++]
                out += MdBlock.Code(body.joinToString("\n"))
                i++ // the closing fence, or past the end when it never came
                continue
            }
            val h = heading.matchEntire(line)
            val b = bullet.matchEntire(line)
            val n = numbered.matchEntire(line)
            when {
                h != null -> { flush(); out += MdBlock.Heading(h.groupValues[1].length, inline(h.groupValues[2])) }
                b != null -> { flush(); out += MdBlock.Bullet(depth(b.groupValues[1]), inline(b.groupValues[2])) }
                n != null -> {
                    flush()
                    out += MdBlock.Numbered(n.groupValues[2].toInt(), depth(n.groupValues[1]), inline(n.groupValues[3]))
                }
                line.isBlank() -> flush()
                else -> para += line
            }
            i++
        }
        flush()
        return out
    }

    private fun depth(indent: String) = indent.replace("\t", "  ").length / 2

    fun inline(text: String, bold: Boolean = false, italic: Boolean = false): List<Run> {
        val runs = mutableListOf<Run>()
        val plain = StringBuilder()
        fun flushPlain() {
            if (plain.isNotEmpty()) runs += Run(plain.toString(), bold, italic)
            plain.clear()
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            // `code`: taken literally, nothing inside it is parsed.
            if (c == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    flushPlain()
                    runs += Run(text.substring(i + 1, end), bold, italic, code = true)
                    i = end + 1
                    continue
                }
            }
            // **bold**
            if (text.startsWith("**", i)) {
                var end = text.indexOf("**", i + 2)
                // In a run of asterisks (***) the bold marker is the last two; the rest closes an italic.
                while (end > 0 && end + 2 < text.length && text[end + 2] == '*') end++
                if (end > i + 2 && !text[i + 2].isWhitespace() && !text[end - 1].isWhitespace()) {
                    flushPlain()
                    runs += inline(text.substring(i + 2, end), bold = true, italic = italic)
                    i = end + 2
                    continue
                }
            }
            // *italic*, and _italic_ only at word edges, so snake_case stays as written
            if ((c == '*' && !text.startsWith("**", i)) || (c == '_' && atWordStart(text, i))) {
                val end = closing(text, i, c)
                if (end > i + 1) {
                    flushPlain()
                    runs += inline(text.substring(i + 1, end), bold = bold, italic = true)
                    i = end + 1
                    continue
                }
            }
            plain.append(c)
            i++
        }
        flushPlain()
        return merge(runs)
    }

    private fun atWordStart(text: String, i: Int) = i == 0 || !text[i - 1].isLetterOrDigit()

    private fun closing(text: String, start: Int, mark: Char): Int {
        if (start + 1 >= text.length || text[start + 1].isWhitespace()) return -1
        var j = start + 1
        while (j < text.length) {
            if (text[j] == mark && !text[j - 1].isWhitespace() &&
                !(mark == '*' && text.startsWith("**", j)) &&
                (mark == '*' || j + 1 == text.length || !text[j + 1].isLetterOrDigit())
            ) return j
            j++
        }
        return -1
    }

    private fun merge(runs: List<Run>): List<Run> {
        val out = mutableListOf<Run>()
        for (r in runs) {
            val last = out.lastOrNull()
            if (last != null && last.bold == r.bold && last.italic == r.italic && last.code == r.code) {
                out[out.lastIndex] = last.copy(text = last.text + r.text)
            } else out += r
        }
        return out
    }
}
