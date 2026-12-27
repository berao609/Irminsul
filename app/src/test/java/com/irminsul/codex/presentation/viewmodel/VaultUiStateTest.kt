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
    fun currentVaultFileCheckRejectsMissingOrMovedProviderIdentity() {
        val original = VaultFile("provider-id-1", "notes.md", "Notes/notes.md", 40, 1, true)
        val state = VaultUiState(files = listOf(original))

        assertTrue(state.containsCurrentVaultFile(original))
        assertFalse(state.containsCurrentVaultFile(original.copy(relativePath = "Archive/notes.md")))
        assertFalse(state.containsCurrentVaultFile(original.copy(documentId = "provider-id-2")))
        assertFalse(VaultUiState().containsCurrentVaultFile(original))
    }

    @Test
    fun noteLoadIdentityRejectsSupersededRequestsAndVaultSwitches() {
        val firstVault = VaultUiState(vault = VaultLocation("content://vault-a", "Vault A", true, true))
        val firstRequest = VaultNoteOpenIdentity(generation = 4, vaultTreeUri = "content://vault-a")

        assertTrue(firstVault.isCurrentNoteOpen(firstRequest, activeGeneration = 4))
        assertFalse(firstVault.isCurrentNoteOpen(firstRequest, activeGeneration = 5))

        val switchedVault = firstVault.copy(
            vault = VaultLocation("content://vault-b", "Vault B", true, true)
        )
        assertFalse(switchedVault.isCurrentNoteOpen(firstRequest, activeGeneration = 4))
    }

    @Test
    fun vaultSwitchClearsSelectedNoteAndAllCitationState() {
        val state = selectedNoteState(offlineCopy = true)

        val switched = state.reconcileSelectedNoteForVault("content://vault-b")

        assertNull(switched.selectedNote)
        assertNull(switched.selectedDocument)
        assertNull(switched.streamedNote)
        assertTrue(switched.savedAnswerCitations.isEmpty())
        assertFalse(switched.selectedNoteIsOfflineCopy)
        assertFalse(switched.selectedNoteHasOfflineCopy)
    }

    @Test
    fun sameVaultRefreshClearsNoteOnlyWhenExactProviderIdentityDisappears() {
        val state = selectedNoteState(offlineCopy = false)
        val file = requireNotNull(state.selectedNote).file

        val stillPresent = state.reconcileSelectedNoteForVault(
            "content://vault-a",
            listOf(file.copy(sizeBytes = 999L, lastModifiedMillis = 99L))
        )
        val missing = state.reconcileSelectedNoteForVault(
            "content://vault-a",
            listOf(file.copy(relativePath = "Moved/answer.md"))
        )

        assertEquals(state.selectedNote, stillPresent.selectedNote)
        assertEquals(state.savedAnswerCitations, stillPresent.savedAnswerCitations)
        assertNull(missing.selectedNote)
        assertTrue(missing.savedAnswerCitations.isEmpty())
    }

    @Test
    fun vaultSwitchClearsLargeStreamedNoteEvenWithoutParsedSelection() {
        val file = VaultFile("large-note", "large.md", "large.md", 40L * 1024 * 1024, 1L, false)
        val state = VaultUiState(
            vault = VaultLocation("content://vault-a", "Vault A", true, false),
            streamedNote = VaultStreamedNote(file, linePages = listOf(listOf("old vault content")))
        )

        val switched = state.reconcileSelectedNoteForVault("content://vault-b")

        assertNull(switched.streamedNote)
    }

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

    @Test
    fun refreshInterruptsIncompleteLargeNoteButKeepsCompletedStream() {
        val file = VaultFile("large-note", "large.md", "large.md", 40L * 1024 * 1024, 1L, false)
        val loading = VaultUiState(
            streamedNote = VaultStreamedNote(file, linePages = listOf(listOf("partial")), isLoading = true)
        )
        val completed = loading.copy(streamedNote = loading.streamedNote?.copy(isLoading = false))

        val interrupted = loading.interruptIncompleteStreamForRefresh()
        val retained = completed.interruptIncompleteStreamForRefresh()

        assertNull(interrupted.streamedNote)
        assertTrue(interrupted.message.orEmpty().contains("interrupted by vault refresh"))
        assertEquals(completed.streamedNote, retained.streamedNote)
    }

    @Test
    fun offlineStreamFallbackDiscardsPartialProviderPagesBeforeReadingCachedCopy() {
        val file = VaultFile("large-note", "large.md", "large.md", 40L * 1024 * 1024, 1L, false)
        val partialProviderStream = VaultStreamedNote(
            file,
            linePages = listOf(listOf("partial provider text")),
            isLoading = true
        )

        val fallback = partialProviderStream.beginOfflineFallback()

        assertTrue(fallback.linePages.isEmpty())
        assertTrue(fallback.isLoading)
        assertTrue(fallback.isOfflineCopy)
        assertNull(fallback.error)
    }

    @Test
    fun streamedReaderLabelsOfflineCopiesAsReadOnlyAndPotentiallyStale() {
        val file = VaultFile("streamed", "large.md", "large.md", 40L * 1024 * 1024, 1L, false)

        assertEquals(
            "Large note · streamed read-only preview",
            VaultStreamedNote(file).statusLabel()
        )
        assertEquals(
            "Encrypted offline copy · read-only · may be out of date",
            VaultStreamedNote(file, isOfflineCopy = true).statusLabel()
        )
    }

    @Test
    fun clearingOfflineCopiesRemovesOfflineStreamButKeepsOnlineStream() {
        val file = VaultFile(
            documentId = "streamed-note",
            displayName = "large.md",
            relativePath = "large.md",
            sizeBytes = 40L * 1024 * 1024,
            lastModifiedMillis = 1L,
            isWritable = false
        )
        val offline = VaultUiState(
            vault = VaultLocation("content://vault-a", "Vault A", true, false),
            streamedNote = VaultStreamedNote(
                file, linePages = listOf(listOf("offline")), isLoading = false,
                revision = "offline-revision", isOfflineCopy = true
            )
        )
        val online = offline.copy(streamedNote = offline.streamedNote?.copy(isOfflineCopy = false))

        assertNull(offline.afterOfflineCopiesCleared("content://vault-a").streamedNote)
        assertEquals(online.streamedNote, online.afterOfflineCopiesCleared("content://vault-a").streamedNote)
    }

    @Test
    fun offlineCacheCompletionForPreviousVaultCannotClearCurrentVaultNoteState() {
        val currentFile = VaultFile(
            documentId = "current-note",
            displayName = "current.md",
            relativePath = "current.md",
            sizeBytes = 80L,
            lastModifiedMillis = 2L,
            isWritable = true
        )
        val currentNote = VaultNote(currentFile, "# Current vault note", "current-revision")
        val current = VaultUiState(
            vault = VaultLocation("content://vault-current", "Current", true, true),
            selectedNote = currentNote,
            selectedDocument = VaultMarkdownParser.parse(currentNote.content, currentFile.displayName),
            savedAnswerCitations = listOf(
                SavedAnswerCitationReference(
                    documentId = "current-source",
                    passageOrdinal = 0,
                    documentTitle = "Current source",
                    status = SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED
                )
            ),
            selectedNoteHasOfflineCopy = true,
            cacheUsage = com.irminsul.codex.domain.vault.VaultCacheUsage(
                offlineContentBytes = 512,
                offlineContentItems = 1
            )
        )

        val unchanged = current.afterOfflineCopiesCleared("content://vault-previous")

        assertEquals(current.selectedNote, unchanged.selectedNote)
        assertEquals(current.savedAnswerCitations, unchanged.savedAnswerCitations)
        assertEquals(current.cacheUsage, unchanged.cacheUsage)
        assertTrue(unchanged.selectedNoteHasOfflineCopy)
    }

    @Test
    fun clearingOfflineCopiesClosesOfflineNoteAndRemovesItsCitationState() {
        val state = selectedNoteState(offlineCopy = true)

        val cleared = state.afterOfflineCopiesCleared("content://vault-a")

        assertNull(cleared.selectedNote)
        assertNull(cleared.selectedDocument)
        assertNull(cleared.streamedNote)
        assertTrue(cleared.savedAnswerCitations.isEmpty())
        assertNull(cleared.linkIndex)
        assertFalse(cleared.selectedNoteIsOfflineCopy)
        assertFalse(cleared.selectedNoteHasOfflineCopy)
        assertFalse(cleared.isManagingCache)
        assertEquals(0L, cleared.cacheUsage.offlineContentBytes)
        assertEquals(0, cleared.cacheUsage.offlineContentItems)
        assertEquals("Encrypted offline copies removed. Original vault files were not changed.", cleared.message)
    }

    @Test
    fun clearingOfflineCopiesKeepsOnlineNoteButRemovesOfflineAvailability() {
        val state = selectedNoteState(offlineCopy = false)

        val cleared = state.afterOfflineCopiesCleared("content://vault-a")

        assertEquals(state.selectedNote, cleared.selectedNote)
        assertEquals(state.selectedDocument, cleared.selectedDocument)
        assertEquals(state.savedAnswerCitations, cleared.savedAnswerCitations)
        assertFalse(cleared.selectedNoteIsOfflineCopy)
        assertFalse(cleared.selectedNoteHasOfflineCopy)
        assertFalse(cleared.isManagingCache)
        assertEquals(0L, cleared.cacheUsage.offlineContentBytes)
        assertEquals(0, cleared.cacheUsage.offlineContentItems)
    }

    private fun selectedNoteState(offlineCopy: Boolean): VaultUiState {
        val file = VaultFile(
            documentId = "note-offline",
            displayName = "saved-answer.md",
            relativePath = "saved-answer.md",
            sizeBytes = 128L,
            lastModifiedMillis = 20L,
            isWritable = true
        )
        val note = VaultNote(file, "# Saved answer", "revision-offline")
        return VaultUiState(
            vault = VaultLocation("content://vault-a", "Vault A", true, true),
            selectedNote = note,
            selectedDocument = VaultMarkdownParser.parse(note.content, file.displayName),
            savedAnswerCitations = listOf(
                SavedAnswerCitationReference(
                    documentId = "source-1",
                    passageOrdinal = 2,
                    documentTitle = "Source",
                    status = SavedAnswerCitationStatus.SOURCE_REVISION_CHANGED_SINCE_SAVE
                )
            ),
            selectedNoteIsOfflineCopy = offlineCopy,
            selectedNoteHasOfflineCopy = true,
            cacheUsage = com.irminsul.codex.domain.vault.VaultCacheUsage(
                offlineContentBytes = 128L,
                offlineContentItems = 1
            ),
            isManagingCache = true
        )
    }

}
