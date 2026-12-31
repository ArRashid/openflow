plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.kotlinJvm) apply false
}

// CI entry point: single command runs every lint/test/build step.
// Individual modules implement their own targets; nothing is wired beyond wiring.
