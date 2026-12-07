package com.irminsul.codex.integration.memory

import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.domain.memory.MemoryStatus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class MemoryArchiveCodecTest {
    private val codec = MemoryArchiveCodec()

    @Test
    fun roundTripPreservesRecordProvenanceAndEveryRevision() {
        val original = record().appendRevision(
            newContent = "Updated project decision",
            recordedAtEpochMillis = 300,
            newProvenance = provenance(MemorySourceType.IMPORTED, "import:source-b", 300)
        ).copy(status = MemoryStatus.ACCEPTED)

        val archive = codec.encode(listOf(original), RECOVERY_KEY, 500)
        val restored = codec.decode(archive, RECOVERY_KEY)

        assertEquals(listOf(original), restored)
    }

    @Test
    fun encodeRejectsRevisionHistoryThatDecodeCannotRestore() {
        val original = record()
        val oversized = original.copy(
            revisions = original.revisions.mapIndexed { index, revision ->
                revision.copy(revision = index + 1)
            } + List(10_000) { index ->
                original.revisions.first().copy(revision = index + 2)
            }
        )

        assertThrows(MemoryArchiveException::class.java) {
            codec.encode(listOf(oversized), RECOVERY_KEY, 500)
        }
    }

    @Test
    fun archiveDoesNotExposeMemoryContentOrProvenance() {
        val archive = codec.encode(listOf(record()), RECOVERY_KEY, 500)
        val text = String(archive, StandardCharsets.UTF_8)

        assertTrue(text.contains(MemoryArchiveCodec.FORMAT_ID))
        assertTrue(!text.contains("private project detail"))
        assertTrue(!text.contains("source-secret"))
    }

    @Test
    fun wrongRecoveryKeyIsRejectedWithoutReturningPartialRecords() {
        val archive = codec.encode(listOf(record()), RECOVERY_KEY, 500)

        assertThrows(MemoryArchiveException::class.java) {
            codec.decode(archive, "a-different-recovery-key".toCharArray())
        }
    }

    @Test
    fun authenticatedCiphertextTamperingIsRejected() {
        val archive = codec.encode(listOf(record()), RECOVERY_KEY, 500)
        val envelope = JSONObject(String(archive, StandardCharsets.UTF_8))
        val ciphertext = envelope.getString("ciphertext")
        val replacement = (if (ciphertext[0] == 'A') "B" else "A") + ciphertext.substring(1)
        envelope.put("ciphertext", replacement)

        assertThrows(MemoryArchiveException::class.java) {
            codec.decode(envelope.toString().toByteArray(StandardCharsets.UTF_8), RECOVERY_KEY)
        }
    }

    @Test
    fun unsupportedFormatVersionIsRejectedBeforeDecryption() {
        val archive = codec.encode(listOf(record()), RECOVERY_KEY, 500)
        val envelope = JSONObject(String(archive, StandardCharsets.UTF_8))
        envelope.put("formatVersion", 99)

        assertThrows(MemoryArchiveException::class.java) {
            codec.decode(envelope.toString().toByteArray(StandardCharsets.UTF_8), RECOVERY_KEY)
        }
    }

    @Test
    fun duplicateIdsAndWeakRecoveryKeysAreRejectedBeforeEncryption() {
        val memory = record()
        assertThrows(IllegalArgumentException::class.java) {
            codec.encode(listOf(memory, memory), RECOVERY_KEY, 500)
        }
        assertThrows(IllegalArgumentException::class.java) {
            codec.encode(listOf(memory), "short".toCharArray(), 500)
        }
    }

    private fun record(): MemoryRecord {
        val provenance = provenance(MemorySourceType.USER_PROVIDED, "source-secret", 100)
        return MemoryRecord(
            id = "memory-1",
            category = MemoryCategory.PROJECT,
            content = "private project detail",
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 100,
            provenance = provenance
        )
    }

    private fun provenance(type: MemorySourceType, sourceId: String, capturedAt: Long) =
        MemoryProvenance(
            sourceType = type,
            sourceId = sourceId,
            capturedAtEpochMillis = capturedAt,
            effectiveAtEpochMillis = capturedAt - 10,
            confidence = 0.85f
        )

    companion object {
        private val RECOVERY_KEY = "user-owned recovery phrase".toCharArray()
    }
}
