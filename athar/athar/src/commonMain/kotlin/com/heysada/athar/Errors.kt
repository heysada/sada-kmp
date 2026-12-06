package com.heysada.athar

import com.heysada.core.Consent
import com.heysada.core.Identity
import com.heysada.core.KeyValueStore
import com.heysada.core.installId
import kotlin.concurrent.Volatile

/**
 * How [Errors] is set up; only [dsn] is required.
 *
 * @property dsn the app's Sentry DSN, from the panel (Apps → the app's key):
 *   `https://<key>@<host>/ingest/<n>`.
 * @property release the build, e.g. `shop@4.2.0+42`. Release health is counted per release, and an
 *   R8 mapping uploaded without its id is matched by it.
 * @property environment `production` (the default), `staging`, …
 * @property requireConsent strict mode: nothing is collected until [Errors.grant].
 * @property sampleRate the share of errors sent, 0–1. Sessions are always counted.
 * @property anrTimeoutMillis how long the main thread may be blocked before it is an ANR (Android
 *   below 11; from 11 the system's own ANR is reported, on the next launch).
 */
public class ErrorsOptions(
    public val dsn: String,
    public val release: String? = null,
    public val environment: String = "production",
    public val requireConsent: Boolean = false,
    public val sampleRate: Double? = null,
    public val anrTimeoutMillis: Long = DEFAULT_ANR_MILLIS,
) {
    public companion object {
        /** The Android ANR threshold: the main thread blocked this long. */
        public const val DEFAULT_ANR_MILLIS: Long = 5_000
    }
}

/** How serious a message is. */
public enum class Level { Debug, Info, Warning, Error, Fatal }

/** What a platform runs under [Errors]: its official Sentry SDK. */
internal interface Backend {
    /** Starts the SDK for [userId] (a session's user); false if it could not be started. */
    fun start(
        options: ErrorsOptions,
        userId: String?,
    ): Boolean

    /** Opens and sends a new session: the SDK's own one opens only at its first start. */
    fun startSession()

    fun stop()

    fun setUser(userId: String?)

    fun captureException(error: Throwable): String?

    fun captureMessage(
        message: String,
        level: Level,
    ): String?

    fun addBreadcrumb(
        message: String,
        category: String?,
    )

    fun setTag(
        key: String,
        value: String,
    )

    fun sendFeedback(
        message: String,
        eventId: String?,
    )
}

/**
 * Error and crash reporting over the Sentry protocol: the platform's official Sentry SDK, pointed at
 * the app's DSN, with consent and the user from the shared core. Set it up with the platform's
 * `Errors.init`, as early as possible.
 *
 * Consent is enforced by not starting the SDK at all until collection is allowed: sessions never
 * pass an event filter, so a filter would still send them. Revoking or disabling stops it.
 */
// The SDK's surface is its functions, one per thing a host does.
@Suppress("TooManyFunctions")
public object Errors {
    private const val PREFIX = "errors"

    @Volatile private var backend: Backend? = null

    @Volatile private var options: ErrorsOptions? = null

    @Volatile private var consent: Consent? = null

    @Volatile private var identity: Identity? = null

    @Volatile private var install: String? = null

    @Volatile private var running = false

    @Volatile private var startedBefore = false

    internal suspend fun setUp(
        backend: Backend,
        store: KeyValueStore,
        given: ErrorsOptions,
    ) {
        close()
        this.backend = backend
        options = given
        val consent = Consent(store, PREFIX, given.requireConsent).also { it.load() }
        val identity = Identity(store, PREFIX).also { it.load() }
        this.consent = consent
        this.identity = identity
        install = installId(store, "$PREFIX.install")
        start()
    }

    /** The host's id when it named one, else the install's random id: crash-free users count by it. */
    private fun user(): String? = identity?.userId ?: install

    private fun start() {
        val backend = backend ?: return
        val given = options ?: return
        if (running || consent?.allowed != true) return
        running = backend.start(given, user())
        if (running && startedBefore) backend.startSession()
        startedBefore = startedBefore || running
    }

    /** Whether reports are being collected now. */
    public val isCollecting: Boolean get() = running

    /** Stops collecting and sends what is queued. A later `init` (or [grant]) starts it again. */
    public fun close() {
        if (!running) return
        running = false
        backend?.stop()
    }

    /** The host's own opaque id for its user (never an email or a name), or null on sign-out. */
    public suspend fun identify(
        userId: String?,
        userHash: String? = null,
    ) {
        val identity = identity ?: return
        identity.identify(userId, userHash)
        if (running) backend?.setUser(user())
    }

    /** The user said yes (strict mode): collection starts now and on later launches. */
    public suspend fun grant() {
        val consent = consent ?: return
        consent.grant()
        start()
    }

    /** The user withdrew consent: collection stops now and on later launches. */
    public suspend fun revoke() {
        val consent = consent ?: return
        consent.revoke()
        if (!consent.allowed) close()
    }

    /** Turns collection off (or back on) for this install, whatever the consent. */
    public suspend fun setEnabled(enabled: Boolean) {
        val consent = consent ?: return
        consent.setEnabled(enabled)
        if (consent.allowed) start() else close()
    }

    /** Reports an error the app caught; its event id, or null when not collecting. */
    public fun captureException(error: Throwable): String? = if (running) backend?.captureException(error) else null

    /** Reports a message (an issue grouped by its text). */
    public fun captureMessage(
        message: String,
        level: Level = Level.Info,
    ): String? = if (running) backend?.captureMessage(message, level) else null

    /** Adds a step to the trail sent with the next error. */
    public fun addBreadcrumb(
        message: String,
        category: String? = null,
    ) {
        if (running) backend?.addBreadcrumb(message, category)
    }

    /** Tags every later report (e.g. `screen`, `plan`). */
    public fun setTag(
        key: String,
        value: String,
    ) {
        if (running) backend?.setTag(key, value)
    }

    /**
     * What the user wrote about a problem, shown on the issue in the panel. With [eventId] (what
     * [captureException] returned) it lands on that error's issue; without, on the last one sent.
     */
    public fun sendFeedback(
        message: String,
        eventId: String? = null,
    ) {
        if (running) backend?.sendFeedback(message, eventId)
    }
}
