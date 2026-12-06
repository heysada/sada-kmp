@file:OptIn(ExperimentalObjCName::class)

package com.heysada.rafiq.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import ui.view.ViewNode
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName

@Serializable
public data class Chat(
    val id: String,
    val title: String,
    val language: String,
    @SerialName("created_by") val createdBy: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    val archived: Boolean,
    @SerialName("last_seq") val lastSeq: Long,
    /** Messages after the viewer's last read. */
    val unread: Int,
    val version: Long,
    /** Private: its members only; Team: everyone of the client reads and writes it. */
    val visibility: Visibility = Visibility.Private,
    /** The viewer's place in it: its owner, a member, or null (a team chat they read without being in it). */
    val role: MemberRole? = null,
)

/** Who sees a chat: its members only, or everyone of the client (the owner's switch). */
@Serializable(with = VisibilitySerializer::class)
public enum class Visibility { Private, Team, Unknown }

internal object VisibilitySerializer :
    WordSerializer<Visibility>("Visibility", mapOf(Visibility.Private to "private", Visibility.Team to "team"), Visibility.Unknown)

/** Someone of the client a message can mention: in a private chat, the mention lets them in. */
@Serializable
public data class Person(val subject: String, val name: String = "")

@Serializable(with = MemberRoleSerializer::class)
public enum class MemberRole { Owner, Member, Unknown }

internal object MemberRoleSerializer :
    WordSerializer<MemberRole>("MemberRole", mapOf(MemberRole.Owner to "owner", MemberRole.Member to "member"), MemberRole.Unknown)

@Serializable
public data class ChatMember(
    /** The person, in the host's own terms. */
    val subject: String,
    val name: String,
    val role: MemberRole,
    @SerialName("created_at") val createdAt: String,
    /** The first message they read (a mention let them in there); null: all of them. */
    @SerialName("visible_from_seq") val visibleFromSeq: Long? = null,
)

@Serializable(with = RunStatusSerializer::class)
public enum class RunStatus {
    Queued,
    Running,
    Waiting,
    Done,
    Failed,
    Stopped,
    Unknown,
    ;

    /** Still working, or waiting for someone. */
    public val active: Boolean get() = this == Queued || this == Running || this == Waiting
}

internal object RunStatusSerializer : WordSerializer<RunStatus>(
    "RunStatus",
    mapOf(
        RunStatus.Queued to "queued",
        RunStatus.Running to "running",
        RunStatus.Waiting to "waiting",
        RunStatus.Done to "done",
        RunStatus.Failed to "failed",
        RunStatus.Stopped to "stopped",
    ),
    RunStatus.Unknown,
)

/** What a waiting run waits on. */
@Serializable(with = WaitingOnSerializer::class)
public enum class WaitingOn { Confirm, Form, Choices, Text, Client, Unknown }

internal object WaitingOnSerializer : WordSerializer<WaitingOn>(
    "WaitingOn",
    mapOf(
        WaitingOn.Confirm to "confirm",
        WaitingOn.Form to "form",
        WaitingOn.Choices to "choices",
        WaitingOn.Text to "text",
        WaitingOn.Client to "client",
    ),
    WaitingOn.Unknown,
)

/** The HTTP request of a client connection's call, made by the app with its own session. */
@Serializable
public data class ClientRequest(
    val method: String,
    val url: String,
    val query: JsonObject? = null,
    val body: JsonElement? = null,
)

/**
 * A call the app makes itself. With a [request] it is a client connection's call; without one it is
 * one of the app's own tools, found by [name].
 */
@Serializable
public data class ClientCall(
    val id: String,
    val name: String,
    val input: JsonObject,
    val request: ClientRequest? = null,
)

/**
 * What a waiting run waits on. [messageId] and [partId] name the part an answer is for; `Text`: the
 * person's next message to the AI answers; `Client`: the app makes [clientCall].
 */
@Serializable
public data class Waiting(
    val on: WaitingOn,
    @SerialName("message_id") val messageId: String? = null,
    @SerialName("part_id") val partId: String? = null,
    @SerialName("client_call") val clientCall: ClientCall? = null,
)

/** One run of the AI in a chat. */
@Serializable
public data class Run(
    val id: String,
    val status: RunStatus,
    /** What it is doing now, in words for a person. */
    val step: String? = null,
    /** The person it acts for: only they answer what it waits on. */
    @SerialName("started_by") val startedBy: String,
    val waiting: Waiting? = null,
    val error: String? = null,
    @SerialName("created_at") val createdAt: String,
    /** When it started working, after any wait in the queue. */
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("finished_at") val finishedAt: String? = null,
    /** Seconds after [startedAt] it did not work: waiting on a person's answer, then its turn. */
    @SerialName("waited_seconds") val waitedSeconds: Long = 0,
)

