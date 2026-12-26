package com.irminsul.codex.integration.security

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.domain.document.DocumentPassage
import com.irminsul.codex.domain.document.DocumentRecord
import java.security.GeneralSecurityException
import java.security.KeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class DocumentCipherTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var cipher: DocumentCipher

    @Before
    fun setUp() {
        cipher = DocumentCipher(context)
    }

    @After
    fun tearDown() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(DocumentCipher.KEY_ALIAS)) {
            keyStore.deleteEntry(DocumentCipher.KEY_ALIAS)
        }
    }

    @Test
    fun encryptsDocumentTextAndSourceMetadataAndRestoresIt() {
        val document = sampleDocument()
        val encrypted = cipher.encrypt(document)

        assertFalse(encrypted.contains(document.title))
        assertFalse(encrypted.contains(document.passages.single().text))
        assertFalse(encrypted.contains(document.sourceUri))
        assertEquals(document, cipher.decrypt(document.id, document.importedAtEpochMillis, encrypted))
    }

    @Test
    fun encryptedLibraryRoundTripPreservesImageOcrRegionProvenance() {
        val document = DocumentRecord(
            id = "image-ocr-cipher-test",
            title = "lecture-slide.png",
            mediaType = "image/png",
            sourceUri = "content://private-provider/image/secret",
            importedAtEpochMillis = 200,
            originalByteCount = 2048,
            passages = listOf(
                DocumentPassage(
                    ordinal = 0,
                    text = "The derivative of x squared is two x.",
                    semanticRole = "text",
                    sourceSelector = "region:rendered-pixel:10,20,110,80@1024x768",
                    recognitionConfidence = 0.87
                )
            ),
            extractionState = "COMPLETE",
            extractionHandler = "android.mlkit.image-ocr",
            extractionVersion = "2",
            sourceRevision = "d".repeat(64)
        )
        val encrypted = cipher.encrypt(document)

        assertFalse(encrypted.contains(document.passages.single().sourceSelector!!))
        assertFalse(encrypted.contains("0.87"))
        assertEquals(document, cipher.decrypt(document.id, document.importedAtEpochMillis, encrypted))
    }


    @Test
    fun invalidRecognitionConfidenceIsRejected() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            DocumentPassage(ordinal = 0, text = "OCR", recognitionConfidence = Double.NaN)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            DocumentPassage(ordinal = 0, text = "OCR", recognitionConfidence = 1.01)
        }
    }

    @Test
    fun authenticatedPayloadCannotBeMovedToAnotherDocumentId() {
        val document = sampleDocument()
        val encrypted = cipher.encrypt(document)

        assertThrows(GeneralSecurityException::class.java) {
            cipher.decrypt("another-document", document.importedAtEpochMillis, encrypted)
        }
    }

    @Test
    fun modifiedCiphertextFailsAuthentication() {
        val document = sampleDocument()
        val encrypted = cipher.encrypt(document)
        val payload = Base64.decode(encrypted.removePrefix("v1:"), Base64.NO_WRAP)
        payload[payload.lastIndex] = (payload.last().toInt() xor 1).toByte()
        val tampered = "v1:" + Base64.encodeToString(payload, Base64.NO_WRAP)

        assertThrows(GeneralSecurityException::class.java) {
            cipher.decrypt(document.id, document.importedAtEpochMillis, tampered)
        }
    }

    private fun sampleDocument() = DocumentRecord(
        id = "document-cipher-test",
        title = "private-notes.md",
        mediaType = "text/markdown",
        sourceUri = "content://private-provider/document/secret",
        importedAtEpochMillis = 100,
        originalByteCount = 80,
        passages = listOf(
            DocumentPassage(
                ordinal = 0,
                text = "Sensitive imported document content",
                page = 7,
                semanticRole = "equation",
                latex = "x^2 + y^2 = z^2",
                sourceSelector = "word/document.xml:p[7]"
            )
        ),
        extractionState = "PARTIAL",
        extractionHandler = "android.pdf-text",
        extractionVersion = "3",
        sourceRevision = "c".repeat(64),
        extractionWarnings = listOf("A page could not be decoded.")
    )
}
