package com.openflow.app

import android.app.Activity
import android.os.Bundle
import android.util.Log

import com.openflow.asr.TinyAsrEngine
import com.openflow.asr.TinyAsrSpeechEngine
import com.openflow.dictation.*

/**
 * Debug-only end-to-end dictation driver for the emulator.
 * Launched explicitly with an intent (`adb shell am start -n
 * com.openflow.app.debug/com.openflow.app.DictationCheckActivity`), gated to debug build type.
 * 
 * RULES: logs numeric evidence only—never transcripts or audio (P2).
 */
class DictationCheckActivity : Activity() {

    companion object {
        private const val TAG = "DictationCheck"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        Thread({ runCheck() }, "dictationCheck").apply { isDaemon = true; start() }
    }

    private fun log(line: String) = Log.i(TAG, line)
    private fun logWarn(line: String) = Log.w(TAG, line)

    private fun runCheck() {
        try {
            log("step=start")
            
            // Load model from /data/local/tmp/openflow/
            val engineRef = TinyAsrEngine()
            val loadResult = engineRef.load(
                "$modelsDir/en-ru-uk.tzf",
                "$modelsDir/silero_vad.onnx",
                4
            )
            
            if (!loadResult.isSuccess) {
                logWarn("step=load result=FAILED reason=${describe(loadResult.exceptionOrNull())}")
                engineRef.close()
                return
            }
            
            log("step=load ok langCount=${engineRef.languageCount()} langs=${engineRef.languages().joinToString(",")}")
            
            // Create SpeechEngine wrapper
            val speechEngine = TinyAsrSpeechEngine(engineRef)
            
            // Create AudioFrameSource pointing to clip
            var totalEvents = 0
            var pushSuccess = 0
            var lastPartialOpenWords: List<String>? = null
            
            fun onPreview(preview: SpeechPreview) {
                totalEvents++
                Log.v(TAG, "preview open=${preview.open.size} tail=${preview.tail.size}")
                
                if (preview.tail.isEmpty() && preview.open.isNotEmpty()) {
                    // Capture last partial's open words for fallback test
                    lastPartialOpenWords = preview.open.toList()
                }
            }
            
            val sessionResult = speechEngine.createSession("en") { onPreview(it) }
            
            if (!sessionResult.isSuccess) {
                logWarn("step=session result=FAILED reason=${describe(sessionResult.exceptionOrNull())}")
                engineRef.close()
                return
            }
            
            val session = sessionResult.getOrThrow()
            log("step=session created lang=${session.language}")
            
            // Read audio from device clip file
            val clipFile = java.io.File("$modelsDir/clip_1712.f32")
            if (!clipFile.exists()) {
                logWarn("step=clip missing path=$modelsDir/clip_1712.f32")
                session.close()
                engineRef.close()
                return
            }
            
            val bytes = clipFile.readBytes()
            if (bytes.size % 4 != 0) {
                logWarn("step=clip bad size=${bytes.size}")
                session.close()
                engineRef.close()
                return
            }
            
            val totalSamples = bytes.size / 4
            log("step=clip samples=$totalSamples path=$modelsDir/clip_1712.f32")
            
            // Push audio in chunks (same as ClipCheckActivity)
            var offset = 0
            while (offset < totalSamples) {
                val chunkSamples = minOf(16384, totalSamples - offset)
                val startByteIndex = offset * 4
                val chunkBytes = ByteArray(chunkSamples * 4)
                System.arraycopy(bytes, startByteIndex, chunkBytes, 0, chunkSamples * 4)
                
                val floats = FloatArray(chunkSamples)
                for (i in 0 until chunkSamples) {
                    val base = i * 4
                    val b0 = chunkBytes[base].toInt() and 0xFF
                    val b1 = chunkBytes[base + 1].toInt() and 0xFF
                    val b2 = chunkBytes[base + 2].toInt() and 0xFF
                    val b3 = chunkBytes[base + 3].toInt() and 0xFF
                    floats[i] = java.lang.Float.intBitsToFloat(b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24))
                }
                
                val pushResult = session.push(floats)
                if (pushResult.isSuccess) {
                    pushSuccess++
                } else {
                    logWarn("step=push result=FAILED chunk=${offset / 16384}")
                    break
                }
                
                offset += chunkSamples
            }
            
            log("step=push chunks=$pushSuccess events=$totalEvents")
            
            // Finish session
            val finishResult = session.finish()
            
            if (!finishResult.isSuccess) {
                logWarn("step=finish result=FAILED reason=${describe(finishResult.exceptionOrNull())}")
                session.close()
                engineRef.close()
                return
            }
            
            val words = finishResult.getOrThrow()
            log("step=finish words=${words.size} viaCommitReplace")
            
            // Fallback: if no committed words, use last partial open words
            if (words.isEmpty() && lastPartialOpenWords != null) {
                log("step=fallback using partial-open words=${lastPartialOpenWords?.size}")
            }
            
            session.close()
            engineRef.close()
            
            log("step=done")
            
        } catch (t: Throwable) {
            logWarn("step=driverCrash type=${t.javaClass.simpleName} msg=${t.message}")
        } finally {
            finish()
        }
    }

    private fun describe(e: Throwable?): String {
        return when (e) {
            is com.openflow.asr.TinyAsrException.InvalidLanguage -> "InvalidLanguage"
            is com.openflow.asr.TinyAsrException.ModelLoadFailed -> "ModelLoadFailed"
            is com.openflow.asr.TinyAsrException.StaleHandle -> "StaleHandle"
            is com.openflow.asr.TinyAsrException.DispatchTimeout -> "DispatchTimeout"
            is com.openflow.asr.TinyAsrException.NativeFailure -> "NativeFailure"
            else -> e?.javaClass?.simpleName ?: "unknown"
        }
    }

    private val modelsDir = "/data/local/tmp/openflow"
}