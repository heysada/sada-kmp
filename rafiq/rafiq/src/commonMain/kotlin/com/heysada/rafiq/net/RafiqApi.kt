package com.heysada.rafiq.net

import com.heysada.rafiq.model.AppInfo
import com.heysada.rafiq.model.Change
import com.heysada.rafiq.model.Chat
import com.heysada.rafiq.model.ChatFile
import com.heysada.rafiq.model.ChatMember
import com.heysada.rafiq.model.ClientSettings
import com.heysada.rafiq.model.ConnectionTool
import com.heysada.rafiq.model.Conversation
import com.heysada.rafiq.model.KnowledgeEntry
import com.heysada.rafiq.model.MentionNotice
import com.heysada.rafiq.model.MessageEnvelope
import com.heysada.rafiq.model.NewMember
import com.heysada.rafiq.model.OutgoingMessage
import com.heysada.rafiq.model.PartAnswer
import com.heysada.rafiq.model.Person
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.SendResult
import com.heysada.rafiq.model.SessionInfo
import com.heysada.rafiq.model.SettingsChange
import com.heysada.rafiq.model.Skill
import com.heysada.rafiq.model.SkillInput
import com.heysada.rafiq.model.Things
import com.heysada.rafiq.model.TurnOut
import com.heysada.rafiq.model.Visibility
import io.ktor.http.HttpMethod
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import ui.view.BundleAnswer
import kotlin.uuid.Uuid

/**
 * Every route a session has: its chats, the app's look, the client's settings and knowledge. Each
 * call throws [RafiqException] when the server refuses it.
 */
@Suppress("TooManyFunctions")
public class RafiqApi internal constructor(private val http: Http) {

    private val events = EventStream(http)
    private val skillWire = Json(RafiqJson) { encodeDefaults = true }

    // -- the app, the session, the client's settings and knowledge

    /**
     * The app's design (`design/bundle.v1`), as the service sent it: with the [etag] held, a 304
     * says it is the same; a 503 (design can't be read now) throws, as any refusal.
     */
    public suspend fun designBundle(etag: String? = null): BundleAnswer {
        val (status, text, tag) = http.revalidate("/v1/design/bundle", etag)
        return BundleAnswer(status, text, tag)
    }

    public suspend fun app(): AppInfo = read(AppInfo.serializer(), http.call(HttpMethod.Get, "/v1/app"))

    public suspend fun session(): SessionInfo = read(SessionInfo.serializer(), http.call(HttpMethod.Get, "/v1/sessions/me"))

    /** The tools the session's app and client can use. */
    public suspend fun tools(): List<ConnectionTool> =
        read(ListSerializer(ConnectionTool.serializer()), http.call(HttpMethod.Get, "/v1/connections/tools"))

    public suspend fun settings(): ClientSettings = read(ClientSettings.serializer(), http.call(HttpMethod.Get, "/v1/settings"))

    /** Changes only what [change] names; [Change.Clear] sends a null, which puts the app's value back. */
    public suspend fun updateSettings(change: SettingsChange): ClientSettings {
        val body = buildJsonObject {
            fun field(key: String, value: Change<String>) {
                when (value) {
                    Change.Keep -> Unit
                    Change.Clear -> put(key, JsonNull)
                    is Change.Set -> put(key, value.value)
                }
            }
            field("language", change.language)
            field("assistant_name", change.assistantName)
            field("instructions", change.instructions)
        }
        return read(ClientSettings.serializer(), http.call(HttpMethod.Patch, "/v1/settings", body = Body.Json(body)))
    }

    public suspend fun skills(): List<Skill> =
        read(ListSerializer(Skill.serializer()), http.call(HttpMethod.Get, "/v1/skills"))

    public suspend fun addSkill(skill: SkillInput): Skill =
        read(Skill.serializer(), http.call(HttpMethod.Post, "/v1/skills", body = Body.Json(skillWire.encodeToJsonElement(SkillInput.serializer(), skill))))

    public suspend fun updateSkill(id: String, revision: Int, skill: SkillInput): Skill {
        val fields = skillWire.encodeToJsonElement(SkillInput.serializer(), skill).jsonObject
        val body = JsonObject(fields + ("revision" to JsonPrimitive(revision)))
        return read(Skill.serializer(), http.call(HttpMethod.Put, "/v1/skills/$id", body = Body.Json(body)))
    }

    public suspend fun knowledge(): List<KnowledgeEntry> =
        read(ListSerializer(KnowledgeEntry.serializer()), http.call(HttpMethod.Get, "/v1/knowledge"))

