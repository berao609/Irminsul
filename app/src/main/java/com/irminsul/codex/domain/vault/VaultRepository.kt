package com.irminsul.codex.domain.vault

/** User-selected folder-backed vault. Provider document IDs are opaque and scoped to the root URI. */
interface VaultRepository {
    suspend fun currentVault(): VaultLocation?
    suspend fun selectVault(treeUri: String)
    suspend fun clearVault()
    suspend fun listMarkdownFiles(): List<VaultFile>
    suspend fun listAttachments(): List<VaultAttachment>
    suspend fun readMarkdown(file: VaultFile): VaultNote

    /** Reads a note with an explicit byte ceiling when a caller needs a tighter budget. */
    suspend fun readMarkdown(file: VaultFile, maxBytes: Long): VaultNote {
        require(maxBytes in 1..(2 * 1024 * 1024L)) { "The note read limit is invalid." }
        val note = readMarkdown(file)
        require(note.content.toByteArray(Charsets.UTF_8).size.toLong() <= maxBytes) {
            throw VaultReadLimitException()
        }
        return note
    }

    suspend fun updateMarkdown(file: VaultFile, expectedRevision: String, content: String): VaultNote
    suspend fun createMarkdown(name: String, content: String = ""): VaultFile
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

data class VaultNote(
    val file: VaultFile,
    /** Exact UTF-8 text as read; frontmatter and unrecognized Markdown syntax are not rewritten. */
    val content: String,
    /** SHA-256 of the exact source bytes used for optimistic conflict detection. */
    val revision: String
)

class VaultConflictException(message: String = "This note changed outside Irminsul. Reload it before saving.") :
    IllegalStateException(message)

class VaultReadLimitException : IllegalStateException("The note exceeds the requested reading limit.")

object VaultContentRevision {
    fun from(bytes: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { byte -> "%02x".format(byte) }
}

object VaultFileName {
    fun validate(value: String): String {
        val name = value.trim()
        require(name.isNotEmpty()) { "Enter a note name." }
        require(name.length <= 100) { "Note names must be 100 characters or fewer." }
        require(name !in setOf(".", "..")) { "That note name is not allowed." }
        require(name.none { it == '/' || it == '\\' }) { "Note names cannot contain path separators." }
        require(name.none { it.isISOControl() }) { "Note names cannot contain control characters." }
        return if (name.endsWith(".md", ignoreCase = true)) name else "$name.md"
    }
}
