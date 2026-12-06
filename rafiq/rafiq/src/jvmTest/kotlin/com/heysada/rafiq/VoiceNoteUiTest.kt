package com.heysada.rafiq

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.heysada.rafiq.ui.PickedFile
import com.heysada.rafiq.ui.RafiqChatScreen
import com.heysada.rafiq.ui.VoiceRecorder
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A voice note: the mic records, stopping sends it on its own, cancelling sends nothing. */
class VoiceNoteUiTest {
    private class FakeRecorder(private val allowed: Boolean = true) : VoiceRecorder {
        var cancelled = false

        override suspend fun start(): Boolean = allowed

        override suspend fun stop(): PickedFile = PickedFile("voice-note.m4a", "audio/mp4", byteArrayOf(1), 2_000)

        override fun cancel() {
            cancelled = true
        }
    }

    private val app = """{"app_id":"a","name":"Bank","locale":"en","end_tenant_id":"e","subject":"$ME","subject_name":"Sara","scopes":["chat"],"settings":{}}"""
    private val file = """{"id":"f1","kind":"audio","name":"v","mime":"audio/mp4","size":1,"url":"v","transcript":"مرحبا"}"""

    private fun backend() = engine { s ->
        when {
            s.path == "/v1/app" -> json(app)
            s.path == "/v1/design/bundle" -> json(SEED_JSON)
            s.path == "/v1/chats/$CHAT" -> json("""{"chat":${chatJson()},"members":[],"messages":[],"run":null,"queued":0}""")
            s.path.endsWith("/events") -> respond(ByteChannel(autoFlush = true), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
            s.path.endsWith("/files") -> json(file, HttpStatusCode.Created)
            s.path.endsWith("/messages") -> json("""{"message":null,"run":null}""", HttpStatusCode.Created)
            else -> json("[]")
        }
    }

    @Test
    fun stoppingARecordingSendsTheNoteOnItsOwn() = runComposeUiTest {
        val (engine, seen) = backend()
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq, chatId = CHAT, voice = FakeRecorder()) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("record").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("record").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("stop-recording").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("stop-recording").performClick()
        waitUntil(timeoutMillis = 5_000) { seen.any { it.path.endsWith("/messages") && it.method == "POST" } }
        assertTrue(seen.first { it.path.endsWith("/messages") && it.method == "POST" }.body.contains("f1"))
    }

    @Test
    fun cancellingARecordingSendsNothing() = runComposeUiTest {
        val (engine, seen) = backend()
        val recorder = FakeRecorder()
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq, chatId = CHAT, voice = recorder) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("record").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("record").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("cancel-recording").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("cancel-recording").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("record").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(recorder.cancelled)
        assertEquals(0, seen.count { it.path.endsWith("/files") })
    }

    @Test
    fun noMicrophoneMeansNoMicButton() = runComposeUiTest {
        val (engine, _) = backend()
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine, language = "en")
        setContent { RafiqChatScreen(rafiq, chatId = CHAT, voice = null) }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("send").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithTag("record").assertCountEquals(0)
    }
}
