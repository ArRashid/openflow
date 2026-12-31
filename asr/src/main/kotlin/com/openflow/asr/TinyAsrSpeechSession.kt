package com.openflow.asr

import com.openflow.dictation.SpeechPreview
import com.openflow.dictation.SpeechSession

/**
 * Wraps TinyASR session, implements [SpeechSession].
 * R2: only :asr may mention TinyAsR types/files/JSON.
 */
class TinyAsrSpeechSession(
    private val inner: TinyAsrSession,
    override var language: String = inner.language,
    private val onPreview: (SpeechPreview) -> Unit
) : SpeechSession {

    init {
        require(inner.isLive()) { "session must be live" }
    }

    override fun push(pcm: FloatArray): Result<Unit> {
        // Inner push returns events; we only need to map Partial→onPreview.
        // For now, ignore event stream entirely—just forward push and let finish() compute words.
        val result = inner.push(pcm)
        return if (result.isSuccess) Result.success(Unit) else Result.failure(result.exceptionOrNull() ?: RuntimeException("push failed"))
    }

    override fun finish(): Result<List<String>> {
        return inner.finish().fold(
            onSuccess = { events ->
                // Accumulate Commit/Replace words only; partials are transient.
                val words = mutableListOf<String>()
                for (event in events) {
                    when (event) {
                        is TinyAsrEvent.Commit -> words.addAll(event.words.map { it.text })
                        is TinyAsrEvent.Replace -> words.addAll(event.words.map { it.text })
                        else -> {}  // Partial/Eou/Unknown: skip
                    }
                }
                // Fallback: if no committed words, use last partial's open+tail.
                val resultWords = words.ifEmpty {
                    val lastPartial = events.filterIsInstance<TinyAsrEvent.Partial>().lastOrNull()
                    (lastPartial?.open?.map { it.text } ?: emptyList()) +
                        (lastPartial?.tail?.map { it.text } ?: emptyList())
                }
                Result.success(resultWords)
            },
            onFailure = { e -> Result.failure(RuntimeException(e.message ?: "finish failed")) }
        )
    }

    override fun close() {
        inner.close()
    }
}