package com.openflow.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Decisions about the focused field, kept free of UI so they can be unit tested. */
object FieldRules {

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

    /** Adds the space a typist would have typed between existing text and the dictation. */
    fun spaced(text: String, charBefore: Char?): String {
        if (charBefore == null || text.isEmpty()) return text
        if (charBefore.isWhitespace() || charBefore in "([{\"'“‘/-") return text
        if (text.first().isWhitespace() || text.first() in ".,!?;:)]}।") return text
        return " $text"
    }
}
