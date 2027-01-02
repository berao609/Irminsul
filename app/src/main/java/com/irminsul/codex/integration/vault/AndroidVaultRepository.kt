package com.irminsul.codex.integration.vault

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.irminsul.codex.domain.vault.VaultCachedIndex
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultFolder
import com.irminsul.codex.domain.vault.VaultFolderTree
import com.irminsul.codex.domain.vault.VaultFileName
import com.irminsul.codex.domain.vault.VaultFolderName
import com.irminsul.codex.domain.vault.VaultNameCollisionPolicy
import com.irminsul.codex.domain.vault.VaultNameCollisionException
import com.irminsul.codex.domain.vault.VaultSiblingName
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultAttachmentPolicy
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultWriteRecoveryPolicy
import com.irminsul.codex.domain.vault.VaultConflictException
import com.irminsul.codex.domain.vault.VaultCreateResult
import com.irminsul.codex.domain.vault.VaultMutationResult
import com.irminsul.codex.domain.vault.VaultLocation
import com.irminsul.codex.domain.vault.VaultListing
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultRepository
import com.irminsul.codex.domain.vault.VaultMutationReconciliation
import com.irminsul.codex.domain.vault.VaultReadLimitException
import com.irminsul.codex.domain.vault.VaultStreamReadResult
import com.irminsul.codex.domain.vault.VaultCacheUsage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.json.JSONObject

