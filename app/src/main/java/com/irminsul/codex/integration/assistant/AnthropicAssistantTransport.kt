package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.*
import com.irminsul.codex.domain.model.StructuredData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Native Anthropic Messages API adapter. All proposed actions remain provider-neutral. */
class AnthropicAssistantTransport(
    private val settingsRepository: AssistantProviderSettingsRepository,
    private val credentialRepository: AssistantProviderCredentialRepository,
    private val authorizer: AssistantExecutionAuthorizer,
    client: OkHttpClient = defaultClient()
) : AssistantTransport {
    private val httpClient = client.newBuilder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS).callTimeout(75, TimeUnit.SECONDS).build()

    override suspend fun send(request: AssistantTransportRequest): AssistantTransportResult = sendInternal(request, null)

    override suspend fun sendStreaming(
        request: AssistantTransportRequest,
        onTextDelta: (String) -> Unit
    ): AssistantTransportResult = sendInternal(request, onTextDelta)

    private suspend fun sendInternal(
        request: AssistantTransportRequest,
        onTextDelta: ((String) -> Unit)?
    ): AssistantTransportResult {
        try {
            if (authorizer.authorize() !is AssistantExecutionAuthorization.Allowed) {
                return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider configuration, credentials, or consent are not valid.")
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider authorization could not be verified.") }

        val config = try { settingsRepository.loadConfiguration() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider settings could not be loaded.") }
            ?: return failure(AssistantTransportFailureKind.AUTHENTICATION, "No AI provider is configured.")
        if (config.providerId != CLAUDE_PROVIDER_ID || config.validationError() != null) {
            return failure(AssistantTransportFailureKind.UNSUPPORTED_MODEL, "This adapter only supports a valid Anthropic Claude configuration.")
        }
        val consent = try { settingsRepository.hasCurrentConsent(config) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        if (!consent) return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI data-use consent is no longer valid.")
        val credential = try { credentialRepository.getCredentialSnapshot(config.providerId) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
            ?: return failure(AssistantTransportFailureKind.AUTHENTICATION, "The saved AI provider credential is unavailable.")
        val key = credential.apiKey
        if (key.isBlank()) return failure(AssistantTransportFailureKind.AUTHENTICATION, "The saved AI provider credential is unavailable.")

        val endpoint = resolveEndpoint(config) ?: return failure(AssistantTransportFailureKind.PROVIDER_ERROR, "The configured Anthropic endpoint is invalid.")
        val payload = try { buildBody(config, request).apply { if (onTextDelta != null) put("stream", true) } }
        catch (_: Exception) { return failure(AssistantTransportFailureKind.MALFORMED_RESPONSE, "The assistant request could not be prepared.") }
        val bytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_REQUEST_BYTES) return failure(AssistantTransportFailureKind.CONTEXT_LIMIT, "The assistant context and conversation exceed the request size limit.")

        val httpRequest = Request.Builder().url(endpoint)
            .header("x-api-key", key)
            .header("anthropic-version", API_VERSION)
            .header("content-type", "application/json")
            .header("accept", if (onTextDelta == null) "application/json" else "text/event-stream")
            .post(payload.toString().toByteArray(StandardCharsets.UTF_8).toRequestBody(JSON_MEDIA_TYPE)).build()

        // Authorization and mutation share one process-wide gate through OkHttp enqueue.
        // The gate is released immediately after enqueue, not after the network response.
        val dispatchAuthorization: suspend () -> Boolean = {
            authorizer.authorize() is AssistantExecutionAuthorization.Allowed &&
                providerIdentityIsCurrent(config, credential.generationReference)
        }
        val response = try {
            if (onTextDelta == null) execute(httpRequest, dispatchAuthorization)
            else executeStreaming(httpRequest, request.tools, onTextDelta, dispatchAuthorization)
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: AssistantProviderDispatchDeniedException) {
            return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider configuration, consent, or credentials changed before dispatch.")
        }
        catch (_: AssistantMalformedStreamException) { return failure(AssistantTransportFailureKind.MALFORMED_RESPONSE, "The AI provider returned an invalid stream.") }
        catch (_: SocketTimeoutException) { return failure(AssistantTransportFailureKind.TIMEOUT, "The AI provider request timed out.") }
        catch (_: IOException) { return failure(AssistantTransportFailureKind.NETWORK, "The AI provider could not be reached.") }
        catch (_: Exception) { return failure(AssistantTransportFailureKind.NETWORK, "The AI provider request failed.") }

        if (response.code !in 200..299) {
            val kind = when (response.code) {
                401, 403 -> AssistantTransportFailureKind.AUTHENTICATION
                404 -> AssistantTransportFailureKind.UNSUPPORTED_MODEL
                413 -> AssistantTransportFailureKind.CONTEXT_LIMIT
                429 -> AssistantTransportFailureKind.RATE_LIMIT
                408, 504 -> AssistantTransportFailureKind.TIMEOUT
                else -> AssistantTransportFailureKind.PROVIDER_ERROR
            }
            val safeMessage = when (kind) {
                AssistantTransportFailureKind.AUTHENTICATION -> "The AI provider rejected the configured credentials."
                AssistantTransportFailureKind.UNSUPPORTED_MODEL -> "The configured Claude model or endpoint is not available."
                AssistantTransportFailureKind.CONTEXT_LIMIT -> "The request exceeds the AI provider's accepted size."
                AssistantTransportFailureKind.RATE_LIMIT -> "The AI provider rate limit was reached."
                AssistantTransportFailureKind.TIMEOUT -> "The AI provider request timed out."
                else -> "The AI provider returned an error (HTTP ${response.code})."
            }
            return failure(kind, safeMessage)
        }
        val parsed = try { response.streamedResult ?: parseResponse(response.body, request.tools) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return failure(AssistantTransportFailureKind.MALFORMED_RESPONSE, "The AI provider returned an invalid response.") }
        return when (parsed) {
            is AssistantTransportResult.Success -> AssistantTransportResult.Success(
                parsed.response.copy(
                    providerConfigurationFingerprintSha256 = config.configurationFingerprintSha256(),
                    credentialGenerationReference = credential.generationReference
                )
            )
            is AssistantTransportResult.Failure -> parsed
        }
    }


    private suspend fun executeStreaming(
        request: Request,
        registeredTools: List<AssistantToolDefinition>,
        onTextDelta: (String) -> Unit,
        authorizeDispatch: suspend () -> Boolean
    ): HttpResult = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        CoroutineScope(Dispatchers.IO).launch {
            val admitted = try {
                AssistantProviderDispatchGate.dispatchIfAuthorized({ continuation.isActive && authorizeDispatch() }) {
                if (continuation.isActive) call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resume(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        if (it.code !in 200..299) {
                            Result.success(HttpResult(it.code, readBounded(it)))
                        } else {
                            val body = it.body ?: throw IOException("Missing stream body.")
                            val decoder = ServerSentEventDecoder()
                            val accumulator = AnthropicStreamAccumulator()
                            val reader = body.charStream()
                            val chunk = CharArray(4096)
                            var totalCharacters = 0L
                            fun consume(events: List<ServerSentEventDecoder.Event>) {
                                events.forEach { event ->
                                    val update = accumulator.accept(event)
                                    if (update.textDelta.isNotEmpty()) onTextDelta(update.textDelta)
                                }
                            }
                            while (true) {
                                val count = reader.read(chunk)
                                if (count == -1) break
                                totalCharacters += count
                                if (totalCharacters > MAX_RESPONSE_BYTES) throw IOException("Stream response too large.")
                                consume(decoder.append(String(chunk, 0, count)))
                            }
                            consume(decoder.finish())
                            val toolCalls = accumulator.finish().map { proposal ->
                                val index = proposal.name.removePrefix(TOOL_PREFIX).toIntOrNull()
                                    ?.takeIf { it in registeredTools.indices }
                                AssistantToolCall(
                                    callId = proposal.id,
                                    toolId = index?.let { registeredTools[it].id } ?: UNKNOWN_TOOL_ID,
                                    arguments = jsonObject(JSONObject(proposal.argumentsJson))
                                )
                            }
                            if (accumulator.fullText().isBlank() && toolCalls.isEmpty()) {
                                throw JSONException("Empty streamed response.")
                            }
                            val finishReason = when (accumulator.finishReason()) {
                                "tool_use" -> AssistantTransportFinishReason.TOOL_CALLS
                                "max_tokens" -> AssistantTransportFinishReason.MAX_TOKENS
                                "end_turn" -> AssistantTransportFinishReason.COMPLETED
                                else -> AssistantTransportFinishReason.INTERRUPTED
                            }
                            val finalResult = AssistantTransportResult.Success(
                                AssistantTransportResponse(
                                    AssistantConversationMessage.Assistant(accumulator.fullText(), toolCalls),
                                    finishReason
                                )
                            )
                            Result.success(HttpResult(it.code, "", finalResult))
                        }
                    }
                } catch (error: IOException) {
                    Result.failure(error)
                } catch (error: Exception) {
                    Result.failure(AssistantMalformedStreamException(error))
                }
                if (continuation.isActive) continuation.resume(result)
            }
        })
                }
            } catch (_: Exception) {
                false
                    }
                } catch (_: Exception) {
                    false
                }
                if (!admitted && continuation.isActive) {
                    continuation.resume(Result.failure(AssistantProviderDispatchDeniedException()))
                }
            }
        }.getOrThrow()

    private suspend fun execute(
        request: Request,
        authorizeDispatch: suspend () -> Boolean
    ): HttpResult = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        CoroutineScope(Dispatchers.IO).launch {
            val admitted = try {
                AssistantProviderDispatchGate.dispatchIfAuthorized(
                    authorize = { continuation.isActive && authorizeDispatch() },
                    enqueue = {
                        if (continuation.isActive) {
                            call.enqueue(object : Callback {
                                override fun onFailure(call: Call, e: IOException) {
                                    if (continuation.isActive) continuation.resume(Result.failure(e))
                                }

                                override fun onResponse(call: Call, response: Response) {
                                    val result = try {
                                        response.use { Result.success(HttpResult(it.code, readBounded(it))) }
                                    } catch (error: Exception) {
                                        Result.failure(error)
                                    }
                                    if (continuation.isActive) continuation.resume(result)
                                }
                            })
                        }
                    }
                )
            } catch (_: Exception) {
                false
            }
            if (!admitted && continuation.isActive) {
                continuation.resume(Result.failure(AssistantProviderDispatchDeniedException()))
            }
        }
    }.getOrThrow()

    private fun readBounded(response: Response): String {
        val body = response.body ?: return ""
        if (body.contentLength() > MAX_RESPONSE_BYTES) throw IOException("Response too large")
        val source = body.source()
        val buffer = okio.Buffer()
        var total = 0L
        while (true) {
            val read = source.read(buffer, minOf(8192L, MAX_RESPONSE_BYTES - total + 1))
            if (read == -1L) break
            total += read
            if (total > MAX_RESPONSE_BYTES) throw IOException("Response too large")
        }
        return buffer.readUtf8()
    }

    private suspend fun providerIdentityIsCurrent(
        originalConfiguration: AssistantProviderConfiguration,
        originalCredentialGeneration: String
    ): Boolean {
        val currentConfiguration = settingsRepository.loadConfiguration() ?: return false
        if (currentConfiguration.validationError() != null ||
            currentConfiguration.configurationFingerprintSha256() != originalConfiguration.configurationFingerprintSha256()
        ) return false
        if (!settingsRepository.hasCurrentConsent(currentConfiguration)) return false
        val currentCredential = credentialRepository.getCredentialSnapshot(currentConfiguration.providerId) ?: return false
        return currentCredential.generationReference == originalCredentialGeneration
    }

    private fun resolveEndpoint(config: AssistantProviderConfiguration): HttpUrl? {
        val base = config.endpoint.trim().trimEnd('/')
        val url = (if (base.endsWith("/messages")) base else "$base/messages").toHttpUrlOrNull() ?: return null
        return url.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
    }

    private fun buildBody(config: AssistantProviderConfiguration, request: AssistantTransportRequest): JSONObject {
        val systemParts = mutableListOf<String>()
        request.context?.let { context ->
            systemParts += "Use this curated app context as evidence. Preserve data states and provenance. Do not invent missing values.\n" + context.toSafeJson().toString()
        }
        val messages = JSONArray()
        request.messages.forEach { message ->
            when (message) {
                is AssistantConversationMessage.User -> messages.put(JSONObject().put("role", "user").put("content", message.text))
                is AssistantConversationMessage.Assistant -> {
                    val blocks = JSONArray()
                    if (message.text.isNotBlank()) blocks.put(JSONObject().put("type", "text").put("text", message.text))
                    message.toolCalls.forEach { call ->
                        val index = request.tools.indexOfFirst { it.id == call.toolId }
                        blocks.put(JSONObject().put("type", "tool_use").put("id", call.callId)
                            .put("name", toolName(index)).put("input", structuredObject(call.arguments)))
                    }
                    messages.put(JSONObject().put("role", "assistant").put("content", blocks))
                }
                is AssistantConversationMessage.ToolResult -> {
                    val resultBlock = JSONObject().put("type", "tool_result").put("tool_use_id", message.callId)
                        .put("content", toolResultText(message))
                    if (message.outcome.status != AssistantToolDispatchStatus.SUCCESS) resultBlock.put("is_error", true)
                    val previous = messages.optJSONObject(messages.length() - 1)
                    if (previous?.optString("role") == "user" && previous.optJSONArray("content") != null &&
                        previous.getJSONArray("content").optJSONObject(0)?.optString("type") == "tool_result") {
                        previous.getJSONArray("content").put(resultBlock)
                    } else messages.put(JSONObject().put("role", "user").put("content", JSONArray().put(resultBlock)))
                }
                is AssistantConversationMessage.ToolActivity ->
                    throw IllegalArgumentException("Local-only tool activity cannot be sent to a provider.")
            }
        }
        val body = JSONObject().put("model", config.model).put("max_tokens", request.maxCompletionTokens).put("messages", messages)
        if (systemParts.isNotEmpty()) body.put("system", systemParts.joinToString("\n\n"))
        if (request.tools.isNotEmpty()) {
            body.put("tools", JSONArray().apply {
                request.tools.forEachIndexed { index, tool ->
                    put(JSONObject().put("name", toolName(index)).put("description", tool.description)
                        .put("input_schema", JSONObject().put("type", "object")
                            .put("properties", JSONObject().apply { tool.parameters.forEach { put(it.name, parameterSchema(it)) } })
                            .put("required", JSONArray().apply { tool.parameters.filter { it.required }.forEach { put(it.name) } })
                            .put("additionalProperties", false)))
                }
            })
        }
        return body
    }

    private fun AssistantContextEnvelope.toSafeJson() = JSONObject().put("schema_version", schemaVersion)
        .put("generated_at", generatedAt.toString()).put("active_feature_id", activeFeatureId)
        .put("active_destination", activeDestination).put("sections", JSONArray().apply {
            sections.forEach { section ->
                put(JSONObject().put("section", section.section.name).put("owner_id", section.ownerId)
                    .put("state", section.state.name).put("provenance", section.source.provenance)
                    .put("payload", section.payload?.let(::structuredObject) ?: JSONObject.NULL)
                    .put("assumptions", JSONArray().apply { section.assumptions.forEach { put(it) } })
                    .put("message", section.message ?: JSONObject.NULL))
            }
        })

    private fun parameterSchema(parameter: AssistantToolParameter): JSONObject {
        val type = when (parameter.type) {
            AssistantToolValueType.STRING -> "string"
            AssistantToolValueType.INTEGER -> "integer"
            AssistantToolValueType.NUMBER -> "number"
            AssistantToolValueType.BOOLEAN -> "boolean"
        }
        return JSONObject().put("type", type).apply {
            if (parameter.allowedValues.isNotEmpty()) put("enum", JSONArray().apply { parameter.allowedValues.sorted().forEach { put(it) } })
            parameter.minimum?.let { put("minimum", it.toBigDecimal()) }
            parameter.maximum?.let { put("maximum", it.toBigDecimal()) }
            parameter.maxLength?.let { put("maxLength", it) }
        }
    }

    private fun structuredObject(value: StructuredData.ObjectValue): JSONObject = JSONObject().apply {
        value.fields.forEach { (key, child) -> put(key, structured(child)) }
    }
    private fun structured(value: StructuredData): Any = when (value) {
        is StructuredData.ObjectValue -> structuredObject(value)
        is StructuredData.ArrayValue -> JSONArray().apply { value.items.forEach { put(structured(it)) } }
        is StructuredData.StringValue -> value.value
        is StructuredData.NumberValue -> value.value.toBigDecimalOrNull() ?: JSONObject.NULL
        is StructuredData.BooleanValue -> value.value
        StructuredData.NullValue -> JSONObject.NULL
    }
    private fun toolResultText(result: AssistantConversationMessage.ToolResult): String = JSONObject()
        .put("tool_id", result.toolId).put("status", result.outcome.status.name)
        .put("message", result.outcome.message).put("output", result.outcome.output?.let(::structuredObject) ?: JSONObject.NULL).toString()

    private fun parseResponse(body: String, registeredTools: List<AssistantToolDefinition>): AssistantTransportResult {
        val root = JSONObject(body)
        val blocks = root.optJSONArray("content") ?: throw JSONException("Missing content blocks")
        val textContent = StringBuilder()
        val calls = mutableListOf<AssistantToolCall>()
        if (blocks.length() > MAX_BLOCKS) throw JSONException("Too many content blocks")
        for (i in 0 until blocks.length()) {
            val block = blocks.getJSONObject(i)
            when (block.optString("type")) {
                "text" -> textContent.append(block.optString("text"))
                "tool_use" -> {
                    val name = block.getString("name")
                    val index = name.removePrefix(TOOL_PREFIX).toIntOrNull()?.takeIf { it in registeredTools.indices }
                    val arguments = block.optJSONObject("input") ?: JSONObject()
                    calls += AssistantToolCall(block.getString("id"), index?.let { registeredTools[it].id } ?: UNKNOWN_TOOL_ID, jsonObject(arguments))
                }
                else -> Unit
            }
        }
        if (textContent.isBlank() && calls.isEmpty()) throw JSONException("Empty content")
        val reason = when (root.optString("stop_reason")) {
            "tool_use" -> AssistantTransportFinishReason.TOOL_CALLS
            "max_tokens" -> AssistantTransportFinishReason.MAX_TOKENS
            "end_turn" -> AssistantTransportFinishReason.COMPLETED
            else -> AssistantTransportFinishReason.INTERRUPTED
        }
        return AssistantTransportResult.Success(AssistantTransportResponse(AssistantConversationMessage.Assistant(textContent.toString(), calls), reason))
    }
    private fun jsonObject(value: JSONObject): StructuredData.ObjectValue = StructuredData.ObjectValue(value.keys().asSequence().associateWith { json(it, value.get(it)) })
    private fun json(key: String, value: Any): StructuredData = when (value) {
        JSONObject.NULL -> StructuredData.NullValue
        is JSONObject -> jsonObject(value)
        is JSONArray -> StructuredData.ArrayValue((0 until value.length()).map { json(key, value.get(it)) })
        is String -> StructuredData.StringValue(value)
        is Boolean -> StructuredData.BooleanValue(value)
        is Number -> StructuredData.NumberValue(value.toString())
        else -> throw JSONException("Unexpected JSON type")
    }
    private fun toolName(index: Int) = if (index >= 0) TOOL_PREFIX + index else UNKNOWN_TOOL_NAME
    private fun failure(kind: AssistantTransportFailureKind, message: String) = AssistantTransportResult.Failure(AssistantTransportFailure(kind, message))
    private data class HttpResult(
        val code: Int,
        val body: String,
        val streamedResult: AssistantTransportResult? = null
    )

    companion object {
        private const val CLAUDE_PROVIDER_ID = "claude"
        private const val API_VERSION = "2023-06-01"
        private const val TOOL_PREFIX = "tool_"
        private const val UNKNOWN_TOOL_NAME = "tool_unregistered"
        private const val UNKNOWN_TOOL_ID = "unregistered.provider.tool"
        private const val MAX_REQUEST_BYTES = 262144
        private const val MAX_RESPONSE_BYTES = 1048576L
        private const val MAX_TOKENS = 2048
        private const val MAX_BLOCKS = 32
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        fun defaultClient() = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS).callTimeout(75, TimeUnit.SECONDS).build()
    }
}
