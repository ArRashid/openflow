package com.openflow.app

import android.Manifest
import android.app.Activity
import android.media.AudioRecord
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

import com.openflow.asr.TinyAsrEngine
import com.openflow.asr.TinyAsrSpeechEngine
import com.openflow.dictation.*

import java.io.File

/**
 * Debug-only dictation driver for phone/emulator testing.
 * Launched explicitly with an intent (`adb shell am start -n
 * io.github.arrashid.openflow.debug/com.openflow.app.DictationCheckActivity`), gated to debug build type.
 *
 * Two user-triggered tests, both using the same loaded engine:
 *  - clip: float32 LE samples from a device-only file (never committed, P2);
 *  - voice: live microphone via [AudioRecord], opened only on a tap (P11).
 * Every step and the numeric result are shown on screen; logs stay numeric-only —
 * never transcripts or audio (P2). Models resolve from the downloader's directory
 * (`noBackupFilesDir/models`) first, then the adb-pushed debug harness dir; the clip is
 * looked for next to the models that loaded before falling back to that dir.
 * `adb shell am start ... -e auto clip` runs the clip test without a tap.
 */
class DictationCheckActivity : Activity() {

    companion object {
        private const val TAG = "DictationCheck"
        private const val DEBUG_MODELS_DIR = "/data/local/tmp/openflow"
        private const val PERMISSION_REQUEST = 1
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 1024
    }

    private lateinit var panel: TextView
    private lateinit var clipButton: Button
    private lateinit var recordButton: Button
    private lateinit var stopButton: Button

    private var engineRef: TinyAsrEngine? = null
    private var speechEngine: TinyAsrSpeechEngine? = null
    private var busy = false
    private var recording = false
    private var recordThread: Thread? = null
    private var recordSession: SpeechSession? = null
    private var recordAudio: AudioRecord? = null
    private var recordStartedMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        panel = TextView(this).apply {
            setTextIsSelectable(true)
            textSize = 15f
        }
        root.addView(ScrollView(this).apply { addView(panel) })
        clipButton = Button(this).apply {
            text = "Test with clip"
            isEnabled = false
            setOnClickListener { runClipCheck() }
        }
        recordButton = Button(this).apply {
            text = "Record my voice"
            isEnabled = false
            setOnClickListener { startRecording() }
        }
        stopButton = Button(this).apply {
            text = "Stop recording"
            isEnabled = false
            setOnClickListener { stopRecording() }
        }
        root.addView(clipButton)
        root.addView(recordButton)
        root.addView(stopButton)
        setContentView(root)
        ui("Dictation test (debug harness) — load model first, then tap a test")

