package com.openflow.text

/** Removes hesitation sounds and repairs the commas and capitals around them. */
internal object Fillers {
    private val english = setOf("um", "umm", "ummm", "uh", "uhh", "uhm", "erm", "er")
    private val hindi = setOf("उम", "उम्म", "अम्म", "अं", "उं", "उह")

    fun remove(text: String, language: String): String {
        val fillers = when (language) {
            "en" -> english
            "hi" -> hindi + english
            else -> return text
        }
        return text.split('\n').joinToString("\n") { cleanLine(it, fillers) }
    }

    private fun cleanLine(line: String, fillers: Set<String>): String {
        val out = mutableListOf<String>()
        var capitaliseNext = false
        var removed = false
        val tokens = tokenize(line)
        for ((index, token) in tokens.withIndex()) {
            if (core(token) !in fillers) {
                out.add(if (capitaliseNext) capitalise(token) else token)
                capitaliseNext = false
                continue
            }
            removed = true
            val previous = out.lastOrNull()
            val sentenceStart = previous == null || previous.last() in ".!?।"
            if (sentenceStart && token.first().isUpperCase()) capitaliseNext = true
            if (previous == null) continue
            val end = token.last()
            if (end in ".!?।" && previous.last() !in ".!?।") {
                // "I think, um." keeps its full stop.
                out[out.lastIndex] = previous.trimEnd(',') + end
            } else if (previous.endsWith(",") && (end == ',' || index == tokens.lastIndex)) {
                // "I like, um, tea" loses both commas; so does a filler that ends the line.
                out[out.lastIndex] = previous.dropLast(1)
            }
        }
        return if (removed) out.joinToString(" ") else line
    }
}
