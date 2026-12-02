package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

@Composable
fun CodexScreenHeader(
    title: String,
    uid: String,
    serverName: String?,
    onOpenAi: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (title.isNotBlank() || uid.isNotBlank()) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(CodexSpacing.xxs)
            ) {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        modifier = Modifier.semantics { heading() },
                        style = CodexTextRoles.screenTitle,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                if (uid.isNotBlank()) {
                    Text(
                        text = "UID ${uid.trim()} · ${serverName.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (title.isBlank() && uid.isBlank() && onOpenAi != null) {
            Spacer(Modifier.weight(1f))
        }
        onOpenAi?.let { openAi ->
            FilledTonalIconButton(
                onClick = openAi,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            ) {
                AppIcon(
                    AppIconName.AI_ASSISTANT,
                    contentDescription = "Open AI assistant",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}


/** Shared compact header for nested destinations across the app shell. */
@Composable
internal fun CodexDestinationHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    onOpenAi: (() -> Unit)? = null
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth()
                .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (onBack != null) {
                androidx.compose.material3.IconButton(
                    onClick = onBack,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    AppIcon(AppIconName.BACK, contentDescription = "Back")
                }
            }
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = CodexTextRoles.screenTitle
                )
            }
            if (title.isBlank() && onBack == null && onOpenAi != null) {
                Spacer(Modifier.weight(1f))
            }
            if (onOpenAi != null) {
                androidx.compose.material3.FilledTonalIconButton(
                    onClick = onOpenAi,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    AppIcon(AppIconName.AI_ASSISTANT, contentDescription = "Open AI assistant")
                }
            }
        }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}


/** Shared page structure for ordinary nested destinations. */
@Composable
internal fun CodexNestedDestinationLayout(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onOpenAi: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    immersive: Boolean = false,
    showImmersiveHeader: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    if (immersive) {
        Box(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = contentPadding)
                    .padding(
                        top = if (showImmersiveHeader) 56.dp else 0.dp,
                        bottom = contentPadding
                    ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content
            )
            if (showImmersiveHeader) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 4.dp, vertical = 0.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                            AppIcon(AppIconName.BACK, contentDescription = "Back", modifier = Modifier.size(18.dp))
                        }
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }
                    if (onOpenAi != null) {
                        IconButton(onClick = onOpenAi, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                            AppIcon(AppIconName.AI_ASSISTANT, contentDescription = "Open AI assistant", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            CodexDestinationHeader(
                title = title,
                onBack = onBack,
                onOpenAi = onOpenAi
            )
            Column(
                modifier = Modifier.fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content
            )
        }
    }
}
