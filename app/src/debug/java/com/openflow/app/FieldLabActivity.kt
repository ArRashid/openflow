package com.openflow.app

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Debug-only field laboratory for Step 1.3. One screen with the field flavours the
 * keyboard must handle: normal, multi-line, password, PIN, no-learning and web.
 * Launched explicitly via `adb shell am start -n
 * io.github.arrashid.openflow.debug/com.openflow.app.FieldLabActivity` (debug build only).
 * Fields are plain views; nothing here reads or logs what is typed (P2).
 */
class FieldLabActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        root.addView(TextView(this).apply {
            text = "Field lab — tap a field, then use the OpenFlow keyboard."
        })
        root.addView(field("Normal", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL))
        root.addView(field("Multi-line", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        root.addView(field("Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        root.addView(field("PIN", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        root.addView(field("No-learning", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL).apply {
            setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        })
        root.addView(field("Web", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI))
        setContentView(root)
    }

    private fun field(label: String, inputType: Int): EditText =
        EditText(this).apply {
            hint = label
            this.inputType = inputType
        }
}
