package com.heysada.sanad

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.toByteArray
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** A stand-in sanad-support: each request is recorded, and [answer] says what comes back. */
class Backend(
    /** The test's dispatcher: the calls then run in its virtual time. */
    dispatcher: CoroutineDispatcher? = null,
    var answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { json("{}") },
) {
    val requests = mutableListOf<HttpRequestData>()

    val client: HttpClient =
        HttpClient(MockEngine) {
            engine {
                dispatcher?.let { this.dispatcher = it }
                addHandler { request ->
                    requests += request
                    answer(request)
                }
            }
        }

    fun api(token: String? = null): SanadApi = SanadApi("https://support.test/", "pk_test", "install-1", "test", userToken = { token }, client = client)
}

fun MockRequestHandleScope.json(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
): HttpResponseData = respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

fun MockRequestHandleScope.none(): HttpResponseData = respond("", HttpStatusCode.NoContent)

/** What a request sent as text (a JSON body, or the multipart form's bytes). */
suspend fun HttpRequestData.text(): String =
    when (val b = body) {
        is OutgoingContent.ByteArrayContent -> b.bytes().decodeToString()

        is OutgoingContent.WriteChannelContent ->
            coroutineScope {
                val channel = ByteChannel()
                launch {
                    b.writeTo(channel)
                    channel.flushAndClose()
                }
                channel.toByteArray().decodeToString()
            }

        else -> ""
    }

const val MESSAGE = """{"id":"m1","author":"agent","text":"Hello","created_at":"2026-11-03T10:00:00Z","attachments":[]}"""
const val CONVERSATION =
    """{"id":"c1","status":"open","origin":"user","created_at":"2026-11-03T09:00:00Z","last_message":$MESSAGE,"unread":1,"agent_seen_at":null,"messages":[$MESSAGE]}"""
