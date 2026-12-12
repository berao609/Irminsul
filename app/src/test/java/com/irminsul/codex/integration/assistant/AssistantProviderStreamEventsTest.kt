package com.irminsul.codex.integration.assistant

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AssistantProviderStreamEventsTest {
    @Test
    fun openAiAccumulatesTextAndIndexedToolFragmentsUntilDone() {
        val stream = OpenAiCompatibleStreamAccumulator()
        val text = stream.accept(event("""{"choices":[{"delta":{"content":"Hello "}}]}"""))
        stream.accept(event("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"search","arguments":"{\"q\":"}}]}}]}"""))
        stream.accept(event("""{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"notes\"}"}}]}}]}"""))
        stream.accept(event("""{"choices":[{"delta":{},"finish_reason":"tool_calls"}]}"""))
        val done = stream.accept(event("[DONE]"))

        assertEquals("Hello ", text.textDelta)
        assertEquals(true, done.completed)
        assertEquals("Hello ", stream.fullText())
        assertEquals("tool_calls", stream.finishReason())
        assertEquals(
            listOf(AssistantStreamToolCall("call_1", "search", """{"q":"notes"}""")),
            stream.finish()
        )
    }

    @Test
    fun openAiRejectsIncompleteToolCallAfterCompletion() {
        val stream = OpenAiCompatibleStreamAccumulator()
        stream.accept(event("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"search","arguments":"{"}}]}}]}"""))
        stream.accept(event("[DONE]"))
        assertThrows(JSONException::class.java) { stream.finish() }
    }

    @Test
    fun anthropicEmitsTextAndAssemblesPartialToolJsonOnlyAtMessageStop() {
        val stream = AnthropicStreamAccumulator()
        val delta = stream.accept(event(
            """{"index":0,"content_block":{"type":"text","text":""}}""",
            "content_block_start"
        ))
        val text = stream.accept(event(
            """{"index":0,"delta":{"type":"text_delta","text":"Hello"}}""",
            "content_block_delta"
        ))
        stream.accept(event(
            """{"index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"search","input":{}}}""",
            "content_block_start"
        ))
        stream.accept(event(
            """{"index":1,"delta":{"type":"input_json_delta","partial_json":"{\"q\":"}}""",
            "content_block_delta"
        ))
        stream.accept(event(
            """{"index":1,"delta":{"type":"input_json_delta","partial_json":"\"notes\"}"}}""",
            "content_block_delta"
        ))
        stream.accept(event("""{"delta":{"stop_reason":"tool_use"}}""", "message_delta"))
        val done = stream.accept(event("{}", "message_stop"))

        assertEquals("", delta.textDelta)
        assertEquals("Hello", text.textDelta)
        assertEquals(true, done.completed)
        assertEquals("Hello", stream.fullText())
        assertEquals("tool_use", stream.finishReason())
        assertEquals(
            listOf(AssistantStreamToolCall("toolu_1", "search", """{"q":"notes"}""")),
            stream.finish()
        )
    }

    @Test
    fun anthropicRejectsPartialToolJsonAndProviderError() {
        val incomplete = AnthropicStreamAccumulator()
        incomplete.accept(event(
            """{"index":0,"content_block":{"type":"tool_use","id":"toolu_1","name":"search","input":{}}}""",
            "content_block_start"
        ))
        incomplete.accept(event("{}", "message_stop"))
        assertThrows(JSONException::class.java) { incomplete.finish() }

        val failed = AnthropicStreamAccumulator()
        assertThrows(JSONException::class.java) { failed.accept(event("""{"error":{"type":"overloaded"}}""", "error")) }
    }

    private fun event(data: String, type: String = "message") =
        ServerSentEventDecoder.Event(type, data, null)
}
