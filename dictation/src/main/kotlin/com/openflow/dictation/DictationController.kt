package com.openflow.dictation

/**
 * One owner per instance. Surfaces observe the state and send intents as method calls.
 *
 * Threads and locks:
 *  - `onFrame` runs on the capture thread and only touches the bounded buffer, so it never
 *    waits for inference.
 *  - `pushLock` serialises every call into the speech session (including close, so a session
 *    is never freed while a push is using it).
 *  - `lock` guards state changes only; nothing slow runs under it, which keeps [cancel]
 *    responsive while the pipeline, polisher or sink are working.
 *
 * Every exit path closes the source and zeroes the buffer — no audio is retained (P1).
 */
class DictationController(
    private val engine: SpeechEngine,
    private val frameSource: AudioFrameSource,
    private val pipeline: TextPipeline,
    private val polisher: Polisher? = null,
    private val sink: TextSink,
    private val onStateChange: (DictationState) -> Unit = {},
    private val onPreview: (SpeechPreview) -> Unit = {},
    /** If true, pushing frames to the engine happens synchronously from [onFrame] — tests.
     *  Production uses the internal drain thread. */
    private val drainSync: Boolean = false,
) : AutoCloseable {

    private companion object {
        const val DRAIN_JOIN_MS = 500L
        const val DRAIN_IDLE_MS = 5L
    }

    private val lock = Any()
    private val pushLock = Any()
    private val bufferLock = Any()
    private val buffer = AudioBuffer()
    private val drainOut = FloatArray(AudioBuffer.DEFAULT_FRAME_SAMPLES * 4)

    @Volatile
    private var state: DictationState = DictationState.Idle
    @Volatile
    private var session: SpeechSession? = null
    private var language: String = ""
    private var stopping = false
    @Volatile
    private var drainThread: Thread? = null
    @Volatile
    private var drainStopRequested: Boolean = false

    val currentState: DictationState get() = state

    // --- public API ---

    fun start(targetFieldId: Int, language: String): Result<Unit> = synchronized(lock) {
        if (state !is DictationState.Idle) {
            return Result.failure(DictationError("another session is running"))
        }
        transition(DictationState.Preparing)

        val engineSession = engine.createSession(language) { p -> onPreview(p) }
            .getOrElse { err ->
                transition(DictationState.Failed(err.message ?: "engine refused the session", language))
                return Result.failure(err)
            }

        session = engineSession
        this.language = language
        stopping = false

        val micResult = frameSource.start()
        if (micResult.isFailure) {
            closeSession()
            zeroBuffer()
            val reason = micResult.exceptionOrNull()?.message ?: "microphone could not open"
            transition(DictationState.Failed(reason, language))
            return Result.failure(DictationError(reason))
        }

        transition(DictationState.Listening(language, targetFieldId))
        drainStopRequested = false
        if (!drainSync) {
            drainThread = Thread({ drainLoop() }, "openflow-drain").apply { isDaemon = true; start() }
        }
        Result.success(Unit)
    }

    fun onFrame(frame: FloatArray): OfferResult {
        if (state !is DictationState.Listening) return OfferResult.BufferFull
        val offered = synchronized(bufferLock) { buffer.offer(frame) }
        if (offered == OfferResult.BufferFull) {
            fail("overflow: engine too slow")
            return OfferResult.BufferFull
        }
        if (drainSync && drainOnce() < 0) {
            fail("engine error during push")
            return OfferResult.BufferFull
        }
        return OfferResult.Accepted
    }

    /** The source lost the microphone (unplugged, taken by a call): fail with a clear reason. */
    fun onSourceError(reason: String) {
        if (state is DictationState.Listening) fail(reason)
    }

    /** Blocking: runs the engine, pipeline, polisher and sink. Never call on the UI thread. */
    fun stop(): Result<Unit> {
        synchronized(lock) {
            if (state !is DictationState.Listening || stopping) {
                return Result.failure(DictationError("stop while not listening"))
            }
            stopping = true
        }

        // Close the mic first so the last captured frames are still accepted.
        releaseMicAndDrain()

        val listening = synchronized(lock) {
            val l = state as? DictationState.Listening
                ?: return Result.failure(DictationError("session ended while stopping"))
            transition(DictationState.Finalizing(l.language, l.targetFieldId))
            l
        }

        var drained = drainOnce()
        while (drained > 0) drained = drainOnce()
        if (drained < 0) {
            fail("engine error during shutdown")
            return Result.failure(DictationError("engine error during shutdown"))
        }
        zeroBuffer()

        val words = synchronized(pushLock) { session?.finish()?.getOrNull() }
        if (words == null) {
            if (state !is DictationState.Finalizing) return Result.success(Unit) // cancelled
            fail("engine error during finish")
            return Result.failure(DictationError("engine error during finish"))
        }

        val rawText = words.joinToString(" ")
        synchronized(lock) {
            if (state !is DictationState.Finalizing) return Result.success(Unit) // cancelled
            closeSession()
            if (rawText.isEmpty()) {
                transition(DictationState.Idle)
                return Result.success(Unit)
            }
            transition(DictationState.Processing(listening.language, listening.targetFieldId, rawText))
        }

        // Newline-only output is meaningful ("new line"), so test for empty, not blank.
        val cleaned = pipeline.clean(rawText).getOrNull() ?: rawText
        val polished = if (cleaned.isBlank()) cleaned else polisher?.polish(cleaned)?.getOrNull() ?: cleaned
        val finalText = if (polished.isBlank()) cleaned else polished

        synchronized(lock) {
            if (state !is DictationState.Processing) return Result.success(Unit) // cancelled
            if (finalText.isEmpty()) {
                transition(DictationState.Idle)
                return Result.success(Unit)
            }
            transition(DictationState.Inserting(listening.language, listening.targetFieldId, finalText))
        }

        val sinkResult = sink.insert(finalText, listening.targetFieldId)

        return synchronized(lock) {
            if (state !is DictationState.Inserting) return Result.success(Unit)
            when (sinkResult) {
                is SinkResult.Inserted -> {
                    transition(DictationState.Idle)
                    Result.success(Unit)
                }
                is SinkResult.Held -> {
                    transition(DictationState.Held(sinkResult.text, listening.targetFieldId))
                    Result.success(Unit)
                }
                is SinkResult.Failed -> {
                    transition(DictationState.Failed(sinkResult.reason, listening.language))
                    Result.failure(DictationError("insert failed"))
                }
            }
        }
    }

    fun cancel(): Result<Unit> {
        synchronized(lock) {
            when (state) {
                is DictationState.Idle -> return Result.failure(DictationError("cannot cancel while idle"))
                is DictationState.Held, is DictationState.Failed ->
                    return Result.failure(DictationError("use dismiss() from this state"))
                else -> Unit
            }
        }
        abort()
        return Result.success(Unit)
    }

    fun dismiss(): Result<Unit> = synchronized(lock) {
        if (state !is DictationState.Held && state !is DictationState.Failed) {
            return Result.failure(DictationError("nothing to dismiss"))
        }
        transition(DictationState.Idle)
        Result.success(Unit)
    }

    override fun close() {
        abort()
    }

    // --- internal ---

    private fun abort() {
        releaseMicAndDrain()
        polisher?.cancel()
        synchronized(lock) {
            if (state is DictationState.Idle) return
            transition(DictationState.Idle)
            closeSession()
            zeroBuffer()
        }
    }

    /** Typed failure: closes mic and session, zeroes the buffer. Never joins threads (capture-safe). */
    private fun fail(reason: String) {
        synchronized(lock) {
            if (state is DictationState.Idle || state is DictationState.Held || state is DictationState.Failed) return
            drainStopRequested = true
            drainThread = null
            frameSource.close()
            transition(DictationState.Failed(reason, language))
            closeSession()
            zeroBuffer()
        }
    }

    private fun releaseMicAndDrain() {
        drainStopRequested = true
        val t = drainThread
        drainThread = null
        frameSource.close()
        if (t != null && t !== Thread.currentThread()) t.join(DRAIN_JOIN_MS)
    }

    private fun transition(next: DictationState) {
        state = next
        onStateChange(next)
    }

    private fun closeSession() = synchronized(pushLock) {
        session?.close()
        session = null
    }

    private fun zeroBuffer() = synchronized(bufferLock) {
        buffer.zero()
        drainOut.fill(0f)
    }

    private fun drainLoop() {
        while (!drainStopRequested) {
            val drained = drainOnce()
            if (drained < 0) {
                fail("engine error during push")
                return
            }
            if (drained == 0) {
                try {
                    Thread.sleep(DRAIN_IDLE_MS)
                } catch (e: InterruptedException) {
                    return
                }
            }
        }
    }

    /** Moves one chunk from the buffer into the session; returns samples moved, or -1 on failure. */
    private fun drainOnce(): Int = synchronized(pushLock) {
        val current = state
        if (current !is DictationState.Listening && current !is DictationState.Finalizing) return 0
        val s = session ?: return 0
        val n = synchronized(bufferLock) { buffer.drain(drainOut, drainOut.size) }
        if (n == 0) return 0
        val chunk = drainOut.copyOfRange(0, n)
        val pushed = s.push(chunk)
        chunk.fill(0f)
        if (pushed.isFailure) -1 else n
    }
}
