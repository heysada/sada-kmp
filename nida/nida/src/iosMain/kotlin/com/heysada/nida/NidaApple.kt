// One bridge function per call Swift makes: the file is the list of them.
@file:Suppress("TooManyFunctions")

package com.heysada.nida

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import platform.UIKit.UIViewController

// What the Swift package (sdk/nida/ios) calls: the engine's suspend calls as completion callbacks,
// and the composables in view controllers SwiftUI hosts. Nothing here throws into the host.

/** Starts the SDK; [done] runs once the first decide (if someone is identified) has answered. */
public fun nidaConfigure(
    appKey: String,
    apiUrl: String,
    placements: List<String>,
    language: String,
    onOpenUrl: (url: String, messageId: String) -> Unit,
    onPushOpened: (messageId: String, placement: String?) -> Unit,
    done: () -> Unit,
): Unit = nidaConfigureWithProfiles(appKey, apiUrl, placements, language, null, null, onOpenUrl, onPushOpened, done)

/** [nidaConfigure], with the profiles service [nidaIdentifyWithAttributes] sends attributes to. */
@Suppress("LongParameterList")
public fun nidaConfigureWithProfiles(
    appKey: String,
    apiUrl: String,
    placements: List<String>,
    language: String,
    profilesUrl: String?,
    profilesKey: String?,
    onOpenUrl: (url: String, messageId: String) -> Unit,
    onPushOpened: (messageId: String, placement: String?) -> Unit,
    done: () -> Unit,
) {
    val e = Nida.engine
    e.scope.launch {
        Nida.configure(
            NidaOptions(
                appKey = appKey,
                apiUrl = apiUrl,
                placements = placements,
                language = language,
                onOpenUrl = { url, m -> onOpenUrl(url, m.id) },
                onPushOpened = onPushOpened,
                profilesUrl = profilesUrl,
                profilesKey = profilesKey,
            ),
        )
        done()
    }
}

public fun nidaIdentify(
    externalId: String?,
    userHash: String?,
    done: () -> Unit,
): Unit = nidaIdentifyWithAttributes(externalId, userHash, emptyMap(), done)

/** [nidaIdentify] with the user's attributes for the profiles service (a null removes one). */
public fun nidaIdentifyWithAttributes(
    externalId: String?,
    userHash: String?,
    attributes: Map<String, Any?>,
    done: () -> Unit,
) {
    Nida.engine.scope.launch {
        Nida.identify(externalId, userHash, attributes)
        done()
    }
}

/** `event` or `screen`, and its name. */
public fun nidaTrigger(
    kind: String,
    name: String,
    done: () -> Unit,
) {
    Nida.engine.scope.launch {
        Nida.engine.trigger(kind, name)
        done()
    }
}

/** The APNs device token (hex) for the identified user; [sandbox] for a development build. */
public fun nidaApnsToken(
    hex: String,
    sandbox: Boolean,
    done: (Boolean) -> Unit,
) {
    Nida.engine.scope.launch {
        done(Nida.setPushToken(hex, "apns", "ios", if (sandbox) "sandbox" else "production"))
    }
}

/** An FCM registration token (an app sending through Firebase on iOS too). */
public fun nidaFcmToken(
    token: String,
    done: (Boolean) -> Unit,
) {
    Nida.engine.scope.launch { done(Nida.setPushToken(token, "fcm", "ios")) }
}

public fun nidaClearPushToken(done: (Boolean) -> Unit) {
    Nida.engine.scope.launch { done(Nida.clearPushToken()) }
}

/** A notification the user opened: its `userInfo` strings. */
public fun nidaHandlePush(
    data: Map<String, String>,
    done: (Boolean) -> Unit,
) {
    Nida.engine.scope.launch { done(Nida.handlePush(data)) }
}

public fun nidaReportConversion(messageId: String) {
    Nida.engine.scope.launch { Nida.reportConversion(messageId) }
}

/** Hears whether something waits to be shown over the app (a popup, or the stories viewer a ring
 * opened): Swift presents [nidaPresenterViewController] while it is true. */
public fun nidaOnPresented(listener: (Boolean) -> Unit) {
    val e = Nida.engine
    e.scope.launch { combine(e.waiting, e.opened) { waiting, open -> waiting.isNotEmpty() || open != null }.collect { listener(it) } }
}

/** A stories placement's row of rings in a view controller; a ring opens the viewer over the app
 * (in [nidaPresenterViewController]). */
public fun nidaStoriesRowViewController(placement: String): UIViewController =
    ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
        StoriesRow(placement)
    }

/** A banner placement in a view controller: the message decided for it, or nothing. */
public fun nidaBannerViewController(placement: String): UIViewController =
    ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
        MessageBanner(placement)
    }

/** What shows over the app (a popup, a splash, a story, a floating button, a toast); [onDone]
 * runs when nothing is left to show. */
public fun nidaPresenterViewController(onDone: () -> Unit): UIViewController =
    ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
        NidaScope(onIdle = onDone) {}
    }
