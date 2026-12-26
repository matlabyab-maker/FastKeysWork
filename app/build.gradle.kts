plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    // The single suggestion repository lives at the project root (minimum folder depth).
    sourceSets {
        getByName("main") {
            assets.srcDirs("../")
            assets.include("FastKeysWork_Suggested_Texts.txt")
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
