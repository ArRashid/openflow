package com.openflow.text

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.io.File
import java.util.regex.Pattern

/**
 * RULES R3: :text is pure Kotlin — no android.* / androidx.* imports anywhere in its main sources.
 *
 * Vacuous when the module is an empty scaffold (Phase 0.1); scans the tree when sources land.
 * The test tree imports JUnit, not Android, so only src/main is scanned.
 */
class NoAndroidImportsTest {

    private val androidImportPattern = Pattern.compile(
        "^\\s*import\\s+(?:android|androidx)\\.",
        Pattern.MULTILINE
    )

    @Test
    fun textSourcesContainNoAndroidImports() {
        val sourcesDir = File("src/main") // module working dir during test
        val kotlinFiles = sourcesDir
            .takeIf { it.exists() }
            ?.walkTopDown()
            ?.filter { it.isFile && it.extension == "kt" }
            ?.toList()
            ?: emptyList()

        for (f in kotlinFiles) {
            val content = f.readText()
            assertFalse(
                androidImportPattern.matcher(content).find(),
                ":text source ${f.name} imports an Android module — :text is pure Kotlin (RULES R3)"
            )
        }
    }
}