/**
 * A thing of the host's product a message can point at (a post, a ticket): [uri] is what names it
 * (`<kind>://<id>`), [title] what a person picks it by.
 */
@Serializable
public data class Thing(
    val uri: String,
    val kind: String,
    val title: String,
    val description: String = "",
)

/** A kind of thing a person can pick from, as the product titles it. */
@Serializable
public data class ThingKind(val kind: String, val title: String)

/** What the viewer can point at: the kinds, and their own things (one kind's, or every kind's newest). */
@Serializable
public data class Things(val kinds: List<ThingKind> = emptyList(), val things: List<Thing> = emptyList())

/** A message with its place in the chat. [version] moves when the message changes. */
@Serializable
public data class MessageEnvelope(
    val seq: Long,
    val version: Long,
    @SerialName("run_id") val runId: String? = null,
    /** An edit or a regenerate replaced it: it is kept, and shown apart. */
    val superseded: Boolean = false,
    val message: Message,
    /** What the message points at. */
    val things: List<Thing> = emptyList(),
    /** Its views (`ui` parts) whose buttons still answer, whether or not a run waits on them. */
    val actionable: List<String> = emptyList(),
)

/**
 * An assistant turn as Rafiq tells it: its messages ([members]), drawn as one answer, and its run's
 * work box ([view], the design's `rafiq.activity`; null: nothing to show) at its top, in place of
 * the parts it shows ([hides], `message id/part id`). [working]: the run works on it now.
 */
@Serializable
public data class TurnOut(
    val key: String,
    @SerialName("run_id") val runId: String,
    val members: List<String>,
    val hides: List<String> = emptyList(),
    val working: Boolean = false,
    val view: ViewNode? = null,
    @SerialName("design_version") val designVersion: String? = null,
)

/** A chat as one read gives it. */
@ObjCName("RafiqConversation", exact = true)
public data class Conversation(
    val chat: Chat,
    val members: List<ChatMember>,
    /** After the read's `after`, oldest first. */
    val messages: List<MessageEnvelope>,
    /** The run working or waiting now, if any. */
    val run: Run?,
    /** Runs waiting behind it. */
    val queued: Int,
    /** The assistant's turns these messages are in. */
    val turns: List<TurnOut> = emptyList(),
    /** A read with a `limit`: older messages are left. */
    val hasMore: Boolean = false,
    /** The reader's own ratings of the assistant's answers, by message id: `up` or `down`. */
    val rated: Map<String, String> = emptyMap(),
)

public data class SendResult(val message: MessageEnvelope, val run: Run?)

/** A message to the team or to the AI. */
@Serializable
public data class OutgoingMessage(
    val text: String = "",
    val to: Audience = Audience.Ai,
    val mentions: List<Mention> = emptyList(),
    /** The ids of files uploaded to this chat. */
    val attachments: List<String> = emptyList(),
    @SerialName("reply_to") val replyTo: String? = null,
    /** The same id twice is one message. Left out, the SDK makes one. */
    @SerialName("request_id") val requestId: String? = null,
    /** What the message points at, ten at most: the AI reads each with its tools. */
    val things: List<ThingRef> = emptyList(),
    /** The app's client tools the run this message starts may call (to the AI only). */
    val tools: List<ToolDeclaration>? = null,
)

/**
 * A client tool as a message declares it: the model may call it by [name]; the run then waits
 * on the app, which runs it on the person's device and sends the result back.
 */
@Serializable
public data class ToolDeclaration(
    val name: String,
    val description: String,
    /** A JSON Schema object of its input. */
    @SerialName("input_schema") val inputSchema: JsonObject,
)

/** A thing as a message names it. */
@Serializable
public data class ThingRef(val uri: String, val title: String = "")

@Serializable(with = FileKindSerializer::class)
public enum class FileKind { Image, Audio, File }

internal object FileKindSerializer :
    WordSerializer<FileKind>("FileKind", mapOf(FileKind.Image to "image", FileKind.Audio to "audio", FileKind.File to "file"), FileKind.File)

@Serializable
public data class ChatFile(
    val id: String,
    val kind: FileKind,
    val name: String,
    val mime: String,
    val size: Long,
    /** Signed for an hour. */
    val url: String,
    /** A voice note's words, in the language they were said. */
    val transcript: String? = null,
)

/** Someone mentioned the viewer, until they read the chat past it. */
@Serializable
public data class MentionNotice(
    val id: String,
    @SerialName("chat_id") val chatId: String,
    @SerialName("chat_title") val chatTitle: String,
    @SerialName("message_id") val messageId: String,
    val seq: Long,
    @SerialName("author_name") val authorName: String,
    val text: String,
    @SerialName("created_at") val createdAt: String,
)

/** A person to put in a chat. */
@Serializable
public data class NewMember(val subject: String, val name: String = "")
