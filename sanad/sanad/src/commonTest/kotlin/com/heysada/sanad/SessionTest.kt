@file:OptIn(ExperimentalCoroutinesApi::class) // virtual time: advanceUntilIdle, advanceTimeBy

package com.heysada.sanad

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SessionTest {
    private val agentReply = """{"id":"m2","author":"agent","text":"On it","created_at":"2026-11-03T10:05:00Z","conversation_id":"c1"}"""

    /** A session over a stand-in service whose live stream says [events] once, then nothing. */
    private fun TestScope.session(
        b: Backend,
        events: List<LiveEvent> = emptyList(),
    ): MessengerSession {
        val api = b.api()
        var told = false
        val feed =
            LiveFeed(
                open = { _, on ->
                    if (!told) {
                        told = true
                        events.forEach(on)
                    }
                    StreamEnd.Refused(499) // one pass: the test drives what is heard
                },
                scope = backgroundScope,
            )
        return MessengerSession(api, feed, backgroundScope, { SupportLanguage.En })
    }

    private fun routes(b: Backend) {
        b.answer = { r ->
            when {
                r.url.encodedPath == "/sdk/v1/conversations/c1" -> json(CONVERSATION)
                r.url.encodedPath.endsWith("/seen") || r.url.encodedPath.endsWith("/typing") -> none()
                r.url.encodedPath == "/sdk/v1/unread" -> json("""{"count":1,"conversations":[{"id":"c1","unread":1}]}""")
                r.url.encodedPath.endsWith("/messages") -> json("""{"id":"m3","author":"user","text":"Thanks","created_at":"2026-11-03T10:06:00Z"}""")
                else -> json("[]")
            }
        }
    }

    @Test fun `opening a thread reads it and tells the team it was seen - clearing its unread`() =
        runTest {
            val b = Backend(StandardTestDispatcher(testScheduler)).also(::routes)
            val s = session(b, listOf(LiveEvent("unread", """{"count":1,"conversations":[{"id":"c1","unread":1}]}""", "5")))
            s.start()
            runCurrent()
            assertEquals(1, s.unread.value)
            s.open("c1")
            runCurrent()
            val t = assertIs<Loaded.Ready<Thread>>(s.thread.value).value
            assertEquals(listOf("m1"), t.messages.map { it.id })
            assertTrue(b.requests.any { it.url.encodedPath == "/sdk/v1/conversations/c1/seen" && it.text() == """{"message_id":"m1"}""" })
            assertEquals(0, s.unread.value)
        }

    @Test fun `a live reply joins the open thread once - ends the typing line - and is marked seen`() =
        runTest {
            val b = Backend(StandardTestDispatcher(testScheduler)).also(::routes)
            val s =
                session(
                    b,
                    listOf(
                        LiveEvent("typing", """{"conversation_id":"c1","by":"agent"}""", null),
                        LiveEvent("message", agentReply, "1"),
                        LiveEvent("message", agentReply, "1"), // the resume's overlap: heard twice
                    ),
                )
            s.open("c1")
            runCurrent()
            val seenBefore = b.requests.count { it.url.encodedPath.endsWith("/seen") }
            s.start()
            runCurrent()
            val t = assertIs<Loaded.Ready<Thread>>(s.thread.value).value
            assertEquals(listOf("m1", "m2"), t.messages.map { it.id })
            assertFalse(t.typing)
            assertTrue(b.requests.count { it.url.encodedPath.endsWith("/seen") } > seenBefore)
        }

    @Test fun `the team's typing shows - then goes by itself`() =
        runTest {
            val b = Backend(StandardTestDispatcher(testScheduler)).also(::routes)
            val s = session(b, listOf(LiveEvent("typing", """{"conversation_id":"c1","by":"agent"}""", null)))
            s.open("c1")
            runCurrent()
            s.start()
            advanceTimeBy(1_000)
            assertTrue(assertIs<Loaded.Ready<Thread>>(s.thread.value).value.typing)
            advanceTimeBy(MessengerSession.TYPING_SHOWN.inWholeMilliseconds)
            assertFalse(assertIs<Loaded.Ready<Thread>>(s.thread.value).value.typing)
        }

    @Test fun `a reply is sent and shown - the user's typing is said at most every 3 s`() =
        runTest {
            val b = Backend(StandardTestDispatcher(testScheduler)).also(::routes)
            val s = session(b)
            s.open("c1")
            runCurrent()
            assertTrue(s.reply("  Thanks "))
            assertEquals("""{"text":"Thanks"}""", b.requests.last().text())
            assertEquals(listOf("m1", "m3"), assertIs<Loaded.Ready<Thread>>(s.thread.value).value.messages.map { it.id })
            s.typed(now = 10_000)
            s.typed(now = 11_000)
            s.typed(now = 13_100)
            runCurrent()
            assertEquals(2, b.requests.count { it.url.encodedPath.endsWith("/typing") })
            assertFalse(s.reply("   "))
        }

    @Test fun `the team's read mark and a closed status reach the open thread`() =
        runTest {
            val b = Backend(StandardTestDispatcher(testScheduler)).also(::routes)
            val s =
                session(
                    b,
                    listOf(
                        LiveEvent("seen", """{"conversation_id":"c1","by":"agent","at":"2026-11-03T10:07:00Z"}""", null),
                        LiveEvent("status", """{"conversation_id":"c1","status":"closed"}""", null),
                        LiveEvent("unread", """{"count":4,"conversations":[]}""", "9"),
                    ),
                )
            s.open("c1")
            runCurrent()
            s.start()
            runCurrent()
            val t = assertIs<Loaded.Ready<Thread>>(s.thread.value).value
            assertEquals("2026-11-03T10:07:00Z", t.seenAt)
            assertEquals("closed", t.conversation.status)
            assertEquals(4, s.unread.value)
        }

    @Test fun `messages are kept by id - oldest first - the later copy winning`() {
        val a = Message("a", "user", "1", "2026-11-03T10:00:00Z")
        val b = Message("b", "agent", "2", "2026-11-03T10:01:00Z")
        val fresher = a.copy(attachments = listOf(Attachment("x", "image/png", null, 1, 1, "/new", "t")))
        assertEquals(listOf("a", "b"), merged(listOf(b), listOf(a)).map { it.id })
        assertEquals("/new", merged(listOf(a, b), listOf(fresher)).first().attachments.single().url)
    }

    @Test fun `a time reads as written by the service - with a T or a space`() {
        assertEquals(instantOf("2026-11-03T10:07:00Z"), instantOf("2026-11-03 10:07:00+00:00"))
        assertTrue(instantOf("2026-11-03 10:07:00.5+00:00")!! > instantOf("2026-11-03T10:07:00Z")!!)
        assertEquals(null, instantOf("yesterday"))
    }
}
