package com.heysada.athar

import com.heysada.core.KeyValueStore
import com.heysada.core.PreferencesStore
import io.sentry.ITransportFactory
import io.sentry.Sentry
import io.sentry.SentryOptions
import kotlinx.coroutines.runBlocking

/**
 * Sets error reporting up for a desktop or server JVM app and, when collection is allowed, starts
 * it: uncaught exceptions, breadcrumbs, and one session from now until [Errors.close].
 */
public fun Errors.init(
    options: ErrorsOptions,
    store: KeyValueStore = PreferencesStore("errors"),
) {
    runBlocking { setUp(JvmBackend(), store, options) }
}

/** [transport]: where envelopes go instead of the network (the tests). */
internal class JvmBackend(
    private val transport: ITransportFactory? = null,
) : SentryBackend() {
    override fun initSdk(
        options: ErrorsOptions,
        configure: (SentryOptions) -> Unit,
    ) {
        Sentry.init { o ->
            configure(o)
            transport?.let { o.setTransportFactory(it) }
        }
    }

    // The JVM SDK tracks no sessions on its own: one runs while collecting.
    override fun afterStart() {
        Sentry.startSession()
    }
}
