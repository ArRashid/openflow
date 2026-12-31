package com.openflow.dictation

/**
 * State machine per ARCHITECTURE.md. One owned session at a time; every illegal
 * action is a typed failure, never a silent no-op.
 */
sealed class DictationState {

    object Idle : DictationState()

    object Preparing : DictationState()

    data class Listening(val language: String, val targetFieldId: Int) : DictationState()

    data class Finalizing(val language: String, val targetFieldId: Int) : DictationState()

    data class Processing(val language: String, val targetFieldId: Int, val rawText: String) : DictationState()

    data class Inserting(val language: String, val targetFieldId: Int, val text: String) : DictationState()

    data class Held(val text: String, val targetFieldId: Int) : DictationState()

    data class Failed(val reason: String, val language: String = "") : DictationState()
}

/** Reason for a typed state-machine failure. */
data class DictationError(val reason: String) : Exception(reason)
