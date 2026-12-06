import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    id("sdk.publish")
}

// Neutral in the repo; a dist's staged copy names the published group (config/brands.json).
group = providers.gradleProperty("sdk.group").get()
version = providers.gradleProperty("sdk.version").get()

sdkPublish {
    artifact.set("sanad")
    description.set("In-app support as a messenger: the team's welcome, live conversations, help articles and a contact form with a screenshot.")
}

kotlin {
    explicitApi()
    androidLibrary {
        namespace = "com.heysada.sanad"
        compileSdk = 37
        // PixelCopy of a Window is API 26.
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    // The desktop JVM is here for the tests: they run in seconds and need no device.
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    // The framework Swift links (sdk/sanad/ios), one XCFramework of both iOS targets:
    // `assembleSanadKitDebugXCFramework`. Its name is a property, so the dist builds it under the
    // brand's (`-Psdk.framework=…`).
    val framework = providers.gradleProperty("sdk.framework").orElse("SanadKit").get()
    val xcf = XCFramework(framework)
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = framework
            isStatic = true
            xcf.add(this)
        }
    }
    compilerOptions { allWarningsAsErrors.set(true) }
    applyDefaultHierarchyTemplate()
    sourceSets {
        // Where Compose draws with Skia (iOS and the desktop JVM): the screenshot's pixels go through it.
        val skikoMain by creating { dependsOn(commonMain.get()) }
        jvmMain.get().dependsOn(skikoMain)
        iosMain.get().dependsOn(skikoMain)
        commonMain.dependencies {
            api(libs.sdk.core)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.ktor.client.core)
            api(libs.compose.runtime)
            api(libs.compose.ui)
            implementation(libs.ui.view)
            implementation(libs.ui.material)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.androidx.activity.compose)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        jvmTest {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.compose.ui.test)
            }
            // Compose's UI-test API is experimental as a whole: every test would opt in.
            languageSettings.optIn("androidx.compose.ui.test.ExperimentalTestApi")
        }
    }
}

tasks.named<Test>("jvmTest") {
    // The drift gate reads sanad-support's contract from the repo.
    systemProperty("support.openapi", layout.projectDirectory.file("../../shared/apps/sites/public-api/sanad.json").asFile.absolutePath)
    // The contact form as the design fills it: the renderers' golden fixtures.
    systemProperty("ui.fixtures", layout.projectDirectory.dir("../../shared/sdk/ui/fixtures").asFile.absolutePath)
}
