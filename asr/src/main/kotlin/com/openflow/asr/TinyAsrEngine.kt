package com.openflow.asr

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Owns the native models handle + the dedicated inference thread.
 *
 * Contract (RULES):
 * - N4: version 10 checked at startup before any model is loaded — a mismatch throws.
 * - N5: every session/model/push/finish/free call runs on the single dedicated inference thread.
 * - N9: sessions are freed before the models are freed — engine.close() enforces that.
 * - N10: shimSetThreads is called once, right after load(), before any session exists.
 * - N6: exactly one language code — never null/empty/a list (checked in createSession).
 * - P2: no transcripts are logged; errors are exact reasons.
 *
 * Thread semantics: every blocking operation waits the duration of the call on the
 * calling thread; the calling thread never blocks the inference thread.
 *
 * Models are NOT thread-safe to share. The engine owns the only mutable handle, so
 * shared access is bounded to the inference thread; session objects are not to be
 * shared across threads without synchronization.
 */
class TinyAsrEngine : AutoCloseable {

    companion object {
        const val REQUIRED_VERSION = 10
        const val LOAD_TIMEOUT_MS = 5 * 60 * 1000L
        const val SESSION_TIMEOUT_MS = 3 * 60 * 1000L
        const val PUSH_TIMEOUT_MS = 30 * 1000L
        const val FINISH_TIMEOUT_MS = 30 * 1000L
        const val CLOSE_TIMEOUT_MS = 15 * 1000L
        const val THREAD_NAME = "tinyAsrInference"
        const val DEFAULT_THREADS_HINT = 4
    }

