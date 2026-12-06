package example.athar.demo

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.heysada.athar.Errors
import com.heysada.athar.ErrorsOptions
import com.heysada.athar.init

class DemoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Errors.init(this, ErrorsOptions(dsn = BuildConfig.DSN, release = RELEASE))
    }

    companion object {
        const val RELEASE = "example.athar.demo@0.1.0+1"
    }
}

/** Crash: an uncaught exception three calls deep. Freeze: the main thread blocked for 10 s (tap again: ANR). */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(TextView(this).apply { text = "collecting: ${Errors.isCollecting} · ${DemoApp.RELEASE}" })
        column.addView(button("Crash") { Checkout().pay(Cart()) })
        column.addView(button("Freeze 10 s") { Thread.sleep(FREEZE_MILLIS) })
        column.addView(button("Report a handled error") { Errors.captureException(IllegalArgumentException("coupon expired")) })
        // Edge to edge (Android 15+ for a recent target SDK): keep the buttons out of the system bars.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            column.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(column)
    }

    private fun button(
        label: String,
        action: () -> Unit,
    ) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private companion object {
        const val FREEZE_MILLIS = 10_000L
    }
}

class Cart {
    private val items = emptyList<Int>()

    fun first(): Int = items.firstOrNull() ?: error("cart is empty")
}

class Checkout {
    fun pay(cart: Cart): Int = total(cart) * 2

    private fun total(cart: Cart): Int = cart.first() + 1
}
