package com.heysada.athar

import android.content.Context
import com.heysada.core.KeyValueStore
import com.heysada.core.SharedPreferencesStore
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import kotlinx.coroutines.runBlocking

/**
 * Sets error reporting up and, when collection is allowed, starts it: uncaught exceptions, ANRs
 * (the main thread blocked [ErrorsOptions.anrTimeoutMillis] below Android 11, the system's ANR
 * from 11, sent on the next launch), native (NDK) crashes, breadcrumbs and release health. Call it
 * in `Application.onCreate`. It reads the saved consent and user from [store] before it returns.
 */
public fun Errors.init(
    context: Context,
    options: ErrorsOptions,
    store: KeyValueStore = SharedPreferencesStore(context, "errors"),
) {
    runBlocking { setUp(AndroidBackend(context.applicationContext), store, options) }
}

internal class AndroidBackend(
    private val context: Context,
) : SentryBackend() {
    override fun initSdk(
        options: ErrorsOptions,
        configure: (SentryOptions) -> Unit,
    ) {
        SentryAndroid.init(context) { o ->
            configure(o)
            o.isAnrEnabled = true
            o.anrTimeoutIntervalMillis = options.anrTimeoutMillis
            o.isEnableNdk = true
            o.isEnableAutoSessionTracking = true
        }
    }
}
