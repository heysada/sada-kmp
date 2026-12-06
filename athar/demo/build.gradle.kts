// The phone check's app: a crash and an ANR from a minified (R8) release build, so the panel shows
// them symbolicated. Its DSN is `-Pdemo.dsn=…`. Before `assembleRelease`, the upload CLI writes the
// mapping's id into build/generated/debug-meta (an asset folder); after it, it uploads the mapping.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "example.athar.demo"
    compileSdk = 37
    defaultConfig {
        applicationId = "example.athar.demo"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "DSN", "\"${providers.gradleProperty("demo.dsn").get()}\"")
    }
    buildFeatures { buildConfig = true }
    sourceSets.getByName("main").assets.directories.add("build/generated/debug-meta")
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // A check build, installed over USB: the debug key signs it.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":athar"))
}
