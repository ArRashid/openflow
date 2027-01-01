plugins {
    alias(libs.plugins.androidLibrary)
}

android {
    namespace = "com.openflow.asr"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }
}

// Both release libtinyasr.a artifacts for the ABIs we ship, built from the vendored
// third_party/tinyasr tree with cargo-ndk. externalNativeBuild* tasks depend on
// these, so the .a always exists before CMake configures or links.
val vendoredTinyAsrDir = file("${rootDir}/third_party/tinyasr")
val cmakeTripel = mapOf(
    "arm64-v8a" to "aarch64-linux-android",
    "x86_64" to "x86_64-linux-android"
)

val cargoHome = file("${System.getProperty("user.home")}/.cargo/bin")
val cargoDefault = cargoHome.listFiles()?.firstOrNull { it.name == "cargo" || it.name == "cargo.exe" }
   ?.absolutePath ?: "cargo"
val cargoExe = System.getenv("CARGO") ?: cargoDefault
val cargoTasks = mutableMapOf<String, TaskProvider<Exec>>()
for ((abi, triple) in cmakeTripel) {
    val taskName = if (abi.contains("arm64")) "cargoNdkArm64" else "cargoNdkX8664"
    val cargo = tasks.register<Exec>(taskName) {
        description = "Builds libtinyasr.a for $abi (release, c-api) via cargo-ndk"
        group = "build"
        workingDir(vendoredTinyAsrDir)
        commandLine(listOf(cargoExe, "ndk", "--target", abi, "build", "--release", "--features", "c-api"))
        outputs.file("${vendoredTinyAsrDir}/target/${triple}/release/libtinyasr.a")
        inputs.dir("${vendoredTinyAsrDir}/src")
        inputs.file("${vendoredTinyAsrDir}/Cargo.toml")
    }
    cargoTasks[abi] = cargo
}

tasks.configureEach {
    // CMake configure already checks that the .a exists, and runs before the build tasks.
    if (name.startsWith("externalNativeBuild") || name.startsWith("configureCMake")) {
        dependsOn(cargoTasks.values)
    }
}

dependencies {
    api(project(":dictation"))
    testImplementation(libs.kotlinTest)
    testImplementation(libs.junitJupiter)
    testRuntimeOnly(libs.junitPlatformLauncher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}
