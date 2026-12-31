plugins {
    alias(libs.plugins.androidApplication)
}

android {
    namespace = "com.openflow.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.openflow.app"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.0"
    }

    // Debug suffix only; release is the default (no minify, no shrinkResources)
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
    }
}

dependencies {
    implementation(project(":dictation"))
    implementation(project(":text"))
    implementation(project(":asr"))
    implementation(project(":llm"))
    implementation(project(":data"))
    implementation(project(":ime"))
    implementation(project(":bubble"))
    implementation(libs.kotlinxCoroutinesAndroid)
}

