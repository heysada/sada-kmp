pluginManagement {
    // The KMP SDKs' conventions: Maven publishing (`id("sdk.publish")`).
    includeBuild("../conventions")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "rafiq-kmp"

// The view renderer the parts draw with, built from its source next door.
includeBuild("../ui-view") {
    name = "ui-kmp"
    dependencySubstitution {
        substitute(module("com.heysada:ui-view")).using(project(":view"))
        substitute(module("com.heysada:ui-material")).using(project(":material"))
    }
}
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

// The library.
include(":rafiq")
