package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyStoreException
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.data.memory.MemoryRecordEntity
import com.irminsul.codex.data.memory.MemoryRecordWithRevisions
import com.irminsul.codex.data.memory.MemoryRevisionEntity
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemorySourceType
import java.security.GeneralSecurityException
import java.security.KeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class MemoryRecordCipherTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var cipher: MemoryRecordCipher

    @Before
    fun setUp() {
        cipher = MemoryRecordCipher(context)
    }

    @After
    fun tearDown() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(MemoryRecordCipher.KEY_ALIAS)) {
            keyStore.deleteEntry(MemoryRecordCipher.KEY_ALIAS)
        }
    }

    @Test
    fun encryptsContentAndProvenanceAndRestoresRevisionHistory() {
        val original = sampleRecord()
        val encryptedRecord = cipher.encryptRecord(original)
        val encryptedRevisions = original.revisions.map { revision ->
            MemoryRevisionEntity(
                recordId = original.id,
                revision = revision.revision,
                encryptedPayload = cipher.encryptRevision(original.id, revision)
            )
        }

        assertFalse(encryptedRecord.contains(original.content))
        assertFalse(encryptedRevisions.any { it.encryptedPayload.contains(original.content) })

        val restored = cipher.decrypt(
            MemoryRecordWithRevisions(
                record = MemoryRecordEntity(
                    id = original.id,
                    updatedAtEpochMillis = original.updatedAtEpochMillis,
                    encryptedPayload = encryptedRecord
                ),
                revisions = encryptedRevisions
            )
        )

        assertEquals(original, restored)
    }

    @Test
    fun authenticatedPayloadCannotBeMovedToAnotherRecordId() {
        val original = sampleRecord()
        val encryptedRecord = cipher.encryptRecord(original)
        val encryptedRevisions = original.revisions.map { revision ->
            MemoryRevisionEntity(
                recordId = original.id,
                revision = revision.revision,
                encryptedPayload = cipher.encryptRevision(original.id, revision)
            )
        }
        val moved = MemoryRecordWithRevisions(
            record = MemoryRecordEntity(
                id = "different-record",
                updatedAtEpochMillis = original.updatedAtEpochMillis,
                encryptedPayload = encryptedRecord
            ),
            revisions = encryptedRevisions
        )

        assertThrows(GeneralSecurityException::class.java) {
            cipher.decrypt(moved)
        }
    }

    @Test
    fun modifiedCiphertextFailsAuthentication() {
        val original = sampleRecord()
        val encrypted = cipher.encryptRecord(original)
        val payload = Base64.decode(encrypted.removePrefix("v1:"), Base64.NO_WRAP)
        payload[payload.lastIndex] = (payload.last().toInt() xor 1).toByte()
        val tampered = "v1:" + Base64.encodeToString(payload, Base64.NO_WRAP)

        val record = MemoryRecordWithRevisions(
            record = MemoryRecordEntity(
                id = original.id,
                updatedAtEpochMillis = original.updatedAtEpochMillis,
                encryptedPayload = tampered
            ),
            revisions = emptyList()
        )

        assertThrows(GeneralSecurityException::class.java) {
            cipher.decrypt(record)
        }
    }

    private fun sampleRecord(): MemoryRecord {
        val provenance = MemoryProvenance(
            sourceType = MemorySourceType.USER_PROVIDED,
            sourceId = "test-source",
            capturedAtEpochMillis = 100L,
            confidence = 1f
        )
        return MemoryRecord(
            id = "memory-cipher-test",
            category = MemoryCategory.PROFILE,
            content = "Sensitive personal memory",
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L,
            provenance = provenance
        )
    }
}
