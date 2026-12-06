package com.heysada.core

import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlin.native.HiddenFromObjC
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

// Who the host's user is, what they did and what they agreed to, for the profiles service
// (ADR 013). Every call is queued first and sent by [Profiles.flush], oldest first, so identify,
// events and consent reach the service in the order the host made them, and survive being offline.
// Resending is safe: events carry an id the service dedupes on, consent carries when it was
// chosen, and identify only sets. Nothing here throws: a call that can't be queued returns false.
//
// Until it is sent, a queued identify keeps the email and phone the host gave, in the SDK's store
// on the device; the service hashes them on arrival and never stores them raw.
//
// Each queued call keeps the user hash of the user it was made for (ADR 034 §6) and goes out with
// it as `X-User-Hash`: an event queued for one user is sent with that user's hash even after the
// host identifies another. A call queued without one (no verification) goes without the header.
//
// Before the host identifies anyone, an install is someone too (479): with [Profiles.installId],
// events and consent go to the install's own profile (`/sdk/v1/install/*`, `X-App-Install`), and
// the identify that follows joins the install to the person. [Profiles.sessionStarted] sends the
// app's own lifecycle: `app_installed` once per install, `app_opened` once per session. The install
// id is the product SDK's own, the one its other calls carry, so the services meet it as one install.

/** The consent channels the service knows. */
public val profileChannels: Set<String> = setOf("push", "in_app", "email", "whatsapp", "sms", "telegram")

/**
 * Keys the service refuses as an attribute or property (in any case): a contact detail goes in its
 * own field, where it is hashed.
 */
public val contactKeys: Set<String> = setOf("email", "e-mail", "e_mail", "phone", "phone_number", "mobile", "msisdn")

/** At most this many events in one request. */
public const val MAX_EVENTS_PER_BATCH: Int = 50

/** The header the end user's hash goes in. */
public const val USER_HASH_HEADER: String = "X-User-Hash"

/** The header the app's publishable key goes in. */
public const val APP_KEY_HEADER: String = "X-App-Key"

/** The header the app install's id goes in. */
public const val APP_INSTALL_HEADER: String = "X-App-Install"

/** The app's own lifecycle events ([Profiles.sessionStarted]). */
public const val APP_INSTALLED: String = "app_installed"
public const val APP_OPENED: String = "app_opened"

private val KEY = Regex("^[A-Za-z_][A-Za-z0-9_.-]{0,63}$")
private val EMAIL = Regex("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]+$")
private val PHONE = Regex("^\\+[1-9]\\d{7,14}$")
private val PHONE_NOISE = Regex("[\\s\\-.()]")
private const val MAX_EVENT_NAME = 120
private const val MAX_EMAIL = 254
private const val MAX_ATTRIBUTES = 100
private const val MAX_PROPERTIES = 50
private const val MAX_STRING = 1000

/** What a [Profiles.flush] did: how many items went, and whether the rest should be tried [later]. */
public data class Flushed(
    val sent: Int,
    val later: Boolean,
)

