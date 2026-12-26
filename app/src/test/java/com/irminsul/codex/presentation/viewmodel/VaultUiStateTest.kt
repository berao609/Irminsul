package com.irminsul.codex.presentation.viewmodel

import com.irminsul.codex.domain.assistant.SavedAnswerCitationReference
import com.irminsul.codex.domain.assistant.SavedAnswerCitationStatus
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultMarkdownParser
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultUiStateTest {
    @Test
    fun clearingSelectedNoteRemovesEveryNoteBoundCitationAndOfflineFlag() {
        val file = VaultFile(
            documentId = "note-1",
            displayName = "answer.md",
            relativePath = "answer.md",
            sizeBytes = 120L,
            lastModifiedMillis = 10L,
            isWritable = true
        )
        val originalNote = VaultNote(file, "# Saved answer", "revision-1")
        val original = VaultUiState(
            vault = VaultLocation("content://vault-a", "Vault A", true, true),
            selectedNote = originalNote,
            selectedDocument = VaultMarkdownParser.parse("# Saved answer", file.displayName),
            savedAnswerCitations = listOf(
                SavedAnswerCitationReference(
                    documentId = "doc-1",
                    passageOrdinal = 0,
                    documentTitle = "Source",
                    status = SavedAnswerCitationStatus.SOURCE_REVISION_CHANGED_SINCE_SAVE
                )
            ),
            selectedNoteIsOfflineCopy = true,
            selectedNoteHasOfflineCopy = true,
            isMutating = true,
            message = "Keep unrelated screen feedback."
        )

        assertTrue(original.isShowing(originalNote, "content://vault-a", offlineCopy = true))
        assertFalse(original.isShowing(originalNote, "content://vault-a", offlineCopy = false))
        assertFalse(original.isShowing(originalNote, "content://vault-b", offlineCopy = true))
        val changedRevision = VaultNote(file, "# Updated answer", "revision-2")
        assertFalse(original.isShowing(changedRevision, "content://vault-a", offlineCopy = true))
        val otherFile = file.copy(documentId = "note-2")
        assertFalse(original.isShowing(VaultNote(otherFile, "# Other", "revision-1"), "content://vault-a", offlineCopy = true))

        val cleared = original.withoutSelectedNote()

        assertNull(cleared.selectedNote)
        assertNull(cleared.selectedDocument)
        assertNull(cleared.streamedNote)
        assertTrue(cleared.savedAnswerCitations.isEmpty())
        assertNull(cleared.linkIndex)
        assertFalse(cleared.selectedNoteIsOfflineCopy)
        assertFalse(cleared.selectedNoteHasOfflineCopy)
        assertFalse(cleared.isMutating)
        assertFalse(cleared.isShowing(originalNote, "content://vault-a", offlineCopy = true))
        assertEquals("Keep unrelated screen feedback.", cleared.message)
    }
}
