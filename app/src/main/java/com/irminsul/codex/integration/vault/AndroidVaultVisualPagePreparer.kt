package com.irminsul.codex.integration.vault

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultSourceLocation
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Independent hard limits for local page preparation. No network or provider calls occur here. */
data class VaultVisualPreparationBudget(
    val maxSourceBytes: Long,
    val maxPages: Int,
    val maxPixelsPerPage: Long,
    val maxDimension: Int,
    val maxEncodedBytesPerPage: Int,
    val jpegQuality: Int = 88,
    val maxElapsedMillis: Long = 20_000
) {
    init {
        require(maxSourceBytes > 0)
        require(maxPages > 0)
        require(maxPixelsPerPage > 0)
        require(maxDimension > 0)
        require(maxEncodedBytesPerPage > 0)
        require(jpegQuality in 40..100)
        require(maxElapsedMillis > 0)
    }
}

data class PreparedVaultVisualPage(
    val page: Int,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val bytes: ByteArray,
    val sourceRevision: String,
    val region: VaultSourceLocation?
)

enum class VaultVisualPreparationState { COMPLETE, PARTIAL, RESOURCE_LIMITED, UNSUPPORTED, INVALID, FAILED, CANCELLED }

data class VaultVisualPreparationResult(
    val state: VaultVisualPreparationState,
    val sourceRevision: String?,
    val pages: List<PreparedVaultVisualPage>,
    val warnings: List<String> = emptyList()
)

/**
 * Renders only requested PDF pages/image regions into bounded JPEG payloads.
 * It stages the original source privately, verifies its SHA-256 revision, and never uploads it.
 */
