package com.heysada.rafiq

import com.heysada.rafiq.model.Message
import com.heysada.rafiq.model.PreviewPart
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.model.TextPart
import com.heysada.rafiq.model.UnknownPart
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import ui.view.DesignState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesignTest {
    private fun bundle(version: String) =
        """{"version":"$version","catalog":"1","tokens":{"light":{"color.primary":"#3b5bdb"},"dark":{"color.primary":"#7c94f0"}},"components":{"button":{}},"templates":{}}"""

    @Test
    fun theBundleIsKeptAndAskedAgainWithItsEtag() = runTest {
        var answer = 0
        val (engine, seen) = engine {
            answer += 1
            when (answer) {
                1 -> respond(bundle("v1"), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType to listOf("application/json"), HttpHeaders.ETag to listOf("\"e1\"")))
                2 -> respond("", HttpStatusCode.NotModified)
                else -> json("""{"detail":"design unavailable"}""", HttpStatusCode.ServiceUnavailable)
            }
        }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        rafiq.design.refresh()
        assertEquals("v1", rafiq.design.state.value.bundle?.version)
        // Unchanged: what is held stays.
        rafiq.design.refresh()
        assertEquals("\"e1\"", seen[1].ifNoneMatch)
        assertEquals(DesignState(rafiq.design.state.value.bundle, failed = false), rafiq.design.state.value)
        // Design can't be read now: the screens hear it; what is held stays held meanwhile.
        rafiq.design.refresh()
        assertEquals("v1", rafiq.design.state.value.bundle?.version)
        assertTrue(rafiq.design.state.value.failed)
        assertEquals("/v1/design/bundle", seen.last().path)
    }

    @Test
    fun noBundleHeldIsAFailureTheScreensSay() = runTest {
        val (engine, _) = engine { json("""{"detail":"down"}""", HttpStatusCode.ServiceUnavailable) }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        rafiq.design.refresh()
        assertEquals(DesignState(null, failed = true), rafiq.design.state.value)
    }

    @Test
    fun theChatsReadsAskNothingOfTheParts() = runTest {
        val (engine, seen) = engine { json("""{"message":{},"run":null}""") }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        runCatching { rafiq.api.chat("c1") }
        runCatching { rafiq.api.editMessage("c1", "m1", "x") }
        assertEquals(listOf("", ""), seen.map { it.query })
    }

    @Test
    fun aPartCarriesItsViewAndDesignVersion() {
        val message = RafiqJson.decodeFromString(
            Message.serializer(),
            """{"id":"m1","chat_id":"c1","author":{"type":"assistant"},"audience":"ai","mentions":[],"created_at":"2026-10-20T09:00:00Z","parts":[
              {"type":"text","id":"p0","markdown":"Hi","view":{"id":"t","type":"text"},"design_version":"v3"},
              {"type":"preview","id":"p1","call_id":"c","tool":"posts.schedule","args_hash":"h","components":[],"actions":["confirm"],
               "view":{"id":"preview","type":"row","children":[{"id":"confirm","type":"button","action":{"kind":"answer","value":"confirm"}}]},"design_version":"v3"},
              {"type":"poll","id":"p2","view":{"id":"x","type":"poll"}}]}""",
        )
        val preview = message.parts.filterIsInstance<PreviewPart>().single()
        assertEquals("confirm", preview.view?.children?.single()?.id)
        assertEquals("v3", preview.designVersion)
        assertEquals("t", message.parts.filterIsInstance<TextPart>().single().view?.id)
        assertEquals("poll", message.parts.filterIsInstance<UnknownPart>().single().view?.type)
    }
}
