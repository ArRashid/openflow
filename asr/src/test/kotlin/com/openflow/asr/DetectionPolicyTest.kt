package com.openflow.asr

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals

class DetectionPolicyTest {

    private val candidates = listOf("en", "hi", "bn")

    @Test
    fun confidentInstalledLanguageWins() {
        assertEquals("hi", DetectionPolicy.choose(Detection("hi", 0.9f), candidates, "en"))
    }

    @Test
    fun lowConfidenceFallsBackToDefault() {
        assertEquals("en", DetectionPolicy.choose(Detection("hi", 0.5f), candidates, "en"))
    }

    @Test
    fun unknownCandidateFallsBackToDefault() {
        assertEquals("en", DetectionPolicy.choose(Detection("fr", 0.99f), candidates, "en"))
    }

    @Test
    fun noDetectionFallsBackToDefault() {
        assertEquals("bn", DetectionPolicy.choose(null, candidates, "bn"))
    }

    @Test
    fun parseDetectionReadsJson() {
        assertEquals(Detection("en", 0.92f), TinylidDetector().parseDetection("{\"lang\":\"en\",\"p\":0.92}"))
    }

    @Test
    fun parseDetectionEmptyMeansNoSpeech() {
        assertEquals(null, TinylidDetector().parseDetection(""))
    }
}
