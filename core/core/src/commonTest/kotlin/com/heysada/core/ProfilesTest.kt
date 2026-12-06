package com.heysada.core

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** A profiles-service stand-in: records every request, answers with [status] (or throws: offline). */
internal class Service {
    var status = 200
    var offline = false
    val requests = mutableListOf<HttpRequestData>()

    val client =
        HttpClient(
            MockEngine { r ->
                if (offline) error("no route")
                requests += r
                respond(
                    """{"profile_id":"3f2b8a8e-1c2d-4e5f-9a0b-1c2d3e4f5a6b","created":true}""",
                    HttpStatusCode.fromValue(status),
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )

    fun body(r: HttpRequestData): JsonObject = CoreJson.parseToJsonElement(r.text()).jsonObject

    val calls: List<Triple<String, String, JsonObject>>
        get() = requests.map { Triple(it.method.value, it.url.encodedPath, body(it)) }
}

private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.content

class ProfilesTest {
    private val store = MemoryStore()
    private val service = Service()

    private fun make(s: KeyValueStore) =
        Profiles(
            url = "https://p.example/",
            key = "pk_test",
            identity = Identity(s, prefix = "x"),
            store = s,
            prefix = "x",
            client = service.client,
        )

    private val profiles = make(store)

    private fun hashOf(r: HttpRequestData): String? = r.headers[USER_HASH_HEADER]

    @Test
    fun identifySetsTheIdentityAndSendsTheUser_theKey_andWhatTheServiceTakes() =
        runTest {
            val ok =
                profiles.identify(
                    " u-1 ",
                    email = " Demo@Example.COM ",
                    phone = "00967 777-123 456",
                    attributes =
                    mapOf(
                        "plan" to "pro",
                        "seats" to 3,
                        "gone" to null,
                        "Email" to "x@y.z", // a contact detail: its own field, never an attribute
                        "tags" to listOf("a"), // not a scalar
                        "bad key!" to 1,
                        "ratio" to Double.NaN,
                    ),
                )
            assertTrue(ok)
            assertEquals("u-1", profiles.identity.userId)
            assertEquals("u-1", store.data["x.user"])
            assertEquals(Flushed(1, false), profiles.flush())
            val req = service.requests.single()
            assertEquals("https://p.example/sdk/v1/identify", req.url.toString())
            assertEquals("POST", req.method.value)
            assertEquals("pk_test", req.headers[APP_KEY_HEADER])
            assertEquals(
                """{"external_id":"u-1","email":"demo@example.com","phone":"+967777123456","attributes":{"plan":"pro","seats":3,"gone":null}}""",
                req.text(),
            )
        }

    @Test
    fun anEmailOrPhoneThatIsNotOneIsLeftOut_andTheRestStillGoes() =
        runTest {
            profiles.identify("u-1", email = "not-an-email", phone = "0777123456")
            profiles.flush()
            assertEquals("""{"external_id":"u-1"}""", service.requests.single().text())
        }

    @Test
    fun trackBeforeIdentifyIsANoOp_afterItAUtcTimeAndAnId() =
        runTest {
            assertFalse(profiles.track("opened"))
            assertFalse(profiles.setConsent("push", true))
            assertEquals(Flushed(0, false), profiles.flush())
            assertTrue(service.requests.isEmpty())

            profiles.identify("u-1")
            val at = Instant.parse("2026-09-27T08:42:17Z")
            assertTrue(profiles.track("checkout.done", properties = mapOf("total" to 3), at = at))
            profiles.flush()
            val (method, path, body) = service.calls.last()
            assertEquals("POST /sdk/v1/events", "$method $path")
            assertEquals("u-1", body.str("external_id"))
            val event = body.getValue("events").jsonArray.single().jsonObject
            assertEquals("checkout.done", event.str("name"))
            assertEquals("""{"total":3}""", event.getValue("properties").toString())
            assertEquals("2026-09-27T08:42:17Z", event.str("occurred_at"))
            assertTrue(UUID4.matches(event.str("event_id")!!))
        }

    @Test
    fun inOrder_oneBatchPerRunOfOnePerson_identifyAndConsentOneByOne() =
        runTest {
            profiles.identify("a")
            profiles.track("one")
            profiles.track("two")
            profiles.identify("b")
            profiles.track("three")
            profiles.setConsent("whatsapp", false)
            assertFalse(profiles.setConsent("carrier-pigeon", true))
            assertEquals(6, profiles.flush().sent)
            assertEquals(
                listOf(
                    "POST /sdk/v1/identify a",
                    "POST /sdk/v1/events a",
                    "POST /sdk/v1/identify b",
                    "POST /sdk/v1/events b",
                    "PUT /sdk/v1/consent b",
                ),
                service.calls.map { (m, p, b) -> "$m $p ${b.str("external_id")}" },
            )
            assertEquals(listOf("one", "two"), service.calls[1].third.getValue("events").jsonArray.map { it.jsonObject.str("name") })
            val consent = service.calls.last().third
            assertEquals("whatsapp" to "false", consent.str("channel") to consent.str("granted"))
            assertTrue(consent.str("occurred_at")!!.endsWith("Z"))
            assertTrue(profiles.queue.load().isEmpty())
        }

    @Test
    fun offline_nothingThrows_everythingWaits_andGoesOnceTheServiceIsBack() =
        runTest {
            service.offline = true
            profiles.identify("u-1", email = "demo@example.com")
            profiles.track("opened")
            profiles.setConsent("email", true)
            assertEquals(Flushed(0, true), profiles.flush())
            assertEquals(3, profiles.queue.load().size)

            service.offline = false
            service.status = 503 // down is later too
            assertTrue(profiles.flush().later)
            service.status = 200
            assertEquals(Flushed(3, false), profiles.flush())
            assertEquals(2, service.requests.count { it.url.encodedPath == "/sdk/v1/identify" })
        }

    @Test
    fun aRefusalIsDropped_a429Waits_clearForgetsWhatIsQueued() =
        runTest {
            profiles.identify("u-1")
            service.status = 429
            assertTrue(profiles.flush().later)
            service.status = 422
            assertEquals(Flushed(0, false), profiles.flush())
            assertTrue(profiles.queue.load().isEmpty())

            profiles.track("x")
            profiles.clear()
            assertTrue(profiles.queue.load().isEmpty())
        }

    @Test
    fun theUserHashGoesOnIdentifyEventsAndConsent_andOutlivesARelaunch() =
        runTest {
            profiles.identify("u-1", userHash = " AB12CD ")
            profiles.track("opened")
            profiles.setConsent("push", true)
            profiles.flush()
            assertEquals(
                listOf("/sdk/v1/identify" to "ab12cd", "/sdk/v1/events" to "ab12cd", "/sdk/v1/consent" to "ab12cd"),
                service.requests.map { it.url.encodedPath to hashOf(it) },
            )
            val again = Identity(store, prefix = "x").apply { load() }
            assertEquals("u-1" to "ab12cd", again.userId to again.userHash)
        }

    @Test
    fun aCallKeepsTheHashOfTheUserItWasMadeFor_afterAnotherIsIdentified() =
        runTest {
            profiles.identify("u-1", userHash = "aaa")
            profiles.track("one")
            profiles.identify("u-2", userHash = "bbb")
            profiles.track("two")
            profiles.flush()
            val events = service.requests.filter { it.url.encodedPath == "/sdk/v1/events" }
            assertEquals(listOf("u-1" to "aaa", "u-2" to "bbb"), events.map { service.body(it).str("external_id") to hashOf(it) })
        }

    @Test
    fun oneUsersEventsSplitWhereTheHashChanges() =
        runTest {
            profiles.identify("u-1")
            profiles.track("before")
            profiles.identify("u-1", userHash = "aaa")
            profiles.track("after")
            profiles.flush()
            val events = service.requests.filter { it.url.encodedPath == "/sdk/v1/events" }
            assertEquals(listOf(null, "aaa"), events.map { hashOf(it) })
            assertEquals("aaa", profiles.identity.userHash)
        }

    @Test
    fun aNewUserWithoutAHashKeepsNoneOfTheLastOnes_forgettingClearsIt() =
        runTest {
            profiles.identify("u-1", userHash = "aaa")
            profiles.identify("u-2")
            assertNull(profiles.identity.userHash)
            profiles.identity.identify("u-3", userHash = "ccc")
            profiles.identity.identify(null, userHash = "ccc")
            assertNull(profiles.identity.userHash)
            assertNull(store.get("x.user_hash"))
        }

    @Test
    fun aCallQueuedWithoutAHashStillGoes() =
        runTest {
            profiles.queue.push(
                buildJsonObject {
                    put("kind", "event")
                    put("external_id", "u-1")
                    put("event", eventJson("legacy", at = Instant.parse("2026-01-01T00:00:00Z"), eventId = "e-1"))
                },
            )
            assertEquals(Flushed(1, false), profiles.flush())
            assertNull(hashOf(service.requests.single()))
        }

    @Test
    fun withoutStorageItStillNeverThrows() =
        runTest {
            val broken = make(BrokenStore())
            assertFalse(broken.identify("u-1"))
            assertEquals("u-1", broken.identity.userId) // held for the session
            assertFalse(broken.track("x"))
            assertFalse(broken.setConsent("push", true))
            assertEquals(Flushed(0, false), broken.flush())
            broken.clear()
        }
}