    public suspend fun addKnowledge(title: String, facts: String, enabled: Boolean = true): KnowledgeEntry =
        read(KnowledgeEntry.serializer(), http.call(HttpMethod.Post, "/v1/knowledge", body = Body.Json(entry(title, facts, enabled))))

    /** Changes an entry, or switches it off ([enabled] false): an entry is never deleted. */
    public suspend fun updateKnowledge(id: String, title: String, facts: String, enabled: Boolean): KnowledgeEntry =
        read(KnowledgeEntry.serializer(), http.call(HttpMethod.Put, "/v1/knowledge/$id", body = Body.Json(entry(title, facts, enabled))))

    // -- chats and their people

    public suspend fun chats(archived: Boolean = false, limit: Int? = null): List<Chat> =
        read(ListSerializer(Chat.serializer()), http.call(HttpMethod.Get, "/v1/chats", mapOf("archived" to archived, "limit" to limit)))

    public suspend fun createChat(title: String = "", language: String? = null, members: List<NewMember> = emptyList()): Conversation {
        val body = buildJsonObject {
            put("title", title)
            if (language != null) put("language", language)
            put("members", RafiqJson.encodeToJsonElement(ListSerializer(NewMember.serializer()), members))
        }
        return conversation(http.call(HttpMethod.Post, "/v1/chats", body = Body.Json(body)))
    }

    /**
     * The chat with its messages after [after] (a `seq`). With [afterVersion], every message that
     * changed after that version of the chat instead, new or not: what a stream that dropped
     * didn't say. Both go, so a server that doesn't know the version still answers from [after].
     * With [limit], only the latest that many, before the `seq` [before] when given:
     * [Conversation.hasMore] tells if older ones are left.
     */
    public suspend fun chat(
        chatId: String,
        after: Long = 0,
        afterVersion: Long? = null,
        limit: Int? = null,
        before: Long? = null,
    ): Conversation =
        conversation(
            http.call(
                HttpMethod.Get,
                "/v1/chats/$chatId",
                mapOf("after" to after.takeIf { it > 0 }, "after_version" to afterVersion, "limit" to limit, "before" to before),
            ),
        )

    /**
     * Renames, archives, or (the owner only) switches who sees the chat: [Visibility.Team] opens it
     * to everyone of the client, [Visibility.Private] closes it to its members.
     */
    public suspend fun updateChat(
        chatId: String,
        title: String? = null,
        archived: Boolean? = null,
        visibility: Visibility? = null,
    ): Chat {
        val body = buildJsonObject {
            if (title != null) put("title", title)
            if (archived != null) put("archived", archived)
            when (visibility) {
                Visibility.Private -> put("visibility", "private")
                Visibility.Team -> put("visibility", "team")
                Visibility.Unknown, null -> Unit
            }
        }
        return read(Chat.serializer(), http.call(HttpMethod.Patch, "/v1/chats/$chatId", body = Body.Json(body)))
    }

    public suspend fun members(chatId: String): List<ChatMember> =
        read(ListSerializer(ChatMember.serializer()), http.call(HttpMethod.Get, "/v1/chats/$chatId/members"))

    public suspend fun addMember(chatId: String, member: NewMember): ChatMember = read(
        ChatMember.serializer(),
        http.call(HttpMethod.Post, "/v1/chats/$chatId/members", body = Body.Json(RafiqJson.encodeToJsonElement(NewMember.serializer(), member))),
    )

    /** The owner's: deletes the chat with everything in it, for everyone. Anyone else leaves it ([removeMember]). */
    public suspend fun deleteChat(chatId: String) {
        http.call(HttpMethod.Delete, "/v1/chats/$chatId")
    }

    /** The owner removes someone; anyone may remove themselves (leave). */
    public suspend fun removeMember(chatId: String, subject: String) {
        http.call(HttpMethod.Delete, "/v1/chats/$chatId/members/${subject.encodePathSegment()}")
    }

    /** The viewer has read the chat up to [seq]. */
    public suspend fun markRead(chatId: String, seq: Long) {
        http.call(HttpMethod.Post, "/v1/chats/$chatId/read", body = Body.Json(buildJsonObject { put("seq", seq) }))
    }

    /** The viewer is writing in the chat: the others see it for a few seconds (send it at most every few seconds). */
    public suspend fun typing(chatId: String) {
        http.call(HttpMethod.Post, "/v1/chats/$chatId/typing")
    }

    /** Messages that mention the viewer and they haven't read past. */
    public suspend fun mentions(limit: Int? = null): List<MentionNotice> =
        read(ListSerializer(MentionNotice.serializer()), http.call(HttpMethod.Get, "/v1/mentions", mapOf("limit" to limit)))

