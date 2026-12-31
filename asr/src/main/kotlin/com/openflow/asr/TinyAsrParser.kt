package com.openflow.asr

/**
 * Pure-Kotlin, JVM-only parser for the UTF-8 JSON event stream produced by tinyasr
 * (`src/ffi.rs` events_json). Hand-rolled; never uses android.* or native calls.
 *
 * Input format (mirrors `events_json()`):
 * ```
 * [{"type":"commit","words":[{"text":"...","start":0.52,"end":0.9[,"join":true]}, …]},
 *  {"type":"replace","words":[…]},
 *  {"type":"partial","open":[…],"tail":[…]},
 *  {"type":"eou","at":3.1,"p":0.933}]
 * ```
 * Times are dp=2 floats; p is dp=3; `join` is only present when true. Errors are
 * thrown as [TinyAsrJsonException]; callers can validate and route them.
 */
internal class JsonParser(private val text: String) {
    private var pos = 0

    private fun peek(): Char? = if (pos < text.length) text[pos] else null

    private fun consume(): Char {
        val c = text[pos++]
        return c
    }

    private fun skipWhitespace() {
        while (peek()?.let { it == ' ' || it == '\t' || it == '\n' || it == '\r' } == true) consume()
    }

    private fun fail(reason: String): Nothing {
        throw TinyAsrJsonException("$reason at position $pos")
    }

    private fun parseNumber(): Double {
        val start = pos
        if (peek() == '-') consume()
        var digits_seen = false
        while (peek()?.let { it.isDigit() } == true) { consume(); digits_seen = true }
        if (peek() == '.') {
            consume()
            while (peek()?.let { it.isDigit() } == true) { consume(); digits_seen = true }
        }
        if (!digits_seen) fail("expected a number")
        val s = text.substring(start, pos)
        return s.toDoubleOrNull() ?: fail("invalid number '$s'")
    }

    private fun parseString(): String {
        if (peek() != '"') fail("expected a string")
        consume()
        val sb = StringBuilder()
        while (true) {
            val c = peek() ?: fail("unterminated string")
            when (c) {
                '"' -> { consume(); return sb.toString() }
                '\\' -> {
                    consume()
                    when (peek()) {
                        '\"' -> { consume(); sb.append('"') }
                        '\\' -> { consume(); sb.append('\\') }
                        'n' -> { consume(); sb.append('\n') }
                        't' -> { consume(); sb.append('\t') }
                        'r' -> { consume(); sb.append('\r') }
                        'b' -> { consume(); sb.append('\b') }
                        'f' -> { consume(); sb.append('\u000C') }
                        'u' -> {
                            consume()
                            val hex = text.substring(pos, minOf(pos + 4, text.length))
                            if (hex.length != 4 || hex.any { !(it.isDigit() || (it in 'a'..'f') || (it in 'A'..'F')) }) fail("bad \\u escape")
                            pos += 4
                            sb.append(hex.toInt(16).toChar())
                        }
                        else -> fail("bad escape '${peek()}'")
                    }
                }
                else -> { consume(); sb.append(c) }
            }
        }
    }

    private fun parseArray(): List<Any?> {
        if (peek() != '[') fail("expected '['")
        consume()
        skipWhitespace()
        if (peek() == ']') { consume(); return emptyList() }
        val out = mutableListOf<Any?>()
        while (true) {
            skipWhitespace()
            out.add(parseValue())
            skipWhitespace()
            when (peek()) {
                ',' -> { consume(); continue }
                ']' -> { consume(); return out }
                else -> fail("expected ',' or ']'")
            }
        }
    }

