pluginManagement {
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
