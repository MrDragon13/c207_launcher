pluginManagement {
    repositories {
        maven { url = uri("tools/offline-plugin-markers") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "C207Drive"
include(
    ":app",
    ":core-domain",
    ":core-ui",
    ":feature-cockpit",
    ":feature-vehicle",
    ":feature-media",
    ":feature-journal",
    ":infra-can",
    ":infra-windowing",
    ":infra-system",
    ":infra-storage"
)
