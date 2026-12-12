package com.irminsul.codex.integration.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerSentEventDecoderTest {
    @Test
    fun decodesEventsAcrossArbitraryChunkBoundaries() {
        val decoder = ServerSentEventDecoder()
        val events = buildList {
            addAll(decoder.append("event: content_block_delta\r"))
            addAll(decoder.append("\ndata: {\"type\":\"text_delta\","))
            addAll(decoder.append("\"text\":\"Hello\"}\r\n\r"))
            addAll(decoder.append("\nevent: message_stop\ndata: {}\n\n"))
        }

        assertEquals(
            listOf(
                ServerSentEventDecoder.Event(
                    "content_block_delta",
                    "{\"type\":\"text_delta\",\"text\":\"Hello\"}",
                    null
                ),
                ServerSentEventDecoder.Event("message_stop", "{}", null)
            ),
            events
        )
    }

    @Test
    fun joinsMultipleDataLinesAndPreservesEventId() {
        val decoder = ServerSentEventDecoder()
        val events = decoder.append("id: 7\nevent: update\ndata: first\ndata: second\n\n")

        assertEquals(
            listOf(ServerSentEventDecoder.Event("update", "first\nsecond", "7")),
            events
        )
    }

    @Test
    fun ignoresCommentsAndUnknownFields() {
        val decoder = ServerSentEventDecoder()
        val events = decoder.append(": keepalive\nretry: 1000\nunknown: ignored\ndata: ok\n\n")

        assertEquals(listOf(ServerSentEventDecoder.Event("message", "ok", null)), events)
    }

    @Test
    fun finishDispatchesFinalEventWithoutTrailingBlankLine() {
        val decoder = ServerSentEventDecoder()
        assertEquals(emptyList<ServerSentEventDecoder.Event>(), decoder.append("data: final"))
        assertEquals(
            listOf(ServerSentEventDecoder.Event("message", "final", null)),
            decoder.finish()
        )
    }

    @Test
    fun rejectsOversizedLineAndEvent() {
        assertThrows(IllegalArgumentException::class.java) {
            ServerSentEventDecoder(maxEventCharacters = 4).append("12345")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerSentEventDecoder(maxEventCharacters = 4).append("data: 1234\n")
        }
    }

    @Test
    fun supportsCarriageReturnOnlyLineEndingsAndCrLfSplitAcrossChunks() {
        val decoder = ServerSentEventDecoder()
        val events = buildList {
            addAll(decoder.append("data: first\\rdata: second\\r"))
            addAll(decoder.append("\\nevent: done\\rdata: final\\r\\n\\r"))
            addAll(decoder.append("\\n"))
        }

        assertEquals(
            listOf(
                ServerSentEventDecoder.Event("message", "first\\nsecond", null),
                ServerSentEventDecoder.Event("done", "final", null)
            ),
            events
        )
    }

    @Test
    fun emptyDataEventIsNotDispatched() {
        val decoder = ServerSentEventDecoder()
        assertEquals(emptyList<ServerSentEventDecoder.Event>(), decoder.append("event: ping\n\n"))
    }
}
