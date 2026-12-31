package com.openflow.dictation

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * RULES R1: :dictation is the anchor of the module graph.
 * It must not declare any project dependency; features depend on it, not the other way around.
 */
class NoProjectDependenciesTest {

    @Test
    fun dictationDeclaresNoProjectDependencies() {
        val buildFile = File("build.gradle.kts") // module working dir during test
        assertTrue(buildFile.exists())
        val text = buildFile.readText()

        val forbidden = Regex("project\\(\\s*[\"']")
        assertFalse(
            forbidden.find(text) != null,
            ":dictation must not depend on other project modules (RULES R1)"
        )
    }
}
