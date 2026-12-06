@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class) // WeakReference: the masked views are the host's

package com.heysada.sanad

import androidx.compose.ui.window.ComposeUIViewController
import com.heysada.sanad.ui.Messenger
import com.heysada.sanad.ui.Start
import com.heysada.core.UserDefaultsStore
import com.heysada.core.deviceClass
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages
import platform.UIKit.UIColor
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIRectFill
import platform.UIKit.UIScreen
import platform.UIKit.UITextField
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.WebKit.WKWebView
import kotlin.native.ref.WeakReference

// The SDK as Swift reaches it (sdk/sanad/ios wraps this in SwiftUI): configure once, then open the
// messenger from the app's own button or the launcher. Kotlin's flows don't cross into Swift on
// their own, so the badge is a callback here, and the messenger is a UIViewController hosting the
// same Compose screens as Android, drawn from the app's design.

// The app's whole surface from Swift: configure, open (four ways), mask, the badge, flush.
@Suppress("TooManyFunctions")
public object SanadApple {
    private val scope = MainScope()
    private var core: SupportCore? = null
    private var busy = false
    private val masked = mutableListOf<WeakReference<UIView>>()
    private val invocations =
        IosInvocations(
            scope,
            core = { core },
            capture = ::capture,
            open = { start, shot, taken -> show(start, null, OpenWith(), if (taken) Shot(shot) else null) },
            isOpen = { busy },
        )

    /** A screenshot taken before Support was asked for (by a shake or a screenshot). */
    private class Shot(
        val bytes: ByteArray?,
    )

    /**
     * Set the options once, at app start (what [AppSupportOptions] holds, each a plain value Swift
     * can pass). Sends anything queued while offline.
     */
    public fun configure(
        appKey: String,
        apiUrl: String,
        language: String?,
        appVersion: String?,
        build: String?,
        email: String?,
        userId: String?,
        userToken: String?,
        shake: Boolean = false,
        shakeOpensContact: Boolean = false,
        screenshot: Boolean = false,
        launcher: Boolean = false,
    ) {
        val ways = SupportInvocations(shake, if (shakeOpensContact) ShakeAction.Contact else ShakeAction.Chooser, screenshot, launcher)
        val options = AppSupportOptions(appKey, apiUrl, SupportLanguage.of(language), appVersion, build, email, userId, userToken, ways)
        val c = SupportCore(options, UserDefaultsStore("support"), scope, platform = "ios")
        core = c
        c.flush()
        invocations.apply(ways)
    }

    /**
     * The app switched light or dark (null: follow the system): an open messenger redraws in it at
     * once. The same contract as `setMode` on the web SDKs.
     */
    public fun setDarkMode(dark: Boolean?): Unit = com.heysada.sanad.ui.SupportLook.setDarkMode(dark)

    /** Show the floating launcher again after [hideLauncher] (it needs `launcher` at configure). */
    public fun showLauncher(): Unit = invocations.showLauncher(true)

    /** Take the floating launcher off the screen (a checkout, a video), until [showLauncher]. */
    public fun hideLauncher(): Unit = invocations.showLauncher(false)

    /** Mark a view that must never leave the device: it is blacked out of the screenshot. */
    public fun mask(view: UIView) {
        masked.removeAll { it.value == null || it.value === view }
        masked += WeakReference(view)
    }

    /** Unread replies from the team: [onChange] with each count, on the main thread. Call the result to stop. */
    public fun watchUnread(onChange: (Int) -> Unit): () -> Unit {
        val c = core ?: return {}
        val job =
            scope.launch {
                val session = c.session()
                session.start()
                try {
                    c.unread.collect { onChange(it) }
                } finally {
                    session.stop()
                }
            }
        return { job.cancel() }
    }

    /** Open the messenger (its home) over the app. Never throws; a second tap while it opens does nothing. */
    public fun open(language: String? = null): Unit = show(Start.Home, language)

    /**
     * Open the messenger (its home) with what a message the user then writes carries: see
     * [openContact]. [attributes] is Swift's `[String: Any]`.
     */
    public fun open(
        language: String?,
        topic: String?,
        attributes: Map<Any?, *>?,
        message: String?,
        words: Map<Any?, *>?,
    ): Unit = show(Start.Home, language, OpenWith(topic, fromSwift(attributes), message, wordsFromSwift(words)))

    /** Open straight to the contact form. */
    public fun openContact(language: String? = null): Unit = show(Start.Contact, language)

