package com.irminsul.codex.domain.assistant

enum class AssistantExecutionBlockReason {
    PROVIDER_NOT_CONFIGURED,
    INVALID_PROVIDER_CONFIGURATION,
    API_KEY_MISSING,
    CREDENTIAL_UNAVAILABLE,
    CONSENT_REQUIRED
}

sealed interface AssistantExecutionAuthorization {
    data object Allowed : AssistantExecutionAuthorization
    data class Blocked(val reason: AssistantExecutionBlockReason) : AssistantExecutionAuthorization
}

/** Re-check persisted configuration, credential availability, and consent per invocation. */
fun interface AssistantExecutionAuthorizer {
    suspend fun authorize(): AssistantExecutionAuthorization
}
