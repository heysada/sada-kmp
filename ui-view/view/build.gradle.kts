import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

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
    artifact.set("ui-view")
    description.set("The SDKs' design renderer: draws a design system's views (layout, text, media, forms) in Compose.")
}

/**
 * The words the renderer ships with, as Kotlin: those its components' defaults and the device's
 * checks name. Read from the web renderer's copy (`sdk/ui/fixtures/generate.py` writes it), so
 * both say the same.
 */
abstract class SeedSources : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val seed: DirectoryProperty

    @get:OutputDirectory
    abstract val out: DirectoryProperty

    @TaskAction
    fun write() {
        val dir = out.get().asFile.resolve("ui/view")
        dir.deleteRecursively()
        dir.mkdirs()
        val text = StringBuilder("// Generated from sdk/ui/web/src/seed by the build: do not edit.\npackage ui.view\n")
        for ((name, file) in listOf("SEED_WORDS_JSON" to "words.json")) {
            val json = seed.get().asFile.resolve(file).readText()
            // A JVM string constant holds at most 64 KB: the text goes in pieces.
            val pieces = json.chunked(CHUNK).joinToString(",\n") { "    \"\"\"" + it.replace("$", "\${'$'}") + "\"\"\"" }
            text.append("\ninternal val $name: String = listOf(\n$pieces,\n).joinToString(\"\")\n")
        }
        dir.resolve("Seed.kt").writeText(text.toString())
    }

    private companion object {
        const val CHUNK = 8000
    }
}

val seedSources = tasks.register<SeedSources>("seedSources") {
    seed.set(layout.projectDirectory.dir("../../shared/sdk/ui/web/src/seed"))
    out.set(layout.buildDirectory.dir("generated/seed"))
}

kotlin {
    explicitApi()
    androidLibrary {
        // Unique among a host app's libraries: the dist sets the published prefix.
        namespace = providers.gradleProperty("sdk.namespace").get() + ".view"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    // The desktop JVM is here for the tests: they run in seconds and need no device.
    jvm { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    iosArm64()
    iosSimulatorArm64()
    compilerOptions { allWarningsAsErrors.set(true) }
    sourceSets {
        commonMain {
            kotlin.srcDir(seedSources.map { it.out })
            dependencies {
                api(libs.kotlinx.serialization.json)
                api(libs.compose.runtime)
                api(libs.compose.foundation)
                api(libs.compose.ui)
                api(libs.kotlinx.coroutines.core)
                implementation(libs.coil.compose)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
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

// The golden fixtures every renderer draws; the screenshots go to build/ for the parity script.
tasks.named<Test>("jvmTest") {
    val fixtures = layout.projectDirectory.dir("../../shared/sdk/ui/fixtures")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("ui.fixtures", fixtures.asFile.absolutePath)
    systemProperty("ui.screenshots", layout.buildDirectory.dir("screenshots").get().asFile.absolutePath)
    systemProperty("ui.goldens", layout.projectDirectory.dir("src/jvmTest/goldens").asFile.absolutePath)
    // `-Pui.record` writes the goldens again (after a change to how the seed looks).
    systemProperty("ui.record", providers.gradleProperty("ui.record").isPresent.toString())
    inputs.dir(layout.projectDirectory.dir("src/jvmTest/goldens")).withPathSensitivity(PathSensitivity.RELATIVE).optional()
    systemProperty("user.timezone", "UTC")
}
