package com.irminsul.codex.domain.agent

/**
 * The orchestrator and baseline general agent are required application capabilities.
 * Optional specialists are the only entries that user preferences may disable.
 */
enum class AgentSpecialistKind {
    ORCHESTRATOR,
    GENERAL,
    SPECIALIST
}

enum class AgentSpecialistAvailability {
    AVAILABLE,
    MISSING_PROVIDER_CONFIGURATION,
    PROVIDER_UNAVAILABLE,
    CAPABILITY_UNVERIFIED,
    CAPABILITY_EXPIRED,
    MISSING_DEPENDENCY
}

/**
 * Versioned, app-owned metadata. User enablement is deliberately stored separately so
 * registry refreshes cannot overwrite a user's preference.
 */
data class AgentSpecialistManifest(
    val id: String,
    val name: String,
    val description: String,
    val category: String,
    val version: Int,
    val kind: AgentSpecialistKind,
    val capabilities: Set<String>,
    val requiredProviderId: String? = null,
    val requiredModelId: String? = null,
    val dependencies: Set<String> = emptySet(),
    val requiredDataClasses: Set<String> = emptySet(),
    val defaultEnabled: Boolean = true
) {
    val isRequired: Boolean get() = kind != AgentSpecialistKind.SPECIALIST
    val isUserToggleable: Boolean get() = !isRequired

    init {
        require(ID_PATTERN.matches(id)) { "Specialist ID must be a stable namespaced identifier." }
        require(name.isNotBlank() && name.length <= MAX_NAME_CHARS)
        require(description.isNotBlank() && description.length <= MAX_DESCRIPTION_CHARS)
        require(category.isNotBlank() && category.length <= MAX_CATEGORY_CHARS)
        require(version > 0)
        require(capabilities.isNotEmpty() && capabilities.all(::isSafeToken))
        require(dependencies.all { ID_PATTERN.matches(it) })
        require(requiredDataClasses.all(::isSafeToken))
        require(requiredProviderId == null || isSafeToken(requiredProviderId))
        require(requiredModelId == null || isSafeToken(requiredModelId))
        require(!isRequired || defaultEnabled) {
            "The orchestrator and general agent must be enabled by default."
        }
        require(!isRequired || requiredProviderId == null && requiredModelId == null) {
            "Required baseline capabilities cannot depend on optional provider configuration."
        }
    }

    companion object {
        const val MAX_NAME_CHARS = 80
        const val MAX_DESCRIPTION_CHARS = 500
        const val MAX_CATEGORY_CHARS = 48
        private val ID_PATTERN = Regex("[a-z][a-z0-9]*(\\.[a-z0-9]+)+")
        private val TOKEN_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")

        private fun isSafeToken(value: String): Boolean = TOKEN_PATTERN.matches(value)
    }
}

/** A persisted user preference, independent of manifest/catalogue versions. */
data class AgentSpecialistPreference(
    val specialistId: String,
    val enabled: Boolean,
    val updatedAtEpochMillis: Long
) {
    init {
        require(specialistId.isNotBlank())
        require(updatedAtEpochMillis >= 0)
    }
}

data class AgentSpecialistEligibility(
    val enabled: Boolean,
    val availability: AgentSpecialistAvailability
) {
    val eligible: Boolean get() = enabled && availability == AgentSpecialistAvailability.AVAILABLE
}

/**
 * Pure policy used by registry and dispatch boundaries. A stored false preference cannot
 * disable required baseline capabilities; optional entries require an explicit enabled
 * preference (or their manifest default when no preference has been saved).
 */
object AgentSpecialistEligibilityPolicy {
    fun evaluate(
        manifest: AgentSpecialistManifest,
        preference: AgentSpecialistPreference?,
        availability: AgentSpecialistAvailability
    ): AgentSpecialistEligibility {
        require(preference == null || preference.specialistId == manifest.id) {
            "Preference belongs to a different specialist."
        }
        val enabled = manifest.isRequired || (preference?.enabled ?: manifest.defaultEnabled)
        return AgentSpecialistEligibility(enabled = enabled, availability = availability)
    }
}
