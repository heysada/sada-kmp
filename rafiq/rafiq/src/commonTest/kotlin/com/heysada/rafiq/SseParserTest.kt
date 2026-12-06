package com.heysada.rafiq

import com.heysada.rafiq.model.Person
import com.heysada.rafiq.net.ChatEvent
import com.heysada.rafiq.net.SseEvent
import com.heysada.rafiq.net.SseParser
import com.heysada.rafiq.net.chatEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class SseParserTest {
    private val stream = "retry: 3000\n\n: a comment\nevent: run\ndata: {\"a\":1}\n\nevent: ping\ndata: {}\n\ndata: first\ndata: second\n\n"

    @Test
    fun readsWholeFrames() {
        val parser = SseParser()
        val events = parser.feed(stream.encodeToByteArray())
        assertEquals(
            listOf(SseEvent("run", "{\"a\":1}"), SseEvent("ping", "{}"), SseEvent("message", "first\nsecond")),
            events,
        )
        assertEquals(3000L, parser.retryMillis)
    }

    @Test
    fun theSameEventsWhereverTheChunksAreCut() {
        val bytes = stream.encodeToByteArray()
        val whole = SseParser().feed(bytes)
        for (size in 1..7) {
            val parser = SseParser()
            val events = bytes.toList().chunked(size).flatMap { parser.feed(it.toByteArray()) }
            assertEquals(whole, events, "chunks of $size bytes")
        }
    }

    @Test
    fun aCharacterCutInTwoIsReadWhole() {
        val bytes = "event: message\ndata: مرحبا\r\n\r\n".encodeToByteArray()
        val parser = SseParser()
        val events = bytes.toList().chunked(1).flatMap { parser.feed(it.toByteArray()) }
        assertEquals(listOf(SseEvent("message", "مرحبا")), events)
    }

    @Test
    fun aFrameIsDispatchedOnlyWhenItEnds() {
        val parser = SseParser()
        assertEquals(emptyList(), parser.feed("event: ping\ndata: {}\n".encodeToByteArray()))
        assertEquals(listOf(SseEvent("ping", "{}")), parser.feed("\n".encodeToByteArray()))
    }

    @Test
    fun eventsAreReadIntoChatEvents() {
        assertIs<ChatEvent.Ping>(chatEvent(SseEvent("ping", "{}")))
        val run = chatEvent(SseEvent("run", """{"id":"r1","status":"running","step":"Reading","started_by":"u-1","created_at":"2026-10-12T09:30:00Z"}""")) as ChatEvent.RunChanged
        assertEquals("Reading", run.run.step)
        // An event this build doesn't know, or one it can't read, is skipped.
        assertNull(chatEvent(SseEvent("presence", "{}")))
        assertNull(chatEvent(SseEvent("message", "not json")))
    }

    @Test
    fun whoIsTypingIsReadAndNoOneIsAnEmptyList() {
        val typing = chatEvent(SseEvent("typing", """{"typing":[{"subject":"u-2","name":"Layla"},{"subject":"u-3","name":"Omar"}]}""")) as ChatEvent.Typing
        assertEquals(listOf(Person("u-2", "Layla"), Person("u-3", "Omar")), typing.people)
        assertEquals(emptyList(), (chatEvent(SseEvent("typing", """{"typing":[]}""")) as ChatEvent.Typing).people)
    }
}
