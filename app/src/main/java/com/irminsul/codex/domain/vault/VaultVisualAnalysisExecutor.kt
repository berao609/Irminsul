package com.irminsul.codex.domain.vault

/**
 * Bounded page payload passed to a provider adapter. Bytes are ephemeral and must never be
 * persisted in consent metadata, logs, or canonical vault storage.
 */
data class VaultVisualPagePayload(
    val page: Int,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val bytes: ByteArray,
    val sourceRevision: String
) {
    init {
        require(page >= 1)
        require(mimeType == "image/jpeg" || mimeType == "image/png" || mimeType == "image/webp")
        require(width > 0 && height > 0 && bytes.isNotEmpty() && sourceRevision.isNotBlank())
    }
}

data class VaultVisualAnalysisTransportResult(
    val modelVersion: String?,
    val blocks: List<VaultExtractedBlock>,
    val warnings: List<String> = emptyList(),
    val state: VaultVisualAnalysisState = VaultVisualAnalysisState.COMPLETE
) {
    init {
        require(state in setOf(
            VaultVisualAnalysisState.COMPLETE,
            VaultVisualAnalysisState.PARTIAL,
            VaultVisualAnalysisState.RESOURCE_LIMITED
        )) { "A successful transport result must describe a usable, non-failed result." }
    }
}

/** Integration-owned provider adapter. It must not persist page bytes or bypass the executor. */
interface VaultVisualAnalysisTransport {
    suspend fun analyze(
        request: VaultVisualAnalysisRequest,
        pages: List<VaultVisualPagePayload>,
        onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit = {}
    ): VaultVisualAnalysisTransportResult

    /** Reattaches to a server job by identifier. Implementations must only poll, never submit. */
    suspend fun resume(
        request: VaultVisualAnalysisRequest,
        jobId: String,
        onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit = {}
    ): VaultVisualAnalysisTransportResult = throw UnsupportedOperationException("This transport cannot resume accepted jobs.")
}

sealed interface VaultVisualAnalysisExecutionResult {
    data class Success(val result: VaultVisualAnalysisResult) : VaultVisualAnalysisExecutionResult
    data class Rejected(val reason: Rejection) : VaultVisualAnalysisExecutionResult
    enum class Rejection {
        CONSENT_INVALID, SOURCE_MISMATCH, TARGET_MISMATCH, RESOURCE_LIMIT, UNSUPPORTED, CAPABILITY_UNAVAILABLE, MODEL_VERSION_UNQUALIFIED
    }
}

/**
 * Sole domain dispatch boundary for remote visual analysis. Authorization is revalidated and
 * consumed immediately before calling the provider adapter. A failed or rejected authorization
 * never invokes the transport.
 */