public class Profiles(
    url: String,
    key: String,
    /** The SDK's own identity: [identify] sets it, and events and consent go to whoever it names. */
    public val identity: Identity,
    private val store: KeyValueStore,
    private val prefix: String,
    client: HttpClient = HttpClient(),
    headers: Map<String, String> = emptyMap(),
    maxItems: Int = DEFAULT_MAX_ITEMS,
    maxAge: Duration = 7.days,
    /** This install's id (the product SDK's): with it, an install is tracked before sign-in. */
    public val installId: String? = null,
) {
    private val transport =
        Transport(
            url,
            headers + (APP_KEY_HEADER to key) + (installId?.let { mapOf(APP_INSTALL_HEADER to it) } ?: emptyMap()),
            client,
        )

    public val queue: BoundedQueue =
        BoundedQueue(store, key = "$prefix.profiles.queue", maxItems = maxItems, maxAge = maxAge, whenFull = WhenFull.DROP_OLDEST)

    /**
     * Name the user (the host's opaque id) and queue it for the service, with an email, an E.164
     * phone and attributes if given (a null attribute removes it). An email or phone that isn't one
     * is left out, as are attributes the service would refuse, so the rest still lands.
     *
     * [userHash] is the hash the host's server computed for this user (identity verification): with
     * the org enforcing it, Profiles refuses this user's calls without it.
     */
    public suspend fun identify(
        externalId: String,
        email: String? = null,
        phone: String? = null,
        attributes: Map<String, Any?> = emptyMap(),
        userHash: String? = null,
    ): Boolean =
        safely {
            identity.identify(externalId, userHash)
            val id = identity.userId ?: return@safely false
            queue.push(item("identify", "body" to identifyBody(id, email, phone, attributes)))
        }

    /**
     * Queue an event for the identified user; before anyone is identified, the install's (with
     * [installId]), else a no-op (false).
     */
    public suspend fun track(
        name: String,
        properties: Map<String, Any?> = emptyMap(),
        at: Instant = Clock.System.now(),
    ): Boolean =
        safely {
            val id = identity.userId
            val n = name.trim()
            if (n.isEmpty() || n.length > MAX_EVENT_NAME) return@safely false
            val event = eventJson(n, properties, at, uuid4())
            if (id == null) {
                if (installId == null) return@safely false
                return@safely queue.push(installItem("install_event", "event" to event))
            }
            queue.push(item("event", "external_id" to JsonPrimitive(id), "event" to event))
        }

    /**
     * Queue the identified user's choice for a channel ([profileChannels]). Nobody identified yet,
     * or an unknown channel: a no-op (false).
     */
    public suspend fun setConsent(
        channel: String,
        granted: Boolean,
        at: Instant = Clock.System.now(),
    ): Boolean =
        safely {
            val id = identity.userId
            if (channel !in profileChannels) return@safely false
            if (id == null) {
                if (installId == null) return@safely false
                return@safely queue.push(installItem("install_consent", "body" to installConsentBody(channel, granted, at)))
            }
            queue.push(item("consent", "body" to consentBody(id, channel, granted, at)))
        }

    /**
     * A session began (the app opened, or came back after the session timeout): `app_opened`, and
     * `app_installed` the first time this install ever starts. To the person once identified, to
     * the install before.
     */
    public suspend fun sessionStarted() {
        orNull {
            val flag = "$prefix.profiles.installed"
            if (store.get(flag) == null && track(APP_INSTALLED)) store.set(flag, "1")
            track(APP_OPENED)
        }
    }

    /** A queued call for the install: no person, so no user hash. */
    private fun installItem(
        kind: String,
        vararg fields: Pair<String, JsonElement>,
    ): JsonObject =
        buildJsonObject {
            put("kind", JsonPrimitive(kind))
            fields.forEach { (k, v) -> put(k, v) }
        }

    /** A queued call, with the identified user's hash as it keeps it. */
    private fun item(
        kind: String,
        vararg fields: Pair<String, JsonElement>,
    ): JsonObject =
        buildJsonObject {
            put("kind", JsonPrimitive(kind))
            fields.forEach { (k, v) -> put(k, v) }
            identity.userHash?.let { put("user_hash", JsonPrimitive(it)) }
        }

    /** Forget what's queued (an opt-out: nothing collected before it leaves the device). */
    public suspend fun clear() {
        safely { queue.clear().let { true } }
    }

    /**
     * Send what's queued. [Flushed.later] is true when the service couldn't be reached (or asked to
     * wait), so the caller can back off and try again.
     */
    public suspend fun flush(): Flushed {
        var later = false
        return orNull {
            val sent =
                queue.flush(batch = MAX_EVENTS_PER_BATCH) { items ->
                    send(items).also { later = it == Delivery.LATER }
                }
            Flushed(sent, later)
        } ?: Flushed(0, true)
    }

    /**
     * One chunk, in order: a run of one person's events (with the same hash) goes as one batch;
     * identify and consent go one by one. Any "later" stops and keeps the whole chunk, to be resent
     * (safely) next time.
     */
    private suspend fun send(items: List<JsonObject>): Delivery {
        var sent = false
        var i = 0
        while (i < items.size) {
            val item = items[i]
            val hash = item.text("user_hash")
            val extra = if (hash != null) mapOf(USER_HASH_HEADER to hash) else emptyMap()
            val outcome: Outcome<JsonObject> =
                when (item.text("kind")) {
                    "identify" -> {
                        i++
                        transport.postJson("/sdk/v1/identify", item.getValue("body"), extra) { it }
                    }

                    "consent" -> {
                        i++
                        transport.putJson("/sdk/v1/consent", item.getValue("body"), extra) { it }
                    }

                    "install_consent" -> {
                        i++
                        transport.putJson("/sdk/v1/install/consent", item.getValue("body"), extra) { it }
                    }

                    "install_event" -> {
                        val run =
                            items
                                .subList(i, items.size)
                                .asSequence()
                                .takeWhile { it.text("kind") == "install_event" }
                                .take(MAX_EVENTS_PER_BATCH)
                                .toList()
                        i += run.size
                        val body = buildJsonObject { put("events", JsonArray(run.map { it.getValue("event") })) }
                        transport.postJson("/sdk/v1/install/events", body, extra) { it }
                    }

                    "event" -> {
                        val run = eventRun(items, i)
                        i += run.size
                        val body =
                            buildJsonObject {
                                put("external_id", JsonPrimitive(item.text("external_id")))
                                put("events", JsonArray(run.map { it.getValue("event") }))
                            }
                        transport.postJson("/sdk/v1/events", body, extra) { it }
                    }

                    else -> {
                        i++ // not one of ours: dropped
                        continue
                    }
                }
            when (deliveryOf(outcome)) {
                Delivery.LATER -> return Delivery.LATER
                Delivery.SENT -> sent = true
                Delivery.DROPPED -> Unit
            }
        }
        return if (sent) Delivery.SENT else Delivery.DROPPED
    }

    /** The events from [start] on that go in one request: one person's, with the same hash, at most a batch. */
    private fun eventRun(
        items: List<JsonObject>,
        start: Int,
    ): List<JsonObject> {
        val first = items[start]
        fun sameRun(o: JsonObject) = o.text("kind") == "event" && o.text("external_id") == first.text("external_id") && o.text("user_hash") == first.text("user_hash")
        return items.subList(start, items.size).asSequence().takeWhile(::sameRun).take(MAX_EVENTS_PER_BATCH).toList()
    }

    public companion object {
        public const val DEFAULT_MAX_ITEMS: Int = 200
    }
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

/** Runs [body]; anything it throws is false. */
private suspend fun safely(body: suspend () -> Boolean): Boolean = orNull { body() } ?: false

/** A time as the service takes it: UTC, with its offset (a naive local time is refused). */
public fun profileTime(at: Instant): String = at.toString()

/** `IdentifyIn`. Absent fields are left out, never sent as null. */
@HiddenFromObjC // JSON items are the SDKs' plumbing: a JsonObject (a Map) can't cross into Swift.
public fun identifyBody(
    externalId: String,
    email: String? = null,
    phone: String? = null,
    attributes: Map<String, Any?> = emptyMap(),
): JsonObject {
    val e = email?.trim()?.lowercase()
    val p = phone?.trim()?.replace(PHONE_NOISE, "")
    val plus = if (p != null && p.startsWith("00")) "+${p.substring(2)}" else p
    val attrs = scalarMap(attributes, MAX_ATTRIBUTES)
    return buildJsonObject {
        put("external_id", JsonPrimitive(externalId))
        if (e != null && e.length <= MAX_EMAIL && EMAIL.matches(e)) put("email", JsonPrimitive(e))
        if (plus != null && PHONE.matches(plus)) put("phone", JsonPrimitive(plus))
        if (attrs.isNotEmpty()) put("attributes", attrs)
    }
}

/** `EventIn`. */
@HiddenFromObjC
public fun eventJson(
    name: String,
    properties: Map<String, Any?> = emptyMap(),
    at: Instant,
    eventId: String? = null,
): JsonObject {
    val props = scalarMap(properties, MAX_PROPERTIES)
    return buildJsonObject {
        put("name", JsonPrimitive(name))
        if (props.isNotEmpty()) put("properties", props)
        put("occurred_at", JsonPrimitive(profileTime(at)))
        if (eventId != null) put("event_id", JsonPrimitive(eventId))
    }
}

/** `ConsentIn`. */
@HiddenFromObjC
public fun consentBody(
    externalId: String,
    channel: String,
    granted: Boolean,
    at: Instant,
): JsonObject =
    buildJsonObject {
        put("external_id", JsonPrimitive(externalId))
        put("channel", JsonPrimitive(channel))
        put("granted", JsonPrimitive(granted))
        put("occurred_at", JsonPrimitive(profileTime(at)))
    }

/** `InstallConsentIn`: an install's choice before sign-in. */
@HiddenFromObjC
public fun installConsentBody(
    channel: String,
    granted: Boolean,
    at: Instant,
): JsonObject =
    buildJsonObject {
        put("channel", JsonPrimitive(channel))
        put("granted", JsonPrimitive(granted))
        put("occurred_at", JsonPrimitive(profileTime(at)))
    }

/**
 * What the service takes as attributes or properties: at most [cap], keyed by letters, digits,
 * `_ . -` (64 at most, no contact detail), and valued by a string (1000 at most), a finite number,
 * a boolean or null. Anything else is left out rather than failing the whole request.
 */
@HiddenFromObjC
public fun scalarMap(
    values: Map<String, Any?>,
    cap: Int,
): JsonObject =
    JsonObject(
        values.entries
            .asSequence()
            .filter { (k, _) -> KEY.matches(k) && k.lowercase() !in contactKeys }
            .mapNotNull { (k, v) -> scalar(v)?.let { k to it } }
            .take(cap)
            .toMap(),
    )

/** [v] as the wire takes it, or null when it isn't a scalar the service takes (JSON null is one). */
private fun scalar(v: Any?): JsonElement? =
    when (v) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(v)
        is Int, is Long, is Short, is Byte -> JsonPrimitive(v as Number)
        is Double -> v.takeIf { it.isFinite() }?.let(::JsonPrimitive)
        is Float -> v.takeIf { it.isFinite() }?.let(::JsonPrimitive)
        is String -> JsonPrimitive(v.take(MAX_STRING))
        else -> null
    }
