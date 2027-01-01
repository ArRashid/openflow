package com.openflow.app

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView

import com.openflow.asr.TinyAsrEngine
import com.openflow.asr.TinyAsrSpeechEngine
import com.openflow.dictation.*

import java.io.File

/**
 * Debug-only end-to-end dictation driver for the emulator.
 * Launched explicitly with an intent (`adb shell am start -n
 * com.openflow.app.debug/com.openflow.app.DictationCheckActivity`), gated to debug build type.
 *
 * Every step and the numeric result are shown on screen (this activity used to run
 * silently and finish itself, which read as "not working"); logs stay numeric-only —
 * never transcripts or audio (P2). Models resolve from the downloader's directory
 * (`filesDir/models`) first, then the adb-pushed debug harness dir; the clip stays
 * device-only (never committed), so a missing clip reports the exact adb push hint.
 */
class DictationCheckActivity : Activity() {

    companion object {
        private const val TAG = "DictationCheck"
        private const val DEBUG_MODELS_DIR = "/data/local/tmp/openflow"
    }

    private lateinit var panel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        panel = TextView(this).apply {
            setTextIsSelectable(true)
            setPadding(48, 48, 48, 48)
            textSize = 15f
        }
        scroll.addView(panel)
        setContentView(scroll)
        ui("Dictation test (debug harness)")

        Thread({ runCheck() }, "dictationCheck").apply { isDaemon = true; start() }
    }

    private fun log(line: String) {
        Log.i(TAG, line)
        ui(line)
    }

    private fun logWarn(line: String) {
        Log.w(TAG, line)
        ui("FAILED — $line")
    }

    private fun ui(line: String) = runOnUiThread { panel.append("$line\n") }

    /** Downloader-installed models first; adb-pushed harness dir as fallback. */
    private fun resolveModels(): Pair<File, File>? {
        val downloaded = File(filesDir, "models")
        for (dir in listOf(downloaded, File(DEBUG_MODELS_DIR))) {
            val tzf = File(dir, "en-ru-uk.tzf")
            val vad = File(dir, "silero_vad.onnx")
            if (tzf.exists() && vad.exists()) return tzf to vad
        }
        return null
    }

    private fun runCheck() {
        try {
            log("step=start")

            val models = resolveModels()
            if (models == null) {
                logWarn("models not found — download packs first (or push en-ru-uk.tzf + silero_vad.onnx to $DEBUG_MODELS_DIR)")
                return
            }
            val (tzfFile, vadFile) = models
            log("models source=${tzfFile.parent}")

            // Load model
            val engineRef = TinyAsrEngine()
            val loadResult = engineRef.load(tzfFile.path, vadFile.path, 4)

            if (!loadResult.isSuccess) {
                logWarn("step=load reason=${describe(loadResult.exceptionOrNull())}")
                engineRef.close()
                return
            }

            log("step=load ok langCount=${engineRef.languageCount()} langs=${engineRef.languages().joinToString(",")}")

            // Create SpeechEngine wrapper
            val speechEngine = TinyAsrSpeechEngine(engineRef)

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
                logWarn("step=session reason=${describe(sessionResult.exceptionOrNull())}")
                engineRef.close()
                return
            }

            val session = sessionResult.getOrThrow()
            log("step=session created lang=${session.language}")

            // Read audio from the device-only clip (never committed; P2)
            val clipFile = File(DEBUG_MODELS_DIR, "clip_1712.f32")
            if (!clipFile.exists()) {
                logWarn("clip missing — adb push it to $DEBUG_MODELS_DIR/clip_1712.f32 (device-only test data)")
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
            log("step=clip samples=$totalSamples")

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
                    logWarn("step=push FAILED chunk=${offset / 16384}")
                    break
                }

                offset += chunkSamples
            }

            log("step=push chunks=$pushSuccess events=$totalEvents")

            // Finish session
            val finishResult = session.finish()

            if (!finishResult.isSuccess) {
                logWarn("step=finish reason=${describe(finishResult.exceptionOrNull())}")
                session.close()
                engineRef.close()
                return
            }

            val words = finishResult.getOrThrow()
            log("step=finish words=${words.size} viaCommitReplace")

            // Fallback: if no committed words, use last partial open words
            if (words.isEmpty() && lastPartialOpenWords != null) {
                log("step=fallback partial-open words=${lastPartialOpenWords?.size}")
            }

            session.close()
            engineRef.close()

            log(if (words.isNotEmpty()) "DONE — speech-to-text works (${words.size} words recognized)" else "DONE — no words recognized")

        } catch (t: Throwable) {
            logWarn("step=driverCrash type=${t.javaClass.simpleName}")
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
}