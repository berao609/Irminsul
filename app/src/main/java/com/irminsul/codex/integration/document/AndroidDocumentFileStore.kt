package com.irminsul.codex.integration.document

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.irminsul.codex.domain.document.DocumentFileStore
import com.irminsul.codex.domain.document.DocumentRecord
import com.irminsul.codex.domain.document.ImportedDocumentFile
import com.irminsul.codex.domain.document.ImportedDocumentMetadata
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

class AndroidDocumentFileStore(
    private val contentResolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : DocumentFileStore {
    override suspend fun metadata(uri: String): ImportedDocumentMetadata = withContext(ioDispatcher) {
        val parsed = requireContentUri(uri)
        val metadata = contentResolver.query(
            parsed,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) null else {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null
                name to size
            }
        }
        val title = metadata?.first?.takeIf { it.isNotBlank() }
            ?.take(DocumentRecord.MAX_TITLE_CHARACTERS)
            ?: "Imported document"
        ImportedDocumentMetadata(
            title = title,
            mediaType = normalizeMediaType(contentResolver.getType(parsed), title),
            sourceUri = uri,
            sizeBytes = metadata?.second
        )
    }

    override suspend fun read(uri: String): ImportedDocumentFile = withContext(ioDispatcher) {
        val selected = metadata(uri)
        if (selected.mediaType !in DocumentRecord.SUPPORTED_MEDIA_TYPES) {
            throw DocumentImportException("Only plain-text and Markdown files are supported by the text importer.")
        }
        if (selected.sizeBytes != null &&
            (selected.sizeBytes == 0L || selected.sizeBytes > DocumentRecord.MAX_FILE_BYTES.toLong())
        ) {
            throw DocumentImportException("The selected document is empty or exceeds the 5 MiB import limit.")
        }
        val parsed = requireContentUri(uri)
        val input = contentResolver.openInputStream(parsed)
            ?: throw DocumentImportException("The selected document cannot be opened.")
        val bytes = input.use { it.readBounded(DocumentRecord.MAX_FILE_BYTES) }
        if (bytes.isEmpty()) throw DocumentImportException("The selected document is empty.")
        ImportedDocumentFile(selected.title, selected.mediaType, selected.sourceUri, bytes)
    }

    override suspend fun release(uri: String) = withContext(ioDispatcher) {
        val parsed = requireContentUri(uri)
        runCatching {
            contentResolver.releasePersistableUriPermission(
                parsed,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        Unit
    }

    private fun normalizeMediaType(reported: String?, title: String): String {
        val type = reported?.substringBefore(';')?.lowercase()
        if (type == "text/markdown" || type == "text/x-markdown") return "text/markdown"
        if (type == "text/plain") return "text/plain"
        return when (title.substringAfterLast('.', "").lowercase()) {
            "md", "markdown" -> "text/markdown"
            "txt" -> "text/plain"
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            else -> type.orEmpty()
        }
    }

    private fun requireContentUri(value: String): Uri {
        val uri = Uri.parse(value)
        if (uri.scheme != "content" || uri.authority.isNullOrBlank()) {
            throw DocumentImportException("The selected document source is not supported.")
        }
        return uri
    }

    private fun InputStream.readBounded(maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count > maxBytes - total) {
                throw DocumentImportException("The selected document exceeds the 5 MiB import limit.")
            }
            output.write(buffer, 0, count)
            total += count
        }
        return output.toByteArray()
    }
}

class DocumentImportException(message: String) : IllegalArgumentException(message)
