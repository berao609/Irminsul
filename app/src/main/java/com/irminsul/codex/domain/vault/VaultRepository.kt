package com.irminsul.codex.domain.vault

/** User-selected folder-backed vault. Provider document IDs are opaque and scoped to the root URI. */
interface VaultRepository {
    suspend fun currentVault(): VaultLocation?
    suspend fun selectVault(treeUri: String)
    suspend fun clearVault()
    suspend fun listMarkdownFiles(): List<VaultFile>
    suspend fun listFolders(): List<VaultFolder>
    suspend fun listAttachments(): List<VaultAttachment>

    /** Reads all vault entry types in one provider traversal when supported. */
    suspend fun listSnapshot(): VaultListing =
        VaultListing(listMarkdownFiles(), listFolders(), listAttachments())

    /** Returns a private, rebuildable snapshot for instant stale-while-refresh startup. */
    suspend fun readCachedIndex(treeUri: String): VaultCachedIndex? = null

    /** Stores derived metadata only; canonical note contents remain in the selected vault. */
    suspend fun writeCachedIndex(index: VaultCachedIndex) = Unit

    suspend fun clearCachedIndex(treeUri: String) = Unit

    /** Reports encrypted, disposable cache usage for this vault; excludes canonical source files. */
    suspend fun cacheUsage(treeUri: String): VaultCacheUsage = VaultCacheUsage()

    /** Removes derived metadata only. Offline copies and canonical vault files are untouched. */
    suspend fun clearDerivedCaches(treeUri: String) = clearCachedIndex(treeUri)

    /** Removes only user-saved encrypted offline copies for this vault. */
    suspend fun clearOfflineCopies(treeUri: String) = Unit

    suspend fun derivedCacheBudgetBytes(treeUri: String): Long = 16L * 1024 * 1024

    suspend fun setDerivedCacheBudgetBytes(treeUri: String, value: Long) { }

    suspend fun offlineCacheBudgetBytes(treeUri: String): Long = 20L * 1024 * 1024

    suspend fun setOfflineCacheBudgetBytes(treeUri: String, value: Long) { }

    /** Stores a user-selected, encrypted copy for offline reading; never an edit source. */
    suspend fun cacheOfflineMarkdown(treeUri: String, note: VaultNote) = Unit

    /** Returns an offline copy only; callers must keep it read-only and label it stale. */
    suspend fun readOfflineMarkdown(treeUri: String, file: VaultFile): VaultNote? = null

