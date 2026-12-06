// The checks run once here over every module: formatting (Spotless running ktlint, .editorconfig)
// and static analysis (detekt, config/detekt/detekt.yml).
plugins {
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.detekt)
}

// Every build that includes this one (a product's KMP SDK, its staged dist copy) builds it in its own
// directory: the gate runs them at once, and two Gradle daemons writing one build/ corrupt each other's
// outputs (sdk/kmp/core/core/build.gradle.kts, the same rule).
val outer = generateSequence(gradle) { it.parent }.last()
outer.takeIf { it !== gradle }?.let { "build-" + Integer.toHexString(it.startParameter.currentDir.absolutePath.hashCode()) }?.let { dir ->
    allprojects { layout.buildDirectory.set(layout.projectDirectory.dir(dir)) }
}

val ktlintVersion = libs.versions.ktlint.get()

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**", "**/build-*/**")
        ktlint(ktlintVersion)
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        targetExclude("**/build/**", "**/build-*/**")
        ktlint(ktlintVersion)
    }
}

detekt {
    source.setFrom(
        fileTree(projectDir) {
            include("**/src/**/*.kt")
            exclude("**/build/**", "**/build-*/**")
        },
    )
    config.setFrom(file("config/detekt/detekt.yml"))
    buildUponDefaultConfig.set(true)
}
