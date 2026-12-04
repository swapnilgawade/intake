// Kotlin plugins are declared here so every module shares one Kotlin Gradle plugin.
// The Android and KSP plugins are declared only in :app, so `-PcoreOnly` builds work
// on machines without access to Google's Maven repository.
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
