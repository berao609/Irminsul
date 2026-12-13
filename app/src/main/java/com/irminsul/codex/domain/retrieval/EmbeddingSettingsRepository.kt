package com.irminsul.codex.domain.retrieval

/** Non-secret presentation snapshot for the explicit embedding-consent controls. */
data class EmbeddingSettingsSnapshot(
    val endpoint: String,
    val modelId: String,
    val consented: Boolean,
    val hasApiKey: Boolean
)

/** Presentation depends on this domain contract, never on the Android credential store. */
interface EmbeddingSettingsRepository {
    suspend fun load(): EmbeddingSettingsSnapshot
    suspend fun save(
        endpoint: String,
        modelId: String,
        apiKey: String,
        consented: Boolean
    ): EmbeddingSettingsSnapshot
    suspend fun revokeConsent()
    suspend fun clearApiKey()
}
