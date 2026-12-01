package com.irminsul.codex.domain.assistant

import java.net.URI

/** Provider-neutral configuration for the first OpenAI-compatible adapter. */
data class AssistantProviderConfiguration(
    val providerId: String = PROVIDER_ID,
    val endpoint: String,
    val model: String
) {
    fun validationError(): String? {
        if (providerId != PROVIDER_ID) return "Unsupported assistant provider."
        if (endpoint.isBlank() || endpoint.length > MAX_ENDPOINT_LENGTH) return "Enter a valid provider endpoint."
        val uri = try { URI(endpoint.trim()) } catch (_: Exception) { return "Enter a valid provider endpoint." }
        if (!uri.isAbsolute || !uri.scheme.equals("https", true) || uri.host.isNullOrBlank() ||
            uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null
        ) return "The provider endpoint must be an HTTPS URL without credentials, query, or fragment."
        if (model.isBlank() || model.length > MAX_MODEL_LENGTH || model.any { it.isISOControl() }) {
            return "Enter a valid model identifier."
        }
        return null
    }

    fun consentFingerprint(): String =
        listOf(providerId, endpoint.trim().trimEnd('/'), model.trim()).joinToString("|")

    companion object {
        const val PROVIDER_ID = "openai-compatible"
        const val DEFAULT_ENDPOINT = "https://api.openai.com/v1"
        const val MAX_ENDPOINT_LENGTH = 2048
        const val MAX_MODEL_LENGTH = 128
    }
}
