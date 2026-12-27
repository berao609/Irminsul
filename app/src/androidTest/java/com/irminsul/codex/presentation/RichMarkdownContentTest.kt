package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

class RichMarkdownContentTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun markdownAndLatexSourceRemainAvailableInComposeSemantics() {
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(
                    """
                    A **grounded** statement.

                    ${'$'}${'$'}x^2 + y^2 = z^2${'$'}${'$'}
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A grounded statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            ${'$'}x^2${'$'}
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        // The code token must remain readable as literal code, not become a formula.
        composeRule.onNodeWithText("${'$'}x^2${'$'}", substring = true).fetchSemanticsNode()
        composeRule.onNodeWithText("x^2").assertDoesNotExist()
        composeRule.onNodeWithText(source, substring = true).assertDoesNotExist()
    }

    @Test
    fun inlineParenthesisLatexIsRenderedAndAccessibleAlongsideDisplayMath() {
        val dollar = 36.toChar()
        val source = "Inline \\(x^2\\) and display " + dollar + dollar + "y^2" + dollar + dollar
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText("x^2").fetchSemanticsNode()
        composeRule.onNodeWithText("y^2").fetchSemanticsNode()
    }
}
