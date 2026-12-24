package com.irminsul.codex.integration.assistant

import com.irminsul.codex.domain.assistant.AssistantContextEnvelope
import com.irminsul.codex.domain.assistant.AssistantContextSectionPayload
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorization
import com.irminsul.codex.domain.assistant.AssistantExecutionAuthorizer
import com.irminsul.codex.domain.assistant.AssistantProviderConfiguration
import com.irminsul.codex.domain.assistant.AssistantProviderRegistry
import com.irminsul.codex.domain.assistant.AssistantProviderTransportKind
import com.irminsul.codex.domain.assistant.AssistantProviderCredentialRepository
import com.irminsul.codex.domain.assistant.AssistantProviderSettingsRepository
import com.irminsul.codex.domain.assistant.AssistantToolDefinition
import com.irminsul.codex.domain.assistant.AssistantToolParameter
import com.irminsul.codex.domain.assistant.AssistantToolValueType
import com.irminsul.codex.domain.assistant.AssistantConversationMessage
import com.irminsul.codex.domain.assistant.AssistantToolCall
import com.irminsul.codex.domain.assistant.AssistantTransport
import com.irminsul.codex.domain.assistant.AssistantTransportFailure
import com.irminsul.codex.domain.assistant.AssistantTransportFailureKind
import com.irminsul.codex.domain.assistant.AssistantTransportFinishReason
import com.irminsul.codex.domain.assistant.AssistantTransportRequest
import com.irminsul.codex.domain.assistant.AssistantTransportResponse
import com.irminsul.codex.domain.assistant.AssistantTransportResult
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

/**
 * OpenAI Chat Completions-compatible adapter. Provider-specific JSON and HTTP behavior
 * remain in integration; the domain contract and tool dispatcher stay provider-neutral.
 */
