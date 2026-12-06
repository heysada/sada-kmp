plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "example.sanad.example"
    compileSdk = 37
    defaultConfig {
        applicationId = "example.sanad.example"
        minSdk = 26
        targetSdk = 36
        versionCode = 420
        versionName = "4.2.0"
        // Where sanad-support listens for the phone (adb reverse) and the app's publishable key.
        buildConfigField("String", "API_URL", "\"${providers.gradleProperty("apiUrl").getOrElse("http://10.0.2.2:18191")}\"")
        buildConfigField("String", "APP_KEY", "\"${providers.gradleProperty("appKey").getOrElse("")}\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        release {
            // A demo host: release speed on a phone, signed with the debug key, never published.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

kotlin {
    compilerOptions { allWarningsAsErrors.set(true) }
}

dependencies {
    implementation(project(":sanad"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
}
