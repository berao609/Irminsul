package com.irminsul.codex.domain.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VaultVisualAnalysisExecutorTest {
    private val source = VaultExtractionSource("doc", "equation.pdf", "application/pdf", "sha256:abc", 100)
    private val target = VaultVisualAnalysisTarget(1)
    private val consent = VaultVisualAnalysisConsent(
        "grant", "doc", "sha256:abc", "provider", "vision-model",
        "Transcribe the equation as LaTeX", listOf(target), 1_800_000_000_000
    )
    private val request = VaultVisualAnalysisRequest(
        source, VaultVisualAnalysisProfile.MATHEMATICAL_EQUATIONS, consent.task,
        listOf(target), "provider", "vision-model", 2000, consent
    )
    private val page = VaultVisualPagePayload(1, "image/jpeg", 10, 10, byteArrayOf(1, 2, 3), "sha256:abc")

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
                    pages: List<VaultVisualPagePayload>
                ): VaultVisualAnalysisTransportResult {
                    assertTrue(verified)
                    dispatched = true
                    return VaultVisualAnalysisTransportResult("v1", emptyList())
                }
            }, 2, 1024, 2048
        )
        assertTrue(executor.execute(request, listOf(page)) is VaultVisualAnalysisExecutionResult.Success)
        assertTrue(dispatched)
    }

    @Test fun invalidConsentPreventsProviderSideEffect() = runBlocking {
        var dispatched = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> false },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(request: VaultVisualAnalysisRequest, pages: List<VaultVisualPagePayload>): VaultVisualAnalysisTransportResult {
                    dispatched = true
                    return VaultVisualAnalysisTransportResult(null, emptyList())
                }
            }, 2, 1024, 2048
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
                override suspend fun analyze(request: VaultVisualAnalysisRequest, pages: List<VaultVisualPagePayload>) =
                    VaultVisualAnalysisTransportResult(null, emptyList())
            }, 2, 1024, 2048
        )
        val wrongRevision = page.copy(sourceRevision = "sha256:other")
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.TARGET_MISMATCH,
            (executor.execute(request, listOf(wrongRevision)) as VaultVisualAnalysisExecutionResult.Rejected).reason)
        assertFalse(checked)
    }

    @Test fun payloadBudgetsAreEnforcedBeforeConsentCheck() = runBlocking {
        var checked = false
        val executor = VaultVisualAnalysisExecutor(
            VaultVisualAnalysisConsentVerifier { _, _ -> checked = true; true },
            object : VaultVisualAnalysisTransport {
                override suspend fun analyze(request: VaultVisualAnalysisRequest, pages: List<VaultVisualPagePayload>) =
                    VaultVisualAnalysisTransportResult(null, emptyList())
            }, 2, 2, 2
        )
        assertEquals(VaultVisualAnalysisExecutionResult.Rejection.RESOURCE_LIMIT,
            (executor.execute(request, listOf(page)) as VaultVisualAnalysisExecutionResult.Rejected).reason)
        assertFalse(checked)
    }
}
