plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.sidekick.wear"
    compileSdk = 35
    defaultConfig {
        // MUST equal the phone app's applicationId (and signing key) or the Data Layer won't link them.
        applicationId = "app.sidekick"
        minSdk = 30            // Wear OS 3+ (Galaxy Watch 4 and newer)
        targetSdk = 34
        versionCode = 4
        versionName = "0.3.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":android-common"))
}
