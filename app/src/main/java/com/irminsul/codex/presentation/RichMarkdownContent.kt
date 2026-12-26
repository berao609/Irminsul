package com.irminsul.codex.presentation

import android.widget.TextView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.MaterialTheme
import io.noties.markwon.Markwon
import io.ratex.RaTeXView

/** Shared offline Markdown + native LaTeX renderer for Library previews and Assistant messages. */
@Composable
internal fun RichMarkdownContent(source: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val markwon = remember(context) { Markwon.create(context) }
    val contentColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val blocks = remember(source) { MarkdownMathBlockParser.parse(source) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownMathBlock.Markdown -> if (block.source.isNotBlank()) {
                    AndroidView(
                        modifier = Modifier.fillMaxWidth(),
                        factory = { viewContext ->
                            TextView(viewContext).apply {
                                setTextColor(contentColor)
                                textSize = 16f
                                includeFontPadding = true
                            }
                        },
                        update = { textView ->
                            textView.setTextColor(contentColor)
                            markwon.setMarkdown(textView, block.source)
                        }
                    )
                }
                is MarkdownMathBlock.Math -> AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { viewContext -> RaTeXView(viewContext) },
                    update = { mathView ->
                        mathView.latex = block.latex
                        mathView.fontSize = 20f
                        mathView.displayMode = block.displayMode
                        mathView.color = contentColor
                    }
                )
            }
        }
    }
}
