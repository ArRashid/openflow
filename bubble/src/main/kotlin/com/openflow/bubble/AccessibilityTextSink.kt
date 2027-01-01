package com.openflow.bubble

import android.accessibilityservice.InputMethod
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.openflow.dictation.SinkResult
import com.openflow.dictation.TextSink

/**
 * The bubble's insertion point. [currentTarget] must still be the field dictation
 * started in (R6) and must not be a password field (P3). Route per ARCHITECTURE:
 * API 33+ InputMethod connection, otherwise ACTION_SET_TEXT on the focused node,
 * else Held — never type into a field that gained focus later.
 */
class AccessibilityTextSink(
    private val target: BubbleTarget,
    private val currentTarget: () -> BubbleTarget?,
    private val inputType: () -> Int,
    private val inputConnection: () -> InputMethod.AccessibilityInputConnection?,
    private val focusedNode: () -> AccessibilityNodeInfo?,
) : TextSink {

    override fun insert(text: String, targetFieldId: Int): SinkResult {
        val now = currentTarget()
        if (!BubbleRules.stillTarget(target, now, BubbleRules.isPassword(inputType()))) {
            return SinkResult.Held(text)
        }
        val connection = inputConnection()
        val node = focusedNode()
        return when (
            BubbleRules.insertionRoute(
                apiLevel = Build.VERSION.SDK_INT,
                inputMethodAvailable = connection != null,
                focusedNodeAvailable = node != null,
            )
        ) {
            InsertionRoute.INPUT_METHOD -> {
                // insertionRoute only picks this on API 33+, where the connection exists.
                if (Build.VERSION.SDK_INT < 33) {
                    SinkResult.Held(text)
                } else {
                    val surrounding = connection?.getSurroundingText(1, 0, 0)
                    val before = surrounding?.text?.substring(0, surrounding.offset)?.lastOrNull()
                    connection?.commitText(BubbleRules.spaced(text, before), 1, null)
                    SinkResult.Inserted()
                }
            }
            InsertionRoute.SET_TEXT -> {
                val args = Bundle().apply {
                    putString(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                if (node?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) == true) {
                    SinkResult.Inserted()
                } else {
                    SinkResult.Held(text)
                }
            }
            InsertionRoute.HELD -> SinkResult.Held(text)
        }
    }
}
