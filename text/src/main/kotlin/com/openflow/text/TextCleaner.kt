package com.openflow.text

/** A whole-word replacement: dictionary entry or snippet. */
data class Replacement(val spoken: String, val written: String)

data class CleanupOptions(
    val language: String = "en",
    val spokenCommands: Boolean = true,
    val removeFillers: Boolean = true,
    val dictionary: List<Replacement> = emptyList(),
    val snippets: List<Replacement> = emptyList(),
)

/** Offline, deterministic cleanup: commands, fillers, dictionary, snippets (ARCHITECTURE order). */
class TextCleaner(private val options: CleanupOptions) {

    fun clean(raw: String): String {
        var text = raw
        if (options.spokenCommands) text = SpokenCommands.apply(text, options.language)
        if (options.removeFillers) text = Fillers.remove(text, options.language)
        text = WholeWords.replace(text, options.dictionary)
        return expandSnippets(text)
    }

    /** A snippet said on its own should not keep the recogniser's trailing full stop. */
    private fun expandSnippets(text: String): String {
        val bare = text.trim().trimEnd('.', ',', '!', '?', '।')
        options.snippets.firstOrNull { it.spoken.trim().equals(bare, ignoreCase = true) }
            ?.let { return it.written }
        return WholeWords.replace(text, options.snippets)
    }
}