    /** The people of the client a message can mention, in or out of the chat, by name or id. */
    public suspend fun people(query: String = "", limit: Int? = null): List<Person> = read(
        ListSerializer(Person.serializer()),
        http.call(HttpMethod.Get, "/v1/people", mapOf("q" to query.ifBlank { null }, "limit" to limit)),
    )

    /**
     * What the viewer can point at in a message: the kinds the product lets them pick from and
     * their own things. Without [query], the newest (of every kind, or of [kind]); with it, the
     * things whose titles hold every word of it, in any order or in part, ranked by the server
     * (across every kind unless [kind] names one).
     */
    public suspend fun things(kind: String? = null, query: String = ""): Things =
        read(Things.serializer(), http.call(HttpMethod.Get, "/v1/things", mapOf("kind" to kind, "q" to query.ifBlank { null })))

    // -- messages

    /**
     * Writes to the team or to the AI. The message goes with a `request_id` (the SDK makes one when
     * [message] has none), so a send repeated after a lost answer is still one message.
     */
    public suspend fun send(chatId: String, message: OutgoingMessage): SendResult {
        val stamped = if (message.requestId != null) message else message.copy(requestId = Uuid.random().toString())
        val body = buildJsonObject {
            RafiqJson.encodeToJsonElement(OutgoingMessage.serializer(), stamped).jsonObject.forEach { (key, value) -> put(key, value) }
            // The server reads a missing `to` as the AI: say which one every time.
            put("to", RafiqJson.encodeToJsonElement(com.heysada.rafiq.model.Audience.serializer(), stamped.to))
        }
        return sent(http.call(HttpMethod.Post, "/v1/chats/$chatId/messages", body = Body.Json(body)))
    }

    /** Edits one's own message. [rerun]: what came after it is set aside and the AI answers again. */
    public suspend fun editMessage(chatId: String, messageId: String, text: String, rerun: Boolean = false): SendResult {
        val body = buildJsonObject {
            put("text", text)
            put("rerun", rerun)
        }
        return sent(http.call(HttpMethod.Patch, "/v1/chats/$chatId/messages/$messageId", body = Body.Json(body)))
    }

    /** Sets the latest answer aside and asks again. */
    public suspend fun regenerate(chatId: String, messageId: String): Run =
        read(Run.serializer(), http.call(HttpMethod.Post, "/v1/chats/$chatId/messages/$messageId/regenerate"))

    /** The person's thumbs `up` or `down` on one of the assistant's answers; null takes it back. */
    public suspend fun rate(chatId: String, messageId: String, value: String?, comment: String = "") {
        val path = "/v1/chats/$chatId/messages/$messageId/rating"
        if (value == null) {
            http.call(HttpMethod.Delete, path)
        } else {
            http.call(
                HttpMethod.Put,
                path,
                body = Body.Json(
                    buildJsonObject {
                        put("value", value)
                        put("comment", comment)
                    },
                ),
            )
        }
    }

    /** Saves a message as something the assistant knows; teaching one message twice keeps one entry. */
    public suspend fun teach(chatId: String, messageId: String, title: String? = null): KnowledgeEntry {
        val body = buildJsonObject { if (title != null) put("title", title) }
        return read(KnowledgeEntry.serializer(), http.call(HttpMethod.Post, "/v1/chats/$chatId/messages/$messageId/teach", body = Body.Json(body)))
    }

    /** Answers the part a run waits on. */
    public suspend fun answer(chatId: String, answer: PartAnswer): Run {
        // A null answer is still an answer: the value is always written.
        val body = buildJsonObject {
            put("message_id", answer.messageId)
            put("part_id", answer.partId)
            put("value", answer.value)
        }
        return read(Run.serializer(), http.call(HttpMethod.Post, "/v1/chats/$chatId/answers", body = Body.Json(body)))
    }

    // -- runs

    /** The app's answer to the call a run handed it. */
    public suspend fun toolResult(chatId: String, runId: String, callId: String, content: String, isError: Boolean = false): Run {
        val body = buildJsonObject {
            put("id", callId)
            put("content", content)
            put("is_error", isError)
        }
        return read(Run.serializer(), http.call(HttpMethod.Post, "/v1/chats/$chatId/runs/$runId/tool-result", body = Body.Json(body)))
    }

    /** Takes back one's newest message and what its run wrote after it; one's runs stop (Escape). */
    public suspend fun unsend(chatId: String, messageId: String): MessageEnvelope =
        read(MessageEnvelope.serializer(), http.call(HttpMethod.Post, "/v1/chats/$chatId/messages/$messageId/unsend"))

