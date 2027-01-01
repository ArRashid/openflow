package com.openflow.bubble

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

class BubbleRulesTest {

    @Test
    fun passwordTypesAreBlocked() {
        assertTrue(BubbleRules.isPassword(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(BubbleRules.isPassword(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertTrue(BubbleRules.isPassword(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        assertTrue(BubbleRules.isPassword(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(BubbleRules.isPassword(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL))
    }

    @Test
    fun noLearningFlagIsDetected() {
        assertTrue(BubbleRules.isNoLearning(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        assertFalse(BubbleRules.isNoLearning(0))
    }

    @Test
    fun showRequiresArmedEditableNonPassword() {
        assertTrue(BubbleRules.shouldShow(armed = true, focusedEditable = true, password = false))
        assertFalse(BubbleRules.shouldShow(armed = false, focusedEditable = true, password = false))
        assertFalse(BubbleRules.shouldShow(armed = true, focusedEditable = false, password = false))
        assertFalse(BubbleRules.shouldShow(armed = true, focusedEditable = true, password = true))
    }

    @Test
    fun routePrefersInputMethodOnApi33ThenSetTextThenHeld() {
        assertEquals(
            InsertionRoute.INPUT_METHOD,
            BubbleRules.insertionRoute(apiLevel = 33, inputMethodAvailable = true, focusedNodeAvailable = true),
        )
        assertEquals(
            InsertionRoute.SET_TEXT,
            BubbleRules.insertionRoute(apiLevel = 33, inputMethodAvailable = false, focusedNodeAvailable = true),
        )
        assertEquals(
            InsertionRoute.SET_TEXT,
            BubbleRules.insertionRoute(apiLevel = 28, inputMethodAvailable = true, focusedNodeAvailable = true),
        )
        assertEquals(
            InsertionRoute.HELD,
            BubbleRules.insertionRoute(apiLevel = 28, inputMethodAvailable = false, focusedNodeAvailable = false),
        )
    }

    @Test
    fun stillTargetRequiresSameFieldAndNonPassword() {
        val target = BubbleTarget("com.example", 7)
        assertTrue(BubbleRules.stillTarget(target, target, password = false))
        assertFalse(BubbleRules.stillTarget(target, BubbleTarget("com.example", 8), password = false))
        assertFalse(BubbleRules.stillTarget(target, target, password = true))
        assertFalse(BubbleRules.stillTarget(null, target, password = false))
        assertFalse(BubbleRules.stillTarget(target, null, password = false))
    }

    @Test
    fun spacedAddsSpaceOnlyBetweenWords() {
        assertEquals(" hello", BubbleRules.spaced("hello", 'a'))
        assertEquals("hello", BubbleRules.spaced("hello", ' '))
        assertEquals("hello", BubbleRules.spaced("hello", null))
        assertEquals(".hello", BubbleRules.spaced(".hello", 'a'))
    }
}
