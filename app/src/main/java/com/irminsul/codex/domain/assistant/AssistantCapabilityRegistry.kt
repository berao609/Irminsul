package com.irminsul.codex.domain.assistant

/**
 * Permission scopes are capability-level grants. They are separate from per-call
 * confirmation: a grant makes a capability available, while the dispatcher still
 * validates arguments, current state, action policy, and exact-call approval.
 */
enum class AssistantCapabilityPermission {
    LOCAL_READ,
    LOCAL_WRITE,
    SENSITIVE_CONTEXT,
    NETWORK_ACCESS,
    EXTERNAL_SIDE_EFFECT
}

enum class AssistantCapabilityOrigin {
    BUILT_IN,
    MCP_SERVER
}

data class AssistantCapabilityTool(
    val registration: AssistantToolRegistration,
    val requiredPermissions: Set<AssistantCapabilityPermission>
) {
    init {
        require(requiredPermissions.isNotEmpty()) {
            "Every capability tool must declare at least one permission."
        }
    }
}

/**
 * Immutable declaration supplied by a built-in module or an MCP adapter.
 * MCP declarations and descriptions are untrusted metadata, never executable policy.
 */
data class AssistantCapabilityManifest(
    val id: String,
    val displayName: String,
    val version: String,
    val origin: AssistantCapabilityOrigin,
    val tools: List<AssistantCapabilityTool>
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,127}"))) {
            "Invalid capability ID."
        }
        require(displayName.isNotBlank() && displayName.length <= 120) {
            "Capability display name is invalid."
        }
        require(version.matches(Regex("[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}"))) {
            "Capability version is invalid."
        }
        require(tools.isNotEmpty()) { "A capability must expose at least one tool." }
        require(tools.map { it.registration.definition.id }.distinct().size == tools.size) {
            "Tool IDs must be unique within a capability."
        }
        if (origin == AssistantCapabilityOrigin.MCP_SERVER) {
            require(id.startsWith("mcp.")) { "MCP capability IDs must use the mcp. namespace." }
            require(tools.all {
                AssistantCapabilityPermission.NETWORK_ACCESS in it.requiredPermissions &&
                    AssistantCapabilityPermission.EXTERNAL_SIDE_EFFECT in it.requiredPermissions &&
                    it.registration.definition.risk.requiresConfirmation
            }) {
                "MCP tools must require network and external-action grants plus per-call confirmation."
            }
        } else {
            require(id.startsWith("builtin.")) {
                "Built-in capability IDs must use the builtin. namespace."
            }
        }
    }
}

/** A grant is bound to one exact manifest version; upgrades require renewed approval. */
data class AssistantCapabilityGrant(
    val capabilityId: String,
    val manifestVersion: String,
    val permissions: Set<AssistantCapabilityPermission>
) {
    init {
        require(capabilityId.matches(Regex("[a-z][a-z0-9_.-]{1,127}"))) {
            "Invalid capability ID."
        }
        require(manifestVersion.matches(Regex("[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}"))) {
            "Invalid capability version."
        }
        require(permissions.isNotEmpty())
    }
}

enum class AssistantCapabilityAvailability {
    ENABLED,
    NOT_GRANTED,
    VERSION_REQUIRES_APPROVAL,
    MISSING_PERMISSION
}

data class AssistantCapabilityStatus(
    val capabilityId: String,
    val availability: AssistantCapabilityAvailability,
    val missingPermissions: Set<AssistantCapabilityPermission> = emptySet()
)

/**
 * Builds the only tool registry visible to the assistant from explicit capability
 * grants. Missing, revoked, or version-stale grants fail closed. The resulting tool
 * registry still relies on AssistantToolDispatcher for per-call security checks.
 */
class AssistantCapabilityRegistry(
    manifests: Iterable<AssistantCapabilityManifest>,
    grants: Iterable<AssistantCapabilityGrant>
) {
    private val grantsById: Map<String, AssistantCapabilityGrant>
    private val enabledToolRegistry: AssistantToolRegistry
    val statuses: List<AssistantCapabilityStatus>

    init {
        val manifestList = manifests.toList()
        require(manifestList.map { it.id }.distinct().size == manifestList.size) {
            "Capability IDs must be unique."
        }
        val grantList = grants.toList()
        require(grantList.map { it.capabilityId }.distinct().size == grantList.size) {
            "A capability can have only one active grant."
        }
        grantsById = grantList.associateBy { it.capabilityId }

        val activeRegistrations = mutableListOf<AssistantToolRegistration>()
        statuses = manifestList.sortedBy { it.id }.map { manifest ->
            val grant = grantsById[manifest.id]
            when {
                grant == null -> AssistantCapabilityStatus(
                    manifest.id,
                    AssistantCapabilityAvailability.NOT_GRANTED
                )
                grant.manifestVersion != manifest.version -> AssistantCapabilityStatus(
                    manifest.id,
                    AssistantCapabilityAvailability.VERSION_REQUIRES_APPROVAL
                )
                else -> {
                    val missing = manifest.tools
                        .flatMap { it.requiredPermissions }
                        .toSet() - grant.permissions
                    if (missing.isNotEmpty()) {
                        AssistantCapabilityStatus(
                            manifest.id,
                            AssistantCapabilityAvailability.MISSING_PERMISSION,
                            missing
                        )
                    } else {
                        activeRegistrations += manifest.tools.map { it.registration }
                        AssistantCapabilityStatus(
                            manifest.id,
                            AssistantCapabilityAvailability.ENABLED
                        )
                    }
                }
            }
        }
        enabledToolRegistry = AssistantToolRegistry(activeRegistrations)
    }

    fun tools(): AssistantToolRegistry = enabledToolRegistry

    fun status(capabilityId: String): AssistantCapabilityStatus? =
        statuses.firstOrNull { it.capabilityId == capabilityId }

    /** Unknown grants are intentionally ignored; they cannot register tools. */
    fun registeredCapabilityIds(): Set<String> = statuses
        .asSequence()
        .filter { it.availability == AssistantCapabilityAvailability.ENABLED }
        .mapTo(linkedSetOf()) { it.capabilityId }
}
