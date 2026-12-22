import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.quillandcell.bitden"
    compileSdk = 36

    defaultConfig {
        // Permanent once published. Deliberately free of any Nintendo trademark.
        applicationId = "com.quillandcell.bitden"
        minSdk = 26
        targetSdk = 36 // Google Play requires Android 16 for new apps
        versionCode = 18
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // arm64 = real phones; x86_64 = the Android Studio emulator
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    // Two editions of the same app (only one is ever uploaded to Play under this application id):
    //  * freemium: free download + one-time Pro unlock through Google Play Billing
    //  * paid:     paid-upfront app with everything included and NO billing library
    flavorDimensions += "store"
    productFlavors {
        create("freemium") {
            dimension = "store"
            buildConfigField("boolean", "PAID_UPFRONT", "false")
        }
        create("paid") {
            dimension = "store"
            buildConfigField("boolean", "PAID_UPFRONT", "true")
        }
    }

    // Release signing: put the details in keystore.properties next to this project's
    // settings.gradle.kts (never commit it). Without that file, release builds are unsigned.
    val keystoreFile = rootProject.file("keystore.properties")
    if (keystoreFile.exists()) {
        val keystore = Properties().apply { keystoreFile.inputStream().use { load(it) } }
        signingConfigs {
            create("release") {
                storeFile = file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (keystoreFile.exists()) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            // Native crash reports in Play Console show function names (symbols go in the AAB,
            // not in the installed app).
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    sourceSets {
        // Room's exported schemas, so MigrationTestHelper can check every migration on a device.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    // Room writes the database schema as JSON here on every build; commit these files.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // The emulator core (GPLv3), loaded at runtime by our JNI frontend.
    implementation(project(":core-bsnes"))

    // Jetpack Compose (Material 3). BOM 2026.04.01 = Compose 1.11, the newest that still
    // builds with compileSdk 36 (Compose 1.12 / BOM 2026.08 requires compileSdk 37).
    implementation(platform("androidx.compose:compose-bom:2026.04.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.documentfile:documentfile:1.1.0")
    // .7z game archives (Apache-2.0 and public domain: both GPLv3-compatible). xz is optional in
    // commons-compress's own build, so it's listed here: it decodes LZMA / LZMA2, 7-Zip's methods.
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("org.tukaani:xz:1.10")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // room-testing (androidTest) needs kotlinx-serialization 1.8.1 while the app classpath
    // resolves 1.7.3; AGP then forces the test classpath down and MigrationTest crashes with
    // AbstractMethodError. One BOM keeps both classpaths on the same version.
    implementation(platform("org.jetbrains.kotlinx:kotlinx-serialization-bom:1.8.1"))

    // Room (SQLite) for the game library.
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    // Oboe (low-latency audio) is built from source: see third_party/oboe and src/main/cpp.

    // Google Play Billing: ONLY in the freemium edition. The paid edition has no billing code.
    "freemiumImplementation"("com.android.billingclient:billing:9.1.0")

    // No ads, analytics, crash reporters, account SDKs or HTTP libraries - by design. The only
    // network use is the optional cover art download (covers/CoverDownloader.kt, plain HTTPS).

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")

    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
