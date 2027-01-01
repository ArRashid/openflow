package com.openflow.asr

import com.openflow.dictation.SpeechEngine
import com.openflow.dictation.SpeechPreview
import com.openflow.dictation.SpeechSession

/**
 * Implements [SpeechEngine] by delegating to TinyASR native engine.
 * R2: only :asr may mention TinyAsR types/files/JSON.
 */
class TinyAsrSpeechEngine(private val inner: TinyAsrEngine) : SpeechEngine {

    override val isLoaded: Boolean get() = inner.isLoaded()

    override fun languages(): List<String> = inner.languages()

    override fun createSession(language: String, onPreview: (SpeechPreview) -> Unit): Result<com.openflow.dictation.SpeechSession> {
        return inner.createSession(language).fold(
            onSuccess = { session -> 
                try { 
                    val wrapper = TinyAsrSpeechSession(session, language, onPreview)
                    Result.success(wrapper as SpeechSession)
                } catch (e: Throwable) { 
                    Result.failure(e) 
                }
            },
            onFailure = { e -> Result.failure(e) }
        )
    }

    override fun close() {
        inner.close()
    }
}