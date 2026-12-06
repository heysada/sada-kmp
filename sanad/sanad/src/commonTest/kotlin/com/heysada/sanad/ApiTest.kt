package com.heysada.sanad

import com.heysada.core.Failure
import com.heysada.core.Outcome
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiTest {
    @Test fun `every call carries the app key - the install and the SDK - the user's token only when given`() =
        runTest {
            val b = Backend { json("""{"count":2,"conversations":[{"id":"c1","unread":2}]}""") }
            assertEquals(2, (b.api().unread() as Outcome.Ok).value.count)
            val first = b.requests.single()
            assertEquals("pk_test", first.headers["X-App-Key"])
            assertEquals("install-1", first.headers["X-App-Install"])
            assertEquals("test/$SDK_VERSION", first.headers["X-App-SDK"])
            assertNull(first.headers["X-User-Token"])
            b.api(token = "tok").unread()
            assertEquals("tok", b.requests.last().headers["X-User-Token"])
            assertEquals("https://support.test/sdk/v1/unread", first.url.toString())
        }

    @Test fun `a thread - a reply and the home read their forms`() =
        runTest {
            val b =
                Backend { r ->
                    when (r.url.encodedPath) {
                        "/sdk/v1/conversations/c1" -> json(CONVERSATION)

                        "/sdk/v1/conversations/c1/messages" -> json(MESSAGE)

                        "/sdk/v1/home" ->
                            json(
                                """{"name":"Wallet","team_name":"Team","language":"ar","greeting":"أهلًا","team_avatars":["/a.png"],"reply_time":"hours",
                                |"collections":[{"name":"Billing","count":3},{"name":null,"count":1}],"recent":null,"unread":0}
                                """.trimMargin(),
                            )

                        else -> json("[]")
                    }
                }
            val api = b.api()
            val thread = (api.conversation("c1") as Outcome.Ok).value
            assertEquals(listOf("m1"), thread.messages!!.map { it.id })
            assertIs<Outcome.Ok<Message>>(api.message("c1", "hi"))
            assertEquals("""{"text":"hi"}""", b.requests.last().text())
            val home = (api.home("ar") as Outcome.Ok).value
            assertEquals("hours", home.replyTime)
            assertEquals(listOf("Billing", null), home.collections.map { it.name })
            assertEquals("lang=ar", b.requests.last().url.encodedQuery)
        }

    @Test fun `typing and seen are taken when answered with no body`() =
        runTest {
            val b = Backend { none() }
            assertTrue(b.api().typing("c1"))
            assertTrue(b.api().seen("c1", "m1"))
            assertEquals("""{"message_id":"m1"}""", b.requests.last().text())
            assertEquals(HttpMethod.Post, b.requests.last().method)
        }

    @Test fun `an image goes as the form's file - a ticket as its payload with the screenshot`() =
        runTest {
            val b = Backend { r -> if (r.url.encodedPath.endsWith("/tickets")) json("""{"id":"t1","screenshot_attached":true}""") else json(MESSAGE) }
            b.api().image("c1", byteArrayOf(1, 2), "fix.png", "image/png", "see")
            val form = b.requests.last().text()
            assertTrue("name=\"file\"" in form && "filename=\"fix.png\"" in form && "image/png" in form && "name=\"text\"" in form, form)
            b.api().send(TicketIn("help"), byteArrayOf(9))
            val ticket = b.requests.last().text()
            assertTrue("name=\"payload\"" in ticket && "{\"message\":\"help\"}" in ticket && "screenshot.png" in ticket, ticket)
        }

    @Test fun `an upload is read like every route - its headers - a refusal keeps its reason - 5xx and no network are offline`() =
        runTest {
            val b = Backend { json("""{"error":{"code":"too_large","message":"Too big","context":{"retry_after":3}}}""", HttpStatusCode.PayloadTooLarge) }
            val err = (b.api("tok").image("c1", byteArrayOf(1), "a.png", "image/png") as Outcome.Err).failure as Failure.Rejected
            assertEquals(listOf("too_large", "Too big", "3"), listOf(err.code, err.message, "${err.retryAfter}"))
            val sent = b.requests.last().headers
            assertEquals(listOf("pk_test", "install-1", "tok"), listOf(sent["X-App-Key"], sent["X-App-Install"], sent["X-User-Token"]))
            b.answer = { json("{}", HttpStatusCode.BadGateway) }
            assertEquals(Failure.Offline, (b.api().send(TicketIn("help"), null) as Outcome.Err).failure)
            b.answer = { error("no network") }
            assertEquals(Failure.Offline, (b.api().image("c1", byteArrayOf(1), "a.png", "image/png") as Outcome.Err).failure)
        }

    @Test fun `a refusal keeps the service's reason - no network is offline`() =
        runTest {
            val b = Backend { json("""{"error":{"code":"app_key_invalid","message":"Unknown key"}}""", HttpStatusCode.Unauthorized) }
            val err = (b.api().home() as Outcome.Err).failure as Failure.Rejected
            assertEquals("app_key_invalid", err.code)
            b.answer = { error("no network") }
            assertEquals(Failure.Offline, (b.api().home() as Outcome.Err).failure)
        }

    @Test fun `a path the service sent is reached on its host`() {
        val api = Backend().api()
        assertEquals("https://support.test/sdk/v1/attachments/a?sig=x", api.resolve("/sdk/v1/attachments/a?sig=x"))
        assertEquals("https://cdn.test/a.png", api.resolve("https://cdn.test/a.png"))
    }
}
