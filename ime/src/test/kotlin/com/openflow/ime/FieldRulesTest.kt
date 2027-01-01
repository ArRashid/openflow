package com.openflow.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FieldRulesTest {

    @Test
    fun everyPasswordFlavourIsBlocked() {
        val text = InputType.TYPE_CLASS_TEXT
        listOf(
            text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
        ).forEach { assertTrue(FieldRules.isPassword(it), "type $it") }
        listOf(
            text,
            text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_NULL,
        ).forEach { assertFalse(FieldRules.isPassword(it), "type $it") }
    }

    @Test
    fun noLearningFlagIsRead() {
        assertTrue(FieldRules.isNoLearning(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        assertFalse(FieldRules.isNoLearning(EditorInfo.IME_ACTION_SEND))
    }

    @Test
    fun spaceIsAddedOnlyBetweenWords() {
        assertEquals(" there", FieldRules.spaced("there", 'i'))
        assertEquals(" Next.", FieldRules.spaced("Next.", '.'))
        assertEquals("there", FieldRules.spaced("there", ' '))
        assertEquals("there", FieldRules.spaced("there", null))
        assertEquals("there", FieldRules.spaced("there", '('))
        assertEquals(".", FieldRules.spaced(".", 'i'))
        assertEquals("\n", FieldRules.spaced("\n", 'i'))
    }
}
