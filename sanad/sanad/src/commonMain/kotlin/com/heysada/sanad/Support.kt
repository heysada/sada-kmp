package com.heysada.sanad

import com.heysada.sanad.ui.Draft
import com.heysada.sanad.ui.MessengerOptions
import com.heysada.sanad.ui.ScreenshotMode
import com.heysada.core.BoundedQueue
import com.heysada.core.CoreJson
import com.heysada.core.Delivery
import com.heysada.core.Failure
import com.heysada.core.KeyValueStore
import com.heysada.core.Outcome
import com.heysada.core.deliveryOf
import com.heysada.core.installId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.jsonObject
import ui.view.DesignKeeper
import kotlin.time.Duration.Companion.days

// What every platform's entry (Android's AppSupport, iOS's SanadApple) shares: the options, the
// one API client, the offline queue, the app's design, the live feed and the messenger's state.
// The host opens it from its own help button or the launcher; it never opens itself, and it never
// throws into the host.

public data class AppSupportOptions(
    /** The app's publishable key (`pk_…`), from the panel → Support apps. */
    val appKey: String,
    /** Where sanad-support's `/sdk/v1` routes are served. */
    val apiUrl: String,
    /** The user's language; falls back to the app's locale, then the app's first language. */
    val language: SupportLanguage? = null,
    val appVersion: String? = null,
    val build: String? = null,
    /** Pre-fill the email field (the user can still change or clear it). */
    val email: String? = null,
    /** The host's id for the signed-in user, sent as `user_id` with a message and the conversations list. */
    val userId: String? = null,
    /**
     * The signed-in user's token from the platform's identify (`X-User-Token`): their conversations
     * follow them to every device. Not yet: until sanad-support runs on the end-user token verifier
     * (chassis 0.38.0), a sent token is refused (401); leave it out until this note is gone.
     */
    val userToken: String? = null,
    /** The ways in the SDK listens for besides the host's own button: shake, screenshot, launcher. */
    val invocations: SupportInvocations = SupportInvocations(),
)

/** The facts a platform knows about where it runs. */
public data class PlatformFacts(
    val os: String,
    val osVersion: String?,
    val deviceClass: String,
    /** The app's own language when the host names none. */
    val locale: String?,
)

/** What the contact form says once sent. */
public sealed class SendOutcome {
    public data object Sent : SendOutcome()

    public data object Queued : SendOutcome()

    public data object QueueFull : SendOutcome()

    public data object RateLimited : SendOutcome()

    public data class Failed(val message: String) : SendOutcome()
}

public const val INSTALL_KEY: String = "support.install"
public const val QUEUE_KEY: String = "support.queue"

/** Messages written offline: text only (a screenshot is never written to storage), 5 at most, for 3 days. */
public const val MAX_QUEUED: Int = 5

private const val CONFIG_TIMEOUT_MS = 5_000L

/** How long an open waits for the app's design before drawing with the one held (or none). */
private const val BUNDLE_WAIT_MS = 2_000L

