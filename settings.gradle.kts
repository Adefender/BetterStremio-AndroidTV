pluginManagement {
    repositories {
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
        // Stremio's core (stremio-core-kotlin) is published on JitPack.
        maven("https://jitpack.io")
    }
}
rootProject.name = "BetterStremioTV"
include(":app")
