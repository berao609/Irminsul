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

        // Match the literal code token within Markwon plain text; code blocks may
        // include surrounding whitespace in their accessible text representation.
        composeRule.onNodeWithText("${'.fetchSemanticsNode()
        // It must not be exposed as a separate LaTeX-rendered formula node.
        composeRule.onNodeWithText("x^2").assertDoesNotExist()
        composeRule.onNodeWithText(source, substring = true).assertDoesNotExist()
    }
}
}x^2${'.fetchSemanticsNode()
        // It must not be exposed as a separate LaTeX-rendered formula node.
        composeRule.onNodeWithText("x^2").assertDoesNotExist()
        composeRule.onNodeWithText(source, substring = true).assertDoesNotExist()
    }
}
}", substring = true).fetchSemanticsNode()
        // It must not be exposed as a separate LaTeX-rendered formula node.
        composeRule.onNodeWithText("x^2").assertDoesNotExist()
        composeRule.onNodeWithText(source, substring = true).assertDoesNotExist()
    }
}
