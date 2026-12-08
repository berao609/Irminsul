package com.irminsul.codex.domain.vault

/** User-selected folder-backed vault. Provider document IDs are opaque and scoped to the root URI. */
interface VaultRepository {
    suspend fun currentVault(): VaultLocation?
    suspend fun selectVault(treeUri: String)
    suspend fun clearVault()
    suspend fun listMarkdownFiles(): List<VaultFile>
    suspend fun readMarkdown(documentId: String): VaultNote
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
    val content: String
)

object VaultFileName {
    fun validate(value: String): String {
        val name = value.trim()
        require(name.isNotEmpty()) { "Enter a note name." }
        require(name.length <= 100) { "Note names must be 100 characters or fewer." }
        require(name !in setOf(".", "..")) { "That note name is not allowed." }
        require(name.none { it == '/' || it == '\\\\' || it == '\\u0000' }) {
            "Note names cannot contain path separators."
        }
        require(name.none { it.isISOControl() }) { "Note names cannot contain control characters." }
        return if (name.endsWith(".md", ignoreCase = true)) name else "$name.md"
    }
}
