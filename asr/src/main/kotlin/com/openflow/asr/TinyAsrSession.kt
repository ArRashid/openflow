package com.openflow.asr

/**
 * One recognition session bound to a native session handle.
 *
 * N9: sessions are freed before the models are freed — the engine closes sessions first.
 * N6: one language code per session — the engine enforces one code; this object only reads it.
 * N7: returned JSON is a fresh array per call — copy, never share.
 * N8: never log transcripts — P2.
 *
 * push()/finish() after close() are no-op typed failures. close() is idempotent.
 * Session objects are not to be shared across threads without external synchronization.
 */
class TinyAsrSession internal constructor(
    private val engine: TinyAsrEngine,
    language: String,
    nativeHandle: Long,
) : AutoCloseable {

    /** The language code this session was created for — never null/empty (N6). */
    val language: String = language

    /** Native handle (0 when freed). */
    @Volatile private var nativeHandle: Long = nativeHandle

    @Volatile private var closedFlag = nativeHandle == 0L

    /** True while the native session is live and not closed. */
    fun isLive(): Boolean = nativeHandle != 0L

    fun push(pcm: FloatArray, timeoutMs: Long = 30_000L): Result<List<TinyAsrEvent>> = runCatching {
        checkLive()
        engine.dispatchPush(nativeHandle, pcm, timeoutMs)
    }

    fun finish(timeoutMs: Long = 30_000L): Result<List<TinyAsrEvent>> = runCatching {
        checkLive()
        engine.dispatchFinish(nativeHandle, timeoutMs)
    }

    fun lang(): Result<String> = runCatching {
        checkLive()
        engine.dispatchLang(nativeHandle)
    }

    /**
     * Free the native session. Idempotent. Safe to call after finish — the Rust side
     * is legal to free a finish-used session.
     */
    override fun close() {
        if (closedFlag) return
        closedFlag = true
        val h = nativeHandle
        nativeHandle = 0L
        engine.untrackSession(this)
        if (h != 0L) {
            try {
                engine.dispatchFree(h)
            } catch (e: Throwable) {
                // session handle already freed or free failed — do not mask user error
            }
        }
    }

    private fun checkLive() {
        if (closedFlag) throw TinyAsrException.StaleHandle("session closed")
        if (nativeHandle == 0L) throw TinyAsrException.StaleHandle("session handle is 0")
    }
}
