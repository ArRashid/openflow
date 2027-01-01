package com.openflow.text

/**
 * Case-insensitive whole-word replacement in one pass, so output is never expanded again and
 * the longest entry wins where two overlap. Combining marks count as word characters, which
 * keeps Devanagari words intact.
 */
internal object WholeWords {
    private const val WORD = "[\\p{L}\\p{M}\\p{N}_]"

    fun replace(text: String, entries: List<Replacement>): String {
        val table = entries
            .filter { it.spoken.isNotBlank() }
            .associateBy({ key(it.spoken) }, { it.written })
        if (table.isEmpty() || text.isEmpty()) return text
        val alternatives = table.keys
            .sortedByDescending { it.length }
            .joinToString("|") { k -> k.split(' ').joinToString("\\s+") { Regex.escape(it) } }
        val pattern = Regex("(?<!$WORD)(?:$alternatives)(?!$WORD)", RegexOption.IGNORE_CASE)
        return pattern.replace(text) { table[key(it.value)] ?: it.value }
    }

    private fun key(s: String): String =
        s.trim().split(Regex("\\s+")).joinToString(" ").lowercase()
}
