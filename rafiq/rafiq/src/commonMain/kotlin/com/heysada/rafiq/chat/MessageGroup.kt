package com.heysada.rafiq.chat

import com.heysada.rafiq.model.MessageEnvelope
import com.heysada.rafiq.model.TurnOut

/**
 * Messages drawn as one: a person's or the system's message alone, or the assistant's messages of
 * one turn as Rafiq told it ([turn]): its run's work box at the top, and the parts the box shows
 * left out of the messages.
 */
public data class MessageGroup(val envelopes: List<MessageEnvelope>, val turn: TurnOut?) {
    val first: MessageEnvelope get() = envelopes.first()
    val last: MessageEnvelope get() = envelopes.last()

    /** Stays put as messages join the group. */
    val key: String get() = first.message.id

    /** The run works on this turn now: its box says so. */
    val working: Boolean get() = turn?.working == true

    private val hidden: Set<String> = turn?.hides.orEmpty().toSet()

    /** The box shows this part in its place. */
    public fun hides(messageId: String, partId: String): Boolean = "$messageId/$partId" in hidden
}

/** [messages] as the screen draws them: each alone, but those of one told turn together. */
public fun groupsOf(messages: List<MessageEnvelope>, turns: List<TurnOut>): List<MessageGroup> {
    val of = buildMap { turns.forEach { turn -> turn.members.forEach { put(it, turn) } } }
    val groups = mutableListOf<Pair<MutableList<MessageEnvelope>, TurnOut?>>()
    for (envelope in messages) {
        val turn = of[envelope.message.id]
        val open = groups.lastOrNull()
        if (turn != null && open != null && open.second?.key == turn.key) open.first += envelope else groups += mutableListOf(envelope) to turn
    }
    return groups.map { (envelopes, turn) -> MessageGroup(envelopes, turn) }
}
