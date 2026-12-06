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
    artifact.set("rafiq")
    description.set("The assistant's chat in your app: streamed answers, your app's own tools, and confirm cards for what changes data.")
}

kotlin {
    explicitApi()
    androidLibrary {
        namespace = "com.heysada.rafiq"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    // The desktop JVM is here for the tests: they run in seconds and need no device.
    jvm { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    // The framework Swift links (sdk/rafiq/ios), one XCFramework of both iOS targets:
    // `assembleRafiqSdkDebugXCFramework`. Its name is a property, so the dist builds it under the
    // brand's (`-Psdk.framework=…`).
    val framework = providers.gradleProperty("sdk.framework").orElse("RafiqSdk").get()
    val xcf = XCFramework(framework)
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = framework
            isStatic = true
            xcf.add(this)
        }
    }
    compilerOptions { allWarningsAsErrors.set(true) }
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.ktor.client.core)
            api(libs.compose.runtime)
            api(libs.ui.view)
            implementation(libs.ui.material)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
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

// The fixtures are the contract's examples: check.sh validates the same files against the schemas.
tasks.named<Test>("jvmTest") {
    systemProperty("rafiq.fixtures", layout.projectDirectory.dir("src/jvmTest/fixtures").asFile.absolutePath)
    // The view renderer's golden fixtures: each slot's view, filled by the design service's code.
    systemProperty("ui.fixtures", layout.projectDirectory.dir("../../shared/sdk/ui/fixtures").asFile.absolutePath)
}
