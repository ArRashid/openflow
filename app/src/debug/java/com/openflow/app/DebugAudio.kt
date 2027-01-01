package com.openflow.app

import android.content.Context
import com.openflow.dictation.AudioFrameSource
import java.io.File

/**
 * Debug builds: if `files/test_clip.f32` exists (pushed with `adb shell run-as`), the keyboard
 * plays it in place of the microphone, so the whole flow can be checked on an emulator.
 */
internal fun debugAudioSource(context: Context, deliver: (FloatArray) -> Unit): AudioFrameSource? {
    val clip = File(context.filesDir, "test_clip.f32")
    if (!clip.isFile) return null
    return FileAudioSource(clip.path) { frame ->
        deliver(frame)
        com.openflow.dictation.OfferResult.Accepted
    }
}
