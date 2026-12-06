package com.heysada.nida

import com.heysada.core.MemoryStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The engine against a stand-in service: what it asks the decide, the acts, the push tokens and the
// events is read back as the service would see it.

private const val VIEW = """{"id":"banner","type":"card","children":[{"id":"title","type":"text","props":{"text":"Hi"}}]}"""

private fun decision(
    placement: String,
    id: String,
    extra: String = "",
): String =
    """{"placement":"$placement","test":false,"push_data":null,"message":{"id":"$id","type":"banner",
    "variant":{"language":"en","dir":"ltr","title":"Hello","cta_url":"shop://offer/1"},
    "view":$VIEW,"design_version":"v1"$extra}}"""

private class Service(
    val answer: (path: String, body: JsonObject?) -> String?,
) {
    val calls = mutableListOf<Pair<HttpRequestData, JsonObject?>>()

    val client =
        HttpClient(
            MockEngine { request ->
                val text = (request.body as? TextContent)?.text
                val body = text?.let { Json.parseToJsonElement(it).jsonObject }
                calls += request to body
                val path = request.url.encodedPath
                val json =
                    answer(path, body) ?: when (path) {
                        EVENTS -> """{"stored":1,"duplicates":0,"unknown":0,"test":0}"""
                        else -> """{"decisions":[],"decided_at":"2026-11-03T10:00:00Z","token":null}"""
                    }
                respond(json, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )

    fun bodies(path: String) = calls.filter { it.first.url.encodedPath == path }.map { it.second }
}

private fun decided(vararg d: String) = """{"decisions":[${d.joinToString(",")}],"decided_at":"2026-11-03T10:00:00Z","token":null}"""

private suspend fun start(
    s: Service,
    store: MemoryStore = MemoryStore(),
    precache: suspend (String, Boolean) -> Boolean = { _, _ -> true },
): NidaEngine {
    val e = NidaEngine()
    e.configure(
        NidaOptions(appKey = "ipk_test", apiUrl = "https://inapp.test", placements = listOf("home_top", "home_popup"), precache = precache),
        s.client,
        store,
        CoroutineScope(Dispatchers.Unconfined),
    )
    e.identify("u-a")
    return e
}

/** A story as the service serves one in a list placement's `messages`. */
private fun story(
    id: String,
    picture: String = "https://cdn.test/$id.png",
    type: String = "banner",
    view: String = VIEW,
): String =
    """{"id":"$id","type":"$type","variant":{"language":"en","dir":"ltr","title":"T-$id",
    "pages":[{"media":{"kind":"image","url":"$picture"},"duration_ms":5000}]},
    "view":$view,"design_version":"v1","layout":"stories","content":{"layout":"stories","ring_label":"R-$id"},"test":false}"""

private fun stories(
    placement: String,
    vararg s: String,
): String = """{"placement":"$placement","test":false,"push_data":null,"message":${s.first()},"messages":[${s.joinToString(",")}]}"""

private const val WAITS = 100
private const val WAIT_MS = 20L

class EngineTest {
    @Test
    fun aListPlacementKeepsEveryStoryBestFirstAndLeavesOutOnlyWhatCantShow() =
        runTest {
            val s =
                Service { p, _ ->
                    if (p == DECIDE) {
                        decided(
                            stories(
                                "home_top",
                                story("s-1"),
                                story("s-push", type = "push"),
                                story("s-2", picture = "https://cdn.test/broken.png"),
                                story("s-3"),
                                story("s-noview", view = "null"),
                            ),
                        )
                    } else {
                        null
                    }
                }
            val e = start(s, precache = { url, _ -> !url.contains("broken") })
            assertEquals(listOf("s-1", "s-3"), e.readyLists.value["home_top"]?.map { it.id })
            assertEquals("s-1", e.ready.value["home_top"]?.id, "the single one stays the first")
            val first = e.readyLists.value.getValue("home_top").first()
            assertEquals("R-s-1", first.ringLabel)
            assertEquals("https://cdn.test/s-1.png", first.ringPicture)
        }

    @Test
    fun aMessagesOwnVideoIsFetchedWithItsPosterAndRingsWithThePoster() =
        runTest {
            val video =
                """{"placement":"home_top","test":false,"push_data":null,"message":{"id":"v-1","type":"banner",
                "variant":{"language":"en","dir":"ltr","title":"V","media":{"kind":"video",
                "url":"https://cdn.test/v.mp4","poster_url":"https://cdn.test/v.jpg"}},
                "view":$VIEW,"design_version":"v1"}}"""
            val s = Service { p, _ -> if (p == DECIDE) decided(video) else null }
            val fetched = mutableListOf<Pair<String, Boolean>>()
            val e =
                start(s, precache = { url, isVideo ->
                    fetched += url to isVideo
                    true
                })
            val m = e.ready.value.getValue("home_top")
            assertEquals(listOf("https://cdn.test/v.mp4" to true, "https://cdn.test/v.jpg" to false), m.media)
            assertEquals(m.media, fetched)
            assertEquals("https://cdn.test/v.jpg", m.ringPicture)
        }

    @Test
    fun anOlderServicesOneMessageIsAListOfOne() =
        runTest {
            val s = Service { p, _ -> if (p == DECIDE) decided(decision("home_top", "m-1")) else null }
            val e = start(s)
            assertEquals(listOf("m-1"), e.readyLists.value["home_top"]?.map { it.id })
        }

    @Test
    fun watchedStoriesGoLastAndAreRememberedAcrossALaunchForThatUserOnly() =
        runTest {
            val s =
                Service { p, _ ->
                    if (p == DECIDE) decided(stories("home_top", story("s-1"), story("s-2"), story("s-3"))) else null
                }
            val store = MemoryStore()
            val e = start(s, store)
            assertEquals(listOf("s-1", "s-2", "s-3"), e.stories("home_top").map { it.id })
            e.markStorySeen("s-1")
            assertEquals(listOf("s-2", "s-3", "s-1"), e.stories("home_top").map { it.id })
            val again = start(s, store)
            assertEquals(setOf("s-1"), again.seenStories.value)
            assertEquals(listOf("s-2", "s-3", "s-1"), again.stories("home_top").map { it.id })
            again.identify("u-b")
            assertTrue(again.seenStories.value.isEmpty(), "another user's are their own")
        }

    @Test
    fun atMostTheNewestTwoHundredWatchedAreKept() =
        runTest {
            val store = MemoryStore()
            val e = start(Service { _, _ -> null }, store)
            repeat(205) { e.markStorySeen("s-$it") }
            val again = start(Service { _, _ -> null }, store)
            assertEquals(200, again.seenStories.value.size)
            assertTrue("s-0" !in again.seenStories.value && "s-204" in again.seenStories.value)
        }

    @Test
    fun aListMessagesOwnTestFlagIsRead() =
        runTest {
            val s =
                Service { p, _ ->
                    if (p == DECIDE) decided(stories("home_top", story("s-1"), story("s-2").replace("\"test\":false", "\"test\":true"))) else null
                }
            val e = start(s)
            assertEquals(listOf(false, true), e.readyLists.value.getValue("home_top").map { it.test })
        }

    @Test
    fun aDecideAsksForEveryPlacementAndTheMessageIsReady() =
        runTest {
            val s = Service { p, _ -> if (p == DECIDE) decided(decision("home_top", "m-1")) else null }
            val e = start(s)
            val asked = s.bodies(DECIDE).single()!!
            assertEquals("u-a", asked["external_id"]!!.jsonPrimitive.content)
            assertEquals(listOf("home_top", "home_popup"), asked["placements"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals("m-1", e.ready.value["home_top"]?.id)
        }

    @Test
    fun aClaimGoesToTheServiceAndItsViewTakesThePlace() =
        runTest {
            val claimed = """{"id":"coupon","type":"card","children":[{"id":"code","type":"text","props":{"text":"SAVE20"}}]}"""
            val s =
                Service { p, _ ->
                    when (p) {
                        DECIDE -> decided(decision("home_top", "m-c", ""","layout":"coupon","content":{"layout":"coupon"}"""))
                        Act.Claim.path -> """{"status":"claimed","code":"SAVE20","view":$claimed,"design_version":"v1"}"""
                        else -> null
                    }
                }
            val e = start(s)
            val m = e.ready.value.getValue("home_top")
            val got = e.act(m, Act.Claim)
            assertEquals("claimed", got?.status)
            val body = s.bodies(Act.Claim.path).single()!!
            assertEquals("m-c", body["message_id"]!!.jsonPrimitive.content)
            assertEquals("true", body["view"]!!.jsonPrimitive.content)
            assertNotNull(body["id"], "a retry is the same claim")
            assertEquals("coupon", e.viewOf(m).id)
        }

    @Test
    fun anEventAddsWhatItIsSetToAndLeavesTheSessionsMessages() =
        runTest {
            val s =
                Service { p, b ->
                    if (p != DECIDE) {
                        null
                    } else if (b?.get("trigger") != null) {
                        decided(
                            """{"placement":"home_top","message":null,"test":false,"push_data":null}""",
                            decision("home_popup", "m-t").replace("\"type\":\"banner\"", "\"type\":\"popup\""),
                        )
                    } else {
                        decided(decision("home_top", "m-b"))
                    }
                }
            val e = start(s)
            e.trigger("event", "add_to_cart")
            val trigger = s.bodies(DECIDE).last()!!["trigger"]!!.jsonObject
            assertEquals("add_to_cart", trigger["name"]!!.jsonPrimitive.content)
            assertEquals(setOf("m-b", "m-t"), e.ready.value.values.map { it.id }.toSet())
            assertEquals("m-t", e.nextPresented()?.id, "a popup waits for the scope")
            e.trigger("event", "Not A Name")
            assertEquals(2, s.bodies(DECIDE).size, "a name the service would refuse is never sent")
        }

    @Test
    fun thePushTokenIsTheUsersAgainAfterASignInAndRemoved() =
        runTest {
            val s = Service { p, _ -> if (p == PUSH_TOKENS) """{"token":"t"}""" else null }
            val e = start(s)
            assertTrue(e.setPushToken("apns-1", "apns", "ios", "sandbox"))
            val put = s.bodies(PUSH_TOKENS).first()!!
            assertEquals("u-a", put["external_id"]!!.jsonPrimitive.content)
            assertEquals("sandbox", put["environment"]!!.jsonPrimitive.content)
            e.identify("u-b")
            assertEquals("u-b", s.bodies(PUSH_TOKENS).last()!!["external_id"]!!.jsonPrimitive.content)
            assertTrue(e.clearPushToken())
            assertEquals(HttpMethod.Delete, s.calls.last().first.method)
        }

    @Test
    fun beforeSignInTheLifecycleReachesProfilesAndTheTokenWaitsForThePerson() =
        runTest {
            val s = Service { p, _ -> if (p == PUSH_TOKENS) """{"token":"t"}""" else """{"stored":2,"duplicates":0}""" }
            val e = NidaEngine()
            val store = MemoryStore()
            e.configure(
                NidaOptions(
                    appKey = "ipk_test",
                    apiUrl = "https://inapp.test",
                    placements = listOf("home_top"),
                    profilesUrl = "https://profiles.test",
                    profilesKey = "ppk_test",
                ),
                s.client,
                store,
                CoroutineScope(Dispatchers.Unconfined),
            )
            assertTrue(e.setPushToken("fcm-1", "fcm", "android"))
            val token = s.calls.first { it.first.url.encodedPath == PUSH_TOKENS }
            assertNull(token.second!!["external_id"], "an install's token names nobody yet")
            val install = token.first.headers["X-App-Install"]
            val lifecycle = s.calls.first { it.first.url.encodedPath == "/sdk/v1/install/events" }
            assertEquals(install, lifecycle.first.headers["X-App-Install"], "one install, every service")
            assertEquals(
                listOf("app_installed", "app_opened"),
                lifecycle.second!!["events"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content },
            )
            e.identify("u-a")
            assertEquals("u-a", s.bodies(PUSH_TOKENS).last()!!["external_id"]!!.jsonPrimitive.content)
            val identify = s.calls.first { it.first.url.encodedPath == "/sdk/v1/identify" }
            assertEquals(install, identify.first.headers["X-App-Install"], "the identify joins the install")
        }

    @Test
    fun aReportGoesOncePerSessionAndAPageViewOncePerPage() =
        runTest {
            val s = Service { p, _ -> if (p == DECIDE) decided(decision("home_top", "m-1")) else null }
            val e = start(s)
            assertTrue(e.report(Interaction.Impression, "m-1"))
            assertTrue(!e.report(Interaction.Impression, "m-1"))
            assertTrue(e.report(Interaction.PageView, "m-1", 0))
            assertTrue(e.report(Interaction.PageView, "m-1", 1))
            // Each report starts a flush; wait (in real time) until the queue is empty.
            withContext(Dispatchers.Default) {
                repeat(WAITS) {
                    e.flush()
                    if (e.queuedReports() == 0) return@withContext
                    delay(WAIT_MS)
                }
            }
            val sent = s.bodies(EVENTS).flatMap { it!!["events"]!!.jsonArray }.map { it.jsonObject }
            assertEquals(listOf("impression", "page_view", "page_view"), sent.map { it["kind"]!!.jsonPrimitive.content })
            assertEquals(listOf("1"), sent.mapNotNull { it["page"]?.jsonPrimitive?.content }.drop(1))
            assertTrue(e.report(Interaction.Dismiss, "m-1"))
            assertTrue(e.visible().isEmpty())
        }

    @Test
    fun anEndedMessageAndAPushAreNotShown() =
        runTest {
            val s =
                Service { p, _ ->
                    if (p == DECIDE) {
                        decided(
                            decision("home_top", "m-old", ""","expires_at":"2020-01-01T00:00:00Z""""),
                            decision("home_popup", "m-push").replace("\"type\":\"banner\"", "\"type\":\"push\""),
                        )
                    } else {
                        null
                    }
                }
            val e = start(s)
            assertNull(e.ready.value["home_top"])
            assertNull(e.ready.value["home_popup"])
        }

    @Test
    fun identifyWithAttributesReachesProfilesAndThenDecidesAgain() =
        runTest {
            val s = Service { _, _ -> null }
            val e = NidaEngine()
            e.configure(
                NidaOptions(
                    appKey = "ipk_test",
                    apiUrl = "https://inapp.test",
                    placements = listOf("home_top"),
                    profilesUrl = "https://profiles.test",
                    profilesKey = "ppk_test",
                ),
                s.client,
                MemoryStore(),
                CoroutineScope(Dispatchers.Unconfined),
            )
            e.identify("u-a")
            val decides = s.bodies(DECIDE).size
            e.identify("u-a", attributes = mapOf("tier" to "gold", "orders" to 3))
            val sent = s.calls.indexOfLast { it.first.url.encodedPath == "/sdk/v1/identify" }
            val (request, body) = s.calls[sent]
            assertEquals("profiles.test", request.url.host)
            assertEquals("ppk_test", request.headers["X-App-Key"])
            val attributes = body!!["attributes"]!!.jsonObject
            assertEquals("gold", attributes["tier"]!!.jsonPrimitive.content)
            assertEquals("3", attributes["orders"]!!.jsonPrimitive.content)
            assertEquals(decides + 1, s.bodies(DECIDE).size, "the same user, decided again")
            assertTrue(s.calls.drop(sent + 1).any { it.first.url.encodedPath == DECIDE }, "after the identify reached profiles")
            // Told the same again (a relaunch does): no decide is spent on it.
            e.identify("u-a", attributes = mapOf("orders" to 3, "tier" to "gold"))
            assertEquals(decides + 1, s.bodies(DECIDE).size, "nothing new was told")
        }

    @Test
    fun aLanguageSwitchDecidesAgainInItAndTheSameOneDoesNot() =
        runTest {
            val s = Service { _, _ -> null }
            val e = start(s)
            val decides = s.bodies(DECIDE).size
            e.setLanguage("ar")
            assertEquals(decides + 1, s.bodies(DECIDE).size)
            assertEquals("ar", s.bodies(DECIDE).last()!!["language"]!!.jsonPrimitive.content)
            e.setLanguage("ar-SA")
            assertEquals(decides + 1, s.bodies(DECIDE).size, "the same variant")
        }

    @Test
    fun withoutProfilesTheSameUserIsNotDecidedAgain() =
        runTest {
            val s = Service { _, _ -> null }
            val e = start(s)
            val decides = s.bodies(DECIDE).size
            e.identify("u-a", attributes = mapOf("tier" to "gold"))
            assertEquals(decides, s.bodies(DECIDE).size)
            assertTrue(s.calls.none { it.first.url.encodedPath == "/sdk/v1/identify" })
        }
}
