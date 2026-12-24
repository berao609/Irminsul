package com.irminsul.codex.domain.document

/** Reads a user-selected Storage Access Framework document without retaining raw bytes. */
interface DocumentFileStore {
    suspend fun read(uri: String): ImportedDocumentFile

    /** Metadata-only lookup used to route PDF/DOCX through bounded extraction without buffering raw files. */
    suspend fun metadata(uri: String): ImportedDocumentMetadata =
        throw UnsupportedOperationException("This document source does not expose metadata lookup.")

    suspend fun release(uri: String)
}

data class ImportedDocumentMetadata(
    val title: String,
    val mediaType: String,
    val sourceUri: String,
    val sizeBytes: Long?
)

data class ImportedDocumentFile(
    val title: String,
    val mediaType: String,
    val sourceUri: String,
    val bytes: ByteArray
)
