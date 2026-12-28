package com.irminsul.codex.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * Saveable identity for the open Library document and its selected evidence passage.
 *
 * Keeping IDs and ordinals (not DocumentRecord objects) allows the screen to reload the
 * authoritative encrypted record after Android recreates the composition or process.
 */
internal data class DocumentPreviewState(
    val previewDocumentId: MutableState<String?>,
    val highlightedPassageOrdinal: MutableState<Int?>
)

@Composable
internal fun rememberDocumentPreviewState(): DocumentPreviewState = DocumentPreviewState(
    previewDocumentId = rememberSaveable { mutableStateOf<String?>(null) },
    highlightedPassageOrdinal = rememberSaveable { mutableStateOf<Int?>(null) }
)
