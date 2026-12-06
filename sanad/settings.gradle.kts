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

rootProject.name = "sanad-kmp"

// The shared core (transport, store, queue, install id), built from its source next door.
includeBuild("../core") {
    name = "sdk-core"
    dependencySubstitution {
        substitute(module("com.heysada:core")).using(project(":core"))
    }
}

// The view renderer the contact form draws the app's design with.
includeBuild("../ui-view") {
    name = "ui-kmp"
    dependencySubstitution {
        substitute(module("com.heysada:ui-view")).using(project(":view"))
        substitute(module("com.heysada:ui-material")).using(project(":material"))
    }
}

// The library, and a host app to try it on a phone.
include(":sanad", ":example")
