package com.heysada.sanad

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import com.heysada.sanad.ui.FloatingLauncher
import com.heysada.sanad.ui.ScreenshotPrompt
import com.heysada.sanad.ui.Start
import com.heysada.core.Dock
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.CoreGraphics.CGRectMake
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.preferredLanguages
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleActionSheet
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationUserDidTakeScreenshotNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController
import platform.UIKit.popoverPresentationController
import platform.UIKit.removeFromParentViewController
import platform.UIKit.willMoveToParentViewController
import platform.darwin.NSObjectProtocol

// The ways in SanadApple.configure switches on, on iOS: a shake (CoreMotion's accelerometer while
// the app is active: an SDK can't take the host's responder chain, so `motionEnded` is the host's
// own), the user taking a screenshot (`userDidTakeScreenshotNotification`; the system's image is
// never read), and the floating launcher over the key window. Each screenshot sent is the SDK's own
// masked capture, taken before anything of the SDK's is drawn.

// Long enough to read and reach once the system's screenshot thumbnail (bottom corner) went.
private const val PROMPT_MS = 10_000L
private const val SIZE = 56.0
private const val MARGIN = 20.0
private const val PROMPT_HEIGHT = 72.0
private const val HZ = 0.05

// The launcher's claim on its bottom corner in the core's shared dock, so another SDK's floating
// card rests above it rather than under it.
private const val DOCK_ID = "support-launcher"

