@file:OptIn(ExperimentalObjCName::class)

package com.heysada.rafiq.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName

/** Who wrote a message. */
@Serializable
public enum class AuthorType {
    @SerialName("human")
    Human,

    @SerialName("assistant")
    Assistant,

    @SerialName("system")
    System,
}

/** Who a message is for: the people in the chat, or the AI (which starts a run). */
@Serializable
public enum class Audience {
    @SerialName("team")
    Team,

    @SerialName("ai")
    Ai,
}

@Serializable
public enum class MentionKind {
    @SerialName("person")
    Person,

    @SerialName("ai")
    Ai,
}

@Serializable
public data class Author(
    val type: AuthorType,
    val id: String? = null,
    val name: String? = null,
)

/** A person in the chat (their `id` is the host's own subject), or the AI (no id). */
@Serializable
public data class Mention(
    val kind: MentionKind,
    val id: String? = null,
)

/** A chat message, as the contract's `message.v1` has it. */
@ObjCName("RafiqMessage", exact = true)
@Serializable
public data class Message(
    val id: String,
    @SerialName("chat_id") val chatId: String,
    val author: Author,
    val audience: Audience,
    val mentions: List<Mention>,
    val parts: List<Part>,
    @SerialName("reply_to") val replyTo: String? = null,
    @SerialName("edited_at") val editedAt: String? = null,
    @SerialName("regenerated_from") val regeneratedFrom: String? = null,
    @SerialName("created_at") val createdAt: String,
) {
    /** The message's words: its text parts, joined. */
    val text: String get() = parts.filterIsInstance<TextPart>().joinToString("\n\n") { it.markdown }
}

/** The answer to the part a run waits on, as the contract's `part_answer.v1` has it. */
@Serializable
public data class PartAnswer(
    @SerialName("message_id") val messageId: String,
    @SerialName("part_id") val partId: String,
    val value: kotlinx.serialization.json.JsonElement,
)
