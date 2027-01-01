package com.openflow.dictation

/**
 * The four surfaces the keyboard/bubble UI talk to. These interfaces live in
 * :dictation and are implemented by :asr (engine), :text (pipeline), :llm (polisher)
 * and the UI module (TextSink).
 *
 * RULES R4: one DictationController owns all session state. Surfaces only observe it
 * and send intents — they never touch TinyASR or the field directly.
 */

/** Live preview shown in our own panel (never streamed into the target field). */
data class SpeechPreview(
    /** Unfinished tail words the engine is currently showing. */
    val open: List<String>,
    /** Strong, committed-toward-the-end words. */
    val tail: List<String>,
    /** Words that are already final in this session. */
    val committed: List<String> = emptyList(),
)

/** One live recognition session: one language, one PCM stream. */
interface SpeechSession : AutoCloseable {
    val language: String

    /**
     * Push one chunk of 16 kHz mono float PCM. Implementations MUST invoke the
     * preview callback synchronously inside this call; callers must NOT block on it.
     */
    fun push(pcm: FloatArray): Result<Unit>

    /**
     * Finish the session. Returns the final committed words; an empty list means no
     * speech was recognised. Never emits a preview to the caller.
     */
    fun finish(): Result<List<String>>

    /** Release the native session. Idempotent; close before dropping the object. */
    override fun close()
}

/**
 * The speech engine surface (ARCHITECTURE: SpeechEngine).
 * Opens a session for exactly one language; takes PCM; emits preview and final events.
 * Only :asr (the engine adapter) may know TinyASR exists — this interface keeps the
 * contract TinyASR-agnostic.
 */
interface SpeechEngine : AutoCloseable {
    val isLoaded: Boolean
    fun languages(): List<String>

    /**
     * Opens one session. The engine is shared across calls — creating a second
     * session while one is live is a typed failure, not a silent switch.
     * [onPreview] is invoked synchronously from push() with live words; it must not
     * be blocked or rely on wall-clock timing.
     */
    fun createSession(language: String, onPreview: (SpeechPreview) -> Unit): Result<SpeechSession>

    override fun close()
}

/** Raw text in, cleaned text out; deterministic and offline (RULES: never LLM here). */
interface TextPipeline {
    fun clean(rawText: String): Result<String>
}

/** Cleaned text in, polished text or a typed failure out; never throws to the UI. */
interface Polisher {
    fun polish(text: String): Result<String>

    /** Abandons an in-flight [polish] call, if the implementation can. */
    fun cancel() {}
}

/** The single insertion point. One text per session, once, at the end (RULES R5). */
sealed class SinkResult {
    class Inserted : SinkResult()

    /** Text is kept; focus left the field — the user can copy it manually. */
    class Held(val text: String) : SinkResult()

    class Failed(val reason: String) : SinkResult()
}

interface TextSink {
    /**
     * Insert [text] once into the field identified by [targetFieldId]. The sink MUST
     * validate that the field is still intact before inserting; if it is gone it returns
     * Held and never touches the field.
     */
    fun insert(text: String, targetFieldId: Int): SinkResult
}
