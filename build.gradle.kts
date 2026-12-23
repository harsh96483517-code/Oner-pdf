import com.android.build.api.dsl.LibraryExtension

plugins {
    id("com.android.library") apply false
    id("com.android.application") apply false
    id("org.jetbrains.kotlin.plugin.compose") apply false
}

val compileSdkMajor = providers.gradleProperty("compileSdkMajor").orNull?.toIntOrNull() ?: 37
val compileSdkMinor = providers.gradleProperty("compileSdkMinor").orNull?.toIntOrNull() ?: 1

// Same configuration Glasmio's own root build applies to its library modules
// (publishing/signing parts removed because this project consumes the modules as source).
subprojects {
    plugins.withId("com.android.library") {
        configure<LibraryExtension> {
            compileSdk { version = release(compileSdkMajor) { minorApiLevel = compileSdkMinor } }
            defaultConfig {
                minSdk = 31
                ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_21
                targetCompatibility = JavaVersion.VERSION_21
            }
            buildFeatures { compose = true }
            lint { abortOnError = false; checkReleaseBuilds = false }
        }
    }
}
