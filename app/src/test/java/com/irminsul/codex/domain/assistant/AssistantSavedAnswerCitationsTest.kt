package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.DocumentRepository
import com.irminsul.codex.domain.document.DocumentSearchResult
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantSavedAnswerCitationsTest {
    @Test
    fun reopeningResolvesOnlyExistingExactDocumentAndPassageButKeepsItUnverified() = runBlocking {
        val repository = FakeDocumentRepository(
            records = mapOf("doc-1" to document("doc-1"))
        )
        val answer = "Answer [source:verified:document:doc-1:passage:0]."

        val resolved = AssistantSavedAnswerCitations.resolve(answer, repository)

        assertEquals(1, resolved.size)
        assertEquals("doc-1", resolved.single().documentId)
        assertEquals(0, resolved.single().passageOrdinal)
        assertEquals("Original source", resolved.single().documentTitle)
        assertEquals(
            SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED,
            resolved.single().status
        )
    }

    @Test
    fun reopeningMarksDeletedDocumentsAndMissingPassagesAsStale() = runBlocking {
        val repository = FakeDocumentRepository(
            records = mapOf("doc-1" to document("doc-1"))
        )
        val answer = """
            First [source:verified:document:doc-gone:passage:0].
            Second [source:verified:document:doc-1:passage:8].
        """.trimIndent()

        val resolved = AssistantSavedAnswerCitations.resolve(answer, repository)

        assertEquals(
            listOf(
                SavedAnswerCitationStatus.DOCUMENT_MISSING,
                SavedAnswerCitationStatus.PASSAGE_MISSING
            ),
            resolved.map { it.status }
        )
    }

    @Test
    fun duplicateMarkersAreDeduplicatedAndUnavailableLookupsFailClosed() = runBlocking {
        val answer = "A [source:verified:document:doc-1:passage:0] B [source:verified:document:doc-1:passage:0]."
        val unavailable = AssistantSavedAnswerCitations.resolve(answer, null)

        assertEquals(1, unavailable.size)
        assertEquals(SavedAnswerCitationStatus.LOOKUP_UNAVAILABLE, unavailable.single().status)
        assertTrue(unavailable.single().documentTitle == null)
    }

    @Test
    fun reopeningComparesSaveTimeRevisionWithoutClaimingGenerationTimeProof() = runBlocking {
        val savedRevision = "a".repeat(64)
        val currentRevision = "b".repeat(64)
        val unchanged = AssistantSavedAnswerCitations.resolveSavedNote(savedNote(savedRevision),
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", savedRevision))))
        assertEquals(SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT, unchanged.single().status)
        assertEquals(savedRevision, unchanged.single().sourceRevisionAtSave)
        assertEquals(savedRevision, unchanged.single().currentSourceRevision)
        assertEquals(3, unchanged.single().pageAtSave)
        assertEquals("page[3]/block[2]", unchanged.single().selectorAtSave)

        val changed = AssistantSavedAnswerCitations.resolveSavedNote(savedNote(savedRevision),
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", currentRevision))))
        assertEquals(SavedAnswerCitationStatus.SOURCE_REVISION_CHANGED_SINCE_SAVE, changed.single().status)
        assertEquals(currentRevision, changed.single().currentSourceRevision)

        val unavailable = AssistantSavedAnswerCitations.resolveSavedNote(savedNote("unavailable"),
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", currentRevision))))
        assertEquals(SavedAnswerCitationStatus.SAVE_TIME_REVISION_UNAVAILABLE, unavailable.single().status)

        val currentUnavailable = AssistantSavedAnswerCitations.resolveSavedNote(savedNote(savedRevision),
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1"))))
        assertEquals(SavedAnswerCitationStatus.CURRENT_REVISION_UNAVAILABLE, currentUnavailable.single().status)
    }

    @Test
    fun savedNoteReopeningKeepsMissingDocumentAndPassageStale() = runBlocking {
        val note = savedNote("a".repeat(64)).replace("doc-1", "doc-gone")
        val missing = AssistantSavedAnswerCitations.resolveSavedNote(note, FakeDocumentRepository(emptyMap()))
        assertEquals(SavedAnswerCitationStatus.DOCUMENT_MISSING, missing.single().status)

        val missingPassageNote = savedNote("a".repeat(64)).replace("passage:0", "passage:9")
            .replace("passage_ordinal: 0", "passage_ordinal: 9")
        val missingPassage = AssistantSavedAnswerCitations.resolveSavedNote(missingPassageNote,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", "a".repeat(64)))))
        assertEquals(SavedAnswerCitationStatus.PASSAGE_MISSING, missingPassage.single().status)
    }

    @Test
    fun duplicateSaveSnapshotsForSameCitationAreTreatedAsUnverified() = runBlocking {
        val revision = "a".repeat(64)
        val note = savedNote(revision).replace(
            "    source_selector_at_save: \"page[3]/block[2]\"",
            "    source_selector_at_save: \"page[3]/block[2]\"\n" +
                "  - document_id: \"doc-1\"\n" +
                "    passage_ordinal: 0\n" +
                "    source_revision_at_save: \"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\""
        )
        val resolved = AssistantSavedAnswerCitations.resolveSavedNote(
            note,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", revision)))
        )

        assertEquals(1, resolved.size)
        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, resolved.single().status)
        assertEquals(null, resolved.single().sourceRevisionAtSave)
    }

    @Test
    fun malformedRevisionSnapshotDoesNotMasqueradeAsAChangedSource() = runBlocking {
        val note = savedNote("not-a-sha256-revision")
        val resolved = AssistantSavedAnswerCitations.resolveSavedNote(
            note,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", "b".repeat(64))))
        )

        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, resolved.single().status)
        assertEquals(null, resolved.single().sourceRevisionAtSave)
    }

    @Test
    fun markdownHorizontalRulesWithoutFrontMatterDoNotHideCitations() = runBlocking {
        val note = """
            Study notes
            ---

            Evidence [source:verified:document:doc-1:passage:0].

            ---
            More notes.
        """.trimIndent()
        val resolved = AssistantSavedAnswerCitations.resolveSavedNote(
            note,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1")))
        )

        assertEquals(1, resolved.size)
        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, resolved.single().status)
    }

    @Test
    fun oversizedFrontMatterIsIgnoredWithoutDroppingTheAnswerCitation() = runBlocking {
        val note = savedNote("a".repeat(64)).replace(
            "source_revision_status:",
            "padding: \"" + "x".repeat(65 * 1024) + "\"\\nsource_revision_status:"
        )
        val resolved = AssistantSavedAnswerCitations.resolveSavedNote(
            note,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", "a".repeat(64))))
        )

        assertEquals(1, resolved.size)
        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, resolved.single().status)
    }

    @Test
    fun incompleteFrontMatterDoesNotDiscardCitationBodyOrTrustItsSnapshot() = runBlocking {
        val note = savedNote("a".repeat(64)).replace("\n---\n\n# Answer", "\n# Answer")
        val resolved = AssistantSavedAnswerCitations.resolveSavedNote(
            note,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", "a".repeat(64))))
        )

        assertEquals(1, resolved.size)
        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, resolved.single().status)
        assertEquals(null, resolved.single().sourceRevisionAtSave)
    }

    @Test
    fun repositoryCancellationIsPropagatedInsteadOfReportedAsUnavailable() = runBlocking {
        val repository = object : DocumentRepository {
            override suspend fun save(document: DocumentRecord) = Unit
            override suspend fun get(id: String): DocumentRecord? {
                throw kotlinx.coroutines.CancellationException("caller cancelled")
            }
            override suspend fun recent(limit: Int): List<DocumentRecord> = emptyList()
            override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
            override suspend fun delete(id: String) = Unit
        }

        var cancellationPropagated = false
        try {
            AssistantSavedAnswerCitations.resolveSavedNote(savedNote("a".repeat(64)), repository)
        } catch (_: kotlinx.coroutines.CancellationException) {
            cancellationPropagated = true
        }

        assertTrue(cancellationPropagated)
    }

    @Test
    fun duplicateFieldsInsideOneSnapshotInvalidateItsProvenance() = runBlocking {
        val revision = "a".repeat(64)
        val note = savedNote(revision).replace(
            "    source_revision_at_save: \"$revision\"",
            "    source_revision_at_save: \"$revision\"\\n" +
                "    source_revision_at_save: \"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\""
        )
        val resolved = AssistantSavedAnswerCitations.resolveSavedNote(
            note,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", revision)))
        )

        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, resolved.single().status)
        assertEquals(null, resolved.single().sourceRevisionAtSave)
    }

    @Test
    fun snapshotCountAboveThePersistedLimitCannotAuthorizeAnyCitation() = runBlocking {
        val snapshots = (1..51).joinToString("\\n") { index ->
            "  - document_id: \"doc-$index\"\\n" +
                "    passage_ordinal: 0\\n" +
                "    source_revision_at_save: \"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\""
        }
        val note = "---\\ntype: assistant-generated-answer\\nsource_citations:\\n" +
            snapshots + "\\n---\\n\\nEvidence [source:verified:document:doc-1:passage:0]."
        val resolved = AssistantSavedAnswerCitations.resolveSavedNote(
            note,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", "a".repeat(64))))
        )

        assertEquals(1, resolved.size)
        assertEquals(SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED, resolved.single().status)
        assertEquals(null, resolved.single().sourceRevisionAtSave)
    }

    @Test
    fun invalidSavedPageAndSelectorAreNotExposedAsSourceCoordinates() = runBlocking {
        val revision = "a".repeat(64)
        val note = savedNote(revision)
            .replace("source_page_at_save: 3", "source_page_at_save: -3")
            .replace(
                "source_selector_at_save: \"page[3]/block[2]\"",
                "source_selector_at_save: \"page[3]/block[2]\\\\nforged\""
            )
        val resolved = AssistantSavedAnswerCitations.resolveSavedNote(
            note,
            FakeDocumentRepository(mapOf("doc-1" to document("doc-1", revision)))
        )

        assertEquals(SavedAnswerCitationStatus.SOURCE_REVISION_MATCHES_SAVE_SNAPSHOT, resolved.single().status)
        assertEquals(null, resolved.single().pageAtSave)
        assertEquals(null, resolved.single().selectorAtSave)
    }

    @Test
    fun cancellationWhileWaitingForCitationLookupStopsAllWorkersAndReleasesPermits() = runBlocking {
        val active = java.util.concurrent.atomic.AtomicInteger()
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val repository = object : DocumentRepository {
            override suspend fun save(document: DocumentRecord) = Unit
            override suspend fun get(id: String): DocumentRecord? {
                active.incrementAndGet()
                if (active.get() == 4) started.complete(Unit)
                try {
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    active.decrementAndGet()
                }
            }
            override suspend fun recent(limit: Int): List<DocumentRecord> = emptyList()
            override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
            override suspend fun delete(id: String) = Unit
        }
        val answer = (1..12).joinToString(" ") { id ->
            "[source:verified:document:doc-$id:passage:0]"
        }
        val resolution = launch {
            AssistantSavedAnswerCitations.resolve(answer, repository)
        }

        started.await()
        resolution.cancel()
        resolution.join()

        assertTrue(resolution.isCancelled)
        assertEquals(0, active.get())
    }

    @Test
    fun savedCitationLookupsAreBoundedAndPreserveMarkerOrder() = runBlocking {
        val active = java.util.concurrent.atomic.AtomicInteger()
        val maximum = java.util.concurrent.atomic.AtomicInteger()
        val ids = (1..12).map { "doc-$it" }
        val repository = object : DocumentRepository {
            override suspend fun save(document: DocumentRecord) = Unit
            override suspend fun get(id: String): DocumentRecord? {
                val now = active.incrementAndGet()
                maximum.updateAndGet { previous -> maxOf(previous, now) }
                try {
                    kotlinx.coroutines.delay(10)
                    return document(id)
                } finally {
                    active.decrementAndGet()
                }
            }
            override suspend fun recent(limit: Int): List<DocumentRecord> = emptyList()
            override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
            override suspend fun delete(id: String) = Unit
        }
        val answer = ids.joinToString(" ") { id ->
            "[source:verified:document:$id:passage:0]"
        }

        val resolved = AssistantSavedAnswerCitations.resolve(answer, repository)

        assertEquals(ids, resolved.map { it.documentId })
        assertTrue("Lookups should overlap", maximum.get() > 1)
        assertTrue("Lookup concurrency must stay bounded", maximum.get() <= 4)
        assertTrue(resolved.all { it.status == SavedAnswerCitationStatus.AVAILABLE_BUT_UNVERIFIED })
    }

    private fun savedNote(revision: String) = """---
type: assistant-generated-answer
source_revision_status: captured-at-save-only-not-answer-generation
source_citations:
  - document_id: "doc-1"
    passage_ordinal: 0
    source_revision_at_save: "$revision"
    source_page_at_save: 3
    source_selector_at_save: "page[3]/block[2]"
---

# Answer

Evidence [source:verified:document:doc-1:passage:0].
"""

    private fun document(id: String, revision: String? = null) = DocumentRecord(
        id = id,
        title = "Original source",
        mediaType = "text/markdown",
        sourceUri = "content://documents/$id",
        importedAtEpochMillis = 1L,
        originalByteCount = 10,
        sourceRevision = revision,
        passages = listOf(DocumentPassage(ordinal = 0, text = "The original evidence."))
    )

    private class FakeDocumentRepository(
        private val records: Map<String, DocumentRecord>
    ) : DocumentRepository {
        override suspend fun save(document: DocumentRecord) = Unit
        override suspend fun get(id: String): DocumentRecord? = records[id]
        override suspend fun recent(limit: Int): List<DocumentRecord> = records.values.take(limit)
        override suspend fun search(query: String, limit: Int): List<DocumentSearchResult> = emptyList()
        override suspend fun delete(id: String) = Unit
    }
}
