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
    implementation(libs.kotlinxCoroutinesCore)
    
    testImplementation(libs.junitJupiter)
    testImplementation(libs.orgJson) // android.jar only has stubs of org.json in unit tests
    testImplementation(libs.kotlinxCoroutinesCore)
    testRuntimeOnly(libs.junitPlatformLauncher)
    testImplementation(libs.kotlinTest)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}