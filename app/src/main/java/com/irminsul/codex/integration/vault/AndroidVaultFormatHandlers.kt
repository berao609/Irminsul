package com.irminsul.codex.integration.vault

import android.content.Context
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionFormat
import com.irminsul.codex.domain.vault.VaultExtractionResult
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultFormatHandler
import com.irminsul.codex.domain.vault.VaultFormatHandlerRegistry
import com.irminsul.codex.domain.vault.BuiltinVaultFormatHandlers
import java.io.InputStream

/** Platform registry: pure Kotlin handlers plus Android-only PDF/image OCR adapters. */
object AndroidVaultFormatHandlers {
    fun registry(context: Context): VaultFormatHandlerRegistry {
        val ocr = AndroidOcrExtractionAdapter(context.applicationContext)
        val builtins = BuiltinVaultFormatHandlers.registry().handlers().filterNot {
            it.format == VaultExtractionFormat.DOCX || it.format == VaultExtractionFormat.PPTX
        }
        return VaultFormatHandlerRegistry(
            builtins + listOf(
                AndroidOpenXmlOfficeFormatHandler(context.applicationContext, VaultExtractionFormat.DOCX, ocr),
                AndroidOpenXmlOfficeFormatHandler(context.applicationContext, VaultExtractionFormat.PPTX, ocr),
                OcrHandler(ocr, VaultExtractionFormat.IMAGE),
                OcrHandler(ocr, VaultExtractionFormat.PDF)
            )
        )
    }

    private class OcrHandler(
        private val adapter: AndroidOcrExtractionAdapter,
        override val format: VaultExtractionFormat
    ) : VaultFormatHandler {
        override val id: String = if (format == VaultExtractionFormat.PDF) {
            "android.mlkit.pdf-ocr"
        } else {
            "android.mlkit.image-ocr"
        }
        override val version: String = if (format == VaultExtractionFormat.PDF) "4" else "2"

        override fun supports(displayName: String, mimeType: String?): Boolean =
            if (format == VaultExtractionFormat.PDF) {
                displayName.endsWith(".pdf", true) || mimeType == "application/pdf"
            } else {
                val extension = displayName.substringAfterLast('.', "").lowercase()
                extension in setOf("png", "jpg", "jpeg", "webp", "bmp", "gif") ||
                    mimeType in setOf("image/png", "image/jpeg", "image/webp", "image/bmp", "image/gif")
            }

        override suspend fun extract(
            source: VaultExtractionSource,
            input: InputStream,
            budget: VaultExtractionBudget
        ): VaultExtractionResult = adapter.extract(source, input, budget, id)
    }
}
