package com.irminsul.codex.domain.document

/** Reads a user-selected Storage Access Framework document without retaining raw bytes. */
interface DocumentFileStore {
    suspend fun read(uri: String): ImportedDocumentFile
    suspend fun release(uri: String)
}

data class ImportedDocumentFile(
    val title: String,
    val mediaType: String,
    val sourceUri: String,
    val bytes: ByteArray
)
