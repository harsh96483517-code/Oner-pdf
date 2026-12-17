pluginManagement {
    // Kotlin version comes from gradle.properties, or -PkotlinVersion / ORG_GRADLE_PROJECT_kotlinVersion
    // (the GitHub workflow picks a version that really exists on Maven Central).
    val kotlinVersion = providers.gradleProperty("kotlinVersion").get()
    plugins { id("org.jetbrains.kotlin.plugin.compose") version kotlinVersion }
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "HARSH-PDF"

// Glasmio 0.1.6 (Apache-2.0) is vendored as source so the build never depends on Maven publication.
val glasmioModules = listOf("glasmio-core", "glasmio-glass", "glasmio-icons", "glasmio-ui", "glasmio-scaffold")
include(":app")
glasmioModules.forEach { name ->
    include(":$name")
    project(":$name").projectDir = file("glasmio/$name")
}
