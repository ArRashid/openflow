plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = "com.openflow.bubble"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
    }
}

dependencies {
    api(project(":dictation"))
    implementation(project(":ui"))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
