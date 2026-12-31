package com.openflow.dictation

/**
 * One owner per instance. Surfaces observe the state and send intents as method calls.
 *
 * Audio-capture thread contract (per ARCHITECTURE):
 *  - `onFrame` is called from the source thread; it does bounded synchronous work and
 *    never joins threads — overflow returns instead of holding the caller.
 *  - If the bounded buffer is full the controller fails the session with a typed
 *    reason instead of silently dropping samples (never silent).
 *
 * Every exit path closes the source and zeroes the buffer — no audio leaves the device (P1).
 *
 * Threads: an internal drain thread polls the buffer continuously. [stop], [cancel]
 * and [close] tear down mic and drain OUTSIDE the lock so the drain thread can exit
 * with a bounded join; the capture path (onFrame) only sets the stop flag and never joins.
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
        const val DIAL_JOIN_MS = 500L
    }

    private val lock = Any()
    private val buffer = AudioBuffer()
    private val drainOut = FloatArray(AudioBuffer.DEFAULT_FRAME_SAMPLES * 4)

    @Volatile
    private var state: DictationState = DictationState.Idle
    private var session: SpeechSession? = null
    private var language: String = ""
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

        val micResult = frameSource.start()
        if (micResult.isFailure) {
            engineSession.close()
            zeroBuffer()
            val reason = micResult.exceptionOrNull()?.message ?: "microphone could not open"
            transition(DictationState.Failed(reason, language))
            return Result.failure(DictationError(reason))
        }

        session = engineSession
        this.language = language
        drainStopRequested = false
        if (!drainSync) drainThread = Thread({ drainLoop() }, "openflow-drain").apply { isDaemon = true; start() }
        transition(DictationState.Listening(language, targetFieldId))
        Result.success(Unit)
    }

    fun onFrame(frame: FloatArray): OfferResult = synchronized(lock) {
        if (state !is DictationState.Listening) return OfferResult.BufferFull
        when (buffer.offer(frame)) {
            OfferResult.Accepted -> {
                if (drainSync) {
                    val drained = drainOnce()
                    if (drained < 0) {
                        enterFailed("engine error during push")
                        return OfferResult.BufferFull
                    }
                }
                OfferResult.Accepted
            }
            OfferResult.BufferFull -> {
                enterFailed("overflow: engine too slow")
                OfferResult.BufferFull
            }
        }
    }

    fun stop(): Result<Unit> {
        // Phase A: claim the session inside the lock, transition to Finalizing.
        val listening = synchronized(lock) {
            if (state !is DictationState.Listening) {
                return Result.failure(DictationError("stop while not listening"))
            }
            val l = state as DictationState.Listening
            transition(DictationState.Finalizing(l.language, l.targetFieldId))
            l
        }

        // Phase B: release mic + drain OUTSIDE the lock so the drain thread exits fast.
        releaseMicAndDrain()

        // Phase C: claim the lock again — final drain, finish, pipeline, sink.
        return synchronized(lock) {
            val drained = drainOnce()
            if (drained < 0) {
                enterFailed("engine error during shutdown")
                return Result.failure(DictationError("engine error during shutdown"))
            }

            zeroBuffer()

            val words = session?.finish()?.getOrNull()
            if (words == null) {
                enterFailed("engine error during finish")
                return Result.failure(DictationError("engine error during finish"))
            }

            if (words.isEmpty()) {
                closeSession()
                transition(DictationState.Idle)
                return Result.success(Unit)
            }

            val rawText = words.joinToString(" ")
            transition(DictationState.Processing(listening.language, listening.targetFieldId, rawText))

            val cleaned = pipeline.clean(rawText).getOrNull() ?: rawText
            val polished = polisher?.polish(cleaned)?.getOrNull() ?: cleaned
            val finalText = if (polished.isBlank()) cleaned else polished

            transition(DictationState.Inserting(listening.language, listening.targetFieldId, finalText))
            val sinkResult = sink.insert(finalText, listening.targetFieldId)
            closeSession()

            when (sinkResult) {
                is SinkResult.Inserted -> {
                    transition(DictationState.Idle)
                    Result.success(Unit)
                }
                is SinkResult.Held -> {
                    transition(DictationState.Held(sinkResult.text, listening.targetFieldId))
                    Result.success(Unit)
                }
                else -> {
                    transition(DictationState.Failed(
                        (sinkResult as? SinkResult.Failed)?.reason ?: "unknown sink result",
                        listening.language))
                    Result.failure(DictationError("insert failed"))
                }
            }
        }
    }

    fun cancel(): Result<Unit> {
        // Phase A: validate + claim inside the lock.
        val current = synchronized(lock) {
            if (state is DictationState.Idle) {
                return Result.failure(DictationError("cannot cancel while idle"))
            }
            if (state is DictationState.Held || state is DictationState.Failed) {
                return Result.failure(DictationError("use dismiss() from this state"))
            }
            state
        }

        // Phase B: teardown outside the lock so the drain thread exits cleanly.
        releaseMicAndDrain()

        return synchronized(lock) {
            closeSession()
            zeroBuffer()
            transition(DictationState.Idle)
            Result.success(Unit)
        }
    }

    fun dismiss(): Result<Unit> = synchronized(lock) {
        val current = state
        if (current is DictationState.Held) transition(DictationState.Idle)
        else if (current is DictationState.Failed) transition(DictationState.Idle)
        else return Result.failure(DictationError("nothing to dismiss"))
        return Result.success(Unit)
    }

    override fun close() {
        releaseMicAndDrain()
        synchronized(lock) {
            if (state is DictationState.Idle) return
            closeSession()
            zeroBuffer()
            transition(DictationState.Idle)
        }
    }

    // --- internal ---

    /**
     * Records a typed failure: stops the drain, closes the mic and the session, zeroes the
     * buffer, transitions to [DictationState.Failed]. Never joins threads (capture-safe).
     */
    private fun enterFailed(reason: String) {
        if (state is DictationState.Held || state is DictationState.Failed) return
        releaseMic()
        closeSession()
        zeroBuffer()
        transition(DictationState.Failed(reason, language))
    }

    /** Non-joining mic teardown used by capture-thread paths. */
    private fun releaseMic() {
        drainStopRequested = true
        val t = drainThread
        drainThread = null
        t?.interrupt()
        frameSource.close()
    }

    /** Mic teardown with bounded join — used by stop/cancel/close (non-capture threads). */
    private fun releaseMicAndDrain() {
        drainStopRequested = true
        val t = drainThread
        drainThread = null
        t?.interrupt()
        t?.join(DIAL_JOIN_MS)
        frameSource.close()
    }

    private fun transition(next: DictationState) {
        state = next
        onStateChange(next)
    }

    private fun closeSession() {
        session?.close()
        session = null
    }

    private fun zeroBuffer() = buffer.zero()

    private fun drainLoop() {
        while (!drainStopRequested && !Thread.currentThread().isInterrupted) {
            val drained = drainOnce()
            if (drained < 0) {
                val current = state
                if (current is DictationState.Listening || current is DictationState.Finalizing) {
                    enterFailed("engine error during push")
                }
                return
            }
            Thread.sleep(5)
        }
    }

    /** Drains the bounded buffer and pushes to the session; -1 on failure. */
    private fun drainOnce(): Int {
        synchronized(lock) {
            if (state !is DictationState.Listening && state !is DictationState.Finalizing) return 0
            val n = buffer.drain(drainOut, drainOut.size)
            if (n == 0) return 0
            val s = session ?: return 0
            val pushed = s.push(drainOut.copyOfRange(0, n))
            if (pushed.isFailure) return -1
            return n
        }
    }
}
