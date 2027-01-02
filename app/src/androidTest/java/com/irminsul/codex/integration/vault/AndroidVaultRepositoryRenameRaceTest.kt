package com.irminsul.codex.integration.vault

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.test.mock.MockContentResolver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidVaultRepositoryRenameRaceTest {
    @Test
    fun renameRaceRollsBackAndVerifiesTheOriginalFilename() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            documentId = TARGET_ID,
            displayName = ORIGINAL_NAME,
            relativePath = ORIGINAL_NAME,
            sizeBytes = ORIGINAL_CONTENT.size.toLong(),
            lastModifiedMillis = 1L,
            isWritable = true
        )

        val error = assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.renameMarkdown(
                    file,
                    VaultContentRevision.from(ORIGINAL_CONTENT),
                    REQUESTED_NAME
                )
            }
        }

        assertTrue(error.message.orEmpty().contains("vault may contain a duplicate"))
        // The provider introduced a competing target name during dispatch. Irminsul
        // restores the original document and verifies its exact bytes before failing.
        assertEquals(2, provider.renameCount)
        assertEquals(ORIGINAL_NAME, provider.children[TARGET_ID])
        assertEquals(REQUESTED_NAME.uppercase(), provider.children[COMPETING_ID])
    }

    @Test
    fun vaultDisconnectWaitsForInFlightRenameBeforeClearingSelection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            createDuplicateOnRename = false
            blockRenameCall = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        val preferences = context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
        preferences.edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)

        val rename = async(Dispatchers.IO) {
            repository.renameMarkdown(file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME)
        }
        assertTrue(withContext(Dispatchers.IO) {
            provider.renameEntered.await(5, TimeUnit.SECONDS)
        })
        val disconnect = async(Dispatchers.IO) { repository.clearVault() }
        try {
            delay(100)
            assertEquals(tree.toString(), preferences.getString("selected_vault_tree_uri", null))
        } finally {
            provider.allowRenameCall.countDown()
        }
        rename.await()
        disconnect.await()
        assertNull(preferences.getString("selected_vault_tree_uri", null))
        assertEquals(1, provider.renameCount)
    }

    @Test
    fun durableRenameReceiptSurvivesRetryWithoutDispatchingRenameTwice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply { createDuplicateOnRename = false }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)
        val key = "rename-receipt-${System.currentTimeMillis()}"
        val resource = resourceIdentity(tree)
        val expected = VaultContentRevision.from(ORIGINAL_CONTENT)
        AndroidVaultWriteRecoveryJournal(context).writeOperationReceipt(
            VaultMutationReceipt(
                key, tree.toString(), TARGET_ID, expected,
                VaultContentRevision.from(REQUESTED_NAME.toByteArray(Charsets.UTF_8)),
                "PREPARED", resource, "RENAME", DocumentsContract.getTreeDocumentId(tree), REQUESTED_NAME,
                sourceName = ORIGINAL_NAME
            )
        )

        val first = repository.renameMarkdownIdempotently(
            file, expected, REQUESTED_NAME, key, resource
        )
        val second = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
            .renameMarkdownIdempotently(
                file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME, key, resource
            )

        assertTrue(first is com.irminsul.codex.domain.vault.VaultMutationResult.Completed)
        assertTrue(second is com.irminsul.codex.domain.vault.VaultMutationResult.Completed)
        assertEquals(1, provider.renameCount)
        assertEquals(REQUESTED_NAME, provider.children[TARGET_ID])
    }

    @Test
    fun durableDeleteReceiptDoesNotDispatchDeleteTwice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)
        val key = "delete-receipt-${System.currentTimeMillis()}"
        val resource = resourceIdentity(tree)
        val expected = VaultContentRevision.from(ORIGINAL_CONTENT)
        val deleteIdentity = VaultContentRevision.from(
            ("delete\u0000" + TARGET_ID).toByteArray(Charsets.UTF_8)
        )
        AndroidVaultWriteRecoveryJournal(context).writeOperationReceipt(
            VaultMutationReceipt(
                key, tree.toString(), TARGET_ID, expected, deleteIdentity,
                "PREPARED", resource, "DELETE", DocumentsContract.getTreeDocumentId(tree)
            )
        )

        val first = repository.deleteMarkdownIdempotently(
            file, expected, key, resource
        )
        val second = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
            .deleteMarkdownIdempotently(
                file, VaultContentRevision.from(ORIGINAL_CONTENT), key, resource
            )

        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.Completed(), first)
        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.Completed(), second)
        assertEquals(1, provider.deleteCount)
        assertFalse(provider.children.containsKey(TARGET_ID))
    }

    @Test
    fun renameDispatchingReceiptSurvivesProcessRecreationWithoutProviderReplay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply { createDuplicateOnRename = false }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)
        val key = "rename-dispatching-${System.currentTimeMillis()}"
        val expected = VaultContentRevision.from(ORIGINAL_CONTENT)
        val receipt = VaultMutationReceipt(
            key, tree.toString(), TARGET_ID, expected,
            VaultContentRevision.from(REQUESTED_NAME.toByteArray(Charsets.UTF_8)),
            "PREPARED", resourceIdentity(tree), "RENAME", DocumentsContract.getTreeDocumentId(tree), REQUESTED_NAME,
            sourceName = ORIGINAL_NAME
        )
        val journal = AndroidVaultWriteRecoveryJournal(context)
        journal.writeOperationReceipt(receipt)
        journal.writeOperationReceipt(receipt.copy(state = "DISPATCHING"))

        val recreated = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val result = recreated.renameMarkdownIdempotently(
            file, expected, REQUESTED_NAME, key, resourceIdentity(tree)
        )
        val reconciliation = recreated.reconcileMutation(key)

        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.OutcomeUnknown, result)
        assertTrue(reconciliation is com.irminsul.codex.domain.vault.VaultMutationReconciliation.StillUnknown)
        assertEquals(0, provider.renameCount)
        assertEquals("DISPATCHING", journal.readOperationReceipt(key)?.state)
    }

    @Test
    fun deleteDispatchingReceiptSurvivesProcessRecreationWithoutProviderReplay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)
        val key = "delete-dispatching-${System.currentTimeMillis()}"
        val expected = VaultContentRevision.from(ORIGINAL_CONTENT)
        val deleteIdentity = VaultContentRevision.from(
            ("delete\u0000" + TARGET_ID).toByteArray(Charsets.UTF_8)
        )
        val receipt = VaultMutationReceipt(
            key, tree.toString(), TARGET_ID, expected, deleteIdentity,
            "PREPARED", resourceIdentity(tree), "DELETE", DocumentsContract.getTreeDocumentId(tree)
        )
        val journal = AndroidVaultWriteRecoveryJournal(context)
        journal.writeOperationReceipt(receipt)
        journal.writeOperationReceipt(receipt.copy(state = "DISPATCHING"))

        val recreated = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val result = recreated.deleteMarkdownIdempotently(
            file, expected, key, resourceIdentity(tree)
        )
        val reconciliation = recreated.reconcileMutation(key)

        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.OutcomeUnknown, result)
        assertTrue(reconciliation is com.irminsul.codex.domain.vault.VaultMutationReconciliation.StillUnknown)
        assertEquals(0, provider.deleteCount)
        assertEquals("DISPATCHING", journal.readOperationReceipt(key)?.state)
    }

    @Test
    fun renameResponseLossAfterProviderMutationRemainsUnknownAndIsNeverReplayed() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            createDuplicateOnRename = false
            failRenameResponseAfterMutation = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)
        val key = "rename-unknown-${System.currentTimeMillis()}"
        val resource = resourceIdentity(tree)

        val first = repository.renameMarkdownIdempotently(
            file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME, key, resource
        )
        val second = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
            .renameMarkdownIdempotently(
                file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME, key, resource
            )

        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.OutcomeUnknown, first)
        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.OutcomeUnknown, second)
        assertEquals(1, provider.renameCount)
        assertEquals(REQUESTED_NAME, provider.children[TARGET_ID])
        assertEquals(
            "OUTCOME_UNKNOWN",
            AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key)?.state
        )
    }

    @Test
    fun deleteResponseLossAfterProviderMutationRemainsUnknownAndIsNeverReplayed() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            failDeleteResponseAfterMutation = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)
        val key = "delete-unknown-${System.currentTimeMillis()}"
        val resource = resourceIdentity(tree)

        val first = repository.deleteMarkdownIdempotently(
            file, VaultContentRevision.from(ORIGINAL_CONTENT), key, resource
        )
        val second = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
            .deleteMarkdownIdempotently(
                file, VaultContentRevision.from(ORIGINAL_CONTENT), key, resource
            )

        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.OutcomeUnknown, first)
        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.OutcomeUnknown, second)
        assertEquals(1, provider.deleteCount)
        assertFalse(provider.children.containsKey(TARGET_ID))
        assertEquals(
            "OUTCOME_UNKNOWN",
            AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key)?.state
        )
    }

    @Test
    fun acknowledgedRenameCanBeVerifiedAfterReadbackFailureWithoutReplay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            createDuplicateOnRename = false
            failNextDocumentQueryAfterRename = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)
        val key = "rename-ack-${System.currentTimeMillis()}"

        val first = repository.renameMarkdownIdempotently(
            file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME, key, resourceIdentity(tree)
        )
        val recreated = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val reconciliation = recreated.reconcileMutation(key)

        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.OutcomeUnknown, first)
        assertTrue(reconciliation is com.irminsul.codex.domain.vault.VaultMutationReconciliation.ConfirmedSuccess)
        val confirmed = reconciliation as com.irminsul.codex.domain.vault.VaultMutationReconciliation.ConfirmedSuccess
        assertTrue(confirmed.receiptPayloadJson.contains("\"operationType\":\"RENAME\""))
        assertTrue(confirmed.receiptPayloadJson.contains("\"targetName\":\"$REQUESTED_NAME\""))
        assertEquals(1, provider.renameCount)
        assertEquals("VERIFIED", AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key)?.state)
    }

    @Test
    fun acknowledgedDeleteCanBeVerifiedAfterReadbackFailureWithoutReplay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            failNextChildrenQueryAfterDelete = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)
        val key = "delete-ack-${System.currentTimeMillis()}"

        val first = repository.deleteMarkdownIdempotently(
            file, VaultContentRevision.from(ORIGINAL_CONTENT), key, resourceIdentity(tree)
        )
        val recreated = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val reconciliation = recreated.reconcileMutation(key)

        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.OutcomeUnknown, first)
        assertTrue(reconciliation is com.irminsul.codex.domain.vault.VaultMutationReconciliation.ConfirmedSuccess)
        val confirmed = reconciliation as com.irminsul.codex.domain.vault.VaultMutationReconciliation.ConfirmedSuccess
        assertTrue(confirmed.receiptPayloadJson.contains("\"operationType\":\"DELETE\""))
        assertTrue(confirmed.receiptPayloadJson.contains("\"parentDocumentId\":\"${DocumentsContract.getTreeDocumentId(tree)}\""))
        assertEquals(1, provider.deleteCount)
        assertEquals("VERIFIED", AndroidVaultWriteRecoveryJournal(context).readOperationReceipt(key)?.state)
    }

    @Test
    fun durableDeleteRejectsFalsePositiveProviderAcknowledgement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            acknowledgeDeleteWithoutRemoving = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(context, resolver, permissionChecker = { _, _ -> true })
        val file = VaultFile(TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true)

        val result = repository.deleteMarkdownIdempotently(
            file,
            VaultContentRevision.from(ORIGINAL_CONTENT),
            "delete-false-ack-${System.currentTimeMillis()}",
            resourceIdentity(tree)
        )

        assertEquals(com.irminsul.codex.domain.vault.VaultMutationResult.ProviderConflict, result)
        assertEquals(1, provider.deleteCount)
        assertTrue(provider.children.containsKey(TARGET_ID))
    }

    @Test
    fun revokedWritePermissionImmediatelyBeforeRenamePreventsProviderMutation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        var writeChecks = 0
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, write -> !write || ++writeChecks < 2 }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.renameMarkdown(
                    file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME
                )
            }
        }
        assertEquals(0, provider.renameCount)
        assertEquals(ORIGINAL_NAME, provider.children[TARGET_ID])
        assertEquals(2, writeChecks)
    }

    @Test
    fun externalEditAfterRenamePreflightButBeforeDispatchBlocksRename() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val external = "# External edit after rename preflight.\n".toByteArray(Charsets.UTF_8)
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            externalBytesOnSecondRead = external
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        assertThrows(com.irminsul.codex.domain.vault.VaultConflictException::class.java) {
            runBlocking {
                repository.renameMarkdown(
                    file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME
                )
            }
        }
        assertEquals(0, provider.renameCount)
        assertEquals(2, provider.readCount)
        assertTrue(provider.contentBytes.contentEquals(external))
        assertEquals(ORIGINAL_NAME, provider.children[TARGET_ID])
    }

    @Test
    fun providerContentChangeDuringRenameIsNotReportedAsSuccess() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val external = "# Provider changed content during rename.\\n".toByteArray(Charsets.UTF_8)
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            createDuplicateOnRename = false
            contentBytesOnThirdRead = external
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        val error = assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.renameMarkdown(
                    file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME
                )
            }
        }

        assertTrue(error.message.orEmpty().contains("content changed during the provider operation"))
        assertEquals(1, provider.renameCount)
        assertEquals(3, provider.readCount)
        assertEquals(REQUESTED_NAME, provider.children[TARGET_ID])
        assertTrue(provider.contentBytes.contentEquals(external))
    }

    @Test
    fun revokedWritePermissionAfterMovePreflightPreventsProviderMutation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            directories["destination-id"] = "destination"
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        var writeChecks = 0
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, write -> !write || ++writeChecks < 2 }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.moveMarkdown(
                    file, VaultContentRevision.from(ORIGINAL_CONTENT), "destination"
                )
            }
        }
        assertEquals(0, provider.moveCount)
        assertEquals(ORIGINAL_NAME, provider.children[TARGET_ID])
        assertEquals(2, writeChecks)
    }

    @Test
    fun externalEditAfterMovePreflightButBeforeDispatchBlocksMove() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val original = ORIGINAL_CONTENT
        val external = "# External edit after move preflight.\n".toByteArray(Charsets.UTF_8)
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            directories["destination-id"] = "destination"
            externalBytesOnSecondRead = external
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            original.size.toLong(), 1L, true
        )

        assertThrows(com.irminsul.codex.domain.vault.VaultConflictException::class.java) {
            runBlocking {
                repository.moveMarkdown(
                    file, VaultContentRevision.from(original), "destination"
                )
            }
        }
        assertEquals(0, provider.moveCount)
        assertEquals(2, provider.readCount)
        assertTrue(provider.contentBytes.contentEquals(external))
    }

    @Test
    fun renameRollbackDoesNotClaimRestorationWhenProviderChangesContent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val external = "# Provider changed content during rollback.\n".toByteArray(Charsets.UTF_8)
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            contentBytesOnFourthRead = external
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        val error = assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.renameMarkdown(
                    file, VaultContentRevision.from(ORIGINAL_CONTENT), REQUESTED_NAME
                )
            }
        }

        assertTrue(error.message.orEmpty().contains("vault may contain a duplicate"))
        assertEquals(2, provider.renameCount)
        assertEquals(4, provider.readCount)
        assertEquals(ORIGINAL_NAME, provider.children[TARGET_ID])
        assertTrue(provider.contentBytes.contentEquals(external))
    }

    @Test
    fun providerMoveIsAcceptedWhenBothFolderPostconditionsAreVerified() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            directories["destination-id"] = "destination"
            completeMoveOnCall = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        val moved = repository.moveMarkdown(
            file, VaultContentRevision.from(ORIGINAL_CONTENT), "destination"
        )

        assertEquals("destination/$ORIGINAL_NAME", moved.relativePath)
        assertEquals(TARGET_ID, moved.documentId)
        assertEquals(1, provider.moveCount)
        assertTrue(provider.movedToDestination)
    }

    @Test
    fun providerMoveAcknowledgementWithoutDestinationPlacementIsNotReportedAsSuccess() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            directories["destination-id"] = "destination"
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        val error = assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.moveMarkdown(
                    file, VaultContentRevision.from(ORIGINAL_CONTENT), "destination"
                )
            }
        }

        assertTrue(error.message.orEmpty().contains("destination folder does not contain the returned document"))
        assertEquals(1, provider.moveCount)
        assertEquals(ORIGINAL_NAME, provider.children[TARGET_ID])
    }

    @Test
    fun providerDeleteIsAcceptedWhenDocumentIsAbsentAfterAcknowledgement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree)
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        val revision = VaultContentRevision.from(ORIGINAL_CONTENT)
        repository.cacheOfflineMarkdown(
            tree.toString(), VaultNote(file, ORIGINAL_CONTENT.toString(Charsets.UTF_8), revision)
        )
        assertTrue(repository.hasOfflineMarkdown(tree.toString(), file))

        repository.deleteMarkdown(file, revision)

        assertEquals(1, provider.deleteCount)
        assertFalse(provider.children.containsKey(TARGET_ID))
        assertFalse(repository.hasOfflineMarkdown(tree.toString(), file))
    }

    @Test
    fun deleteDoesNotTrustMissingDocumentUriWhenParentStillListsTheNote() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            acknowledgeDeleteWithoutRemoving = true
            hideDocumentMetadataAfterDeleteAcknowledgement = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        val revision = VaultContentRevision.from(ORIGINAL_CONTENT)
        repository.cacheOfflineMarkdown(
            tree.toString(), VaultNote(file, ORIGINAL_CONTENT.toString(Charsets.UTF_8), revision)
        )
        assertTrue(repository.hasOfflineMarkdown(tree.toString(), file))

        val error = assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.deleteMarkdown(file, revision)
            }
        }

        assertTrue(error.message.orEmpty().contains("parent folder"))
        assertEquals(1, provider.deleteCount)
        assertEquals(ORIGINAL_NAME, provider.children[TARGET_ID])
        assertTrue(repository.hasOfflineMarkdown(tree.toString(), file))
    }

    @Test
    fun providerDeleteAcknowledgementWithoutRemovalIsNotReportedAsSuccess() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tree = Uri.parse("content://$AUTHORITY/tree/root-${UUID.randomUUID()}")
        val provider = RenameDuplicateAppearingProvider(tree).apply {
            acknowledgeDeleteWithoutRemoving = true
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = AUTHORITY })
        val resolver = MockContentResolver(context).apply { addProvider(AUTHORITY, provider) }
        context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)
            .edit().putString("selected_vault_tree_uri", tree.toString()).commit()
        val repository = AndroidVaultRepository(
            context = context,
            resolver = resolver,
            permissionChecker = { _, _ -> true }
        )
        val file = VaultFile(
            TARGET_ID, ORIGINAL_NAME, ORIGINAL_NAME,
            ORIGINAL_CONTENT.size.toLong(), 1L, true
        )

        val error = assertThrows(VaultStorageException::class.java) {
            runBlocking {
                repository.deleteMarkdown(file, VaultContentRevision.from(ORIGINAL_CONTENT))
            }
        }

        assertTrue(error.message.orEmpty().contains("acknowledged deletion, but the note is still present"))
        assertEquals(1, provider.deleteCount)
        assertEquals(ORIGINAL_NAME, provider.children[TARGET_ID])
    }

    private fun resourceIdentity(tree: Uri): String =
        VaultContentRevision.from(
            ("vault-resource-v1\u0000" + tree.toString() + "\u0000" + TARGET_ID)
                .toByteArray(Charsets.UTF_8)
        )

    private class RenameDuplicateAppearingProvider(
        private val treeUri: Uri
    ) : ContentProvider() {
        val children = linkedMapOf(TARGET_ID to ORIGINAL_NAME)
        private val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val directories = linkedMapOf<String, String>()
        var renameCount = 0
            private set
        var moveCount = 0
            private set
        var completeMoveOnCall: Boolean = false
        var movedToDestination: Boolean = false
        var deleteCount = 0
            private set
        var acknowledgeDeleteWithoutRemoving: Boolean = false
        var hideDocumentMetadataAfterDeleteAcknowledgement: Boolean = false
        var failRenameResponseAfterMutation: Boolean = false
        var failDeleteResponseAfterMutation: Boolean = false
        var failNextDocumentQueryAfterRename: Boolean = false
        var failNextChildrenQueryAfterDelete: Boolean = false
        private var failNextDocumentQuery = false
        private var failNextChildrenQuery = false
        private var deleteAcknowledged = false
        var readCount = 0
            private set
        var contentBytes: ByteArray = ORIGINAL_CONTENT
        var externalBytesOnSecondRead: ByteArray? = null
        var contentBytesOnThirdRead: ByteArray? = null
        var contentBytesOnFourthRead: ByteArray? = null
        var createDuplicateOnRename: Boolean = true
        var blockRenameCall: Boolean = false
        val renameEntered = CountDownLatch(1)
        val allowRenameCall = CountDownLatch(1)

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cursor = MatrixCursor(DOCUMENT_COLUMNS)
            if (uri.pathSegments.lastOrNull() == "children") {
                if (failNextChildrenQuery) {
                    failNextChildrenQuery = false
                    throw IllegalStateException("Simulated parent readback failure.")
                }
                val parentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                if (parentId == rootId) {
                    children.forEach { (id, name) ->
                        if (!movedToDestination || id != TARGET_ID) cursor.addRow(row(id, name))
                    }
                    directories.forEach { (id, name) ->
                        cursor.addRow(row(id, name, DocumentsContract.Document.MIME_TYPE_DIR,
                            DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE))
                    }
                } else if (parentId == "destination-id" && movedToDestination) {
                    children[TARGET_ID]?.let { cursor.addRow(row(TARGET_ID, it)) }
                }
                return cursor
            }
            val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            if (failNextDocumentQuery && id == TARGET_ID) {
                failNextDocumentQuery = false
                throw IllegalStateException("Simulated document readback failure.")
            }
            when (id) {
                rootId -> cursor.addRow(row(rootId, "Vault", DocumentsContract.Document.MIME_TYPE_DIR,
                    DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE))
                else -> {
                    if (hideDocumentMetadataAfterDeleteAcknowledgement && deleteAcknowledged && id == TARGET_ID) {
                        return cursor
                    }
                    id?.let(children::get)?.let { cursor.addRow(row(id, it)) }
                    id?.let(directories::get)?.let {
                        cursor.addRow(row(id, it, DocumentsContract.Document.MIME_TYPE_DIR,
                            DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE))
                    }
                }
            }
            return cursor
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            if (method == METHOD_DELETE_DOCUMENT) {
                deleteCount++
                val source = extras?.getParcelable<Uri>(EXTRA_URI)
                    ?: throw IllegalArgumentException("Missing source document URI.")
                if (!acknowledgeDeleteWithoutRemoving) {
                    val id = DocumentsContract.getDocumentId(source)
                    children.remove(id)
                } else if (hideDocumentMetadataAfterDeleteAcknowledgement) {
                    deleteAcknowledged = true
                }
                if (failNextChildrenQueryAfterDelete) failNextChildrenQuery = true
                if (failDeleteResponseAfterMutation) {
                    throw IllegalStateException("Simulated lost delete response after provider mutation.")
                }
                return Bundle().apply { putBoolean(EXTRA_RESULT, true) }
            }
            if (method == METHOD_MOVE_DOCUMENT) {
                moveCount++
                val source = extras?.getParcelable<Uri>(EXTRA_URI)
                    ?: throw IllegalArgumentException("Missing source document URI.")
                if (completeMoveOnCall) movedToDestination = true
                return Bundle().apply { putParcelable(EXTRA_URI, source) }
            }
            if (method != METHOD_RENAME_DOCUMENT) return super.call(method, arg, extras)
            val source = extras?.getParcelable<Uri>(EXTRA_URI)
                ?: throw IllegalArgumentException("Missing source document URI.")
            val id = DocumentsContract.getDocumentId(source)
            val requested = extras.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                ?: throw IllegalArgumentException("Missing requested display name.")
            if (blockRenameCall) {
                renameEntered.countDown()
                if (!allowRenameCall.await(5, TimeUnit.SECONDS)) {
                    throw IllegalStateException("Timed out waiting for the mutation race test.")
                }
            }
            renameCount++
            children[id] = requested
            if (renameCount == 1 && createDuplicateOnRename) {
                // Simulate a competing provider client creating a duplicate after
                // the repository's preflight query but before post-rename verification.
                children[COMPETING_ID] = requested.uppercase()
            }
            if (failNextDocumentQueryAfterRename) failNextDocumentQuery = true
            if (failRenameResponseAfterMutation) {
                throw IllegalStateException("Simulated lost rename response after provider mutation.")
            }
            return Bundle().apply {
                putParcelable(
                    EXTRA_URI,
                    DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                )
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (mode != "r") throw FileNotFoundException("The rename race test is read-only.")
            readCount++
            if (readCount == 2) externalBytesOnSecondRead?.let { contentBytes = it }
            if (readCount == 3) contentBytesOnThirdRead?.let { contentBytes = it }
            if (readCount == 4) contentBytesOnFourthRead?.let { contentBytes = it }
            val bytes = contentBytes.copyOf()
            val pipe = ParcelFileDescriptor.createReliablePipe()
            Thread {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { it.write(bytes) }
            }.start()
            return pipe[0]
        }

        private fun row(
            id: String,
            name: String,
            mimeType: String = "text/markdown",
            flags: Int = DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                DocumentsContract.Document.FLAG_SUPPORTS_MOVE
        ) = arrayOf<Any?>(
            id,
            name,
            mimeType,
            ORIGINAL_CONTENT.size.toLong(),
            1L,
            flags
        )

        override fun getType(uri: Uri) = "text/markdown"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleteCount++
            if (!acknowledgeDeleteWithoutRemoving) {
                val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                if (id != null) children.remove(id)
            }
            return 1
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String?>?): Int = 0
    }

    private companion object {
        const val METHOD_RENAME_DOCUMENT = "android:renameDocument"
        const val METHOD_MOVE_DOCUMENT = "android:moveDocument"
        const val METHOD_DELETE_DOCUMENT = "android:deleteDocument"
        const val EXTRA_URI = "uri"
        const val EXTRA_RESULT = "result"
        const val AUTHORITY = "com.irminsul.test.vault-rename-race"
        const val TARGET_ID = "rename-target"
        const val COMPETING_ID = "race-existing"
        const val ORIGINAL_NAME = "original.md"
        const val REQUESTED_NAME = "renamed.md"
        val ORIGINAL_CONTENT = "# Preserve original bytes\n".toByteArray(Charsets.UTF_8)
        val DOCUMENT_COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )
    }
}
