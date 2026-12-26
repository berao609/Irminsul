package com.irminsul.codex.domain.retrieval

/** Non-secret presentation snapshot for the explicit embedding-consent controls. */
data class EmbeddingSettingsSnapshot(
    val endpoint: String,
    val modelId: String,
    val consented: Boolean,
    val hasApiKey: Boolean
)

data class SemanticIndexUsage(val encryptedBytes: Long = 0, val activeSnapshots: Int = 0, val stagedSnapshots: Int = 0)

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
    suspend fun semanticIndexUsage(): SemanticIndexUsage = SemanticIndexUsage()
    suspend fun clearSemanticIndex() = Unit
}
