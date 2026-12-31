package com.openflow.asr

/**
 * Typed errors raised by the TinyAsr engine/session lifecycle and the JNI boundary.
 * These are thrown by `TinyAsrEngine.load()` / `createSession()` as exceptions in the
 * `Result.failure` slot, and thrown directly from operations on already-closed
 * sessions, so callers never see raw NPEs or opaque IllegalStateExceptions.
 */
sealed class TinyAsrException(message: String) : Exception(message) {

    /** version != 10 (N4). */
    class InvalidVersion(actual: Int, expected: Int = 10) :
        TinyAsrException("tinyasr version mismatch: expected $expected, got $actual")

    /** Wrong language code, wrong kind, blank. */
    class InvalidLanguage(reason: String) : TinyAsrException("invalid language: $reason")

    /** Model load failed (corrupt file, missing file, VAD mismatch). */
    class ModelLoadFailed(reason: String) : TinyAsrException("model load failed: $reason")

    /** Sessions were not closed before the models were freed, or the session was freed twice. */
    class StaleHandle(reason: String) : TinyAsrException("stale native handle: $reason")

    /** A JNI call timed out. */
    class DispatchTimeout(message: String) : TinyAsrException(message)

    /** A JNI-side failure with no reason text. */
    class NativeFailure(message: String) : TinyAsrException(message)
}
