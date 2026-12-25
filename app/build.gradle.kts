plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "us.stiffler.smoot"
    compileSdk = 36

    defaultConfig {
        applicationId = "us.stiffler.smoot"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.9.0"
        manifestPlaceholders["launcherName"] = "@string/app_name"
    }

    buildTypes {
        debug {
            // Installs beside the released app instead of clashing with it, with its own icon (src/debug).
            // Only the launcher name differs: app_name is also the title inside the app, which the README's
            // screenshots (a debug build) show.
            applicationIdSuffix = ".debug"
            manifestPlaceholders["launcherName"] = "Smoot debug"
        }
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
