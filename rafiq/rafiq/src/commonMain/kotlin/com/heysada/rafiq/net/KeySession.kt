package com.heysada.rafiq.net

import com.heysada.rafiq.model.RafiqJson
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.content.TextContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Where the device keeps the guest it is between launches. */
public interface GuestStore {
    public suspend fun get(key: String): String?

    public suspend fun set(key: String, value: String)
}

/** A [GuestStore] for this run of the app only: pass a lasting one to keep the guest across launches. */
public class MemoryGuestStore : GuestStore {
    private val data = mutableMapOf<String, String>()

    override suspend fun get(key: String): String? = data[key]

    override suspend fun set(key: String, value: String) {
        data[key] = value
    }
}

/**
 * A session from the app's publishable key alone (`POST /v1/sessions/sdk`): the signed-in person
 * when [userToken] gives the host's token, else this device's guest (Rafiq names it; its
 * `guest_token` is kept in [store] and sent back). [appId] goes as `X-App-Id`, which a live
 * app's key is held to.
 */
internal class KeySession(
    private val client: HttpClient,
    baseUrl: String,
    private val appKey: String,
    private val userToken: (suspend () -> String?)?,
    private val appId: String?,
    private val store: GuestStore,
) {
    private val url = baseUrl.trimEnd('/') + "/v1/sessions/sdk"
    private val kept = "rafiq.guest." + appKey.take(KEPT_PREFIX)

    suspend fun mint(): String {
        val signedIn = userToken?.invoke()?.takeIf { it.isNotEmpty() }
        val guest = if (signedIn == null) store.get(kept) else null
        val body = buildJsonObject {
            if (signedIn != null) put("user_token", signedIn)
            if (guest != null) put("guest_token", guest)
        }
        val response = client.post(url) {
            header(HttpHeaders.Authorization, "Bearer $appKey")
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            appId?.let { header(APP_ID_HEADER, it) }
            setBody(TextContent(RafiqJson.encodeToString(JsonObject.serializer(), body), ContentType.Application.Json))
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw refusal(response.status.value, text)
        val out = RafiqJson.decodeFromString(JsonObject.serializer(), text)
        (out["guest_token"] as? JsonPrimitive)?.contentOrNull?.let { store.set(kept, it) }
        return (out["token"] as? JsonPrimitive)?.contentOrNull
            ?: throw RafiqException(0, "no_session", "The API started no session")
    }

    private companion object {
        const val KEPT_PREFIX = 16
        const val APP_ID_HEADER = "X-App-Id"
    }
}

/** The host app's own id where the platform tells it without a context (iOS's bundle id); null. */
public expect fun hostAppId(): String?
