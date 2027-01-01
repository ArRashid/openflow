package com.openflow.asr

/**
 * JNI bridge to libopenflow_asr.so (TinyASR over the vendored libtinyasr.a).
 *
 * Kotlin external method in an `object` — lowered to an instance native method
 * on the singleton class; JNI name = `Java_com_openflow_asr_TinyAsrNative_<method>`
 * with signature `(JNIEnv*, jobject thiz, …)`. Never transliterate transcripts into
 * logs — P2.
 *
 * JNI calls block on the caller's thread; all calls from `TinyAsrEngine` run on the
 * dedicated inference thread. Treat 0 handles as failure, and never call a JNI
 * method with a handle whose session/model has been freed.
 */
object TinyAsrNative {
    init {
        System.loadLibrary("openflow_asr")
    }

    // version() — required 10, checked by the engine at startup
    external fun shimVersion(): Int

    // returns a jlong handle (0 on failure); error string read via shimLoadError()
    external fun shimLoadFile(asrPath: String, vadPath: String): Long

    // error string for the failing load (always: read after any load failure)
    external fun shimLoadError(): ByteArray

    // threadsHint must be set once before sessions run (N10) — no sessions running
    external fun shimSetThreads(models: Long, threads: Int)

    // number of supported languages; valid while models loaded
    external fun shimLangCount(models: Long): Int

    // language code by index — valid while models loaded
    external fun shimLang(models: Long, index: Int): ByteArray

    // new session bound to one language; lang as UTF-8 ByteArray (never NewStringUTF);
    // returns 0 — error read via shimSessionError — on failure
    external fun shimSessionNew(models: Long, lang: ByteArray): Long

    // error string for the failing session creation
    external fun shimSessionError(): ByteArray

    // push PCM samples; returns UTF-8 JSON (copied on the JNI side) — never log
    external fun shimSessionPush(session: Long, pcm: FloatArray): ByteArray

    // finalize and return final UTF-8 JSON (after finish the session is consumed)
    external fun shimSessionFinish(session: Long): ByteArray

    // language of a live session (valid while models loaded)
    external fun shimSessionLang(session: Long): ByteArray

    // free a session handle — caller must pass a live handle; session object
    // close() reads no JNI on closed sessions
    external fun shimSessionFree(session: Long)

    // free the models handle — only after all sessions are freed
    external fun shimFree(models: Long)

    // ---------- tinylid (language detection) ----------
    // Load from in-memory bytes (tinylid_load copies them); 0 on failure.
    external fun shimLidLoad(bytes: ByteArray): Long

    // Set the shared Silero VAD bytes on a loaded tinylid model; 0 ok, -1 error.
    external fun shimLidSetVad(model: Long, vadBytes: ByteArray): Int

    // Detect among comma-separated candidates over 16 kHz mono float PCM.
    // Returns UTF-8 JSON {"lang":..., "p":...}, or an empty array when there is
    // no speech / no candidate is known.
    external fun shimLidDetect(model: Long, pcm: FloatArray, sampleRate: Int, candidates: ByteArray): ByteArray

    // Free a tinylid model handle.
    external fun shimLidFree(model: Long)
}
