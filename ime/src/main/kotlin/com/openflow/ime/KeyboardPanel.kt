package com.openflow.ime

import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** The keyboard's views. Holds no dictation state: it draws whatever [Model] it is given. */
internal class KeyboardPanel(private val context: Context, private val actions: Actions) {

    interface Actions {
        fun mic()
        fun cancel()
        fun language()
        fun undo()
        fun useRaw()
        fun backspace()
        fun space()
        fun enter()
        fun switchKeyboard()
        fun settings()
        fun copyHeld()
        fun discardHeld()
    }

    data class Model(
        val status: String,
        val preview: String,
        val language: String,
        val listening: Boolean,
        val busy: Boolean,
        val micEnabled: Boolean,
        val held: Boolean,
        val canUndo: Boolean,
        val canUseRaw: Boolean,
    )

    private companion object {
        const val PREVIEW_CHARS = 70
    }

    private val density = context.resources.displayMetrics.density

    private fun dp(value: Int) = (value * density).toInt()

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // Opaque: without this the app behind shows through the keyboard.
        val background = TypedValue()
        context.theme.resolveAttribute(android.R.attr.colorBackground, background, true)
        setBackgroundColor(background.data)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        // Keep the bottom row above the navigation bar on edge-to-edge devices.
        setOnApplyWindowInsetsListener { view, insets ->
            val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                // Before Android 11 the system already keeps the keyboard above the bar.
                0
            }
            view.setPadding(dp(8), dp(6), dp(8), dp(6) + bottom)
            // Insets arrive mid-layout; without a second pass the IME window keeps its old height.
            view.post { view.requestLayout() }
            insets
        }
    }

    private val status = text(14f)
    private val preview = text(16f).apply {
        maxLines = 2
        minLines = 2
    }
    private val mic = key(R.string.ime_mic, R.string.ime_mic) { actions.mic() }.apply { textSize = 18f }
    private val language = key(0, R.string.ime_language) { actions.language() }
    private val undo = key(R.string.ime_undo, R.string.ime_undo) { actions.undo() }
    private val raw = key(R.string.ime_raw, R.string.ime_raw) { actions.useRaw() }
    private val cancel = key(R.string.ime_cancel, R.string.ime_cancel) { actions.cancel() }
    private val copy = key(R.string.ime_copy, R.string.ime_copy) { actions.copyHeld() }
    private val discard = key(R.string.ime_discard, R.string.ime_discard) { actions.discardHeld() }

    init {
        root.addView(status)
        root.addView(preview)
        root.addView(row(language, undo, raw, cancel, copy, discard))
        root.addView(mic, LinearLayout.LayoutParams(MATCH_PARENT, dp(72)))
        root.addView(
            row(
                key(R.string.ime_switch_symbol, R.string.ime_switch) { actions.switchKeyboard() },
                key(R.string.ime_settings_symbol, R.string.ime_settings) { actions.settings() },
                key(R.string.ime_space, R.string.ime_space) { actions.space() },
                repeating(key(R.string.ime_backspace_symbol, R.string.ime_backspace) { actions.backspace() }),
                key(R.string.ime_enter_symbol, R.string.ime_enter) { actions.enter() },
            ),
        )
    }

    fun render(model: Model) {
        status.text = model.status
        // Keep the newest words in view; TextView cannot ellipsize the start of two lines.
        preview.text = if (model.preview.length <= PREVIEW_CHARS) {
            model.preview
        } else {
            "…" + model.preview.takeLast(PREVIEW_CHARS).substringAfter(' ')
        }
        language.text = model.language
        mic.setText(if (model.listening) R.string.ime_stop else R.string.ime_mic)
        mic.contentDescription = mic.text
        mic.isEnabled = model.micEnabled && !model.busy && !model.held
        language.isEnabled = !model.listening && !model.busy
        undo.show(model.canUndo)
        raw.show(model.canUseRaw)
        cancel.show(model.listening || model.busy)
        copy.show(model.held)
        discard.show(model.held)
    }

    private fun View.show(visible: Boolean) {
        visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun text(size: Float) = TextView(context).apply {
        textSize = size
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(2), dp(4), dp(2))
    }

    private fun key(label: Int, description: Int, onClick: () -> Unit) = Button(context).apply {
        if (label != 0) setText(label)
        isAllCaps = false
        contentDescription = context.getString(description)
        minWidth = 0
        minimumWidth = 0
        setOnClickListener { onClick() }
    }

    private fun row(vararg keys: View) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        for (key in keys) addView(key, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    /** Holding the key repeats it, like a normal backspace. */
    private fun repeating(button: Button): Button {
        val repeat = object : Runnable {
            override fun run() {
                actions.backspace()
                button.postDelayed(this, 60)
            }
        }
        var repeated = false
        val start = Runnable {
            repeated = true
            repeat.run()
        }
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    repeated = false
                    view.postDelayed(start, 400)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.removeCallbacks(start)
                    view.removeCallbacks(repeat)
                    // Swallow the click that would delete one more character.
                    if (repeated) view.isPressed = false
                }
            }
            repeated && event.actionMasked == MotionEvent.ACTION_UP
        }
        return button
    }
}
