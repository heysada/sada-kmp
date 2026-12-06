package com.heysada.sanad

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import com.heysada.sanad.ui.FloatingLauncher
import com.heysada.sanad.ui.ScreenshotPrompt
import com.heysada.sanad.ui.Start
import com.heysada.core.Dock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlin.math.roundToInt

// The ways in AppSupportOptions.invocations switches on, on Android: a shake (the accelerometer,
// while an activity of the app is in front), the user taking a screenshot (Android 14's
// ScreenCaptureCallback, which needs the DETECT_SCREEN_CAPTURE permission the SDK's manifest
// declares; earlier versions have no such event and get none), and the floating launcher on every
// ComponentActivity. Each screenshot sent is the SDK's own masked capture, taken before anything
// of the SDK's is drawn: the system's screenshot is never read.

// Long enough to read and reach once the system's screenshot preview (bottom, a few seconds) went.
private const val PROMPT_MS = 10_000L
private const val LAUNCHER_DP = 56
private const val MARGIN_DP = 20

@Suppress("TooManyFunctions", "TooGenericExceptionCaught")
internal class Invocations(
    private val app: Application,
    private val scope: CoroutineScope,
    private val core: () -> SupportCore?,
) : Application.ActivityLifecycleCallbacks,
    SensorEventListener {
    private val detector = ShakeDetector()
    private var front: WeakReference<Activity>? = null
    private var listening = false
    private var screenCallbacks = HashMap<Activity, Any>()
    private var launcherShown = true
    private var launchers = HashMap<Activity, ComposeView>()

    /** Where the user last dropped the launcher: it stays there on every screen. */
    private var spot: LauncherSpot? = null
    private var prompt: Pair<WeakReference<Activity>, View>? = null
    private var promptJob: Job? = null
    private val unread = mutableIntStateOf(0)
    private var unreadJob: Job? = null

    private val invocations get() = core()?.options?.invocations ?: SupportInvocations()

    fun showLauncher(shown: Boolean) {
        launcherShown = shown
        val a = front?.get() ?: return
        if (shown) attachLauncher(a) else detachLauncher(a)
    }

    // The launcher hides for the capture: it is the SDK's, never part of the host's screen.
    suspend fun withoutOverlays(
        activity: Activity,
        block: suspend () -> ByteArray?,
    ): ByteArray? {
        val hidden = listOfNotNull(launchers[activity], prompt?.second).filter { it.visibility == View.VISIBLE }
        if (hidden.isEmpty()) return block()
        hidden.forEach { it.visibility = View.INVISIBLE }
        try {
            nextFrames()
            return block()
        } finally {
            hidden.forEach { it.visibility = View.VISIBLE }
        }
    }

    override fun onActivityStarted(activity: Activity) {
        if (activity is SupportActivity) return
        if (invocations.screenshot && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            registerScreenshots(activity)
        }
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity is SupportActivity) return
        front = WeakReference(activity)
        if (invocations.shake) listen(true)
        if (invocations.launcher && launcherShown) attachLauncher(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        if (front?.get() === activity) listen(false)
        // Only the screen in front holds a corner: one left in the back stack would lift another
        // SDK's card on the next screen. Claimed again when it is back ([attachLauncher]).
        Dock.release(dockId(activity))
    }

    override fun onActivityStopped(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) unregisterScreenshots(activity)
    }

    override fun onActivityDestroyed(activity: Activity) {
        launchers.remove(activity)
        Dock.release(dockId(activity))
        if (front?.get() === activity) front = null
        if (launchers.isEmpty()) stopUnread()
    }

    override fun onActivityCreated(
        activity: Activity,
        savedInstanceState: Bundle?,
    ) = Unit

    override fun onActivitySaveInstanceState(
        activity: Activity,
        outState: Bundle,
    ) = Unit

    // The shake.

    private fun listen(on: Boolean) {
        val sensors = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        if (on == listening) return
        val accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        listening = on
        if (on) {
            sensors.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
        } else {
            sensors.unregisterListener(this)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        val shook = detector.reading(v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), SystemClock.elapsedRealtime())
        if (shook) front?.get()?.let(::onShake)
    }

    override fun onAccuracyChanged(
        sensor: Sensor?,
        accuracy: Int,
    ) = Unit

    private fun onShake(activity: Activity) {
        if (AppSupport.isOpen() || activity.isFinishing) return
        scope.launch {
            val shot = capture(activity)
            if (activity.isFinishing || activity.isDestroyed) return@launch
            when (invocations.shakeAction) {
                ShakeAction.Contact -> AppSupport.openWith(activity, Start.Contact, shot)
                ShakeAction.Chooser -> choose(activity, shot)
            }
        }
    }

    private fun choose(
        activity: Activity,
        shot: ByteArray?,
    ) {
        val t = strings.getValue(language(activity))
        try {
            AlertDialog
                .Builder(activity)
                .setTitle(t.shakeTitle)
                .setItems(arrayOf(t.reportProblem, t.getHelp)) { _, which ->
                    AppSupport.openWith(activity, if (which == 0) Start.Contact else Start.Home, shot)
                }.setNegativeButton(t.notNow, null)
                .show()
        } catch (e: RuntimeException) {
            log("shake: $e")
        }
    }

    // The screenshot.

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun registerScreenshots(activity: Activity) {
        if (screenCallbacks.containsKey(activity)) return
        val callback = Activity.ScreenCaptureCallback { onScreenshot(activity) }
        try {
            activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
            screenCallbacks[activity] = callback
        } catch (e: SecurityException) {
            log("screenshot prompt: the DETECT_SCREEN_CAPTURE permission is missing ($e)")
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unregisterScreenshots(activity: Activity) {
        val callback = screenCallbacks.remove(activity) as? Activity.ScreenCaptureCallback ?: return
        try {
            activity.unregisterScreenCaptureCallback(callback)
        } catch (e: RuntimeException) {
            log("screenshot prompt: $e")
        }
    }

    private fun onScreenshot(activity: Activity) {
        if (AppSupport.isOpen() || activity.isFinishing || activity !is ComponentActivity) return
        scope.launch {
            // The SDK's own capture, masked, now: the screen the user just took, before the prompt.
            val shot = capture(activity)
            if (activity.isFinishing || activity.isDestroyed) return@launch
            showPrompt(activity, shot)
        }
    }

    private fun showPrompt(
        activity: ComponentActivity,
        shot: ByteArray?,
    ) {
        hidePrompt()
        val content = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        val lang = language(activity)
        val view =
            ComposeView(activity).apply {
                setContent {
                    // Under the status bar, which an edge-to-edge app draws behind.
                    Box(Modifier.statusBarsPadding()) {
                        ScreenshotPrompt(
                            t = strings.getValue(lang),
                            language = lang,
                            onOpen = {
                                hidePrompt()
                                AppSupport.openWith(activity, Start.Contact, shot)
                            },
                            onDismiss = ::hidePrompt,
                        )
                    }
                }
            }
        content.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        prompt = WeakReference<Activity>(activity) to view
        promptJob =
            scope.launch {
                delay(PROMPT_MS)
                hidePrompt() // the screenshot goes with it
            }
    }

    private fun hidePrompt() {
        promptJob?.cancel()
        promptJob = null
        val (_, view) = prompt ?: return
        prompt = null
        (view.parent as? ViewGroup)?.removeView(view)
    }

    // The floating launcher.

    private fun attachLauncher(activity: Activity) {
        if (launchers.containsKey(activity)) {
            // Back in front: its corner again, where it rests now.
            activity.findViewById<View>(android.R.id.content)?.let {
                dockAt(activity, it, spot ?: LauncherSpot(end = true, bottom = MARGIN_DP))
            }
            return
        }
        if (activity !is ComponentActivity) {
            log("the floating launcher needs a ComponentActivity: ${activity.javaClass.simpleName}")
            return
        }
        val content = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        val density = activity.resources.displayMetrics.density
        val size = (LAUNCHER_DP * density).roundToInt()
        val lang = language(activity)
        val view = ComposeView(activity)
        view.setContent {
            val count by unread
            FloatingLauncher(
                unread = count,
                t = strings.getValue(lang),
                onDrag = { d ->
                    Dock.release(dockId(activity)) // in the user's hand: it holds no corner
                    view.translationX += d.x
                    view.translationY += d.y
                },
                onDragEnd = { snap(view, content, lang == SupportLanguage.Ar, density) },
                onClick = { AppSupport.open(activity) },
            )
        }
        val at = spot ?: LauncherSpot(end = true, bottom = MARGIN_DP)
        content.addView(view, launcherParams(at, size, density))
        dockAt(activity, content, at)
        launchers[activity] = view
        startUnread()
    }

    private fun detachLauncher(activity: Activity) {
        val view = launchers.remove(activity) ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        Dock.release(dockId(activity))
        if (launchers.isEmpty()) stopUnread()
    }

    // The launcher's claim on its bottom corner in the core's shared dock, so another SDK's
    // floating card rests above it rather than under it.
    private fun dockId(activity: Activity) = "support-launcher-${System.identityHashCode(activity)}"

    private fun dockAt(
        activity: Activity,
        content: View,
        s: LauncherSpot,
    ) {
        val rtl = content.layoutDirection == View.LAYOUT_DIRECTION_RTL
        Dock.claim(dockId(activity), Dock.cornerOf(s.end, rtl), s.bottom + LAUNCHER_DP)
    }

    private fun snap(
        view: View,
        content: View,
        rtl: Boolean,
        density: Float,
    ) {
        val cx = (view.left + view.translationX + view.width / 2f) / density
        val cy = (view.top + view.translationY + view.height / 2f) / density
        val s = snapLauncher(cx.toDouble(), cy.toDouble(), content.width / density.toDouble(), content.height / density.toDouble(), rtl)
        spot = s
        view.translationX = 0f
        view.translationY = 0f
        view.layoutParams = launcherParams(s, view.width, density)
        launchers.entries.firstOrNull { it.value === view }?.let { dockAt(it.key, content, s) }
    }

    private fun launcherParams(
        s: LauncherSpot,
        size: Int,
        density: Float,
    ): FrameLayout.LayoutParams =
        FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or if (s.end) Gravity.END else Gravity.START).apply {
            val margin = (MARGIN_DP * density).roundToInt()
            marginStart = margin
            marginEnd = margin
            bottomMargin = (s.bottom * density).roundToInt()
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

    private fun stopUnread() {
        unreadJob?.cancel()
        unreadJob = null
    }

    private suspend fun capture(activity: Activity): ByteArray? =
        try {
            withoutOverlays(activity) { captureWindow(activity) }
        } catch (e: Exception) {
            log("screenshot: $e")
            null
        }

    private fun language(activity: Activity): SupportLanguage =
        core()?.options?.language
            ?: SupportLanguage.of(activity.resources.configuration.locales.get(0)?.language)
            ?: SupportLanguage.En
}

/** Two frames from now: a view made invisible is off the window's surface by then. */
private suspend fun nextFrames() {
    repeat(2) {
        suspendCancellableCoroutine { cont ->
            Choreographer.getInstance().postFrameCallback { cont.resume(Unit) }
        }
    }
}
