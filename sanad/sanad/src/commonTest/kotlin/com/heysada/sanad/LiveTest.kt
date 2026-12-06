@file:OptIn(ExperimentalCoroutinesApi::class) // virtual time: advanceUntilIdle, advanceTimeBy

package com.heysada.sanad

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTest {
    @Test fun `each event reads as what it says - and one this SDK doesn't know is skipped`() {
        val m = parseLive(LiveEvent("message", """{"id":"m1","author":"agent","text":"Hi","created_at":"t","conversation_id":"c1"}""", "100"))
        assertEquals("c1", assertIs<Live.NewMessage>(m).message.conversationId)
        assertEquals(2, assertIs<Live.Badge>(parseLive(LiveEvent("unread", """{"count":2,"conversations":[]}""", "250"))).unread.count)
        assertEquals("agent", assertIs<Live.Typing>(parseLive(LiveEvent("typing", """{"conversation_id":"c1","by":"agent"}""", null))).mark.by)
        assertEquals("t2", assertIs<Live.Seen>(parseLive(LiveEvent("seen", """{"conversation_id":"c1","by":"agent","at":"t2"}""", null))).mark.at)
        assertEquals("closed", assertIs<Live.Status>(parseLive(LiveEvent("status", """{"conversation_id":"c1","status":"closed"}""", null))).status.status)
        assertNull(parseLive(LiveEvent("poll", "{}", null)))
        assertNull(parseLive(LiveEvent("message", "not json", null)))
    }

    @Test fun `a reconnect resumes from the last id of any frame - not only a message's`() =
        runTest {
            val asked = mutableListOf<String?>()
            val waits = mutableListOf<Long>()
            lateinit var feed: LiveFeed
            feed =
                LiveFeed(
                    open = { last, on ->
                        asked += last
                        when (asked.size) {
                            1 -> {
                                on(LiveEvent("message", """{"id":"m1","author":"agent","text":"Hi","created_at":"t","conversation_id":"c1"}""", "100"))
                                on(LiveEvent("unread", """{"count":2,"conversations":[]}""", null))
                            }

                            2 -> on(LiveEvent("unread", """{"count":0,"conversations":[]}""", "250"))

                            else -> feed.stop()
                        }
                        StreamEnd.Ended
                    },
                    scope = backgroundScope,
                    pause = { waits += it },
                )
            val heard = mutableListOf<Live>()
            backgroundScope.launch { feed.events.collect { heard += it } }
            feed.start()
            runCurrent()
            assertEquals(listOf(null, "100", "250"), asked.take(3))
            assertEquals(3, heard.size)
            assertEquals(LiveFeed.RECONNECT_MS, waits.first())
        }

    @Test fun `no network backs off - a refusal stops for good`() =
        runTest {
            var opened = 0
            val waits = mutableListOf<Long>()
            val feed =
                LiveFeed(
                    open = { _, _ ->
                        opened += 1
                        if (opened < 4) StreamEnd.Ended else StreamEnd.Refused(401)
                    },
                    scope = backgroundScope,
                    pause = { waits += it },
                )
            feed.start()
            runCurrent()
            assertEquals(4, opened)
            assertEquals(listOf(2_000L, 4_000L, 8_000L), waits)
            assertTrue(feed.refused)
            feed.start() // a refused feed stays stopped
            runCurrent()
            assertEquals(4, opened)
        }
}
