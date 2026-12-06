package com.heysada.nida

import com.heysada.core.BoundedQueue
import com.heysada.core.CoreJson
import com.heysada.core.Failure
import com.heysada.core.Identity
import com.heysada.core.KeyValueStore
import com.heysada.core.MemoryStore
import com.heysada.core.Outcome
import com.heysada.core.Profiles
import com.heysada.core.Transport
import com.heysada.core.WhenFull
import com.heysada.core.deliveryOf
import com.heysada.core.installId
import com.heysada.core.uuid4
import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import ui.view.BundleAnswer
import ui.view.DesignKeeper
import ui.view.ViewJson
import ui.view.ViewNode
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

// The in-app messages engine. One decide per session covers every placement the app shows; a
// message is ready once its pictures are (the host's [NidaOptions.precache]). Popups, splashes and
// stories wait in the presenter queue for [NidaScope]; floating buttons and toasts float in it.
// Nothing here throws into the host.

internal const val SDK_VERSION = "0.1.0"
internal const val DECIDE = "/sdk/v1/decide"
internal const val EVENTS = "/sdk/v1/events"
internal const val DESIGN = "/sdk/v1/design/bundle"
internal const val PUSH_TOKENS = "/sdk/v1/push-tokens"
private const val MAX_PLACEMENTS = 10
private const val MAX_EVENTS = 50
private const val MAX_QUEUED = 500
private const val TOO_MANY = 429
private const val HTTP_OK = 200
private const val NOT_FOUND = 404
private const val MAX_PLACEMENT_LENGTH = 64
private const val RETRY_SECONDS = 180
private const val MAX_SEEN = 200
private val TRIGGER_NAME = Regex("^[a-z][a-z0-9_.:-]{0,63}$")

/** What a format's own button asks of the service: the server decides each. */
public enum class Act(
    public val wire: String,
    internal val path: String,
) {
    Claim("claim", "/sdk/v1/coupons/claim"),
    Play("play", "/sdk/v1/draws/play"),
    Checkin("checkin", "/sdk/v1/checkins"),
    ;

    public companion object {
        /** The act a format's view answers with, or null. */
        public fun of(answer: String?): Act? = entries.firstOrNull { it.wire == answer }
    }
}

/** What the user did with a message. */
public enum class Interaction(
    public val wire: String,
) {
    Impression("impression"),
    Click("click"),
    Dismiss("dismiss"),
    PageView("page_view"),
    Conversion("conversion"),
}

/** The formats a banner placement shows over the app, not where the banner sits. */
internal val OVERLAID = setOf("floating", "toast")

