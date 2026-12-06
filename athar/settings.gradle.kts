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

rootProject.name = "athar-kmp"

// The shared core (consent, identity, the install id, the stores), built from its source next door.
includeBuild("../core") {
    name = "sdk-core-kmp"
    dependencySubstitution {
        substitute(module("com.heysada:core")).using(project(":core"))
    }
}

// The library, and the Android app the phone check runs (crash, ANR, a minified release build).
include(":athar")
include(":demo")
