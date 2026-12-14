package com.irminsul.codex.integration.vault

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class AndroidVaultWriteRecoveryJournalTest {
    @Test
    fun encryptedWriteAheadRecordSurvivesRepositoryRecreationAndCanBeCleared() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val treeUri = "content://test.provider/tree/vault"
        val documentId = "folder/note.md"
        val original = "Original Markdown\n\nKeep this exactly.\n".toByteArray(StandardCharsets.UTF_8)
        val replacement = "Replacement Markdown\n".toByteArray(StandardCharsets.UTF_8)
        val expectedRevision = sha256(original)
        val replacementRevision = sha256(replacement)

        val first = AndroidVaultWriteRecoveryJournal(context)
        first.write(
            treeUri,
            documentId,
            VaultWriteRecoveryRecord(expectedRevision, replacementRevision, original, replacement)
        )

        val files = context.noBackupFilesDir.resolve("vault-write-recovery").listFiles().orEmpty()
        assertNotNull(files.firstOrNull())
        val encryptedBytes = files.flatMap { it.readBytes().asIterable() }.toByteArray()
        assertEquals(false, String(encryptedBytes, StandardCharsets.UTF_8).contains("Original Markdown"))

        val reopened = AndroidVaultWriteRecoveryJournal(context)
        val restored = reopened.read(treeUri, documentId)
        assertNotNull(restored)
        assertEquals(expectedRevision, restored!!.expectedRevision)
        assertEquals(replacementRevision, restored.replacementRevision)
        assertArrayEquals(original, restored.originalBytes)
        assertArrayEquals(replacement, restored.replacementBytes)

        reopened.clear(treeUri, documentId)
        assertNull(reopened.read(treeUri, documentId))
    }

    @Test
    fun encryptedOperationReceiptSurvivesRecreationAndCanBeAdvancedToVerified() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val key = "run-1:step-2:call-3"
        val first = AndroidVaultWriteRecoveryJournal(context)
        val prepared = VaultMutationReceipt(
            key, "content://test.provider/tree/vault", "folder/note.md",
            "a".repeat(64), "b".repeat(64), "PREPARED"
        )
        first.writeOperationReceipt(prepared)

        val reopened = AndroidVaultWriteRecoveryJournal(context)
        assertEquals(prepared, reopened.readOperationReceipt(key))
        val verified = prepared.copy(state = "VERIFIED")
        reopened.writeOperationReceipt(verified)
        assertEquals(verified, AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key))
    }

    @Test
    fun structuralOperationReceiptPreservesCreateIntentAndLegacyReceiptsDefaultToUpdate() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val key = "run-create:step-1:call-1"
        val journal = AndroidVaultWriteRecoveryJournal(context)
        val receipt = VaultMutationReceipt(
            idempotencyKey = key,
            treeUri = "content://test.provider/tree/vault",
            documentId = "",
            expectedRevision = sha256(byteArrayOf()),
            replacementRevision = sha256("new note".toByteArray(StandardCharsets.UTF_8)),
            state = "PREPARED",
            operationType = "CREATE",
            parentDocumentId = "root",
            requestedName = "new.md"
        )
        journal.writeOperationReceipt(receipt)
        assertEquals(receipt, AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key))

        val legacyKey = "legacy-update-receipt"
        val legacy = VaultMutationReceipt(
            legacyKey, "content://test.provider/tree/vault", "folder/note.md",
            "a".repeat(64), "b".repeat(64), "PREPARED"
        )
        journal.writeOperationReceipt(legacy)
        assertEquals("UPDATE", AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(legacyKey)?.operationType)
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
