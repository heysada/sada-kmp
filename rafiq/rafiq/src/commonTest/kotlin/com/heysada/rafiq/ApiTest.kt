package com.heysada.rafiq

import com.heysada.rafiq.model.Change
import com.heysada.rafiq.model.PartAnswer
import com.heysada.rafiq.model.SettingsChange
import com.heysada.rafiq.model.SkillInput
import com.heysada.rafiq.net.RafiqException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ApiTest {
    private val settings = """{"language":"ar","assistant_name":null,"instructions":null}"""

    @Test
    fun skillsSaveTheCompleteAggregateWithARevision() = runTest {
        val reply = """{"id":"s1","revision":2,"name":"Refunds","content":"Refund information","facts":"14 days",""" +
            """"trigger_words":[],"apply_to":["text"],"when":"always","status":"active","source":"sdk"}"""
        val (engine, seen) = engine { json(reply) }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val input = SkillInput(name = "Refunds", content = "Refund information", facts = "14 days")
        val saved = rafiq.api.updateSkill("s1", 1, input)
        assertEquals(2, saved.revision)
        val request = seen.single()
        assertEquals("PUT", request.method)
        assertEquals("/v1/skills/s1", request.path)
        val body = Json.parseToJsonElement(request.body).jsonObject
        assertEquals(setOf("name", "content", "facts", "trigger_words", "apply_to", "when", "status", "revision"), body.keys)
        assertEquals(JsonPrimitive(1), body["revision"])
    }

    @Test
    fun a401AsksForTheSessionAgainOnce() = runTest {
        var minted = 0
        val (engine, seen) = engine { s ->
            if (s.auth == "Bearer t1") json("""{"detail":"expired"}""", HttpStatusCode.Unauthorized) else json(settings)
        }
        val rafiq = Rafiq.init("https://a.example/", session = { "t${++minted}" }, engine = engine)
        assertEquals("ar", rafiq.api.settings().language)
        assertEquals(listOf("Bearer t1", "Bearer t2"), seen.map { it.auth })
        // The new token is kept: the next call doesn't ask again.
        rafiq.api.settings()
        assertEquals(2, minted)
    }

    @Test
    fun everyCallSaysTheDevicesTimeZone() = runTest {
        val (engine, seen) = engine { json(settings) }
        val rafiq = Rafiq.init("https://a.example/", session = { "t1" }, engine = engine)
        rafiq.api.settings()
        assertEquals(com.heysada.rafiq.chat.deviceTimeZone(), seen.single().zone)
        assertEquals(null, com.heysada.rafiq.chat.timeZoneOrNull("Asia/Riyadh; x"))
        assertEquals("Asia/Riyadh", com.heysada.rafiq.chat.timeZoneOrNull("Asia/Riyadh"))
    }

    @Test
    fun aSecond401IsTheCallersAndAsksOnlyOnce() = runTest {
        var minted = 0
        val (engine, seen) = engine { json("""{"detail":"no session"}""", HttpStatusCode.Unauthorized) }
        val rafiq = Rafiq.init("https://a.example", session = { "t${++minted}" }, engine = engine)
        val e = assertFailsWith<RafiqException> { rafiq.api.settings() }
        assertEquals(401, e.status)
        assertEquals("no session", e.message)
        assertEquals(2, seen.size)
        assertEquals(2, minted)
    }

    @Test
    fun aSendCarriesItsAudienceAndARequestId() = runTest {
        val (engine, seen) = engine {
            json("""{"message":${envelopeJson()},"run":$RUN_JSON}""", HttpStatusCode.Created)
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val sent = rafiq.api.send(CHAT, com.heysada.rafiq.model.OutgoingMessage("hi"))
        assertEquals("r1", sent.run?.id)
        val body = Json.parseToJsonElement(seen.single().body).jsonObject
        assertEquals("ai", body["to"]?.jsonPrimitive?.content)
        assertNotNull(body["request_id"])
        assertEquals("/v1/chats/$CHAT/messages", seen.single().path)
    }

    @Test
    fun anAnswerAlwaysWritesItsValueEvenNull() = runTest {
        val (engine, seen) = engine { json(RUN_JSON) }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        rafiq.api.answer(CHAT, PartAnswer("m1", "p1", JsonNull))
        assertEquals(
            Json.parseToJsonElement("""{"message_id":"m1","part_id":"p1","value":null}"""),
            Json.parseToJsonElement(seen.single().body),
        )
    }

    @Test
    fun aSettingsChangeSendsOnlyWhatChangesAndNullClears() = runTest {
        val (engine, seen) = engine { json(settings) }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        rafiq.api.updateSettings(SettingsChange(assistantName = Change.Set("Noor"), instructions = Change.Clear))
        assertEquals("PATCH", seen.single().method)
        assertEquals(
            Json.parseToJsonElement("""{"assistant_name":"Noor","instructions":null}"""),
            Json.parseToJsonElement(seen.single().body),
        )
    }

    @Test
    fun anUploadIsTheRawBodyWithItsType() = runTest {
        val (engine, seen) = engine {
            json("""{"id":"f1","kind":"image","name":"a b.png","mime":"image/png","size":3,"url":"/v1/chats/files/s"}""", HttpStatusCode.Created)
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val file = rafiq.api.upload(CHAT, "a b.png", "image/png", byteArrayOf(1, 2, 3))
        assertEquals("f1", file.id)
        assertEquals("https://a.example/v1/chats/files/s", rafiq.api.resolveUrl(file.url))
        val s = seen.single()
        assertEquals("image/png", s.contentType)
        assertEquals(3, s.body.length)
        assertTrue(s.query.startsWith("name=a"))
    }

    @Test
    fun thingsAreListedByKindAndAMessageNamesTheOnesItPointsAt() = runTest {
        val listed = """{"kinds":[{"kind":"post","title":"A post"}],"things":[{"uri":"post://p1","kind":"post","title":"Launch","description":"draft · en"}]}"""
        val pointing = envelopeJson().dropLast(1) + ""","things":[{"uri":"post://p1","kind":"post","title":"Launch"}]}"""
        val (engine, seen) = engine { s ->
            if (s.path == "/v1/things") json(listed) else json("""{"message":$pointing,"run":null}""", HttpStatusCode.Created)
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        assertEquals("", seen.also { rafiq.api.things() }.single().query)
        val found = rafiq.api.things(kind = "post", query = "lau nch")
        assertEquals("kind=post&q=lau+nch", seen.last().query.replace("%20", "+"))
        assertEquals(listOf("Launch" to "draft · en"), found.things.map { it.title to it.description })
        assertEquals("A post", found.kinds.single().title)

        val message = com.heysada.rafiq.model.OutgoingMessage("about this", things = listOf(com.heysada.rafiq.model.ThingRef("post://p1", "Launch")))
        val sent = rafiq.api.send(CHAT, message)
        val body = Json.parseToJsonElement(seen.last().body).jsonObject
        assertEquals("""[{"uri":"post://p1","title":"Launch"}]""", body["things"].toString())
        assertEquals("post://p1", sent.message.things.single().uri)
        // A message that points at nothing says nothing about things.
        rafiq.api.send(CHAT, com.heysada.rafiq.model.OutgoingMessage("hi"))
        assertTrue("things" !in Json.parseToJsonElement(seen.last().body).jsonObject)
    }

    @Test
    fun theReadAfterAndEveryRouteGoesWhereTheContractSays() = runTest {
        val conversation = """{"chat":${chatJson()},"members":[],"messages":[${envelopeJson()},{"seq":2,"version":1,"message":{"broken":true}}],"run":null,"queued":0}"""
        val (engine, seen) = engine { s ->
            when {
                s.path == "/v1/chats/$CHAT" && s.method == "GET" -> json(conversation)
                s.path.endsWith("/regenerate") || s.path.endsWith("/stop") || s.path.endsWith("/tool-result") -> json(RUN_JSON)
                s.path.endsWith("/teach") -> json("""{"id":"k","title":"t","facts":"f","enabled":true,"source":"chat"}""")
                s.path.startsWith("/v1/chats/$CHAT/members/") || s.path.endsWith("/read") -> json("", HttpStatusCode.NoContent)
                s.path == "/v1/chats/$CHAT" && s.method == "DELETE" -> json("", HttpStatusCode.NoContent)
                else -> json("[]")
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        val read = rafiq.api.chat(CHAT, after = 7)
        // A message this build can't read is left out, not the chat.
        assertEquals(1, read.messages.size)
        rafiq.api.regenerate(CHAT, "m1")
        rafiq.api.stopRun(CHAT, "r1")
        rafiq.api.toolResult(CHAT, "r1", "c1", "{}", isError = true)
        rafiq.api.teach(CHAT, "m1")
        rafiq.api.removeMember(CHAT, "a/b c")
        rafiq.api.markRead(CHAT, 4)
        rafiq.api.mentions()
        rafiq.api.deleteChat(CHAT)
        assertEquals(
            listOf(
                "GET /v1/chats/$CHAT after=7",
                "POST /v1/chats/$CHAT/messages/m1/regenerate ",
                "POST /v1/chats/$CHAT/runs/r1/stop ",
                "POST /v1/chats/$CHAT/runs/r1/tool-result ",
                "POST /v1/chats/$CHAT/messages/m1/teach ",
                "DELETE /v1/chats/$CHAT/members/a%2Fb%20c ",
                "POST /v1/chats/$CHAT/read ",
                "GET /v1/mentions ",
                "DELETE /v1/chats/$CHAT ",
            ),
            seen.map { "${it.method} ${it.path} ${it.query}" },
        )
        assertEquals(JsonPrimitive(true), (Json.parseToJsonElement(seen[3].body) as JsonObject)["is_error"])
    }
}

internal fun chatJson() = """{"id":"$CHAT","title":"","language":"en","created_by":"u-1","created_at":"t","updated_at":"t","archived":false,"last_seq":1,"unread":0,"version":1}"""

internal fun envelopeJson(seq: Long = 1, version: Long = 1, id: String = "1b4e28ba-2fa1-11d2-883f-0016d3cca427", runId: String? = null) =
    """{"seq":$seq,"version":$version,"run_id":${runId?.let { "\"$it\"" }},"superseded":false,"message":{"id":"$id","chat_id":"$CHAT",""" +
        """"author":{"type":"assistant"},"audience":"ai","mentions":[],"parts":[{"id":"t","type":"text","markdown":"v$version"}],"created_at":"t"}}"""
