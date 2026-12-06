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
    artifact.set("nida")
    description.set("In-app messages: banners, popups, stories, a draw, a check-in and the inbox, decided per person on the server.")
}

kotlin {
    explicitApi()
    androidLibrary {
        namespace = "com.heysada.nida"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    jvm { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    // The framework Swift links (sdk/nida/ios), one XCFramework of both iOS targets:
    // `assembleNidaSdkDebugXCFramework`. Its name is a property, so a dist builds it under the
    // brand's (`-Psdk.framework=…`).
    val framework = providers.gradleProperty("sdk.framework").orElse("NidaSdk").get()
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
            api(libs.sdk.core)
            api(libs.ui.view)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            // The renderer's own picture loader (a story ring's picture), no new dependency.
            implementation(libs.coil.compose)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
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
            languageSettings.optIn("androidx.compose.ui.test.ExperimentalTestApi")
        }
    }
}

tasks.named<Test>("jvmTest") {
    systemProperty("ui.fixtures", layout.projectDirectory.dir("../../shared/sdk/ui/fixtures").asFile.absolutePath)
}
