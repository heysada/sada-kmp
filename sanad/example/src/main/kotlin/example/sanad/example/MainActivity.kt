package example.sanad.example

import android.app.Application
import android.app.LocaleManager
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.text.InputType
import android.widget.EditText
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.heysada.sanad.AppSupport
import com.heysada.sanad.AppSupportOptions
import com.heysada.sanad.SupportLauncher
import com.heysada.sanad.supportMask
import android.graphics.Color as AndroidColor

// A wallet-like host screen for trying the messenger on a phone: the launcher (with the unread badge)
// at the end side, and a Help button that opens the messenger's home. Four things must come out black
// in the contact form's screenshot preview: the balance card (Modifier.supportMask), the PIN (a
// Compose password field), the CVV (a View password field) and the IBAN (a View marked with
// AppSupport.mask).

class WalletApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSupport.configure(
            this,
            AppSupportOptions(appKey = BuildConfig.APP_KEY, apiUrl = BuildConfig.API_URL, appVersion = "4.2.0", build = "420"),
        )
    }
}

private val teal = Color(0xFF0F766E)

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val ar = LocalConfiguration.current.locales.get(0)?.language == "ar"
            MaterialTheme(colorScheme = lightColorScheme(primary = teal)) {
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.background(Color(0xFFF4FBF8))) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Row {
                            Text(if (ar) "المحفظة" else "Wallet", fontSize = 22.sp, modifier = Modifier.weight(1f).padding(top = 8.dp))
                            TextButton(onClick = ::toggleLanguage, modifier = Modifier.testTag("language")) {
                                Text(if (ar) "English" else "العربية")
                            }
                            TextButton(onClick = { AppSupport.open(this@MainActivity) }, modifier = Modifier.testTag("help")) {
                                Text(if (ar) "مساعدة" else "Help")
                            }
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .supportMask()
                                .background(teal, RoundedCornerShape(12.dp))
                                .padding(20.dp),
                        ) {
                            Text(if (ar) "الرصيد" else "Balance", color = Color.White.copy(alpha = 0.7f))
                            Text("12,345.67 SAR", color = Color.White, fontSize = 28.sp)
                            Text("4111 •••• •••• 1234", color = Color.White)
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(if (ar) "التحويل عالق منذ أمس" else "Transfer to Ahmed — pending since yesterday", fontSize = 18.sp)
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(progress = { 0.6f }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(16.dp))
                        var pin by remember { mutableStateOf("") }
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it },
                            label = { Text(if (ar) "الرمز السري" else "PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth().testTag("pin"),
                        )
                        Spacer(Modifier.height(12.dp))
                        // Views inside Compose: the CVV is a password EditText, the IBAN is marked.
                        AndroidView(
                            factory = { ctx ->
                                EditText(ctx).apply {
                                    hint = "CVV"
                                    setText("123")
                                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        AndroidView(
                            factory = { ctx ->
                                TextView(ctx).apply {
                                    text = "IBAN SA03 8000 0000 6080 1016 7519"
                                    textSize = 16f
                                    setTextColor(AndroidColor.BLACK)
                                    setPadding(0, 24, 0, 24)
                                    AppSupport.mask(this)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        for ((en, arabic) in listOf(
                            "Coffee · 18.00 SAR" to "قهوة · 18.00 ر.س",
                            "Groceries · 240.50 SAR" to "بقالة · 240.50 ر.س",
                            "Transfer · 1,000.00 SAR" to "تحويل · 1,000.00 ر.س",
                        )) {
                            Text(if (ar) arabic else en, fontSize = 16.sp, modifier = Modifier.padding(vertical = 14.dp))
                        }
                    }
                    SupportLauncher(bottom = 24.dp, colour = teal)
                }
            }
        }
    }

    private fun toggleLanguage() {
        if (Build.VERSION.SDK_INT < 33) return
        val lm = getSystemService(LocaleManager::class.java)
        val ar = resources.configuration.locales.get(0)?.language == "ar"
        lm.applicationLocales = LocaleList.forLanguageTags(if (ar) "en" else "ar")
    }
}
