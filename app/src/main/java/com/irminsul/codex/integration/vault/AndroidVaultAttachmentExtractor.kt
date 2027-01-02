package com.irminsul.codex.integration.vault

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultAttachmentExtractor
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.irminsul.codex.domain.vault.VaultFormatHandlerRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * Opens a SAF attachment and dispatches it to the selected bounded handler. A content hash is
 * attached as the source revision only after the handler consumes the complete stream.
 */
class AndroidVaultAttachmentExtractor(
    context: Context,
    private val registry: VaultFormatHandlerRegistry = AndroidVaultFormatHandlers.registry(context),
    private val resolver: ContentResolver = context.contentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : VaultAttachmentExtractor {
    override fun supports(attachment: VaultAttachment): Boolean =
        registry.resolve(attachment.displayName, attachment.mimeType) != null

    override suspend fun extract(
        attachment: VaultAttachment,
        budget: VaultExtractionBudget
    ): VaultExtractionResult = withContext(ioDispatcher) {
        val source = VaultExtractionSource(
            documentId = attachment.documentId,
            displayName = attachment.displayName,
            mimeType = attachment.mimeType,
            revision = "",
            sizeBytes = attachment.sizeBytes,
            sourceUri = attachment.contentUri
        )
        val handler = registry.resolve(attachment.displayName, attachment.mimeType)
            ?: return@withContext VaultExtractionResult(
                source, VaultExtractionFormat.OTHER, "none", "0",
                VaultExtractionState.UNSUPPORTED, emptyList(), 0,
                warnings = listOf("No safe extraction handler supports this attachment.")
            )

        val uri = Uri.parse(attachment.contentUri)
        val input = try {
            resolver.openInputStream(uri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return@withContext VaultExtractionResult(
            source, handler.format, handler.id, handler.version,
            VaultExtractionState.FAILED, emptyList(), 0,
            warnings = listOf("The selected attachment could not be opened.")
        )

        val digest = MessageDigest.getInstance("SHA-256")
        val tracked = DigestTrackingInputStream(input, digest)
        try {
            val result = handler.extract(source, tracked, budget)
            if (result.state == VaultExtractionState.COMPLETE && tracked.reachedEndOfStream) {
                result.copy(source = source.copy(revision = digest.digest().toHex()))
            } else {
                result.copy(
                    state = if (result.state == VaultExtractionState.COMPLETE)
                        VaultExtractionState.PARTIAL else result.state,
                    warnings = result.warnings + "A complete source revision was not established; do not treat this extraction as a current snapshot."
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            VaultExtractionResult(
                source, handler.format, handler.id, handler.version,
                VaultExtractionState.FAILED, emptyList(), tracked.bytesRead,
                warnings = listOf(error.message ?: "Attachment extraction failed.")
            )
        } finally {
            tracked.close()
        }
    }

    private class DigestTrackingInputStream(
        input: InputStream,
        private val digest: MessageDigest
    ) : FilterInputStream(input) {
        var bytesRead: Long = 0
            private set
        var reachedEndOfStream: Boolean = false
            private set

        override fun read(): Int {
            val value = super.read()
            if (value < 0) reachedEndOfStream = true else {
                digest.update(value.toByte())
                bytesRead++
            }
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = super.read(buffer, offset, length)
            if (count < 0) reachedEndOfStream = true
            else if (count > 0) {
                digest.update(buffer, offset, count)
                bytesRead += count
            }
            return count
        }
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
