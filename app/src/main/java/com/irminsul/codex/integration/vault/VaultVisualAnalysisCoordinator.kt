package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.vault.InMemoryVaultVisualAnalysisConsentStore
import com.irminsul.codex.domain.vault.VaultAttachment
import com.irminsul.codex.domain.vault.VaultExtractionSource
import com.irminsul.codex.domain.vault.VaultVisualAnalysisConsent
import com.irminsul.codex.domain.vault.VaultVisualAnalysisExecutionResult
import com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile
import com.irminsul.codex.domain.vault.VaultVisualAnalysisRequest
import com.irminsul.codex.domain.vault.VaultVisualAnalysisResult
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTarget
import com.irminsul.codex.domain.vault.VaultVisualAnalysisExecutor
import com.irminsul.codex.domain.vault.VaultVisualPagePayload
import java.util.UUID

/** Safe metadata shown in the confirmation dialog. Image bytes are deliberately not retained. */
data class VaultVisualAnalysisPreparation(
    val sourceDocumentId: String,
    val displayName: String,
    val sourceRelativePath: String,
    val sourceContentUri: String,
    val sourceRevision: String,
    val providerId: String,
    val modelId: String,
    val destinationEndpoint: String,
    val page: Int,
    val mimeType: String,
    val encodedImageBytes: Int,
    val warnings: List<String>
)

/**
 * Coordinates local page preparation, explicit user confirmation, one-shot visual consent,
 * revision revalidation, capability negotiation, and the executor's sole remote dispatch path.
 */
