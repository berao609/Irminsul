package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VaultVisualAnalysisExecutorTest {
    private val source = VaultExtractionSource("doc", "equation.pdf", "application/pdf", "sha256:abc", 100)
    private val target = VaultVisualAnalysisTarget(1)
    private val consent = VaultVisualAnalysisConsent(
        "grant", "doc", "sha256:abc", "provider", "vision-model",
        "https://provider.example/v1", "Transcribe the equation as LaTeX", listOf(target), 1_800_000_000_000
    )
    private val request = VaultVisualAnalysisRequest(
        source, VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, consent.task,
        listOf(target), "provider", "vision-model", 2000, consent
    )
    private val page = VaultVisualPagePayload(1, "image/jpeg", 10, 10, byteArrayOf(1, 2, 3), "sha256:abc")


    private fun testDeclaration() = VaultVisualAnalysisModelDeclaration(
        providerId = "provider",
        modelId = "vision-model",
        capabilities = VaultVisualAnalysisCapabilities(
            supportsImages = true, supportsPdfPages = true,
            supportsMathematicalNotation = true, supportsLatexOutput = true,
            maxImageBytes = 1024, maxImagePixels = 1000,
            maxPagesPerRequest = 2, maxOutputCharacters = 2000
        ),
        evidence = "unit test declaration",
        verifiedAtEpochMillis = 1_700_000_000_000,
        expiresAtEpochMillis = 1_900_000_000_000,
        mathQualifications = mapOf(
            VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS to testQualification()
        )
    )


    private fun testQualification() = VaultMathRecognitionQualification(
        qualificationId = "provider/vision-model/MATHEMATICAL_EQUATIONS/"+ "c".repeat(64),
        providerId = "provider",
        modelId = "vision-model",
        modelVersion = "vision-model",
        profile = VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS,
        datasetId = "heldout-math",
        datasetVersion = "1.0.0",
        datasetSha256 = "a".repeat(64),
        evaluatorVersion = VaultMathRecognitionQualification.CURRENT_EVALUATOR_VERSION,
        sampleCount = 500,
        score = 0.99,
        requiredScore = 0.97,
        requiredSamples = 100,
        evaluatedAtEpochMillis = 1_700_000_000_000,
        expiresAtEpochMillis = 1_900_000_000_000,
        evaluationConfigSha256 = "b".repeat(64),
        evidenceSha256 = "c".repeat(64),
        categoryCounts = VaultMathRecognitionQualification.MATH_CONTENT_CATEGORIES.associateWith { 5 },
        categoryCoverageMet = true,
        qualified = true
    )

    @Test fun resumePollsExistingJobWithoutRecheckingConsentOrSubmittingAgain() = runBlocking {
        var consentChecked = false
        var resumedJobId: String? = null
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> consentChecked = true; false },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(
                    request: VaultVisualAnalysisRequest,
                    pages: List<VaultVisualPagePayload>,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ): VaultVisualAnalysisTransportResult = error("Resume must not submit a new job.")

                override suspend fun resume(
                    request: VaultVisualAnalysisRequest,
                    jobId: String,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ): VaultVisualAnalysisTransportResult {
                    resumedJobId = jobId
                    return VaultVisualAnalysisTransportResult(
                        "vision-model",
                        listOf(VaultExtractedBlock("text", "Recovered result", VaultSourceLocation(page = 1)))
                    )
                }
            },
            VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() },
            { 1_800_000_000_000 }, 2, 1024, 2048
        )

        val result = executor.resume(request, "123e4567-e89b-12d3-a456-426614174000")
            as VaultVisualAnalysisExecutionResult.Success

        assertEquals("123e4567-e89b-12d3-a456-426614174000", resumedJobId)
        assertFalse(consentChecked)
        assertEquals("Recovered result", result.result.blocks.single().text)
    }

    @Test fun transportIsCalledOnlyAfterOneShotConsentVerification() = runBlocking {
        var verified = false
        var dispatched = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { grant, current ->
                assertEquals(consent, grant)
                assertEquals(source, current)
                verified = true
                true
            },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(
                    request: VaultVisualAnalysisRequest,
                    pages: List<VaultVisualPagePayload>,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ): VaultVisualAnalysisTransportResult {
                    assertTrue(verified)
                    dispatched = true
                    return VaultVisualAnalysisTransportResult("vision-model", emptyList())
                }
            }, VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() }, { 1_800_000_000_000 }, 2, 1024, 2048
        )
        val result = executor.execute(request, listOf(page)) as VaultVisualAnalysisExecutionResult.Success
        assertEquals(VaultVisualAnalysisState.PARTIAL, result.result.state)
        assertTrue(result.result.warnings.isNotEmpty())
        assertTrue(dispatched)
    }

    @Test fun invalidConsentPreventsProviderSideEffect() = runBlocking {
        var dispatched = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> false },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(request: VaultVisualAnalysisRequest, pages: List<VaultVisualPagePayload>, onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit): VaultVisualAnalysisTransportResult {
                    dispatched = true
                    return VaultVisualAnalysisTransportResult(null, emptyList())
                }
            }, VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() }, { 1_800_000_000_000 }, 2, 1024, 2048
        )
        val result = executor.execute(request, listOf(page))
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.CONSENT_INVALID,
            (result as VaultVisualAnalysisExecutionResult.Rejected).reason)
        assertFalse(dispatched)
    }

    @Test fun mismatchedRevisionAndTargetsAreRejectedBeforeConsentCheck() = runBlocking {
        var checked = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> checked = true; true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(request: VaultVisualAnalysisRequest, pages: List<VaultVisualPagePayload>, onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit) =
                    VaultVisualAnalysisTransportResult(null, emptyList())
            }, VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() }, { 1_800_000_000_000 }, 2, 1024, 2048
        )
        val wrongRevision = page.copy(sourceRevision = "sha256:other")
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.TARGET_MISMATCH,
            (executor.execute(request, listOf(wrongRevision)) as VaultVisualAnalysisExecutionResult.Rejected).reason)
        assertFalse(checked)
    }


    @Test fun missingModelCapabilityBlocksDispatchBeforeConsentConsumption() = runBlocking {
        var consentChecked = false
        var dispatched = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> consentChecked = true; true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(request: VaultVisualAnalysisRequest, pages: List<VaultVisualPagePayload>, onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit): VaultVisualAnalysisTransportResult {
                    dispatched = true
                    return VaultVisualAnalysisTransportResult(null, emptyList())
                }
            },
            VaultVisualAnalysisCapabilityResolver { _, _ -> null },
            { 1_800_000_000_000 }, 2, 1024, 2048
        )
        val result = executor.execute(request, listOf(page)) as VaultVisualAnalysisExecutionResult.Rejected
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.CAPABILITY_UNAVAILABLE, result.reason)
        assertFalse(consentChecked)
        assertFalse(dispatched)
    }

    @Test fun payloadBudgetsAreEnforcedBeforeConsentCheck() = runBlocking {
        var checked = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> checked = true; true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(request: VaultVisualAnalysisRequest, pages: List<VaultVisualPagePayload>, onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit) =
                    VaultVisualAnalysisTransportResult(null, emptyList())
            }, VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() }, { 1_800_000_000_000 }, 2, 2, 2
        )
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.RESOURCE_LIMIT,
            (executor.execute(request, listOf(page)) as VaultVisualAnalysisExecutionResult.Rejected).reason)
        assertFalse(checked)
    }
    @Test fun providerOutputBeyondDeclaredBudgetIsRejected() = runBlocking {
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(
                    request: VaultVisualAnalysisRequest,
                    pages: List<VaultVisualPagePayload>,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ) = VaultVisualAnalysisTransportResult(
                    null,
                    listOf(VaultExtractedBlock("text", "x".repeat(2001), VaultSourceLocation(page = 1)))
                )
            },
            VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() },
            { 1_800_000_000_000 }, 2, 1024, 2048
        )
        val result = executor.execute(request, listOf(page)) as VaultVisualAnalysisExecutionResult.Rejected
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.RESOURCE_LIMIT, result.reason)
    }

    @Test fun providerBlocksMustRetainSelectedPageProvenance() = runBlocking {
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(
                    request: VaultVisualAnalysisRequest,
                    pages: List<VaultVisualPagePayload>,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ) = VaultVisualAnalysisTransportResult(
                    null,
                    listOf(VaultExtractedBlock("text", "equation", VaultSourceLocation(page = 2)))
                )
            },
            VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() },
            { 1_800_000_000_000 }, 2, 1024, 2048
        )
        val result = executor.execute(request, listOf(page)) as VaultVisualAnalysisExecutionResult.Rejected
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.TARGET_MISMATCH, result.reason)
    }

    @Test fun partialProviderResultIsNeverReportedAsComplete() = runBlocking {
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(
                    request: VaultVisualAnalysisRequest,
                    pages: List<VaultVisualPagePayload>,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ) = VaultVisualAnalysisTransportResult(
                    "vision-model",
                    listOf(VaultExtractedBlock("equation", "x = 1", VaultSourceLocation(page = 1))),
                    warnings = listOf("Some visual content was not resolved."),
                    state = VaultVisualAnalysisState.PARTIAL
                )
            },
            VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() },
            { 1_800_000_000_000 }, 2, 1024, 2048
        )
        val result = executor.execute(request, listOf(page)) as VaultVisualAnalysisExecutionResult.Success
        assertEquals(VaultVisualAnalysisState.PARTIAL, result.result.state)
    }


    @Test fun handwrittenMathRequiresExplicitHandwritingAndMathCapabilityBeforeConsent() = runBlocking {
        val handwrittenTask = "Recognize handwritten mathematical equations"
        val handwrittenConsent = consent.copy(task = handwrittenTask)
        val handwrittenRequest = request.copy(
            profile = VaultVisualAnalysisProfile.HANDWRITTEN_MATHEMATICS,
            task = handwrittenTask,
            consent = handwrittenConsent
        )
        val declaration = VaultVisualAnalysisModelDeclaration(
            providerId = "provider",
            modelId = "vision-model",
            capabilities = VaultVisualAnalysisCapabilities(
                supportsImages = true,
                supportsPdfPages = true,
                supportsMathematicalNotation = true,
                supportsLatexOutput = true,
                supportsHandwriting = false,
                supportsHandwrittenMathematics = false,
                maxImageBytes = 1024,
                maxImagePixels = 1000,
                maxPagesPerRequest = 2,
                maxOutputCharacters = 2000
            ),
            evidence = "generic vision only; handwriting not evaluated",
            verifiedAtEpochMillis = 1_700_000_000_000,
            expiresAtEpochMillis = 1_900_000_000_000
        )
        var consentChecked = false
        var dispatched = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> consentChecked = true; true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(
                    request: VaultVisualAnalysisRequest,
                    pages: List<VaultVisualPagePayload>,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ): VaultVisualAnalysisTransportResult {
                    dispatched = true
                    return VaultVisualAnalysisTransportResult(null, emptyList())
                }
            },
            VaultVisualAnalysisCapabilityResolver { _, _ -> declaration },
            { 1_800_000_000_000 },
            2,
            1024,
            2048
        )

        val result = executor.execute(handwrittenRequest, listOf(page)) as VaultVisualAnalysisExecutionResult.Rejected

        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.CAPABILITY_UNAVAILABLE, result.reason)
        assertFalse(consentChecked)
        assertFalse(dispatched)
    }


    @Test fun mathOutputFromDifferentProviderModelVersionIsRejectedAfterDispatch() = runBlocking {
        var dispatched = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(
                    request: VaultVisualAnalysisRequest,
                    pages: List<VaultVisualPagePayload>,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ): VaultVisualAnalysisTransportResult {
                    dispatched = true
                    return VaultVisualAnalysisTransportResult(
                        modelVersion = "unqualified-model-v2",
                        blocks = listOf(VaultExtractedBlock("equation", "x = 1", VaultSourceLocation(page = 1)))
                    )
                }
            },
            VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() },
            { 1_800_000_000_000 }, 2, 1024, 2048
        )

        val result = executor.execute(request, listOf(page)) as VaultVisualAnalysisExecutionResult.Rejected

        assertTrue(dispatched)
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.MODEL_VERSION_UNQUALIFIED, result.reason)
    }

    @Test fun resumedMathJobMustStillMatchItsQualifiedModelVersion() = runBlocking {
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> error("Resume does not consume consent.") },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(
                    request: VaultVisualAnalysisRequest,
                    pages: List<VaultVisualPagePayload>,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ) = error("Resume must not submit.")

                override suspend fun resume(
                    request: VaultVisualAnalysisRequest,
                    jobId: String,
                    onJobProgress: suspend (VaultVisualAnalysisJobProgress) -> Unit
                ) = VaultVisualAnalysisTransportResult(
                    modelVersion = "unqualified-v2",
                    blocks = listOf(VaultExtractedBlock("equation", "x = 1", VaultSourceLocation(page = 1)))
                )
            },
            VaultVisualAnalysisCapabilityResolver { _, _ -> testDeclaration() },
            { 1_800_000_000_000 }, 2, 1024, 2048
        )

        val result = executor.resume(request, "123e4567-e89b-12d3-a456-426614174000")
            as VaultVisualAnalysisExecutionResult.Rejected

        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.MODEL_VERSION_UNQUALIFIED, result.reason)
    }

}
