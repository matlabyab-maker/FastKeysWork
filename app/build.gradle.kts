plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    // Keep the six suggestion repositories in the shallow project-root folder /suggestions.
    // Android still packages them as normal assets, so AssetManager access remains unchanged.
    sourceSets {
        getByName("main") {
            assets.srcDirs("../suggestions")
        }
    }
    namespace = "com.fastkeyswork"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.fastkeyswork"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