class VaultVisualAnalysisCoordinator(
    private val pagePreparer: AndroidVaultVisualPagePreparer,
    private val settingsRepository: AssistantProviderSettingsRepository,
    private val credentialRepository: AssistantProviderCredentialRepository,
    private val consentStore: InMemoryVaultVisualAnalysisConsentStore,
    private val capabilityResolver: BuiltinVaultVisualAnalysisCapabilityResolver,
    private val executor: VaultVisualAnalysisExecutor
) {
    fun supports(attachment: VaultAttachment): Boolean {
        val extension = attachment.displayName.substringAfterLast('.', "").lowercase()
        return attachment.mimeType.equals("application/pdf", true) ||
            extension == "pdf" ||
            attachment.mimeType.lowercase() in setOf(
                "image/png", "image/jpeg", "image/webp", "image/bmp", "image/gif"
            ) ||
            extension in setOf("png", "jpg", "jpeg", "bmp", "gif", "webp")
    }

    /** Local-only preparation. No provider request or consent grant is created here. */
    suspend fun prepare(attachment: VaultAttachment): VaultVisualAnalysisPreparation {
        require(supports(attachment)) { "Only PDF pages and raster images support visual analysis." }
        val configuration = currentConfiguration()
        require(credentialRepository.hasApiKey(configuration.providerId)) {
            "The selected provider credential is unavailable. Configure it in Assistant settings."
        }
        val declaration = capabilityResolver.resolve(configuration.providerId, configuration.model)
            ?: throw IllegalStateException("The selected provider/model capability evidence is unavailable or expired.")
        val targets = listOf(VaultVisualAnalysisTarget(page = 1))
        val prepared = pagePreparer.prepare(
            attachment = attachment,
            expectedRevision = null,
            targets = targets,
            budget = preparationBudget()
        )
        require(prepared.state == VaultVisualPreparationState.COMPLETE &&
            prepared.pages.size == 1 && !prepared.sourceRevision.isNullOrBlank()
        ) {
            prepared.warnings.firstOrNull()
                ?: "The first page could not be prepared within the local visual-analysis limits."
        }
        val page = prepared.pages.single()
        val payload = com.irminsul.codex.domain.vault.VaultVisualPagePayload(
            page = page.page,
            mimeType = page.mimeType,
            width = page.width,
            height = page.height,
            bytes = page.bytes,
            sourceRevision = page.sourceRevision
        )
        require(declaration?.supports(
            configuration.providerId,
            configuration.model,
            com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.GENERAL_DOCUMENT,
            listOf(payload),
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
            page = page.page,
            mimeType = page.mimeType,
            encodedImageBytes = page.bytes.size,
            warnings = prepared.warnings
        )
    }

    /**
     * Called only after the confirmation UI has disclosed the source, page, task, provider/model,
     * and outbound rendered-image size. The source is staged and hashed again before the grant is
     * issued, so a changed attachment cannot reuse the earlier confirmation.
     */
    suspend fun analyze(
        attachment: VaultAttachment,
        preparation: VaultVisualAnalysisPreparation,
        task: String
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

        val target = VaultVisualAnalysisTarget(page = preparation.page)
        val prepared = pagePreparer.prepare(
            attachment = attachment,
            expectedRevision = preparation.sourceRevision,
            targets = listOf(target),
            budget = preparationBudget()
        )
        require(prepared.state == VaultVisualPreparationState.COMPLETE &&
            prepared.pages.size == 1 && prepared.sourceRevision == preparation.sourceRevision
        ) {
            prepared.warnings.firstOrNull()
                ?: "The source changed or could not be prepared. Review the attachment and confirm again."
        }

        val page = prepared.pages.single()
        require(page.bytes.size == preparation.encodedImageBytes) {
            "The rendered page changed after confirmation. Prepare and confirm the source again."
        }
        val source = VaultExtractionSource(
            documentId = attachment.documentId,
            displayName = attachment.displayName,
            mimeType = attachment.mimeType,
            revision = preparation.sourceRevision,
            sizeBytes = attachment.sizeBytes
        )
        val issuedAt = System.currentTimeMillis()
        val consent = VaultVisualAnalysisConsent(
            consentId = UUID.randomUUID().toString(),
            sourceDocumentId = source.documentId,
            sourceRevision = source.revision,
            providerId = configuration.providerId,
            modelId = configuration.model,
            destinationEndpoint = preparation.destinationEndpoint,
            task = task,
            targets = listOf(target),
            issuedAtEpochMillis = issuedAt
        )
        check(consentStore.authorize(consent)) {
            "The visual-analysis confirmation expired. Review and confirm again."
        }
        val request = VaultVisualAnalysisRequest(
            source = source,
            profile = VaultVisualAnalysisProfile.GENERAL_DOCUMENT,
            task = task,
            targets = listOf(target),
            providerId = configuration.providerId,
            modelId = configuration.model,
            maxOutputCharacters = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_OUTPUT_CHARACTERS,
            consent = consent
        )
        val pages = listOf(
            VaultVisualPagePayload(
                page = page.page,
                mimeType = page.mimeType,
                width = page.width,
                height = page.height,
                bytes = page.bytes,
                sourceRevision = page.sourceRevision
            )
        )
        return try {
            when (val result = executor.execute(request, pages)) {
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


    private fun visualEndpoint(configuration: AssistantProviderConfiguration): String =
        configuration.endpoint.trimEnd('/') + "/chat/completions"

    private suspend fun currentConfiguration(): AssistantProviderConfiguration {
        val configuration = settingsRepository.loadConfiguration()
            ?: throw IllegalStateException("Configure an AI provider and model in Assistant settings first.")
        require(configuration.validationError() == null) {
            "The configured AI provider settings are invalid."
        }
        val geminiProvider = AssistantProviderRegistry.get(BuiltinVaultVisualAnalysisCapabilityResolver.GEMINI_PROVIDER_ID)
        require(configuration.providerId == BuiltinVaultVisualAnalysisCapabilityResolver.GEMINI_PROVIDER_ID &&
            configuration.model == BuiltinVaultVisualAnalysisCapabilityResolver.GEMINI_VISION_MODEL_ID &&
            geminiProvider != null &&
            configuration.endpoint.trimEnd('/') == geminiProvider.defaultEndpoint.trimEnd('/')
        ) {
            "Visual analysis currently requires the official Gemini endpoint and verified Gemini 4 Hydrogen model. Custom endpoints and other models remain unavailable until separately verified."
        }
        return configuration
    }

    private fun preparationBudget() = VaultVisualPreparationBudget(
        maxSourceBytes = MAX_SOURCE_BYTES,
        maxPages = 1,
        maxPixelsPerPage = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_IMAGE_PIXELS,
        maxDimension = MAX_IMAGE_DIMENSION,
        maxEncodedBytesPerPage = BuiltinVaultVisualAnalysisCapabilityResolver.MAX_IMAGE_BYTES.toInt()
    )

    companion object {
        const val MAX_SOURCE_BYTES = 32L * 1024 * 1024
        const val MAX_IMAGE_DIMENSION = 4096
        const val TASK = "Describe visible content and broad layout. Transcribe legible text. Mention prominent visual elements only at a high level and clearly mark uncertainty. Do not reconstruct tables, charts, diagrams, equations, or infer missing details."
    }
}
