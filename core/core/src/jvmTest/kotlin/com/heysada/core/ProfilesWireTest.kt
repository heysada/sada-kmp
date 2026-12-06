package com.heysada.core

// The drift gate for the profiles calls: the profiles service refuses unknown keys
// (`extra="forbid"`), so every key the core sends must be in its schema, every required key must be
// sent, and each call must go to a path and method the service has, with the `X-App-Key` header.
// The bodies are captured from what [Profiles] actually sends. The contract is the service's
// openapi.json (system property `profiles.openapi`, set by the build).

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

class ProfilesWireTest {
    private val openapi =
        CoreJson.parseToJsonElement(File(System.getProperty("profiles.openapi")).readText()).jsonObject
    private val schemas = openapi.getValue("components").jsonObject.getValue("schemas").jsonObject

    private fun schema(name: String) = schemas.getValue(name).jsonObject

    private fun props(name: String) = schema(name).getValue("properties").jsonObject

    private fun alternatives(prop: JsonObject): List<JsonObject> = listOf(prop) + (prop["anyOf"]?.jsonArray?.map { it.jsonObject } ?: emptyList())

    private fun conforms(
        name: String,
        sent: JsonObject,
    ) {
        val allowed = props(name)
        val required = schema(name)["required"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
        assertTrue(allowed.keys.containsAll(sent.keys), "$name: a key the server would refuse: ${sent.keys - allowed.keys}")
        assertTrue(sent.keys.containsAll(required), "$name: a required key is not sent")
        for ((key, value) in sent) {
            if (value !is JsonPrimitive || !value.isString) continue
            for (o in alternatives(allowed.getValue(key).jsonObject)) {
                o["enum"]?.let { e -> assertTrue(value in e.jsonArray, "$name.$key") }
                o["maxLength"]?.let { assertTrue(value.content.length <= it.jsonPrimitive.int, "$name.$key") }
                if (o["format"]?.jsonPrimitive?.content == "date-time") {
                    assertEquals(0, OffsetDateTime.parse(value.content).offset.totalSeconds, "$name.$key: needs its offset")
                }
                if (o["format"]?.jsonPrimitive?.content == "uuid") assertTrue(UUID4.matches(value.content), "$name.$key")
            }
        }
    }

    /** The operation the service has at [path] for [method], and that it takes `X-App-Key`. */
    private fun routed(
        method: String,
        path: String,
        bodySchema: String,
    ) {
        val op = openapi.getValue("paths").jsonObject[path]?.jsonObject?.get(method.lowercase())?.jsonObject
        assertNotNull(op, "$method $path: not a route of the service")
        val headers =
            (op["parameters"] as? JsonArray).orEmpty().map { it.jsonObject }.filter { it["in"]?.jsonPrimitive?.content == "header" }.map {
                it.getValue("name").jsonPrimitive.content
            }
        assertTrue(APP_KEY_HEADER in headers, "$method $path takes no $APP_KEY_HEADER")
        assertTrue(USER_HASH_HEADER in headers, "$method $path takes no $USER_HASH_HEADER")
        val ref =
            op
                .getValue("requestBody")
                .jsonObject
                .getValue("content")
                .jsonObject
                .getValue("application/json")
                .jsonObject
                .getValue("schema")
                .jsonObject["\$ref"]
                ?.jsonPrimitive
                ?.content
        assertEquals("#/components/schemas/$bodySchema", ref, "$method $path")
    }

    @Test
    fun identifyEventsAndConsentGoWhereTheServiceTakesThem_withOnlyItsKeys() =
        runTest {
            val seen = mutableListOf<HttpRequestData>()
            val store = MemoryStore()
            val profiles =
                Profiles(
                    url = "https://p.example",
                    key = "pk_test",
                    identity = Identity(store, prefix = "x"),
                    store = store,
                    prefix = "x",
                    client =
                    HttpClient(
                        MockEngine {
                            seen += it
                            respond("{}")
                        },
                    ),
                )
            profiles.identify("u-1", email = "demo@example.com", phone = "+967777123456", attributes = mapOf("plan" to "pro"), userHash = "ab")
            profiles.track("checkout.done", properties = mapOf("total" to 3, "ok" to true, "note" to "x"))
            profiles.setConsent("push", true)
            profiles.identify("u-2") // the bare minimum
            profiles.track("opened")
            profiles.flush()

            assertEquals(5, seen.size)
            for (r in seen) {
                assertEquals("pk_test", r.headers[APP_KEY_HEADER])
                val body = CoreJson.parseToJsonElement(r.text()).jsonObject
                when (r.url.encodedPath) {
                    "/sdk/v1/identify" -> {
                        routed(r.method.value, r.url.encodedPath, "IdentifyIn")
                        conforms("IdentifyIn", body)
                    }

                    "/sdk/v1/events" -> {
                        routed(r.method.value, r.url.encodedPath, "SdkEventsIn")
                        conforms("SdkEventsIn", body)
                        body.getValue("events").jsonArray.forEach { conforms("EventIn", it.jsonObject) }
                    }

                    "/sdk/v1/consent" -> {
                        routed(r.method.value, r.url.encodedPath, "ConsentIn")
                        conforms("ConsentIn", body)
                    }

                    else -> fail("${r.method.value} ${r.url.encodedPath}: not a profiles SDK route")
                }
            }
        }

    @Test
    fun anInstallBeforeSignInGoesToTheInstallRoutes_thenJoinsThePerson() =
        runTest {
            val seen = mutableListOf<HttpRequestData>()
            val store = MemoryStore()
            val profiles =
                Profiles(
                    url = "https://p.example",
                    key = "pk_test",
                    identity = Identity(store, prefix = "x"),
                    store = store,
                    prefix = "x",
                    client =
                    HttpClient(
                        MockEngine {
                            seen += it
                            respond("{}")
                        },
                    ),
                    installId = "inst-1",
                )
            profiles.sessionStarted() // app_installed, app_opened
            profiles.setConsent("push", true)
            profiles.identify("u-1")
            profiles.sessionStarted() // app_opened only, now the person's
            profiles.flush()

            assertEquals(
                listOf("/sdk/v1/install/events", "/sdk/v1/install/consent", "/sdk/v1/identify", "/sdk/v1/events"),
                seen.map { it.url.encodedPath },
            )
            for (r in seen) {
                assertEquals("inst-1", r.headers[APP_INSTALL_HEADER], "every call names the install")
                val body = CoreJson.parseToJsonElement(r.text()).jsonObject
                val names = body["events"]?.jsonArray?.map { it.jsonObject.getValue("name").jsonPrimitive.content }
                when (r.url.encodedPath) {
                    "/sdk/v1/install/events" -> {
                        conforms("InstallEventsIn", body)
                        assertEquals(listOf(APP_INSTALLED, APP_OPENED), names)
                    }

                    "/sdk/v1/install/consent" -> conforms("InstallConsentIn", body)

                    "/sdk/v1/identify" -> conforms("IdentifyIn", body)

                    "/sdk/v1/events" -> assertEquals(listOf(APP_OPENED), names, "app_installed is sent once")
                }
                val op = openapi.getValue("paths").jsonObject[r.url.encodedPath]?.jsonObject?.get(r.method.value.lowercase())
                assertNotNull(op, "${r.method.value} ${r.url.encodedPath}: not a route of the service")
            }
        }

    @Test
    fun theSdkKnowsTheChannelsAndBatchSizeTheServiceDoes() {
        val channels =
            alternatives(props("ConsentIn").getValue("channel").jsonObject)
                .flatMap { o -> o["enum"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList() }
                .toSet()
        assertEquals(profileChannels, channels)
        val max = props("SdkEventsIn").getValue("events").jsonObject.getValue("maxItems").jsonPrimitive.int
        assertTrue(MAX_EVENTS_PER_BATCH <= max)
    }
}
