plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    id("sdk.publish")
}

// Neutral in the repo; a dist's staged copy names the published group (config/brands.json).
group = providers.gradleProperty("sdk.group").get()
version = providers.gradleProperty("sdk.version").get()

sdkPublish {
    artifact.set("ui-material")
    description.set("The renderer's Material 3 theme from a design system's tokens, for the SDKs' own screens.")
}

kotlin {
    explicitApi()
    androidLibrary {
        // Unique among a host app's libraries: the dist sets the published prefix.
        namespace = providers.gradleProperty("sdk.namespace").get() + ".material"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    jvm { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    iosArm64()
    iosSimulatorArm64()
    compilerOptions { allWarningsAsErrors.set(true) }
    sourceSets {
        commonMain.dependencies {
            api(project(":view"))
            api(libs.compose.material3)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// The one token→colour table every platform checks itself against.
tasks.named<Test>("jvmTest") {
    val fixtures = layout.projectDirectory.dir("../../shared/sdk/ui/fixtures")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("ui.fixtures", fixtures.asFile.absolutePath)
}
