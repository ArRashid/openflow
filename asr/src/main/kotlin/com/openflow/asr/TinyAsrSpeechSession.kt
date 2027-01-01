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

    private val transcript = TranscriptAssembler()

    init {
        require(inner.isLive()) { "session must be live" }
    }

    override fun push(pcm: FloatArray): Result<Unit> = inner.push(pcm).map { events ->
        if (transcript.apply(events)) {
            onPreview(SpeechPreview(transcript.open(), transcript.tail(), transcript.committed()))
        }
    }

    override fun finish(): Result<List<String>> = inner.finish().map { events ->
        transcript.apply(events)
        transcript.result()
    }

    override fun close() {
        inner.close()
    }
}
