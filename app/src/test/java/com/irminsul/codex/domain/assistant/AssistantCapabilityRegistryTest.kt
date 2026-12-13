package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantCapabilityRegistryTest {
    private val handler = object : AssistantToolHandler {
        override fun validateCurrentState(arguments: StructuredData.ObjectValue) =
            AssistantToolStateValidation.Valid
        override fun execute(arguments: StructuredData.ObjectValue) =
            AssistantToolExecutionOutcome.Success("ok")
    }

    private fun manifest(
        id: String = "builtin.notes",
        version: String = "1",
        permissions: Set<AssistantCapabilityPermission> = setOf(AssistantCapabilityPermission.LOCAL_READ),
        origin: AssistantCapabilityOrigin = AssistantCapabilityOrigin.BUILT_IN,
        toolId: String = "notes.search"
    ) = AssistantCapabilityManifest(
        id = id,
        displayName = "Notes",
        version = version,
        origin = origin,
        tools = listOf(
            AssistantCapabilityTool(
                AssistantToolRegistration(
                    AssistantToolDefinition(
                        id = toolId,
                        description = "Search notes",
                        parameters = emptyList(),
                        risk = AssistantToolRisk.REVERSIBLE
                    ),
                    handler
                ),
                permissions
            )
        )
    )

    @Test
    fun capabilityIsNotAvailableWithoutExplicitGrant() {
        val registry = AssistantCapabilityRegistry(listOf(manifest()), emptyList())
        assertEquals(AssistantCapabilityAvailability.NOT_GRANTED, registry.status("builtin.notes")?.availability)
        assertTrue(registry.tools().definitions().isEmpty())
    }

    @Test
    fun onlyCapabilitiesWithCompleteVersionMatchedGrantsAreRegistered() {
        val capability = manifest()
        val grant = AssistantCapabilityGrant(
            capabilityId = capability.id,
            manifestVersion = capability.version,
            permissions = setOf(AssistantCapabilityPermission.LOCAL_READ)
        )
        val registry = AssistantCapabilityRegistry(listOf(capability), listOf(grant))
        assertEquals(AssistantCapabilityAvailability.ENABLED, registry.status(capability.id)?.availability)
        assertEquals(listOf("notes.search"), registry.tools().definitions().map { it.id })
    }

    @Test
    fun manifestUpgradeRequiresRenewedApproval() {
        val registry = AssistantCapabilityRegistry(
            listOf(manifest(version = "2")),
            listOf(AssistantCapabilityGrant("builtin.notes", "1", setOf(AssistantCapabilityPermission.LOCAL_READ)))
        )
        assertEquals(
            AssistantCapabilityAvailability.VERSION_REQUIRES_APPROVAL,
            registry.status("builtin.notes")?.availability
        )
        assertTrue(registry.tools().definitions().isEmpty())
    }

    @Test
    fun missingPermissionDisablesWholeCapability() {
        val capability = manifest(permissions = setOf(
            AssistantCapabilityPermission.LOCAL_READ,
            AssistantCapabilityPermission.SENSITIVE_CONTEXT
        ))
        val registry = AssistantCapabilityRegistry(
            listOf(capability),
            listOf(AssistantCapabilityGrant(
                capability.id,
                capability.version,
                setOf(AssistantCapabilityPermission.LOCAL_READ)
            ))
        )
        assertEquals(
            AssistantCapabilityAvailability.MISSING_PERMISSION,
            registry.status(capability.id)?.availability
        )
        assertEquals(setOf(AssistantCapabilityPermission.SENSITIVE_CONTEXT),
            registry.status(capability.id)?.missingPermissions)
        assertTrue(registry.tools().definitions().isEmpty())
    }

    @Test
    fun duplicateCapabilityIdsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            AssistantCapabilityRegistry(listOf(manifest(), manifest()), emptyList())
        }
    }

    @Test
    fun duplicateToolIdsAcrossEnabledCapabilitiesAreRejected() {
        val first = manifest(id = "builtin.notes")
        val second = manifest(id = "builtin.tasks")
        val grants = listOf(first, second).map {
            AssistantCapabilityGrant(it.id, it.version, setOf(AssistantCapabilityPermission.LOCAL_READ))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssistantCapabilityRegistry(listOf(first, second), grants)
        }
    }

    @Test
    fun mcpManifestMustUseReservedNamespace() {
        assertThrows(IllegalArgumentException::class.java) {
            manifest(id = "external.notes", origin = AssistantCapabilityOrigin.MCP_SERVER)
        }
    }

    @Test
    fun unknownGrantCannotCreateARegisteredCapability() {
        val registry = AssistantCapabilityRegistry(
            listOf(manifest()),
            listOf(AssistantCapabilityGrant("mcp.untrusted.server", "1",
                setOf(AssistantCapabilityPermission.NETWORK_ACCESS)))
        )
        assertFalse("mcp.untrusted.server" in registry.registeredCapabilityIds())
        assertNull(registry.status("mcp.untrusted.server"))
        assertTrue(registry.tools().definitions().isEmpty())
    }
}
