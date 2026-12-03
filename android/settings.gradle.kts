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
        // Kadb (watch installer) needs a SPAKE2 library that's published on JitPack.
        maven("https://jitpack.io")
    }
}
rootProject.name = "FeynosMusic"
include(":app")
