// Top-level build file. Plugins are declared here (apply false) so every module shares one version
// of AGP and of the Kotlin Gradle plugin (AGP 9 ships built-in Kotlin support).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
