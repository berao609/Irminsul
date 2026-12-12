package com.irminsul.codex.integration.assistant

/**
 * Incremental Server-Sent Events decoder.
 *
 * Feed UTF-8 text chunks as they arrive. The decoder retains only the unfinished line
 * and current event. Call [finish] when the stream closes normally.
 */
internal class ServerSentEventDecoder(
    private val maxEventCharacters: Int = DEFAULT_MAX_EVENT_CHARACTERS
) {
    data class Event(
        val type: String,
        val data: String,
        val id: String?
    )

    private val lineBuffer = StringBuilder()
    private val dataLines = mutableListOf<String>()
    private var eventType: String? = null
    private var eventId: String? = null
    private var eventCharacters = 0
    private var skipLineFeed = false

    init {
        require(maxEventCharacters > 0) { "Event size limit must be positive." }
    }

    fun append(chunk: String): List<Event> {
        if (chunk.isEmpty()) return emptyList()
        val events = mutableListOf<Event>()
        chunk.forEach { character ->
            if (skipLineFeed) {
                skipLineFeed = false
                if (character == '\n') return@forEach
            }
            when (character) {
                '\r' -> {
                    processLine(lineBuffer.toString(), events)
                    lineBuffer.setLength(0)
                    skipLineFeed = true
                }
                '\n' -> {
                    processLine(lineBuffer.toString(), events)
                    lineBuffer.setLength(0)
                }
                else -> {
                    lineBuffer.append(character)
                    if (lineBuffer.length > maxEventCharacters) {
                        throw IllegalArgumentException("SSE line exceeds the configured size limit.")
                    }
                }
            }
        }
        return events
    }

    fun finish(): List<Event> {
        val events = mutableListOf<Event>()
        if (lineBuffer.isNotEmpty()) {
            processLine(lineBuffer.toString(), events)
            lineBuffer.setLength(0)
        }
        skipLineFeed = false
        dispatch(events)
        return events
    }

    private fun processLine(line: String, events: MutableList<Event>) {
        if (line.isEmpty()) {
            dispatch(events)
            return
        }
        if (line.startsWith(":")) return

        val separator = line.indexOf(':')
        val field = if (separator == -1) line else line.substring(0, separator)
        var value = if (separator == -1) "" else line.substring(separator + 1)
        if (value.startsWith(' ')) value = value.substring(1)

        when (field) {
            "data" -> {
                eventCharacters += value.length
                if (eventCharacters > maxEventCharacters) {
                    throw IllegalArgumentException("SSE event exceeds the configured size limit.")
                }
                dataLines += value
            }
            "event" -> eventType = value
            "id" -> if ('\u0000' !in value) eventId = value
            // retry and unknown fields do not affect message delivery.
        }
    }

    private fun dispatch(events: MutableList<Event>) {
        if (dataLines.isNotEmpty()) {
            events += Event(
                type = eventType?.takeIf(String::isNotEmpty) ?: "message",
                data = dataLines.joinToString("\n"),
                id = eventId
            )
        }
        dataLines.clear()
        eventType = null
        eventCharacters = 0
    }

    companion object {
        const val DEFAULT_MAX_EVENT_CHARACTERS = 1_048_576
    }
}
