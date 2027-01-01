package com.openflow.text

/** Punctuation the recogniser attaches to words. */
internal const val PUNCTUATION = ".,!?;:…।॥\"“”()[]"

internal fun core(token: String): String = token.trim { it in PUNCTUATION }.lowercase()

internal fun capitalise(token: String): String = token.replaceFirstChar { it.titlecase() }

/** Splits on spaces and tabs only; line breaks stay inside their token. */
internal fun tokenize(line: String): List<String> = line.split(' ', '\t').filter { it.isNotEmpty() }
