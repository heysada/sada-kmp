// The checks run once here over every module: formatting (Spotless running ktlint, .editorconfig)
// and static analysis (detekt, config/detekt/detekt.yml).
plugins {
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.skie) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.detekt)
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
