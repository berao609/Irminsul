package com.irminsul.codex.domain.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentSpecialistEligibilityPolicyTest {
    @Test
    fun orchestratorAndGeneralAgentAreRequiredAndEnabledByDefault() {
        listOf(AgentSpecialistKind.ORCHESTRATOR, AgentSpecialistKind.GENERAL).forEach { kind ->
            val manifest = manifest(kind)
            assertTrue(manifest.defaultEnabled)
            assertFalse(manifest.isUserToggleable)
            assertTrue(
                AgentSpecialistEligibilityPolicy.evaluate(
                    manifest,
                    AgentSpecialistPreference(manifest.id, false, 1),
                    AgentSpecialistAvailability.AVAILABLE
                ).eligible
            )
        }
    }

    @Test
    fun optionalSpecialistUsesDefaultUntilUserPreferenceExists() {
        val manifest = manifest(AgentSpecialistKind.SPECIALIST, defaultEnabled = false)
        assertFalse(
            AgentSpecialistEligibilityPolicy.evaluate(
                manifest, null, AgentSpecialistAvailability.AVAILABLE
            ).eligible
        )
        assertTrue(
            AgentSpecialistEligibilityPolicy.evaluate(
                manifest,
                AgentSpecialistPreference(manifest.id, true, 1),
                AgentSpecialistAvailability.AVAILABLE
            ).eligible
        )
    }

    @Test
    fun unavailableSpecialistIsNotEligibleEvenWhenEnabled() {
        val manifest = manifest(AgentSpecialistKind.SPECIALIST)
        val result = AgentSpecialistEligibilityPolicy.evaluate(
            manifest,
            AgentSpecialistPreference(manifest.id, true, 1),
            AgentSpecialistAvailability.CAPABILITY_UNVERIFIED
        )
        assertTrue(result.enabled)
        assertFalse(result.eligible)
    }

    @Test(expected = IllegalArgumentException::class)
    fun requiredBaselineCannotDefaultToDisabled() {
        manifest(AgentSpecialistKind.GENERAL, defaultEnabled = false)
    }

    @Test(expected = IllegalArgumentException::class)
    fun requiredBaselineCannotDependOnRemoteProvider() {
        AgentSpecialistManifest(
            id = "irminsul.general",
            name = "General Agent",
            description = "Baseline assistant",
            category = "core",
            version = 1,
            kind = AgentSpecialistKind.GENERAL,
            capabilities = setOf("general"),
            requiredProviderId = "gemini"
        )
    }

    private fun manifest(
        kind: AgentSpecialistKind,
        defaultEnabled: Boolean = true
    ) = AgentSpecialistManifest(
        id = when (kind) {
            AgentSpecialistKind.ORCHESTRATOR -> "irminsul.orchestrator"
            AgentSpecialistKind.GENERAL -> "irminsul.general"
            AgentSpecialistKind.SPECIALIST -> "irminsul.vision"
        },
        name = when (kind) {
            AgentSpecialistKind.ORCHESTRATOR -> "Orchestrator"
            AgentSpecialistKind.GENERAL -> "General Agent"
            AgentSpecialistKind.SPECIALIST -> "Vision Specialist"
        },
        description = "Built-in capability",
        category = "core",
        version = 1,
        kind = kind,
        capabilities = setOf("general"),
        defaultEnabled = defaultEnabled
    )
}
