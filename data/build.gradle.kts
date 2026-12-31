plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = "com.openflow.data"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
    }
}

dependencies {
    api(project(":dictation"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.0")
    
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation(libs.kotlinTest)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}