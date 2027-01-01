package com.openflow.text

/**
 * "new line" and "new paragraph" become line breaks. When the words could be ordinary speech
 * ("a new line of products") the text is left unchanged.
 */
internal object SpokenCommands {

    private data class Command(val first: String, val second: String, val output: String)

    private class Rules(
        val commands: List<Command>,
        /** A word before the phrase that shows it is ordinary speech. */
        val before: Set<String>,
        /** A word after the phrase that shows it is ordinary speech. */
        val after: Set<String>,
    )

    private val english = Rules(
        commands = listOf(Command("new", "line", "\n"), Command("new", "paragraph", "\n\n")),
        before = setOf(
            "a", "an", "the", "this", "that", "our", "your", "my", "his", "her", "their", "its",
            "one", "another", "some", "any", "each", "every", "no", "brand", "whole", "entirely",
        ),
        after = setOf("of", "in", "for", "on", "from", "is", "was", "has", "will"),
    )

    private val hindi = Rules(
        commands = listOf(
            Command("नई", "लाइन", "\n"),
            Command("नयी", "लाइन", "\n"),
            Command("नया", "पैराग्राफ", "\n\n"),
            Command("नया", "पैराग्राफ़", "\n\n"),
        ),
        before = setOf("एक", "यह", "ये", "वह", "वो", "इस", "उस", "कोई", "हर", "हमारी", "हमारा", "मेरी", "मेरा"),
        after = setOf("का", "की", "के", "में", "से", "पर", "है", "थी", "था"),
    )

    fun apply(text: String, language: String): String {
        val rules = when (language) {
            "en" -> english
            "hi" -> hindi
            else -> return text
        }
        val tokens = tokenize(text)
        val out = StringBuilder()
        var atLineStart = true
        var changed = false
        var i = 0
        while (i < tokens.size) {
            val command = match(tokens, i, rules)
            if (command != null) {
                // A comma before the break belonged to the command, not the sentence.
                while (out.isNotEmpty() && out.last() in ",;") out.deleteCharAt(out.lastIndex)
                out.append(command.output)
                atLineStart = true
                changed = true
                i += 2
                continue
            }
            if (!atLineStart) out.append(' ')
            out.append(if (changed && atLineStart) capitalise(tokens[i]) else tokens[i])
            atLineStart = tokens[i].endsWith("\n")
            i++
        }
        return if (changed) out.toString() else text
    }

    private fun match(tokens: List<String>, i: Int, rules: Rules): Command? {
        if (i + 1 >= tokens.size) return null
        val first = tokens[i]
        // "new, line" is a list, not a command.
        if (first.last() in PUNCTUATION) return null
        val command = rules.commands.firstOrNull {
            core(first) == it.first && core(tokens[i + 1]) == it.second
        } ?: return null
        val previous = tokens.getOrNull(i - 1)
        if (previous != null && previous.last() !in PUNCTUATION && core(previous) in rules.before) return null
        val second = tokens[i + 1]
        val next = tokens.getOrNull(i + 2)
        if (next != null && second.last() !in PUNCTUATION && core(next) in rules.after) return null
        return command
    }
}
