plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Set by the GitHub workflow so every build has a higher version than the previous one (in-app updates compare them).
val csMajor = providers.gradleProperty("compileSdkMajor").orNull?.toIntOrNull() ?: 37
val csMinor = providers.gradleProperty("compileSdkMinor").orNull?.toIntOrNull() ?: 1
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
    }
    buildFeatures { compose = true }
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
            // R8 is off on purpose: PDFBox-Android uses reflection/resource loading and was not validated with shrinking.
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("harsh")
        }
    }
    packaging {
        resources {
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module")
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
