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

rootProject.name = "ui-kmp"

// The view renderer, and the design's colours as Material's for what a host draws around views. A
// host builds them from source (a composite build) and substitutes `ui.view:ui-view` with `:view`
// and `ui.view:ui-material` with `:material`.
include(":view", ":material")
