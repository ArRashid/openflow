package com.openflow.asr

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TranscriptAssemblerTest {

    private fun words(vararg text: String) = text.map { TinyAsrWord(it) }

    @Test
    fun commitsFromEarlierPushesSurviveToTheResult() {
        val t = TranscriptAssembler()
        t.apply(listOf(TinyAsrEvent.Commit(words("one", "two"))))
        t.apply(listOf(TinyAsrEvent.Partial(words("thr"), emptyList())))
        t.apply(listOf(TinyAsrEvent.Commit(words("three"))))
        assertEquals(listOf("one", "two", "three"), t.result())
    }

    @Test
    fun replaceSupersedesCommittedWords() {
        val t = TranscriptAssembler()
        t.apply(listOf(TinyAsrEvent.Commit(words("a", "b"))))
        t.apply(listOf(TinyAsrEvent.Replace(words("A", "B."))))
        assertEquals(listOf("A", "B."), t.result())
    }

    @Test
    fun partialIsUsedOnlyWhenNothingWasCommitted() {
        val t = TranscriptAssembler()
        t.apply(listOf(TinyAsrEvent.Partial(words("नमस्ते"), words("दोस्त"))))
        assertEquals(listOf("नमस्ते", "दोस्त"), t.result())
    }

    @Test
    fun joinedWordsAndLineBreaksTakeNoSpace() {
        val t = TranscriptAssembler()
        t.apply(
            listOf(
                TinyAsrEvent.Commit(
                    listOf(
                        TinyAsrWord("Hi."),
                        TinyAsrWord("\n", join = true),
                        TinyAsrWord("Bye"),
                        TinyAsrWord("!", join = true),
                    ),
                ),
            ),
        )
        assertEquals(listOf("Hi.\nBye!"), t.result())
    }
}
