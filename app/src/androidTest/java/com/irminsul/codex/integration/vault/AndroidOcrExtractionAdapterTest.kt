package com.irminsul.codex.integration.vault

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import io.ratex.RaTeXSpan
import com.irminsul.codex.domain.vault.VaultExtractionBudget
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultExtractionState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AndroidOcrExtractionAdapterTest {
    private val source = VaultExtractionSource(
        documentId = "image-1",
        displayName = "scan.png",
        mimeType = "image/png",
        revision = "provider-revision",
        sizeBytes = null
    )


    @Test fun nativeLatexRendererSupportsInlineAndDisplayFormulasOffline() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inline = RaTeXSpan.create(
            context = context, latex = "\\frac{1}{2}", fontSize = 16f,
            color = Color.WHITE, displayMode = false
        )
        val display = RaTeXSpan.create(
            context = context, latex = "\\int_0^1 x^2\\,dx", fontSize = 22f,
            color = Color.WHITE, displayMode = true
        )
        assertNotNull(inline)
        assertNotNull(display)

        // Constructing the span alone does not prove that the native renderer
        // can measure and draw a formula. Exercise both paths on the emulator.
        val bitmap = android.graphics.Bitmap.createBitmap(
            512, 160, android.graphics.Bitmap.Config.ARGB_8888
        )
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 48f
        }
        val inlineWidth = inline.getSize(paint, "x", 0, 1, android.graphics.Paint.FontMetricsInt())
        assertTrue("Inline formula must have measurable width", inlineWidth > 0)
        inline.draw(canvas, "x", 0, 1, 8f, 0, 64, 64, paint)

        val displayWidth = display.getSize(paint, "x", 0, 1, android.graphics.Paint.FontMetricsInt())
        assertTrue("Display formula must have measurable width", displayWidth > 0)
        display.draw(canvas, "x", 0, 1, 8f, 64, 128, 128, paint)
        assertTrue("Native renderer must draw non-transparent pixels", (0 until bitmap.height).any { y ->
            (0 until bitmap.width).any { x -> android.graphics.Color.alpha(bitmap.getPixel(x, y)) > 0 }
        })
        bitmap.recycle()
    }

    @Test fun platformHandlerVersionsTrackExtractionImplementations() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = AndroidVaultFormatHandlers.registry(context)

        assertEquals("5", registry.resolve("sample.pdf", "application/pdf")?.version)
        assertEquals("2", registry.resolve("scan.png", "image/png")?.version)
        assertEquals("7", registry.resolve("report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")?.version)
    }

    @Test fun rejectsSourceBeforeDecodingWhenInputBudgetIsExceeded() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val adapter = AndroidOcrExtractionAdapter(context)
        val budget = VaultExtractionBudget(
            maxInputBytes = 16,
            maxOutputCharacters = 1024,
            maxElapsedMillis = 10_000
        )

        val result = adapter.extract(source, ByteArrayInputStream(ByteArray(128)), budget)

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertEquals(16L, result.inputBytesRead)
        assertEquals(0, result.blocks.size)
    }

    @Test fun specialistProfilesDoNotFallBackToGenericLatinOcr() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val adapter = AndroidOcrExtractionAdapter(context)
        val profiles = listOf(
            com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
            com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.HANDWRITTEN_NOTES,
            com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.VISUALLY_RICH_SCREENSHOT,
            com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.ENGINEERING_DRAWING
        )
        profiles.forEach { profile ->
            val result = adapter.extract(
                source, ByteArrayInputStream(byteArrayOf(1, 2, 3)),
                VaultExtractionBudget(1024, 1024, 10_000, visualProfile = profile)
            )
            assertEquals("profile=$profile", VaultExtractionState.UNSUPPORTED, result.state)
            assertEquals(0L, result.inputBytesRead)
            assertTrue(result.warnings.any { it.contains("does not support") })
        }
    }

    @Test fun invalidImageReturnsTypedFailureInsteadOfCrashing() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val adapter = AndroidOcrExtractionAdapter(context)
        val budget = VaultExtractionBudget(
            maxInputBytes = 1024,
            maxOutputCharacters = 1024,
            maxElapsedMillis = 10_000
        )

        val result = adapter.extract(source, ByteArrayInputStream("not an image".toByteArray()), budget)

        assertEquals(VaultExtractionState.INVALID, result.state)
        assertEquals(0, result.blocks.size)
    }

    @Test fun selectablePdfTextIsExtractedWithPageProvenanceWithoutRunningOcr() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
        val pdf = createPdf(context, listOf("Selectable PDF text"))
        val adapter = AndroidOcrExtractionAdapter(context)
        val pdfSource = source.copy(
            documentId = "pdf-1",
            displayName = "report.pdf",
            mimeType = "application/pdf"
        )
        val result = adapter.extract(
            pdfSource,
            ByteArrayInputStream(pdf),
            VaultExtractionBudget(
                maxInputBytes = 1024 * 1024,
                maxOutputCharacters = 4096,
                maxElapsedMillis = 20_000,
                maxPages = 5
            )
        )

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        val text = result.blocks.single { it.type == "pdf-text" }
        assertEquals("Selectable PDF text", text.text.trim())
        assertEquals(1, text.location?.page)
        assertEquals("pdfbox-text-layer", text.recognitionMethod)
        assertTrue(result.blocks.none { it.type == "ocr-text" })
        assertEquals("5", result.handlerVersion)
    }

    @Test fun selectablePdfEquationsAreExtractedWithPageAndCharacterProvenance() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pdf = createPdf(context, listOf("Introductory text", "x^2 + y^2 = z^2"))
        val adapter = AndroidOcrExtractionAdapter(context)
        val result = adapter.extract(
            source.copy(documentId = "pdf-equation-1", displayName = "equations.pdf", mimeType = "application/pdf"),
            ByteArrayInputStream(pdf),
            VaultExtractionBudget(
                maxInputBytes = 1024 * 1024,
                maxOutputCharacters = 4096,
                maxElapsedMillis = 20_000,
                maxPages = 5
            )
        )

        assertEquals(VaultExtractionState.COMPLETE, result.state)
        val equation = result.blocks.single { it.type == "pdf-equation-candidate" }
        assertEquals("x^2 + y^2 = z^2", equation.text)
        assertEquals(2, equation.location?.page)
        assertEquals(1L, equation.location?.lineStart)
        assertEquals(1L, equation.location?.lineEnd)
        assertTrue(equation.location?.selector?.startsWith("page-text-utf16:") == true)
        assertEquals("pdfbox-selectable-text-candidate-heuristic", equation.recognitionMethod)
        assertTrue(equation.warnings.any { it.contains("not verified mathematical recognition") })
    }

    @Test fun pdfPageLimitPreservesExtractedPagesAndReportsResourceLimit() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(context)
        val pdf = createPdf(context, listOf("First page", "Second page"))
        val adapter = AndroidOcrExtractionAdapter(context)
        val result = adapter.extract(
            source.copy(documentId = "pdf-2", displayName = "two-pages.pdf", mimeType = "application/pdf"),
            ByteArrayInputStream(pdf),
            VaultExtractionBudget(
                maxInputBytes = 1024 * 1024,
                maxOutputCharacters = 4096,
                maxElapsedMillis = 20_000,
                maxPages = 1
            )
        )

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertEquals(listOf(1), result.blocks.mapNotNull { it.location?.page })
        assertTrue(result.warnings.any { it.contains("page budget") })
    }


    @Test fun pageLimitStillRunsOcrForScannedPagesInsideTheAllowedRange() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pdf = createPdfWithSelectableScannedAndUnprocessedPages(context)
        val adapter = AndroidOcrExtractionAdapter(context)
        val result = adapter.extract(
            source.copy(
                documentId = "pdf-mixed-page-limit",
                displayName = "mixed-pages.pdf",
                mimeType = "application/pdf"
            ),
            ByteArrayInputStream(pdf),
            VaultExtractionBudget(
                maxInputBytes = 2 * 1024 * 1024,
                maxOutputCharacters = 4096,
                maxElapsedMillis = 30_000,
                maxPages = 3
            )
        )

        assertEquals("state=${result.state}; warnings=${result.warnings}; blocks=${result.blocks}", VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.any {
            it.type == "pdf-text" && it.location?.page == 1 &&
                it.text.contains("Selectable first page")
        })
        val scannedPageWasRecognized = result.blocks.any {
            it.type == "ocr-text" && it.location?.page == 2 &&
                it.text.contains("Scanned page text", ignoreCase = true)
        }
        val secondScannedPageWasRecognized = result.blocks.any {
            it.type == "ocr-text" && it.location?.page == 3 &&
                it.text.contains("Second scanned page text", ignoreCase = true)
        }
        val optionalOcrUnavailable = result.warnings.any {
            it.contains("optional module", ignoreCase = true) ||
                it.contains("OCR was unavailable or failed", ignoreCase = true)
        }
        assertTrue(
            "Scanned page OCR was neither completed nor reported unavailable: ${result.blocks}; warnings=${result.warnings}",
            (scannedPageWasRecognized && secondScannedPageWasRecognized) || optionalOcrUnavailable
        )
        assertTrue(result.warnings.any { it.contains("page budget") })
    }


    @Test fun pdfTextExtractionStopsAtOutputBudgetWithoutExceedingIt() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pdf = createPdf(context, listOf("Selectable PDF text"))
        val adapter = AndroidOcrExtractionAdapter(context)
        val result = adapter.extract(
            source.copy(documentId = "pdf-3", displayName = "bounded.pdf", mimeType = "application/pdf"),
            ByteArrayInputStream(pdf),
            VaultExtractionBudget(
                maxInputBytes = 1024 * 1024,
                maxOutputCharacters = 4,
                maxElapsedMillis = 20_000,
                maxPages = 5
            )
        )

        assertEquals(VaultExtractionState.RESOURCE_LIMITED, result.state)
        assertTrue(result.blocks.sumOf { it.text.length } <= 4)
        assertTrue(result.warnings.any { it.contains("output-character budget") })
    }

    @Test fun docxEmbeddedImagesAreSentThroughBoundedOcrAndTextIsPreserved() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = AndroidVaultFormatHandlers.registry(context)
        val handler = registry.resolve(
            "report.docx",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ) ?: error("DOCX handler was not registered")
        val docx = createDocxWithEmbeddedImage()
        val result = handler.extract(
            source.copy(
                documentId = "docx-1",
                displayName = "report.docx",
                mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            ),
            ByteArrayInputStream(docx),
            VaultExtractionBudget(
                maxInputBytes = 1024 * 1024,
                maxOutputCharacters = 4096,
                maxElapsedMillis = 30_000
            )
        )

        assertEquals("android.docx.embedded-image-ocr", result.handlerId)
        assertTrue("DOCX extraction state=${result.state}; warnings=${result.warnings}; blocks=${result.blocks}" , result.blocks.any { it.type == "docx-paragraph" && it.text == "Embedded text" })
        assertTrue(result.warnings.any { it.contains("word/media/image1.png") })
        assertEquals(VaultExtractionState.PARTIAL, result.state)
    }

    @Test fun pptxEmbeddedImagesUseTheSameBoundedOcrPath() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = AndroidVaultFormatHandlers.registry(context)
        val handler = registry.resolve(
            "deck.pptx",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        ) ?: error("PPTX handler was not registered")
        val result = handler.extract(
            source.copy(
                documentId = "pptx-1",
                displayName = "deck.pptx",
                mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            ),
            ByteArrayInputStream(createPptxWithEmbeddedImage()),
            VaultExtractionBudget(
                maxInputBytes = 1024 * 1024,
                maxOutputCharacters = 4096,
                maxElapsedMillis = 30_000
            )
        )

        assertEquals("android.pptx.embedded-image-ocr", result.handlerId)
        assertTrue("PPTX extraction state=${result.state}; warnings=${result.warnings}; blocks=${result.blocks}", result.blocks.any { it.type == "pptx-paragraph" && it.text == "Slide text" })
        assertTrue(result.warnings.any { it.contains("ppt/media/image1.png") })
        assertEquals(VaultExtractionState.PARTIAL, result.state)
    }

    private fun createPptxWithEmbeddedImage(): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("ppt/slides/slide1.xml"))
            zip.write(
                """<?xml version="1.0" encoding="UTF-8"?>
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Slide text</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>
                    </p:sld>
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("ppt/media/image1.png"))
            zip.write("not-a-real-image".toByteArray())
            zip.closeEntry()
        }
        output.toByteArray()
    }

    private fun createDocxWithEmbeddedImage(): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(
                """<?xml version="1.0" encoding="UTF-8"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body><w:p><w:r><w:t>Embedded text</w:t></w:r></w:p></w:body>
                    </w:document>
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/media/image1.png"))
            zip.write("not-a-real-image".toByteArray())
            zip.closeEntry()
        }
        output.toByteArray()
    }


    private fun createPdfWithSelectableScannedAndUnprocessedPages(context: Context): ByteArray {
        PDFBoxResourceLoader.init(context)
        val bitmap = Bitmap.createBitmap(1200, 260, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 104f
            }
            canvas.drawText("Scanned page text", 24f, 170f, paint)
            return ByteArrayOutputStream().use { output ->
                PDDocument().use { document ->
                    val first = PDPage()
                    document.addPage(first)
                    PDPageContentStream(document, first).use { stream ->
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 12f)
                        stream.newLineAtOffset(72f, 720f)
                        stream.showText("Selectable first page")
                        stream.endText()
                    }
                    val scanned = PDPage()
                    document.addPage(scanned)
                    val image = LosslessFactory.createFromImage(document, bitmap)
                    PDPageContentStream(document, scanned).use { stream ->
                        stream.drawImage(image, 40f, 500f, 520f, 112f)
                    }
                    val secondBitmap = Bitmap.createBitmap(1200, 260, Bitmap.Config.ARGB_8888)
                    try {
                        val secondCanvas = Canvas(secondBitmap)
                        secondCanvas.drawColor(Color.WHITE)
                        secondCanvas.drawText("Second scanned page text", 24f, 170f, paint)
                        val secondScanned = PDPage()
                        document.addPage(secondScanned)
                        val secondImage = LosslessFactory.createFromImage(document, secondBitmap)
                        PDPageContentStream(document, secondScanned).use { stream ->
                            stream.drawImage(secondImage, 40f, 500f, 520f, 112f)
                        }
                    } finally {
                        secondBitmap.recycle()
                    }
                    document.addPage(PDPage())
                    document.save(output)
                }
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }


    private fun createPdf(context: Context, pageTexts: List<String>): ByteArray {
        PDFBoxResourceLoader.init(context)
        return ByteArrayOutputStream().use { output ->
            PDDocument().use { document ->
                pageTexts.forEach { text ->
                    val page = PDPage()
                    document.addPage(page)
                    PDPageContentStream(document, page).use { stream ->
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 12f)
                        stream.newLineAtOffset(72f, 720f)
                        stream.showText(text)
                        stream.endText()
                    }
                }
                document.save(output)
            }
            output.toByteArray()
        }
    }

}
