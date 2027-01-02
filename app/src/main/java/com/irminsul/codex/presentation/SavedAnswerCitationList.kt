package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.irminsul.codex.domain.assistant.SavedAnswerCitationReference
import com.irminsul.codex.domain.assistant.SavedAnswerCitationStatus

@Composable
internal fun SavedAnswerCitationList(
    citations: List<SavedAnswerCitationReference>,
    isEditing: Boolean,
    isMutating: Boolean,
    onOpenLibrarySource: (String, Int) -> Unit
) {
    if (citations.isEmpty()) {
        Text(
            "No recognized verified-document citations are available in this note.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    citations.forEach { citation ->
        val title = citation.documentTitle ?: citation.documentId
        val savedLocation = buildList {
            citation.pageAtSave?.let { add("page $it") }
            citation.selectorAtSave?.let { add(it) }
        }.joinToString(" · ")
        val statusText = when (citation.status) {
            SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED ->
                "Passage exists now, but no save-time revision snapshot is available. Verify the original before relying on it."
            SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT ->
                "The current source revision matches the snapshot taken when this note was saved. This does not prove which revision the provider saw when it generated the answer."
            SavedAnswerCitationStatus.SOURCE_REVISION_CHANGED_SINCE_SAVE ->
                "The source changed after this note was saved. The exact cited passage still exists, but the saved snapshot no longer matches the current source."
            SavedAnswerCitationStatus.SAVE_TIME_REVISION_UNAVAILABLE ->
                "The source revision could not be captured when this note was saved. The current passage exists, but its historical source version cannot be compared."
            SavedAnswerCitationStatus.CURRENT_REVISION_UNAVAILABLE ->
                "The current Library record has no verifiable source revision. The passage exists, but source-version comparison is unavailable."
            SavedAnswerCitationStatus.DOCUMENT_MISSING ->
                "Original Library document is missing. This reference is stale."
            SavedAnswerCitationStatus.PASSAGE_MISSING ->
                "The referenced passage no longer exists in this document. This reference is stale."
            SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE ->
                "Could not check this reference. It is not being treated as valid."
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "$title · passage ${citation.passageOrdinal + 1}",
                style = MaterialTheme.typography.labelLarge
            )
            if (savedLocation.isNotEmpty()) {
                Text(
                    "Saved source location: $savedLocation",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (citation.status == SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT)
                    MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
            )
            if (citation.status in setOf(
                    SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED,
                    SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT,
                    SavedAnswerCitationStatus.SOURCE_REVISION_CHANGED_SINCE_SAVE,
                    SavedAnswerCitationStatus.SAVE_TIME_REVISION_UNAVAILABLE,
                    SavedAnswerCitationStatus.CURRENT_REVISION_UNAVAILABLE
                )) {
                TextButton(
                    enabled = !isEditing && !isMutating,
                    onClick = { onOpenLibrarySource(citation.documentId, citation.passageOrdinal) }
                ) {
                    Text("Open current source passage")
                }
            }
        }
    }
}
