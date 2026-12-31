plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = "com.openflow.asr"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
    }
}

dependencies {
    api(project(":dictation"))
}
