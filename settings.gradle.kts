pluginManagement {
    repositories {
        google()
        // Google's official mirror of Maven Central, tried first; Maven Central itself rate-limits busy IPs.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        // Google's official mirror of Maven Central, tried first; Maven Central itself rate-limits busy IPs.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "units-android"
include(":units-core")

// Build only the pure-Kotlin engine (no Android SDK needed) with -PcoreOnly.
if (providers.gradleProperty("coreOnly").isPresent) {
    rootProject.buildFileName = "build-core.gradle.kts"
} else {
    include(":app")
}
