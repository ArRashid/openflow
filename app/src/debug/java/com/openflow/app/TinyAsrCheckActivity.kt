package com.openflow.app

import android.app.Activity
import android.os.Bundle
import android.util.Log

import com.openflow.asr.TinyAsrEngine

/**
 * Debug-only driver proving the TinyASR native engine works on the emulator.
 *
 * Launched explicitly with an intent (`adb shell am start -n
 * io.github.arrashid.openflow.debug/com.openflow.app.TinyAsrCheckActivity`), gated to the
 * debug build type and never included in release. Logs only states, counts and
 * reasons — never transcripts and never audio (P2); the pushed audio is synthetic
 * silence.
 */
class TinyAsrCheckActivity : Activity() {

    private val tag = "tinyAsrCheck"
    private fun log(line: String) = Log.i(tag, line)
    private fun logWarn(line: String) = Log.w(tag, line)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val modelsDir = intent?.getStringExtra("models_dir")?.ifBlank { null }
            ?: "/data/local/tmp/openflow"
        Thread({ runChecks(modelsDir) }, "tinyAsrCheck").start()
    }

    private fun runChecks(modelsDir: String) {
        try {
            log("step=start modelsDir=$modelsDir")

            if (intent?.getStringExtra("bn_check") == "1") {
                val dir = java.io.File(noBackupFilesDir, "models").path
                val bnEngine = TinyAsrEngine()
                val bnLoad = bnEngine.load("$dir/bn.tzf", "$dir/silero_vad.onnx", 4)
                if (bnLoad.isSuccess) {
                    log("step=bn load result=ok langCount=${bnEngine.languageCount()} langs=${bnEngine.languages().joinToString(",")}")
                    val bnSession = bnEngine.createSession("bn")
                    log("step=bn session result=" + if (bnSession.isSuccess) "ok lang=${bnSession.getOrThrow().language}" else "FAILED reason=${describe(bnSession.exceptionOrNull())}")
                    bnSession.getOrNull()?.close()
                } else {
                    logWarn("step=bn load result=FAILED reason=${describe(bnLoad.exceptionOrNull())} ${bnLoad.exceptionOrNull()?.message}")
                }
                bnEngine.close()
                log("step=done")
                return
            }

            // N4 — version 10 is enforced at engine construction (throws otherwise)
            val engine = TinyAsrEngine()
            log("step=version version=${engine.versionInt}")

            // Real load — expect success
            val load = engine.load("$modelsDir/en-ru-uk.tzf", "$modelsDir/silero_vad.onnx", 4)
            if (load.isSuccess) {
                log("step=load result=ok langCount=${engine.languageCount()} langs=${engine.languages().joinToString(",")}")
            } else {
                logWarn("step=load result=FAILED reason=${describe(load.exceptionOrNull())} ${load.exceptionOrNull()?.message}")
            }

            // N6 — typed InvalidLanguage for blank / list input
            for (lang in listOf("   ", "en,ru")) {
                val r = engine.createSession(lang)
                log("step=wrongLang lang=${lang.length}x " +
                    (if (!r.isSuccess) "rejected type=${describe(r.exceptionOrNull())}" else "NOT REJECTED (BAD)"))
            }

            // Native session create + push + finish + free — end-to-end shape, no transcript claimed
            val session = engine.createSession("en")
            if (session.isSuccess) {
                val s = session.getOrThrow()
                log("step=session lang=${s.language} live=${s.isLive()}")

                // synthetic silence: exercises push/finish without any real speech audio
                val pushed = s.push(FloatArray(16_000) { 0f }, 30_000L)
                log("step=push result=" + if (pushed.isSuccess) "ok events=${pushed.getOrNull()?.size} types=${pushed.getOrNull()?.let { list -> list.distinct().joinToString(",") { it.javaClass.simpleName } } }" else "FAILED ${describe(pushed.exceptionOrNull())} ${pushed.exceptionOrNull()?.message}")

                val finished = s.finish(30_000L)
                log("step=finish result=" + if (finished.isSuccess) "ok events=${finished.getOrNull()?.size}" else "FAILED ${describe(finished.exceptionOrNull())} ${finished.exceptionOrNull()?.message}")

                val langResult = s.lang()
                log("step=lang result=" + if (langResult.isSuccess) "ok lang=${langResult.getOrNull()}" else "FAILED ${describe(langResult.exceptionOrNull())} ${langResult.exceptionOrNull()?.message}")

                s.close()
                log("step=session close=ok live=${s.isLive()}")
            } else {
                logWarn("step=session result=FAILED reason=${describe(session.exceptionOrNull())} ${session.exceptionOrNull()?.message}")
            }

            engine.close()
            log("step=engine close=ok")

            // Corrupt model file — typed ModelLoadFailed, no crash
            val corruptEngine = TinyAsrEngine()
            val corrupt = corruptEngine.load("$modelsDir/corrupt.tzf", "$modelsDir/corrupt.onnx", 4)
            log("step=corrupt result=" + if (!corrupt.isSuccess) "rejected type=${describe(corrupt.exceptionOrNull())} reason=${corrupt.exceptionOrNull()?.message}" else "NOT REJECTED (BAD)")
            corruptEngine.close()

            // Missing file — typed ModelLoadFailed, no crash
            val missingEngine = TinyAsrEngine()
            val missing = missingEngine.load("$modelsDir/missing.tzf", "$modelsDir/missing.onnx", 4)
            log("step=missing result=" + if (!missing.isSuccess) "rejected type=${describe(missing.exceptionOrNull())} reason=${missing.exceptionOrNull()?.message}" else "NOT REJECTED (BAD)")
            missingEngine.close()

            // Unknown language — native rejection, no crash
            val unknownEngine = TinyAsrEngine()
            val unknownLoad = unknownEngine.load("$modelsDir/en-ru-uk.tzf", "$modelsDir/silero_vad.onnx", 4)
            if (unknownLoad.isSuccess) {
                val r = unknownEngine.createSession("xx")
                log("step=unknownLang result=" + if (!r.isSuccess) "rejected type=${describe(r.exceptionOrNull())}" else "NOT REJECTED (BAD)")
                unknownEngine.close()
            }

            log("step=done")
        } catch (t: Throwable) {
            logWarn("step=driverCrash type=${t.javaClass.simpleName} msg=${t.message}")
        } finally {
            finish()
        }
    }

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
