package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantProviderModel
import com.irminsul.codex.domain.assistant.AssistantProviderModelCatalog
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderTransportKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Performs authenticated provider catalogue requests outside the presentation layer. */
class AssistantProviderModelCatalogImpl(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AssistantProviderModelCatalog {
    override suspend fun loadModels(
        providerId: String,
        endpoint: String,
        apiKey: String
    ): List<AssistantProviderModel> = withContext(ioDispatcher) {
        val descriptor = requireNotNull(AssistantProviderRegistry.get(providerId)) {
            "Unsupported assistant provider."
        }
        val base = endpoint.trim().trimEnd('/')
        val url = when (descriptor.transportKind) {
            AssistantProviderTransportKind.ANTHROPIC_NATIVE -> "$base/models?limit=1000"
            AssistantProviderTransportKind.OPENAI_COMPATIBLE -> "$base/models"
        }
        val builder = Request.Builder().url(url).get()
        when (descriptor.transportKind) {
            AssistantProviderTransportKind.ANTHROPIC_NATIVE -> builder
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
            AssistantProviderTransportKind.OPENAI_COMPATIBLE -> builder
                .header("Authorization", "Bearer $apiKey")
        }
        httpClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    when (response.code) {
                        401, 403 -> "The API key was rejected. Check the key and provider."
                        404 -> "This provider does not expose a model list at this endpoint. You can enter a model ID manually."
                        else -> "Model lookup failed (HTTP ${response.code}). Check the provider and endpoint."
                    }
                )
            }
            val root = JSONObject(response.body?.string().orEmpty())
            val data = root.optJSONArray("data")
                ?: root.optJSONArray("models")
                ?: throw IllegalStateException("The provider returned an unrecognized model catalogue.")
            buildList {
                for (index in 0 until data.length()) {
                    val item = data.optJSONObject(index) ?: continue
                    val id = item.optString("id").takeIf { it.isNotBlank() }
                        ?: item.optString("name").takeIf { it.isNotBlank() }
                        ?: continue
                    val name = item.optString("display_name").takeIf { it.isNotBlank() }
                        ?: item.optString("name").takeIf { it.isNotBlank() && it != id }
                        ?: id
                    add(AssistantProviderModel(id, name))
                }
            }.distinctBy { it.id }.sortedBy { it.displayName.lowercase() }
        }
    }
}
