import com.android.build.api.dsl.LibraryExtension

plugins {
    id("com.android.library") version "9.4.1" apply false
    id("com.android.application") version "9.4.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

// Same configuration Glasmio's own root build applies to its library modules
// (publishing/signing parts removed because this project consumes the modules as source).
subprojects {
    plugins.withId("com.android.library") {
        configure<LibraryExtension> {
            compileSdk { version = release(37) { minorApiLevel = 1 } }
            defaultConfig { minSdk = 31 }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_21
                targetCompatibility = JavaVersion.VERSION_21
            }
            buildFeatures { compose = true }
            lint { abortOnError = false; checkReleaseBuilds = false }
        }
    }
}
