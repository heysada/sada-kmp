import co.touchlab.skie.configuration.DefaultArgumentInterop
import co.touchlab.skie.configuration.SuppressSkieWarning
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.skie)
    id("sdk.publish")
}

// Neutral in the repo; a dist build passes config/brands.json `sdk_core`'s names (gradle.properties).
group = providers.gradleProperty("sdk.group").get()
version = providers.gradleProperty("sdk.version").get()
val framework = providers.gradleProperty("sdk.framework").get()
val artifact = providers.gradleProperty("sdk.artifact").get()
// A build under other names (`-Psdk.framework`) gets its own build directory: SKIE keys its
// Swift outputs by the binary (`debugFramework`), not its name, so two names sharing one would link
// one name's Swift into the other's framework. So does every build that includes this one (a
// product's KMP SDK, its staged dist copy): the gate runs them at once, and two Gradle daemons writing
// one build/ link one's SKIE symbols against the other's binary (undefined `Skie_DefaultArguments`).
val outer = generateSequence(gradle) { it.parent }.last()
val including = outer.takeIf { it !== gradle }?.let { "build-" + Integer.toHexString(it.startParameter.currentDir.absolutePath.hashCode()) }
(providers.gradleProperty("sdk.buildDir").orNull ?: including)?.let { layout.buildDirectory.set(layout.projectDirectory.dir(it)) }

kotlin {
    explicitApi()
    // The public ABI is locked in core/api/ (JVM, Android, and the iOS klibs): `checkKotlinAbi` fails on
    // any change, `updateKotlinAbi` accepts one. Dumped from the neutral source build, so they name its
    // package; the published build's differs only by that rename (dist.py).
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation { }
    androidLibrary {
        namespace = providers.gradleProperty("sdk.package").get()
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    // The desktop JVM is here for the tests: they run in seconds and need no device.
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    // iOS ships as one XCFramework (device + simulator) that sdk/ios's Package.swift wraps.
    val xcf = XCFramework(framework)
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = framework
            isStatic = true
            binaryOption("bundleId", "$group.$framework")
            xcf.add(this)
        }
    }
    compilerOptions {
        allWarningsAsErrors.set(true)
        // @HiddenFromObjC: what Swift must not see (JSON plumbing) stays Kotlin-only.
        optIn.add("kotlin.experimental.ExperimentalObjCRefinement")
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.ktor.client.core)
        }
        jvmTest.dependencies {
            implementation(libs.ktor.client.okhttp)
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
    }
}

skie {
    features {
        group {
            // Swift sees Kotlin's default arguments as overloads: `Profiles(url:key:identity:store:prefix:)`
            // needs no Ktor client from a Swift host.
            DefaultArgumentInterop.Enabled(true)
        }
        // Ktor's HttpStatusCode.description meets NSObject's: a dependency's name, not one of ours.
        group("io.ktor") { SuppressSkieWarning.NameCollision(true) }
    }
}

// Its Maven publication: sdk/kmp/conventions' `sdk.publish`, the one every KMP SDK uses.
sdkPublish {
    artifact.set(providers.gradleProperty("sdk.artifact"))
    description.set("The shared core of the product SDKs: transport, offline queue, identity and consent.")
}

// The wire test reads the profiles service's contract, as the Flutter core's does.
tasks.named<Test>("jvmTest") {
    // LiveProfilesRun: a file naming a running profiles service, an app key and a user's hash
    // (`-Plive.profiles=…`); without it that run is skipped.
    systemProperty("live.profiles", providers.gradleProperty("live.profiles").getOrElse(""))
    systemProperty("profiles.openapi", layout.projectDirectory.file("../../shared/apps/sites/public-api/profiles.json").asFile.absolutePath)
}
