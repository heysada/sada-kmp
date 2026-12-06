package com.heysada.athar

import io.sentry.Breadcrumb
import io.sentry.DataCollection
import io.sentry.KeyValueCollectionBehavior
import io.sentry.Sentry
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.protocol.Feedback
import io.sentry.protocol.SentryId
import io.sentry.protocol.User

/**
 * The Sentry Java SDK's API, the same on Android and the JVM. [initSdk] is how the target starts it;
 * [configure] is what every start sets, on either.
 */
// One override per call of the Backend contract.
@Suppress("TooManyFunctions")
internal abstract class SentryBackend : Backend {
    abstract fun initSdk(
        options: ErrorsOptions,
        configure: (SentryOptions) -> Unit,
    )

    open fun afterStart() {}

    final override fun start(
        options: ErrorsOptions,
        userId: String?,
    ): Boolean =
        try {
            initSdk(options) {
                configure(it, options)
                // A session's user (`did`) is the options' distinct id, not the scope's user.
                it.distinctId = userId
            }
            Sentry.setUser(user(userId))
            afterStart()
            Sentry.isEnabled()
        } catch (
            @Suppress("TooGenericExceptionCaught") error: RuntimeException,
        ) {
            System.err.println("errors: not started: $error")
            false
        }

    override fun startSession() {
        Sentry.startSession()
    }

    override fun stop() {
        Sentry.endSession()
        Sentry.close()
    }

    override fun setUser(userId: String?) {
        Sentry.getCurrentScopes().options.distinctId = userId
        Sentry.setUser(user(userId))
    }

    override fun captureException(error: Throwable): String? = Sentry.captureException(error).idOrNull()

    override fun captureMessage(
        message: String,
        level: Level,
    ): String? = Sentry.captureMessage(message, level.sentry()).idOrNull()

    override fun addBreadcrumb(
        message: String,
        category: String?,
    ) {
        Sentry.addBreadcrumb(Breadcrumb(message).apply { this.category = category })
    }

    override fun setTag(
        key: String,
        value: String,
    ) {
        Sentry.setTag(key, value)
    }

    override fun sendFeedback(
        message: String,
        eventId: String?,
    ) {
        val feedback = Feedback(message)
        val associated = eventId?.let(::SentryId) ?: Sentry.getLastEventId()
        if (associated != SentryId.EMPTY_ID) feedback.setAssociatedEventId(associated)
        Sentry.feedback().capture(feedback)
    }

    private fun user(userId: String?): User? = userId?.let { id -> User().apply { this.id = id } }

    private fun SentryId.idOrNull(): String? = if (this == SentryId.EMPTY_ID) null else toString()

    private fun Level.sentry(): SentryLevel =
        when (this) {
            Level.Debug -> SentryLevel.DEBUG
            Level.Info -> SentryLevel.INFO
            Level.Warning -> SentryLevel.WARNING
            Level.Error -> SentryLevel.ERROR
            Level.Fatal -> SentryLevel.FATAL
        }

    companion object {
        fun configure(
            to: SentryOptions,
            options: ErrorsOptions,
        ) {
            to.dsn = options.dsn
            to.release = options.release
            to.environment = options.environment
            options.sampleRate?.let { to.sampleRate = it }
            // No IP address, host name, cookies, headers, bodies, query strings or file paths: the
            // server keeps none, so none are sent. The user is only the id the host (or the install) gave.
            to.isAttachServerName = false
            to.dataCollection =
                DataCollection().apply {
                    userInfo = false
                    cookies = KeyValueCollectionBehavior.off()
                    urlQueryParams = KeyValueCollectionBehavior.off()
                    httpBodies = emptySet()
                    filePaths = false
                    httpHeaders.request = KeyValueCollectionBehavior.off()
                    httpHeaders.response = KeyValueCollectionBehavior.off()
                }
        }
    }
}
