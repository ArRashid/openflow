package com.openflow.asr

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TinyAsrParserTest {

    @Test
    fun `commit event with one word`() {
        val json = "[{\"type\":\"commit\",\"words\":[{\"text\":\"Hello\",\"start\":0.52,\"end\":0.9}]}]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        assertEquals(1, r.getOrThrow().size)
        val commit = r.getOrThrow().single() as TinyAsrEvent.Commit
        assertEquals(1, commit.words.size)
        assertEquals("Hello", commit.words[0].text)
        assertEquals(0.52, commit.words[0].start, 1e-9)
        assertEquals(0.9, commit.words[0].end, 1e-9)
        assertFalse(commit.words[0].join)
    }

    @Test
    fun `replace event with join word`() {
        val json = "[{\"type\":\"replace\",\"words\":[{\"text\":\"hello\",\"start\":0.0,\"end\":0.5,\"join\":true}]}]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        val replace = r.getOrThrow().single() as TinyAsrEvent.Replace
        assertEquals(1, replace.words.size)
        assertEquals(true, replace.words[0].join)
    }

    @Test
    fun `partial event with open tail`() {
        val json = "[{\"type\":\"partial\",\"open\":[{\"text\":\"...\",\"start\":0.0,\"end\":0.1}],\"tail\":[{\"text\":\"tail\",\"start\":0.1,\"end\":0.2}]}]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        val partial = r.getOrThrow().single() as TinyAsrEvent.Partial
        assertEquals(1, partial.open.size)
        assertEquals(1, partial.tail.size)
        assertEquals("...", partial.open[0].text)
        assertEquals("tail", partial.tail[0].text)
    }

    @Test
    fun `eou event with 3dp p`() {
        val json = "[{\"type\":\"eou\",\"at\":3.1,\"p\":0.933}]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        val eou = r.getOrThrow().single() as TinyAsrEvent.Eou
        assertEquals(3.1, eou.at, 1e-9)
        assertEquals(0.933, eou.p, 1e-9)
    }

    @Test
    fun `multiple events in one array`() {
        val json = "[" +
            "{\"type\":\"commit\",\"words\":[{\"text\":\"a\",\"start\":0.0,\"end\":0.1}]}," +
            "{\"type\":\"partial\",\"open\":[],\"tail\":[]}," +
            "{\"type\":\"eou\",\"at\":1.0,\"p\":0.5}" +
            "]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        assertEquals(3, r.getOrThrow().size)
        assertTrue(r.getOrThrow()[0] is TinyAsrEvent.Commit)
        assertTrue(r.getOrThrow()[1] is TinyAsrEvent.Partial)
        assertTrue(r.getOrThrow()[2] is TinyAsrEvent.Eou)
    }

    @Test
    fun `utf-8 Hindi text survives round trip`() {
        val json = "[{\"type\":\"commit\",\"words\":[{\"text\":\"नमस्ते\",\"start\":0.0,\"end\":0.2}]}]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        val commit = r.getOrThrow().single() as TinyAsrEvent.Commit
        assertEquals("नमस्ते", commit.words[0].text)
    }

    @Test
    fun `emoji survives round trip`() {
        val json = "[{\"type\":\"commit\",\"words\":[{\"text\":\"hello 😊 world\",\"start\":0.0,\"end\":0.3}]}]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        val commit = r.getOrThrow().single() as TinyAsrEvent.Commit
        assertEquals("hello 😊 world", commit.words[0].text)
    }

    @Test
    fun `unknown event type degrades to Unknown`() {
        val json = "[{\"type\":\"orange\",\"color\":\"yellow\"}]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        val event = r.getOrThrow().single() as TinyAsrEvent.Unknown
        assertEquals("orange", event.type)
    }

    @Test
    fun `empty array parses to empty event list`() {
        val r = TinyAsrParser.parse("[]")
        assertTrue(r.isSuccess)
        assertEquals(0, r.getOrThrow().size)
    }

    @Test
    fun `blank input parses to empty event list`() {
        val r = TinyAsrParser.parse("")
        assertTrue(r.isSuccess)
        assertEquals(0, r.getOrThrow().size)
    }

    @Test
    fun `malformed JSON fails`() {
        val r = TinyAsrParser.parse("{\"type\":\"commit\",\"words\":[")
        assertFalse(r.isSuccess)
    }

    @Test
    fun `non-array root fails`() {
        val r = TinyAsrParser.parse("{\"type\":\"commit\"}")
        assertFalse(r.isSuccess)
    }

    @Test
    fun `missing text in a word fails`() {
        val json = "[{\"type\":\"commit\",\"words\":[{\"start\":0.0,\"end\":0.1}]}]"
        val r = TinyAsrParser.parse(json)
        assertFalse(r.isSuccess)
    }

    @Test
    fun `eou missing p fails`() {
        val json = "[{\"type\":\"eou\",\"at\":3.1}]"
        val r = TinyAsrParser.parse(json)
        assertFalse(r.isSuccess)
    }

    @Test
    fun `join false is the default`() {
        val json = "[{\"type\":\"commit\",\"words\":[{\"text\":\"x\",\"start\":0.0,\"end\":0.1}]}]"
        val r = TinyAsrParser.parse(json)
        assertTrue(r.isSuccess)
        val commit = r.getOrThrow().single() as TinyAsrEvent.Commit
        assertFalse(commit.words[0].join)
    }
}