/** One decided message, for one placement. */
public data class NidaMessage(
    val id: String,
    val placement: String,
    /** `banner`, `popup`, `inapp` or `inbox_card`. */
    val type: String,
    /** The variant as decided: its texts in one language, and their direction. */
    val variant: JsonObject,
    val view: ViewNode,
    val designVersion: String?,
    /** Its format (`splash`, `stories`, `coupon`…); null for a classic message. */
    val layout: String?,
    /** The format's settings as served (a popup's `presentation`, a splash's timers…). */
    val format: JsonObject,
    val expiresAt: Instant?,
    val test: Boolean,
) {
    val language: String get() = variant.text("language") ?: "en"
    val rtl: Boolean get() = variant.text("dir") == "rtl"
    val ctaUrl: String? get() = variant.text("cta_url")

    /** Drawn where its placement sits: a banner (not floating, not a toast), or an inbox card
     *  where the app puts its inbox. */
    val inline: Boolean get() = (type == "banner" || type == "inbox_card") && layout !in OVERLAID

    /** Shown over the app: a dialog, a sheet, a page, a splash. */
    val presented: Boolean get() = type == "popup" || type == "inapp"

    /** A story's ring label: the format's `ring_label`, else its title. */
    val ringLabel: String get() = word("ring_label") ?: variant.text("title") ?: ""

    /** A story's ring picture: its first page's, else its own media's (a video's poster). */
    val ringPicture: String?
        get() {
            val first = ((variant["pages"] as? JsonArray)?.firstOrNull() as? JsonObject)
            val media = first?.get("media") as? JsonObject ?: variant["media"] as? JsonObject
            return if (media?.text("kind") == "video") media.text("poster_url") else media?.text("url")
        }

    /** How many pages it shows (one at least). */
    internal val pageCount: Int get() = maxOf((variant["pages"] as? JsonArray)?.size ?: 0, 1)

    internal fun setting(key: String): JsonPrimitive? = format[key] as? JsonPrimitive

    /** The pictures and videos it shows: its own media (a video's poster with it), the pages'. */
    val media: List<Pair<String, Boolean>>
        get() {
            val out = mutableListOf<Pair<String, Boolean>>()
            fun add(m: JsonElement?) {
                val o = m as? JsonObject ?: return
                val url = o.text("url") ?: return
                val video = o.text("kind") == "video"
                out += url to video
                if (video) o.text("poster_url")?.let { out += it to false }
            }
            add(variant["media"])
            (variant["pages"] as? JsonArray)?.forEach { add((it as? JsonObject)?.get("media")) }
            return out
        }

    internal companion object {
        /** A decision's one message (its `message`). */
        fun of(d: JsonObject): NidaMessage? {
            val placement = d.text("placement") ?: return null
            val m = d["message"] as? JsonObject ?: return null
            return parse(placement, m, (m["test"] as? JsonPrimitive)?.booleanOrNull ?: (d["test"] as? JsonPrimitive)?.booleanOrNull ?: false)
        }

        /** Every message a decision served, best first (`messages`; an older service's one `message`).
         * One that can't be drawn here (a push, no view) is left out alone. */
        fun allOf(d: JsonObject): List<NidaMessage> {
            val placement = d.text("placement") ?: return emptyList()
            val all = d["messages"] as? JsonArray ?: return listOfNotNull(of(d))
            val decisionTest = (d["test"] as? JsonPrimitive)?.booleanOrNull ?: false
            return all.mapIndexedNotNull { i, e ->
                val m = e as? JsonObject ?: return@mapIndexedNotNull null
                parse(placement, m, (m["test"] as? JsonPrimitive)?.booleanOrNull ?: (i == 0 && decisionTest))
            }.distinctBy { it.id }
        }

        private fun parse(
            placement: String,
            m: JsonObject,
            test: Boolean,
        ): NidaMessage? {
            val type = m.text("type") ?: return null
            val id = m.text("id") ?: return null
            val variant = m["variant"] as? JsonObject ?: return null
            val view = (m["view"] as? JsonObject)?.let { viewOf(it) } ?: return null
            if (type == "push") return null
            return NidaMessage(
                id = id,
                placement = placement,
                type = type,
                variant = variant,
                view = view,
                designVersion = m.text("design_version"),
                layout = m.text("layout"),
                format = m["content"] as? JsonObject ?: JsonObject(emptyMap()),
                expiresAt = m.text("expires_at")?.let { runCatching { Instant.parse(it) }.getOrNull() },
                test = test,
            )
        }
    }
}

internal fun viewOf(o: JsonObject): ViewNode? = runCatching { ViewJson.decodeFromJsonElement(ViewNode.serializer(), o) }.getOrNull()

internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

/** An act's answer: the service's as it is, and the view redrawn with it when design drew one. */
public data class ActResult(
    val status: String,
    val answer: JsonObject,
    val view: ViewNode?,
)

public data class NidaOptions(
    /** The publishable key (`ipk_…`), from the panel → Keys. */
    val appKey: String,
    /** Where the service serves `/sdk/v1`. */
    val apiUrl: String,
    /** Every placement key the app shows (at most 10): one decide asks for all of them. */
    val placements: List<String>,
    /** `en` or `ar`. */
    val language: String = "en",
    /** About the app, for audience rules that read the decide's context (at most 20 values). */
    val context: Map<String, String> = emptyMap(),
    /** A call to action's link, which the app opens. */
    val onOpenUrl: (url: String, message: NidaMessage) -> Unit = { _, _ -> },
    /** A push decided here was opened ([Nida.handlePush]). */
    val onPushOpened: (messageId: String, placement: String?) -> Unit = { _, _ -> },
    /** False: [NidaScope] presents nothing; the app draws messages itself. */
    val presentPopups: Boolean = true,
    /** Loads (caches) a picture or a video before its message shows; true when it is there. A
     * picture that won't load keeps its message back. The default trusts the renderer's own load. */
    val precache: suspend (url: String, video: Boolean) -> Boolean = { _, _ -> true },
    /** Where the profiles service serves `/sdk/v1` (with [profilesKey]): [Nida.identify]'s
     * attributes go there, and the placements are decided again once they have reached it. */
    val profilesUrl: String? = null,
    /** The profiles service's publishable key. */
    val profilesKey: String? = null,
    /** Send the app's own lifecycle to Profiles (with [profilesUrl] and [profilesKey]):
     * `app_installed` once per install and `app_opened` each launch, before sign-in too. Journeys
     * start on them, and the dormant ones read when the person last opened the app. */
    val trackAppLifecycle: Boolean = true,
)

