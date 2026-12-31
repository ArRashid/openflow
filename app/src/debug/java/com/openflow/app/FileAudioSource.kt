package com.openflow.app

import android.util.Log
import com.openflow.dictation.AudioFrameSource
import com.openflow.dictation.OfferResult

/**
 * Debug-only file-based audio source for testing dictation on the emulator.
 * Reads float32 LE samples from a single clip file and plays them at real-time pace.
 * 
 * RULES P1: never logs audio/transcripts; only numeric counts.
 */
class FileAudioSource(
    private val clipPath: String,
    private val onFrameCallback: ((FloatArray) -> OfferResult)? = null
) : AudioFrameSource {

    companion object {
        private const val TAG = "FileAudio"
        private const val FRAME_SIZE_SAMPLES = 1024
        private const val SAMPLE_RATE_HZ = 16_000
        private const val FRAME_INTERVAL_MS = 64L // 1024/16000 * 1000 ≈ 64ms
    }

    override val sampleRate: Int = SAMPLE_RATE_HZ

    @Volatile
    private var playbackThread: Thread? = null

    @Volatile
    private var closedFlag = false

    override fun start(): Result<Unit> {
        Log.i(TAG, "start clip=$clipPath")
        
        val file = java.io.File(clipPath)
        if (!file.exists()) {
            return Result.failure(Exception("clip not found: $clipPath"))
        }
        
        val bytes = try {
            file.readBytes()
        } catch (e: Throwable) {
            Log.w(TAG, "read failed path=$clipPath reason=${e.message}")
            return Result.failure(e)
        }
        
        if (bytes.size % 4 != 0) {
            Log.w(TAG, "bad length bytes=${bytes.size} path=$clipPath")
            return Result.failure(Exception("bad file size: not multiple of 4"))
        }
        
        val sampleCount = bytes.size / 4
        Log.i(TAG, "loaded samples=$sampleCount clip=$clipPath")
        
        // Start playback thread
        playbackThread = Thread({ runPlayback(file) }, "fileAudio").apply { isDaemon = true; start() }
        return Result.success(Unit)
    }

    override fun onFrame(frame: FloatArray): OfferResult {
        if (closedFlag) return OfferResult.BufferFull
        
        // Pass to callback (wired by DictationCheckActivity)
        val result = onFrameCallback?.invoke(frame) ?: OfferResult.Accepted
        Log.v(TAG, "onFrame samples=${frame.size} accepted=${result == OfferResult.Accepted}")
        return result
    }

    override fun close() {
        closedFlag = true
        
        playbackThread?.let { t ->
            try {
                t.interrupt()
                t.join(500) // bounded join
            } catch (e: Throwable) {
                Log.w(TAG, "close error type=${t.javaClass.simpleName}")
            }
        }
        
        playbackThread = null
    }

    private fun runPlayback(file: java.io.File) {
        try {
            val bytes = file.readBytes()
            val totalSamples = bytes.size / 4
            
            var offset = 0
            while (!closedFlag && offset < totalSamples) {
                if (Thread.interrupted()) break
                
                val frameSamples = minOf(FRAME_SIZE_SAMPLES, totalSamples - offset)
                
                // Read float32 LE samples
                val startByteIndex = offset * 4
                val frameBytes = ByteArray(frameSamples * 4)
                System.arraycopy(bytes, startByteIndex, frameBytes, 0, frameSamples * 4)
                
                val floats = FloatArray(frameSamples)
                for (i in 0 until frameSamples) {
                    val base = i * 4
                    val b0 = frameBytes[base].toInt() and 0xFF
                    val b1 = frameBytes[base + 1].toInt() and 0xFF
                    val b2 = frameBytes[base + 2].toInt() and 0xFF
                    val b3 = frameBytes[base + 3].toInt() and 0xFF
                    floats[i] = java.lang.Float.intBitsToFloat(b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24))
                }
                
                // Deliver frame via callback
                if (onFrameCallback != null && !closedFlag) {
                    onFrameCallback.invoke(floats)
                }
                
                offset += frameSamples
                
                // Real-time pacing: sleep to avoid buffering too fast
                try {
                    Thread.sleep(FRAME_INTERVAL_MS)
                } catch (e: InterruptedException) {
                    Log.i(TAG, "playback interrupted")
                    break
                }
            }
            
            Log.i(TAG, "playback complete framesPlayed=${offset / FRAME_SIZE_SAMPLES} closed=$closedFlag")
            
        } catch (t: Throwable) {
            Log.w(TAG, "playback error type=${t.javaClass.simpleName} msg=${t.message}")
        }
    }
}