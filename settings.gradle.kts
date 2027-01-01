pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "OpenFlow"

// Architecture (RULES.md, R-rules):
//   features depend on :dictation; :dictation depends on no project module
//   :text is pure Kotlin (no android.* imports), so it takes no project dependencies
//   :asr owns all TinyASR knowledge, :llm excludes audio/keys handling, :data owns storage, :app owns wiring

include(":app")
include(":dictation")
include(":text")
include(":asr")
include(":llm")
include(":data")
include(":ime")
include(":ui")
include(":bubble")