    public suspend fun stopRun(chatId: String, runId: String): Run =
        read(Run.serializer(), http.call(HttpMethod.Post, "/v1/chats/$chatId/runs/$runId/stop"))

    // -- files

    /** Uploads an image, a file or a voice note (10 MB at most); a message attaches it by its id. */
    public suspend fun upload(chatId: String, name: String, contentType: String, bytes: ByteArray, durationMillis: Long? = null): ChatFile = read(
        ChatFile.serializer(),
        http.call(
            HttpMethod.Post,
            "/v1/chats/$chatId/files",
            mapOf("name" to name, "duration_ms" to durationMillis),
            Body.Raw(bytes, contentType),
        ),
    )

    /** A file link as one the app can open: the server may give it relative to itself. */
    public fun resolveUrl(url: String): String = resolveUrl(http.baseUrl, url)

    // -- events

    /** One connection to the chat's stream. See [com.heysada.rafiq.chat.ChatSession] for the one that reconnects. */
    public fun events(chatId: String): Flow<ChatEvent> = events.connect(chatId)

    /** One connection to the stream of the viewer's chat list. See [com.heysada.rafiq.chat.ChatListSession] for the one that reconnects. */
    public fun chatListEvents(): Flow<ChatListEvent> = events.connectList()

    private fun <T> read(serializer: DeserializationStrategy<T>, text: String): T = try {
        RafiqJson.decodeFromString(serializer, text)
    } catch (e: kotlinx.serialization.SerializationException) {
        throw RafiqException(0, "unreadable", "The server's answer could not be read", e)
    }

    private fun sent(text: String): SendResult {
        val raw = read(JsonObject.serializer(), text)
        val message = read(MessageEnvelope.serializer(), raw.getValue("message").toString())
        val run = raw["run"]?.takeIf { it !is JsonNull }?.let { RafiqJson.decodeFromJsonElement(Run.serializer(), it) }
        return SendResult(message, run)
    }

    /** A message this build can't read (a newer contract) is left out, not the whole chat with it. */
    private fun conversation(text: String): Conversation {
        val raw = read(JsonObject.serializer(), text)
        return try {
            Conversation(
                chat = RafiqJson.decodeFromJsonElement(Chat.serializer(), raw.getValue("chat")),
                members = RafiqJson.decodeFromJsonElement(ListSerializer(ChatMember.serializer()), raw.getValue("members")),
                messages = raw.getValue("messages").jsonArray.mapNotNull(::envelope),
                run = raw["run"]?.takeIf { it !is JsonNull }?.let { RafiqJson.decodeFromJsonElement(Run.serializer(), it) },
                queued = (raw["queued"] as? JsonPrimitive)?.jsonPrimitive?.int ?: 0,
                turns = (raw["activities"] as? JsonArray)?.mapNotNull(::turn).orEmpty(),
                hasMore = (raw["has_more"] as? JsonPrimitive)?.booleanOrNull ?: false,
                rated = (raw["rated"] as? JsonObject)
                    ?.mapNotNull { (id, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { id to it } }
                    ?.toMap()
                    .orEmpty(),
            )
        } catch (e: kotlinx.serialization.SerializationException) {
            throw RafiqException(0, "unreadable", "The server's answer could not be read", e)
        } catch (e: NoSuchElementException) {
            throw RafiqException(0, "unreadable", "The server's answer could not be read", e)
        }
    }

    private fun envelope(raw: JsonElement): MessageEnvelope? =
        runCatching { RafiqJson.decodeFromJsonElement(MessageEnvelope.serializer(), raw) }.getOrNull()

    private fun turn(raw: JsonElement): TurnOut? =
        runCatching { RafiqJson.decodeFromJsonElement(TurnOut.serializer(), raw) }.getOrNull()

    private fun entry(title: String, facts: String, enabled: Boolean) = buildJsonObject {
        put("title", title)
        put("facts", facts)
        put("enabled", enabled)
    }
}

private const val HEX = 16
private const val BYTE = 0xFF
private const val ASCII = 128

/** [this] as one path segment: everything but unreserved characters is percent-encoded. */
internal fun String.encodePathSegment(): String = buildString {
    for (byte in this@encodePathSegment.encodeToByteArray()) {
        val code = byte.toInt() and BYTE
        val char = code.toChar()
        if (code < ASCII && (char.isLetterOrDigit() || char in "-._~")) {
            append(char)
        } else {
            append('%').append(code.toString(HEX).uppercase().padStart(2, '0'))
        }
    }
}
