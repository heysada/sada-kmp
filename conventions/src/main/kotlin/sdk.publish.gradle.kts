// `id("sdk.publish")`: a KMP SDK's Maven publication (ADR 034 §1), the one definition every KMP SDK
// uses. Its coordinate is `sdk.group` (a Gradle property: neutral in the repo, the published
// group in a dist build, config/brands.json) and the artifact the build names (`sdkPublish`), its
// version `sdk.version`, its POM's url and scm `sdk.repository`.
//
// Maven Central through the Central Portal is not run from here: the public mirror's release
// workflow does, with ORG_GRADLE_PROJECT_mavenCentralUsername/Password and the signing key in its
// env. Every publication carries sources and an (empty) javadoc jar, which Central requires. It is
// signed only when a key is given, so a dist's local publish (`publishAllPublicationsToDistRepository`
// into build/dist-repo, or `publishToMavenLocal`) runs without one.

plugins {
    id("com.vanniktech.maven.publish")
}

interface SdkPublish {
    /** The Maven artifact: `core`, `sanad`, `ui-view`. */
    val artifact: Property<String>

    /** One sentence for the POM. */
    val description: Property<String>
}

val sdk = extensions.create<SdkPublish>("sdkPublish")
val repository = providers.gradleProperty("sdk.repository").map { it.trimEnd('/') }

// The coordinate takes plain strings: set it once the build has named its artifact.
afterEvaluate { mavenPublishing.coordinates(group.toString(), sdk.artifact.get(), version.toString()) }

mavenPublishing {
    publishToMavenCentral()
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    pom {
        // The repository's owner (its organization) is the POM's developer: its id and name.
        val owner = repository.map { it.substringBeforeLast('/') }
        name.set(sdk.artifact.map { "$group:$it" })
        description.set(sdk.description)
        url.set(repository)
        inceptionYear.set("2026")
        licenses {
            license {
                name.set("The Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set(owner.map { it.substringAfterLast('/') })
                name.set(owner.map { it.substringAfterLast('/') })
                url.set(owner)
            }
        }
        scm {
            url.set(repository)
            connection.set(repository.map { "scm:git:$it.git" })
            developerConnection.set(repository.map { "scm:git:$it.git" })
        }
    }
}

// A published KMP library compiles each shared source set's metadata (`compile…KotlinMetadata`),
// which no target build does. There the KLIB loader warns that Compose's own dependencies carry
// klibs under one `unique_name` (androidx and JetBrains lifecycle): not our code, and nothing we
// can change. Those compiles don't fail on warnings; every target's compile of the same sources
// (jvm, android, ios) still does, so a warning in our code still fails the build.
tasks.matching { it.name.endsWith("KotlinMetadata") }.configureEach {
    (this as org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>).compilerOptions.allWarningsAsErrors.set(false)
}

publishing {
    repositories {
        maven {
            name = "dist"
            url = uri(layout.buildDirectory.dir("dist-repo"))
        }
    }
}