class VaultVisualAnalysisExecutor(
    private val consentVerifier: VaultVisualAnalysisConsentVerifier,
    private val transport: VaultVisualAnalysisTransport,
    private val capabilityResolver: VaultVisualAnalysisCapabilityResolver,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxPages: Int,
    private val maxBytesPerPage: Int,
    private val maxTotalBytes: Long
) {
    init {
        require(maxPages > 0 && maxBytesPerPage > 0 && maxTotalBytes > 0)
    }

    /** Polls an already accepted job. It does not revalidate or consume consent again. */
    suspend fun resume(
        request: VaultVisualAnalysisRequest,
        jobId: String,
        onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit = {}
    ): VaultVisualAnalysisExecutionResult {
        require(jobId.isNotBlank())
        val qualification = if (
            request.profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ||
            request.profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS
        ) {
            val declaration = try {
                capabilityResolver.resolve(request.providerId, request.modelId)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val record = declaration?.mathQualifications?.get(request.profile)
            if (record == null || !record.isCurrentAt(clock()) ||
                record.providerId != request.providerId || record.modelId != request.modelId
            ) {
                return VaultVisualAnalysisExecutionResult.Rejected(
                    VaultVisualAnalysisExecutionResult.Rejection.CAPABILITY_UNAVAILABLE
                )
            }
            record
        } else null
        val response = transport.resume(request, jobId, onJobProgress)
        if (qualification != null && response.modelVersion != qualification.modelVersion) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.MODEL_VERSION_UNQUALIFIED
            )
        }
        val allowedPages = request.targets.mapTo(mutableSetOf()) { it.page }
        if (response.blocks.any { it.location?.page?.let(allowedPages::contains) != true }) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.TARGET_MISMATCH
            )
        }
        var remainingOutputCharacters = request.maxOutputCharacters
        var outputExceeded = false
        response.blocks.forEach { block ->
            (sequenceOf(block.text) + block.alternateRepresentations.values.asSequence()).forEach { part ->
                val length = part.length.toLong()
                if (length > remainingOutputCharacters) outputExceeded = true
                else if (!outputExceeded) remainingOutputCharacters -= length
            }
        }
        if (outputExceeded) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.RESOURCE_LIMIT
            )
        }
        return VaultVisualAnalysisExecutionResult.Success(
            VaultVisualAnalysisResult(
                source = request.source,
                profile = request.profile,
                providerId = request.providerId,
                modelId = request.modelId,
                modelVersion = response.modelVersion,
                state = response.state,
                blocks = response.blocks,
                warnings = response.warnings
            )
        )
    }

    suspend fun execute(
        request: VaultVisualAnalysisRequest,
        pages: List<VaultVisualPagePayload>,
        onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit = {}
    ): VaultVisualAnalysisExecutionResult {
        if (request.consent.sourceDocumentId != request.source.documentId ||
            request.consent.sourceRevision != request.source.revision) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.SOURCE_MISMATCH
            )
        }
        if (pages.isEmpty() || pages.size > maxPages ||
            pages.map { it.page }.distinct().size != pages.size ||
            pages.map { it.page }.toSet() != request.targets.map { it.page }.toSet() ||
            pages.any { it.sourceRevision != request.source.revision }) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.TARGET_MISMATCH
            )
        }
        val totalBytes = pages.sumOf { it.bytes.size.toLong() }
        if (pages.any { it.bytes.size > maxBytesPerPage } || totalBytes > maxTotalBytes) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.RESOURCE_LIMIT
            )
        }
        val declaration = try {
            capabilityResolver.resolve(request.providerId, request.modelId)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (declaration?.supports(
                request.providerId,
                request.modelId,
                request.profile,
                pages,
                request.maxOutputCharacters,
                clock()
            ) != true
        ) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.CAPABILITY_UNAVAILABLE
            )
        }

        val capabilities = request.profile
        if (request.maxOutputCharacters <= 0 || request.providerId.isBlank() || request.modelId.isBlank()) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.UNSUPPORTED
            )
        }

        val authorized = try {
            consentVerifier.isCurrent(request.consent, request.source)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (!authorized) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.CONSENT_INVALID
            )
        }

        // No suspending work or other side effect is allowed between successful verification
        // and the adapter invocation. The verifier consumes the one-shot grant.
        val response = transport.analyze(request, pages, onJobProgress)
        val allowedPages = request.targets.mapTo(mutableSetOf()) { it.page }
        if (response.blocks.any { block ->
                block.location?.page?.let(allowedPages::contains) != true
            }) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.TARGET_MISMATCH
            )
        }
        var remainingOutputCharacters = request.maxOutputCharacters
        var outputExceeded = false
        response.blocks.forEach { block ->
            val outputParts = sequenceOf(block.text) + block.alternateRepresentations.values.asSequence()
            outputParts.forEach { part ->
                val length = part.length.toLong()
                if (length > remainingOutputCharacters) {
                    outputExceeded = true
                } else if (!outputExceeded) {
                    remainingOutputCharacters -= length
                }
            }
        }
        if (outputExceeded) {
            return VaultVisualAnalysisExecutionResult.Rejected(
                VaultVisualAnalysisExecutionResult.Rejection.RESOURCE_LIMIT
            )
        }
        if (request.profile == VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS ||
            request.profile == VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS
        ) {
            val qualifiedVersion = declaration.qualifiedModelVersion(request.profile)
            if (qualifiedVersion == null || response.modelVersion != qualifiedVersion) {
                return VaultVisualAnalysisExecutionResult.Rejected(
                    VaultVisualAnalysisExecutionResult.Rejection.MODEL_VERSION_UNQUALIFIED
                )
            }
        }
        val emptyCompleteResponse = response.blocks.isEmpty() &&
            response.state == VaultVisualAnalysisState.COMPLETE
        return VaultVisualAnalysisExecutionResult.Success(
            VaultVisualAnalysisResult(
                source = request.source,
                profile = capabilities,
                providerId = request.providerId,
                modelId = request.modelId,
                modelVersion = response.modelVersion,
                state = if (emptyCompleteResponse) VaultVisualAnalysisState.PARTIAL else response.state,
                blocks = response.blocks,
                warnings = if (emptyCompleteResponse) {
                    response.warnings + "The provider returned no provenance-linked visual content."
                } else {
                    response.warnings
                }
            )
        )
    }
}
