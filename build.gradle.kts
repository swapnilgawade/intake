// All plugins are declared here so AGP and the Kotlin Gradle plugin load in one classloader
// (AGP 9's built-in Kotlin fails otherwise).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
