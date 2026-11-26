// Top-level build file. AGP 9.0+ provides built-in Kotlin support, so the standalone
// Kotlin Android/Compose plugins are not applied here.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