        Thread({ loadEngine(autoClip = intent?.getStringExtra("auto") == "clip") }, "dictationLoad").apply {
            isDaemon = true
            start()
        }
    }

    override fun onDestroy() {
        stopRecording()
        recordSession?.close()
        speechEngine?.close()
        engineRef?.close()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == PERMISSION_REQUEST && grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            startRecording()
        } else {
            logWarn("step=mic permission denied")
        }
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

    private fun setButtonsEnabled(enabled: Boolean) = runOnUiThread {
        clipButton.isEnabled = enabled && !recording
        recordButton.isEnabled = enabled && !recording
        stopButton.isEnabled = recording
    }

    /** Clip next to the models that loaded first; adb-pushed harness dir as fallback. */
    private fun resolveClip(modelsParent: File): File? {
        val dirs = listOf(modelsParent, File(noBackupFilesDir, "models"), File(DEBUG_MODELS_DIR))
            .distinctBy { it.path }
        return dirs.firstOrNull { File(it, "clip_1712.f32").isFile }
            ?.let { File(it, "clip_1712.f32") }
    }

    /** Downloader-installed models first; adb-pushed harness dir as fallback. */
    private fun resolveModels(): Pair<File, File>? {
        val downloaded = File(noBackupFilesDir, "models")
        for (dir in listOf(downloaded, File(DEBUG_MODELS_DIR))) {
            val tzf = File(dir, "en-ru-uk.tzf")
            val vad = File(dir, "silero_vad.onnx")
            if (tzf.exists() && vad.exists()) return tzf to vad
        }
        return null
    }

    private fun loadEngine(autoClip: Boolean) {
        try {
            log("step=start")
            val models = resolveModels()
            if (models == null) {
                logWarn("models not found — download packs first (or push en-ru-uk.tzf + silero_vad.onnx to $DEBUG_MODELS_DIR)")
                return
            }
            val (tzfFile, vadFile) = models
            log("models source=${tzfFile.parent}")

            val engine = TinyAsrEngine()
            val loadResult = engine.load(tzfFile.path, vadFile.path, 4)
            if (!loadResult.isSuccess) {
                logWarn("step=load reason=${describe(loadResult.exceptionOrNull())}")
                engine.close()
                return
            }
            engineRef = engine
            speechEngine = TinyAsrSpeechEngine(engine)
            log("step=load ok langCount=${engine.languageCount()} langs=${engine.languages().joinToString(",")}")
            setButtonsEnabled(true)
            if (autoClip) runClipCheck()
        } catch (t: Throwable) {
            logWarn("step=driverCrash type=${t.javaClass.simpleName}")
        }
    }

    private fun createSession(): SpeechSession? {
        val engine = speechEngine ?: return null
        var totalEvents = 0
        val sessionResult = engine.createSession("en") { preview ->
            totalEvents++
            Log.v(TAG, "preview open=${preview.open.size} tail=${preview.tail.size}")
        }
        if (!sessionResult.isSuccess) {
            logWarn("step=session reason=${describe(sessionResult.exceptionOrNull())}")
            return null
        }
        log("step=session created lang=${sessionResult.getOrThrow().language}")
        return sessionResult.getOrThrow()
    }

    private fun runClipCheck() {
        if (busy || recording) return
        busy = true
        Thread({
            try {
                val session = createSession()
                if (session == null) return@Thread
                // Clip beside the loaded models: re-resolve models (cheap, same dirs).
                val models = resolveModels()
                if (models == null) {
                    logWarn("models not found")
                    session.close()
                    return@Thread
                }
                val clipFile = resolveClip(models.first.parentFile ?: File(noBackupFilesDir, "models"))
                if (clipFile == null) {
                    logWarn("clip missing — searched next to models (${models.first.parent}), ${File(noBackupFilesDir, "models").path} and $DEBUG_MODELS_DIR for clip_1712.f32; adb push it to one of those (device-only test data)")
                    session.close()
                    return@Thread
                }
                log("step=clip path=${clipFile.path}")
                val bytes = clipFile.readBytes()
                if (bytes.size % 4 != 0) {
                    logWarn("step=clip bad size=${bytes.size}")
                    session.close()
                    return@Thread
                }
                val totalSamples = bytes.size / 4
                log("step=clip samples=$totalSamples")

                var pushSuccess = 0
                var offset = 0
                while (offset < totalSamples) {
                    val chunkSamples = minOf(16384, totalSamples - offset)
                    val floats = FloatArray(chunkSamples)
                    for (i in 0 until chunkSamples) {
                        val b = (offset + i) * 4
                        val b0 = bytes[b].toInt() and 0xFF
                        val b1 = bytes[b + 1].toInt() and 0xFF
                        val b2 = bytes[b + 2].toInt() and 0xFF
                        val b3 = bytes[b + 3].toInt() and 0xFF
                        floats[i] = java.lang.Float.intBitsToFloat(b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24))
                    }
                    if (session.push(floats).isSuccess) pushSuccess++ else {
                        logWarn("step=push FAILED chunk=${offset / 16384}")
                        break
                    }
                    offset += chunkSamples
                }
                log("step=push chunks=$pushSuccess")

                val finishResult = session.finish()
                if (!finishResult.isSuccess) {
                    logWarn("step=finish reason=${describe(finishResult.exceptionOrNull())}")
                    session.close()
                    return@Thread
                }
                val words = finishResult.getOrThrow()
                session.close()
                log("step=finish words=${words.size}")
                log(if (words.isNotEmpty()) "DONE — speech-to-text works (${words.size} words recognized)" else "DONE — no words recognized")
            } catch (t: Throwable) {
                logWarn("step=driverCrash type=${t.javaClass.simpleName}")
            } finally {
                busy = false
            }
        }, "dictationClip").apply { isDaemon = true; start() }
    }

    private fun startRecording() {
        if (busy || recording) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), PERMISSION_REQUEST)
            return
        }
        busy = true
        Thread({
            val session = createSession()
            if (session == null) {
                busy = false
                return@Thread
            }
            recordSession = session
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) {
                logWarn("step=mic bad min buffer")
                session.close()
                recordSession = null
                busy = false
                return@Thread
            }
            val record = try {
                AudioRecord(
                    android.media.MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    android.media.AudioFormat.CHANNEL_IN_MONO,
                    android.media.AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer, CHUNK_SAMPLES * 2)
                )
            } catch (e: Throwable) {
                logWarn("step=mic open failed reason=${e.message}")
                session.close()
                recordSession = null
                busy = false
                return@Thread
            }
            recordAudio = record
            try {
                record.startRecording()
            } catch (e: Throwable) {
                logWarn("step=mic start failed reason=${e.message}")
                record.release()
                session.close()
                recordSession = null
                busy = false
                return@Thread
            }
            recording = true
            recordStartedMs = System.currentTimeMillis()
            setButtonsEnabled(true)
            log("step=recording — speak now, then tap Stop recording")
            var chunks = 0
            var samples = 0
            val buffer = ShortArray(CHUNK_SAMPLES)
            recordThread = Thread({
                while (recording) {
                    val read = try {
                        record.read(buffer, 0, buffer.size)
                    } catch (e: Throwable) {
                        break
                    }
                    if (read <= 0) continue
                    val floats = FloatArray(read)
                    for (i in 0 until read) floats[i] = buffer[i] / 32768f
                    if (session.push(floats).isSuccess) {
                        chunks++
                        samples += read
                    } else {
                        logWarn("step=push FAILED chunk=$chunks")
                        break
                    }
                }
                log("step=record chunks=$chunks samples=$samples")
            }, "dictationMic").apply { isDaemon = true; start() }
            // Capture loop runs until Stop; session.finish() happens in stopRecording().
        }, "dictationMicStart").apply { isDaemon = true; start() }
    }

    private fun stopRecording() {
        if (!recording) return
        recording = false
        setButtonsEnabled(true)
        val session = recordSession
        recordSession = null
        val audio = recordAudio
        recordAudio = null
        val durationMs = System.currentTimeMillis() - recordStartedMs
        Thread({
            recordThread?.join(2000)
            recordThread = null
            audio?.stop()
            audio?.release()
            if (session == null) {
                busy = false
                return@Thread
            }
            val finishResult = session.finish()
            session.close()
            busy = false
            if (!finishResult.isSuccess) {
                logWarn("step=finish reason=${describe(finishResult.exceptionOrNull())}")
                return@Thread
            }
            val words = finishResult.getOrThrow()
            log("step=finish words=${words.size} durationMs=$durationMs")
            log(if (words.isNotEmpty()) "DONE — speech-to-text works (${words.size} words recognized)" else "DONE — no words recognized")
        }, "dictationStop").apply { isDaemon = true; start() }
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
