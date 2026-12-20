pluginManagement {
    // Versions come from gradle.properties or -P / ORG_GRADLE_PROJECT_* (the GitHub workflow fills them in from the Glasmio release).
    val kotlinVersion = providers.gradleProperty("kotlinVersion").get()
    val agpVersion = providers.gradleProperty("agpVersion").orNull ?: "9.4.1"
    plugins {
        id("org.jetbrains.kotlin.plugin.compose") version kotlinVersion
        id("com.android.application") version agpVersion
        id("com.android.library") version agpVersion
    }
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "HARSH-PDF"

include(":app")
// Glasmio (Apache-2.0) is built from source. ./glasmio holds a known-good copy; the CI workflow can swap in a newer
// release (scripts/update_glasmio.py). Every glasmio-* folder found there becomes a module automatically.
file("glasmio").listFiles()
    ?.filter { it.isDirectory && it.name.startsWith("glasmio-") && File(it, "build.gradle.kts").exists() }
    ?.sortedBy { it.name }
    ?.forEach { dir ->
        include(":${dir.name}")
        project(":${dir.name}").projectDir = dir
    }
