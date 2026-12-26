package com.irminsul.codex.integration.retrieval

import android.content.Context
import com.irminsul.codex.domain.retrieval.EmbeddingSettingsRepository
import com.irminsul.codex.domain.retrieval.EmbeddingSettingsSnapshot
import com.irminsul.codex.domain.retrieval.SemanticIndexUsage
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Explicit opt-in settings for semantic embeddings. Endpoint/model metadata is
 * local preference data; the API key is encrypted by Android Keystore separately.
 */
class AndroidEmbeddingSettingsStore(
    context: Context,
    private val clearDerivedIndex: suspend () -> Unit = {},
    private val readIndexUsage: suspend () -> SemanticIndexUsage = { SemanticIndexUsage() },
    private val accessLock: Mutex = Mutex()
) : EmbeddingSettingsRepository {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val credentials = AssistantProviderCredentialStore(appContext)

    override suspend fun load(): EmbeddingSettingsSnapshot = withContext(Dispatchers.IO) {
        accessLock.withLock {
        EmbeddingSettingsSnapshot(
            endpoint = preferences.getString(KEY_ENDPOINT, DEFAULT_ENDPOINT).orEmpty(),
            modelId = preferences.getString(KEY_MODEL, DEFAULT_MODEL).orEmpty(),
            consented = preferences.getBoolean(KEY_CONSENT, false),
            hasApiKey = !credentials.getApiKey(CREDENTIAL_ID).isNullOrBlank()
        )
        }
    }

    override suspend fun save(
        endpoint: String,
        modelId: String,
        apiKey: String,
        consented: Boolean
    ): EmbeddingSettingsSnapshot = withContext(Dispatchers.IO) {
        accessLock.withLock {
        val normalizedEndpoint = validateEndpoint(endpoint)
        val normalizedModel = modelId.trim()
        require(normalizedModel.matches(Regex("[A-Za-z0-9][A-Za-z0-9._:/-]{0,127}"))) {
            "Enter a valid embedding model ID."
        }
        val existingEndpoint = preferences.getString(KEY_ENDPOINT, DEFAULT_ENDPOINT).orEmpty()
        val existingModel = preferences.getString(KEY_MODEL, DEFAULT_MODEL).orEmpty()
        val existingKey = credentials.getApiKey(CREDENTIAL_ID)
        if (apiKey.isNotBlank()) {
            require(apiKey.length <= 8_192 && apiKey.none(Char::isISOControl)) {
                "The embedding API key is invalid."
            }
        }
        val embeddingIdentityChanged =
            existingEndpoint != normalizedEndpoint ||
                existingModel != normalizedModel ||
                (apiKey.isNotBlank() && apiKey != existingKey)
        if (embeddingIdentityChanged) {
            // Stop new requests before deleting vectors associated with the old
            // provider/model/credential. If purge fails, consent remains revoked.
            check(preferences.edit().putBoolean(KEY_CONSENT, false).commit()) {
                "Semantic embedding consent could not be suspended while settings changed."
            }
            clearDerivedIndex()
        }
        if (apiKey.isNotBlank() && apiKey != existingKey) {
            credentials.saveApiKey(CREDENTIAL_ID, apiKey)
        }
        val hasKey = !credentials.getApiKey(CREDENTIAL_ID).isNullOrBlank()
        require(!consented || hasKey) {
            "Add an embedding API key before enabling semantic indexing."
        }
        check(preferences.edit()
            .putString(KEY_ENDPOINT, normalizedEndpoint)
            .putString(KEY_MODEL, normalizedModel)
            .putBoolean(KEY_CONSENT, consented)
            .commit()) { "Embedding settings could not be saved." }
        if (!consented && !embeddingIdentityChanged) clearDerivedIndex()
        EmbeddingSettingsSnapshot(normalizedEndpoint, normalizedModel, consented, hasKey)
        }
    }

    override suspend fun revokeConsent() = withContext(Dispatchers.IO) {
        accessLock.withLock {
        check(preferences.edit().putBoolean(KEY_CONSENT, false).commit()) {
            "Semantic embedding consent could not be revoked."
        }
        clearDerivedIndex()
        }
    }

    override suspend fun clearApiKey() = withContext(Dispatchers.IO) {
        accessLock.withLock {
        // Revoke first so a credential-store failure cannot leave semantic requests authorized.
        check(preferences.edit().putBoolean(KEY_CONSENT, false).commit()) {
            "Semantic embedding consent could not be revoked."
        }
        clearDerivedIndex()
        credentials.clearApiKey(CREDENTIAL_ID)
        }
    }

    override suspend fun semanticIndexUsage(): SemanticIndexUsage = readIndexUsage()

    override suspend fun clearSemanticIndex() = withContext(Dispatchers.IO) {
        accessLock.withLock { clearDerivedIndex() }
    }

    suspend fun configuration(): EmbeddingEndpointConfiguration? = withContext(Dispatchers.IO) {
        if (!preferences.getBoolean(KEY_CONSENT, false)) return@withContext null
        val endpoint = preferences.getString(KEY_ENDPOINT, null) ?: return@withContext null
        val model = preferences.getString(KEY_MODEL, null) ?: return@withContext null
        val key = credentials.getApiKey(CREDENTIAL_ID) ?: return@withContext null
        runCatching { EmbeddingEndpointConfiguration(endpoint, model, key) }.getOrNull()
    }

    private fun validateEndpoint(raw: String): String {
        val normalized = raw.trim().trimEnd('/')
        require(normalized.length <= 2_048)
        val url = normalized.toHttpUrl()
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
            url.query == null && url.fragment == null) {
            "Embedding endpoint must be an HTTPS base URL without credentials, query, or fragment."
        }
        require(url.encodedPathSegments.none { it == ".." || it.equals("%2e%2e", true) }) {
            "Embedding endpoint path is invalid."
        }
        return normalized
    }

    private companion object {
        const val PREFERENCES_NAME = "irminsul_semantic_embedding_settings"
        const val KEY_ENDPOINT = "endpoint"
        const val KEY_MODEL = "model"
        const val KEY_CONSENT = "consent"
        const val CREDENTIAL_ID = "semantic-embedding"
        const val DEFAULT_ENDPOINT = "https://api.openai.com/v1"
        const val DEFAULT_MODEL = "text-embedding-3-small"
    }
}
