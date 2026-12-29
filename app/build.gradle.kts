plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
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


// Keep the single source file at the project root and copy only that file
// into Android assets before resource processing/building.
tasks.register<Copy>("copySuggestionRepository") {
    from(rootProject.file("FastKeysWork_Suggested_Texts.txt"))
    into(layout.projectDirectory.dir("src/main/assets"))
}

tasks.named("preBuild").configure {
    dependsOn("copySuggestionRepository")
}
