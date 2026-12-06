@file:OptIn(ExperimentalObjCName::class)

package com.heysada.sanad

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName

// sanad-support's `/sdk/v1` forms, written by hand from its public API cut
// (apps/sites/public-api/sanad.json). The server refuses unknown keys (`extra="forbid"`) on what a
// device sends, so WireTest checks every key sent here against that cut, and
// scripts/check-projects.sh re-runs it when the cut or the service changes. Answers are read leniently (CoreJson ignores keys a newer server adds).

/** The allowlisted context. Only these fields, and the form lists them for the user. */
@Serializable
public data class DeviceContext(
    @SerialName("app_version") val appVersion: String? = null,
    val build: String? = null,
    val os: String? = null,
    @SerialName("os_version") val osVersion: String? = null,
    /** `phone`, `tablet` or `desktop`. */
    @SerialName("device_class") val deviceClass: String? = null,
    /** `en` or `ar`. */
    val language: String? = null,
)

/** One turn with the assistant, exactly as the user saw it. */
@Serializable
public data class Turn(
    /** `user` or `assistant`. */
    val role: String,
    val text: String,
)

@Serializable
public data class TicketIn(
    val message: String,
    val email: String? = null,
    val category: String? = null,
    val conversation: List<Turn>? = null,
    val context: DeviceContext? = null,
    @SerialName("user_id") val userId: String? = null,
    /** What the host app attached when it opened support (an order id, an error code). */
    val attributes: JsonObject? = null,
)

@Serializable
public data class AnswerIn(
    val question: String,
    /** At most 6 recent turns. */
    val history: List<Turn> = emptyList(),
    val language: String? = null,
)

@Serializable
public data class AnswerSource(
    val title: String,
    val url: String? = null,
)

@Serializable
public data class AnswerOut(
    val answered: Boolean,
    val text: String? = null,
    val sources: List<AnswerSource> = emptyList(),
    /** `no_match`, `not_in_content`, `unavailable` or `limit`. */
    val reason: String? = null,
)

@Serializable
public data class SupportConfig(
    val name: String,
    @SerialName("team_name") val teamName: String? = null,
    val languages: List<String> = listOf("en", "ar"),
    /** `off`, `ask` or `attached`. */
    @SerialName("screenshot_mode") val screenshotMode: String = "off",
    val assistant: Boolean? = false,
    /** The contact form, filled from the app's published design (`design/node.v1`). */
    @SerialName("sheet_view") val sheetView: JsonObject? = null,
    /** The design version the form was filled from: the bundle it draws with. */
    @SerialName("design_version") val designVersion: String? = null,
)

@Serializable
public data class TicketCreated(
    val id: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("screenshot_attached") val screenshotAttached: Boolean,
)

/** An image in a message: a signed link that expires (read again for a fresh one). */
@Serializable
public data class Attachment(
    val id: String,
    @SerialName("content_type") val contentType: String,
    val name: String? = null,
    val width: Int,
    val height: Int,
    val url: String,
    @SerialName("expires_at") val expiresAt: String,
)

/** One message of a conversation. `author`: `user`, `agent`, `ai` or `system`. */
@ObjCName("SanadMessage", exact = true)
@Serializable
public data class Message(
    val id: String,
    val author: String,
    val text: String,
    @SerialName("created_at") val createdAt: String,
    val attachments: List<Attachment> = emptyList(),
    /** Set on a live message: the conversation it belongs to. */
    @SerialName("conversation_id") val conversationId: String? = null,
)

/** A conversation as listed: its newest message, how many the user hasn't read, when the team saw it. */
@ObjCName("SanadConversation", exact = true)
@Serializable
public data class Conversation(
    val id: String,
    /** `open` or `closed`. */
    val status: String,
    /** `user` (the user wrote first) or `proactive` (the team did). */
    val origin: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("last_message") val lastMessage: Message? = null,
    val unread: Int = 0,
    @SerialName("agent_seen_at") val agentSeenAt: String? = null,
    val messages: List<Message>? = null,
)

@Serializable
public data class MessageIn(val text: String)

@Serializable
public data class SeenIn(@SerialName("message_id") val messageId: String? = null)

@Serializable
public data class UnreadConversation(val id: String, val unread: Int)

@Serializable
public data class Unread(
    val count: Int,
    val conversations: List<UnreadConversation> = emptyList(),
)

@Serializable
public data class Collection(
    /** Null: the articles in no collection. */
    val name: String? = null,
    val count: Int,
)

/** The messenger's home: the welcome, the team, how soon it replies, the help collections. */
@Serializable
public data class Home(
    val name: String,
    @SerialName("team_name") val teamName: String? = null,
    val language: String,
    val greeting: String? = null,
    @SerialName("team_avatars") val teamAvatars: List<String> = emptyList(),
    /** `minutes`, `hours` or `day`. */
    @SerialName("reply_time") val replyTime: String? = null,
    val collections: List<Collection> = emptyList(),
    val recent: Conversation? = null,
    val unread: Int = 0,
)

@Serializable
public data class ArticleCard(
    val id: String,
    val title: String,
    val excerpt: String,
    val collection: String? = null,
    val url: String? = null,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
public data class Article(
    val id: String,
    val title: String,
    val body: String,
    val collection: String? = null,
    val url: String? = null,
    @SerialName("updated_at") val updatedAt: String,
)

/** A live event's `typing` or `seen`: [by] is `agent` (the team) or `user`. */
@Serializable
public data class LiveMark(
    @SerialName("conversation_id") val conversationId: String,
    val by: String,
    val at: String? = null,
)

@Serializable
public data class LiveStatus(
    @SerialName("conversation_id") val conversationId: String,
    val status: String,
)
