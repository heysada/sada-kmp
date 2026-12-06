package com.heysada.rafiq

import com.heysada.rafiq.net.MemoryGuestStore
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The app's key alone starts a session: a guest kept on the device, or the signed-in person. */
class KeySessionTest {
    @Test
    fun aGuestIsKeptOnTheDeviceAndSentBackNextTime() = runTest {
        var minted = 0
        val (engine, seen) = engine { request ->
            when (request.path) {
                "/v1/sessions/sdk" -> {
                    minted++
                    json("""{"token":"jwt-$minted","guest_token":"gt-1","verified":false}""", HttpStatusCode.Created)
                }

                // The first session is refused once: the SDK starts it again.
                else -> if (request.auth == "Bearer jwt-1") json("{}", HttpStatusCode.Unauthorized) else json("[]")
            }
        }
        val store = MemoryGuestStore()
        val rafiq = Rafiq.init("https://a.example", appKey = "pk_abc", appId = "com.example.shop", guestStore = store, engine = engine)
        rafiq.api.chats()
        val sessions = seen.filter { it.path == "/v1/sessions/sdk" }
        assertEquals(listOf("{}", """{"guest_token":"gt-1"}"""), sessions.map { it.body })
        assertEquals("Bearer pk_abc", sessions.first().auth)
        assertEquals("gt-1", store.get("rafiq.guest.pk_abc"))
        rafiq.close()
    }

    @Test
    fun theSignedInPersonsTokenGoesInsteadOfTheGuest() = runTest {
        val (engine, seen) = engine { request ->
            if (request.path == "/v1/sessions/sdk") json("""{"token":"jwt","verified":true}""", HttpStatusCode.Created) else json("[]")
        }
        val rafiq = Rafiq.init("https://a.example", appKey = "pk_abc", userToken = { "host-jwt" }, appId = null, engine = engine)
        rafiq.api.chats()
        assertEquals("""{"user_token":"host-jwt"}""", seen.first { it.path == "/v1/sessions/sdk" }.body)
        rafiq.close()
    }

    @Test
    fun aRatingIsAPutAndTakingItBackADelete() = runTest {
        val (engine, seen) = engine { _ -> json("{}") }
        val rafiq = Rafiq.init("https://a.example", session = { "t" }, engine = engine)
        rafiq.api.rate("c1", "m1", "down", "wrong")
        rafiq.api.rate("c1", "m1", null)
        assertEquals(
            listOf("PUT /v1/chats/c1/messages/m1/rating", "DELETE /v1/chats/c1/messages/m1/rating"),
            seen.map { "${it.method} ${it.path}" },
        )
        assertEquals("""{"value":"down","comment":"wrong"}""", seen.first().body)
        rafiq.close()
    }
}
