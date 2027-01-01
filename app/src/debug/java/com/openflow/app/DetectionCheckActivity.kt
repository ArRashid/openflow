package com.openflow.app

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.openflow.asr.DetectionPolicy
import com.openflow.asr.TinylidDetector
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Debug-only driver proving tinylid detection works (Phase 5.1). Launched with
 * `adb shell am start -n io.github.arrashid.openflow.debug/com.openflow.app.DetectionCheckActivity`
 * plus extras `models_dir` (default /data/local/tmp/openflow), `clip` (float32 LE
 * 16 kHz mono PCM), and `candidates` (comma-separated, default "en,hi"). Logs only
 * the detected language code and confidence — never audio or transcripts (P2).
 */
class DetectionCheckActivity : Activity() {

    private val tag = "detectCheck"
    private fun log(line: String) = Log.i(tag, line)
    private fun logWarn(line: String) = Log.w(tag, line)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val modelsDir = intent?.getStringExtra("models_dir")?.ifBlank { null }
            ?: "/data/local/tmp/openflow"
        val clip = intent?.getStringExtra("clip")?.ifBlank { null }
            ?: "$modelsDir/detect_clip.raw"
        val candidates = intent?.getStringExtra("candidates")?.ifBlank { null }
            ?: "en,hi"
        Thread({ runCheck(modelsDir, clip, candidates.split(',').filter { it.isNotBlank() }) }, "detectCheck").start()
    }

    private fun runCheck(modelsDir: String, clipPath: String, candidates: List<String>) {
        try {
            log("step=start modelsDir=$modelsDir candidates=${candidates.joinToString(",")}")
            val detector = TinylidDetector()
            val load = detector.load("$modelsDir/tinylid.bin", "$modelsDir/silero_vad.onnx")
            if (load.isFailure) {
                logWarn("step=load result=FAILED reason=${load.exceptionOrNull()?.message}")
                return
            }
            log("step=load result=ok")
            val clipFile = File(clipPath)
            if (!clipFile.exists()) {
                logWarn("step=clip result=FAILED reason=not found path=$clipPath")
                return
            }
            val bytes = clipFile.readBytes()
            if (bytes.size % 4 != 0) {
                logWarn("step=clip result=FAILED reason=bad length bytes=${bytes.size}")
                return
            }
            val pcm = FloatArray(bytes.size / 4)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(pcm)
            val found = detector.detect(pcm, candidates)
            if (found.isFailure) {
                logWarn("step=detect result=FAILED reason=${found.exceptionOrNull()?.message}")
                return
            }
            val detection = found.getOrNull()
            if (detection == null) {
                log("step=detect result=noSpeech candidates=${candidates.joinToString(",")}")
            } else {
                log("step=detect result=ok lang=${detection.lang} p=${detection.p}")
            }
            log("step=policy chosen=${DetectionPolicy.choose(detection, candidates, "en")}")
            log("step=done")
        } catch (e: Exception) {
            logWarn("step=FAILED reason=${e.message}")
        }
    }
}
