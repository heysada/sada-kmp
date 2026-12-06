package com.heysada.rafiq

import com.heysada.rafiq.chat.ClientCalls
import com.heysada.rafiq.chat.ClientResponse
import com.heysada.rafiq.chat.ClientTool
import com.heysada.rafiq.chat.KtorClientCaller
import com.heysada.rafiq.chat.ToolOutcome
import com.heysada.rafiq.chat.hostUrl
import com.heysada.rafiq.model.ClientCall
import com.heysada.rafiq.model.ClientRequest
import com.heysada.rafiq.model.OutgoingMessage
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.model.RunStatus
import com.heysada.rafiq.model.ToolDeclaration
import com.heysada.rafiq.model.Waiting
import com.heysada.rafiq.model.WaitingOn
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ClientCallsTest {
    private val request = ClientRequest("POST", "/accounts/a1/transfers", buildJsonObject { put("dry", true) }, buildJsonObject { put("amount", 250) })
    private val call = ClientCall("c1", "transfer", JsonObject(emptyMap()), request)

    @Test
    fun aRequestGoesToTheHostsCallerAndItsBodyIsTheResult() = runTest {
        val made = mutableListOf<ClientRequest>()
        val calls = ClientCalls({
            made += it
            ClientResponse(201, """{"id":"t9"}""")
        }, emptyMap())
        val outcomes = mutableListOf<ToolOutcome>()
        calls.handle(call) { outcomes += it }
        assertEquals(listOf(request), made)
        assertEquals(listOf(ToolOutcome("""{"id":"t9"}""", false)), outcomes)
    }

    @Test
    fun aRefusalIsAnErrorResult() = runTest {
        val calls = ClientCalls({ ClientResponse(403, "nope") }, emptyMap())
        var outcome: ToolOutcome? = null
        calls.handle(call) { outcome = it }
        assertEquals(ToolOutcome("nope", true), outcome)
    }

    @Test
    fun aClientToolIsDeclaredOnTheWireAndRunWhenCalled() = runTest {
        val schema = buildJsonObject { put("type", "object") }
        val calls = ClientCalls(null, emptyMap(), mapOf("locate" to ClientTool("Where the person is", schema) { "Riyadh" }))
        assertEquals(listOf(ToolDeclaration("locate", "Where the person is", schema)), calls.declared)
        assertNull(ClientCalls(null, mapOf("legacy" to { "x" })).declared)
        val wire = RafiqJson.encodeToString(OutgoingMessage.serializer(), OutgoingMessage("where am I?", tools = calls.declared))
        assertEquals(
            """{"text":"where am I?","tools":[{"name":"locate","description":"Where the person is","input_schema":{"type":"object"}}]}""",
            wire,
        )
        var outcome: ToolOutcome? = null
        calls.handle(ClientCall("c1", "locate", JsonObject(emptyMap()))) { outcome = it }
        assertEquals(ToolOutcome("Riyadh", false), outcome)
    }

    @Test
    fun withoutARequestItIsTheAppsOwnTool() = runTest {
        val calls = ClientCalls(null, mapOf("open_screen" to { input -> "opened " + input["screen"] }))
        var outcome: ToolOutcome? = null
        calls.handle(ClientCall("c2", "open_screen", buildJsonObject { put("screen", "cards") })) { outcome = it }
        assertEquals(ToolOutcome("opened \"cards\"", false), outcome)
        calls.handle(ClientCall("c3", "unknown", JsonObject(emptyMap()))) { outcome = it }
        assertEquals(true, outcome?.isError)
        // A tool that throws is an error result, not a crash.
        val throwing = ClientCalls(null, mapOf("boom" to { error("broken") }))
        throwing.handle(ClientCall("c4", "boom", JsonObject(emptyMap()))) { outcome = it }
        assertEquals(ToolOutcome("broken", true), outcome)
    }

    @Test
    fun aCallIsNeverMadeTwice() = runTest {
        var made = 0
        val calls = ClientCalls({
            made++
            ClientResponse(200, "ok")
        }, emptyMap())
        var delivered = 0
        List(5) { async { calls.handle(call) { delivered++ } } }.awaitAll()
        calls.handle(call) { delivered++ }
        assertEquals(1, made)
        assertEquals(1, delivered)
    }

    @Test
    fun aFailedDeliveryIsRetriedWithoutCallingAgain() = runTest {
        var made = 0
        val calls = ClientCalls({
            made++
            ClientResponse(200, "ok")
        }, emptyMap())
        assertFailsWith<IllegalStateException> { calls.handle(call) { error("network") } }
        var delivered: ToolOutcome? = null
        calls.handle(call) { delivered = it }
        assertEquals(1, made)
        assertEquals(ToolOutcome("ok", false), delivered)
    }

    @Test
    fun onlyTheStartersWaitingClientCallIsPending() {
        val waiting = run(status = RunStatus.Waiting, waiting = Waiting(WaitingOn.Client, clientCall = call))
        val calls = ClientCalls(null, emptyMap())
        assertEquals(call, calls.pending(waiting, ME))
        assertNull(calls.pending(waiting, "u-2"))
        assertNull(calls.pending(waiting.copy(status = RunStatus.Running), ME))
        assertNull(calls.pending(waiting.copy(waiting = Waiting(WaitingOn.Confirm, "m", "p")), ME))
    }

    @Test
    fun theKtorCallerStaysInsideTheHostApi() = runTest {
        assertEquals("https://api.example/v2/accounts", hostUrl("https://api.example/v2", "/accounts"))
        assertEquals("https://api.example/v2/accounts", hostUrl("https://api.example/v2", "accounts"))
        assertEquals("https://api.example/v2/x", hostUrl("https://api.example/v2", "https://api.example/v2/x"))
        assertFailsWith<IllegalArgumentException> { hostUrl("https://api.example/v2", "https://evil.example/x") }
        assertFailsWith<IllegalArgumentException> { hostUrl("https://api.example/v2", "//evil.example/x") }
        assertFailsWith<IllegalArgumentException> { hostUrl("https://api.example/v2", "/../admin") }
        assertFailsWith<IllegalArgumentException> { hostUrl("https://api.example/v2", "https://api.example/v2.evil/x") }

        val (engine, seen) = engine { json("""{"ok":true}""", HttpStatusCode.Created) }
        val caller = KtorClientCaller("https://api.example/v2", headers = { mapOf("Authorization" to "Bearer host") }, engine = engine)
        val response = caller.call(request)
        assertEquals(ClientResponse(201, """{"ok":true}"""), response)
        val s = seen.single()
        assertEquals("POST /v2/accounts/a1/transfers dry=true Bearer host", "${s.method} ${s.path} ${s.query} ${s.auth}")
        assertEquals(JsonPrimitive(250), (kotlinx.serialization.json.Json.parseToJsonElement(s.body) as JsonObject)["amount"])
    }
}
