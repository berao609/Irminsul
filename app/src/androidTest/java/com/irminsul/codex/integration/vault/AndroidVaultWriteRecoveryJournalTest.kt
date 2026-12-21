package com.irminsul.codex.integration.vault

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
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
        val creating = prepared.copy(state = "CREATING")
        reopened.writeOperationReceipt(creating)
        assertEquals(creating, AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key))
        val created = creating.copy(documentId = "provider-document-42", state = "CREATED")
        reopened.writeOperationReceipt(created)
        assertEquals(created, AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key))
        val verified = created.copy(state = "VERIFIED")
        reopened.writeOperationReceipt(verified)
        assertEquals(verified, AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key))
        val conflict = created.copy(state = "CONFLICT")
        reopened.writeOperationReceipt(conflict)
        assertEquals(conflict, AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key))
    }


    @Test
    fun corruptCommittedWriteAheadRecordFailsClosedInsteadOfLookingAbsent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val treeUri = "content://test.provider/tree/corrupt-journal"
        val documentId = "folder/corrupt.md"
        val original = "Preserve this recovery record.".toByteArray(StandardCharsets.UTF_8)
        val replacement = "Replacement.".toByteArray(StandardCharsets.UTF_8)
        val journal = AndroidVaultWriteRecoveryJournal(context)
        journal.write(
            treeUri,
            documentId,
            VaultWriteRecoveryRecord(sha256(original), sha256(replacement), original, replacement)
        )

        val baseFile = context.noBackupFilesDir.resolve("vault-write-recovery")
            .resolve("${sha256(treeUri)}-${sha256(documentId)}.write")
        val corrupted = baseFile.readBytes()
        corrupted[corrupted.lastIndex] = (corrupted.last().toInt() xor 0x01).toByte()
        baseFile.writeBytes(corrupted)

        try {
            AndroidVaultWriteRecoveryJournal(context).read(treeUri, documentId)
            fail("A corrupt committed recovery record must not be reported as absent.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The encrypted vault write-recovery record is invalid or cannot be authenticated.",
                expected.message
            )
        }
    }


    @Test
    fun corruptCommittedOperationReceiptFailsClosedInsteadOfLookingAbsent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val key = "corrupt-receipt-${System.currentTimeMillis()}"
        val journal = AndroidVaultWriteRecoveryJournal(context)
        journal.writeOperationReceipt(
            VaultMutationReceipt(
                key, "content://test.provider/tree/vault", "note.md",
                "a".repeat(64), "b".repeat(64), "PREPARED"
            )
        )

        val receipt = context.noBackupFilesDir.resolve("vault-write-recovery")
            .resolve("operation-${sha256(key)}.receipt")
        val corrupted = receipt.readBytes()
        corrupted[corrupted.lastIndex] = (corrupted.last().toInt() xor 0x01).toByte()
        receipt.writeBytes(corrupted)

        try {
            AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key)
            fail("A corrupt committed operation receipt must not be reported as absent.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The encrypted vault operation receipt is invalid or cannot be authenticated.",
                expected.message
            )
        }
    }

    private fun sha256(value: String): String =
        sha256(value.toByteArray(StandardCharsets.UTF_8))

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
