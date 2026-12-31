package com.openflow.dictation

/**
 * Result of offering a frame to the buffer. The audio capture path never silently
 * drops audio — overflow is an explicit, typed outcome the caller surfaces.
 */
sealed class OfferResult {
    object Accepted : OfferResult()
    object BufferFull : OfferResult()
}

/**
 * Bounded PCM buffer owned by the dictation controller (ARCHITECTURE: AudioCapture).
 *
 * Audio is 16 kHz mono float, one frame per capture callback (1024 samples = 64 ms).
 * The buffer is bounded to keep memory use predictable on low-end phones. Offers
 * never block; a full buffer returns [OfferResult.BufferFull] so the source can keep
 * capturing the mic and surface a typed error instead of dropping samples silently.
 *
 * [zero] releases every retained sample — the buffer is legally reusable. Callers MUST
 * zero the buffer before the session ends, on every exit path.
 */
class AudioBuffer(val capacitySamples: Int = DEFAULT_CAPACITY_SAMPLES) {

    companion object {
        const val DEFAULT_FRAME_SAMPLES = 1024
        const val DEFAULT_CAPACITY_FRAMES = 64       // 64 frames × 1024 samples × 4 bytes = 256 KB — bounded
        const val DEFAULT_CAPACITY_SAMPLES =
            DEFAULT_CAPACITY_FRAMES * DEFAULT_FRAME_SAMPLES
    }

    private val ring = FloatArray(capacitySamples)
    private var head = 0            // oldest sample index
    private var count = 0

    val bufferedSamples: Int get() = count

    fun offer(pcm: FloatArray): OfferResult {
        if (pcm.isEmpty()) return OfferResult.Accepted
        if (count + pcm.size > capacitySamples) return OfferResult.BufferFull
        for (i in pcm.indices) {
            ring[(head + count + i) % capacitySamples] = pcm[i]
        }
        count += pcm.size
        return OfferResult.Accepted
    }

    /**
     * Drains up to [maxSamples] samples into [out], removing them from the buffer.
     * Returns the number of samples copied. Never throws.
     */
    fun drain(out: FloatArray, maxSamples: Int): Int {
        val n = minOf(maxSamples, count)
        for (i in 0 until n) {
            out[i] = ring[(head + i) % capacitySamples]
        }
        head = (head + n) % capacitySamples
        count -= n
        return n
    }

    /** Drops every retained sample. Idempotent. */
    fun zero() {
        ring.fill(0f)
        head = 0
        count = 0
    }
}