    /**
     * Streams an explicitly saved offline copy without assembling a complete note.
     * Returns null when no valid offline copy exists. The callback receives owned,
     * bounded plaintext chunks; consumers must not retain or mutate them.
     */
    suspend fun streamOfflineMarkdown(
        treeUri: String,
        file: VaultFile,
        maxBytes: Long = Long.MAX_VALUE,
        onChunk: (ByteArray) -> Unit
    ): VaultStreamReadResult? {
        require(maxBytes > 0)
        val note = readOfflineMarkdown(treeUri, file) ?: return null
        val bytes = note.content.toByteArray(Charsets.UTF_8)
        if (bytes.size.toLong() > maxBytes) throw VaultReadLimitException()
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + 256 * 1024, bytes.size)
            onChunk(bytes.copyOfRange(offset, end))
            offset = end
        }
        return VaultStreamReadResult(bytes.size.toLong(), note.revision)
    }

    suspend fun hasOfflineMarkdown(treeUri: String, file: VaultFile): Boolean = false

    suspend fun removeOfflineMarkdown(treeUri: String, file: VaultFile) = Unit

    /**
     * Streams exact Markdown source bytes without materializing the complete note in memory.
     * The caller owns decoding and parsing. maxBytes is an operation budget, not a product limit.
     */
    suspend fun streamMarkdown(
        file: VaultFile,
        maxBytes: Long = Long.MAX_VALUE,
        chunkSizeBytes: Int = 64 * 1024,
        onChunk: suspend (ByteArray) -> Unit
    ): VaultStreamReadResult {
        require(maxBytes > 0)
        require(chunkSizeBytes in 1..(1024 * 1024))
        val note = readMarkdown(file, maxBytes)
        val bytes = note.content.toByteArray(Charsets.UTF_8)
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + chunkSizeBytes, bytes.size)
            onChunk(bytes.copyOfRange(offset, end))
            offset = end
        }
        return VaultStreamReadResult(bytes.size.toLong(), note.revision)
    }

    suspend fun readMarkdown(file: VaultFile): VaultNote

    /** Reads a note with an explicit byte ceiling when a caller needs a tighter budget. */
    suspend fun readMarkdown(file: VaultFile, maxBytes: Long): VaultNote {
        require(maxBytes > 0) { "The note read budget must be positive." }
        val note = readMarkdown(file)
        if (note.content.toByteArray(Charsets.UTF_8).size.toLong() > maxBytes) {
            throw VaultReadLimitException()
        }
        return note
    }

    suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote

    /** Read-only lookup of a durable provider mutation receipt; implementations never replay writes. */
    suspend fun reconcileMutation(idempotencyKey: String): VaultMutationReconciliation =
        VaultMutationReconciliation.Unsupported("This vault provider has no independent mutation-reconciliation capability.")

    /** Reconciliation bound to the exact normalized resource identity captured before dispatch. */
    suspend fun reconcileMutation(idempotencyKey: String, resourceIdentitySha256: String): VaultMutationReconciliation =
        VaultMutationReconciliation.Unsupported("This vault provider cannot verify the original resource identity.")

    /** Returns null when the provider does not implement durable operation receipts. */
    suspend fun updateMarkdownIdempotently(
        file: VaultFile,
        expectedRevision: String,
        content: String,
        idempotencyKey: String
    ): VaultNote? = null

    suspend fun updateMarkdownIdempotently(
        file: VaultFile,
        expectedRevision: String,
        content: String,
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultNote? = null
    /** Creates a provider-backed folder without moving or rewriting existing entries. */
    suspend fun createFolder(name: String, parentRelativePath: String = ""): VaultFolder =
        throw UnsupportedOperationException("This vault provider does not support folder creation.")

    suspend fun createMarkdown(name: String, content: String = "", parentRelativePath: String = ""): VaultFile

    /**
     * Creates one canonical note for one durable execution identity.
     *
     * Implementations must persist an operation receipt before provider creation and
     * reconcile retries without creating a second document. A provider that cannot
     * establish the outcome must return OutcomeUnknown; it must not fall back to createMarkdown.
     */
    suspend fun createMarkdownIdempotently(
        name: String,
        content: String = "",
        parentRelativePath: String = "",
        idempotencyKey: String
    ): VaultCreateResult = VaultCreateResult.Unsupported

    suspend fun createMarkdownIdempotently(
        name: String,
        content: String,
        parentRelativePath: String,
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultCreateResult = VaultCreateResult.Unsupported
    /** Moves a note only when the provider advertises move support and the source revision is unchanged. */
    suspend fun moveMarkdown(file: VaultFile, expectedRevision: String, targetRelativeFolder: String): VaultFile =
        throw UnsupportedOperationException("This vault provider does not support moving notes.")

    /**
     * Executes one rename under a durable identity. An uncertain prior dispatch is never replayed.
     */
    suspend fun renameMarkdownIdempotently(
        file: VaultFile,
        expectedRevision: String,
        newName: String,
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultMutationResult = VaultMutationResult.Unsupported

    /**
     * Executes one delete under a durable identity. An uncertain prior dispatch is never replayed.
     */
    suspend fun deleteMarkdownIdempotently(
        file: VaultFile,
        expectedRevision: String,
        idempotencyKey: String,
        resourceIdentitySha256: String
    ): VaultMutationResult = VaultMutationResult.Unsupported

    suspend fun renameMarkdown(file: VaultFile, expectedRevision: String, newName: String): VaultFile
    suspend fun deleteMarkdown(file: VaultFile, expectedRevision: String)
}


sealed interface VaultMutationReconciliation {
    data class ConfirmedSuccess(
        val receiptPayloadJson: String,
        val observedAtEpochMillis: Long,
        val resourceRevision: String? = null
    ) : VaultMutationReconciliation

    data class ConfirmedFailure(
        val receiptPayloadJson: String,
        val observedAtEpochMillis: Long,
        val reason: String,
        val resourceRevision: String? = null
    ) : VaultMutationReconciliation

    data class StillUnknown(
        val observedAtEpochMillis: Long,
        val reason: String
    ) : VaultMutationReconciliation

    data class Unsupported(
        val reason: String
    ) : VaultMutationReconciliation
}

sealed interface VaultCreateResult {
    data class Created(val file: VaultFile, val revision: String) : VaultCreateResult
    data class AlreadyCreated(val file: VaultFile, val revision: String) : VaultCreateResult
    data object Conflict : VaultCreateResult
    data object OutcomeUnknown : VaultCreateResult
    data object Unsupported : VaultCreateResult
}

sealed interface VaultMutationResult {
    data class Completed(val file: VaultFile? = null) : VaultMutationResult
    data object Conflict : VaultMutationResult
    data object ProviderConflict : VaultMutationResult
    data object OutcomeUnknown : VaultMutationResult
    data object Unsupported : VaultMutationResult
}

data class VaultLocation(
    val treeUri: String,
    val displayName: String,
    val isAvailable: Boolean,
    val isWritable: Boolean
)

data class VaultFile(
    val documentId: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long?,
    val lastModifiedMillis: Long?,
    val isWritable: Boolean
)

data class VaultStreamReadResult(val byteCount: Long, val revision: String)

data class VaultCacheUsage(
    val derivedMetadataBytes: Long = 0,
    val offlineContentBytes: Long = 0,
    val offlineContentItems: Int = 0,
    val offlineCacheBudgetBytes: Long = 20L * 1024 * 1024,
    val derivedMetadataBudgetBytes: Long = 16L * 1024 * 1024,
    val derivedMetadataCachedAtMillis: Long? = null
)

data class VaultNote(
    val file: VaultFile,
    /** Exact UTF-8 text as read; frontmatter and unrecognized Markdown syntax are not rewritten. */
    val content: String,
    /** SHA-256 of the exact source bytes used for optimistic conflict detection. */
    val revision: String
)

data class VaultFolder(val relativePath: String, val displayName: String)

data class VaultBrowserSnapshot(
    val currentPath: String,
    val folders: List<VaultFolder>,
    val files: List<VaultFile>
)

data class VaultListing(
    val files: List<VaultFile>,
    val folders: List<VaultFolder>,
    val attachments: List<VaultAttachment>
)

/** Builds a direct-child view without changing canonical vault paths or file contents. */
object VaultFolderTree {
    fun browse(
        allFiles: List<VaultFile>,
        currentPath: String,
        allFolders: List<VaultFolder> = emptyList()
    ): VaultBrowserSnapshot {
        val path = normalize(currentPath)
        val prefix = if (path.isEmpty()) "" else "$path/"

        val inferredFolders = allFiles.mapNotNull { file ->
            if (!file.relativePath.startsWith(prefix)) return@mapNotNull null
            val remainder = file.relativePath.removePrefix(prefix)
            if (!remainder.contains('/')) return@mapNotNull null
            val segment = remainder.substringBefore('/')
            if (segment.isBlank()) null else VaultFolder(
                if (path.isEmpty()) segment else "$path/$segment",
                segment
            )
        }
        val explicitFolders = allFolders.mapNotNull { folder ->
            if (!folder.relativePath.startsWith(prefix)) return@mapNotNull null
            val remainder = folder.relativePath.removePrefix(prefix)
            if (remainder.isBlank() || remainder.contains('/')) null else folder
        }
        val folders = (inferredFolders + explicitFolders)
            .distinctBy { it.relativePath }
            .sortedBy { it.displayName.lowercase() }
        val files = allFiles.filter { file ->
            file.relativePath.startsWith(prefix) &&
                !file.relativePath.removePrefix(prefix).contains('/')
        }.sortedBy { it.displayName.lowercase() }
        return VaultBrowserSnapshot(path, folders, files)
    }

    fun parent(path: String): String = normalize(path).substringBeforeLast('/', "")

    fun normalize(path: String): String {
        require(
            path.isEmpty() ||
                (!path.startsWith('/') && !path.endsWith('/') &&
                    path.split('/').all { segment ->
                        segment.isNotBlank() && segment != "." && segment != ".." &&
                            segment.none { it.isISOControl() }
                    })
        ) { "The folder path is invalid." }
        return path
    }
}

class VaultConflictException(message: String = "This note changed outside Irminsul. Reload it before saving.") :
    IllegalStateException(message)

class VaultReadLimitException : IllegalStateException("The note exceeds the requested reading limit.")

object VaultContentRevision {
    fun from(bytes: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}

/** Classifies an interrupted overwrite without guessing whether unknown bytes belong to the user. */
object VaultWriteRecoveryPolicy {
    enum class Decision { ALREADY_COMPLETE, ORIGINAL_INTACT, CONFLICT }

    /** SAF has no compare-and-swap: partial bytes may be a concurrent user edit. */
    fun decide(currentBytes: ByteArray, originalBytes: ByteArray, replacementBytes: ByteArray): Decision =
        when {
            currentBytes.contentEquals(replacementBytes) -> Decision.ALREADY_COMPLETE
            currentBytes.contentEquals(originalBytes) -> Decision.ORIGINAL_INTACT
            else -> Decision.CONFLICT
        }
}

data class VaultSiblingName(val documentId: String, val displayName: String)

class VaultNameCollisionException : IllegalStateException("A file with that name already exists in this folder.")

/** Case-insensitive collision policy shared by create and rename pre/postflight checks. */
object VaultNameCollisionPolicy {
    fun requireUnique(
        candidateName: String,
        siblings: Iterable<VaultSiblingName>,
        excludingDocumentId: String? = null
    ) {
        require(candidateName.isNotBlank())
        if (siblings.any { it.documentId != excludingDocumentId &&
                it.displayName.equals(candidateName, ignoreCase = true) }) {
            throw VaultNameCollisionException()
        }
    }
}

object VaultFolderName {
    fun validate(value: String): String {
        val name = value.trim()
        require(name.isNotEmpty()) { "Enter a folder name." }
        require(name.length <= 100) { "Folder names must be 100 characters or fewer." }
        require(name !in setOf(".", "..")) { "That folder name is not allowed." }
        require(name.none { it == '/' || it == '\\' }) { "Folder names cannot contain path separators." }
        require(name.none { it.isISOControl() }) { "Folder names cannot contain control characters." }
        return name
    }
}

object VaultFileName {
    fun validate(value: String): String {
        val name = value.trim()
        require(name.isNotEmpty()) { "Enter a note name." }
        require(name.length <= 100) { "Note names must be 100 characters or fewer." }
        require(name !in setOf(".", "..")) { "That note name is not allowed." }
        require(name.none { it == '/' || it == '\\' }) { "Note names cannot contain path separators." }
        require(name.none { it.isISOControl() }) { "Note names cannot contain control characters." }
        return if (name.endsWith(".md", ignoreCase = true) || name.endsWith(".markdown", ignoreCase = true)) name else "$name.md"
    }
}


/** Rebuildable, encrypted local cache of a vault listing and its derived link graph. */
data class VaultCachedIndex(
    val vaultTreeUri: String,
    val listing: VaultListing,
    val graph: VaultGraphIndex,
    val cachedAtMillis: Long,
    /** SHA-256 of exact source bytes for every note included in the graph snapshot. */
    val contentRevisions: Map<String, String> = emptyMap()
)

/** Strict comparison for a cache candidate. SAF timestamps and sizes are hints, not proof of content identity. */
object VaultIndexReconciliation {
    fun isCurrent(
        cached: VaultCachedIndex,
        live: VaultListing,
        liveContentRevisions: Map<String, String>
    ): Boolean {
        if (cached.listing.files.size != live.files.size ||
            cached.listing.folders.toSet() != live.folders.toSet() ||
            cached.listing.attachments.toSet() != live.attachments.toSet()
        ) return false

        val previous = cached.listing.files.associateBy { it.documentId }
        val sameDocuments = live.files.all { file ->
            val old = previous[file.documentId] ?: return@all false
            old.displayName == file.displayName &&
                old.relativePath == file.relativePath &&
                old.sizeBytes == file.sizeBytes &&
                old.lastModifiedMillis == file.lastModifiedMillis &&
                old.isWritable == file.isWritable
        }
        return sameDocuments && cached.contentRevisions.isNotEmpty() &&
            cached.contentRevisions == liveContentRevisions
    }
}
