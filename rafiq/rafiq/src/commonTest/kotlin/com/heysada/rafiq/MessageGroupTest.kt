package com.heysada.rafiq

import com.heysada.rafiq.chat.groupsOf
import com.heysada.rafiq.model.AuthorType
import com.heysada.rafiq.model.ErrorContext
import com.heysada.rafiq.model.ErrorPart
import com.heysada.rafiq.model.Part
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.model.TextPart
import com.heysada.rafiq.model.TurnOut
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MessageGroupTest {
    private fun said(id: String, seq: Long, vararg parts: Part, runId: String? = "r1") =
        envelope(id, seq, parts = parts.toList(), runId = runId)

    @Test
    fun aToldTurnsMessagesAreOneGroupWithItsBoxAndWhatTheBoxShows() {
        val messages = listOf(
            envelope("h1", 1, author = AuthorType.Human, authorId = ME),
            said("a1", 2, TextPart("t", "Looking")),
            said("a2", 3, TextPart("t", "Found it")),
            said("a3", 4, TextPart("t", "Other turn")),
            said("a4", 5, TextPart("t", "No turn told"), runId = null),
        )
        val turns = listOf(
            TurnOut("a1", "r1", listOf("a1", "a2"), hides = listOf("a1/t"), working = true),
            TurnOut("a3", "r1", listOf("a3")),
        )
        val groups = groupsOf(messages, turns)
        assertEquals(listOf(listOf("h1"), listOf("a1", "a2"), listOf("a3"), listOf("a4")), groups.map { g -> g.envelopes.map { it.message.id } })
        assertEquals("a1", groups[1].key)
        assertTrue(groups[1].working && groups[1].hides("a1", "t"))
        assertFalse(groups[1].hides("a2", "t"))
        assertNull(groups[0].turn)
        assertFalse(groups[2].working)
        // Before Rafiq has told a turn, each message is alone.
        assertEquals(5, groupsOf(messages, emptyList()).size)
    }

    @Test
    fun anErrorKeepsWhatItsContextSays() {
        val json = """{"id":"e","type":"error","code":"usage_limit_reached","message":"m","context":{"kind":"video","window":"week","used":40,"limit":40}}"""
        val part = RafiqJson.decodeFromString(Part.serializer(), json) as ErrorPart
        assertEquals(ErrorContext(kind = "video", window = "week"), part.context)
    }

    @Test
    fun anErrorPartReadsItsContext() {
        val json = """{"id":"error","type":"error","code":"provider_limit_reached","message":"m","context":{"vendor":"claude","resets_at":"2026-10-14T11:40:00Z","extra":1}}"""
        val part = RafiqJson.decodeFromString(Part.serializer(), json) as ErrorPart
        assertEquals(ErrorContext("claude", "2026-10-14T11:40:00Z"), part.context)
        val bare = RafiqJson.decodeFromString(Part.serializer(), """{"id":"e","type":"error","code":"x","message":"m","context":null}""") as ErrorPart
        assertNull(bare.context)
    }
}
