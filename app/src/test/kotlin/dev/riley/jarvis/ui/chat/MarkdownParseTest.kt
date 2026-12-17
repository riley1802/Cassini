package dev.riley.jarvis.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownParseTest {
    private fun runs(text: String) = MarkdownParse.inline(text)

    @Test fun `plain text is one run`() {
        assertEquals(listOf(Run("hello world")), runs("hello world"))
    }

    @Test fun `bold, italic and code`() {
        assertEquals(
            listOf(Run("a "), Run("b", bold = true), Run(" c "), Run("d", italic = true), Run(" e "), Run("f", code = true)),
            runs("a **b** c *d* e `f`"),
        )
    }

    @Test fun `code is literal`() {
        assertEquals(listOf(Run("**x**", code = true)), runs("`**x**`"))
    }

    @Test fun `bold can hold italic`() {
        assertEquals(listOf(Run("a ", bold = true), Run("b", bold = true, italic = true)), runs("**a *b***"))
    }

    @Test fun `a marker that never closes stays plain`() {
        assertEquals(listOf(Run("**still writing")), runs("**still writing"))
        assertEquals(listOf(Run("a `b")), runs("a `b"))
        assertEquals(listOf(Run("2 * 3 = 6")), runs("2 * 3 = 6"))
    }

    @Test fun `snake_case and underscores inside words are not italic`() {
        assertEquals(listOf(Run("use my_var_name here")), runs("use my_var_name here"))
        assertEquals(listOf(Run("say "), Run("hi", italic = true)), runs("say _hi_"))
    }

    @Test fun `headings, bullets and numbers`() {
        val blocks = MarkdownParse.blocks("# Title\n- one\n  - two\n1. first\n2) second")
        assertEquals(
            listOf(
                MdBlock.Heading(1, listOf(Run("Title"))),
                MdBlock.Bullet(0, listOf(Run("one"))),
                MdBlock.Bullet(1, listOf(Run("two"))),
                MdBlock.Numbered(1, 0, listOf(Run("first"))),
                MdBlock.Numbered(2, 0, listOf(Run("second"))),
            ),
            blocks,
        )
    }

    @Test fun `fenced code keeps its lines, and an unclosed fence runs to the end`() {
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(Run("See:"))), MdBlock.Code("print(1)\nprint(2)"), MdBlock.Paragraph(listOf(Run("Done.")))),
            MarkdownParse.blocks("See:\n```py\nprint(1)\nprint(2)\n```\nDone."),
        )
        assertEquals(listOf(MdBlock.Code("x = 1")), MarkdownParse.blocks("```\nx = 1"))
    }

    @Test fun `single newlines stay line breaks and a blank line starts a paragraph`() {
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(Run("a\nb"))), MdBlock.Paragraph(listOf(Run("c")))),
            MarkdownParse.blocks("a\nb\n\nc"),
        )
    }

    @Test fun `a dash inside a sentence is not a bullet`() {
        assertEquals(listOf(MdBlock.Paragraph(listOf(Run("well - maybe")))), MarkdownParse.blocks("well - maybe"))
    }
}