    private fun parseObject(): Map<String, Any?> {
        if (peek() != '{') fail("expected '{'")
        consume()
        skipWhitespace()
        if (peek() == '}') { consume(); return emptyMap() }
        val out = LinkedHashMap<String, Any?>()
        while (true) {
            skipWhitespace()
            if (peek() != '"') fail("expected object key")
            val key = parseString()
            skipWhitespace()
            if (peek() != ':') fail("expected ':'")
            consume()
            skipWhitespace()
            out[key] = parseValue()
            skipWhitespace()
            when (peek()) {
                ',' -> { consume(); continue }
                '}' -> { consume(); return out }
                else -> fail("expected ',' or '}'")
            }
        }
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        return when (peek()) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> { expectLiteral("true"); true }
            'f' -> { expectLiteral("false"); false }
            'n' -> { expectLiteral("null"); null }
            '-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> parseNumber()
            else -> fail("unexpected character ${peek()}")
        }
    }

    private fun expectLiteral(s: String) {
        if (text.substring(pos).startsWith(s)) {
            pos += s.length
        } else {
            fail("expected '$s'")
        }
    }

    fun parseTree(): Any? = parseValue()
}

/** Exception thrown for malformed JSON input. */
class TinyAsrJsonException(message: String) : Exception(message)

// ------- typed events -------

sealed class TinyAsrEvent {
    data class Commit(val words: List<TinyAsrWord>) : TinyAsrEvent()
    data class Replace(val words: List<TinyAsrWord>) : TinyAsrEvent()
    data class Partial(val open: List<TinyAsrWord>, val tail: List<TinyAsrWord>) : TinyAsrEvent()
    data class Eou(val at: Double, val p: Double) : TinyAsrEvent()
    data class Unknown(val type: String, val raw: String) : TinyAsrEvent()
}

data class TinyAsrWord(
    val text: String = "",
    val start: Double = 0.0,
    val end: Double = 0.0,
    val join: Boolean = false
)

/** Pure-Kotlin, JVM-only parser for the TinyASR event stream. */
object TinyAsrParser {

    fun parse(json: String): Result<List<TinyAsrEvent>> {
        if (json.isBlank()) return Result.success(emptyList())
        return try {
            val tree = JsonParser(json).parseTree()
            if (tree !is List<*>) throw TinyAsrJsonException("expected a JSON array of events")
            val events = ArrayList<TinyAsrEvent>(tree.size)
            for (node in tree) {
                events.add(parseEvent(node, json))
            }
            Result.success(events)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseEvent(node: Any?, raw: String): TinyAsrEvent {
        if (node !is Map<*, *>) throw TinyAsrJsonException("event is not an object")
        val type = node["type"] as? String ?: throw TinyAsrJsonException("missing type")
        return when (type) {
            "commit", "replace" -> {
                val words = wordsFrom(node["words"], type)
                if (type == "commit") TinyAsrEvent.Commit(words)
                else TinyAsrEvent.Replace(words)
            }
            "partial" -> {
                val open = wordsFrom(node["open"], "partial")
                val tail = wordsFrom(node["tail"], "partial")
                TinyAsrEvent.Partial(open, tail)
            }
            "eou" -> {
                val at = (node["at"] as? Number)?.toDouble()
                    ?: throw TinyAsrJsonException("eou: missing 'at'")
                val p = (node["p"] as? Number)?.toDouble()
                    ?: throw TinyAsrJsonException("eou: missing 'p'")
                TinyAsrEvent.Eou(at, p)
            }
            else -> TinyAsrEvent.Unknown(type, raw)
        }
    }

    private fun wordsFrom(value: Any?, type: String): List<TinyAsrWord> {
        val list = value as? List<*> ?: throw TinyAsrJsonException("$type: 'words'/'open'/'tail' must be an array")
        return list.map { item ->
            if (item !is Map<*, *>) throw TinyAsrJsonException("word is not an object")
            val text = item["text"] as? String
                ?: throw TinyAsrJsonException("word: missing text")
            val start = (item["start"] as? Number)?.toDouble()
                ?: throw TinyAsrJsonException("word: missing start")
            val end = (item["end"] as? Number)?.toDouble()
                ?: throw TinyAsrJsonException("word: missing end")
            val join = item["join"] as? Boolean == true
            TinyAsrWord(text, start, end, join)
        }
    }
}
