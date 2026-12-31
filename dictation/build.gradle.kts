plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = "com.openflow.dictation"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
    }
}

// No project dependencies permitted: :dictation is the anchor of the module graph (RULES R1).
// The unit test in src/test enforces this — keeping dependencies empty is the intent.
dependencies {
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}