    // checked at startup (N4), before any public method can run
    private val version: Int = TinyAsrNative.shimVersion()

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, THREAD_NAME).apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY
        }
    }

    // set synchronously by the load() caller; read from any thread for close/init checks
    @Volatile private var models: Long = 0L
    @Volatile private var threadsHint = DEFAULT_THREADS_HINT
    @Volatile private var closed = false

    // sessions the engine owns; closed by engine.close() before models
    private val trackedSessions = java.util.Collections.synchronizedSet(mutableSetOf<TinyAsrSession>())

    init {
        check(version == REQUIRED_VERSION) {
            "tinyasr API version mismatch: required $REQUIRED_VERSION, got $version"
        }
    }

    val versionInt: Int get() = version

    fun isLoaded(): Boolean = models != 0L && !closed

    /** The list of language codes this model supports (valid while loaded). */
    fun languages(): List<String> {
        val m = models
        if (m == 0L || closed) return emptyList()
        val n = TinyAsrNative.shimLangCount(m)
        return (0 until n).map { i ->
            String(TinyAsrNative.shimLang(m, i), Charsets.UTF_8)
        }
    }

    fun languageCount(): Int = if (models != 0L && !closed) TinyAsrNative.shimLangCount(models) else 0

    fun languageAt(index: Int): String {
        val m = models
        if (m == 0L || closed) throw TinyAsrException.StaleHandle("models not loaded")
        if (index < 0 || index >= TinyAsrNative.shimLangCount(m))
            throw TinyAsrException.StaleHandle("language index $index out of range")
        return String(TinyAsrNative.shimLang(m, index), Charsets.UTF_8)
    }

    // ---- Model lifecycle ----

    fun load(asrPath: String, vadPath: String, threadsHintHint: Int = DEFAULT_THREADS_HINT, timeoutMs: Long = LOAD_TIMEOUT_MS): Result<Unit> =
        runCatching {
            if (closed) throw TinyAsrException.StaleHandle("engine closed")
            val h = dispatchOrThrow(timeoutMs, "load") {
                val modelHandle = TinyAsrNative.shimLoadFile(asrPath, vadPath)
                if (modelHandle == 0L) {
                    val err = String(TinyAsrNative.shimLoadError(), Charsets.UTF_8)
                    throw TinyAsrException.ModelLoadFailed(err)
                }
                threadsHint = threadsHintHint
                TinyAsrNative.shimSetThreads(modelHandle, threadsHintHint)
                modelHandle
            }
            if (models != 0L) throw TinyAsrException.StaleHandle("another load in progress")
            models = h
            Unit
        }

    // ---- Sessions ----

    fun createSession(lang: String, timeoutMs: Long = SESSION_TIMEOUT_MS): Result<TinyAsrSession> = runCatching {
        checkClosed("createSession")
        if (models == 0L) throw TinyAsrException.StaleHandle("models not loaded")
        if (lang.isBlank()) throw TinyAsrException.InvalidLanguage("blank language code")
        if (lang.contains(',') || lang.contains(';') || lang.contains(' '))
            throw TinyAsrException.InvalidLanguage("expected one language code, got: $lang")
        val langBytes = lang.toByteArray(Charsets.UTF_8)
        val h = dispatchOrThrow(timeoutMs, "createSession") {
            val session = TinyAsrNative.shimSessionNew(models, langBytes)
            if (session == 0L) {
                val err = String(TinyAsrNative.shimSessionError(), Charsets.UTF_8)
                throw TinyAsrException.ModelLoadFailed("session creation failed: $err")
            }
            session
        }
        val session = TinyAsrSession(this, lang, h)
        trackedSessions.add(session)
        session
    }

    internal fun untrackSession(session: TinyAsrSession) {
        trackedSessions.remove(session)
    }

    internal fun dispatchPush(h: Long, pcm: FloatArray, timeoutMs: Long): List<TinyAsrEvent> =
        dispatchOrThrow(timeoutMs, "push") {
            TinyAsrParser.parse(String(TinyAsrNative.shimSessionPush(h, pcm), Charsets.UTF_8))
                .getOrElse { e -> throw TinyAsrException.NativeFailure("push JSON parse failed: ${e.message}") }
        }

    internal fun dispatchFinish(h: Long, timeoutMs: Long): List<TinyAsrEvent> =
        dispatchOrThrow(timeoutMs, "finish") {
            TinyAsrParser.parse(String(TinyAsrNative.shimSessionFinish(h), Charsets.UTF_8))
                .getOrElse { e -> throw TinyAsrException.NativeFailure("finish JSON parse failed: ${e.message}") }
        }

    internal fun dispatchLang(h: Long): String =
        dispatchOrThrow(10_000L, "lang") {
            String(TinyAsrNative.shimSessionLang(h), Charsets.UTF_8)
        }

    internal fun dispatchFree(h: Long) {
        dispatchOrThrow(15_000L, "free") {
            TinyAsrNative.shimSessionFree(h)
        }
    }

    // ---- Lifecycle ----

    override fun close() {
        if (closed) return
        closed = true
        // 1. sessions first — N9
        val toClose = trackedSessions.toList()
        trackedSessions.clear()
        for (session in toClose) session.close()
        // 2. free models
        if (models != 0L) {
            val m = models
            models = 0L
            // N5: free on the inference thread, behind any call still queued there.
            dispatchOrThrow(CLOSE_TIMEOUT_MS, "free models") { TinyAsrNative.shimFree(m) }
        }
        // 3. shutdown the inference thread
        try { executor.shutdownNow() } catch (e: Throwable) { /* swallowed */ }
        try { executor.awaitTermination(CLOSE_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS) } catch (e: Throwable) { /* swallowed */ }
    }

    // ---- helpers ----

    private fun checkClosed(op: String) {
        if (closed) throw TinyAsrException.StaleHandle("engine closed (" + op + ")")
    }

    private fun <T> dispatchOrThrow(timeoutMs: Long, op: String, block: () -> T): T {
        val future = executor.submit<T> { block() }
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            throw TinyAsrException.DispatchTimeout("$op timed out after ${timeoutMs}ms")
        } catch (e: Throwable) {
            val cause = e.cause ?: e
            if (cause is TinyAsrException) throw cause
            throw TinyAsrException.NativeFailure("$op failed: ${cause.message}")
        }
    }
}
