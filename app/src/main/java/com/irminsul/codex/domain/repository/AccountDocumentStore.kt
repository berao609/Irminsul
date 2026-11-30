package com.irminsul.codex.domain.repository

/** Writes an export to a platform-selected destination identified by an opaque URI string. */
interface AccountDocumentStore {
    suspend fun write(content: String, destinationUri: String): Int
}
