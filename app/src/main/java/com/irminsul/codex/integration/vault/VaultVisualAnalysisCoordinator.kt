package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.vault.InMemoryVaultVisualAnalysisConsentStore
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultVisualAnalysisConsent
import com.irminsul.codex.domain.vault.VaultVisualAnalysisPreparation
import com.irminsul.codex.domain.vault.VaultVisualAnalysisPagePreparation
import com.irminsul.codex.domain.vault.VaultVisualAnalysisService
import com.irminsul.codex.domain.vault.VaultVisualAnalysisExecutionResult
import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile
import com.irminsul.codex.domain.vault.VaultVisualAnalysisRequest
import com.irminsul.codex.domain.vault.VaultVisualAnalysisResult
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTarget
import com.irminsul.codex.domain.vault.VaultVisualAnalysisJobRecord
import com.irminsul.codex.domain.vault.VaultVisualAnalysisExecutor
import com.irminsul.codex.domain.vault.VaultVisualAnalysisCapabilityResolver
import com.irminsul.codex.domain.vault.VaultVisualPagePayload
import java.util.UUID

internal fun profileForTask(task: String): VaultVisualAnalysisProfile {
    val normalized = task.lowercase()
    val math = listOf("equation", "mathematical", "math", "latex", "formula").any { normalized.contains(it) }
    val handwriting = listOf("handwritten", "handwriting", "cursive").any { normalized.contains(it) }
    val chart = Regex("\\bcharts?\\b").containsMatchIn(normalized)
    val diagram = listOf("diagram", "flowchart", "schematic").any { normalized.contains(it) }
    return when {
        handwriting && math -> VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS
        math -> VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS
        handwriting -> VaultVisualAnalysisProfile.HANDWRITTEN_NOTES
        chart && diagram -> VaultVisualAnalysisProfile.CHARTS_AND_DIAGRAMS
        chart -> VaultVisualAnalysisProfile.CHARTS
        diagram -> VaultVisualAnalysisProfile.DIAGRAMS
        listOf("engineering drawing", "blueprint", "cad").any { normalized.contains(it) } ->
            VaultVisualAnalysisProfile.ENGINEERING_DRAWING
        listOf("screenshot layout", "table layout", "page layout").any { normalized.contains(it) } ->
            VaultVisualAnalysisProfile.VISUALLY_RICH_SCREENSHOT
        else -> VaultVisualAnalysisProfile.GENERAL_DOCUMENT
    }
}

/**
 * Coordinates local page preparation, explicit user confirmation, one-shot visual consent,
 * revision revalidation, capability negotiation, and the executor's sole remote dispatch path.
 */