class AndroidVaultVisualPagePreparer(
    context: Context,
    private val resolver: ContentResolver = context.contentResolver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val tempDirectory = File(context.cacheDir, "vault-visual-pages").apply { mkdirs() }

    suspend fun prepare(
        attachment: VaultAttachment,
        expectedRevision: String?,
        targets: List<VaultVisualAnalysisTarget>,
        budget: VaultVisualPreparationBudget
    ): VaultVisualPreparationResult = withContext(dispatcher) {
        val startedAtNanos = System.nanoTime()
        if ((expectedRevision != null && expectedRevision.isBlank()) || targets.isEmpty() ||
            targets.distinct().size != targets.size || targets.size > budget.maxPages) {
            return@withContext result(VaultVisualPreparationState.INVALID, "Invalid source revision or page selection.")
        }
        val isPdf = attachment.mimeType.equals("application/pdf", true) ||
            attachment.displayName.endsWith(".pdf", true)
        val isImage = attachment.mimeType.startsWith("image/") ||
            attachment.displayName.substringAfterLast('.', "").lowercase() in
            setOf("png", "jpg", "jpeg", "bmp", "gif", "webp")
        if (!isPdf && !isImage) {
            return@withContext result(VaultVisualPreparationState.UNSUPPORTED, "Only PDF pages and raster images are supported.")
        }

        val staged = File.createTempFile("visual-source-", if (isPdf) ".pdf" else ".image", tempDirectory)
        try {
            val uri = Uri.parse(attachment.contentUri)
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            val input = resolver.openInputStream(uri)
                ?: return@withContext result(VaultVisualPreparationState.FAILED, "The selected source could not be opened.")
            input.use { source ->
                FileOutputStream(staged).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        checkElapsed(startedAtNanos, budget)
                        val count = source.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        if (count.toLong() > budget.maxSourceBytes - copied) {
                            return@withContext result(VaultVisualPreparationState.RESOURCE_LIMITED, "Source exceeds the local preparation byte budget.")
                        }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        copied += count
                    }
                }
            }
            checkElapsed(startedAtNanos, budget)
            val revision = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (expectedRevision != null && !revision.equals(expectedRevision.removePrefix("sha256:"), ignoreCase = true)) {
                return@withContext result(VaultVisualPreparationState.INVALID, "Source changed since consent was recorded.")
            }

            val pages = mutableListOf<PreparedVaultVisualPage>()
            val warnings = mutableListOf<String>()
            if (isPdf) {
                ParcelFileDescriptor.open(staged, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        for (target in targets) {
                            currentCoroutineContext().ensureActive()
                            checkElapsed(startedAtNanos, budget)
                            if (target.page > renderer.pageCount) {
                                warnings += "Page ${target.page} does not exist in the selected PDF."
                                continue
                            }
                            renderer.openPage(target.page - 1).use { page ->
                                val (width, height) = boundedDimensions(page.width, page.height, budget)
                                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                try {
                                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    checkElapsed(startedAtNanos, budget)
                                    val encoded = encodeTarget(bitmap, target.region, budget)
                                    checkElapsed(startedAtNanos, budget)
                                    pages += PreparedVaultVisualPage(target.page, "image/jpeg", encoded.first, encoded.second,
                                        encoded.third, "sha256:$revision", target.region)
                                } finally { bitmap.recycle() }
                            }
                        }
                    }
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(staged.absolutePath, bounds)
                checkElapsed(startedAtNanos, budget)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@withContext result(VaultVisualPreparationState.INVALID, "Image dimensions could not be read.")
                }
                val sample = sampleSize(bounds.outWidth, bounds.outHeight, budget)
                val bitmap = BitmapFactory.decodeFile(staged.absolutePath, BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }) ?: return@withContext result(VaultVisualPreparationState.FAILED, "Image decoding failed.")
                try {
                    checkElapsed(startedAtNanos, budget)
                    targets.forEach { target ->
                        currentCoroutineContext().ensureActive()
                        checkElapsed(startedAtNanos, budget)
                        if (target.page != 1) {
                            warnings += "Raster images contain only page 1."
                        } else {
                            val encoded = encodeTarget(bitmap, target.region, budget, bounds.outWidth, bounds.outHeight)
                            checkElapsed(startedAtNanos, budget)
                            pages += PreparedVaultVisualPage(1, "image/jpeg", encoded.first, encoded.second,
                                encoded.third, "sha256:$revision", target.region)
                        }
                    }
                } finally { bitmap.recycle() }
            }
            val state = when {
                pages.size == targets.size -> VaultVisualPreparationState.COMPLETE
                pages.isNotEmpty() -> VaultVisualPreparationState.PARTIAL
                else -> VaultVisualPreparationState.INVALID
            }
            VaultVisualPreparationResult(state, "sha256:$revision", pages, warnings)
        } catch (_: PreparationTimeLimitException) {
            result(VaultVisualPreparationState.RESOURCE_LIMITED, "Visual page preparation exceeded its elapsed-time budget.")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OutOfMemoryError) {
            result(VaultVisualPreparationState.RESOURCE_LIMITED, "Image preparation exceeded available memory.")
        } catch (error: Exception) {
            result(VaultVisualPreparationState.FAILED, error.message ?: "Visual page preparation failed.")
        } finally {
            staged.delete()
        }
    }


    private fun checkElapsed(startedAtNanos: Long, budget: VaultVisualPreparationBudget) {
        if ((System.nanoTime() - startedAtNanos) / 1_000_000L > budget.maxElapsedMillis) {
            throw PreparationTimeLimitException()
        }
    }

    private class PreparationTimeLimitException : Exception()

    private fun encodeTarget(
        source: Bitmap,
        region: VaultSourceLocation?,
        budget: VaultVisualPreparationBudget,
        originalWidth: Int = source.width,
        originalHeight: Int = source.height
    ): Triple<Int, Int, ByteArray> {
        val scaledRegion = region?.let { location ->
            val left = location.regionLeft ?: throw IllegalArgumentException("Region bounds are incomplete.")
            val top = location.regionTop ?: throw IllegalArgumentException("Region bounds are incomplete.")
            val right = location.regionRight ?: throw IllegalArgumentException("Region bounds are incomplete.")
            val bottom = location.regionBottom ?: throw IllegalArgumentException("Region bounds are incomplete.")
            require(location.coordinateSpace == "rendered-pixel" &&
                location.coordinateWidth == originalWidth && location.coordinateHeight == originalHeight) {
                "Region coordinates must match the source rendered-pixel dimensions."
            }
            Rect(
                (left.toLong() * source.width / originalWidth).toInt(),
                (top.toLong() * source.height / originalHeight).toInt(),
                (right.toLong() * source.width / originalWidth).toInt(),
                (bottom.toLong() * source.height / originalHeight).toInt()
            ).also { rect ->
                require(rect.left >= 0 && rect.top >= 0 && rect.right <= source.width &&
                    rect.bottom <= source.height && rect.width() > 0 && rect.height() > 0) {
                    "Selected region falls outside the rendered page."
                }
            }
        }
        val crop = if (scaledRegion == null) source else Bitmap.createBitmap(
            source, scaledRegion.left, scaledRegion.top, scaledRegion.width(), scaledRegion.height()
        )
        val needsRecycle = crop !== source
        try {
            val (width, height) = boundedDimensions(crop.width, crop.height, budget)
            val output = if (width == crop.width && height == crop.height) crop
                else Bitmap.createScaledBitmap(crop, width, height, true)
            val recycleOutput = output !== crop
            try {
                var quality = budget.jpegQuality
                var bytes: ByteArray
                do {
                    val stream = ByteArrayOutputStream()
                    check(output.compress(Bitmap.CompressFormat.JPEG, quality, stream)) {
                        "JPEG encoding failed."
                    }
                    bytes = stream.toByteArray()
                    quality -= 8
                } while (bytes.size > budget.maxEncodedBytesPerPage && quality >= 40)
                require(bytes.size <= budget.maxEncodedBytesPerPage) {
                    "Encoded page exceeds the per-page output budget."
                }
                return Triple(output.width, output.height, bytes)
            } finally { if (recycleOutput) output.recycle() }
        } finally { if (needsRecycle) crop.recycle() }
    }

    private fun boundedDimensions(
        sourceWidth: Int,
        sourceHeight: Int,
        budget: VaultVisualPreparationBudget
    ): Pair<Int, Int> {
        val pixelScale = sqrt(budget.maxPixelsPerPage.toDouble() / (sourceWidth.toDouble() * sourceHeight))
        val dimensionScale = min(budget.maxDimension.toDouble() / sourceWidth, budget.maxDimension.toDouble() / sourceHeight)
        val scale = min(1.0, min(pixelScale, dimensionScale))
        return max(1, (sourceWidth * scale).toInt()) to max(1, (sourceHeight * scale).toInt())
    }

    private fun sampleSize(width: Int, height: Int, budget: VaultVisualPreparationBudget): Int {
        var sample = 1
        while (true) {
            val w = width / (sample * 2)
            val h = height / (sample * 2)
            if (w <= 0 || h <= 0 || w.toLong() * h <= budget.maxPixelsPerPage &&
                max(w, h) <= budget.maxDimension) return sample
            sample *= 2
        }
    }

    private fun result(state: VaultVisualPreparationState, warning: String) =
        VaultVisualPreparationResult(state, null, emptyList(), listOf(warning))
}
