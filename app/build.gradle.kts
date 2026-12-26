plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.pratyushiitbombay.toneshop"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.pratyushiitbombay.toneshop"
        minSdk = 29
        targetSdk = 35
        versionCode = 15
        versionName = "1.4"
        // Update test only (tests/android-update.sh): build a pretend newer version
        (findProperty("testVersion") as String?)?.let { versionName = it; versionCode = 1000 + it.replace(".", "").toInt() }
    }
    // One key for every build, on both Macs: the key that signed 1.0 (so new versions install over it, never "App not installed").
    // Lives outside the project next to the Mac app's update key: ~/.toneshop-release/ (see release/SIGNING-KEY.md).
    val toneshopKey = file(System.getProperty("user.home") + "/.toneshop-release/toneshop-android.keystore")
    signingConfigs {
        create("toneshop") {
            storeFile = toneshopKey
            storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }
    buildTypes {
        // The phone gets release (no test hooks); the emulator gets debug. Same key, so either installs over the other.
        debug { if (toneshopKey.exists()) signingConfig = signingConfigs.getByName("toneshop") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("toneshop")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
    lint { checkReleaseBuilds = false }   // the release lint tool isn't downloaded here (offline builds)
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.2")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.4")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
