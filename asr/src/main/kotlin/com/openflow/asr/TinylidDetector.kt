package com.openflow.asr

import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Language detection over tinylid (Phase 5.1): loads `tinylid.bin` plus the shared
 * Silero VAD once, then detects among caller-supplied candidates over 16 kHz mono
 * float PCM. Mirrors [TinyAsrEngine]'s lifecycle: one dedicated inference thread,
 * handle 0 = failure, close() frees the model on that thread.
 *
 * Detection is optional and never changes dictation flow by itself; callers pair
 * [detect] with [DetectionPolicy] so low-confidence results fall back to the
 * user's default language.
 */
data class Detection(val lang: String, val p: Float)

class TinylidDetector : AutoCloseable {

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val LOAD_TIMEOUT_MS = 5 * 60 * 1000L
        const val DETECT_TIMEOUT_MS = 30 * 1000L
        const val THREAD_NAME = "tinylidDetection"
    }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, THREAD_NAME).apply { isDaemon = true }
    }

    @Volatile private var model: Long = 0L
    @Volatile private var closed = false

    fun isLoaded(): Boolean = model != 0L && !closed

    /** Loads tinylid + VAD from files; bytes are copied by tinylid_load. */
    fun load(lidPath: String, vadPath: String, timeoutMs: Long = LOAD_TIMEOUT_MS): Result<Unit> =
        runCatching {
            if (closed) throw IllegalStateException("detector closed")
            dispatch(timeoutMs, "load") {
                val h = TinyAsrNative.shimLidLoad(File(lidPath).readBytes())
                if (h == 0L) throw IllegalStateException("tinylid load failed")
                if (TinyAsrNative.shimLidSetVad(h, File(vadPath).readBytes()) != 0) {
                    TinyAsrNative.shimLidFree(h)
                    throw IllegalStateException("tinylid VAD setup failed")
                }
                if (model != 0L) throw IllegalStateException("another load in progress")
                model = h
            }
        }

    /**
     * Detects among [candidates] (non-empty). Returns null when there is no
     * speech or no candidate is known; callers fall back via [DetectionPolicy].
     */
    fun detect(pcm: FloatArray, candidates: List<String>, timeoutMs: Long = DETECT_TIMEOUT_MS): Result<Detection?> =
        runCatching {
            if (closed || model == 0L) throw IllegalStateException("detector not loaded")
            if (pcm.isEmpty()) throw IllegalArgumentException("empty audio")
            if (candidates.isEmpty()) throw IllegalArgumentException("no candidates")
            dispatch(timeoutMs, "detect") {
                val json = String(
                    TinyAsrNative.shimLidDetect(model, pcm, SAMPLE_RATE_HZ,
                        candidates.joinToString(",").toByteArray(Charsets.UTF_8)),
                    Charsets.UTF_8
                )
                parseDetection(json)
            }
        }

    override fun close() {
        if (closed) return
        closed = true
        if (model != 0L) {
            val m = model
            model = 0L
            dispatch(15_000L, "free") { TinyAsrNative.shimLidFree(m) }
        }
    }

    private fun <T> dispatch(timeoutMs: Long, what: String, block: () -> T): T {
        val future = executor.submit(block)
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            throw IllegalStateException("$what timed out after ${timeoutMs}ms")
        }
    }

    /** Minimal parse of `{"lang":"en","p":0.92}`; empty input → no detection. */
    internal fun parseDetection(json: String): Detection? {
        if (json.isBlank()) return null
        val lang = json.substringAfter("\"lang\":\"").substringBefore("\"")
        if (lang.isBlank() || json.contains("\"lang\":\"\"")) return null
        val p = json.substringAfter("\"p\":").substringBefore("}").trim().toFloatOrNull() ?: return null
        return Detection(lang, p)
    }
}

/**
 * Pure decision: trust a detection only when it names a language the user can
 * actually use and its confidence clears [threshold]; otherwise fall back to the
 * user's default language. Never throws; blank/unknown input falls back.
 */
object DetectionPolicy {

    const val DEFAULT_THRESHOLD = 0.6f

    fun choose(
        detection: Detection?,
        candidates: List<String>,
        defaultLanguage: String,
        threshold: Float = DEFAULT_THRESHOLD
    ): String {
        if (detection == null) return defaultLanguage
        if (detection.p < threshold) return defaultLanguage
        return if (detection.lang in candidates) detection.lang else defaultLanguage
    }
}
