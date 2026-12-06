package com.heysada.sanad

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.heysada.sanad.ui.Launcher
import com.heysada.sanad.ui.MessengerOptions
import com.heysada.sanad.ui.Start
import com.heysada.core.SharedPreferencesStore
import com.heysada.core.deviceClass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

// The messenger on Android. The host opens it from its own help button or the launcher; it never
// opens itself, and it never throws into the host.

// The host's whole surface: configure, open (four ways), mask, the badge, close. Every public call
// is guarded: it never throws into the host, whatever goes wrong.
@Suppress("TooManyFunctions", "TooGenericExceptionCaught")
public object AppSupport {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile private var core: SupportCore? = null
    private var callbacks: Application.ActivityLifecycleCallbacks? = null
    private var invocations: Invocations? = null
    private val noBadge = MutableStateFlow(0)

    /** Opening or open: a second tap is a no-op. Main thread only. */
    private var busy = false

    /** What the SupportActivity draws (and where it starts), and that activity. */
    private var pending: Pair<MessengerOptions, Start>? = null
    private var shown: WeakReference<Activity>? = null

    /**
     * Set the options once, at app start (Application.onCreate or the first activity). Sends anything
     * queued while offline, now and whenever the app comes back to the foreground.
     */
    @JvmStatic
    public fun configure(
        context: Context,
        options: AppSupportOptions,
    ) {
        try {
            val store = SharedPreferencesStore(context, "support")
            val c = SupportCore(options, store, scope, platform = "android")
            core = c
            scope.launch {
                migrateQueue(store)
                c.flush()
            }
            val app = context.applicationContext as? Application
            if (app != null && callbacks == null) {
                callbacks = Foreground { core?.flush() }.also(app::registerActivityLifecycleCallbacks)
            }
            // The ways in the host switched on (a shake, a screenshot, the floating launcher):
            // they read the options each time, so a later configure() changes them.
            if (app != null && invocations == null) {
                invocations = Invocations(app, scope) { core }.also(app::registerActivityLifecycleCallbacks)
            }
        } catch (e: RuntimeException) {
            log("configure: $e")
        }
    }

    /** Mark a View that must never leave the device: it is blacked out of the screenshot. */
    @JvmStatic
    @JvmOverloads
    public fun mask(
        view: View,
        masked: Boolean = true,
    ): Unit = markMasked(view, masked)

    /** Unread replies from the team, for the host's own badge. Live while a launcher (or the messenger) is shown. */
    public fun unread(): StateFlow<Int> = core?.unread ?: noBadge

    /**
     * Open the messenger over [activity] (its home). Returns at once; never throws. Main thread.
     * [topic], [attributes] and [message] go with a message the user then writes: see [openContact].
     */
    @JvmStatic
    @JvmOverloads
    public fun open(
        activity: Activity,
        language: SupportLanguage? = null,
        email: String? = null,
        topic: String? = null,
        attributes: Map<String, Any?> = emptyMap(),
        message: String? = null,
    ): Unit = show(activity, Start.Home, language, email, OpenWith(topic, attributes, message))

    /**
     * Open straight to the contact form (a new conversation, with the screenshot if the app asks for
     * one). From a failure, say what it was: the [topic] (`payment_failed`), the [attributes] the
     * team needs (`order_id`, `error_code`, `amount`; listed under the form, so the user sees what
     * goes) and a [message] the form starts with.
     */
    @JvmStatic
    @JvmOverloads
    public fun openContact(
        activity: Activity,
        language: SupportLanguage? = null,
        topic: String? = null,
        attributes: Map<String, Any?> = emptyMap(),
        message: String? = null,
    ): Unit = show(activity, Start.Contact, language, null, OpenWith(topic, attributes, message))

    /**
     * The app switched light or dark (null: follow the system): an open messenger redraws in it at
     * once. The same contract as `setMode` on the web SDKs.
     */
    @JvmStatic
    public fun setDarkMode(dark: Boolean?): Unit = com.heysada.sanad.ui.SupportLook.setDarkMode(dark)

    /** Show the floating launcher again after [hideLauncher] (it needs `invocations.launcher`). */
    @JvmStatic
    public fun showLauncher(): Unit = invocations?.showLauncher(true) ?: Unit

    /** Take the floating launcher off the screens (a checkout, a video), until [showLauncher]. */
    @JvmStatic
    public fun hideLauncher(): Unit = invocations?.showLauncher(false) ?: Unit

    /** Support is opening or open: a shake or a screenshot then opens nothing. */
    internal fun isOpen(): Boolean = busy

    /** A shake or a screenshot: open at [start] with the screenshot already taken. */
    internal fun openWith(
        activity: Activity,
        start: Start,
        shot: ByteArray?,
    ): Unit = show(activity, start, null, null, OpenWith(), Shot(shot))

    /** A screenshot taken before Support was asked for (by a shake or a screenshot). */
    private class Shot(
        val bytes: ByteArray?,
    )

