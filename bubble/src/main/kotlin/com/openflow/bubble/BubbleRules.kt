package com.openflow.bubble

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** The field the bubble was tapped for. Identity is package + window: a node has no stable id. */
data class BubbleTarget(val packageName: String, val windowId: Int)

/** Insertion route for a dictation that started in [target]. */
enum class InsertionRoute { INPUT_METHOD, SET_TEXT, HELD }

/**
 * Decisions about the focused field and insertion, kept free of UI so they can be
 * unit tested. Mirrors :ime FieldRules for the password check (P3).
 */
object BubbleRules {

    /** P3: every password flavour, including numeric, web and visible-password. */
    fun isPassword(inputType: Int): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** P4: no history and no LLM for these fields. */
    fun isNoLearning(imeOptions: Int): Boolean =
        imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0

    /** Show the bubble only when armed, a field is focused, and it is not a password field. */
    fun shouldShow(armed: Boolean, focusedEditable: Boolean, password: Boolean): Boolean =
        armed && focusedEditable && !password

    /**
     * API 33+ inserts through the accessibility InputMethod connection when the
     * system gave us one; older devices fall back to ACTION_SET_TEXT on the
     * focused node; if neither is available the text is Held (R6).
     */
    fun insertionRoute(apiLevel: Int, inputMethodAvailable: Boolean, focusedNodeAvailable: Boolean): InsertionRoute =
        when {
            apiLevel >= 33 && inputMethodAvailable -> InsertionRoute.INPUT_METHOD
            focusedNodeAvailable -> InsertionRoute.SET_TEXT
            else -> InsertionRoute.HELD
        }

    /** R6: the field must still be the one dictation started in, and not a password field. */
    fun stillTarget(captured: BubbleTarget?, current: BubbleTarget?, password: Boolean): Boolean =
        captured != null && captured == current && !password

    /** Adds the space a typist would have typed between existing text and the dictation. */
    fun spaced(text: String, charBefore: Char?): String {
        if (charBefore == null || text.isEmpty()) return text
        if (charBefore.isWhitespace() || charBefore in "([{\"'“‘/-") return text
        if (text.first().isWhitespace() || text.first() in ".,!?;:)]}।") return text
        return " $text"
    }
}
