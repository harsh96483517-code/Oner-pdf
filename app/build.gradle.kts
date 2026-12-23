plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Set by the GitHub workflow so every build has a higher version than the previous one (in-app updates compare them).
val csMajor = providers.gradleProperty("compileSdkMajor").orNull?.toIntOrNull() ?: 37
val csMinor = providers.gradleProperty("compileSdkMinor").orNull?.toIntOrNull() ?: 1
// -PsafeBuild=true (or build.mode = safe) turns the size optimisations off: use it if a shrunk build ever misbehaves.
val safeBuild = providers.gradleProperty("safeBuild").orNull == "true"
val appVersionCode = providers.gradleProperty("appVersionCode").orNull?.toIntOrNull() ?: 1
val appVersionName = providers.gradleProperty("appVersionName").orNull ?: "1.1.0"

android {
    namespace = "com.harsh.pdf"
    compileSdk { version = release(csMajor) { minorApiLevel = csMinor } }
    defaultConfig {
        applicationId = "com.harsh.pdf"
        minSdk = 31
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        // Glasmio is the only native code. 64-bit and 32-bit ARM cover every real phone; x86 is emulator/Chromebook only.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { compose = true }
    // The app UI is English/Hindi; do not ship the translations of every library for 80+ other languages.
    androidResources {
        if (!safeBuild) localeFilters += listOf("en", "hi")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    // One fixed key for every build: Android only installs an update over the app when the signature is identical.
    signingConfigs {
        create("harsh") {
            storeFile = file("harsh-release.p12")
            storeType = "pkcs12"
            storePassword = "harshpdf2026"
            keyAlias = "harsh"
            keyPassword = "harshpdf2026"
        }
    }
    buildTypes {
        release {
            // R8 code shrinking + obfuscation and resource shrinking (rules: app/proguard-rules.pro).
            isMinifyEnabled = !safeBuild
            isShrinkResources = !safeBuild
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("harsh")
        }
    }
    packaging {
        // Compress the .so files inside the APK (smaller download; they are unpacked once at install time).
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module",
                "META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/*.version", "META-INF/versions/**",
                "DebugProbesKt.bin", "kotlin-tooling-metadata.json", "**/*.kotlin_builtins", "**/*.kotlin_metadata",
            )
        }
    }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    implementation(project(":glasmio-scaffold"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // PDF editing engine (merge/split/rotate/reorder/watermark/page numbers/encryption/annotation flattening). Apache-2.0.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
}