public class SupportCore(
    public val options: AppSupportOptions,
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
    private val platform: String,
    private val client: io.ktor.client.HttpClient = io.ktor.client.HttpClient(),
) {
    public val queue: BoundedQueue = BoundedQueue(store, QUEUE_KEY, MAX_QUEUED, 3.days)
    private var api0: SanadApi? = null
    private var session0: MessengerSession? = null
    private var keeper0: DesignKeeper? = null
    private var shelf0: DesignShelf? = null

    private val badge = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Unread replies from the team: live while the messenger or a launcher is shown. */
    public val unread: kotlinx.coroutines.flow.StateFlow<Int> = badge

    @kotlin.concurrent.Volatile
    public var language: SupportLanguage = options.language ?: SupportLanguage.En

    public suspend fun api(): SanadApi =
        api0 ?: SanadApi(
            options.apiUrl,
            options.appKey,
            installId(store, INSTALL_KEY),
            platform,
            userToken = { options.userToken },
            client = client,
        ).also { api0 = it }

    /** The messenger's state, one for the app's life: the badge and the open messenger share it. */
    public suspend fun session(): MessengerSession =
        session0 ?: run {
            val api = api()
            MessengerSession(api, LiveFeed(api::events, scope), scope, { language }, options.userId, badge).also { session0 = it }
        }

    /** Sends anything queued while offline, oldest first; stops at the first "later". */
    public fun flush() {
        scope.launch {
            val api = api()
            queue.flush { items ->
                val ticket = runCatching { CoreJson.decodeFromJsonElement(TicketIn.serializer(), items.single()) }.getOrNull()
                if (ticket == null) Delivery.DROPPED else deliveryOf(api.send(ticket, null))
            }
        }
    }

    private suspend fun keeper(): DesignKeeper {
        keeper0?.let { return it }
        val api = api()
        val shelf = DesignShelf(store, options.apiUrl, options.appKey, scope).also { it.fetch() }
        shelf0 = shelf
        return DesignKeeper(read = { etag -> api.designBundle(etag) }, scope = scope, shelf = shelf).also { keeper0 = it }
    }

    /**
     * Everything the messenger needs to open in [wanted] (or the app's locale), with [screenshot]
     * taken before anything was drawn. Null when the key is refused (the reason is logged).
     */
    public suspend fun prepare(
        facts: PlatformFacts,
        wanted: SupportLanguage?,
        email: String?,
        screenshot: ByteArray?,
        with: OpenWith = OpenWith(),
    ): MessengerOptions? {
        val api = api()
        flush() // anything queued goes first
        val asked = wanted ?: options.language ?: SupportLanguage.of(facts.locale) ?: SupportLanguage.En
        val answer = withTimeoutOrNull(CONFIG_TIMEOUT_MS) { api.config(asked.code) } ?: Outcome.Err(Failure.Offline)
        if (answer is Outcome.Err && answer.failure is Failure.Rejected) {
            log((answer.failure as Failure.Rejected).message) // a bad or revoked key
            return null
        }
        // Offline (or the service down, design with it): the form it last filled in this language.
        val offline = answer is Outcome.Err
        val config = savedConfig(store, options.apiUrl, options.appKey, asked.code, (answer as? Outcome.Ok)?.value?.second)
        val keeper = keeper()
        keeper.restore()
        if (!offline && keeper.state.value.bundle?.version != config?.designVersion) {
            withTimeoutOrNull(BUNDLE_WAIT_MS) { keeper.refresh() }
        }
        val lang = offeredLanguage(asked, config)
        language = lang
        val t = strings.getValue(lang)
        val ctx = buildContext(lang, facts.os, facts.osVersion, facts.deviceClass, options.appVersion, options.build)
        val team = teamName(config, t)
        val userEmail = email ?: options.email
        val topic = cleanTopic(with.topic)
        val attributes = cleanAttributes(with.attributes)
        return MessengerOptions(
            t = t,
            language = lang,
            team = team,
            screenshot = screenshot,
            mode = ScreenshotMode.of(config?.screenshotMode ?: "off"),
            offline = offline,
            contextLine = listOfNotNull(describe(ctx, t, lang), describeAttached(topic, attributes, t, lang, with.words)).joinToString("\n"),
            assistant = config?.assistant ?: false,
            form = sheetView(config?.sheetView, userEmail, with.message),
            design = keeper,
            session = session(),
            resolve = api::resolve,
            onAsk = { question, history -> ask(api, question, history, lang) },
            onSend = { d -> send(api, d, ctx, topic, attributes) },
        )
    }

    private fun offeredLanguage(
        asked: SupportLanguage,
        config: SupportConfig?,
    ): SupportLanguage {
        val offered = (config?.languages ?: listOf("en", "ar")).mapNotNull(SupportLanguage::of)
        return if (asked in offered) asked else offered.firstOrNull() ?: SupportLanguage.En
    }

    /** The team's name as the app gives it (kept in its own direction), or the SDK's word for it. */
    private fun teamName(
        config: SupportConfig?,
        t: Strings,
    ): String = (config?.teamName?.takeIf { it.isNotEmpty() } ?: config?.name?.takeIf { it.isNotEmpty() })?.let(::isolateAuto) ?: t.team

    private suspend fun ask(
        api: SanadApi,
        question: String,
        history: List<Turn>,
        lang: SupportLanguage,
    ): AnswerOut =
        when (val r = api.answer(AnswerIn(question, history, lang.code))) {
            is Outcome.Ok -> r.value
            is Outcome.Err -> AnswerOut(answered = false, reason = "unavailable")
        }

    /** The form sent: it starts a conversation, or (offline) waits in the queue without the screenshot. */
    private suspend fun send(
        api: SanadApi,
        d: Draft,
        ctx: DeviceContext,
        topic: String?,
        attributes: kotlinx.serialization.json.JsonObject?,
    ): SendOutcome {
        val ticket =
            TicketIn(
                message = d.message,
                email = d.email,
                category = topic,
                conversation = d.conversation,
                context = ctx,
                userId = options.userId,
                attributes = attributes,
            )
        return when (val r = api.send(ticket, d.screenshot)) {
            is Outcome.Ok -> SendOutcome.Sent

            is Outcome.Err ->
                when (val f = r.failure) {
                    Failure.Offline ->
                        if (queue.push(CoreJson.encodeToJsonElement(TicketIn.serializer(), ticket).jsonObject)) SendOutcome.Queued else SendOutcome.QueueFull

                    is Failure.Rejected -> if (f.status == SanadApi.TOO_MANY) SendOutcome.RateLimited else SendOutcome.Failed(f.message)
                }
        }
    }
}