    /** Open one conversation (from a push about a reply, say). */
    @JvmStatic
    public fun openConversation(
        activity: Activity,
        id: String,
    ): Unit = show(activity, Start.Conversation(id), null, null)

    /** Open one help article. */
    @JvmStatic
    public fun openArticle(
        activity: Activity,
        id: String,
    ): Unit = show(activity, Start.Article(id), null, null)

    private fun show(
        activity: Activity,
        start: Start,
        language: SupportLanguage?,
        email: String?,
        with: OpenWith = OpenWith(),
        taken: Shot? = null,
    ) {
        try {
            if (busy) return
            val c = core
            if (c == null || c.options.appKey.isEmpty() || c.options.apiUrl.isEmpty()) {
                log("call AppSupport.configure() with appKey and apiUrl first")
                return
            }
            busy = true
            scope.launch {
                var started = false
                try {
                    started = prepareAndStart(activity, c, start, language, email, with, taken)
                } catch (e: Exception) {
                    log("open: $e")
                } finally {
                    if (!started) {
                        pending = null
                        busy = false
                        log("Support was not shown")
                    }
                }
            }
        } catch (e: RuntimeException) {
            busy = false
            log("open: $e")
        }
    }

    private suspend fun prepareAndStart(
        activity: Activity,
        c: SupportCore,
        start: Start,
        language: SupportLanguage?,
        email: String?,
        with: OpenWith,
        taken: Shot?,
    ): Boolean {
        // Before the SDK draws anything: the host's own window (the SDK's launcher hidden), or the
        // one a shake or a screenshot took.
        val shot =
            taken?.bytes ?: if (taken != null) {
                null
            } else {
                try {
                    invocations?.withoutOverlays(activity) { captureWindow(activity) } ?: captureWindow(activity)
                } catch (e: Exception) {
                    log("screenshot: $e")
                    null
                }
            }
        val facts =
            PlatformFacts(
                os = "android",
                osVersion = Build.VERSION.RELEASE,
                deviceClass = deviceClass(activity.resources.configuration.smallestScreenWidthDp.toDouble()),
                locale = activity.resources.configuration.locales.get(0)?.language,
            )
        val o = c.prepare(facts, language, email, shot, with) ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        pending = o to start
        activity.startActivity(Intent(activity, SupportActivity::class.java))
        return true
    }

    /** The SupportActivity takes what to draw. Null when there is none (it then finishes at once). */
    internal fun attach(activity: SupportActivity): Pair<MessengerOptions, Start>? {
        val o = pending ?: return null
        shown = WeakReference(activity)
        return o
    }

    /** Support closed: the image goes with it, and nothing here keeps a reference. */
    internal fun detach(activity: SupportActivity) {
        if (shown?.get() !== activity) return
        shown = null
        pending = null
        busy = false
    }

    /** Close Support if it is open. */
    @JvmStatic
    public fun close() {
        try {
            shown?.get()?.finish()
        } catch (e: RuntimeException) {
            log("close: $e")
        }
    }

    internal fun badgeSession(): SupportCore? = core
}

/**
 * The launcher: a round button with the unread badge, at the screen's end side (right in English,
 * left in Arabic) above [bottom]. Put it in a full-screen Box of your layout; it opens the messenger.
 */
@Composable
public fun BoxScope.SupportLauncher(
    bottom: Dp = 16.dp,
    colour: Color? = null,
    label: String? = null,
) {
    val context = LocalContext.current
    var unread by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        val c = AppSupport.badgeSession() ?: return@LaunchedEffect
        val session = c.session()
        session.start()
        try {
            session.unread.collect { unread = it }
        } finally {
            session.stop()
        }
    }
    val ar = context.resources.configuration.locales.get(0)?.language == "ar"
    val t = strings.getValue(if (ar) SupportLanguage.Ar else SupportLanguage.En)
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottom)) {
        Launcher(unread = unread, label = label ?: t.launcher, unreadLabel = t.unread, colour = colour) {
            (context as? Activity)?.let { AppSupport.open(it) }
        }
    }
}

/** Messages queued by the earlier Android SDK (`{id, ticket, at}`) read as the core's queue (`{id, item, at}`). */
private suspend fun migrateQueue(store: SharedPreferencesStore) {
    val raw = runCatching { store.get(QUEUE_KEY) }.getOrNull() ?: return
    if (!raw.contains("\"ticket\"")) return
    runCatching { store.set(QUEUE_KEY, raw.replace("\"ticket\":", "\"item\":")) }
}

/** Calls [onForeground] when the app's first activity starts again (the app came back). */
private class Foreground(
    private val onForeground: () -> Unit,
) : Application.ActivityLifecycleCallbacks {
    private var started = 0

    override fun onActivityStarted(activity: Activity) {
        if (started++ == 0) onForeground()
    }

    override fun onActivityStopped(activity: Activity) {
        if (started > 0) started--
    }

    override fun onActivityCreated(
        activity: Activity,
        savedInstanceState: Bundle?,
    ) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(
        activity: Activity,
        outState: Bundle,
    ) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