class VaultVisualAnalysisCoordinator(
    private val pagePreparer: AndroidVaultVisualPagePreparer,
    private val settingsRepository: AssistantProviderSettingsRepository,
    private val credentialRepository: AssistantProviderCredentialRepository,
    private val consentStore: InMemoryVaultVisualAnalysisConsentStore,
    private val capabilityResolver: VaultVisualAnalysisCapabilityResolver,
    private val executor: VaultVisualAnalysisExecutor
) : VaultVisualAnalysisService {
    override fun supports(attachment: VaultAttachment): Boolean {
        val extension = attachment.displayName.substringAfterLast('.', "").lowercase()
        return attachment.mimeType.equals("application/pdf", true) ||
            extension == "pdf" ||
            attachment.mimeType.lowercase() in setOf(
                "image/png", "image/jpeg", "image/webp", "image/bmp", "image/gif"
            ) ||
            extension in setOf("png", "jpg", "jpeg", "bmp", "gif", "webp")
    }

    /** Local-only preparation. No provider request or consent grant is created here. */
    override suspend fun prepare(attachment: VaultAttachment, selectedPages: List<Int>): VaultVisualAnalysisPreparation {
        require(supports(attachment)) { "Only PDF pages and raster images support visual analysis." }
        val configuration = currentConfiguration()
        require(credentialRepository.hasApiKey(configuration.providerId)) {
            "The selected provider credential is unavailable. Configure it in Assistant settings."
        }
        val declaration = capabilityResolver.resolve(configuration.providerId, configuration.model)
            ?: throw IllegalStateException("The selected provider/model capability evidence is unavailable or expired.")
        require(selectedPages.isNotEmpty() && selectedPages.size <= MAX_SELECTED_PAGES && selectedPages == selectedPages.distinct().sorted()) {
            "Select one to three distinct PDF pages in ascending order."
        }
        val targets = selectedPages.map { VaultVisualAnalysisTarget(it) }
        val prepared = pagePreparer.prepare(
            attachment = attachment,
            expectedRevision = null,
            targets = targets,
            budget = preparationBudget()
        )
        require(prepared.state == VaultVisualPreparationState.COMPLETE &&
            prepared.pages.size == selectedPages.size && !prepared.sourceRevision.isNullOrBlank()
        ) {
            prepared.warnings.firstOrNull()
                ?: "The first page could not be prepared within the local visual-analysis limits."
        }
        val payloads = prepared.pages.map { page ->
            VaultVisualPagePayload(page = page.page, mimeType = page.mimeType, width = page.width,
                height = page.height, bytes = page.bytes, sourceRevision = page.sourceRevision)
        }
        require(declaration?.supports(
            configuration.providerId,
            configuration.model,
            com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.GENERAL_DOCUMENT,
            payloads,
            BuiltinVaultVisualAnalysisCapabilityResolver.MAX_OUTPUT_CHARACTERS,
            System.currentTimeMillis()
        ) == true) {
            "The selected provider/model capability evidence is unavailable or expired."
        }
        return VaultVisualAnalysisPreparation(
            sourceDocumentId = attachment.documentId,
            displayName = attachment.displayName,
            sourceRelativePath = attachment.relativePath,
            sourceContentUri = attachment.contentUri,
            sourceRevision = prepared.sourceRevision!!,
            providerId = configuration.providerId,
            modelId = configuration.model,
            destinationEndpoint = visualEndpoint(configuration),
            page = prepared.pages.first().page,
            mimeType = prepared.pages.first().mimeType,
            encodedImageBytes = prepared.pages.first().bytes.size,
            warnings = prepared.warnings,
            pages = prepared.pages.map { VaultVisualAnalysisPagePreparation(it.page, it.mimeType, it.bytes.size) }
        )
    }

    /**
     * Called only after the confirmation UI has disclosed the source, page, task, provider/model,
     * and outbound rendered-image size. The source is staged and hashed again before the grant is
     * issued, so a changed attachment cannot reuse the earlier confirmation.
     */
    override suspend fun analyze(
        attachment: VaultAttachment,
        preparation: VaultVisualAnalysisPreparation,
        task: String,
        onJobUpdate: suspend (VaultVisualAnalysisJobRecord) -> Unit
    ): VaultVisualAnalysisResult {
        require(task.isNotBlank())
        require(attachment.documentId == preparation.sourceDocumentId &&
            attachment.displayName == preparation.displayName &&
            attachment.relativePath == preparation.sourceRelativePath &&
            attachment.contentUri == preparation.sourceContentUri
        ) { "The selected attachment no longer matches the visual-analysis confirmation." }

        val configuration = currentConfiguration()
        require(configuration.providerId == preparation.providerId &&
            configuration.model == preparation.modelId &&
            visualEndpoint(configuration) == preparation.destinationEndpoint
        ) { "The provider or model changed after confirmation. Review the destination and try again." }
        require(credentialRepository.hasApiKey(configuration.providerId)) {
            "The selected provider credential is no longer available."
        }

        val disclosedPages = preparation.pages.ifEmpty {
            listOf(VaultVisualAnalysisPagePreparation(preparation.page, preparation.mimeType, preparation.encodedImageBytes))
        }
        require(disclosedPages.size <= MAX_SELECTED_PAGES &&
            disclosedPages.map { it.page } == disclosedPages.map { it.page }.distinct().sorted())
        val targets = disclosedPages.map { VaultVisualAnalysisTarget(it.page) }
        val prepared = pagePreparer.prepare(
            attachment = attachment,
            expectedRevision = preparation.sourceRevision,
            targets = targets,
            budget = preparationBudget()
        )
        require(prepared.state == VaultVisualPreparationState.COMPLETE &&
            prepared.pages.size == disclosedPages.size && prepared.pages.map { it.page } == disclosedPages.map { it.page } && prepared.sourceRevision == preparation.sourceRevision
        ) {
            prepared.warnings.firstOrNull()
                ?: "The source changed or could not be prepared. Review the attachment and confirm again."
        }

        require(prepared.pages.zip(disclosedPages).all { (page, disclosed) ->
            page.bytes.size == disclosed.encodedImageBytes && page.mimeType == disclosed.mimeType
        }) { "A rendered page changed after confirmation. Prepare and confirm the source again." }
        val source = VaultExtractionSource(
            documentId = attachment.documentId,
            displayName = attachment.displayName,
            mimeType = attachment.mimeType,
            revision = preparation.sourceRevision,
            sizeBytes = attachment.sizeBytes
        )
        val profile = profileForTask(task)
        val pages = prepared.pages.map { page ->
            VaultVisualPagePayload(page = page.page, mimeType = page.mimeType, width = page.width,
                height = page.height, bytes = page.bytes, sourceRevision = page.sourceRevision)
        }
        val declaration = capabilityResolver.resolve(configuration.providerId, configuration.model)
        require(declaration?.supports(
            configuration.providerId,
            configuration.model,
            profile,
            pages,
            BuiltinVaultVisualAnalysisCapabilityResolver.MAX_OUTPUT_CHARACTERS,
            System.currentTimeMillis()
        ) == true) {
            "The selected provider/model has no current evaluated capability evidence for $profile. No remote request was sent."
        }
        val issuedAt = System.currentTimeMillis()
        val consent = VaultVisualAnalysisConsent(
            consentId = UUID.randomUUID().toString(),
            sourceDocumentId = source.documentId,
            sourceRevision = source.revision,
            providerId = configuration.providerId,
            modelId = configuration.model,
            destinationEndpoint = preparation.destinationEndpoint,
            task = task,
            targets = targets,
            issuedAtEpochMillis = issuedAt
        )
        check(consentStore.authorize(consent)) {
            "The visual-analysis confirmation expired. Review and confirm again."
        }
        val request = VaultVisualAnalysisRequest(
            source = source,
            profile = profile,
            task = task,
            targets = targets,
            providerId = configuration.providerId,
            modelId = configuration.model,
            maxOutputCharacters = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_OUTPUT_CHARACTERS,
            consent = consent
        )
        return try {
            when (val result = executor.execute(request, pages) { progress ->
                onJobUpdate(
                    VaultVisualAnalysisJobRecord(
                        jobId = progress.jobId,
                        sourceDocumentId = source.documentId,
                        sourceDisplayName = source.displayName,
                        sourceRelativePath = attachment.relativePath,
                        sourceMimeType = attachment.mimeType,
                        sourceRevision = source.revision,
                        sourceSizeBytes = source.sizeBytes,
                        providerId = request.providerId,
                        modelId = request.modelId,
                        task = request.task,
                        consentId = consent.consentId,
                        destinationEndpoint = consent.destinationEndpoint,
                        consentIssuedAtEpochMillis = consent.issuedAtEpochMillis,
                        selectedPages = request.targets.map { it.page },
                        status = progress.status,
                        createdAtEpochMillis = consent.issuedAtEpochMillis,
                        updatedAtEpochMillis = progress.updatedAtEpochMillis.coerceAtLeast(consent.issuedAtEpochMillis),
                        errorCode = progress.errorCode
                    )
                )
            }) {
                is VaultVisualAnalysisExecutionResult.Success -> result.result
                is VaultVisualAnalysisExecutionResult.Rejected -> {
                    consentStore.revoke(consent.consentId)
                    throw IllegalStateException("Visual analysis was rejected: ${result.reason.name.lowercase().replace('_', ' ')}.")
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            consentStore.revoke(consent.consentId)
            throw cancelled
        } catch (error: Exception) {
            consentStore.revoke(consent.consentId)
            throw error
        }
    }


    /** Reattaches to a saved job. It performs status/result GET requests only. */
    override suspend fun resume(
        job: VaultVisualAnalysisJobRecord,
        onJobUpdate: suspend (VaultVisualAnalysisJobRecord) -> Unit
    ): VaultVisualAnalysisResult {
        val targets = job.selectedPages.map { VaultVisualAnalysisTarget(it) }
        val source = VaultExtractionSource(
            documentId = job.sourceDocumentId,
            displayName = job.sourceDisplayName,
            mimeType = job.sourceMimeType,
            revision = job.sourceRevision,
            sizeBytes = job.sourceSizeBytes
        )
        val consent = VaultVisualAnalysisConsent(
            consentId = job.consentId,
            sourceDocumentId = source.documentId,
            sourceRevision = source.revision,
            providerId = job.providerId,
            modelId = job.modelId,
            destinationEndpoint = job.destinationEndpoint,
            task = job.task,
            targets = targets,
            issuedAtEpochMillis = job.consentIssuedAtEpochMillis
        )
        val request = VaultVisualAnalysisRequest(
            source = source,
            profile = profileForTask(job.task),
            task = job.task,
            targets = targets,
            providerId = job.providerId,
            modelId = job.modelId,
            maxOutputCharacters = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_OUTPUT_CHARACTERS,
            consent = consent
        )
        return when (val result = executor.resume(request, job.jobId) { progress ->
            onJobUpdate(
                job.copy(
                    status = progress.status,
                    updatedAtEpochMillis = progress.updatedAtEpochMillis.coerceAtLeast(job.createdAtEpochMillis),
                    errorCode = progress.errorCode
                )
            )
        }) {
            is VaultVisualAnalysisExecutionResult.Success -> result.result
            is VaultVisualAnalysisExecutionResult.Rejected ->
                throw IllegalStateException("The saved visual-analysis result failed validation: ${result.reason.name.lowercase().replace('_', ' ')}.")
        }
    }

    private fun visualEndpoint(configuration: AssistantProviderConfiguration): String =
        configuration.endpoint.trimEnd('/') + "/chat/completions"

    private suspend fun currentConfiguration(): AssistantProviderConfiguration {
        val configuration = settingsRepository.loadConfiguration()
            ?: throw IllegalStateException("Configure an AI provider and model in Assistant settings first.")
        require(configuration.validationError() == null) {
            "The configured AI provider settings are invalid."
        }
        val gateway = AssistantProviderRegistry.get(BuiltinVaultVisualAnalysisCapabilityResolver.OPENROUTER_PROVIDER_ID)
        require(configuration.providerId == BuiltinVaultVisualAnalysisCapabilityResolver.OPENROUTER_PROVIDER_ID &&
            configuration.model in BuiltinVaultVisualAnalysisCapabilityResolver.VERIFIED_OPENROUTER_VISION_MODELS &&
            gateway != null &&
            configuration.endpoint.trimEnd('/') == gateway.defaultEndpoint.trimEnd('/')
        ) {
            "Visual analysis requires the OpenRouter gateway and an exact model in the verified visual capability allowlist."
        }
        return configuration
    }

    private fun preparationBudget() = VaultVisualPreparationBudget(
        maxSourceBytes = MAX_SOURCE_BYTES,
        maxPages = MAX_SELECTED_PAGES,
        maxPixelsPerPage = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_IMAGE_PIXELS,
        maxDimension = MAX_IMAGE_DIMENSION,
        maxEncodedBytesPerPage = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_IMAGE_BYTES.toInt()
    )

    companion object {
        const val MAX_SOURCE_BYTES = 32L * 1024 * 1024
        const val MAX_IMAGE_DIMENSION = 4096
        const val MAX_SELECTED_PAGES = 3
    }
}
