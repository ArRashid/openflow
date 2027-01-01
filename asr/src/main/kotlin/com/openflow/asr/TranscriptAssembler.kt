package com.openflow.asr

/**
 * Folds the TinyASR event stream into the words of one session.
 *
 * `commit` events arrive while audio is still being pushed, so every event list (push and
 * finish) must go through [apply] or earlier words are lost.
 */
internal class TranscriptAssembler {
    private val committedWords = mutableListOf<TinyAsrWord>()
    private var partial: TinyAsrEvent.Partial? = null

    fun apply(events: List<TinyAsrEvent>): Boolean {
        var changed = false
        for (event in events) {
            when (event) {
                is TinyAsrEvent.Commit -> committedWords.addAll(event.words)
                is TinyAsrEvent.Replace -> {
                    committedWords.clear()
                    committedWords.addAll(event.words)
                }
                is TinyAsrEvent.Partial -> partial = event
                else -> continue
            }
            changed = true
        }
        return changed
    }

    fun committed(): List<String> = tokens(committedWords)

    fun open(): List<String> = tokens(partial?.open.orEmpty())

    fun tail(): List<String> = tokens(partial?.tail.orEmpty())

    /** Final words. Falls back to the last partial only if nothing was ever committed. */
    fun result(): List<String> =
        if (committedWords.isNotEmpty()) committed()
        else tokens(partial?.let { it.open + it.tail }.orEmpty())

    /** Words flagged `join` (and anything after a line break) attach without a space. */
    private fun tokens(words: List<TinyAsrWord>): List<String> {
        val out = mutableListOf<String>()
        for (word in words) {
            val last = out.lastOrNull()
            if (last != null && (word.join || last.endsWith("\n"))) {
                out[out.lastIndex] = last + word.text
            } else {
                out.add(word.text)
            }
        }
        return out
    }
}
