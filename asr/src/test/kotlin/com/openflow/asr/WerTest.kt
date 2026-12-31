package com.openflow.asr

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WerTest {

    // ── WerNormalizer ─────────────────────────────────────────────────

    @Test
    fun `normalize lowercases and tokenises`() {
        assertEquals(listOf("hello", "world"), WerNormalizer.normalize("Hello, World!"))
    }

    @Test
    fun `normalize strips punctuation without creating empty tokens`() {
        assertEquals(listOf("a", "b", "c"), WerNormalizer.normalize("a, b... c"))
    }

    @Test
    fun `normalize folds fullwidth and Devanagari digits to ASCII`() {
        assertEquals(listOf("123"), WerNormalizer.normalize("１２３"))
        assertEquals(listOf("123"), WerNormalizer.normalize("१२३"))
    }

    @Test
    fun `normalize folds Arabic-Indic and extended Arabic-Indic digits`() {
        assertEquals(listOf("123"), WerNormalizer.normalize("١٢٣"))
        assertEquals(
            listOf("123"),
            WerNormalizer.normalize(
                buildString {
                    appendCodePoint(0x06F1)
                    appendCodePoint(0x06F2)
                    appendCodePoint(0x06F3)
                }
            ),
        )
    }

    @Test
    fun `normalize strips leading zeros from digit tokens`() {
        assertEquals(listOf("7"), WerNormalizer.normalize("0007"))
        assertEquals(listOf("0"), WerNormalizer.normalize("000"))
    }

    @Test
    fun `normalize keeps Devanagari script while folding digits`() {
        assertEquals(
            listOf("नमस्ते", "123"),
            WerNormalizer.normalize("नमस्ते १२३"),
        )
    }

    @Test
    fun `normalize returns no tokens for blank input`() {
        assertEquals(emptyList(), WerNormalizer.normalize(""))
        assertEquals(emptyList(), WerNormalizer.normalize("  \n\t"))
    }

    // ── Wer.compute ───────────────────────────────────────────────────

    @Test
    fun `identical sides have zero errors`() {
        val r = Wer.compute(listOf("a", "b"), listOf("a", "b"))
        assertEquals(0, r.substitutions)
        assertEquals(0, r.deletions)
        assertEquals(0, r.insertions)
        assertEquals(0.0, r.wer)
    }

    @Test
    fun `one substitution reports 50 percent and counts it`() {
        val r = Wer.compute(listOf("a", "b"), listOf("a", "c"))
        assertEquals(1, r.substitutions)
        assertEquals(0, r.deletions)
        assertEquals(0, r.insertions)
        assertEquals(0.5, r.wer)
    }

    @Test
    fun `one insertion reports 50 percent and counts it`() {
        val r = Wer.compute(listOf("a", "b"), listOf("a", "b", "c"))
        assertEquals(0, r.substitutions)
        assertEquals(0, r.deletions)
        assertEquals(1, r.insertions)
        assertEquals(0.5, r.wer)
    }

    @Test
    fun `one deletion reports 50 percent and counts it`() {
        val r = Wer.compute(listOf("a", "b"), listOf("a"))
        assertEquals(0, r.substitutions)
        assertEquals(1, r.deletions)
        assertEquals(0, r.insertions)
        assertEquals(0.5, r.wer)
    }

    @Test
    fun `empty reference and hypothesis are zero wer`() {
        val r = Wer.compute(emptyList(), emptyList())
        assertEquals(0, r.referenceWords)
        assertEquals(0.0, r.wer)
    }

    @Test
    fun `empty reference with words is one wer`() {
        val r = Wer.compute(emptyList(), listOf("a"))
        assertEquals(1.0, r.wer)
        assertTrue(r.insertions >= 1)
    }

    @Test
    fun `empty hypothesis with words is one wer`() {
        val r = Wer.compute(listOf("a", "b"), emptyList())
        assertEquals(1.0, r.wer)
        assertEquals(2, r.deletions)
    }

    @Test
    fun `all-different sides track substitutions and insertions`() {
        // "a b" -> "c d e": substitute a->c, b->d, insert e
        val r = Wer.compute(listOf("a", "b"), listOf("c", "d", "e"))
        assertEquals(2, r.substitutions)
        assertEquals(0, r.deletions)
        assertEquals(1, r.insertions)
        assertEquals(1.5, r.wer)
    }

    @Test
    fun `wer counts all three error kinds`() {
        val r = Wer.compute(listOf("a", "b", "c"), listOf("a", "d", "c", "e"))
        assertEquals(1, r.substitutions)
        assertEquals(0, r.deletions)
        assertEquals(1, r.insertions)
        assertEquals(2, r.errors)
        assertEquals(2.0 / 3.0, r.wer)
    }

    @Test
    fun `wer count never exceeds three times the reference length`() {
        val r = Wer.compute(listOf("a", "b", "c"), listOf("d", "e", "f", "g"))
        assertTrue(r.errors <= 9)
        assertEquals(r.errors.toDouble() / 3.0, r.wer)
    }
}