    /**
     * Open straight to the contact form from a failure: the [topic] (`payment_failed`), the
     * [attributes] the team needs (`order_id`, `error_code`, `amount`; listed under the form, so the
     * user sees what goes), a [message] the form starts with, and [words]: those codes as the user
     * reads them (Swift's `[String: String]`).
     */
    public fun openContact(
        language: String?,
        topic: String?,
        attributes: Map<Any?, *>?,
        message: String?,
        words: Map<Any?, *>?,
    ): Unit = show(Start.Contact, language, OpenWith(topic, fromSwift(attributes), message, wordsFromSwift(words)))

    /** Open one conversation (from a push about a reply, say). */
    public fun openConversation(id: String): Unit = show(Start.Conversation(id), null)

    /** Open one help article. */
    public fun openArticle(id: String): Unit = show(Start.Article(id), null)

    private fun show(
        start: Start,
        language: String?,
        with: OpenWith = OpenWith(),
        taken: Shot? = null,
    ) {
        val c = core
        if (c == null) {
            log("call SanadApple.configure() with appKey and apiUrl first")
            return
        }
        if (busy) return
        busy = true
        scope.launch {
            var shown = false
            try {
                val shot = if (taken != null) taken.bytes else capture()
                val facts =
                    PlatformFacts(
                        os = "ios",
                        osVersion = platform.UIKit.UIDevice.currentDevice.systemVersion,
                        deviceClass = deviceClass(shortestSide()),
                        locale = (NSLocale.preferredLanguages.firstOrNull() as? String)?.substringBefore('-'),
                    )
                val o = c.prepare(facts, SupportLanguage.of(language), null, shot, with) ?: return@launch
                val host = topController() ?: return@launch
                var controller: UIViewController? = null
                controller =
                    ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
                        Messenger(o, start = start) {
                            controller?.dismissViewControllerAnimated(true) { busy = false }
                        }
                    }.apply { modalPresentationStyle = UIModalPresentationFullScreen }
                host.presentViewController(controller, animated = true, completion = null)
                shown = true
            } finally {
                if (!shown) busy = false
            }
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun shortestSide(): Double = UIScreen.mainScreen.bounds.useContents { minOf(size.width, size.height) }

    /**
     * One still image of the app's key window as the user sees it, taken before the messenger draws:
     * secure text fields, web views and every [mask]ed view blacked out before anyone sees it. PNG,
     * at most 2× and [MAX_SIDE] on a side.
     */
    @OptIn(ExperimentalForeignApi::class)
    private fun capture(): ByteArray? =
        runCatching {
            val window = keyWindow() ?: return null
            val covers = mutableListOf<UIView>()
            fun visit(v: UIView) {
                if (covered(v)) {
                    covers += v
                    return
                }
                v.subviews.filterIsInstance<UIView>().forEach(::visit)
            }
            visit(window)
            // The SDK's own launcher and prompt are never part of the app's screen.
            val hidden = invocations.overlays.filter { !it.hidden }
            hidden.forEach { it.hidden = true }
            val bounds = window.bounds
            val format =
                UIGraphicsImageRendererFormat.defaultFormat().apply {
                    scale = bounds.useContents { captureScale(UIScreen.mainScreen.scale.toFloat(), size.width.toFloat(), size.height.toFloat()) }.toDouble()
                }
            val image =
                UIGraphicsImageRenderer(bounds = bounds, format = format).imageWithActions { _ ->
                    window.drawViewHierarchyInRect(bounds, afterScreenUpdates = hidden.isNotEmpty())
                    UIColor.blackColor.setFill()
                    for (v in covers) UIRectFill(v.convertRect(v.bounds, toView = window))
                }
            hidden.forEach { it.hidden = false }
            UIImagePNGRepresentation(image)?.toByteArray()
        }.getOrNull()

    /** A view blacked out of the screenshot: a secure text field, a web view, or one the host [mask]ed. */
    private fun covered(v: UIView): Boolean = (v is UITextField && v.isSecureTextEntry()) || v is WKWebView || masked.any { it.value === v }

    /** The app is in the foreground again: send what waited. */
    public fun flush() {
        core?.flush()
    }
}

/** Swift's `[String: String]` of words for the app's codes: anything not text on both sides goes. */
internal fun wordsFromSwift(words: Map<Any?, *>?): Map<String, String> =
    words.orEmpty().mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }.toMap()
