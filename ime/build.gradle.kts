plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = "com.openflow.ime"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
    }
}

dependencies {
    api(project(":dictation"))
}
