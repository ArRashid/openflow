plugins {
    alias(libs.plugins.androidApplication)
}

android {
    namespace = "com.openflow.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.arrashid.openflow"
        minSdk = 28
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1"
    }

    // Debug suffix only. Release shrinks (R8) and may be signed from
    // OPENFLOW_* environment variables; unsigned when unset (human gate).
    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
        }
        getByName("release") {
            isMinifyEnabled = true
            if (System.getenv("OPENFLOW_KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.create("openflow") {
                    storeFile = File(System.getenv("OPENFLOW_KEYSTORE_FILE"))
                    storePassword = System.getenv("OPENFLOW_KEYSTORE_PASSWORD")
                    keyAlias = System.getenv("OPENFLOW_KEY_ALIAS")
                    keyPassword = System.getenv("OPENFLOW_KEY_PASSWORD")
                }
            }
        }
    }

    // :bubble is opt-in: the noBubble variant merges no accessibility or
    // microphone foreground service (IMPLEMENTATION 4.2).
    // Uncompressed, 16 KB zip-aligned .so entries (Phase 5.2).
    packaging {
        jniLibs { useLegacyPackaging = false }
    }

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
    implementation(project(":ui"))
    add("withBubbleImplementation", project(":bubble"))
    implementation(libs.kotlinxCoroutinesAndroid)
}