class OpenAiCompatibleAssistantTransport(
    private val settingsRepository: AssistantProviderSettingsRepository,
    private val credentialRepository: AssistantProviderCredentialRepository,
    private val authorizer: AssistantExecutionAuthorizer,
    client: OkHttpClient = defaultClient()
) : AssistantTransport {
    private val httpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .build()

    override suspend fun send(request: AssistantTransportRequest): AssistantTransportResult = sendInternal(request, null)

    override suspend fun sendStreaming(
        request: AssistantTransportRequest,
        onTextDelta: (String) -> Unit
    ): AssistantTransportResult = sendInternal(request, onTextDelta)

    private suspend fun sendInternal(
        request: AssistantTransportRequest,
        onTextDelta: ((String) -> Unit)?
    ): AssistantTransportResult {
        val authorization = try {
            authorizer.authorize()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider authorization could not be verified.")
        }
        if (authorization !is AssistantExecutionAuthorization.Allowed) {
            return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider configuration, credentials, or consent are not valid.")
        }

        val configuration = try {
            settingsRepository.loadConfiguration()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider settings could not be loaded.")
        } ?: return failure(AssistantTransportFailureKind.AUTHENTICATION, "No AI provider is configured.")

        if (configuration.validationError() != null) {
            return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider configuration is invalid.")
        }
        val provider = AssistantProviderRegistry.get(configuration.providerId)
        if (provider?.transportKind != AssistantProviderTransportKind.OPENAI_COMPATIBLE) {
            return failure(
                AssistantTransportFailureKind.UNSUPPORTED_MODEL,
                "The configured provider requires a different transport adapter."
            )
        }
        val consented = try {
            settingsRepository.hasCurrentConsent(configuration)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (!consented) {
            return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI data-use consent is no longer valid.")
        }
        val credential = try {
            credentialRepository.getCredentialSnapshot(configuration.providerId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return failure(AssistantTransportFailureKind.AUTHENTICATION, "The saved AI provider credential is unavailable.")
        val apiKey = credential.apiKey
        if (apiKey.isBlank()) {
            return failure(AssistantTransportFailureKind.AUTHENTICATION, "The saved AI provider credential is unavailable.")
        }

        val endpoint = resolveEndpoint(configuration)
            ?: return failure(AssistantTransportFailureKind.PROVIDER_ERROR, "The configured AI endpoint is invalid.")
        val body = try {
            buildRequestBody(configuration, request).apply { if (onTextDelta != null) put("stream", true) }.toString()
        } catch (_: Exception) {
            return failure(AssistantTransportFailureKind.MALFORMED_RESPONSE, "The assistant request could not be prepared.")
        }
        if (body.toByteArray(StandardCharsets.UTF_8).size > MAX_REQUEST_BYTES) {
            return failure(AssistantTransportFailureKind.CONTEXT_LIMIT, "The assistant context and conversation exceed the request size limit.")
        }
        val httpRequest = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json")
            .header("Accept", if (onTextDelta == null) "application/json" else "text/event-stream")
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        // Authorization and mutation share one process-wide gate through OkHttp enqueue.
        // This creates a linearization point: revocation either wins before enqueue or
        // follows an already-admitted request; there is no check-then-enqueue gap.
        val dispatchAuthorization: suspend () -> Boolean = {
            val currentAuthorization = authorizer.authorize()
            currentAuthorization is AssistantExecutionAuthorization.Allowed &&
                providerIdentityIsCurrent(configuration, credential.generationReference)
        }
        val httpResponse = try {
            if (onTextDelta == null) execute(httpRequest, dispatchAuthorization)
            else executeStreaming(httpRequest, request.tools, onTextDelta, dispatchAuthorization)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: AssistantProviderDispatchDeniedException) {
            return failure(AssistantTransportFailureKind.AUTHENTICATION, "AI provider configuration, consent, or credentials changed before dispatch.")
        } catch (_: AssistantMalformedStreamException) {
            return failure(AssistantTransportFailureKind.MALFORMED_RESPONSE, "The AI provider returned an invalid stream.")
        } catch (_: SocketTimeoutException) {
            return failure(AssistantTransportFailureKind.TIMEOUT, "The AI provider request timed out.")
        } catch (_: IOException) {
            return failure(AssistantTransportFailureKind.NETWORK, "The AI provider could not be reached.")
        } catch (_: Exception) {
            return failure(AssistantTransportFailureKind.NETWORK, "The AI provider request failed.")
        }

        if (httpResponse.code !in 200..299) {
            val mapped = when (httpResponse.code) {
                401, 403 -> AssistantTransportFailureKind.AUTHENTICATION
                404 -> AssistantTransportFailureKind.UNSUPPORTED_MODEL
                413 -> AssistantTransportFailureKind.CONTEXT_LIMIT
                429 -> AssistantTransportFailureKind.RATE_LIMIT
                408, 504 -> AssistantTransportFailureKind.TIMEOUT
                else -> AssistantTransportFailureKind.PROVIDER_ERROR
            }
            return failure(mapped, when (mapped) {
                AssistantTransportFailureKind.AUTHENTICATION -> "The AI provider rejected the configured credentials."
                AssistantTransportFailureKind.UNSUPPORTED_MODEL -> "The configured model or endpoint is not available."
                AssistantTransportFailureKind.CONTEXT_LIMIT -> "The request exceeds the AI provider's accepted size."
                AssistantTransportFailureKind.RATE_LIMIT -> "The AI provider rate limit was reached."
                AssistantTransportFailureKind.TIMEOUT -> "The AI provider request timed out."
                else -> "The AI provider returned an error (HTTP " + httpResponse.code + ")."
            })
        }

        val parsed = try {
            httpResponse.streamedResult ?: parseResponse(httpResponse.body, request.tools)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return failure(AssistantTransportFailureKind.MALFORMED_RESPONSE, "The AI provider returned an invalid response.")
        }
        return when (parsed) {
            is AssistantTransportResult.Success -> AssistantTransportResult.Success(
                parsed.response.copy(
                    providerConfigurationFingerprintSha256 = configuration.configurationFingerprintSha256(),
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
                            Result.success(HttpResult(it.code, readBoundedBody(it)))
                        } else {
                            val body = it.body ?: throw IOException("Missing stream body.")
                            val decoder = ServerSentEventDecoder()
                            val accumulator = OpenAiCompatibleStreamAccumulator()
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
                                val index = proposal.name.removePrefix(TOOL_NAME_PREFIX).toIntOrNull()
                                    ?.takeIf { it in registeredTools.indices }
                                AssistantToolCall(
                                    callId = proposal.id,
                                    toolId = index?.let { registeredTools[it].id } ?: UNREGISTERED_TOOL_ID,
                                    arguments = jsonObjectToStructured(JSONObject(proposal.argumentsJson))
                                )
                            }
                            if (accumulator.fullText().isBlank() && toolCalls.isEmpty()) {
                                throw JSONException("Empty streamed response.")
                            }
                            val finishReason = when (accumulator.finishReason()) {
                                "tool_calls", "function_call" -> AssistantTransportFinishReason.TOOL_CALLS
                                "length" -> AssistantTransportFinishReason.MAX_TOKENS
                                "stop" -> AssistantTransportFinishReason.COMPLETED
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
                                        response.use { Result.success(HttpResult(it.code, readBoundedBody(it))) }
                                    } catch (failure: Exception) {
                                        Result.failure(failure)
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

    private fun readBoundedBody(response: Response): String {
        val body = response.body ?: return ""
        if (body.contentLength() > MAX_RESPONSE_BYTES) throw IOException("Response too large.")
        val source = body.source()
        val buffer = okio.Buffer()
        var total = 0L
        while (true) {
            val read = source.read(buffer, minOf(8192L, MAX_RESPONSE_BYTES - total + 1L))
            if (read == -1L) break
            total += read
            if (total > MAX_RESPONSE_BYTES) throw IOException("Response too large.")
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

    private fun resolveEndpoint(configuration: AssistantProviderConfiguration): HttpUrl? {
        val base = configuration.endpoint.trim().trimEnd('/')
        val url = (base + if (base.endsWith("/chat/completions")) "" else "/chat/completions")
            .toHttpUrlOrNull() ?: return null
        return url.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
    }

    private fun buildRequestBody(
        configuration: AssistantProviderConfiguration,
        request: AssistantTransportRequest
    ): JSONObject {
        val messages = JSONArray()
        request.context?.let { context ->
            messages.put(JSONObject()
                .put("role", "system")
                .put("content", "Use this curated app context as evidence. Preserve its data states and provenance. Missing, stale, partial, unavailable, and failed are distinct; do not invent missing values.\n" + contextToJson(context).toString()))
        }
        request.messages.forEach { message ->
            when (message) {
                is AssistantConversationMessage.User -> messages.put(JSONObject()
                    .put("role", "user")
                    .put("content", message.text))
                is AssistantConversationMessage.Assistant -> {
                    val item = JSONObject().put("role", "assistant")
                    if (message.text.isNotBlank()) item.put("content", message.text)
                    if (message.toolCalls.isNotEmpty()) {
                        val calls = JSONArray()
                        message.toolCalls.forEach { call ->
                            calls.put(JSONObject()
                                .put("id", call.callId)
                                .put("type", "function")
                                .put("function", JSONObject()
                                    .put("name", providerToolName(request.tools.indexOfFirst { it.id == call.toolId }))
                                    .put("arguments", structuredObjectToJson(call.arguments).toString())))
                        }
                        item.put("tool_calls", calls)
                    }
                    messages.put(item)
                }
                is AssistantConversationMessage.ToolResult -> messages.put(JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", message.callId)
                    .put("content", toolResultToJson(message).toString()))
                is AssistantConversationMessage.ToolActivity ->
                    throw IllegalArgumentException("Local-only tool activity cannot be sent to a provider.")
            }
        }
        val result = JSONObject()
            .put("model", configuration.model)
            .put("messages", messages)
            .put("max_tokens", request.maxCompletionTokens)
        if (request.tools.isNotEmpty()) {
            val tools = JSONArray()
            request.tools.forEachIndexed { index, definition ->
                tools.put(toolDefinitionToJson(definition, index))
            }
            result.put("tools", tools)
            result.put("tool_choice", "auto")
        }
        return result
    }

    private fun contextToJson(context: AssistantContextEnvelope) = JSONObject()
        .put("schema_version", context.schemaVersion)
        .put("generated_at", context.generatedAt.toString())
        .put("active_feature_id", context.activeFeatureId)
        .put("active_destination", context.activeDestination)
        .put("sections", JSONArray().apply {
            context.sections.forEach { put(contextSectionToJson(it)) }
        })

    private fun contextSectionToJson(section: AssistantContextSectionPayload) = JSONObject()
        .put("section", section.section.name)
        .put("owner_id", section.ownerId)
        .put("state", section.state.name)
        .put("source", JSONObject()
            .put("source_id", section.source.sourceId)
            .put("kind", section.source.kind.name)
            .putNullable("captured_at", section.source.capturedAt?.toString())
            .putNullable("retrieved_at", section.source.retrievedAt?.toString())
            .putNullable("last_successful_retrieved_at", section.source.lastSuccessfulRetrievedAt?.toString())
            .putNullable("provenance", section.source.provenance))
        .put("payload", section.payload?.let(::structuredObjectToJson) ?: JSONObject.NULL)
        .put("assumptions", JSONArray().apply { section.assumptions.forEach { put(it) } })
        .putNullable("message", section.message)

    private fun toolDefinitionToJson(definition: AssistantToolDefinition, index: Int) = JSONObject()
        .put("type", "function")
        .put("function", JSONObject()
            .put("name", providerToolName(index))
            .put("description", definition.description)
            .put("parameters", JSONObject()
                .put("type", "object")
                .put("properties", JSONObject().apply {
                    definition.parameters.forEach { put(it.name, parameterToJson(it)) }
                })
                .put("required", JSONArray().apply {
                    definition.parameters.filter { it.required }.forEach { put(it.name) }
                })
                .put("additionalProperties", false)))

    private fun parameterToJson(parameter: AssistantToolParameter): JSONObject {
        val type = when (parameter.type) {
            AssistantToolValueType.STRING -> "string"
            AssistantToolValueType.INTEGER -> "integer"
            AssistantToolValueType.NUMBER -> "number"
            AssistantToolValueType.BOOLEAN -> "boolean"
        }
        return JSONObject().put("type", type).apply {
            if (parameter.allowedValues.isNotEmpty()) {
                put("enum", JSONArray().apply { parameter.allowedValues.sorted().forEach { put(it) } })
            }
            parameter.minimum?.let { put("minimum", it.toBigDecimal()) }
            parameter.maximum?.let { put("maximum", it.toBigDecimal()) }
            parameter.maxLength?.let { put("maxLength", it) }
        }
    }

    private fun structuredObjectToJson(value: StructuredData.ObjectValue): JSONObject =
        JSONObject().apply { value.fields.forEach { (key, child) -> put(key, structuredToJson(child)) } }

    private fun structuredToJson(value: StructuredData): Any = when (value) {
        is StructuredData.ObjectValue -> structuredObjectToJson(value)
        is StructuredData.ArrayValue -> JSONArray().apply { value.items.forEach { put(structuredToJson(it)) } }
        is StructuredData.StringValue -> value.value
        is StructuredData.NumberValue -> value.value.toBigDecimalOrNull() ?: JSONObject.NULL
        is StructuredData.BooleanValue -> value.value
        StructuredData.NullValue -> JSONObject.NULL
    }

    private fun toolResultToJson(message: AssistantConversationMessage.ToolResult) = JSONObject()
        .put("tool_id", message.toolId)
        .put("status", message.outcome.status.name)
        .put("message", message.outcome.message)
        .put("output", message.outcome.output?.let(::structuredObjectToJson) ?: JSONObject.NULL)

    private fun parseResponse(
        body: String,
        registeredTools: List<AssistantToolDefinition>
    ): AssistantTransportResult {
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices")
            ?: throw JSONException("Missing choices.")
        if (choices.length() != 1) throw JSONException("Unexpected choice count.")
        val message = choices.getJSONObject(0).getJSONObject("message")
        val content = message.opt("content").let { value ->
            when (value) {
                null, JSONObject.NULL -> ""
                is String -> value
                else -> throw JSONException("Unsupported content type.")
            }
        }
        val toolCallsJson = message.optJSONArray("tool_calls") ?: JSONArray()
        if (toolCallsJson.length() > AssistantTransportRequest.MAX_MAX_TOOL_CALLS) {
            throw JSONException("Too many tool calls.")
        }
        val calls = (0 until toolCallsJson.length()).map { index ->
            val item = toolCallsJson.getJSONObject(index)
            val function = item.getJSONObject("function")
            val rawArguments = function.getString("arguments")
            val parsedArguments = JSONObject(rawArguments)
            AssistantToolCall(
                callId = item.getString("id"),
                toolId = function.getString("name").removePrefix(TOOL_NAME_PREFIX)
                    .toIntOrNull()
                    ?.takeIf { it in registeredTools.indices }
                    ?.let { registeredTools[it].id }
                    ?: UNREGISTERED_TOOL_ID,
                arguments = jsonObjectToStructured(parsedArguments)
            )
        }
        val finishReason = when (choices.getJSONObject(0).optString("finish_reason")) {
            "tool_calls", "function_call" -> AssistantTransportFinishReason.TOOL_CALLS
            "length" -> AssistantTransportFinishReason.MAX_TOKENS
            "stop" -> AssistantTransportFinishReason.COMPLETED
            else -> AssistantTransportFinishReason.INTERRUPTED
        }
        return AssistantTransportResult.Success(
            AssistantTransportResponse(
                assistantMessage = AssistantConversationMessage.Assistant(content, calls),
                finishReason = finishReason
            )
        )
    }

    private fun jsonObjectToStructured(value: JSONObject): StructuredData.ObjectValue =
        StructuredData.ObjectValue(value.keys().asSequence().associateWith { key ->
            jsonToStructured(value.get(key))
        })

    private fun jsonToStructured(value: Any): StructuredData = when (value) {
        JSONObject.NULL -> StructuredData.NullValue
        is JSONObject -> jsonObjectToStructured(value)
        is JSONArray -> StructuredData.ArrayValue((0 until value.length()).map { jsonToStructured(value.get(it)) })
        is String -> StructuredData.StringValue(value)
        is Boolean -> StructuredData.BooleanValue(value)
        is Number -> StructuredData.NumberValue(value.toString())
        else -> throw JSONException("Unsupported JSON value.")
    }

    private fun JSONObject.putNullable(key: String, value: String?): JSONObject =
        put(key, value ?: JSONObject.NULL)

    private fun providerToolName(index: Int): String =
        if (index >= 0) TOOL_NAME_PREFIX + index else UNREGISTERED_TOOL_NAME

    private fun failure(kind: AssistantTransportFailureKind, message: String) =
        AssistantTransportResult.Failure(AssistantTransportFailure(kind, message))

    private data class HttpResult(
        val code: Int,
        val body: String,
        val streamedResult: AssistantTransportResult? = null
    )

    companion object {
        const val MAX_REQUEST_BYTES = 262_144
        const val MAX_RESPONSE_BYTES = 1_048_576L
        const val MAX_COMPLETION_TOKENS = 2048
        private const val TOOL_NAME_PREFIX = "tool_"
        private const val UNREGISTERED_TOOL_NAME = "tool_unregistered"
        private const val UNREGISTERED_TOOL_ID = "unregistered.provider.tool"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(75, TimeUnit.SECONDS)
            .build()
    }
}
