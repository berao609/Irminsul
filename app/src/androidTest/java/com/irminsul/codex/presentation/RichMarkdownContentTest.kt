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

                    ${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            ${'
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}x^2 + y^2 = z^2${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}x^2${'
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}x^2 + y^2 = z^2${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}x^2 + y^2 = z^2${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}${'
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
}
                    """.trimIndent()
                )
            }
        }

        composeRule.onNodeWithText("A **grounded** statement.").fetchSemanticsNode()
        composeRule.onNodeWithText("x^2 + y^2 = z^2").fetchSemanticsNode()
    }

    @Test
    fun fencedCodeRemainsLiteralAndAccessible() {
        val source = """
            ```text
            $x^2$
            ```
        """.trimIndent()
        composeRule.setContent {
            MaterialTheme {
                RichMarkdownContent(source)
            }
        }

        composeRule.onNodeWithText(source).fetchSemanticsNode()
    }
}
