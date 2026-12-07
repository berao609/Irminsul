package com.irminsul.codex.integration.memory

import android.content.ContentResolver
import android.net.Uri
import com.irminsul.codex.domain.memory.MemoryArchiveFileStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Reads and writes archives through Android's Storage Access Framework URIs.
 * File operations stay outside presentation code and are bounded to the codec limit.
 */
class AndroidMemoryArchiveFileStore(
    private val contentResolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : MemoryArchiveFileStore {

    override suspend fun write(destination: String, archive: ByteArray) = withContext(ioDispatcher) {
        require(archive.isNotEmpty() && archive.size <= MAX_ARCHIVE_BYTES) {
            "The encrypted memory archive is empty or exceeds the supported size."
        }
        val uri = requireContentUri(destination)
        val output = contentResolver.openOutputStream(uri, "w")
            ?: throw MemoryArchiveFileException("The selected backup location cannot be written.")
        output.use { it.write(archive) }
    }

    override suspend fun read(source: String): ByteArray = withContext(ioDispatcher) {
        val uri = requireContentUri(source)
        val input = contentResolver.openInputStream(uri)
            ?: throw MemoryArchiveFileException("The selected backup file cannot be opened.")
        input.use { it.readBounded(MAX_ARCHIVE_BYTES) }
    }

    private fun requireContentUri(value: String): Uri {
        val uri = Uri.parse(value)
        if (uri.scheme != "content" || uri.authority.isNullOrBlank()) {
            throw MemoryArchiveFileException("The selected backup location is not supported.")
        }
        return uri
    }

    private fun InputStream.readBounded(maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var totalBytes = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count > maxBytes - totalBytes) {
                throw MemoryArchiveFileException("The selected backup exceeds the supported file size.")
            }
            output.write(buffer, 0, count)
            totalBytes += count
        }
        return output.toByteArray()
    }

    companion object {
        private const val MAX_ARCHIVE_BYTES = 32 * 1024 * 1024
    }
}

class MemoryArchiveFileException(message: String) : IllegalArgumentException(message)