@OptIn(ExperimentalForeignApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Suppress("TooManyFunctions")
internal class IosInvocations(
    private val scope: CoroutineScope,
    private val core: () -> SupportCore?,
    private val capture: () -> ByteArray?,
    private val open: (Start, ByteArray?, Boolean) -> Unit,
    private val isOpen: () -> Boolean,
) {
    var invocations = SupportInvocations()
        private set
    private val detector = ShakeDetector()
    private var motion: CMMotionManager? = null
    private val observers = mutableListOf<NSObjectProtocol>()
    private var launcher: UIViewController? = null
    private var launcherShown = true
    private var spot: LauncherSpot? = null
    private val unread = mutableIntStateOf(0)
    private var unreadJob: Job? = null
    private var prompt: UIViewController? = null
    private var promptJob: Job? = null

    /** The SDK's own views over the app: hidden while the app's screen is captured. */
    val overlays: List<UIView> get() = listOfNotNull(launcher?.view, prompt?.view)

    fun apply(set: SupportInvocations) {
        stop()
        invocations = set
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        if (set.shake) {
            observers += center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, main) { _ -> listen(true) }
            observers += center.addObserverForName(UIApplicationWillResignActiveNotification, null, main) { _ -> listen(false) }
            listen(true)
        }
        if (set.screenshot) {
            observers += center.addObserverForName(UIApplicationUserDidTakeScreenshotNotification, null, main) { _ -> onScreenshot() }
        }
        if (set.launcher) {
            observers += center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, main) { _ -> attachLauncher() }
            attachLauncher()
        }
    }

    private fun stop() {
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers.clear()
        listen(false)
        detachLauncher()
    }

    fun showLauncher(shown: Boolean) {
        launcherShown = shown
        if (shown) attachLauncher() else detachLauncher()
    }

    // The shake.

    private fun listen(on: Boolean) {
        if (!on) {
            motion?.stopAccelerometerUpdates()
            motion = null
            return
        }
        if (motion != null) return
        val m = CMMotionManager()
        if (!m.accelerometerAvailable) return
        m.accelerometerUpdateInterval = HZ
        m.startAccelerometerUpdatesToQueue(NSOperationQueue.mainQueue) { data, _ ->
            val shook =
                data?.acceleration?.useContents {
                    // CoreMotion reads in g; the detector in m/s².
                    val g = ShakeDetector.GRAVITY
                    detector.reading(x * g, y * g, z * g, (NSDate().timeIntervalSince1970 * 1000).toLong())
                } ?: false
            if (shook) onShake()
        }
        motion = m
    }

    private fun onShake() {
        if (isOpen()) return
        val shot = capture()
        when (invocations.shakeAction) {
            ShakeAction.Contact -> open(Start.Contact, shot, true)
            ShakeAction.Chooser -> choose(shot)
        }
    }

    private fun choose(shot: ByteArray?) {
        val host = topController() ?: return
        val t = strings.getValue(language())
        val sheet = UIAlertController.alertControllerWithTitle(t.shakeTitle, null, UIAlertControllerStyleActionSheet)
        sheet.addAction(UIAlertAction.actionWithTitle(t.reportProblem, UIAlertActionStyleDefault) { _ -> open(Start.Contact, shot, true) })
        sheet.addAction(UIAlertAction.actionWithTitle(t.getHelp, UIAlertActionStyleDefault) { _ -> open(Start.Home, shot, true) })
        sheet.addAction(UIAlertAction.actionWithTitle(t.notNow, UIAlertActionStyleCancel, null))
        // An iPad shows an action sheet as a popover: it needs a place to point from.
        sheet.popoverPresentationController?.let { p ->
            p.sourceView = host.view
            p.sourceRect = host.view.bounds.useContents { CGRectMake(size.width / 2, size.height / 2, 1.0, 1.0) }
        }
        host.presentViewController(sheet, animated = true, completion = null)
    }

    // The screenshot.

    private fun onScreenshot() {
        if (isOpen()) return
        val shot = capture() // the SDK's own, masked: the screen the user just took
        showPrompt(shot)
    }

    private fun showPrompt(shot: ByteArray?) {
        hidePrompt()
        val window = keyWindow() ?: return
        val root = window.rootViewController ?: return
        val lang = language()
        val vc =
            ComposeUIViewController(configure = {
                enforceStrictPlistSanityCheck = false
                opaque = false
            }) {
                ScreenshotPrompt(
                    t = strings.getValue(lang),
                    language = lang,
                    onOpen = {
                        hidePrompt()
                        open(Start.Contact, shot, true)
                    },
                    onDismiss = ::hidePrompt,
                )
            }
        vc.view.backgroundColor = UIColor.clearColor
        val width = window.bounds.useContents { size.width }
        // At the top, under the status bar: the screenshot thumbnail covers the bottom while it shows.
        val topInset = window.safeAreaInsets.useContents { top }
        vc.view.setFrame(CGRectMake(0.0, topInset, width, PROMPT_HEIGHT))
        root.addChildViewController(vc)
        window.addSubview(vc.view)
        vc.didMoveToParentViewController(root)
        prompt = vc
        promptJob =
            scope.launch {
                delay(PROMPT_MS)
                hidePrompt() // the screenshot goes with it
            }
    }

    private fun hidePrompt() {
        promptJob?.cancel()
        promptJob = null
        prompt?.let(::remove)
        prompt = null
    }

    // The floating launcher.

    private fun attachLauncher() {
        if (!invocations.launcher || !launcherShown) return
        val window = keyWindow() ?: return
        launcher?.let {
            window.bringSubviewToFront(it.view)
            return
        }
        val root = window.rootViewController ?: return
        val lang = language()
        val rtl = lang == SupportLanguage.Ar
        var vc: UIViewController? = null
        vc =
            ComposeUIViewController(configure = {
                enforceStrictPlistSanityCheck = false
                opaque = false
            }) {
                val count by unread
                FloatingLauncher(
                    unread = count,
                    t = strings.getValue(lang),
                    onDrag = { d ->
                        Dock.release(DOCK_ID) // in the user's hand: it holds no corner
                        val view = vc?.view ?: return@FloatingLauncher
                        val scale = view.contentScaleFactor
                        view.center.useContents {
                            view.setCenter(platform.CoreGraphics.CGPointMake(x + d.x / scale, y + d.y / scale))
                        }
                    },
                    onDragEnd = { vc?.view?.let { snap(it, rtl) } },
                    onClick = { open(Start.Home, null, false) },
                )
            }
        val v = vc.view
        v.backgroundColor = UIColor.clearColor
        root.addChildViewController(vc)
        window.addSubview(v)
        vc.didMoveToParentViewController(root)
        place(v, spot ?: LauncherSpot(end = true, bottom = MARGIN.toInt()), rtl)
        launcher = vc
        startUnread()
    }

    private fun detachLauncher() {
        launcher?.let(::remove)
        launcher = null
        Dock.release(DOCK_ID)
        unreadJob?.cancel()
        unreadJob = null
    }

    private fun snap(
        view: UIView,
        rtl: Boolean,
    ) {
        val window = view.window ?: return
        val (w, h) = window.bounds.useContents { size.width to size.height }
        val (cx, cy) = view.center.useContents { x to y }
        val s = snapLauncher(cx, cy, w, h, rtl, SIZE, MARGIN)
        spot = s
        place(view, s, rtl)
    }

    private fun place(
        view: UIView,
        s: LauncherSpot,
        rtl: Boolean,
    ) {
        val window = view.window ?: keyWindow() ?: return
        val (w, h) = window.bounds.useContents { size.width to size.height }
        val inset = window.safeAreaInsets.useContents { bottom }
        // The end side is the right in a left-to-right app, the left in Arabic.
        val right = s.end != rtl
        val x = if (right) w - SIZE - MARGIN else MARGIN
        val bottom = maxOf(s.bottom.toDouble(), MARGIN + inset)
        val y = h - SIZE - bottom
        view.setFrame(CGRectMake(x, y, SIZE, SIZE))
        Dock.claim(DOCK_ID, Dock.cornerOf(s.end, rtl), (bottom + SIZE).toInt())
    }

    private fun startUnread() {
        if (unreadJob != null) return
        val c = core() ?: return
        unreadJob =
            scope.launch {
                val session = c.session()
                session.start()
                try {
                    c.unread.collect { unread.intValue = it }
                } finally {
                    session.stop()
                }
            }
    }

    private fun remove(vc: UIViewController) {
        vc.willMoveToParentViewController(null)
        vc.view.removeFromSuperview()
        vc.removeFromParentViewController()
    }

    private fun language(): SupportLanguage =
        core()?.options?.language
            ?: SupportLanguage.of((NSLocale.preferredLanguages.firstOrNull() as? String)?.substringBefore('-'))
            ?: SupportLanguage.En
}

/**
 * What Swift passes as `[String: Any]` read as Kotlin values: an NSNumber is a Boolean when it was
 * one (its type is a char), else a Long or a Double.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun fromSwift(attributes: Map<Any?, *>?): Map<String, Any?> =
    attributes.orEmpty().entries.associate { (k, v) ->
        k.toString() to
            when (v) {
                is NSNumber ->
                    when (v.objCType?.toKString()) {
                        "c", "B" -> v.boolValue
                        "f", "d" -> v.doubleValue
                        else -> v.longLongValue
                    }

                else -> v
            }
    }
