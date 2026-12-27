# BTE — Android Text Editor

**Project version:** 1.8  
**Android application ID:** `com.bte.editor`

## Project structure

- `settings.gradle.kts` — Gradle project settings and module registration.
- `build.gradle.kts` — Android and Kotlin plugin versions.
- `gradle.properties` — Gradle and AndroidX settings.
- `app/build.gradle.kts` — application ID, SDK levels, version and JVM target.
- `app/src/main/AndroidManifest.xml` — application and activity declarations.
- `app/src/main/java/com/bte/editor/MainActivity.kt` — application source.
- `app/src/main/res/` — layouts, styles, drawables and launcher icons.
- `.github/workflows/android.yml` — GitHub Actions debug APK build.

## Version 1.8 source notes

This archive is the current project source supplied for cleanup. It contains no previous-version project copies, backup ZIPs, APKs, build outputs, IDE caches or temporary files. The Gradle project root is the ZIP root; there is no extra wrapper folder.

The source includes the 1.7 editor UI/input changes described in the project source, including a persistent FA/EN language switch, visible key labels, Persian and Latin layouts, number and symbol rows, Shift and Space controls, the 20dp split information/statistics header (17sp), line-number gutter, a wider draggable scroll handle, and distinct syntax colors for proxy terms, URLs, file extensions and format/template terms. Presence in source is not proof of runtime correctness.

## Build

Open the extracted `BTE` project root in Android Studio. Use JDK 17, Android Gradle Plugin 8.6.1, Gradle 8.7 and Android SDK 35. The GitHub Actions workflow can build a debug APK on any branch push or by manual `workflow_dispatch`.

## Verification status

- ZIP layout and required Gradle/Android source files: checked.
- XML resource parsing: checked during the prior source preparation.
- Gradle build/APK generation: not run in this environment.
- Emulator/physical-device tests: not run.

Do not treat the source as a device-verified release until a successful build and device tests have been completed.


## Version 1.8 implementation note
The previous 1.7 archive contained much of the requested layout but lacked a visible language toggle, so the on-device keyboard could remain in the Latin layout. Version 1.8 adds an FA/EN key that persists the selected language and refreshes key labels. The keyboard remains enabled by default and the editor explicitly requests the system IME to stay hidden.


## تغییر چیدمان کلیدها
دو کلید «اشتراک» و «ماشین‌حساب» از محل بالایی به ردیف اول دکمه‌های پایین منتقل شدند و از همان سبک و اندازهٔ دکمه‌های هم‌ردیف استفاده می‌کنند. هیچ قابلیت دیگری در این مرحله تغییر نکرده است.
