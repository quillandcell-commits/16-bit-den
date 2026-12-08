plugins {
    // Same toolchain as DS Den: AGP 9 + Gradle 9.1 for Android 16 (API 36) and Android Studio's JDK 25.
    id("com.android.application") version "9.0.1" apply false
    id("com.android.library") version "9.0.1" apply false
    id("org.jetbrains.kotlin.android") version "2.2.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21" apply false
    // KSP generates the Room database code.
    id("com.google.devtools.ksp") version "2.3.4" apply false
}
