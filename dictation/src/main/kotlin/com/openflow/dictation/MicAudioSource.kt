package com.openflow.dictation

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * Microphone capture: 16 kHz mono, delivered as floats in [-1, 1].
 *
 * The caller must hold RECORD_AUDIO and open it only on a user action (P11). Single use:
 * one instance per dictation session.
 */
class MicAudioSource(
    private val deliver: (FloatArray) -> Unit,
    private val onError: (String) -> Unit,
) : AudioFrameSource {

    override val sampleRate: Int = SAMPLE_RATE

    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile
    private var running = false

    @SuppressLint("MissingPermission") // checked by the caller before a session is created
    override fun start(): Result<Unit> = runCatching {
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minBytes > 0) { "microphone does not support 16 kHz" }
        val audio = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBytes, SAMPLE_RATE * 2), // one second of slack
        )
        try {
            check(audio.state == AudioRecord.STATE_INITIALIZED) { "microphone is not available" }
            audio.startRecording()
            check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "microphone is in use" }
        } catch (e: Exception) {
            audio.release()
            throw e
        }
        record = audio
        running = true
        thread = Thread({ capture(audio) }, "openflow-capture").apply { start() }
    }

    private fun capture(audio: AudioRecord) {
        val shorts = ShortArray(AudioBuffer.DEFAULT_FRAME_SAMPLES)
        try {
            while (running) {
                val read = audio.read(shorts, 0, shorts.size)
                if (read < 0) {
                    if (running) onError("microphone stopped ($read)")
                    break
                }
                if (read > 0) deliver(FloatArray(read) { shorts[it] / 32768f })
            }
        } finally {
            shorts.fill(0)
            // Released here so read() can never race release().
            audio.release()
        }
    }

    override fun onFrame(frame: FloatArray): OfferResult {
        deliver(frame)
        return OfferResult.Accepted
    }

    override fun close() {
        running = false
        val audio = record ?: return
        record = null
        runCatching { audio.stop() }
        val t = thread
        thread = null
        if (t != null && t !== Thread.currentThread()) t.join(500)
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
    }
}
