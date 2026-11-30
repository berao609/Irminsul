package com.irminsul.codex.data.export

import android.content.ContentResolver
import android.net.Uri
import com.irminsul.codex.domain.repository.AccountDocumentStore

/** Owns opening, writing, and closing the SAF destination stream outside presentation. */
class ContentResolverAccountDocumentStore(
    private val contentResolver: ContentResolver
) : AccountDocumentStore {
    override suspend fun write(content: String, destinationUri: String): Int =
        JsonDocumentWriter.write(content) {
            contentResolver.openOutputStream(Uri.parse(destinationUri))
        }
}