/** SAF-backed folder vault. No filesystem path or POSIX atomic-rename behavior is assumed. */
class AndroidVaultRepository(
    context: Context,
    private val resolver: ContentResolver = context.contentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val permissionChecker: (Uri, Boolean) -> Boolean = { uri, write ->
        resolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && (!write || it.isWritePermission)
        }
    },
    private val preferences: SharedPreferences =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
) : VaultRepository {
    private val indexCache = AndroidVaultIndexCache(context)
    private val offlineContentCache = AndroidVaultOfflineContentCache(context)
    private val writeRecoveryJournal = AndroidVaultWriteRecoveryJournal(context)

    override suspend fun currentVault(): VaultLocation? = withContext(ioDispatcher) {
        val raw = preferences.getString(KEY_TREE_URI, null) ?: return@withContext null
        val uri = Uri.parse(raw)
        val read = hasPersistedPermission(uri, write = false)
        if (!read) return@withContext VaultLocation(
            raw,
            preferences.getString(KEY_TREE_DISPLAY_NAME, null) ?: "Selected vault",
            false,
            false
        )
        val write = hasPersistedPermission(uri, write = true)
        // New installs use the saved label/capability. Existing installs perform
        // this provider metadata lookup once, then retain it for later launches.
        val needsMetadataMigration = !preferences.contains(KEY_TREE_DISPLAY_NAME) ||
            !preferences.contains(KEY_TREE_CAN_CREATE)
        val rootMetadata = if (needsMetadataMigration) {
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(
                uri, DocumentsContract.getTreeDocumentId(uri)
            )
            bestEffortProviderCall { queryMetadata(rootUri) }
        } else null
        val name = preferences.getString(KEY_TREE_DISPLAY_NAME, null)
            ?: rootMetadata?.name
            ?: "Selected vault"
        val canCreate = if (preferences.contains(KEY_TREE_CAN_CREATE)) {
            preferences.getBoolean(KEY_TREE_CAN_CREATE, false)
        } else {
            rootMetadata?.canCreate == true
        }
        if (needsMetadataMigration && rootMetadata != null) {
            preferences.edit()
                .putString(KEY_TREE_DISPLAY_NAME, name)
                .putBoolean(KEY_TREE_CAN_CREATE, canCreate)
                .apply()
        }
        VaultLocation(raw, name, true, write && canCreate)
    }

    override suspend fun readCachedIndex(treeUri: String): VaultCachedIndex? =
        indexCache.read(treeUri)

    override suspend fun writeCachedIndex(index: VaultCachedIndex) =
        indexCache.write(index)

    override suspend fun clearCachedIndex(treeUri: String) =
        indexCache.clear(treeUri)

    override suspend fun cacheUsage(treeUri: String): VaultCacheUsage {
        val cachedAt = indexCache.cachedAt(treeUri)
        val metadataBytes = indexCache.usage(treeUri)
        val (offlineBytes, offlineItems) = offlineContentCache.usage(treeUri)
        return VaultCacheUsage(
            metadataBytes, offlineBytes, offlineItems,
            offlineContentCache.budgetBytes(treeUri), indexCache.budgetBytes(treeUri), cachedAt
        )
    }

    override suspend fun clearDerivedCaches(treeUri: String) = indexCache.clear(treeUri)

    override suspend fun derivedCacheBudgetBytes(treeUri: String): Long = indexCache.budgetBytes(treeUri)

    override suspend fun setDerivedCacheBudgetBytes(treeUri: String, value: Long) =
        indexCache.setBudgetBytes(treeUri, value)

    override suspend fun clearOfflineCopies(treeUri: String) {
        offlineContentCache.clearTree(treeUri)
    }

    override suspend fun offlineCacheBudgetBytes(treeUri: String): Long = offlineContentCache.budgetBytes(treeUri)

    override suspend fun setOfflineCacheBudgetBytes(treeUri: String, value: Long) = offlineContentCache.setBudgetBytes(treeUri, value)

    override suspend fun cacheOfflineMarkdown(treeUri: String, note: VaultNote) =
        offlineContentCache.write(treeUri, note)

    override suspend fun readOfflineMarkdown(treeUri: String, file: VaultFile): VaultNote? =
        offlineContentCache.read(treeUri, file)

    override suspend fun streamOfflineMarkdown(
        treeUri: String,
        file: VaultFile,
        maxBytes: Long,
        onChunk: (ByteArray) -> Unit
    ): VaultStreamReadResult? = offlineContentCache.stream(treeUri, file, maxBytes, onChunk)

    override suspend fun hasOfflineMarkdown(treeUri: String, file: VaultFile): Boolean =
        offlineContentCache.has(treeUri, file)

    override suspend fun removeOfflineMarkdown(treeUri: String, file: VaultFile) =
        offlineContentCache.remove(treeUri, file)

    override suspend fun selectVault(treeUri: String) = withContext(ioDispatcher) {
        MUTATION_MUTEX.lock()
        try {
            val uri = requireTreeUri(treeUri)
            if (!hasPersistedPermission(uri, write = false)) {
                throw VaultStorageException("Folder access is not available. Select the vault folder again.")
            }
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            val name = queryDisplayName(rootUri)
                ?: throw VaultStorageException("The selected folder is unavailable.")
            val canCreate = bestEffortProviderCall { queryMetadata(rootUri)?.canCreate == true } == true
            if (!preferences.edit()
                    .putString(KEY_TREE_URI, uri.toString())
                    .putString(KEY_TREE_DISPLAY_NAME, name)
                    .putBoolean(KEY_TREE_CAN_CREATE, canCreate)
                    .commit()) {
                throw VaultStorageException("The selected vault could not be saved.")
            }
            Unit
        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    override suspend fun clearVault() = withContext(ioDispatcher) {
        MUTATION_MUTEX.lock()
        try {
            val oldTree = preferences.getString(KEY_TREE_URI, null)
            val committed = preferences.edit()
                .remove(KEY_TREE_URI)
                .remove(KEY_TREE_DISPLAY_NAME)
                .remove(KEY_TREE_CAN_CREATE)
                .commit()
            if (!committed) {
                throw VaultStorageException("Vault disconnection could not be persisted. Cache cleanup was skipped.")
            }
            if (oldTree != null) {
                indexCache.clear(oldTree)
                offlineContentCache.clearTree(oldTree)
                // Keep unresolved write-ahead records. Disconnecting a vault does not resolve
                // a partial provider write; the journal is needed if the same vault is reselected.
            }
            Unit
        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    override suspend fun listMarkdownFiles(): List<VaultFile> = listSnapshot().files

    override suspend fun listFolders(): List<VaultFolder> = listSnapshot().folders

    override suspend fun listAttachments(): List<VaultAttachment> = listSnapshot().attachments

    override suspend fun listSnapshot(): VaultListing = withContext(ioDispatcher) {
        val tree = selectedTree(write = false)
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val files = mutableListOf<VaultFile>()
        val folders = mutableListOf<VaultFolder>()
        val attachments = mutableListOf<VaultAttachment>()
        val visitedDocuments = intArrayOf(0)
        walkSnapshot(tree, rootId, "", 0, files, folders, attachments, visitedDocuments)
        VaultListing(
            files = files.sortedWith(compareBy<VaultFile> { it.relativePath.lowercase() }.thenBy { it.displayName }),
            folders = folders.sortedBy { it.relativePath.lowercase() },
            attachments = attachments.sortedBy { it.relativePath.lowercase() }
        )
    }

    override suspend fun streamMarkdown(
        file: VaultFile,
        maxBytes: Long,
        chunkSizeBytes: Int,
        onChunk: suspend (ByteArray) -> Unit
    ): VaultStreamReadResult = withContext(ioDispatcher) {
        require(maxBytes > 0) { "The stream byte budget must be positive." }
        require(chunkSizeBytes in 1..(1024 * 1024)) { "The stream chunk size is invalid." }
        val tree = selectedTree(write = false)
        requireSafeDocumentId(file.documentId)
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(tree, file.documentId)
        recoverInterruptedWrite(tree.toString(), file.documentId, documentUri)
        val metadata = queryMetadata(documentUri)
            ?: throw VaultStorageException("This note is no longer available in the selected vault.")
        if (!isMarkdown(metadata.name)) throw VaultStorageException("Only Markdown notes can be streamed.")
        if (metadata.size != null && metadata.size > maxBytes) throw VaultReadLimitException()
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        val input = resolver.openInputStream(documentUri)
            ?: throw VaultStorageException("The selected note cannot be opened.")
        input.use { stream ->
            val buffer = ByteArray(chunkSizeBytes)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                if (count.toLong() > maxBytes - total) throw VaultReadLimitException()
                digest.update(buffer, 0, count)
                total += count
                onChunk(buffer.copyOf(count))
            }
        }
        VaultStreamReadResult(total, digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) })
    }

    override suspend fun readMarkdown(file: VaultFile): VaultNote =
        readMarkdown(file, MAX_IN_MEMORY_NOTE_BYTES.toLong())

    override suspend fun readMarkdown(file: VaultFile, maxBytes: Long): VaultNote = withContext(ioDispatcher) {
        require(maxBytes in 1..MAX_IN_MEMORY_NOTE_BYTES.toLong()) { "The in-memory note read budget is invalid." }
        val tree = selectedTree(write = false)
        requireSafeDocumentId(file.documentId)
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(tree, file.documentId)
        recoverInterruptedWrite(tree.toString(), file.documentId, documentUri)
        val metadata = queryMetadata(documentUri)
            ?: throw VaultStorageException("This note is no longer available in the selected vault.")
        if (!isMarkdown(metadata.name)) throw VaultStorageException("Only Markdown notes can be opened.")
        if (metadata.size != null && metadata.size > maxBytes) {
            throw VaultReadLimitException()
        }
        val bytes = readDocumentBytes(documentUri, maxBytes.toInt())
        val text = decodeUtf8(bytes)
        VaultNote(
            file = VaultFile(
                file.documentId, metadata.name, file.relativePath,
                metadata.size, metadata.modified, metadata.writable
            ),
            content = text,
            revision = VaultContentRevision.from(bytes)
        )
    }

    /** Replaces an existing note only when its exact source bytes still match the revision read by the editor. */
    override suspend fun updateMarkdown(
        file: VaultFile,
        expectedRevision: String,
        content: String
    ): VaultNote = updateMarkdownInternal(file, expectedRevision, content, null)

    override suspend fun reconcileMutation(
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultMutationReconciliation {
        require(resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        val updateReceipt = writeRecoveryJournal.readOperationReceipt(idempotencyKey)
        val createReceipt = writeRecoveryJournal.readOperationReceipt("vault-create:$idempotencyKey")
        val original = updateReceipt ?: createReceipt
            ?: return VaultMutationReconciliation.Unsupported("No durable provider operation receipt exists for this call.")
        if (original.resourceIdentitySha256 != resourceIdentitySha256) {
            return VaultMutationReconciliation.StillUnknown(
                System.currentTimeMillis().coerceAtLeast(0),
                "The provider receipt does not match the original resource identity; no outcome was inferred."
            )
        }
        return reconcileMutation(idempotencyKey)
    }

    override suspend fun reconcileMutation(idempotencyKey: String): VaultMutationReconciliation =
        withContext(ioDispatcher) {
            require(idempotencyKey.isNotBlank() && idempotencyKey.length <= 512)
            val updateReceipt = writeRecoveryJournal.readOperationReceipt(idempotencyKey)
            val createReceiptKey = "vault-create:$idempotencyKey"
            val receipt = updateReceipt ?: writeRecoveryJournal.readOperationReceipt(createReceiptKey)
                ?: return@withContext VaultMutationReconciliation.Unsupported(
                    "No durable provider operation receipt exists for this call."
                )
            val isCreate = updateReceipt == null
            val tree = Uri.parse(receipt.treeUri)
            val observedAt = System.currentTimeMillis()
            fun evidence(currentRevision: String? = null) = JSONObject().apply {
                put("receiptKey", if (isCreate) createReceiptKey else idempotencyKey)
                put("treeUri", receipt.treeUri)
                put("documentId", receipt.documentId)
                put("expectedRevision", receipt.expectedRevision)
                put("replacementRevision", receipt.replacementRevision)
                put("receiptState", receipt.state)
                put("operationType", receipt.operationType)
                put("parentDocumentId", receipt.parentDocumentId ?: JSONObject.NULL)
                put("sourceName", receipt.sourceName ?: JSONObject.NULL)
                put("targetName", receipt.targetName ?: JSONObject.NULL)
                put("resultDocumentId", receipt.resultDocumentId ?: JSONObject.NULL)
                put("resourceIdentitySha256", receipt.resourceIdentitySha256 ?: JSONObject.NULL)
                put("currentRevision", currentRevision ?: JSONObject.NULL)
            }.toString()

            if (receipt.operationType == "RENAME") {
                if (receipt.state == "VERIFIED") {
                    return@withContext VaultMutationReconciliation.ConfirmedSuccess(
                        evidence(receipt.expectedRevision), observedAt, receipt.expectedRevision
                    )
                }
                if (receipt.state == "FAILED") {
                    val failure = if (receipt.resultDocumentId == null) {
                        "The rename was rejected before provider dispatch."
                    } else {
                        "The provider rename was rolled back and the original filename and content revision were verified."
                    }
                    return@withContext VaultMutationReconciliation.ConfirmedFailure(
                        evidence(), observedAt, failure
                    )
                }
                if (receipt.state == "DISPATCHING" || receipt.state == "OUTCOME_UNKNOWN") {
                    return@withContext VaultMutationReconciliation.StillUnknown(
                        observedAt, "The rename may have reached the provider, but no durable provider acknowledgement was recorded."
                    )
                }
                if (receipt.state == "CONFLICT") {
                    return@withContext VaultMutationReconciliation.StillUnknown(
                        observedAt, "The provider state conflicts with the requested rename; no further mutation was attempted."
                    )
                }
                if (receipt.state == "ACKNOWLEDGED") {
                    val result = reconcileRenameReceipt(tree, receipt, "")
                    if (result is VaultMutationResult.Completed) {
                        writeRecoveryJournal.writeOperationReceipt(receipt.copy(state = "VERIFIED"))
                        return@withContext VaultMutationReconciliation.ConfirmedSuccess(
                            evidence(receipt.expectedRevision), observedAt, receipt.expectedRevision
                        )
                    }
                    return@withContext VaultMutationReconciliation.StillUnknown(
                        observedAt, "The acknowledged rename could not be independently verified."
                    )
                }
                return@withContext VaultMutationReconciliation.ConfirmedFailure(
                    evidence(), observedAt, "The durable rename receipt proves dispatch had not started."
                )
            }
            if (receipt.operationType == "DELETE") {
                if (receipt.state == "VERIFIED") {
                    return@withContext VaultMutationReconciliation.ConfirmedSuccess(
                        evidence(), observedAt, receipt.expectedRevision
                    )
                }
                if (receipt.state == "FAILED" || receipt.state == "PREPARED") {
                    return@withContext VaultMutationReconciliation.ConfirmedFailure(
                        evidence(), observedAt, "The delete receipt proves provider dispatch had not started."
                    )
                }
                if (receipt.state != "ACKNOWLEDGED") {
                    return@withContext VaultMutationReconciliation.StillUnknown(
                        observedAt, "The delete outcome is not backed by a persisted positive provider acknowledgement."
                    )
                }
                if (!hasPersistedPermission(tree, write = false)) {
                    return@withContext VaultMutationReconciliation.StillUnknown(
                        observedAt, "Read permission is unavailable; deletion was not inferred from missing access."
                    )
                }
                val sourceUri = DocumentsContract.buildDocumentUriUsingTree(tree, receipt.documentId)
                val absent = try {
                    queryMetadata(sourceUri) == null &&
                        queryChildren(tree, requireNotNull(receipt.parentDocumentId))
                            .none { it.id == receipt.documentId }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (!absent) {
                    return@withContext VaultMutationReconciliation.StillUnknown(
                        observedAt, "The provider acknowledgement exists, but independent document and parent-folder readback does not prove removal."
                    )
                }
                writeRecoveryJournal.writeOperationReceipt(receipt.copy(state = "VERIFIED"))
                return@withContext VaultMutationReconciliation.ConfirmedSuccess(
                    evidence(), observedAt, receipt.expectedRevision
                )
            }

            if (isCreate && receipt.state == "PREPARED") {
                return@withContext VaultMutationReconciliation.ConfirmedFailure(
                    evidence(),
                    observedAt,
                    "The durable create receipt proves the provider create call had not started."
                )
            }
            if (receipt.state == "VERIFIED") {
                return@withContext VaultMutationReconciliation.ConfirmedSuccess(
                    evidence(receipt.replacementRevision),
                    observedAt,
                    receipt.replacementRevision
                )
            }
            if (receipt.state == "CREATING" || receipt.state == "CONFLICT" ||
                receipt.documentId == "PENDING"
            ) {
                return@withContext VaultMutationReconciliation.StillUnknown(
                    observedAt,
                    "The provider receipt records an ambiguous or conflicting create operation."
                )
            }
            if (!hasPersistedPermission(tree, write = false)) {
                return@withContext VaultMutationReconciliation.StillUnknown(
                    observedAt,
                    "Read permission for the original vault is unavailable; the external outcome was not inferred."
                )
            }
            val documentUri = try {
                requireSafeDocumentId(receipt.documentId)
                DocumentsContract.buildDocumentUriUsingTree(tree, receipt.documentId)
            } catch (_: Exception) {
                return@withContext VaultMutationReconciliation.StillUnknown(
                    observedAt,
                    "The original provider document identity cannot be inspected."
                )
            }
            val currentBytes = try {
                queryMetadata(documentUri) ?: return@withContext VaultMutationReconciliation.StillUnknown(
                    observedAt, "The provider document is not currently readable."
                )
                readDocumentBytes(documentUri)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withContext VaultMutationReconciliation.StillUnknown(
                    observedAt, "The provider document could not be read for reconciliation."
                )
            }
            val currentRevision = VaultContentRevision.from(currentBytes)
            val payload = evidence(currentRevision)
            when {
                currentRevision == receipt.replacementRevision ->
                    VaultMutationReconciliation.ConfirmedSuccess(
                        payload, observedAt, currentRevision
                    )
                !isCreate && receipt.state == "PREPARED" &&
                    currentRevision == receipt.expectedRevision ->
                    VaultMutationReconciliation.ConfirmedFailure(
                        payload, observedAt,
                        "The provider content still matches the exact pre-mutation revision; no overwrite was observed.",
                        currentRevision
                    )
                else -> VaultMutationReconciliation.StillUnknown(
                    observedAt,
                    "The provider content does not prove either the original or replacement outcome."
                )
            }
        }

    override suspend fun updateMarkdownIdempotently(
        file: VaultFile,
        expectedRevision: String,
        content: String,
        idempotencyKey: String
    ): VaultNote = updateMarkdownInternal(file, expectedRevision, content, idempotencyKey)

    override suspend fun updateMarkdownIdempotently(
        file: VaultFile,
        expectedRevision: String,
        content: String,
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultNote = updateMarkdownInternal(file, expectedRevision, content, idempotencyKey, resourceIdentitySha256)

    private suspend fun updateMarkdownInternal(
        file: VaultFile,
        expectedRevision: String,
        content: String,
        idempotencyKey: String?,
        resourceIdentitySha256: String? = null
    ): VaultNote {
        require(resourceIdentitySha256 == null || resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        MUTATION_MUTEX.lock()
        try {
            return withContext(ioDispatcher) {
        val tree = selectedTree(write = true)
        indexCache.clear(tree.toString())
        requireSafeDocumentId(file.documentId)
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(tree, file.documentId)
        recoverInterruptedWrite(tree.toString(), file.documentId, documentUri)
        val metadata = queryMetadata(documentUri)
            ?: throw VaultStorageException("This note is no longer available in the selected vault.")
        if (!isMarkdown(metadata.name)) throw VaultStorageException("Only Markdown notes can be edited.")
        if (!metadata.writable) throw VaultStorageException("The storage provider reports that this note is read-only.")

        val originalBytes = readDocumentBytes(documentUri)
        val currentRevision = VaultContentRevision.from(originalBytes)
        val replacementBytes = content.toByteArray(StandardCharsets.UTF_8)
        if (replacementBytes.size > MAX_MUTATION_BYTES) throw VaultStorageException("This durable edit exceeds the current journaled-write budget. Chunked mutation journaling is not implemented yet.")
        val replacementRevision = VaultContentRevision.from(replacementBytes)
        val priorReceipt = idempotencyKey?.let { writeRecoveryJournal.readOperationReceipt(it) }
        if (priorReceipt != null) {
            if (priorReceipt.treeUri != tree.toString() ||
                priorReceipt.documentId != file.documentId ||
                priorReceipt.expectedRevision != expectedRevision ||
                priorReceipt.replacementRevision != replacementRevision ||
                priorReceipt.resourceIdentitySha256 != resourceIdentitySha256
            ) throw VaultConflictException("This execution idempotency key belongs to a different vault mutation.")
            if (currentRevision == replacementRevision) {
                if (priorReceipt.state == "PREPARED") {
                    writeRecoveryJournal.writeOperationReceipt(priorReceipt.copy(state = "VERIFIED"))
                }
                val recoveredMetadata = queryMetadata(documentUri)
                    ?: throw VaultStorageException("The note was updated, but its metadata could not be refreshed.")
                return@withContext VaultNote(
                    VaultFile(file.documentId, recoveredMetadata.name, file.relativePath,
                        recoveredMetadata.size, recoveredMetadata.modified, recoveredMetadata.writable),
                    decodeUtf8(originalBytes), replacementRevision
                )
            }
            if (priorReceipt.state != "PREPARED" || currentRevision != expectedRevision) {
                throw VaultConflictException("The previous vault mutation cannot be safely replayed; provider content was preserved.")
            }
        } else if (currentRevision != expectedRevision) {
            throw VaultConflictException()
        }

        // Re-read immediately before opening the destructive output stream to narrow the external-edit race window.
        val latestBytes = readDocumentBytes(documentUri)
        if (VaultContentRevision.from(latestBytes) != expectedRevision) throw VaultConflictException()
        // A persisted SAF write grant can be revoked while the two revision reads are in flight.
        // Recheck immediately before creating a recovery record or opening a destructive stream.
        if (!hasPersistedPermission(tree, write = true)) {
            throw VaultStorageException("Vault write permission was revoked before the save began.")
        }

        if (idempotencyKey != null && priorReceipt == null) {
            writeRecoveryJournal.writeOperationReceipt(
                VaultMutationReceipt(idempotencyKey, tree.toString(), file.documentId,
                    expectedRevision, replacementRevision, "PREPARED", resourceIdentitySha256)
            )
        }
        writeRecoveryJournal.write(
            tree.toString(),
            file.documentId,
            VaultWriteRecoveryRecord(
                expectedRevision = expectedRevision,
                replacementRevision = VaultContentRevision.from(replacementBytes),
                originalBytes = originalBytes,
                replacementBytes = replacementBytes
            )
        )

        try {
            resolver.openOutputStream(documentUri, "wt")?.use { output ->
                output.write(replacementBytes)
                output.flush()
            } ?: throw VaultStorageException("The storage provider did not open this note for writing.")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // SAF has no atomic compare-and-swap. Do not overwrite provider bytes after
            // a failed write: an apparent partial write may be a concurrent user edit.
            // Keep the encrypted before-image journal for exact-byte reconciliation.
            throw VaultStorageException(
                "The save failed after the provider may have changed the note. The recovery record was retained; inspect the file before retrying."
            )
        }

        val savedBytes = readDocumentBytes(documentUri)
        val savedRevision = VaultContentRevision.from(savedBytes)
        val expectedSavedRevision = VaultContentRevision.from(replacementBytes)
        if (savedRevision != expectedSavedRevision) {
            throw VaultStorageException("The provider could not verify the saved content. Reopen the note before making another change.")
        }
        if (idempotencyKey != null) {
            writeRecoveryJournal.writeOperationReceipt(
                VaultMutationReceipt(idempotencyKey, tree.toString(), file.documentId,
                    expectedRevision, replacementRevision, "VERIFIED", resourceIdentitySha256)
            )
        }
        writeRecoveryJournal.clear(tree.toString(), file.documentId)
        val savedText = decodeUtf8(savedBytes)
        val updatedMetadata = queryMetadata(documentUri)
            ?: throw VaultStorageException("The note was saved, but its metadata could not be refreshed.")
        removeOfflineCopyBestEffort(tree.toString(), file)
        VaultNote(
            file = VaultFile(
                file.documentId, updatedMetadata.name, file.relativePath,
                updatedMetadata.size, updatedMetadata.modified, updatedMetadata.writable
            ),
            content = savedText,
            revision = savedRevision
        )
            }
        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    override suspend fun createFolder(name: String, parentRelativePath: String): VaultFolder {
        MUTATION_MUTEX.lock()
        try {
            return withContext(ioDispatcher) {
                val tree = selectedTree(write = true)
                val safeName = VaultFolderName.validate(name)
                val parentPath = VaultFolderTree.normalize(parentRelativePath)
                val parentUri = resolveDirectory(tree, parentPath)
                val parentMetadata = queryMetadata(parentUri)
                    ?: throw VaultStorageException("The destination folder is no longer available.")
                if (!parentMetadata.canCreate) {
                    throw VaultStorageException("The selected storage provider does not allow creating folders here.")
                }
                val parentId = DocumentsContract.getDocumentId(parentUri)
                val siblings = queryChildren(tree, parentId)
                if (siblings.any { it.name.equals(safeName, ignoreCase = true) }) {
                    throw VaultStorageException("A file or folder with that name already exists.")
                }
                val created = DocumentsContract.createDocument(
                    resolver, parentUri, Document.MIME_TYPE_DIR, safeName
                ) ?: throw VaultStorageException("The storage provider could not create this folder.")
                try {
                    val metadata = queryMetadata(created)
                        ?: throw VaultStorageException("The provider created a folder but could not verify it.")
                    if (!metadata.directory || !metadata.name.equals(safeName, ignoreCase = true)) {
                        throw VaultStorageException("The provider returned an unexpected folder entry.")
                    }
                    indexCache.clear(tree.toString())
                    VaultFolder(if (parentPath.isEmpty()) safeName else "$parentPath/$safeName", safeName)
                } catch (cancelled: CancellationException) {
                    withContext(NonCancellable) {
                        try {
                            DocumentsContract.deleteDocument(resolver, created)
                        } catch (_: Exception) {
                            // Preserve the original cancellation; cleanup is best effort.
                        }
                    }
                    throw cancelled
                } catch (error: Exception) {
                    bestEffortProviderCall { DocumentsContract.deleteDocument(resolver, created) }
                    if (error is VaultStorageException) throw error
                    throw VaultStorageException("The new folder could not be verified; it was removed where supported.")
                }
            }
        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    /** Creates a note in an existing vault folder. Existing files are never opened for overwrite. */
    override suspend fun createMarkdown(name: String, content: String, parentRelativePath: String): VaultFile {
        MUTATION_MUTEX.lock()
        try {
            return withContext(ioDispatcher) {
        val tree = selectedTree(write = true)
        indexCache.clear(tree.toString())
        val safeName = VaultFileName.validate(name)
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_MUTATION_BYTES) throw VaultStorageException("This durable create exceeds the current journaled-write budget.")
        val parentPath = VaultFolderTree.normalize(parentRelativePath)
        val parentUri = resolveDirectory(tree, parentPath)
        val parentId = DocumentsContract.getDocumentId(parentUri)
        try {
            VaultNameCollisionPolicy.requireUnique(
                safeName,
                queryChildren(tree, parentId).map { VaultSiblingName(it.id, it.name) }
            )
        } catch (_: VaultNameCollisionException) {
            throw VaultStorageException("A note with that name already exists. Existing files are never overwritten.")
        }
        val created = try {
            DocumentsContract.createDocument(resolver, parentUri, MIME_MARKDOWN, safeName)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: throw VaultStorageException("The storage provider could not create this note.")
        try {
            val actualName = queryMetadata(created)?.name
            if (actualName != null && !actualName.equals(safeName, ignoreCase = true)) {
                throw VaultStorageException("The storage provider changed the requested filename. No content was written.")
            }
            val id = DocumentsContract.getDocumentId(created)
            // Re-check after provider creation. Another process/provider client may have
            // created the same name after the preflight query; remove only our new entry.
            try {
                VaultNameCollisionPolicy.requireUnique(
                    actualName ?: safeName,
                    queryChildren(tree, parentId).map { VaultSiblingName(it.id, it.name) },
                    excludingDocumentId = id
                )
            } catch (_: VaultNameCollisionException) {
                throw VaultStorageException("A note with that name appeared during creation. The new file was not written.")
            }
            writeRecoveryJournal.write(
                tree.toString(),
                id,
                VaultWriteRecoveryRecord(
                    expectedRevision = VaultContentRevision.from(byteArrayOf()),
                    replacementRevision = VaultContentRevision.from(bytes),
                    originalBytes = byteArrayOf(),
                    replacementBytes = bytes
                )
            )
            resolver.openOutputStream(created, "w")?.use { output ->
                output.write(bytes)
                output.flush()
            } ?: throw VaultStorageException("The storage provider did not open the new note for writing.")
            if (VaultContentRevision.from(readDocumentBytes(created)) != VaultContentRevision.from(bytes)) {
                throw VaultStorageException("The provider could not verify the new note content.")
            }
            writeRecoveryJournal.clear(tree.toString(), id)
        } catch (cancelled: CancellationException) {
            val id = runCatching { DocumentsContract.getDocumentId(created) }.getOrNull()
            val deleted = runCatching { DocumentsContract.deleteDocument(resolver, created) }.getOrDefault(false)
            if (deleted && id != null) {
                withContext(NonCancellable) {
                    runCatching { writeRecoveryJournal.clear(tree.toString(), id) }
                }
            }
            throw cancelled
        } catch (error: Exception) {
            val id = bestEffortProviderCall { DocumentsContract.getDocumentId(created) }
            val deleted = bestEffortProviderCall { DocumentsContract.deleteDocument(resolver, created) } == true
            if (deleted && id != null) {
                try {
                    writeRecoveryJournal.clear(tree.toString(), id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The provider deletion is already confirmed; stale journal cleanup can retry.
                }
            }
            if (error is CancellationException) throw error
            if (error is VaultStorageException) throw error
            throw VaultStorageException("The new note could not be written or verified. The incomplete file was removed where supported.")
        }
        val id = DocumentsContract.getDocumentId(created)
        val relativePath = if (parentPath.isEmpty()) safeName else "$parentPath/$safeName"
        VaultFile(id, safeName, relativePath, bytes.size.toLong(), System.currentTimeMillis(), true)
    }

        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    /**
     * Provider-aware durable create. The encrypted receipt is prepared before the
     * SAF create call. If the provider call may have happened but its document ID
     * was not durably recorded, retries return OutcomeUnknown rather than creating
     * another same-named document.
     */
    override suspend fun createMarkdownIdempotently(
        name: String,
        content: String,
        parentRelativePath: String,
        idempotencyKey: String
    ): VaultCreateResult = createMarkdownIdempotentlyInternal(name, content, parentRelativePath, idempotencyKey, null)

    override suspend fun createMarkdownIdempotently(
        name: String,
        content: String,
        parentRelativePath: String,
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultCreateResult = createMarkdownIdempotentlyInternal(name, content, parentRelativePath, idempotencyKey, resourceIdentitySha256)

    private suspend fun createMarkdownIdempotentlyInternal(
        name: String,
        content: String,
        parentRelativePath: String,
        idempotencyKey: String,
        resourceIdentitySha256: String?
    ): VaultCreateResult {
        require(idempotencyKey.isNotBlank() && idempotencyKey.length <= 512)
        require(resourceIdentitySha256 == null || resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        MUTATION_MUTEX.lock()
        try {
            return withContext(ioDispatcher) {
                val tree = selectedTree(write = true)
                indexCache.clear(tree.toString())
                val safeName = VaultFileName.validate(name)
                val bytes = content.toByteArray(StandardCharsets.UTF_8)
                if (bytes.size > MAX_MUTATION_BYTES) {
                    throw VaultStorageException("This durable create exceeds the current journaled-write budget.")
                }
                val parentPath = VaultFolderTree.normalize(parentRelativePath)
                val parentUri = resolveDirectory(tree, parentPath)
                val parentId = DocumentsContract.getDocumentId(parentUri)
                val receiptKey = "vault-create:$idempotencyKey"
                val requestRevision = VaultContentRevision.from(
                    (parentPath + "\u0000" + safeName).toByteArray(StandardCharsets.UTF_8)
                )
                val contentRevision = VaultContentRevision.from(bytes)
                val prior = writeRecoveryJournal.readOperationReceipt(receiptKey)

                if (prior != null && (
                    prior.treeUri != tree.toString() ||
                    prior.expectedRevision != requestRevision ||
                    prior.replacementRevision != contentRevision ||
                    prior.resourceIdentitySha256 != resourceIdentitySha256
                )) return@withContext VaultCreateResult.Conflict
                if (prior?.state == "CONFLICT") return@withContext VaultCreateResult.Conflict

                if (prior?.state == "CREATING") {
                    // createDocument may have committed while the provider response or
                    // document ID was lost. SAF listing is not a reliable absence proof.
                    return@withContext VaultCreateResult.OutcomeUnknown
                }

                if (prior?.state == "CREATED" || prior?.state == "VERIFIED") {
                    if (prior.documentId == "PENDING") {
                        return@withContext VaultCreateResult.OutcomeUnknown
                    }
                    val documentUri = DocumentsContract.buildDocumentUriUsingTree(tree, prior.documentId)
                    val metadata = queryMetadata(documentUri)
                        ?: return@withContext VaultCreateResult.OutcomeUnknown
                    if (metadata.name != safeName || !isMarkdown(metadata.name)) {
                        if (prior.state == "CREATED") {
                            writeRecoveryJournal.writeOperationReceipt(prior.copy(state = "CONFLICT"))
                        }
                        return@withContext VaultCreateResult.Conflict
                    }
                    val currentBytes = try {
                        readDocumentBytes(documentUri)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        return@withContext VaultCreateResult.OutcomeUnknown
                    }
                    val currentRevision = VaultContentRevision.from(currentBytes)
                    if (currentRevision == contentRevision) {
                        if (prior.state != "VERIFIED") {
                            writeRecoveryJournal.writeOperationReceipt(prior.copy(state = "VERIFIED"))
                        }
                        // A process may have stopped after the verified receipt was
                        // committed but before the per-document write-ahead record cleared.
                        try {
                            writeRecoveryJournal.clear(tree.toString(), prior.documentId)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // The verified operation receipt is authoritative; stale recovery
                            // data is safe to clear on the next reconciliation pass.
                        }
                        val relativePath = if (parentPath.isEmpty()) safeName else "$parentPath/$safeName"
                        val file = VaultFile(prior.documentId, metadata.name, relativePath,
                            metadata.size, metadata.modified, metadata.writable)
                        return@withContext VaultCreateResult.AlreadyCreated(file, contentRevision)
                    }
                    if (prior.state == "VERIFIED") return@withContext VaultCreateResult.Conflict
                    if (currentBytes.isNotEmpty()) {
                        writeRecoveryJournal.writeOperationReceipt(prior.copy(state = "CONFLICT"))
                        return@withContext VaultCreateResult.Conflict
                    }

                    // CREATED + exact empty bytes is the only retryable untouched state.
                    // Any prior write-ahead record is reconciled before writing again.
                    try {
                        VaultNameCollisionPolicy.requireUnique(
                            safeName,
                            queryChildren(tree, parentId).map { VaultSiblingName(it.id, it.name) },
                            excludingDocumentId = prior.documentId
                        )
                    } catch (_: VaultNameCollisionException) {
                        writeRecoveryJournal.writeOperationReceipt(prior.copy(state = "CONFLICT"))
                        return@withContext VaultCreateResult.Conflict
                    }
                    recoverInterruptedWrite(tree.toString(), prior.documentId, documentUri)
                    if (!hasPersistedPermission(tree, write = true)) {
                        return@withContext VaultCreateResult.OutcomeUnknown
                    }
                    writeRecoveryJournal.write(
                        tree.toString(), prior.documentId,
                        VaultWriteRecoveryRecord(
                            expectedRevision = VaultContentRevision.from(byteArrayOf()),
                            replacementRevision = contentRevision,
                            originalBytes = byteArrayOf(),
                            replacementBytes = bytes
                        )
                    )
                    try {
                        resolver.openOutputStream(documentUri, "w")?.use { output ->
                            output.write(bytes)
                            output.flush()
                        } ?: return@withContext VaultCreateResult.OutcomeUnknown
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        return@withContext VaultCreateResult.OutcomeUnknown
                    }
                    val verified = try {
                        readDocumentBytes(documentUri)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        return@withContext VaultCreateResult.OutcomeUnknown
                    }
                    if (VaultContentRevision.from(verified) != contentRevision) {
                        return@withContext VaultCreateResult.Conflict
                    }
                    writeRecoveryJournal.writeOperationReceipt(prior.copy(state = "VERIFIED"))
                    writeRecoveryJournal.clear(tree.toString(), prior.documentId)
                    val relativePath = if (parentPath.isEmpty()) safeName else "$parentPath/$safeName"
                    val file = VaultFile(prior.documentId, metadata.name, relativePath,
                        verified.size.toLong(), System.currentTimeMillis(), metadata.writable)
                    return@withContext VaultCreateResult.AlreadyCreated(file, contentRevision)
                }

                val preflightChildren = if (prior == null || prior.state == "PREPARED") {
                    val children = queryChildren(tree, parentId)
                    try {
                        VaultNameCollisionPolicy.requireUnique(
                            safeName,
                            children.map { VaultSiblingName(it.id, it.name) }
                        )
                    } catch (_: VaultNameCollisionException) {
                        return@withContext VaultCreateResult.Conflict
                    }
                    if (prior == null) {
                        writeRecoveryJournal.writeOperationReceipt(
                            VaultMutationReceipt(receiptKey, tree.toString(), "PENDING",
                                requestRevision, contentRevision, "PREPARED", resourceIdentitySha256)
                        )
                    }
                    children
                } else emptyList()

                // PREPARED proves this adapter has not yet entered the provider create call.
                writeRecoveryJournal.writeOperationReceipt(
                    VaultMutationReceipt(receiptKey, tree.toString(), "PENDING",
                        requestRevision, contentRevision, "CREATING", resourceIdentitySha256)
                )
                val created = try {
                    DocumentsContract.createDocument(resolver, parentUri, MIME_MARKDOWN, safeName)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                } ?: return@withContext VaultCreateResult.OutcomeUnknown

                val documentId = try {
                    DocumentsContract.getDocumentId(created)
                } catch (_: Exception) {
                    return@withContext VaultCreateResult.OutcomeUnknown
                }
                // A provider must return a newly created document identity. Never
                // accept an existing ID, because doing so could overwrite user content.
                if (preflightChildren.any { it.id == documentId }) {
                    writeRecoveryJournal.writeOperationReceipt(
                        VaultMutationReceipt(receiptKey, tree.toString(), documentId,
                            requestRevision, contentRevision, "CONFLICT", resourceIdentitySha256,
                            operationType = "CREATE")
                    )
                    return@withContext VaultCreateResult.Conflict
                }
                val createdDocumentUri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
                val createdReceipt = VaultMutationReceipt(receiptKey, tree.toString(), documentId,
                    requestRevision, contentRevision, "CREATED", resourceIdentitySha256,
                    operationType = "CREATE")
                // Persist the provider identity before writing any canonical content.
                writeRecoveryJournal.writeOperationReceipt(createdReceipt)

                try {
                    val metadata = queryMetadata(createdDocumentUri)
                        ?: return@withContext VaultCreateResult.OutcomeUnknown
                    if (metadata.name != safeName || !isMarkdown(metadata.name)) {
                        writeRecoveryJournal.writeOperationReceipt(createdReceipt.copy(state = "CONFLICT"))
                        return@withContext VaultCreateResult.Conflict
                    }
                    try {
                        VaultNameCollisionPolicy.requireUnique(
                            metadata.name,
                            queryChildren(tree, parentId).map { VaultSiblingName(it.id, it.name) },
                            excludingDocumentId = documentId
                        )
                    } catch (_: VaultNameCollisionException) {
                        writeRecoveryJournal.writeOperationReceipt(createdReceipt.copy(state = "CONFLICT"))
                        return@withContext VaultCreateResult.Conflict
                    }
                    if (!hasPersistedPermission(tree, write = true)) {
                        return@withContext VaultCreateResult.OutcomeUnknown
                    }
                    writeRecoveryJournal.write(
                        tree.toString(), documentId,
                        VaultWriteRecoveryRecord(
                            expectedRevision = VaultContentRevision.from(byteArrayOf()),
                            replacementRevision = contentRevision,
                            originalBytes = byteArrayOf(),
                            replacementBytes = bytes
                        )
                    )
                    resolver.openOutputStream(createdDocumentUri, "w")?.use { output ->
                        output.write(bytes)
                        output.flush()
                    } ?: return@withContext VaultCreateResult.OutcomeUnknown
                    val savedBytes = readDocumentBytes(createdDocumentUri)
                    if (VaultContentRevision.from(savedBytes) != contentRevision) {
                        writeRecoveryJournal.writeOperationReceipt(createdReceipt.copy(state = "CONFLICT"))
                        return@withContext VaultCreateResult.Conflict
                    }
                    writeRecoveryJournal.writeOperationReceipt(createdReceipt.copy(state = "VERIFIED"))
                    writeRecoveryJournal.clear(tree.toString(), documentId)
                    val relativePath = if (parentPath.isEmpty()) safeName else "$parentPath/$safeName"
                    val file = VaultFile(documentId, metadata.name, relativePath,
                        savedBytes.size.toLong(), System.currentTimeMillis(), metadata.writable)
                    VaultCreateResult.Created(file, contentRevision)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    VaultCreateResult.OutcomeUnknown
                }
            }
        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    override suspend fun moveMarkdown(
        file: VaultFile,
        expectedRevision: String,
        targetRelativeFolder: String
    ): VaultFile {
        MUTATION_MUTEX.lock()
        try {
            return withContext(ioDispatcher) {
                val tree = selectedTree(write = true)
                indexCache.clear(tree.toString())
                requireSafeDocumentId(file.documentId)
                val sourceUri = DocumentsContract.buildDocumentUriUsingTree(tree, file.documentId)
                recoverInterruptedWrite(tree.toString(), file.documentId, sourceUri)
                val sourceMetadata = queryMetadata(sourceUri)
                    ?: throw VaultStorageException("This note is no longer available in the selected vault.")
                if (!isMarkdown(sourceMetadata.name)) throw VaultStorageException("Only Markdown notes can be moved.")
                if (!sourceMetadata.writable) throw VaultStorageException("The storage provider reports that this note is read-only.")
                if (VaultContentRevision.from(readDocumentBytes(sourceUri)) != expectedRevision) {
                    throw VaultConflictException()
                }
                val sourceFlags = queryDocumentFlags(sourceUri)
                if (sourceFlags and Document.FLAG_SUPPORTS_MOVE == 0) {
                    throw VaultStorageException("This storage provider does not support moving this note safely.")
                }
                val targetPath = VaultFolderTree.normalize(targetRelativeFolder)
                val sourceParentPath = file.relativePath.substringBeforeLast('/', "")
                if (targetPath == sourceParentPath) return@withContext file
                val targetParentUri = resolveDirectory(tree, targetPath)
                val targetMetadata = queryMetadata(targetParentUri)
                    ?: throw VaultStorageException("The destination folder is no longer available.")
                if (!targetMetadata.directory || !targetMetadata.canCreate) {
                    throw VaultStorageException("The destination folder is not writable.")
                }
                val targetParentId = DocumentsContract.getDocumentId(targetParentUri)
                try {
                    VaultNameCollisionPolicy.requireUnique(
                        sourceMetadata.name,
                        queryChildren(tree, targetParentId).map { VaultSiblingName(it.id, it.name) }
                    )
                } catch (_: VaultNameCollisionException) {
                    throw VaultStorageException("A file with that name already exists in the destination folder.")
                }
                val sourceParentUri = resolveDirectory(tree, sourceParentPath)
                if (VaultContentRevision.from(readDocumentBytes(sourceUri)) != expectedRevision) {
                    throw VaultConflictException()
                }
                requireCurrentWritePermission(tree)
                val movedUri = DocumentsContract.moveDocument(
                    resolver, sourceUri, sourceParentUri, targetParentUri
                ) ?: throw VaultStorageException("The storage provider could not move this note.")
                val movedMetadata = queryMetadata(movedUri)
                    ?: throw VaultStorageException("The note was moved, but its new location could not be verified.")
                if (!isMarkdown(movedMetadata.name) || movedMetadata.name != sourceMetadata.name) {
                    throw VaultStorageException("The provider changed the note name or file type during the move.")
                }
                val movedId = DocumentsContract.getDocumentId(movedUri)
                val movedRevision = VaultContentRevision.from(readDocumentBytes(movedUri))
                if (movedRevision != expectedRevision) {
                    throw VaultStorageException("The note moved, but its content changed. Reopen it before editing.")
                }
                // Providers can acknowledge a move and return a readable source URI without
                // actually placing the document in the requested destination.
                val destinationEntries = queryChildren(tree, targetParentId)
                if (destinationEntries.none { it.id == movedId && it.name == movedMetadata.name }) {
                    throw VaultStorageException(
                        "The storage provider acknowledged the move, but the destination folder does not contain the returned document. The move was not treated as successful."
                    )
                }
                val sourceParentId = DocumentsContract.getDocumentId(sourceParentUri)
                if (queryChildren(tree, sourceParentId).any { it.id == file.documentId || it.id == movedId }) {
                    throw VaultStorageException(
                        "The storage provider acknowledged the move, but the source folder still contains the document. Inspect both folders before further changes."
                    )
                }
                val destinationPath = if (targetPath.isEmpty()) movedMetadata.name else "$targetPath/${movedMetadata.name}"
                removeOfflineCopyBestEffort(tree.toString(), file)
                VaultFile(movedId, movedMetadata.name, destinationPath,
                    movedMetadata.size, movedMetadata.modified, movedMetadata.writable)
            }
        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    private fun queryDocumentFlags(uri: Uri): Int {
        val cursor = resolver.query(uri, arrayOf(Document.COLUMN_FLAGS), null, null, null)
            ?: throw VaultStorageException("The storage provider could not verify move capability.")
        return cursor.use {
            if (!it.moveToFirst()) throw VaultStorageException("The source note is no longer available.")
            val index = it.getColumnIndex(Document.COLUMN_FLAGS)
            if (index < 0 || it.isNull(index)) 0 else it.getInt(index)
        }
    }

    override suspend fun renameMarkdownIdempotently(
        file: VaultFile,
        expectedRevision: String,
        newName: String,
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultMutationResult {
        require(idempotencyKey.isNotBlank() && idempotencyKey.length <= 512)
        require(resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        MUTATION_MUTEX.lock()
        try {
            return withContext(ioDispatcher) {
                val tree = selectedTree(write = true)
                if (resourceIdentitySha256 != mutationIdentityHash(
                        "vault-resource-v1", tree.toString(), file.documentId
                    )
                ) return@withContext VaultMutationResult.Conflict
                val safeName = VaultFileName.validate(newName)
                val parentPath = file.relativePath.substringBeforeLast('/', "")
                val parentUri = resolveDirectory(tree, parentPath)
                val parentId = DocumentsContract.getDocumentId(parentUri)
                val sourceUri = DocumentsContract.buildDocumentUriUsingTree(tree, file.documentId)
                val replacementRevision = VaultContentRevision.from(safeName.toByteArray(StandardCharsets.UTF_8))
                val prior = writeRecoveryJournal.readOperationReceipt(idempotencyKey)
                if (prior != null) {
                    if (prior.operationType != "RENAME" || prior.treeUri != tree.toString() ||
                        prior.documentId != file.documentId || prior.expectedRevision != expectedRevision ||
                        prior.replacementRevision != replacementRevision ||
                        prior.resourceIdentitySha256 != resourceIdentitySha256 ||
                        prior.parentDocumentId != parentId || prior.targetName != safeName ||
                        prior.sourceName != file.displayName
                    ) return@withContext VaultMutationResult.Conflict
                    when (prior.state) {
                        "VERIFIED" -> {
                            val resultId = prior.resultDocumentId ?: return@withContext VaultMutationResult.OutcomeUnknown
                            val resultUri = DocumentsContract.buildDocumentUriUsingTree(tree, resultId)
                            val resultMetadata = queryMetadata(resultUri)
                                ?: return@withContext VaultMutationResult.OutcomeUnknown
                            val revision = VaultContentRevision.from(readDocumentBytes(resultUri))
                            val entries = queryChildren(tree, parentId)
                            if (resultMetadata.name != safeName || revision != expectedRevision ||
                                entries.none { it.id == resultId && it.name == safeName }
                            ) return@withContext VaultMutationResult.Conflict
                            return@withContext VaultMutationResult.Completed(
                                VaultFile(resultId, resultMetadata.name,
                                    if (parentPath.isEmpty()) resultMetadata.name else "$parentPath/${resultMetadata.name}",
                                    resultMetadata.size, resultMetadata.modified, resultMetadata.writable)
                            )
                        }
                        "DISPATCHING", "ACKNOWLEDGED", "OUTCOME_UNKNOWN" -> {
                            val reconciled = reconcileRenameReceipt(tree, prior, parentPath)
                            if (prior.state == "ACKNOWLEDGED" && reconciled is VaultMutationResult.Completed) {
                                writeRecoveryJournal.writeOperationReceipt(prior.copy(state = "VERIFIED"))
                                removeOfflineCopyBestEffort(tree.toString(), file)
                                indexCache.clear(tree.toString())
                            }
                            return@withContext reconciled
                        }
                        "CONFLICT" -> return@withContext VaultMutationResult.ProviderConflict
                        "FAILED" -> return@withContext if (prior.resultDocumentId != null) {
                            VaultMutationResult.ProviderConflict
                        } else {
                            VaultMutationResult.Conflict
                        }
                        "PREPARED" -> Unit
                        else -> return@withContext VaultMutationResult.OutcomeUnknown
                    }
                } else {
                    writeRecoveryJournal.writeOperationReceipt(
                        VaultMutationReceipt(
                            idempotencyKey, tree.toString(), file.documentId, expectedRevision,
                            replacementRevision, "PREPARED", resourceIdentitySha256,
                            "RENAME", parentId, safeName, sourceName = file.displayName
                        )
                    )
                }

                recoverInterruptedWrite(tree.toString(), file.documentId, sourceUri)
                val metadata = queryMetadata(sourceUri)
                    ?: return@withContext markRenameConflict(idempotencyKey)
                if (!isMarkdown(metadata.name) || metadata.name != file.displayName || !metadata.writable ||
                    VaultContentRevision.from(readDocumentBytes(sourceUri)) != expectedRevision
                ) return@withContext markRenameConflict(idempotencyKey)
                try {
                    VaultNameCollisionPolicy.requireUnique(
                        safeName,
                        queryChildren(tree, parentId).map { VaultSiblingName(it.id, it.name) },
                        excludingDocumentId = file.documentId
                    )
                } catch (_: VaultNameCollisionException) {
                    writeRecoveryJournal.writeOperationReceipt(
                        requireNotNull(writeRecoveryJournal.readOperationReceipt(idempotencyKey)).copy(state = "FAILED")
                    )
                    return@withContext VaultMutationResult.Conflict
                }
                if (VaultContentRevision.from(readDocumentBytes(sourceUri)) != expectedRevision) {
                    return@withContext markRenameConflict(idempotencyKey)
                }
                requireCurrentWritePermission(tree)
                indexCache.clear(tree.toString())
                val prepared = requireNotNull(writeRecoveryJournal.readOperationReceipt(idempotencyKey))
                writeRecoveryJournal.writeOperationReceipt(prepared.copy(state = "DISPATCHING"))
                val renamedUri = try {
                    DocumentsContract.renameDocument(resolver, sourceUri, safeName)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    markMutationOutcomeUnknown(idempotencyKey)
                    return@withContext VaultMutationResult.OutcomeUnknown
                } ?: run {
                    markMutationOutcomeUnknown(idempotencyKey)
                    return@withContext VaultMutationResult.OutcomeUnknown
                }
                val resultId = DocumentsContract.getDocumentId(renamedUri)
                val acknowledged = requireNotNull(writeRecoveryJournal.readOperationReceipt(idempotencyKey))
                    .copy(state = "ACKNOWLEDGED", resultDocumentId = resultId)
                writeRecoveryJournal.writeOperationReceipt(acknowledged)
                val result = reconcileRenameReceipt(tree, acknowledged, parentPath)
                if (result is VaultMutationResult.Completed) {
                    writeRecoveryJournal.writeOperationReceipt(acknowledged.copy(state = "VERIFIED"))
                    removeOfflineCopyBestEffort(tree.toString(), file)
                    indexCache.clear(tree.toString())
                } else if (result == VaultMutationResult.ProviderConflict) {
                    val targetCollision = try {
                        queryChildren(tree, parentId).count {
                            it.name.equals(safeName, ignoreCase = true)
                        } > 1
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                    if (targetCollision && rollbackRenameCollision(tree, acknowledged)) {
                        writeRecoveryJournal.writeOperationReceipt(acknowledged.copy(state = "FAILED"))
                    } else {
                        writeRecoveryJournal.writeOperationReceipt(acknowledged.copy(state = "CONFLICT"))
                    }
                }
                result
            }
        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    private suspend fun reconcileRenameReceipt(
        tree: Uri,
        receipt: VaultMutationReceipt,
        parentPath: String
    ): VaultMutationResult {
        val resultId = receipt.resultDocumentId ?: return VaultMutationResult.OutcomeUnknown
        val resultUri = DocumentsContract.buildDocumentUriUsingTree(tree, resultId)
        val metadata = try { queryMetadata(resultUri) } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { return VaultMutationResult.OutcomeUnknown }
            ?: return VaultMutationResult.OutcomeUnknown
        val bytes = try { readDocumentBytes(resultUri) } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { return VaultMutationResult.OutcomeUnknown }
        val entries = try { queryChildren(tree, requireNotNull(receipt.parentDocumentId)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return VaultMutationResult.OutcomeUnknown }
        val matchingTargetNames = entries.filter {
            it.name.equals(receipt.targetName, ignoreCase = true)
        }
        if (matchingTargetNames.size != 1 ||
            !isMarkdown(metadata.name) || metadata.name != receipt.targetName ||
            VaultContentRevision.from(bytes) != receipt.expectedRevision ||
            entries.none { it.id == resultId && it.name == receipt.targetName } ||
            (resultId != receipt.documentId && entries.any { it.id == receipt.documentId })
        ) return VaultMutationResult.ProviderConflict
        return VaultMutationResult.Completed(
            VaultFile(resultId, metadata.name,
                if (parentPath.isEmpty()) metadata.name else "$parentPath/${metadata.name}",
                metadata.size, metadata.modified, metadata.writable)
        )
    }

    private suspend fun rollbackRenameCollision(
        tree: Uri,
        receipt: VaultMutationReceipt
    ): Boolean {
        val resultId = receipt.resultDocumentId ?: return false
        val originalName = receipt.sourceName ?: return false
        val resultUri = DocumentsContract.buildDocumentUriUsingTree(tree, resultId)
        val rollbackUri = try {
            DocumentsContract.renameDocument(resolver, resultUri, originalName)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        } ?: return false
        val rollbackId = DocumentsContract.getDocumentId(rollbackUri)
        val metadata = try { queryMetadata(rollbackUri) } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { return false } ?: return false
        val bytes = try { readDocumentBytes(rollbackUri) } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { return false }
        val entries = try {
            queryChildren(tree, requireNotNull(receipt.parentDocumentId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }
        return metadata.name == originalName &&
            VaultContentRevision.from(bytes) == receipt.expectedRevision &&
            entries.count { it.name.equals(originalName, ignoreCase = true) } == 1 &&
            entries.any { it.id == rollbackId && it.name == originalName }
    }

    private suspend fun markRenameConflict(idempotencyKey: String): VaultMutationResult {
        val receipt = writeRecoveryJournal.readOperationReceipt(idempotencyKey)
            ?: return VaultMutationResult.OutcomeUnknown
        if (receipt.state == "PREPARED") {
            writeRecoveryJournal.writeOperationReceipt(receipt.copy(state = "FAILED"))
        }
        return VaultMutationResult.Conflict
    }

    override suspend fun deleteMarkdownIdempotently(
        file: VaultFile,
        expectedRevision: String,
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultMutationResult {
        require(idempotencyKey.isNotBlank() && idempotencyKey.length <= 512)
        require(resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        MUTATION_MUTEX.lock()
        try {
            return withContext(ioDispatcher) {
                val tree = selectedTree(write = true)
                if (resourceIdentitySha256 != mutationIdentityHash(
                        "vault-resource-v1", tree.toString(), file.documentId
                    )
                ) return@withContext VaultMutationResult.Conflict
                val sourceUri = DocumentsContract.buildDocumentUriUsingTree(tree, file.documentId)
                val parentPath = file.relativePath.substringBeforeLast('/', "")
                val parentUri = resolveDirectory(tree, parentPath)
                val parentId = DocumentsContract.getDocumentId(parentUri)
                val replacementRevision = VaultContentRevision.from(
                    ("delete\u0000" + file.documentId).toByteArray(StandardCharsets.UTF_8)
                )
                val prior = writeRecoveryJournal.readOperationReceipt(idempotencyKey)
                if (prior != null) {
                    if (prior.operationType != "DELETE" || prior.treeUri != tree.toString() ||
                        prior.documentId != file.documentId || prior.expectedRevision != expectedRevision ||
                        prior.replacementRevision != replacementRevision ||
                        prior.resourceIdentitySha256 != resourceIdentitySha256 ||
                        prior.parentDocumentId != parentId
                    ) return@withContext VaultMutationResult.Conflict
                    when (prior.state) {
                        "ACKNOWLEDGED" -> {
                            val stillPresent = try {
                                queryMetadata(sourceUri) != null ||
                                    queryChildren(tree, parentId).any { it.id == file.documentId }
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { return@withContext VaultMutationResult.OutcomeUnknown }
                            if (stillPresent) {
                                writeRecoveryJournal.writeOperationReceipt(prior.copy(state = "CONFLICT"))
                                return@withContext VaultMutationResult.ProviderConflict
                            }
                            writeRecoveryJournal.writeOperationReceipt(prior.copy(state = "VERIFIED"))
                            removeOfflineCopyBestEffort(tree.toString(), file)
                            indexCache.clear(tree.toString())
                            return@withContext VaultMutationResult.Completed()
                        }
                        "DISPATCHING", "OUTCOME_UNKNOWN" ->
                            return@withContext VaultMutationResult.OutcomeUnknown
                        "VERIFIED" -> return@withContext VaultMutationResult.Completed()
                        "CONFLICT" -> return@withContext VaultMutationResult.ProviderConflict
                        "FAILED" -> return@withContext VaultMutationResult.Conflict
                        "PREPARED" -> Unit
                        else -> return@withContext VaultMutationResult.OutcomeUnknown
                    }
                } else {
                    writeRecoveryJournal.writeOperationReceipt(
                        VaultMutationReceipt(
                            idempotencyKey, tree.toString(), file.documentId, expectedRevision,
                            replacementRevision, "PREPARED", resourceIdentitySha256,
                            "DELETE", parentId
                        )
                    )
                }
                recoverInterruptedWrite(tree.toString(), file.documentId, sourceUri)
                val metadata = queryMetadata(sourceUri)
                    ?: return@withContext markDeleteFailed(idempotencyKey)

                val current = try { readDocumentBytes(sourceUri) } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { return@withContext markDeleteUnknown() }
                if (!isMarkdown(metadata.name) || metadata.name != file.displayName || !metadata.writable ||
                    VaultContentRevision.from(current) != expectedRevision ||
                    queryChildren(tree, parentId).none { it.id == file.documentId && it.name == metadata.name }
                ) return@withContext markDeleteFailed(idempotencyKey)
                val latestBytes = readDocumentBytes(sourceUri)
                if (VaultContentRevision.from(latestBytes) != expectedRevision ||
                    queryChildren(tree, parentId).none { it.id == file.documentId && it.name == metadata.name }
                ) return@withContext markDeleteFailed(idempotencyKey)
                requireCurrentWritePermission(tree)
                indexCache.clear(tree.toString())
                val prepared = requireNotNull(writeRecoveryJournal.readOperationReceipt(idempotencyKey))
                writeRecoveryJournal.writeOperationReceipt(prepared.copy(state = "DISPATCHING"))
                val acknowledged = try {
                    DocumentsContract.deleteDocument(resolver, sourceUri)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    markMutationOutcomeUnknown(idempotencyKey)
                    return@withContext VaultMutationResult.OutcomeUnknown
                }
                if (!acknowledged) {
                    markMutationOutcomeUnknown(idempotencyKey)
                    return@withContext VaultMutationResult.OutcomeUnknown
                }
                val dispatched = requireNotNull(writeRecoveryJournal.readOperationReceipt(idempotencyKey))
                    .copy(state = "ACKNOWLEDGED")
                writeRecoveryJournal.writeOperationReceipt(dispatched)
                val stillPresent = try {
                    queryMetadata(sourceUri) != null ||
                        queryChildren(tree, parentId).any { it.id == file.documentId }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return@withContext VaultMutationResult.OutcomeUnknown
                }
                if (stillPresent) {
                    writeRecoveryJournal.writeOperationReceipt(dispatched.copy(state = "CONFLICT"))
                    return@withContext VaultMutationResult.ProviderConflict
                }
                writeRecoveryJournal.writeOperationReceipt(dispatched.copy(state = "VERIFIED"))
                removeOfflineCopyBestEffort(tree.toString(), file)
                indexCache.clear(tree.toString())
                VaultMutationResult.Completed()
            }
        } finally {
            MUTATION_MUTEX.unlock()
        }
    }

    private suspend fun markMutationOutcomeUnknown(idempotencyKey: String) {
        try {
            val receipt = writeRecoveryJournal.readOperationReceipt(idempotencyKey) ?: return
            if (receipt.state == "DISPATCHING") {
                writeRecoveryJournal.writeOperationReceipt(receipt.copy(state = "OUTCOME_UNKNOWN"))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // DISPATCHING is already durable and has the same no-replay behavior.
        }
    }

    private suspend fun markDeleteFailed(idempotencyKey: String): VaultMutationResult {
        val receipt = writeRecoveryJournal.readOperationReceipt(idempotencyKey)
            ?: return VaultMutationResult.OutcomeUnknown
        if (receipt.state == "PREPARED") writeRecoveryJournal.writeOperationReceipt(receipt.copy(state = "FAILED"))
        return VaultMutationResult.Conflict
    }

    private fun markDeleteUnknown(): VaultMutationResult {
        // The dispatch boundary has not been crossed. Keep PREPARED so a later
        // retry can re-read the provider safely instead of terminalizing a transient read failure.
        return VaultMutationResult.OutcomeUnknown
    }

    override suspend fun renameMarkdown(
        file: VaultFile,
        expectedRevision: String,
        newName: String
    ): VaultFile {
        val tree = selectedTree(write = true)
        val safeName = VaultFileName.validate(newName)
        if (safeName == file.displayName) {
            val current = readMarkdown(file)
            if (current.revision != expectedRevision) throw VaultConflictException()
            return current.file
        }
        val operationKey = "vault-rename:" + mutationIdentityHash(
            tree.toString(), file.documentId, expectedRevision, safeName
        )
        val resourceIdentity = mutationIdentityHash("vault-resource-v1", tree.toString(), file.documentId)
        return when (val result = renameMarkdownIdempotently(
            file, expectedRevision, safeName, operationKey, resourceIdentity
        )) {
            is VaultMutationResult.Completed -> result.file
                ?: throw VaultStorageException("The provider completed the rename but returned no verified document.")
            VaultMutationResult.Conflict -> throw VaultConflictException(
                "The source document changed before rename dispatch. No mutation was attempted."
            )
            VaultMutationResult.ProviderConflict -> throw VaultStorageException(
                "The provider rename postcondition could not be verified: content changed during the provider operation or the vault may contain a duplicate."
            )
            VaultMutationResult.OutcomeUnknown -> throw VaultStorageException(
                "The rename may have reached the provider, but its outcome is unknown. Inspect the vault before attempting another rename."
            )
            VaultMutationResult.Unsupported -> throw VaultStorageException(
                "The selected provider does not support durable rename recovery."
            )
        }
    }

    override suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String) {
        val tree = selectedTree(write = true)
        val operationKey = "vault-delete:" + mutationIdentityHash(
            tree.toString(), file.documentId, expectedRevision
        )
        val resourceIdentity = mutationIdentityHash("vault-resource-v1", tree.toString(), file.documentId)
        when (deleteMarkdownIdempotently(file, expectedRevision, operationKey, resourceIdentity)) {
            is VaultMutationResult.Completed -> Unit
            VaultMutationResult.Conflict -> throw VaultConflictException(
                "The source document changed before delete dispatch. No mutation was attempted."
            )
            VaultMutationResult.ProviderConflict -> throw VaultStorageException(
                "The provider acknowledged deletion, but the note is still present in the parent folder."
            )
            VaultMutationResult.OutcomeUnknown -> throw VaultStorageException(
                "The delete may have reached the provider, but its outcome is unknown. Do not retry it automatically; inspect the vault first."
            )
            VaultMutationResult.Unsupported -> throw VaultStorageException(
                "The selected provider does not support durable delete recovery."
            )
        }
    }

    private fun mutationIdentityHash(vararg components: String): String =
        VaultContentRevision.from(components.joinToString("\u0000").toByteArray(StandardCharsets.UTF_8))

    private suspend fun recoverInterruptedWrite(treeUri: String, documentId: String, documentUri: Uri) {
        val record = writeRecoveryJournal.read(treeUri, documentId) ?: return
        val currentBytes = try {
            readDocumentBytes(documentUri)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw VaultStorageException(
                "An interrupted note save needs recovery, but the provider cannot read the note. No content was changed."
            )
        }
        when (VaultWriteRecoveryPolicy.decide(currentBytes, record.originalBytes, record.replacementBytes)) {
            VaultWriteRecoveryPolicy.Decision.ALREADY_COMPLETE,
            VaultWriteRecoveryPolicy.Decision.ORIGINAL_INTACT -> writeRecoveryJournal.clear(treeUri, documentId)
            VaultWriteRecoveryPolicy.Decision.CONFLICT -> throw VaultStorageException(
                "An interrupted save left content that cannot be proven to be the original or intended revision. Irminsul preserved it; inspect the note in the storage provider."
            )
        }
    }

    private fun resolveDirectory(tree: Uri, relativePath: String): Uri {
        val normalized = VaultFolderTree.normalize(relativePath)
        var currentId = DocumentsContract.getTreeDocumentId(tree)
        normalized.split('/').filter(String::isNotEmpty).forEach { segment ->
            val directory = queryChildren(tree, currentId).firstOrNull {
                it.directory && it.name == segment
            } ?: throw VaultStorageException("Folder '$segment' is no longer available.")
            currentId = directory.id
        }
        return DocumentsContract.buildDocumentUriUsingTree(tree, currentId)
    }

    private fun requireCurrentWritePermission(tree: Uri) {
        if (!hasPersistedPermission(tree, write = true)) {
            throw VaultStorageException("This vault is read-only or its write permission has expired.")
        }
    }

    private fun selectedTree(write: Boolean): Uri {
        val raw = preferences.getString(KEY_TREE_URI, null)
            ?: throw VaultStorageException("Select a vault folder first.")
        val uri = requireTreeUri(raw)
        if (!hasPersistedPermission(uri, write)) {
            throw VaultStorageException(
                if (write) "This vault is read-only or its write permission has expired."
                else "Vault access has expired. Select the folder again."
            )
        }
        return uri
    }

    private fun walkSnapshot(
        tree: Uri,
        parentId: String,
        parentPath: String,
        depth: Int,
        files: MutableList<VaultFile>,
        folders: MutableList<VaultFolder>,
        attachments: MutableList<VaultAttachment>,
        visitedDocuments: IntArray
    ) {
        if (depth > MAX_DEPTH) {
            throw VaultStorageException("The vault contains folders deeper than the supported scan limit.")
        }
        if (visitedDocuments[0] >= MAX_VISITED_DOCUMENTS) {
            throw VaultStorageException("The vault exceeds the safe document scan limit. No partial listing was accepted.")
        }
        queryChildren(tree, parentId).forEach { child ->
            if (visitedDocuments[0] >= MAX_VISITED_DOCUMENTS) {
                throw VaultStorageException("The vault exceeds the safe document scan limit. No partial listing was accepted.")
            }
            visitedDocuments[0]++
            val path = if (parentPath.isEmpty()) child.name else "$parentPath/${child.name}"
            if (child.directory) {
                if (folders.size >= MAX_FOLDERS) {
                    throw VaultStorageException("The vault exceeds the safe folder limit. No partial listing was accepted.")
                }
                if (child.name.isNotBlank() && !child.name.contains('/') &&
                    child.name != "." && child.name != ".." && child.name.none { it.isISOControl() }
                ) {
                    folders += VaultFolder(path, child.name)
                }
                walkSnapshot(tree, child.id, path, depth + 1, files, folders, attachments, visitedDocuments)
            } else if (isMarkdown(child.name)) {
                if (files.size >= MAX_FILES) {
                    throw VaultStorageException("The vault exceeds the safe Markdown note limit. No partial listing was accepted.")
                }
                files += VaultFile(child.id, child.name, path, child.size, child.modified, child.writable)
            } else {
                val mime = VaultAttachmentPolicy.mimeType(child.name) ?: return@forEach
                if (attachments.size >= MAX_ATTACHMENTS) {
                    throw VaultStorageException("The vault exceeds the safe attachment limit. No partial listing was accepted.")
                }
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child.id)
                attachments += VaultAttachment(
                    child.id, child.name, path, child.size,
                    child.mimeType.takeIf { it in ALLOWED_ATTACHMENT_MIME_TYPES } ?: mime,
                    uri.toString()
                )
            }
        }
    }

    private fun queryChildren(tree: Uri, parentId: String): List<Child> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS
        )
        val cursor = resolver.query(childrenUri, projection, null, null, null)
            ?: throw VaultStorageException("The storage provider did not return a directory listing.")
        return cursor.use { cursor ->
            val idIndex = cursor.getColumnIndex(Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(Document.COLUMN_MIME_TYPE)
            val sizeIndex = cursor.getColumnIndex(Document.COLUMN_SIZE)
            val modifiedIndex = cursor.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
            val flagsIndex = cursor.getColumnIndex(Document.COLUMN_FLAGS)
            if (idIndex < 0 || nameIndex < 0 || mimeIndex < 0) {
                throw VaultStorageException("The storage provider omitted required directory entry fields.")
            }
            buildList {
                while (cursor.moveToNext()) {
                    if (size >= MAX_FILES) {
                        throw VaultStorageException("A folder exceeds the safe per-directory listing limit. No partial listing was accepted.")
                    }
                    val id = cursor.getString(idIndex)?.takeIf { it.isNotBlank() }
                        ?: throw VaultStorageException("The storage provider returned an entry without a document ID.")
                    val name = cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }
                        ?: throw VaultStorageException("The storage provider returned an entry without a filename.")
                    val mime = cursor.getString(mimeIndex).orEmpty()
                    val flags = if (flagsIndex >= 0 && !cursor.isNull(flagsIndex)) cursor.getInt(flagsIndex) else 0
                    add(
                        Child(
                            id, name, mime == Document.MIME_TYPE_DIR, mime,
                            if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null,
                            if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) cursor.getLong(modifiedIndex) else null,
                            flags and Document.FLAG_SUPPORTS_WRITE != 0,
                            flags and Document.FLAG_DIR_SUPPORTS_CREATE != 0
                        )
                    )
                }
            }
        }
    }

    private fun queryMetadata(uri: Uri): Child? {
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS
        )
        val cursor = resolver.query(uri, projection, null, null, null)
            ?: throw VaultStorageException("The storage provider could not verify document metadata.")
        return cursor.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val id = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID))
            val name = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME))
            val mime = cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)).orEmpty()
            val sizeIndex = cursor.getColumnIndex(Document.COLUMN_SIZE)
            val modifiedIndex = cursor.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
            val flagsIndex = cursor.getColumnIndex(Document.COLUMN_FLAGS)
            val flags = if (flagsIndex >= 0 && !cursor.isNull(flagsIndex)) cursor.getInt(flagsIndex) else 0
            Child(
                id, name, mime == Document.MIME_TYPE_DIR, mime,
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null,
                if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) cursor.getLong(modifiedIndex) else null,
                flags and Document.FLAG_SUPPORTS_WRITE != 0,
                flags and Document.FLAG_DIR_SUPPORTS_CREATE != 0
            )
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun hasPersistedPermission(uri: Uri, write: Boolean): Boolean =
        permissionChecker(uri, write)

    private fun requireTreeUri(value: String): Uri {
        val uri = Uri.parse(value)
        if (uri.scheme != "content" || uri.authority.isNullOrBlank() || !DocumentsContract.isTreeUri(uri)) {
            throw VaultStorageException("The selected location is not a supported folder.")
        }
        return uri
    }

    private fun requireSafeDocumentId(id: String) {
        if (id.isBlank() || id.length > 2048 || id.any { it.isISOControl() }) {
            throw VaultStorageException("The selected note identifier is invalid.")
        }
    }

    private fun isMarkdown(name: String): Boolean =
        name.endsWith(".md", true) || name.endsWith(".markdown", true)

    private fun readDocumentBytes(uri: Uri, maxBytes: Int = MAX_IN_MEMORY_NOTE_BYTES): ByteArray {
        val input = resolver.openInputStream(uri)
            ?: throw VaultStorageException("The selected note cannot be opened.")
        return input.use { readBounded(it, maxBytes) }
    }

    private fun decodeUtf8(bytes: ByteArray): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            throw VaultStorageException("This note is not valid UTF-8. Its original file was not changed.")
        }
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count > limit - total) throw VaultReadLimitException()
            output.write(buffer, 0, count)
            total += count
        }
        return output.toByteArray()
    }

    private inline fun <T> bestEffortProviderCall(block: () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun removeOfflineCopyBestEffort(treeUri: String, file: VaultFile) {
        try {
            offlineContentCache.remove(treeUri, file)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                runCatching { offlineContentCache.remove(treeUri, file) }
            }
            throw cancelled
        } catch (_: Exception) {
            // The provider mutation is already committed. A later cache reconciliation
            // can remove this derived copy without changing the canonical document.
        }
    }

    private data class Child(
        val id: String, val name: String, val directory: Boolean, val mimeType: String,
        val size: Long?, val modified: Long?, val writable: Boolean, val canCreate: Boolean = false
    )

    companion object {
        // Shared across repository instances in this app process. SAF has no CAS primitive.
        private val MUTATION_MUTEX = Mutex()
        private const val PREFERENCES = "vault_preferences"
        private const val KEY_TREE_URI = "selected_vault_tree_uri"
        private const val KEY_TREE_DISPLAY_NAME = "selected_vault_display_name"
        private const val KEY_TREE_CAN_CREATE = "selected_vault_can_create"
        private const val MAX_DEPTH = 8
        private const val MAX_FILES = 500
        private const val MAX_ATTACHMENTS = 500
        private const val MAX_FOLDERS = 1_000
        private val ALLOWED_ATTACHMENT_MIME_TYPES = setOf(
            "image/png", "image/jpeg", "image/gif", "image/webp",
            "application/pdf", "audio/mpeg", "audio/mp4", "audio/wav", "audio/ogg",
            "video/mp4", "video/quicktime", "video/webm", "text/csv", "application/json"
        )
        private const val MAX_VISITED_DOCUMENTS = 5_000
        private const val MAX_IN_MEMORY_NOTE_BYTES = 32 * 1024 * 1024
        private const val MAX_MUTATION_BYTES = 2 * 1024 * 1024
        private const val MIME_MARKDOWN = "text/markdown"
    }
}

class VaultStorageException(message: String) : IllegalStateException(message)
