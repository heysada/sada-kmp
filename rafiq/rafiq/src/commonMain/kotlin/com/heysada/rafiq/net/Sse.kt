package com.heysada.rafiq.net

/** One server-sent event: its `event:` name (`message` when it has none) and its `data:` lines joined. */
public data class SseEvent(val event: String, val data: String, val id: String? = null)

/**
 * Reads a server-sent event stream as it arrives. The bytes come in chunks cut anywhere (inside a
 * line, inside a character), so they are kept until a whole line is there and only then read as
 * UTF-8: a line feed is never part of another character.
 */
public class SseParser {
    private var pending = ByteArray(0)
    private var event = ""
    private var id: String? = null
    private val data = StringBuilder()
    private var hasData = false

    /** The server's `retry:`, in milliseconds, when it sent one. */
    public var retryMillis: Long? = null
        private set

    /** The events [chunk] completes, in order. */
    public fun feed(chunk: ByteArray): List<SseEvent> {
        val bytes = pending + chunk
        val out = mutableListOf<SseEvent>()
        var start = 0
        for (i in bytes.indices) {
            if (bytes[i] != LINE_FEED) continue
            var end = i
            if (end > start && bytes[end - 1] == CARRIAGE_RETURN) end--
            line(bytes.decodeToString(start, end))?.let(out::add)
            start = i + 1
        }
        pending = bytes.copyOfRange(start, bytes.size)
        return out
    }

    private fun line(line: String): SseEvent? {
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(":")) return null
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        val value = if (colon < 0) "" else line.substring(colon + 1).removePrefix(" ")
        when (field) {
            "event" -> event = value

            "data" -> {
                if (hasData) data.append('\n')
                data.append(value)
                hasData = true
            }

            "id" -> id = value

            "retry" -> value.toLongOrNull()?.let { retryMillis = it }
        }
        return null
    }

    private fun dispatch(): SseEvent? {
        val out = if (hasData) SseEvent(event.ifEmpty { "message" }, data.toString(), id) else null
        event = ""
        data.clear()
        hasData = false
        return out
    }

    private companion object {
        const val LINE_FEED = '\n'.code.toByte()
        const val CARRIAGE_RETURN = '\r'.code.toByte()
    }
}