/** The engine behind [Nida] and the composables: the SDK's one facade over the service. */
@Suppress("TooManyFunctions")
public class NidaEngine internal constructor(
    private val now: () -> Instant = { Clock.System.now() },
) {
    internal var options: NidaOptions? = null
    private var store: KeyValueStore = MemoryStore()
    private var transport: Transport? = null
    private var identity: Identity? = null
    private var profiles: Profiles? = null
    private var queue: BoundedQueue? = null
    private var placements: List<String> = emptyList()
    internal var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal var design: DesignKeeper? = null
    public var installId: String? = null
        private set

    private val overlaysAllowed = MutableStateFlow(true)

    /** The host's word ([Nida.setOverlaysShown]): false over its own full-screen moments. */
    public val overlaysShown: StateFlow<Boolean> = overlaysAllowed.asStateFlow()

    internal fun setOverlaysShown(shown: Boolean) {
        overlaysAllowed.value = shown
    }

    private val _ready = MutableStateFlow<Map<String, NidaMessage>>(emptyMap())

    /** Ready messages by placement. */
    public val ready: StateFlow<Map<String, NidaMessage>> = _ready.asStateFlow()
    private val _readyLists = MutableStateFlow<Map<String, List<NidaMessage>>>(emptyMap())

    /** Every ready message by placement, best first (a stories row's rings); a placement's first is
     * [ready]'s. A message whose pictures won't load is left out alone. */
    public val readyLists: StateFlow<Map<String, List<NidaMessage>>> = _readyLists.asStateFlow()
    private val seenNow = MutableStateFlow<Set<String>>(emptySet())
    private var seenOrder: List<String> = emptyList()

    /** The stories this user has watched on this device (kept across launches). */
    public val seenStories: StateFlow<Set<String>> = seenNow.asStateFlow()
    private val openNow = MutableStateFlow<OpenStories?>(null)

    /** The stories viewer over the app, when one is open ([NidaScope] draws it). */
    internal val opened: StateFlow<OpenStories?> = openNow.asStateFlow()
    private val dismissedNow = MutableStateFlow<Set<String>>(emptySet())
    internal val dismissed: StateFlow<Set<String>> = dismissedNow.asStateFlow()
    private val redrawnNow = MutableStateFlow<Map<String, ViewNode>>(emptyMap())
    internal val redrawn: StateFlow<Map<String, ViewNode>> = redrawnNow.asStateFlow()
    private val actingNow = MutableStateFlow<Set<String>>(emptySet())
    internal val acting: StateFlow<Set<String>> = actingNow.asStateFlow()
    private val waitingNow = MutableStateFlow<List<NidaMessage>>(emptyList())

    /** Popups, splashes and the like, waiting for [NidaScope]. */
    internal val waiting: StateFlow<List<NidaMessage>> = waitingNow.asStateFlow()
    private val presentedThisSession = mutableSetOf<String>()
    private val reported = mutableSetOf<String>()
    private val actIds = mutableMapOf<String, String>()
    private val lock = Mutex()
    private var decided = false
    private var generation = 0
    private var blockedUntil: Instant? = null

    public val externalId: String? get() = identity?.userId

    public suspend fun configure(
        o: NidaOptions,
        client: HttpClient = HttpClient(),
        store: KeyValueStore? = null,
        scope: CoroutineScope? = null,
    ) {
        runCatching {
            scope?.let { this.scope = it }
            this.store = store ?: this.store
            placements =
                o.placements
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it.length <= MAX_PLACEMENT_LENGTH }
                    .distinct()
                    .take(MAX_PLACEMENTS)
            val install = installId(this.store, "nida.install")
            installId = install
            val t =
                Transport(
                    o.apiUrl,
                    mapOf("X-App-Key" to o.appKey, "X-App-Install" to install, "X-App-SDK" to "kmp/$SDK_VERSION"),
                    client,
                )
            transport = t
            val who = Identity(this.store, "nida").also { it.load() }
            identity = who
            val profilesUrl = o.profilesUrl?.trim().orEmpty()
            val profilesKey = o.profilesKey?.trim().orEmpty()
            profiles =
                if (profilesUrl.isNotEmpty() && profilesKey.isNotEmpty()) {
                    Profiles(profilesUrl, profilesKey, who, this.store, "nida", client, installId = install)
                } else {
                    null
                }
            loadSeen()
            queue = BoundedQueue(this.store, "nida.events", MAX_QUEUED, 7.days, whenFull = WhenFull.DROP_OLDEST)
            design =
                DesignKeeper(
                    read = { etag ->
                        val got =
                            t.call(HttpMethod.Get, DESIGN, null, if (etag == null) emptyMap() else mapOf("If-None-Match" to etag)) {
                                it
                            }
                        when (got) {
                            is Outcome.Ok -> BundleAnswer(HTTP_OK, CoreJson.encodeToString(JsonElement.serializer(), got.value), null)
                            is Outcome.Err -> error("design bundle: ${got.failure}")
                        }
                    },
                    scope = this.scope,
                )
            options = o
            profiles?.takeIf { o.trackAppLifecycle }?.let { p ->
                this.scope.launch {
                    p.sessionStarted()
                    p.flush()
                }
            }
            registerPush() // before sign-in too: journeys reach the install
            decide()
        }
    }

    /** The app's own language switch ([Nida.setLanguage]): over the options from then on. */
    private var appLanguage: String? = null

    internal fun language(): String = if ((appLanguage ?: options?.language).orEmpty().startsWith("ar")) "ar" else "en"

    /**
     * The app switched its language: the placements are decided again in it when that changes
     * the variant asked (as Flutter's `setLanguage`); what is drawn, and the SDK's own words, follow.
     */
    internal suspend fun setLanguage(language: String) {
        val before = language()
        appLanguage = language
        if (language() != before && externalId != null) decide(force = true)
    }

    /** The session's one decide, unless it ran ([force]: once more). */
    public suspend fun decide(force: Boolean = false) {
        if (decided && !force) return
        val t = transport ?: return
        val who = externalId ?: return
        if (placements.isEmpty()) return
        blockedUntil?.let { if (now() < it) return }
        val gen = ++generation
        flush()
        val token = runCatching { store.get("nida.token.$who") }.getOrNull()
        val body = body(who, token, null)
        val got = t.postJson(DECIDE, body) { it }
        if (gen != generation || externalId != who) return
        when (got) {
            is Outcome.Ok -> decidedWith(who, got.value, gen)
            is Outcome.Err -> refused(got.failure)
        }
    }

    private suspend fun decidedWith(
        who: String,
        answer: JsonObject,
        gen: Int,
    ) {
        decided = true
        blockedUntil = null
        answer.text("token")?.let { runCatching { store.set("nida.token.$who", it) } }
        redrawnNow.value = emptyMap()
        apply(answer, gen, triggered = false)
    }

    /** A 429 waits out its `retry_after`; any other refusal holds for the session. */
    private fun refused(f: Failure) {
        if (f !is Failure.Rejected) return
        if (f.status == TOO_MANY) blockedUntil = now() + (f.retryAfter ?: RETRY_SECONDS).seconds else decided = true
    }

    private fun body(
        who: String,
        token: String?,
        trigger: Pair<String, String>?,
    ): JsonObject =
        buildJsonObject {
            put("external_id", who)
            put("placements", JsonArray(placements.map { JsonPrimitive(it) }))
            put("language", language())
            val ctx = options?.context.orEmpty().entries.take(20)
            if (ctx.isNotEmpty()) putJsonObject("context") { ctx.forEach { (k, v) -> put(k, v) } }
            if (token != null) put("token", token)
            if (trigger != null) {
                putJsonObject("trigger") {
                    put("kind", trigger.first)
                    put("name", trigger.second)
                }
            }
        }

    /** The messages set to answer an event or a screen, added to what the session shows. */
    public suspend fun trigger(
        kind: String,
        name: String,
    ) {
        val t = transport ?: return
        val who = externalId ?: return
        if (placements.isEmpty() || !TRIGGER_NAME.matches(name)) return
        blockedUntil?.let { if (now() < it) return }
        val gen = generation
        flush()
        val got = t.postJson(DECIDE, body(who, null, kind to name)) { it }
        if (gen != generation || externalId != who) return
        if (got is Outcome.Ok) apply(got.value, gen, triggered = true)
    }

    private suspend fun apply(
        answer: JsonObject,
        gen: Int,
        triggered: Boolean,
    ) {
        val decided = decidedOf(answer, triggered)
        val loaded = loadedOf(decided.values.flatten())
        if (gen != generation) return
        place(decided, loaded)
    }

    /** By placement, what the answer decided, best first (empty: nothing there now); a triggered
     * decide only adds, so what it has nothing for is left out. An ended message is nothing. */
    private fun decidedOf(
        answer: JsonObject,
        triggered: Boolean,
    ): Map<String, List<NidaMessage>> {
        val decisions = (answer["decisions"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val decided = linkedMapOf<String, List<NidaMessage>>()
        for (d in decisions) {
            val placement = d.text("placement") ?: continue
            decided[placement] = NidaMessage.allOf(d).filter { msg -> msg.expiresAt?.let { now() < it } ?: true }
        }
        if (triggered) decided.entries.removeAll { it.value.isEmpty() }
        return decided
    }

    private suspend fun loadedOf(shown: List<NidaMessage>): Map<Pair<String, Boolean>, Boolean> {
        val precache = options?.precache ?: { _, _ -> true }
        return kotlinx.coroutines.coroutineScope {
            shown
                .flatMap { it.media }
                .distinct()
                .map { (url, video) -> async { (url to video) to precache(url, video) } }
                .awaitAll()
                .toMap()
        }
    }

    private suspend fun place(
        decided: Map<String, List<NidaMessage>>,
        loaded: Map<Pair<String, Boolean>, Boolean>,
    ) {
        lock.withLock {
            val next = _ready.value.toMutableMap()
            val lists = _readyLists.value.toMutableMap()
            var waiting = waitingNow.value
            for ((placement, all) in decided) {
                waiting = waiting.filter { it.placement != placement }
                val shown = all.filter { m -> m.media.none { !it.second && loaded[it] != true } }
                val m = shown.firstOrNull()
                if (m == null) {
                    next.remove(placement)
                    lists.remove(placement)
                    continue
                }
                next[placement] = m
                lists[placement] = shown
                shown.forEach { design?.seen(it.designVersion) }
                if (m.presented && options?.presentPopups != false && m.id !in presentedThisSession) waiting = waiting + m
            }
            waitingNow.value = waiting
            _readyLists.value = lists
            _ready.value = next
        }
    }

    /** A placement's stories in row order: the ones not yet watched first, then the watched, each
     * in the server's order; closed ones left out. */
    public fun stories(placement: String): List<NidaMessage> =
        storyOrder(_readyLists.value[placement].orEmpty().filter { it.id !in dismissedNow.value }, seenNow.value)

    /** A story watched through (its last page shown, or the user moved past it): kept on the device
     * for this user, the newest [MAX_SEEN]. */
    public suspend fun markStorySeen(messageId: String) {
        if (messageId in seenNow.value) return
        val who = externalId
        seenOrder = (seenOrder + messageId).takeLast(MAX_SEEN)
        seenNow.value = seenOrder.toSet()
        if (who != null) {
            runCatching { store.set("nida.seen.$who", JsonArray(seenOrder.map { JsonPrimitive(it) }).toString()) }
        }
    }

    private suspend fun loadSeen() {
        val who = externalId
        val saved = if (who == null) null else runCatching { store.get("nida.seen.$who") }.getOrNull()
        seenOrder =
            saved
                ?.let { runCatching { CoreJson.parseToJsonElement(it) as? JsonArray }.getOrNull() }
                .orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .takeLast(MAX_SEEN)
        seenNow.value = seenOrder.toSet()
    }

    /** Opens the stories viewer over the app on [stories], at [start]. */
    public fun openStories(
        stories: List<NidaMessage>,
        start: Int = 0,
    ) {
        if (stories.isEmpty()) return
        openNow.value = OpenStories(stories, start.coerceIn(0, stories.size - 1))
    }

    internal fun closeStories() {
        openNow.value = null
    }

    /** The ready messages the user hasn't closed this session. */
    public fun visible(): List<NidaMessage> = _ready.value.values.filter { it.id !in dismissedNow.value }

    /** The next popup to present: it leaves the queue, and isn't presented again this session. */
    internal fun nextPresented(): NidaMessage? {
        val m = waitingNow.value.firstOrNull() ?: return null
        waitingNow.update { it.drop(1) }
        presentedThisSession += m.id
        return m
    }

    internal fun viewOf(m: NidaMessage): ViewNode = redrawnNow.value[m.id] ?: m.view

    /**
     * Whether what [externalId] is told now differs from what the device last told about them;
     * the new telling is kept. A relaunch that says the same spends no decide (the service's
     * decide budget is a few per install).
     */
    private suspend fun toldNew(
        externalId: String,
        attributes: Map<String, Any?>,
    ): Boolean {
        val told = "$externalId|${attributes.entries.sortedBy { it.key }.joinToString { "${it.key}=${it.value}" }}"
        if (runCatching { store.get("nida.told") }.getOrNull() == told) return false
        runCatching { store.set("nida.told", told) }
        return true
    }

    /**
     * Names the user (null: nobody). With the profiles service configured, the user and
     * [attributes] go to it (a null attribute removes it) and, once they have reached it, the
     * placements are decided again, as an audience may read them; a user hash goes with them.
     */
    public suspend fun identify(
        externalId: String?,
        userHash: String? = null,
        attributes: Map<String, Any?> = emptyMap(),
    ) {
        val id = identity ?: return
        val before = id.userId
        val p = profiles
        val delivered =
            if (p != null && !externalId.isNullOrBlank()) {
                p.identify(externalId, attributes = attributes, userHash = userHash) && !p.flush().later
            } else {
                id.identify(externalId, userHash)
                false
            }
        // Told what it was told last time (a relaunch says the same): nothing new to decide on.
        val fresh = delivered && toldNew(externalId.orEmpty(), attributes)
        if (id.userId == before) {
            if (fresh) decide(force = true)
            return
        }
        generation++
        decided = false
        blockedUntil = null
        _ready.value = emptyMap()
        _readyLists.value = emptyMap()
        openNow.value = null
        loadSeen()
        waitingNow.value = emptyList()
        redrawnNow.value = emptyMap()
        dismissedNow.value = emptySet()
        actIds.clear()
        presentedThisSession.clear()
        reported.clear()
        if (id.userId != null) registerPush()
        decide()
    }

    /** [identify] with no attributes, for a binary linked to this signature. */
    @Deprecated("identify(externalId, userHash, attributes)", level = DeprecationLevel.HIDDEN)
    public suspend fun identify(
        externalId: String?,
        userHash: String?,
    ): Unit = identify(externalId, userHash, emptyMap())

    /** Reports once per kind, message (and page) and session. */
    public suspend fun report(
        kind: Interaction,
        messageId: String,
        page: Int? = null,
    ): Boolean {
        val who = externalId ?: return false
        val q = queue ?: return false
        val key = "${kind.wire}:$messageId${page?.let { ":$it" } ?: ""}"
        if (!reported.add(key)) return false
        if (kind == Interaction.Dismiss) dismissedNow.update { it + messageId }
        val event =
            buildJsonObject {
                put("id", uuid4())
                put("message_id", messageId)
                put("kind", kind.wire)
                put("external_id", who)
                put("at", now().toString())
                if (page != null) put("page", page)
            }
        val queued = q.push(event)
        if (queued) scope.launch { flush() }
        return queued
    }

    /** A link pressed: a click, then the host opens it. */
    public suspend fun click(
        m: NidaMessage,
        url: String? = null,
    ) {
        report(Interaction.Click, m.id)
        val link = url ?: m.ctaUrl ?: return
        runCatching { options?.onOpenUrl?.invoke(link, m) }
    }

    /** A format's own act: the service decides, and answers with the view redrawn with it. */
    public suspend fun act(
        m: NidaMessage,
        act: Act,
    ): ActResult? {
        val t = transport ?: return null
        val who = externalId ?: return null
        if (m.id in actingNow.value) return null
        actingNow.update { it + m.id }
        try {
            val key = "${m.id}/${act.wire}"
            val id = actIds.getOrPut(key) { uuid4() }
            val body =
                buildJsonObject {
                    if (act != Act.Checkin) put("id", id)
                    put("message_id", m.id)
                    put("external_id", who)
                    put("language", m.language)
                    put("view", true)
                }
            val got = t.postJson(act.path, body) { it }
            if (got !is Outcome.Ok || externalId != who) return null
            actIds.remove(key)
            val view = (got.value["view"] as? JsonObject)?.let { viewOf(it) }
            if (view != null) {
                design?.seen(got.value.text("design_version"))
                redrawnNow.update { it + (m.id to view) }
            }
            return ActResult(got.value.text("status") ?: "unavailable", got.value, view)
        } finally {
            actingNow.update { it - m.id }
        }
    }

    /** This install's push token, registered for the identified user (and again after a sign-in).
     * [provider] `fcm` or `apns`; [platform] `android` or `ios`; [environment] `sandbox` for a
     * development build's APNs token. */
    public suspend fun setPushToken(
        token: String,
        provider: String,
        platform: String,
        environment: String = "production",
    ): Boolean {
        val tok = token.trim()
        if (tok.isEmpty() || provider !in setOf("fcm", "apns")) return false
        val saved =
            buildJsonObject {
                put("token", tok)
                put("provider", provider)
                put("platform", platform)
                put("environment", environment)
            }
        runCatching { store.set("nida.push", saved.toString()) }
        return registerPush()
    }

    private suspend fun registerPush(): Boolean {
        val t = transport ?: return false
        val who = externalId // null: the install's, joined to the person when they sign in
        val saved =
            runCatching { store.get("nida.push") }.getOrNull()?.let {
                runCatching { CoreJson.parseToJsonElement(it).jsonObject }.getOrNull()
            } ?: return false
        val body = if (who == null) JsonObject(saved - "external_id") else JsonObject(saved + ("external_id" to JsonPrimitive(who)))
        return t.putJson(PUSH_TOKENS, body) { it } is Outcome.Ok
    }

    /** Signed out on this install: its token leaves the service. */
    public suspend fun clearPushToken(): Boolean {
        runCatching { store.remove("nida.push") }
        val t = transport ?: return false
        val got = t.call(HttpMethod.Delete, PUSH_TOKENS, null, emptyMap()) { it }
        return got is Outcome.Ok || (got as? Outcome.Err)?.failure.let { it is Failure.Rejected && it.status == NOT_FOUND }
    }

    /** A push the user opened: its `data` as it came. A click, then `onPushOpened`. */
    public suspend fun handlePush(data: Map<String, String>): Boolean {
        val id = data["reach_message_id"]?.takeIf { it.isNotEmpty() } ?: return false
        report(Interaction.Click, id)
        runCatching { options?.onPushOpened?.invoke(id, data["reach_placement"]?.takeIf { it.isNotEmpty() }) }
        return true
    }

    /** The reports still waiting on the device for the service. */
    public suspend fun queuedReports(): Int = queue?.size() ?: 0

    public suspend fun flush() {
        val t = transport ?: return
        val q = queue ?: return
        q.flush(batch = MAX_EVENTS) { items ->
            deliveryOf(t.postJson(EVENTS, buildJsonObject { put("events", JsonArray(items)) }) { it })
        }
    }
}

/** A format setting as a number, a flag or a word, else [fallback]. */
internal fun NidaMessage.num(
    key: String,
    fallback: Int,
): Int = setting(key)?.intOrNull ?: fallback

internal fun NidaMessage.flag(
    key: String,
    fallback: Boolean,
): Boolean = setting(key)?.booleanOrNull ?: fallback

internal fun NidaMessage.word(key: String): String? = setting(key)?.contentOrNull

/** The stories viewer's run: the row's stories, and the one it opened on. */
public data class OpenStories(
    val stories: List<NidaMessage>,
    val start: Int,
)

/** A stories row's order: unseen first, then seen, each in the order given. */
internal fun storyOrder(
    stories: List<NidaMessage>,
    seen: Set<String>,
): List<NidaMessage> = stories.filter { it.id !in seen } + stories.filter { it.id in seen }
