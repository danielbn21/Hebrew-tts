plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.hebrewttslocal"
    compileSdk = 34
    ndkVersion = "26.1.10909125"

    defaultConfig {
        applicationId = "com.example.hebrewttslocal"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"

        // Phones (arm64) + emulator (x86_64). Add "armeabi-v7a" here for very old 32-bit devices.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_static") } }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // A fixed signing key, committed to the repo, so every CI build is signed the same way and
    // a new APK can be installed over the old one (keeping the downloaded models).
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // Jetpack Compose + Material 3 for the UI. 1.5.14 is the Compose compiler that matches Kotlin 1.9.24.
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }
}

dependencies {
    // ONNX Runtime for Android: runs Phonikud and the Piper voices.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.19.2")

    // UI: the Compose BOM keeps all androidx.compose artifacts on matching versions.
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.0")
}
