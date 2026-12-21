plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.riley.jarvis"
    compileSdk = 37

    defaultConfig {
        // The app's identity on the phone and to the hub's passkey check (Nix-forge PR #24).
        // The Kotlin package (namespace) stays dev.riley.jarvis; it never leaves the build.
        applicationId = "dev.riley.cassini"
        minSdk = 31
        targetSdk = 36
        versionCode = 15
        versionName = "0.6.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // The speech-to-text library ships native code for three CPU types. The phone is arm64, so a
        // release carries only that; debug adds x86_64 so the emulator can run it.
        debug {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        // Built unsigned. Release builds are signed only with Cassini's key from Nix-forge,
        // which never leaves the desktop, so passkeys and updates always see the same key.
        release {
            ndk { abiFilters += "arm64-v8a" }
            // Shrinking is off for now: its Compose step needs a Kotlin library the offline
            // build cache doesn't hold. Turning it on later only makes the APK smaller.
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    lint {
        // Lint's tool isn't in the offline build cache, so the release build skips its check.
        checkReleaseBuilds = false
    }

    testOptions {
        // Plain JVM tests for ViewModels and logic; Android stubs return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.okhttp)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.androidx.health.connect)
    implementation(libs.moonshine.voice)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)
    testImplementation(libs.okhttp.mockwebserver)

    // On-device UI tests (emulator or phone). Not resolvable in the build container, which
    // has no Google Maven access; run with `gradle connectedDebugAndroidTest` on the desktop.
    androidTestImplementation(libs.compose.ui.test.junit4)
    // Declares the empty activity the UI tests draw into (debug builds only).
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

// Keep every Compose module on one version, the job a Compose BOM normally does.
// Material 3 has its own version line, so it is left alone.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group.startsWith("androidx.compose.") && requested.group != "androidx.compose.material3") {
            useVersion(libs.versions.compose.get())
            because("All Compose modules are aligned to one tested version")
        }
    }
}
