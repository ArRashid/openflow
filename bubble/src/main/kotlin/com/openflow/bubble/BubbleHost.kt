package com.openflow.bubble

import com.openflow.dictation.AudioFrameSource
import com.openflow.dictation.MicAudioSource
import com.openflow.dictation.Polisher
import com.openflow.dictation.SpeechEngine
import com.openflow.dictation.TextPipeline

/**
 * What the bubble needs from the app. Implemented by the Application (R8: one owner).
 * Mirrors :ime ImeHost; :bubble cannot depend on :ime, so the contract is kept local.
 */
interface BubbleHost {
    /** Language codes with an installed model, preferred ones first. */
    fun availableLanguages(): List<String>

    var selectedLanguage: String

    /** Loads the model for [language] if needed. Blocking. Pair every success with [releaseEngine]. */
    fun acquireEngine(language: String): Result<SpeechEngine>

    fun releaseEngine()

    /** The microphone. Debug builds may substitute a recorded clip. */
    fun audioSource(deliver: (FloatArray) -> Unit, onError: (String) -> Unit): AudioFrameSource =
        MicAudioSource(deliver, onError)

    fun textPipeline(language: String): TextPipeline

    /** True only when automatic detection is on, the tinylid model is installed and >1 language is installed. */
    fun detectionEnabled(): Boolean = false

    /** Detected language over 16 kHz mono PCM; default: the selected language. */
    fun detectLanguage(pcm: FloatArray): String = selectedLanguage

    /** Null unless the user set up and consented to AI polish. */
    fun polisher(): Polisher?

    /** Stores the text if the user turned history on. */
    fun recordHistory(text: String)

    fun openApp()
}
