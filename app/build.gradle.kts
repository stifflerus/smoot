plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/** What git prints for [args], or an empty string if it fails, as it does outside a git checkout. */
fun git(vararg args: String): String = runCatching {
    providers.exec {
        workingDir = rootDir
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
}.getOrDefault("")

android {
    namespace = "us.stiffler.smoot"
    compileSdk = 36

    defaultConfig {
        applicationId = "us.stiffler.smoot"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        // Keep both as plain literals: F-Droid reads them from this file to find new versions.
        versionName = "1.0.0"

        // The commit that About shows in place of the version. Empty for a release, whose commit is tagged
        // with the version name (v1.0.0 or 1.0.0), and where git can't tell, as in a source archive.
        val released = git("tag", "--points-at", "HEAD").lines().any { it.removePrefix("v") == versionName }
        buildConfigField("String", "COMMIT", if (released) "\"\"" else "\"${git("rev-parse", "--verify", "HEAD")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Robolectric downloads android-all jars; use Google's Maven Central mirror.
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
                it.systemProperty("roborazzi.test.record", "true")
                // Retakes the README's screenshots instead of writing them to app/screenshots; see StoreScreenshotsTest.
                if (project.hasProperty("storeScreenshots")) {
                    it.systemProperty("smoot.storeScreenshots", rootDir.resolve("fastlane/metadata/android/en-US/images/phoneScreenshots").path)
                    it.outputs.upToDateWhen { false }
                }
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":units-core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}
