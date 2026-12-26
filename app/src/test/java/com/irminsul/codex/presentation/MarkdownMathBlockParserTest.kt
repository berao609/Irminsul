package com.irminsul.codex.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownMathBlockParserTest {
    @Test
    fun separatesInlineAndDisplayLatexFromMarkdown() {
        val blocks = MarkdownMathBlockParser.parse("Before \$x^2\$ after.\n\n\$\$\\frac{1}{2}\$\$")
        assertEquals(4, blocks.size)
        assertTrue(blocks[0] is MarkdownMathBlock.Markdown)
        assertEquals("x^2", (blocks[1] as MarkdownMathBlock.Math).latex)
        assertFalse((blocks[1] as MarkdownMathBlock.Math).displayMode)
        assertTrue(blocks[2] is MarkdownMathBlock.Markdown)
        assertEquals("\\frac{1}{2}", (blocks[3] as MarkdownMathBlock.Math).latex)
        assertTrue((blocks[3] as MarkdownMathBlock.Math).displayMode)
    }

    @Test
    fun doesNotInterpretMathInsideFencedCodeBlocks() {
        val fence = "\u0060\u0060\u0060"
        val blocks = MarkdownMathBlockParser.parse(fence + "latex\n\$\$x^2\$\$\n" + fence + "\nNormal \$y\$")
        assertEquals(2, blocks.size)
        assertTrue((blocks.first() as MarkdownMathBlock.Markdown).source.contains("\$\$x^2\$\$"))
        assertEquals("y", (blocks.last() as MarkdownMathBlock.Math).latex)
    }

    @Test
    fun supportsMultilineDisplayMath() {
        val blocks = MarkdownMathBlockParser.parse("Text\n\\[\na+b\n\\]\nEnd")
        assertEquals(3, blocks.size)
        assertEquals("a+b", (blocks[1] as MarkdownMathBlock.Math).latex)
    }

    @Test
    fun leavesUnclosedDisplayMathAsLiteralMarkdown() {
        val blocks = MarkdownMathBlockParser.parse("Before\n\$\$x^2")
        assertEquals(1, blocks.size)
        assertTrue((blocks.single() as MarkdownMathBlock.Markdown).source.contains("\$\$x^2"))
    }

    @Test
    fun leavesUnclosedInlineDollarAsLiteralMarkdown() {
        val blocks = MarkdownMathBlockParser.parse("Price is \$5 today")
        assertEquals(1, blocks.size)
        assertTrue((blocks.single() as MarkdownMathBlock.Markdown).source.contains("\$5"))
    }
}
