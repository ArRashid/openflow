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

    // :bubble is opt-in: the noBubble variant merges no accessibility or
    // microphone foreground service (IMPLEMENTATION 4.2).
    flavorDimensions += "bubble"
    productFlavors {
        create("withBubble") {
            dimension = "bubble"
        }
        create("noBubble") {
            dimension = "bubble"
            applicationIdSuffix = ".nobubble"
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
    add("withBubbleImplementation", project(":bubble"))
    implementation(libs.kotlinxCoroutinesAndroid)
}
