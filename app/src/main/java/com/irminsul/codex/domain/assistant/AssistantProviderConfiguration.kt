package com.irminsul.codex.domain.assistant

import java.security.MessageDigest

/** Provider-neutral configuration for the first OpenAI-compatible adapter. */
data class AssistantProviderConfiguration(
    val providerId: String = PROVIDER_ID,
    val endpoint: String,
    val model: String
) {
    fun validationError(): String? {
        if (AssistantProviderRegistry.get(providerId) == null) return "Unsupported assistant provider."
        if (endpoint.isBlank() || endpoint.length > MAX_ENDPOINT_LENGTH) return "Enter a valid provider endpoint."
        if (!HTTPS_ENDPOINT_PATTERN.matches(endpoint.trim())) {
            return "The provider endpoint must be an HTTPS URL without credentials, query, or fragment."
        }
        if (model.isBlank() || model.length > MAX_MODEL_LENGTH || model.any { it.isISOControl() }) {
            return "Enter a valid model identifier."
        }
        return null
    }

    fun consentFingerprint(): String =
        listOf(providerId, endpoint.trim().trimEnd('/'), model.trim()).joinToString("|")

    /** Stable non-secret identity for binding durable executions to the exact provider setup. */
    fun configurationFingerprintSha256(): String {
        val canonical = listOf(providerId.trim(), endpoint.trim().trimEnd('/'), model.trim())
            .joinToString("\\u0000")
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val PROVIDER_ID = "openai-compatible"
        const val DEFAULT_ENDPOINT = "https://api.openai.com/v1"
        const val MAX_ENDPOINT_LENGTH = 2048
        const val MAX_MODEL_LENGTH = 128
        private val HTTPS_ENDPOINT_PATTERN = Regex(
            """^https://[A-Za-z0-9.-]+(?::[0-9]{1,5})?(?:/[A-Za-z0-9._~!&'()*+,;=:@%/-]*)?$""",
            RegexOption.IGNORE_CASE
        )
    }
}
