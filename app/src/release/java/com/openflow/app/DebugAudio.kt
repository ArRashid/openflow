package com.openflow.app

import android.content.Context
import com.openflow.dictation.AudioFrameSource

/** Release builds only ever record from the microphone. */
@Suppress("UNUSED_PARAMETER")
internal fun debugAudioSource(context: Context, deliver: (FloatArray) -> Unit): AudioFrameSource? = null
