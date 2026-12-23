// Root build file used with -PcoreOnly: no Android plugins, so no Android SDK or Google Maven needed.
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
}
