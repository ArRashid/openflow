plugins {
    alias(libs.plugins.kotlinJvm)
}

// :text is pure Kotlin with no Android dependencies (RULES R3) — it must not import android.*.
// The unit test in src/test enforces this.

kotlin {
    jvmToolchain(17)
}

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
