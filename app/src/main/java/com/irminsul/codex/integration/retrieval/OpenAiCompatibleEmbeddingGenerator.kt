package com.irminsul.codex.integration.retrieval

import com.irminsul.codex.domain.retrieval.EmbeddingGenerator
import com.irminsul.codex.domain.retrieval.EmbeddingVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runtime-supplied OpenAI-compatible embedding configuration. Secrets are never persisted here. */
data class EmbeddingEndpointConfiguration(
    val endpoint: String,
    val modelId: String,
    val apiKey: String
) {
    init {
        require(endpoint.startsWith("https://") && endpoint.length <= 2048)
        require(modelId.isNotBlank() && modelId.length <= 128)
        require(apiKey.isNotBlank() && apiKey.length <= 8192 && apiKey.none(Char::isISOControl))
    }

    /** Prevents vectors from different endpoints/models sharing one index namespace. */
    val indexModelId: String
        get() {
            val bytes = java.security.MessageDigest.getInstance("SHA-256")
                .digest("$endpoint|$modelId".toByteArray(Charsets.UTF_8))
            return "embedding-" + bytes.joinToString("") { "%02x".format(it) }
        }
}

/**
 * OpenAI-compatible /embeddings adapter. The caller must obtain configuration only
 * after explicit embedding consent; this adapter never reads app settings or secrets.
 */
class OpenAiCompatibleEmbeddingGenerator(
    private val configuration: suspend () -> EmbeddingEndpointConfiguration?,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : EmbeddingGenerator {
    override suspend fun embed(texts: List<String>, modelId: String): List<EmbeddingVector> =
        withContext(Dispatchers.IO) {
            require(texts.isNotEmpty() && texts.size <= MAX_BATCH)
            require(texts.all { it.isNotBlank() && it.length <= MAX_TEXT_CHARS })
            val config = configuration() ?: throw IllegalStateException("Semantic embedding is not configured or consented.")
            require(config.indexModelId == modelId) { "Requested embedding index does not match the configured endpoint and model." }
            val endpoint = config.endpoint.toHttpUrl()
            require(endpoint.isHttps && endpoint.username.isEmpty() && endpoint.password.isEmpty() &&
                endpoint.query == null && endpoint.fragment == null)
            val url = endpoint.newBuilder().addPathSegment("embeddings").build()
            val payload = JSONObject().put("model", config.modelId)
                .put("input", JSONArray().apply { texts.forEach { put(it) } })
            val request = Request.Builder().url(url)
                .header("Authorization", "Bearer ${config.apiKey}")
                .header("Accept", "application/json")
                .post(payload.toString().toRequestBody(JSON))
                .build()
            val vectors = client.newCall(request).execute().use { response ->
                if (response.code in 300..399) throw IOException("Embedding endpoint redirects are disabled.")
                if (!response.isSuccessful) throw IOException("Embedding provider request failed.")
                val body = response.body ?: throw IOException("Embedding provider returned no response body.")
                if (body.contentLength() > MAX_RESPONSE_BYTES) throw IOException("Embedding response exceeds the size limit.")
                val source = body.source()
                source.request(MAX_RESPONSE_BYTES.toLong() + 1)
                if (source.buffer.size > MAX_RESPONSE_BYTES) throw IOException("Embedding response exceeds the size limit.")
                val json = JSONObject(source.readUtf8())
                val data = json.getJSONArray("data")
                require(data.length() == texts.size) { "Embedding provider returned an unexpected vector count." }
                val ordered = (0 until data.length()).map { data.getJSONObject(it) }
                    .sortedBy { it.getInt("index") }
                ordered.map { item ->
                    val values = item.getJSONArray("embedding")
                    require(values.length() in 1..EmbeddingVector.MAX_DIMENSIONS)
                    EmbeddingVector(modelId, (0 until values.length()).map { values.getDouble(it).toFloat() })
                }
            }
            // Consent and credentials are checked again after the network effect.
            // A revoke/change during an in-flight request cannot publish vectors
            // into the derived index, even though an already transmitted request
            // cannot be recalled from the remote provider.
            val current = configuration()
                ?: throw IllegalStateException("Semantic embedding consent was revoked during the request.")
            require(current.indexModelId == modelId && current.apiKey == config.apiKey) {
                "Semantic embedding configuration changed during the request."
            }
            vectors
        }

    companion object {
        private const val MAX_BATCH = 32
        private const val MAX_TEXT_CHARS = 8_000
        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
