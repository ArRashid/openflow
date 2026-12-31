package com.openflow.dictation

/**
 * Live audio frames. This is the only audio-source contract the controller knows; the
 * production adapter is AudioCapture (Android AudioRecord), and tests inject a fake.
 *
 * AUDIO-SLOSS NO-NOISE GUIDE: this object happily reports [OfferResult.BufferFull]
 * when the bounded buffer is full. The source must never block the capture thread and
 * never drop samples — overflow is surfaced to the user as a typed failure, never
 * swallowed (ARCHITECTURE: AudioCapture never waits for inference).
 */
interface AudioFrameSource : AutoCloseable {
    val sampleRate: Int

    /** Opens the microphone or file. On success frames will start arriving. */
    fun start(): Result<Unit>

    /**
     * Called once per captured frame from the source thread (never the controller thread).
     * MUST NOT block or throw.
     */
    fun onFrame(frame: FloatArray): OfferResult

    /** Closes the source (releases the mic). Idempotent. */
    override fun close()
}
