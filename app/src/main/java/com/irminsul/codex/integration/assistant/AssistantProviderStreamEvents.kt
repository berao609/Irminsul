package com.irminsul.codex.integration.assistant

import org.json.JSONException
import org.json.JSONObject

internal class AssistantMalformedStreamException(cause: Throwable) : Exception("Malformed provider stream.", cause)

/** A fully assembled provider tool proposal. Arguments are still untrusted until validated. */
internal data class AssistantStreamToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

internal data class AssistantStreamUpdate(
    val textDelta: String = "",
    val completed: Boolean = false,
    val finishReason: String? = null
)

/**
 * Accumulates OpenAI-compatible SSE deltas. Tool-call fragments are indexed and assembled
 * here; callers must not dispatch a proposal until the stream has completed successfully.
 */
internal class OpenAiCompatibleStreamAccumulator {
    private data class MutableToolCall(
        var id: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder()
    )

    private val tools = sortedMapOf<Int, MutableToolCall>()
    private val text = StringBuilder()
    private var finishReason: String? = null
    private var completed = false

    fun accept(event: ServerSentEventDecoder.Event): AssistantStreamUpdate {
        if (completed) throw IllegalStateException("The provider stream is already complete.")
        if (event.data == "[DONE]") {
            completed = true
            return AssistantStreamUpdate(completed = true, finishReason = finishReason)
        }
        val root = JSONObject(event.data)
        val choices = root.optJSONArray("choices") ?: throw JSONException("Missing choices.")
        if (choices.length() == 0) return AssistantStreamUpdate()
        if (choices.length() != 1) throw JSONException("Unexpected choice count.")
        val choice = choices.getJSONObject(0)
        val delta = choice.optJSONObject("delta")
        val textDelta = when (val content = delta?.opt("content")) {
            null, JSONObject.NULL -> ""
            is String -> content
            else -> throw JSONException("Unsupported text delta.")
        }
        if (textDelta.isNotEmpty()) text.append(textDelta)

        val fragments = delta?.optJSONArray("tool_calls")
        if (fragments != null) {
            for (index in 0 until fragments.length()) {
                val fragment = fragments.getJSONObject(index)
                val toolIndex = fragment.optInt("index", -1)
                if (toolIndex < 0) throw JSONException("Missing tool-call index.")
                val tool = tools.getOrPut(toolIndex) { MutableToolCall() }
                fragment.optString("id").takeIf(String::isNotEmpty)?.let { tool.id = it }
                val function = fragment.optJSONObject("function")
                function?.optString("name")?.takeIf(String::isNotEmpty)?.let { tool.name += it }
                function?.optString("arguments")?.takeIf(String::isNotEmpty)?.let { tool.arguments.append(it) }
            }
        }

        val reason = choice.optString("finish_reason").takeIf(String::isNotEmpty)
        if (reason != null) finishReason = reason
        return AssistantStreamUpdate(textDelta = textDelta, finishReason = reason)
    }

    fun finish(): List<AssistantStreamToolCall> {
        if (!completed) throw IllegalStateException("The provider stream did not complete.")
        if (tools.size > 8) throw JSONException("Too many tool calls.")
        return tools.values.map { tool ->
            if (tool.id.isBlank() || tool.name.isBlank() || tool.arguments.isEmpty()) {
                throw JSONException("Incomplete tool-call payload.")
            }
            JSONObject(tool.arguments.toString())
            AssistantStreamToolCall(tool.id, tool.name, tool.arguments.toString())
        }
    }

    fun fullText(): String = text.toString()
    fun finishReason(): String? = finishReason
}

/**
 * Accumulates Anthropic named SSE events. Partial tool JSON is retained as inert text until
 * message_stop; only then can the caller parse and validate the complete proposal.
 */
internal class AnthropicStreamAccumulator {
    private data class MutableBlock(
        val id: String,
        val name: String,
        val input: StringBuilder = StringBuilder()
    )

    private val blocks = sortedMapOf<Int, MutableBlock>()
    private val text = StringBuilder()
    private var finishReason: String? = null
    private var completed = false

    fun accept(event: ServerSentEventDecoder.Event): AssistantStreamUpdate {
        if (completed) throw IllegalStateException("The provider stream is already complete.")
        val root = JSONObject(event.data)
        when (event.type) {
            "content_block_start" -> {
                val index = root.optInt("index", -1)
                if (index < 0 || blocks.containsKey(index)) throw JSONException("Invalid content block index.")
                val block = root.getJSONObject("content_block")
                if (block.optString("type") == "tool_use") {
                    blocks[index] = MutableBlock(block.getString("id"), block.getString("name"))
                }
            }
            "content_block_delta" -> {
                val index = root.optInt("index", -1)
                val delta = root.getJSONObject("delta")
                when (delta.optString("type")) {
                    "text_delta" -> {
                        val value = delta.getString("text")
                        text.append(value)
                        return AssistantStreamUpdate(textDelta = value)
                    }
                    "input_json_delta" -> {
                        val block = blocks[index] ?: throw JSONException("Tool input arrived without a tool block.")
                        block.input.append(delta.getString("partial_json"))
                    }
                }
            }
            "message_delta" -> {
                finishReason = root.optJSONObject("delta")?.optString("stop_reason")?.takeIf(String::isNotEmpty)
            }
            "message_stop" -> {
                completed = true
                return AssistantStreamUpdate(completed = true, finishReason = finishReason)
            }
            "error" -> throw JSONException("The provider reported a stream error.")
            // message_start, content_block_stop, ping and unknown future events carry no text.
        }
        return AssistantStreamUpdate(finishReason = finishReason)
    }

    fun finish(): List<AssistantStreamToolCall> {
        if (!completed) throw IllegalStateException("The provider stream did not complete.")
        if (blocks.size > 8) throw JSONException("Too many tool calls.")
        return blocks.values.map { block ->
            val arguments = block.input.toString().ifEmpty { "{}" }
            JSONObject(arguments)
            AssistantStreamToolCall(block.id, block.name, arguments)
        }
    }

    fun fullText(): String = text.toString()
    fun finishReason(): String? = finishReason
}
