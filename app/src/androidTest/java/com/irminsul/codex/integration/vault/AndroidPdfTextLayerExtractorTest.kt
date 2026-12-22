package com.irminsul.codex.integration.vault

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionState
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

@RunWith(AndroidJUnit4::class)
class AndroidPdfTextLayerExtractorTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test fun extractsSelectableEquationsWithExactPageAndUtf16OffsetProvenance() = runBlocking {
        val file = createPdf(
            listOf("Introduction", "E = mc^2"),
            listOf("Second page", "x^2 + y^2 = z^2")
        )
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(file, budget())
            assertEquals(VaultExtractionState.COMPLETE, result.state)
            val equations = result.blocks.filter { it.type == "pdf-equation-candidate" }
            assertEquals(2, equations.size)
            assertEquals(listOf(1, 2), equations.map { it.location?.page })
            assertEquals(listOf("E = mc^2", "x^2 + y^2 = z^2"), equations.map { it.text })
            assertEquals(setOf(1, 2), result.pagesWithText)

            PDDocument.load(file).use { document ->
                equations.forEach { block ->
                    val page = requireNotNull(block.location?.page)
                    val selector = requireNotNull(block.location?.selector)
                    val match = Regex("page-text-utf16:(\\d+)-(\\d+)").matchEntire(selector)
                    requireNotNull(match)
                    val start = match.groupValues[1].toInt()
                    val end = match.groupValues[2].toInt()
                    val stripper = PDFTextStripper().apply {
                        startPage = page
                        endPage = page
                        sortByPosition = true
                        suppressDuplicateOverlappingText = true
                    }
                    val exactPageText = stripper.getText(document)
                    assertEquals(block.text, exactPageText.substring(start, end))
                    assertTrue((block.location?.lineStart ?: 0L) > 0L)
                    assertTrue((block.location?.lineEnd ?: 0L) >= (block.location?.lineStart ?: 0L))
                }
            }
        } finally {
            file.delete()
        }
    }


    @Test fun blankSelectableTextPageRemainsUnclaimedForExistingOcrFallback() = runBlocking {
        val file = createPdf(listOf(" "))
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(file, budget())
            assertEquals(VaultExtractionState.COMPLETE, result.state)
            assertTrue(result.blocks.isEmpty())
            assertTrue(result.pagesWithText.isEmpty())
        } finally {
            file.delete()
        }
    }

    @Test fun pageLimitReturnsBoundedPartialTextAndDoesNotClaimLaterPages() = runBlocking {
        val file = createPdf(listOf("E = mc^2"), listOf("x^2 + y^2 = z^2"))
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(file, budget(maxPages = 1))
            assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
            assertTrue(result.blocks.isNotEmpty())
            assertEquals(setOf(1), result.pagesWithText)
            assertTrue(result.blocks.all { it.location?.page == 1 })
            assertTrue(result.warnings.any { it.contains("more pages", ignoreCase = true) })
        } finally {
            file.delete()
        }
    }

    @Test fun inputByteLimitRejectsPdfBeforeOpeningIt() = runBlocking {
        val file = createPdf(listOf("E = mc^2"))
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(
                file,
                budget(maxInputBytes = 1)
            )
            assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
            assertTrue(result.blocks.isEmpty())
            assertTrue(result.pagesWithText.isEmpty())
            assertTrue(result.warnings.any { it.contains("byte budget", ignoreCase = true) })
            assertEquals(0L, result.outputCharactersUsed)
        } finally {
            file.delete()
        }
    }

    @Test fun priorOutputConsumptionIsSubtractedFromPdfCharacterBudget() = runBlocking {
        val file = createPdf(listOf("E = mc^2"))
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(
                file,
                budget(maxOutputCharacters = 10),
                alreadyUsedOutputCharacters = 7
            )
            assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
            assertTrue(result.outputCharactersUsed <= 3L)
            assertTrue(result.warnings.any { it.contains("output-character budget", ignoreCase = true) })
        } finally {
            file.delete()
        }
    }

    @Test fun recordLimitPreservesEarlierBlocksAndMarksThePagePartial() = runBlocking {
        val file = createPdf(listOf("Introduction", "E = mc^2"))
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(
                file,
                budget(maxRecords = 1)
            )
            assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
            assertEquals(1, result.blocks.size)
            assertTrue(result.pagesWithText.contains(1))
            assertTrue(result.warnings.any { it.contains("record budget", ignoreCase = true) })
        } finally {
            file.delete()
        }
    }

    @Test fun cancelledExtractionPropagatesCancellationInsteadOfReturningPartialSuccess() = runBlocking {
        val file = createPdf(listOf("E = mc^2"))
        val cancelledJob = Job().apply { cancel() }
        var cancellationObserved = false
        try {
            withContext(cancelledJob) {
                AndroidPdfTextLayerExtractor(context).extract(file, budget())
            }
        } catch (_: CancellationException) {
            cancellationObserved = true
        } finally {
            file.delete()
        }
        assertTrue(cancellationObserved)
    }

    @Test fun outputCharacterLimitPreservesPartialBlocksAndReportsResourceLimit() = runBlocking {
        val file = createPdf(listOf("E = mc^2"))
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(
                file,
                budget(maxOutputCharacters = 4)
            )
            assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
            assertTrue(result.outputCharactersUsed <= 4L)
            assertTrue(result.warnings.any { it.contains("character budget", ignoreCase = true) })
        } finally {
            file.delete()
        }
    }


    @Test fun passwordProtectedPdfReturnsExplicitProtectedStateWithoutPartialText() = runBlocking {
        val file = createEncryptedPdf()
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(file, budget())
            assertEquals(VaultExtractionState.PASSWORD_PROTECTED, result.state)
            assertTrue(result.blocks.isEmpty())
            assertTrue(result.pagesWithText.isEmpty())
        } finally {
            file.delete()
        }
    }

    @Test fun malformedPdfPropagatesIoFailureInsteadOfClaimingCompleteExtraction() = runBlocking {
        val file = File.createTempFile("malformed-pdf-", ".pdf", context.cacheDir)
        file.writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2d, 0x31, 0x2e, 0x34))
        try {
            assertThrows(IOException::class.java) {
                runBlocking { AndroidPdfTextLayerExtractor(context).extract(file, budget()) }
            }
        } finally {
            file.delete()
        }
    }

    @Test fun zeroPageBudgetDoesNotOpenOrClaimAnyPage() = runBlocking {
        val file = createPdf(listOf("E = mc^2"))
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(file, budget(maxPages = 0))
            assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
            assertTrue(result.blocks.isEmpty())
            assertTrue(result.pagesWithText.isEmpty())
            assertTrue(result.warnings.any { it.contains("page budget", ignoreCase = true) })
        } finally {
            file.delete()
        }
    }

    @Test fun fullyConsumedSharedOutputBudgetReturnsNoAdditionalCharacters() = runBlocking {
        val file = createPdf(listOf("E = mc^2"))
        try {
            val result = AndroidPdfTextLayerExtractor(context).extract(
                file,
                budget(maxOutputCharacters = 20),
                alreadyUsedOutputCharacters = 20
            )
            assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
            assertTrue(result.blocks.isEmpty())
            assertTrue(result.pagesWithText.isEmpty())
            assertEquals(0L, result.outputCharactersUsed)
        } finally {
            file.delete()
        }
    }

    private fun budget(
        maxPages: Int = 10,
        maxOutputCharacters: Long = 10_000,
        maxInputBytes: Long = 1024 * 1024,
        maxRecords: Long = 100
    ) = VaultExtractionBudget(
        maxInputBytes = maxInputBytes,
        maxOutputCharacters = maxOutputCharacters,
        maxElapsedMillis = 30_000,
        maxRecords = maxRecords,
        maxPages = maxPages
    )


    private fun createEncryptedPdf(): File {
        val file = File.createTempFile("pdf-protected-", ".pdf", context.cacheDir)
        PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 12f)
                stream.newLineAtOffset(50f, 750f)
                stream.showText("E = mc^2")
                stream.endText()
            }
            val policy = StandardProtectionPolicy("owner-password", "user-password", AccessPermission())
            policy.encryptionKeyLength = 128
            document.protect(policy)
            document.save(file)
        }
        return file
    }

    private fun createPdf(vararg pageLines: List<String>): File {
        val file = File.createTempFile("pdf-text-layer-", ".pdf", context.cacheDir)
        PDDocument().use { document ->
            pageLines.forEach { lines ->
                val page = PDPage()
                document.addPage(page)
                PDPageContentStream(document, page).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 12f)
                    stream.newLineAtOffset(50f, 750f)
                    lines.forEachIndexed { index, line ->
                        if (index > 0) stream.newLineAtOffset(0f, -18f)
                        stream.showText(line)
                    }
                    stream.endText()
                }
            }
            document.save(file)
        }
        return file
    }
}
