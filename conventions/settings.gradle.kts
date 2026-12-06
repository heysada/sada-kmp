// The KMP SDKs' build conventions (Gradle's "convention plugins" in an included build): the one
// place every KMP SDK (the core, the renderer, each product's) gets its Maven publishing from.
// Each build includes it with `pluginManagement { includeBuild("…/sdk/kmp/conventions") }`.
dependencyResolutionManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "sdk-conventions"
