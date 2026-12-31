package com.openflow.asr

/**
 * Word-error-rate (WER) measurement for the Phase 0.3 accuracy gate.
 *
 * [WerNormalizer] maps a raw transcript to a token list so two versions of the
 * same speech address the same tokens before they are compared: Unicode NFKC
 * fold (fullwidth and ligature forms), Devanagari / Arabic-Indic / extended
 * Arabic-Indic digits mapped to ASCII, case fold, then tokenisation on any
 * non-letter/non-digit boundary. Digit tokens are then stripped of leading
 * zeros. Word numbers (e.g. "twelve") are NOT folded to digits — a mismatch
 * there is visible as a substitution, never silently hidden.
 *
 * [Wer.compute] is a textbook Levenshtein count over the token lists:
 * WER = (substitutions + deletions + insertions) / reference word count,
 * uncapped (a bad hypothesis may legitimately exceed 1.0). An empty reference
 * with an empty hypothesis is 0.0; an empty reference with a non-empty
 * hypothesis is 1.0.
 */
object WerNormalizer {

    private val DEVANAGARI_DIGITS = '\u0966'..'\u096F'
    private val ARABIC_INDIC_DIGITS = '\u0660'..'\u0669'
    private val EXTENDED_ARABIC_INDIC_DIGITS = '\u06F0'..'\u06F9'

    // Split on anything that is not a letter, a digit or a non-spacing mark.
    // This is what keeps Hindi conjuncts (e.g. "नमस्ते") and Devanagari vowel
    // signs inside a single token instead of splitting them apart.
    private val TOKEN_PATTERN = Regex("[^\\p{L}\\p{M}\\p{N}]+")

    fun normalize(text: String): List<String> {
        var t = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)
        t = foldDigits(t)
        t = t.lowercase(java.util.Locale.ROOT)
        return t.split(TOKEN_PATTERN)
            .filter { it.isNotEmpty() }
            .map(::stripLeadingZeros)
    }

    private fun foldDigits(text: String): String = buildString {
        for (c in text) {
            val d = when {
                c in DEVANAGARI_DIGITS -> c - '\u0966'
                c in ARABIC_INDIC_DIGITS -> c - '\u0660'
                c in EXTENDED_ARABIC_INDIC_DIGITS -> c - '\u06F0'
                else -> null
            }
            if (d != null && d in 0..9) append('0' + d) else append(c)
        }
    }

    private fun stripLeadingZeros(token: String): String {
        if (token.all { it in '0'..'9' }) {
            var i = 0
            while (i < token.length && token[i] == '0') i++
            val stripped = token.substring(i)
            return if (stripped.isEmpty()) "0" else stripped
        }
        return token
    }
}

data class WerResult(
    val referenceWords: Int,
    val substitutions: Int,
    val deletions: Int,
    val insertions: Int,
    val wer: Double,
) {
    val errors: Int get() = substitutions + deletions + insertions
}

object Wer {

    fun compute(reference: List<String>, hypothesis: List<String>): WerResult {
        val m = reference.size
        val n = hypothesis.size
        // d[i][j] = min cost to transform reference[0,i) into hypothesis[0,j).
        val d = Array(m + 1) { DoubleArray(n + 1) }
        for (i in 1..m) d[i][0] = i.toDouble()
        for (j in 1..n) d[0][j] = j.toDouble()
        for (i in 1..m) {
            for (j in 1..n) {
                val keep = d[i - 1][j - 1] + if (reference[i - 1] == hypothesis[j - 1]) 0.0 else 1.0
                val drop = d[i - 1][j] + 1.0
                val add = d[i][j - 1] + 1.0
                d[i][j] = minOf(keep, drop, add)
            }
        }

        // Backtrace from (m, n). Among ties, prefer substitution so counts stay
        // stable and deterministic; each step costs exactly one, so the total is
        // substitutions + deletions + insertions == d[m][n].
        var substitutions = 0
        var deletions = 0
        var insertions = 0
        var i = m
        var j = n
        while (i > 0 || j > 0) {
            if (i == 0) {
                insertions++; j--
            } else if (j == 0) {
                deletions++; i--
            } else if (reference[i - 1] == hypothesis[j - 1]) {
                i--; j--
            } else {
                val sub = d[i - 1][j - 1] + 1.0
                val del = d[i - 1][j] + 1.0
                val ins = d[i][j - 1] + 1.0
                if (sub <= del && sub <= ins) {
                    substitutions++; i--; j--
                } else if (del <= ins) {
                    deletions++; i--
                } else {
                    insertions++; j--
                }
            }
        }

        val errors = substitutions + deletions + insertions
        val wer = when {
            m == 0 && n == 0 -> 0.0
            m == 0 -> 1.0
            else -> errors.toDouble() / m
        }
        return WerResult(referenceWords = m, substitutions = substitutions, deletions = deletions, insertions = insertions, wer = wer)
    }
}
