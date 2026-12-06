import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    id("sdk.publish")
}

// Neutral in the repo; a dist build passes config/brands.json's names (gradle.properties).
group = providers.gradleProperty("sdk.group").get()
version = providers.gradleProperty("sdk.version").get()

sdkPublish {
    artifact.set("athar")
    description.set("Crash and error reporting for Android and the JVM over the official Sentry SDK: consent, the user and release health.")
}

kotlin {
    explicitApi()
    // The public ABI is locked in athar/api/: `checkKotlinAbi` fails on a change, `updateKotlinAbi`
    // accepts one.
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation { }
    androidLibrary {
        namespace = providers.gradleProperty("sdk.package").get()
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    // The desktop JVM: the same API over the JVM Sentry SDK, and where the tests run, in seconds.
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    compilerOptions { allWarningsAsErrors.set(true) }
    // `sentryMain`: what Android and the JVM share, the Sentry Java SDK's API. Each target adds only
    // how it starts the SDK (SentryAndroid on Android, Sentry on the JVM).
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("sentry") {
                withJvm()
                withCompilations { it.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.sdk.core)
            implementation(libs.kotlinx.coroutines.core)
        }
        getByName("sentryMain").dependencies {
            implementation(libs.sentry.jvm)
        }
        androidMain.dependencies {
            implementation(libs.sentry.android.core)
            implementation(libs.sentry.android.ndk)
        }
        jvmMain.dependencies {
            implementation(libs.sentry.jvm)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
