plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = "com.openflow.llm"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
    }
}

dependencies {
    api(project(":dictation"))
}

dependencies {
    testImplementation(libs.junitJupiter)
    testImplementation(libs.orgJson) // android.jar only has stubs of org.json in unit tests
    testRuntimeOnly(libs.junitPlatformLauncher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
