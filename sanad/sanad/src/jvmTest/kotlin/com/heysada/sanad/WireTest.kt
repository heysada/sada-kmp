package com.heysada.sanad

import com.heysada.core.CoreJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The drift gate: sanad-support refuses unknown keys (`extra="forbid"`), so every key this SDK sends
// must be in the schema, every required key must be sent, and every enum value must be allowed; and
// every key it reads must be in what the service answers. It reads the public cut
// (apps/sites/public-api/sanad.json, scripts/public_openapi.py), never the service's whole spec:
// the SDK's public mirror carries what its tests read. scripts/check-projects.sh re-runs this when
// the cut or services/sanad-support changes.
class WireTest {
    private val schemas: JsonObject =
        CoreJson
            .parseToJsonElement(File(System.getProperty("support.openapi")!!).readText())
            .jsonObject.getValue("components")
            .jsonObject.getValue("schemas")
            .jsonObject

    private fun schema(name: String): JsonObject = schemas.getValue(name).jsonObject

    private fun props(name: String): JsonObject = schema(name).getValue("properties").jsonObject

    private fun required(name: String): List<String> = schema(name)["required"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

    /** The enum a property allows (directly, or inside an `anyOf` with null), or null for free text. */
    private fun enumOf(prop: JsonObject): List<String>? {
        val enum = prop["enum"] ?: prop["anyOf"]?.jsonArray?.firstNotNullOfOrNull { it.jsonObject["enum"] }
        return enum?.jsonArray?.map { it.jsonPrimitive.content }
    }

    private fun <T> sent(
        serializer: KSerializer<T>,
        value: T,
    ): JsonObject = CoreJson.encodeToJsonElement(serializer, value).jsonObject

    private fun conforms(
        name: String,
        sent: JsonObject,
    ) {
        val allowed = props(name)
        for ((k, v) in sent) {
            assertTrue(k in allowed, "$name: a key the server would refuse: $k")
            val values = enumOf(allowed.getValue(k).jsonObject)
            if (values != null && v is JsonPrimitive && v.isString) assertTrue(v.content in values, "$name.$k = ${v.content}")
        }
        for (k in required(name)) assertTrue(k in sent, "$name: a required key is not sent: $k")
    }

    private val context = DeviceContext("4.2.0", "420", "android", "15", "phone", "ar")
    private val turn = Turn("assistant", "hi")

    @Test fun `every key a ticket sends is in TicketIn, with the context and turns it nests`() {
        val ticket =
            TicketIn(
                "m",
                "a@b.co",
                "payment_failed",
                listOf(Turn("user", "q"), turn),
                context,
                userId = "u-1",
                attributes = cleanAttributes(mapOf("order_id" to "A-1", "amount" to 12.5)),
            )
        conforms("TicketIn", sent(TicketIn.serializer(), ticket))
        conforms("DeviceContext", sent(DeviceContext.serializer(), context))
        ticket.conversation!!.forEach { conforms("Turn", sent(Turn.serializer(), it)) }
        // A minimal ticket leaves the optional keys out rather than sending nulls.
        assertEquals(setOf("message"), sent(TicketIn.serializer(), TicketIn("m")).keys)
        // What is queued reads back the same.
        assertEquals(ticket, CoreJson.decodeFromJsonElement(TicketIn.serializer(), sent(TicketIn.serializer(), ticket)))
    }

    @Test fun `a question, a reply and a read mark send only their schema's keys`() {
        conforms("AnswerIn", sent(AnswerIn.serializer(), AnswerIn("q", listOf(turn), "en")))
        conforms("MessageIn", sent(MessageIn.serializer(), MessageIn("hello")))
        conforms("SeenIn", sent(SeenIn.serializer(), SeenIn("m-1")))
        conforms("SeenIn", sent(SeenIn.serializer(), SeenIn()))
        for (l in SupportLanguage.entries) assertTrue(l.code in enumOf(props("DeviceContext").getValue("language").jsonObject)!!)
        // An image goes as the form's file and its words.
        val form = props("Body_post_attachment_sdk_v1_conversations__conversation_id__attachments_post")
        assertTrue("file" in form && "text" in form)
        assertTrue("payload" in props("Body_create_ticket_sdk_v1_tickets_post") && "screenshot" in props("Body_create_ticket_sdk_v1_tickets_post"))
    }

    /** Every key [serializer] reads is one [name] answers, and every required one is read. */
    private fun reads(
        name: String,
        serializer: KSerializer<*>,
        skip: Set<String> = emptySet(),
    ) {
        val d = serializer.descriptor
        val ours = (0 until d.elementsCount).map { d.getElementName(it) }.toSet() - skip
        val theirs = props(name).keys
        for (k in ours) assertTrue(k in theirs, "$name: the SDK reads $k, the service doesn't answer it")
        for (k in required(name)) assertTrue(k in ours, "$name: the SDK doesn't read the required $k")
    }

    @Test fun `what the SDK reads exists in the answers`() {
        reads("ConfigOut", SupportConfig.serializer(), skip = emptySet())
        reads("AnswerOut", AnswerOut.serializer())
        reads("TicketCreatedOut", TicketCreated.serializer())
        reads("AttachmentLink", Attachment.serializer())
        // A message heard live carries its conversation; a listed one doesn't.
        reads("sanad_support__sdk__conversations__MessageOut", Message.serializer(), skip = setOf("conversation_id"))
        // The list and the thread are one form: the thread adds its messages.
        reads("ConversationDetail", Conversation.serializer())
        reads("ConversationOut", Conversation.serializer(), skip = setOf("messages"))
        reads("UnreadOut", Unread.serializer())
        reads("UnreadConversation", UnreadConversation.serializer())
        reads("HomeOut", Home.serializer())
        reads("CollectionOut", Collection.serializer())
        reads("ArticleCardOut", ArticleCard.serializer())
        reads("ArticleViewOut", Article.serializer())
        assertTrue(enumOf(props("AnswerOut").getValue("reason").jsonObject)!!.containsAll(listOf("unavailable", "limit")))
        assertEquals(listOf("minutes", "hours", "day"), enumOf(props("HomeOut").getValue("reply_time").jsonObject))
        assertEquals(listOf("user", "agent", "ai", "system"), enumOf(props("sanad_support__sdk__conversations__MessageOut").getValue("author").jsonObject))
    }

    @Test fun `the live stream's routes and headers are the service's`() {
        val paths = CoreJson.parseToJsonElement(File(System.getProperty("support.openapi")!!).readText()).jsonObject.getValue("paths").jsonObject
        val events = paths.getValue("/sdk/v1/events").jsonObject.getValue("get").jsonObject
        val headers = events.getValue("parameters").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }
        assertTrue(headers.containsAll(listOf("Last-Event-ID", "X-App-Key", "X-App-Install", "X-User-Token")))
        for (p in listOf("/sdk/v1/home", "/sdk/v1/articles", "/sdk/v1/articles/{article_id}", "/sdk/v1/unread", "/sdk/v1/conversations/{conversation_id}/seen")) {
            assertTrue(p in paths, p)
        }
    }

    @Test fun `explicit nulls read as null, never as the text null`() {
        val config =
            CoreJson.decodeFromString(
                SupportConfig.serializer(),
                """{"name":"Wallet","team_name":null,"languages":["en"],"screenshot_mode":"off","assistant":null,"sheet_view":null,"design_version":null}""",
            )
        assertNull(config.teamName)
        assertNull(config.assistant)
        val answer = CoreJson.decodeFromString(AnswerOut.serializer(), """{"answered":false,"text":null,"sources":[{"title":"T","url":null}],"reason":null}""")
        assertNull(answer.text)
        assertNull(answer.sources.single().url)
        val unknown: JsonElement = JsonArray(emptyList())
        assertEquals(null, (unknown as? JsonPrimitive)?.contentOrNull)
    }
}
