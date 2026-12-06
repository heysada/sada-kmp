package com.heysada.rafiq

import com.heysada.rafiq.chat.ChatStore
import com.heysada.rafiq.model.Chat
import com.heysada.rafiq.model.Conversation
import com.heysada.rafiq.model.RunStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatStoreTest {
    private val chat = Chat(CHAT, "", "en", ME, "t", "t", false, 0, 0, 1)

    @Test
    fun theHighestVersionOfAMessageWins() {
        val store = ChatStore()
        store.message(envelope("a", 1, version = 2, text = "two"))
        store.message(envelope("a", 1, version = 1, text = "one"))
        store.message(envelope("a", 1, version = 2, text = "two again"))
        assertEquals("two", store.state.value.messages.single().message.text)
        store.message(envelope("a", 1, version = 3, text = "three"))
        assertEquals("three", store.state.value.messages.single().message.text)
    }

    @Test
    fun messagesStayInSeqOrderWhateverOrderTheyCome() {
        val store = ChatStore()
        store.message(envelope("c", 3))
        store.read(Conversation(chat, emptyList(), listOf(envelope("b", 2), envelope("a", 1)), null, 0))
        assertEquals(listOf("a", "b", "c"), store.state.value.messages.map { it.message.id })
        assertEquals(3, store.state.value.lastSeq)
    }

    @Test
    fun anOlderReadNeverUndoesTheStream() {
        val store = ChatStore()
        store.message(envelope("a", 1, version = 4, text = "streamed"))
        store.read(Conversation(chat, emptyList(), listOf(envelope("a", 1, version = 3, text = "read")), null, 0))
        assertEquals("streamed", store.state.value.messages.single().message.text)
    }

    @Test
    fun aReadWithoutARunEndsTheActiveOneButKeepsAnEndedOne() {
        val store = ChatStore()
        store.run(run(status = RunStatus.Running))
        store.read(Conversation(chat, emptyList(), emptyList(), null, 0))
        assertNull(store.state.value.run)
        store.run(run(status = RunStatus.Failed))
        store.read(Conversation(chat, emptyList(), emptyList(), null, 0))
        assertEquals(RunStatus.Failed, store.state.value.run?.status)
    }
}
