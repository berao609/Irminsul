package com.irminsul.codex.integration.vault

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.vault.VaultContentRevision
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
            key, "content://test.provider/tree/vault", "PENDING",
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
        assertEquals(verified, AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key))

        val conflictKey = key + "-conflict"
        val conflictPrepared = prepared.copy(idempotencyKey = conflictKey, documentId = "PENDING")
        reopened.writeOperationReceipt(conflictPrepared)
        val creatingConflict = conflictPrepared.copy(state = "CREATING")
        reopened.writeOperationReceipt(creatingConflict)
        val conflict = creatingConflict.copy(documentId = "provider-conflict-42", state = "CONFLICT")
        reopened.writeOperationReceipt(conflict)
        assertEquals(conflict, AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(conflictKey))
    }

    @Test
    fun operationReceiptCannotRollBackOrChangeMutationIdentity() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val key = "receipt-fence-" + System.currentTimeMillis()
        val journal = AndroidVaultWriteRecoveryJournal(context)
        val prepared = VaultMutationReceipt(
            key, "content://test.provider/tree/vault", "note.md",
            "a".repeat(64), "b".repeat(64), "PREPARED", "c".repeat(64)
        )
        journal.writeOperationReceipt(prepared)
        val verified = prepared.copy(state = "VERIFIED")
        journal.writeOperationReceipt(verified)

        try {
            journal.writeOperationReceipt(prepared)
            fail("A verified receipt must not roll back to PREPARED.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The vault mutation receipt cannot move backwards or change a terminal outcome.",
                expected.message
            )
        }

        try {
            journal.writeOperationReceipt(verified.copy(documentId = "different-note.md"))
            fail("An idempotency key must not be rebound to another document.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The provider document identity changed for an existing vault mutation.",
                expected.message
            )
        }

        try {
            journal.writeOperationReceipt(verified.copy(resourceIdentitySha256 = "d".repeat(64)))
            fail("An idempotency key must not be rebound to another resource identity.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The idempotency key is already bound to a different vault mutation.",
                expected.message
            )
        }
        assertEquals(verified, journal.readOperationReceipt(key))
    }


    @Test
    fun createReceiptCannotConfirmOrConflictWithoutProviderDocumentIdentity() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val journal = AndroidVaultWriteRecoveryJournal(context)
        val key = "pending-receipt-" + System.currentTimeMillis()
        val prepared = VaultMutationReceipt(
            key, "content://test.provider/tree/vault", "PENDING",
            "a".repeat(64), "b".repeat(64), "PREPARED"
        )
        journal.writeOperationReceipt(prepared)

        try {
            journal.writeOperationReceipt(prepared.copy(state = "VERIFIED"))
            fail("A create receipt without a provider document ID cannot be verified.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The vault mutation receipt cannot move backwards or change a terminal outcome.",
                expected.message
            )
        }

        val creating = prepared.copy(state = "CREATING")
        journal.writeOperationReceipt(creating)
        try {
            journal.writeOperationReceipt(creating.copy(state = "CONFLICT"))
            fail("An ambiguous create without a provider document ID cannot be terminally classified.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The vault mutation receipt cannot move backwards or change a terminal outcome.",
                expected.message
            )
        }
        assertEquals(creating, journal.readOperationReceipt(key))
    }

    @Test
    fun renameAndDeleteReceiptsPersistDispatchAndAcknowledgementWithoutReplayTransitions() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val journal = AndroidVaultWriteRecoveryJournal(context)
        val tree = "content://test.provider/tree/destructive"
        val baseKey = "destructive-" + System.currentTimeMillis()
        val revision = "a".repeat(64)

        val renamePrepared = VaultMutationReceipt(
            baseKey + "-rename", tree, "source-document",
            revision, VaultContentRevision.from("renamed.md".toByteArray(StandardCharsets.UTF_8)), "PREPARED", "b".repeat(64),
            "RENAME", "parent-document", "renamed.md", sourceName = "source.md"
        )
        journal.writeOperationReceipt(renamePrepared)
        val renameDispatching = renamePrepared.copy(state = "DISPATCHING")
        journal.writeOperationReceipt(renameDispatching)
        try {
            journal.writeOperationReceipt(
                renameDispatching.copy(state = "VERIFIED", resultDocumentId = "unacknowledged-document")
            )
            fail("A rename cannot be verified without a persisted provider acknowledgement.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The vault mutation receipt cannot move backwards or change a terminal outcome.",
                expected.message
            )
        }
        val renameAcknowledged = renameDispatching.copy(
            state = "ACKNOWLEDGED", resultDocumentId = "renamed-document"
        )
        journal.writeOperationReceipt(renameAcknowledged)
        val renameVerified = renameAcknowledged.copy(state = "VERIFIED")
        journal.writeOperationReceipt(renameVerified)
        assertEquals(renameVerified, AndroidVaultWriteRecoveryJournal(context)
            .readOperationReceipt(renamePrepared.idempotencyKey))

        val deletePrepared = VaultMutationReceipt(
            baseKey + "-delete", tree, "delete-document",
            revision, sha256("delete\u0000delete-document"), "PREPARED", "c".repeat(64),
            "DELETE", "parent-document"
        )
        journal.writeOperationReceipt(deletePrepared)
        val deleteDispatching = deletePrepared.copy(state = "DISPATCHING")
        journal.writeOperationReceipt(deleteDispatching)
        val deleteAcknowledged = deleteDispatching.copy(state = "ACKNOWLEDGED")
        journal.writeOperationReceipt(deleteAcknowledged)
        assertEquals(deleteAcknowledged, AndroidVaultWriteRecoveryJournal(context)
            .readOperationReceipt(deletePrepared.idempotencyKey))

        try {
            journal.writeOperationReceipt(deleteAcknowledged.copy(state = "FAILED"))
            fail("An acknowledged delete cannot be rewritten as a pre-dispatch failure.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The vault mutation receipt cannot move backwards or change a terminal outcome.",
                expected.message
            )
        }
        try {
            journal.writeOperationReceipt(renameVerified.copy(targetName = "other.md"))
            fail("A durable rename key cannot be rebound to another target name.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The vault mutation receipt cannot move backwards or change a terminal outcome.",
                expected.message
            )
        }
        try {
            journal.writeOperationReceipt(renameVerified.copy(resultDocumentId = "other-document"))
            fail("A provider result document identity cannot be rebound after acknowledgement.")
        } catch (expected: IllegalStateException) {
            assertEquals(
                "The vault mutation receipt cannot move backwards or change a terminal outcome.",
                expected.message
            )
        }
        assertEquals(renameVerified, journal.readOperationReceipt(renamePrepared.idempotencyKey))
        assertEquals(deleteAcknowledged, journal.readOperationReceipt(deletePrepared.idempotencyKey))
    }

    @Test
    fun renameReceiptRejectsReplacementRevisionThatDoesNotMatchTargetName() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val journal = AndroidVaultWriteRecoveryJournal(context)
        val key = "rename-revision-" + System.currentTimeMillis()
        val receipt = VaultMutationReceipt(
            key,
            "content://test.provider/tree/rename-revision",
            "source-document",
            "a".repeat(64),
            "b".repeat(64),
            "PREPARED",
            "c".repeat(64),
            "RENAME",
            "parent-document",
            "renamed.md",
            sourceName = "source.md"
        )

        try {
            journal.writeOperationReceipt(receipt)
            fail("A rename receipt must bind its replacement revision to the exact target filename.")
        } catch (expected: IllegalArgumentException) {
            assertEquals(
                "A rename receipt replacement revision must match the exact target filename.",
                expected.message
            )
        }
        assertNull(journal.readOperationReceipt(key))
    }

    @Test
    fun operationReceiptRejectsOversizedIdentityMetadataBeforeWriting() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val journal = AndroidVaultWriteRecoveryJournal(context)
        val base = VaultMutationReceipt(
            "bounded-receipt-" + System.currentTimeMillis(),
            "content://test.provider/tree/vault",
            "note.md",
            "a".repeat(64),
            "b".repeat(64),
            "PREPARED"
        )

        try {
            journal.writeOperationReceipt(base.copy(idempotencyKey = "k".repeat(513)))
            fail("Oversized idempotency keys must be rejected.")
        } catch (expected: IllegalArgumentException) {
            // The receipt is rejected before any file is created.
        }

        try {
            journal.writeOperationReceipt(base.copy(treeUri = "c".repeat(8193)))
            fail("Oversized provider identities must be rejected.")
        } catch (expected: IllegalArgumentException) {
            // The receipt is rejected before any file is created.
        }
        assertNull(journal.readOperationReceipt(base.idempotencyKey))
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
