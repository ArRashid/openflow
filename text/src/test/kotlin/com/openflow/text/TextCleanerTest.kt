package com.openflow.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TextCleanerTest {

    private fun check(language: String, cases: List<Pair<String, String>>) {
        val cleaner = TextCleaner(CleanupOptions(language = language))
        for ((input, expected) in cases) {
            val once = cleaner.clean(input)
            assertEquals(expected, once, "input: $input")
            assertEquals(once, cleaner.clean(once), "not stable: $input")
        }
    }

    @Test
    fun english() = check(
        "en",
        listOf(
            "Um, I think so." to "I think so.",
            "I like, um, tea." to "I like tea.",
            "I like tea." to "I like tea.",
            "Bring an umbrella." to "Bring an umbrella.",
            "Hello new line thanks" to "Hello\nThanks",
            "A new line of products" to "A new line of products",
            "" to "",
            "um" to "",
            "Uh, hello." to "Hello.",
            "Hello, uh." to "Hello.",
            "Well. Um, no." to "Well. No.",
            "It is, erm, fine" to "It is fine",
            "uhm yes" to "yes",
            "Er, what time is it?" to "What time is it?",
            "The drummer hummed." to "The drummer hummed.",
            "Her error was small." to "Her error was small.",
            "Hello, new line, thanks." to "Hello\nThanks.",
            "Done. New line next item." to "Done.\nNext item.",
            "First new paragraph second" to "First\n\nSecond",
            "We launched a new line." to "We launched a new line.",
            "Start another new paragraph here" to "Start another new paragraph here",
            "The new line is late" to "The new line is late",
            "This new line in the report" to "This new line in the report",
            "It is new, line it up" to "It is new, line it up",
            "newline stays" to "newline stays",
            "new lines are fine" to "new lines are fine",
            "Um, um, okay." to "Okay.",
            "Call me at 5, um, tomorrow." to "Call me at 5 tomorrow.",
            "I like it." to "I like it.",
            "You know what I mean." to "You know what I mean.",
            "So, um new line bye" to "So\nBye",
        ),
    )

    @Test
    fun hindi() = check(
        "hi",
        listOf(
            "उम्म मुझे लगता है।" to "मुझे लगता है।",
            "मुझे, अम्म, चाय चाहिए।" to "मुझे चाय चाहिए।",
            "नमस्ते नई लाइन धन्यवाद" to "नमस्ते\nधन्यवाद",
            "पहला नया पैराग्राफ दूसरा" to "पहला\n\nदूसरा",
            "यह एक नई लाइन है" to "यह एक नई लाइन है",
            "नई लाइन का काम शुरू हुआ" to "नई लाइन का काम शुरू हुआ",
            "हमारी नई लाइन अच्छी है" to "हमारी नई लाइन अच्छी है",
            "मतलब क्या है" to "मतलब क्या है",
            "अंदर आइए" to "अंदर आइए",
            "उंगली में चोट है" to "उंगली में चोट है",
            "um ठीक है" to "ठीक है",
            "" to "",
        ),
    )

    @Test
    fun otherLanguagesAreLeftAlone() = check("ru", listOf("um new line er" to "um new line er"))

    @Test
    fun dictionaryMatchesWholeWordsAnyCaseLongestFirst() {
        val cleaner = TextCleaner(
            CleanupOptions(
                dictionary = listOf(
                    Replacement("abdoor", "Abdur"),
                    Replacement("open flow", "OpenFlow"),
                    Replacement("open", "OPEN"),
                    Replacement("राम", "श्रीराम"),
                ),
            ),
        )
        assertEquals("Abdur uses OpenFlow.", cleaner.clean("ABDOOR uses Open Flow."))
        assertEquals("abdoors opened", cleaner.clean("abdoors opened"))
        assertEquals("श्रीराम रामायण", cleaner.clean("राम रामायण"))
    }

    @Test
    fun snippetsExpandOnceAndDropTrailingStopWhenSaidAlone() {
        val cleaner = TextCleaner(
            CleanupOptions(
                snippets = listOf(
                    Replacement("my address", "12 Road, see my email"),
                    Replacement("my email", "a@example.com"),
                ),
            ),
        )
        assertEquals("12 Road, see my email", cleaner.clean("My address."))
        assertEquals("Write to a@example.com.", cleaner.clean("Write to my email."))
    }

    @Test
    fun switchesTurnStagesOff() {
        val cleaner = TextCleaner(CleanupOptions(spokenCommands = false, removeFillers = false))
        assertEquals("um new line", cleaner.clean("um new line"))
    }
}
