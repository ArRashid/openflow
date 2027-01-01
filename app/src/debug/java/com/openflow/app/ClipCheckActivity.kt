package com.openflow.app

import android.app.Activity
import android.os.Bundle
import android.util.Log

import com.openflow.asr.TinyAsrEngine
import com.openflow.asr.TinyAsrEvent
import com.openflow.asr.Wer
import com.openflow.asr.WerNormalizer

/**
 * Debug-only WAV-check driver for the en-ru-uk model on the emulator.
 *
 * Launched explicitly with an intent (`adb shell am start -n
 * io.github.arrashid.openflow.debug/com.openflow.app.ClipCheckActivity -e models_dir /data/local/tmp/openflow`).
 * Never included in release. Reads a little-endian float32 clip (`clip_f32`) and a
 * reference transcript (`reference`) from the emulator — never from the repo —
 * runs the clip through the native engine, and logs numeric WER only (P2: never
 * transcripts or audio). Uses the app's committed Kotlin WER module — no second
 * implementation.
 *
 * The emulator reference is a FLEURS en_us transcript (clip id=1712) stored only
 * on the device (never committed, never logged). Audio-amplitudes are not logged.
 */
class ClipCheckActivity : Activity() {

    private val tag = "ClipCheck"
    private fun log(line: String) = Log.i(tag, line)
    private fun logWarn(line: String) = Log.w(tag, line)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val modelsDir = intent?.getStringExtra("models_dir")?.ifBlank { null }
            ?: "/data/local/tmp/openflow"
        val clipF32 = intent?.getStringExtra("clip_f32")?.ifBlank { null }
            ?: "$modelsDir/clip_1712.f32"
        val reference = intent?.getStringExtra("reference")?.ifBlank { null }
            ?: "$modelsDir/reference.txt"
        Thread({ runChecks(modelsDir, clipF32, reference) }, "clipCheck").start()
    }

    private fun runChecks(modelsDir: String, clipF32: String, referencePath: String) {
        try {
            log("step=start clip=$clipF32 reference=$referencePath modelsDir=$modelsDir")

            // N4 — version 10 enforced at construction
            val engine = TinyAsrEngine()
            log("step=version version=${engine.versionInt}")

            val load = engine.load("$modelsDir/en-ru-uk.tzf", "$modelsDir/silero_vad.onnx", 4)
            if (!load.isSuccess) {
                logWarn("step=load result=FAILED reason=${describe(load.exceptionOrNull())} ${load.exceptionOrNull()?.message}")
                engine.close()
                return
            }
            log("step=load result=ok langCount=${engine.languageCount()} langs=${engine.languages().joinToString(",")}")

            val f32 = readFloat32LE(clipF32)
            if (f32 == null) {
                logWarn("step=clip read result=FAILED path=$clipF32")
                engine.close()
                return
            }
            log("step=clip samples=${f32.size} (0x${f32.size.toString(16)})")

            val referenceRaw = try {
                java.io.File(referencePath).readText(Charsets.UTF_8).trim()
            } catch (e: Throwable) {
                logWarn("step=reference read result=FAILED reason=${e.message}")
                engine.close()
                return
            }
            val refWords = WerNormalizer.normalize(referenceRaw)
            log("step=reference words=${refWords.size}")

            val sessionResult = engine.createSession("en")
            if (!sessionResult.isSuccess) {
                logWarn("step=session result=FAILED reason=${describe(sessionResult.exceptionOrNull())} ${sessionResult.exceptionOrNull()?.message}")
                engine.close()
                return
            }
            val s = sessionResult.getOrThrow()
            log("step=session lang=${s.language} live=${s.isLive()}")

            // Chunked pushes, one inference-thread dispatch per 16384-sample chunk.
            val events = ArrayList<TinyAsrEvent>()
            var pushOk = 0
            var pushFailed = 0
            var chunkIdx = 0
            while (chunkIdx < f32.size) {
                val end = minOf(chunkIdx + 16384, f32.size)
                val buf = java.util.Arrays.copyOfRange(f32, chunkIdx, end)
                val r = s.push(buf, 30_000L)
                if (r.isSuccess) {
                    pushOk++
                    events.addAll(r.getOrNull() ?: emptyList())
                } else {
                    pushFailed++
                    logWarn("step=push result=FAILED chunk=${chunkIdx / 16384} reason=${describe(r.exceptionOrNull())}")
                    break
                }
                chunkIdx = end
            }
            log("step=push chunksOk=$pushOk chunksFailed=$pushFailed events=${events.size}")

            val finish = s.finish(30_000L)
            if (finish.isSuccess) {
                events.addAll(finish.getOrNull() ?: emptyList())
            } else {
                logWarn("step=finish result=FAILED reason=${describe(finish.exceptionOrNull())}")
            }
            log("step=finish result=ok totalEvents=${events.size}")

            // Transcript: only Commit/Replace words count (partials are transient).
            val commitWords = events
                .flatMap { evt -> when (evt) {
                    is TinyAsrEvent.Commit -> evt.words.map { it.text }
                    is TinyAsrEvent.Replace -> evt.words.map { it.text }
                    else -> emptyList()
                } }
            var via = "commit-replace"
            var words = commitWords
            if (words.isEmpty()) {
                // Fallback: last Partial's open+tail (transient — documented as best-effort)
                val lastPartial = events.filterIsInstance<TinyAsrEvent.Partial>().lastOrNull()
                if (lastPartial != null) {
                    words = lastPartial.open.map { it.text } + lastPartial.tail.map { it.text }
                    via = "partial-fallback"
                }
            }
            log("step=transcript via=$via hypWords=${words.size}")

            if (words.isNotEmpty()) {
                val hypothesis = WerNormalizer.normalize(words.joinToString(" "))
                val wer = Wer.compute(refWords, hypothesis)
                log(
                    "step=wer refWords=${wer.referenceWords} hypWords=${hypothesis.size} " +
                        "sub=${wer.substitutions} del=${wer.deletions} ins=${wer.insertions} " +
                        "wer=${formatPercent(wer.wer)}"
                )
                s.close()
            } else {
                logWarn("step=wer result=SKIP no committed words")
                s.close()
            }

            engine.close()
            log("step=engine close=ok")
            log("step=done")
        } catch (t: Throwable) {
            logWarn("step=driverCrash type=${t.javaClass.simpleName} msg=${t.message}")
        } finally {
            finish()
        }
    }

    private fun readFloat32LE(path: String): FloatArray? {
        return try {
            val bytes = java.io.File(path).readBytes()
            if (bytes.size % 4 != 0) {
                logWarn("step=clip read result=BAD_LENGTH bytes=${bytes.size}")
                return null
            }
            val out = FloatArray(bytes.size / 4)
            for (i in out.indices) {
                val base = i * 4
                val b0 = bytes[base].toInt() and 0xFF
                val b1 = bytes[base + 1].toInt() and 0xFF
                val b2 = bytes[base + 2].toInt() and 0xFF
                val b3 = bytes[base + 3].toInt() and 0xFF
                out[i] = java.lang.Float.intBitsToFloat(b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24))
            }
            out
        } catch (e: Throwable) {
            logWarn("step=clip read result=FAILED path=$path reason=${e.message}")
            null
        }
    }

    private fun formatPercent(x: Double): String = String.format("%.2f%%", x * 100.0)

    private fun describe(e: Throwable?): String {
        if (e == null) return "none"
        return when (e) {
            is com.openflow.asr.TinyAsrException.InvalidLanguage -> "InvalidLanguage"
            is com.openflow.asr.TinyAsrException.ModelLoadFailed -> "ModelLoadFailed"
            is com.openflow.asr.TinyAsrException.StaleHandle -> "StaleHandle"
            is com.openflow.asr.TinyAsrException.DispatchTimeout -> "DispatchTimeout"
            is com.openflow.asr.TinyAsrException.NativeFailure -> "NativeFailure"
            else -> e::class.simpleName ?: "unknown"
        }
    }
}
