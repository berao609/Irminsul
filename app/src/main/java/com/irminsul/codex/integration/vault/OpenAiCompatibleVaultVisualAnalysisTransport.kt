package com.irminsul.codex.integration.vault

import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.assistant.AssistantProviderTransportKind
import com.irminsul.codex.domain.vault.VaultExtractedBlock
import com.irminsul.codex.domain.vault.VaultVisualAnalysisRequest
import com.irminsul.codex.domain.vault.VaultVisualAnalysisState
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTransport
import com.irminsul.codex.domain.vault.VaultVisualAnalysisTransportResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Sends one prepared page per request through the configured OpenAI-compatible provider.
 * Page-at-a-time calls keep result provenance deterministic and avoid asking a model to assign
 * page numbers to its own output. The visual executor remains the only caller-facing dispatch
 * boundary and consumes the one-shot visual consent before this transport is invoked.
 */
class OpenAiCompatibleVaultVisualAnalysisTransport(
    private val settingsRepository: AssistantProviderSettingsRepository,
    private val credentialRepository: AssistantProviderCredentialRepository,
    client: OkHttpClient = defaultClient()
) : VaultVisualAnalysisTransport {
    private val httpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(75, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()

    override suspend fun analyze(
        request: VaultVisualAnalysisRequest,
        pages: List<com.irminsul.codex.domain.vault.VaultVisualPagePayload>
    ): VaultVisualAnalysisTransportResult {
        if (request.providerId != BuiltinVaultVisualAnalysisCapabilityResolver.GEMINI_PROVIDER_ID ||
            request.modelId != BuiltinVaultVisualAnalysisCapabilityResolver.GEMINI_VISION_MODEL_ID ||
            request.profile != com.irminsul.codex.domain.vault.VaultVisualAnalysisProfile.GENERAL_DOCUMENT ||
            pages.size != 1 ||
            pages.map { it.page }.toSet() != request.targets.map { it.page }.toSet() ||
            pages.any { it.sourceRevision != request.source.revision ||
                it.width.toLong() * it.height.toLong() > BuiltinVaultVisualAnalysisCapabilityResolver.MAX_IMAGE_PIXELS
            } ||
            request.maxOutputCharacters <= 0 ||
            request.maxOutputCharacters > BuiltinVaultVisualAnalysisCapabilityResolver.MAX_OUTPUT_CHARACTERS ||
            pages.sumOf { it.bytes.size.toLong() } > BuiltinVaultVisualAnalysisCapabilityResolver.MAX_IMAGE_BYTES
        ) {
            throw IOException("The visual request is outside the verified single-page Gemini capability.")
        }
        val configuration = settingsRepository.loadConfiguration()
            ?: throw IOException("No AI provider is configured for visual analysis.")
        if (configuration.providerId != request.providerId || configuration.model != request.modelId ||
            resolveEndpoint(configuration) != request.consent.destinationEndpoint ||
            configuration.validationError() != null
        ) {
            throw IOException("The configured provider or model no longer matches the visual-analysis request.")
        }
        val descriptor = AssistantProviderRegistry.get(configuration.providerId)
        if (descriptor?.transportKind != AssistantProviderTransportKind.OPENAI_COMPATIBLE) {
            throw IOException("The selected provider does not support the visual-analysis transport.")
        }
        val apiKey = credentialRepository.getApiKey(configuration.providerId)
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("The saved provider credential is unavailable.")

        val endpoint = resolveEndpoint(configuration)
            ?: throw IOException("The configured provider endpoint is invalid.")
        val blocks = mutableListOf<VaultExtractedBlock>()
        val warnings = mutableListOf<String>()
        var modelVersion: String? = null
        var state = VaultVisualAnalysisState.COMPLETE

        for (page in pages.sortedBy { it.page }) {
            try {
                val body = buildRequestBody(request, page)
                if (body.toByteArray(StandardCharsets.UTF_8).size > MAX_REQUEST_BYTES) {
                    throw VisualProviderFailure("The prepared image exceeds the provider request budget.")
                }
                val httpRequest = Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $apiKey")
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .post(body.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                val response = execute(httpRequest)
                if (response.code !in 200..299) {
                    val message = when (response.code) {
                        401, 403 -> "The visual-analysis provider rejected the configured credential."
                        404 -> "The selected visual model or endpoint is unavailable."
                        413 -> "The visual-analysis request exceeds the provider's accepted size."
                        429 -> "The visual-analysis provider rate limit was reached."
                        408, 504 -> "The visual-analysis provider request timed out."
                        else -> "The visual-analysis provider returned HTTP ${response.code}."
                    }
                    throw VisualProviderFailure(message)
                }
                val parsed = parseResponse(response.body)
                modelVersion = parsed.modelVersion ?: modelVersion
                blocks += VaultExtractedBlock(
                    type = "visual-analysis",
                    text = parsed.text,
                    location = com.irminsul.codex.domain.vault.VaultSourceLocation(page = page.page),
                    readingOrder = page.page - 1,
                    semanticRole = "visual-interpretation",
                    recognitionMethod = "${request.providerId}/${request.modelId}"
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (blocks.isEmpty()) throw failure
                state = VaultVisualAnalysisState.PARTIAL
                warnings += "Page ${page.page} was not analyzed: ${failure.message ?: "provider failure"}"
                break
            }
        }

        return VaultVisualAnalysisTransportResult(
            modelVersion = modelVersion,
            blocks = blocks,
            warnings = warnings,
            state = state
        )
    }

    private fun buildRequestBody(
        request: VaultVisualAnalysisRequest,
        page: com.irminsul.codex.domain.vault.VaultVisualPagePayload
    ): String {
        val prompt = buildString {
            append("Analyze only the supplied page image from the user's document. ")
            append("Describe visible content and broad layout. ")
            append("Transcribe only text that is legible; mark uncertain readings instead of guessing. ")
            append("Do not invent missing details or infer content outside this page. ")
            append("User task: ")
            append(request.task)
            append(" Return concise plain text, no markdown table. ")
            append("Keep the response under ")
            append(minOf(request.maxOutputCharacters, MAX_PAGE_OUTPUT_CHARACTERS))
            append(" characters. This is source page ")
            append(page.page)
            append(".")
        }
        val dataUri = "data:${page.mimeType};base64," +
            Base64.getEncoder().encodeToString(page.bytes)
        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(JSONObject().put("type", "image_url")
                .put("image_url", JSONObject().put("url", dataUri)))
        return JSONObject()
            .put("model", request.modelId)
            .put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", content)
            ))
            .put("temperature", 0)
            .put("max_tokens", MAX_COMPLETION_TOKENS)
            .toString()
    }

    private fun parseResponse(body: String): ParsedResponse {
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices") ?: throw IOException("The provider response has no choices.")
        val message = choices.optJSONObject(0)?.optJSONObject("message")
            ?: throw IOException("The provider response has no assistant message.")
        val content = message.opt("content")
        val text = when (content) {
            is String -> content
            is JSONArray -> buildString {
                for (index in 0 until content.length()) {
                    val item = content.optJSONObject(index) ?: continue
                    if (item.optString("type") == "text") append(item.optString("text"))
                }
            }
            else -> ""
        }.trim()
        if (text.isBlank()) throw IOException("The provider returned no visual-analysis text.")
        return ParsedResponse(text, root.optString("model").takeIf { it.isNotBlank() })
    }

    private suspend fun execute(request: Request): HttpResult =
        suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resume(Result.failure(error))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            val responseBody = it.body ?: throw IOException("The provider returned an empty response.")
                            if (responseBody.contentLength() > MAX_RESPONSE_BYTES) {
                                throw IOException("The visual-analysis response exceeds its byte budget.")
                            }
                            val source = responseBody.source()
                            val buffer = Buffer()
                            var total = 0L
                            while (true) {
                                val count = source.read(buffer, minOf(8192L, MAX_RESPONSE_BYTES - total + 1))
                                if (count == -1L) break
                                total += count
                                if (total > MAX_RESPONSE_BYTES) throw IOException("The visual-analysis response exceeds its byte budget.")
                            }
                            Result.success(HttpResult(it.code, buffer.readUtf8()))
                        }
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }.getOrThrow()

    private fun resolveEndpoint(configuration: AssistantProviderConfiguration): String? {
        val base = configuration.endpoint.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        if (!base.isHttps || base.username.isNotEmpty() || base.password.isNotEmpty() ||
            base.query != null || base.fragment != null
        ) return null
        return base.newBuilder()
            .addPathSegment("chat")
            .addPathSegment("completions")
            .build()
            .toString()
    }

    private data class ParsedResponse(val text: String, val modelVersion: String?)
    private data class HttpResult(val code: Int, val body: String)
    private class VisualProviderFailure(message: String) : IOException(message)

    companion object {
        const val MAX_REQUEST_BYTES = 12 * 1024 * 1024
        const val MAX_RESPONSE_BYTES = 512 * 1024
        const val MAX_COMPLETION_TOKENS = 1024
        const val MAX_PAGE_OUTPUT_CHARACTERS = 3_500L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(75, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .build()
    }
}
