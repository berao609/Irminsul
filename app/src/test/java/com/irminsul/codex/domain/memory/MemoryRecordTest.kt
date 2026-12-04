package com.irminsul.codex.domain.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MemoryRecordTest {
    private val provenance = MemoryProvenance(
        sourceType = MemorySourceType.USER_PROVIDED,
        capturedAtEpochMillis = 100L
    )

    @Test
    fun acceptsCandidateWithExplicitUserProvenance() {
        val record = MemoryRecord(
            id = "memory-1",
            category = MemoryCategory.PROFILE,
            content = "Prefers concise reports",
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L,
            provenance = provenance
        )

        assertEquals(MemoryStatus.CANDIDATE, record.status)
        assertEquals(MemorySourceType.USER_PROVIDED, record.provenance.sourceType)
        assertEquals(MemoryRecord.CURRENT_SCHEMA_VERSION, record.schemaVersion)
        assertEquals(1, record.revisions.size)
        assertEquals(record.content, record.revisions.single().content)
    }

    @Test
    fun rejectsInvalidConfidenceAndBlankSourceIdentifiers() {
        assertThrows(IllegalArgumentException::class.java) {
            provenance.copy(confidence = 1.1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            provenance.copy(sourceId = " ")
        }
    }

    @Test
    fun rejectsUpdateBeforeCreationAndSelfSupersession() {
        assertThrows(IllegalArgumentException::class.java) {
            record(updatedAtEpochMillis = 99L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            record(supersedesRecordId = "memory-1")
        }
    }

    @Test
    fun requiresContiguousChronologicalRevisionsEndingAtCurrentContent() {
        val first = MemoryRevision(1, "Initial", 100L, provenance)
        val second = MemoryRevision(2, "Updated", 200L, provenance)

        val valid = record(updatedAtEpochMillis = 200L, content = "Updated", revisions = listOf(first, second))
        assertEquals("Updated", valid.revisions.last().content)

        assertThrows(IllegalArgumentException::class.java) {
            record(content = "Updated", revisions = listOf(first, second.copy(revision = 3)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            record(content = "Different", revisions = listOf(first, second))
        }
        assertThrows(IllegalArgumentException::class.java) {
            record(content = "Updated", revisions = listOf(first, second.copy(recordedAtEpochMillis = 50L)))
        }
    }

 
    @Test
    fun appendRevisionKeepsHistoryAndUpdatesCurrentProvenance() {
        val nextProvenance = provenance.copy(
            sourceId = "conversation-2",
            capturedAtEpochMillis = 200L
        )
        val updated = record().appendRevision(
            newContent = "Revised memory",
            recordedAtEpochMillis = 200L,
            newProvenance = nextProvenance
        )

        assertEquals("Revised memory", updated.content)
        assertEquals(200L, updated.updatedAtEpochMillis)
        assertEquals(nextProvenance, updated.provenance)
        assertEquals(listOf("A durable memory", "Revised memory"), updated.revisions.map { it.content })
        assertEquals(2, updated.revisions.last().revision)
    }

    @Test
    fun appendRevisionRejectsTimeBeforeCurrentUpdate() {
        assertThrows(IllegalArgumentException::class.java) {
            record(updatedAtEpochMillis = 150L).appendRevision(
                newContent = "Stale revision",
                recordedAtEpochMillis = 149L,
                newProvenance = provenance
            )
        }
    }

    private fun record(
        updatedAtEpochMillis: Long = 100L,
        content: String = "A durable memory",
        supersedesRecordId: String? = null,
        revisions: List<MemoryRevision>? = null
    ) = MemoryRecord(
        id = "memory-1",
        category = MemoryCategory.KNOWLEDGE,
        content = content,
        createdAtEpochMillis = 100L,
        updatedAtEpochMillis = updatedAtEpochMillis,
        provenance = provenance,
        supersedesRecordId = supersedesRecordId,
        revisions = revisions ?: listOf(
            MemoryRevision(
                revision = 1,
                content = content,
                recordedAtEpochMillis = 100L,
                provenance = provenance
            )
        )
    )
}
