package com.openflow.ime

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.openflow.ui.ButtonStyle
import com.openflow.ui.dp
import com.openflow.ui.rounded
import com.openflow.ui.style
import com.openflow.ui.R as UiR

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

    private fun dp(value: Int) = context.dp(value)

    // A landscape screen is too short for the full-size keyboard.
    private val compact = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // Opaque: without this the app behind shows through the keyboard.
        setBackgroundColor(context.getColor(UiR.color.of_surface))
        setPadding(dp(8), dp(8), dp(8), dp(6))
        // Keep the bottom row above the navigation bar on edge-to-edge devices.
        setOnApplyWindowInsetsListener { view, insets ->
            val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                // Before Android 11 the system already keeps the keyboard above the bar.
                0
            }
            view.setPadding(dp(8), dp(8), dp(8), dp(6) + bottom)
            // Insets arrive mid-layout; without a second pass the IME window keeps its old height.
            view.post { view.requestLayout() }
            insets
        }
    }

    private val status = text(14f, UiR.color.of_text_secondary)
    private val preview = text(16f, UiR.color.of_text).apply {
        maxLines = 2
        minLines = if (compact) 1 else 2
        background = context.rounded(UiR.color.of_bg)
        setPadding(dp(12), dp(6), dp(12), dp(6))
    }
    private val mic = icon(UiR.drawable.of_ic_mic, R.string.ime_mic, ButtonStyle.Filled, radius = 40) { actions.mic() }

    /** The ring that breathes around the microphone while it is open. */
    private val halo = View(context).apply {
        background = context.rounded(UiR.color.of_error, radius = 48)
        alpha = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val pulse = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1200
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            val t = it.animatedValue as Float
            halo.scaleX = 1f + 0.35f * t
            halo.scaleY = 1f + 0.35f * t
            halo.alpha = 0.35f * (1f - t)
        }
    }

    private var shownListening = false
    private val language = chip(0, R.string.ime_language) { actions.language() }
    private val undo = chip(R.string.ime_undo, R.string.ime_undo) { actions.undo() }
    private val raw = chip(R.string.ime_raw, R.string.ime_raw) { actions.useRaw() }
    private val cancel = chip(R.string.ime_cancel, R.string.ime_cancel) { actions.cancel() }
    private val copy = chip(R.string.ime_copy, R.string.ime_copy) { actions.copyHeld() }
    private val discard = chip(R.string.ime_discard, R.string.ime_discard) { actions.discardHeld() }

    init {
        root.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })

        val chips = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(52)
        }
        for (chip in listOf(language, undo, raw, cancel, copy, discard)) {
            // Sized to their words; shrink only when they would not all fit.
            val margins = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            margins.setMargins(dp(3), 0, dp(3), 0)
            chips.addView(chip, margins)
        }

        val size = dp(if (compact) 56 else 72)
        val stage = FrameLayout(context).apply {
            clipChildren = false
            addView(halo, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            addView(mic, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        }
        root.clipChildren = false
        // In landscape the chips share the microphone's row to save height.
        if (compact) {
            stage.addView(chips, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL))
        } else {
            root.addView(chips, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        root.addView(stage, LinearLayout.LayoutParams(MATCH_PARENT, size + dp(if (compact) 8 else 20)))

        val keys = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val switch = icon(UiR.drawable.of_ic_keyboard, R.string.ime_switch) { actions.switchKeyboard() }
        val settings = icon(UiR.drawable.of_ic_tune, R.string.ime_settings) { actions.settings() }
        val space = chip(R.string.ime_space, R.string.ime_space, radius = 12) { actions.space() }
        val backspace = repeating(icon(UiR.drawable.of_ic_backspace, R.string.ime_backspace) { actions.backspace() })
        val enter = icon(UiR.drawable.of_ic_enter, R.string.ime_enter) { actions.enter() }
        for ((key, weight) in listOf(switch to 1f, settings to 1f, space to 2.4f, backspace to 1f, enter to 1f)) {
            val params = LinearLayout.LayoutParams(0, dp(48), weight)
            params.setMargins(dp(3), 0, dp(3), 0)
            keys.addView(key, params)
        }
        root.addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) = pulse.cancel()
        })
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
        // Only on change, so a new preview does not cut off the button's touch feedback.
        if (model.listening != shownListening) {
            shownListening = model.listening
            mic.style(
                if (model.listening) UiR.drawable.of_ic_stop else UiR.drawable.of_ic_mic,
                context.getString(if (model.listening) R.string.ime_stop else R.string.ime_mic),
                if (model.listening) ButtonStyle.Recording else ButtonStyle.Filled,
                radius = 40,
            )
        }
        if (model.listening) {
            if (!pulse.isStarted) pulse.start()
        } else {
            pulse.cancel()
            halo.alpha = 0f
        }
        // Invisible rather than gone, so the keyboard keeps its height.
        preview.visibility = if (model.preview.isEmpty()) View.INVISIBLE else View.VISIBLE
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

    private fun text(size: Float, color: Int) = TextView(context).apply {
        textSize = size
        setTextColor(context.getColor(color))
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(2), dp(4), dp(2))
    }

    private fun chip(label: Int, description: Int, radius: Int = 24, onClick: () -> Unit) = Button(context).apply {
        if (label != 0) setText(label)
        style(ButtonStyle.Key, radius)
        contentDescription = context.getString(description)
        minWidth = dp(88)
        minimumWidth = 0
        setPadding(dp(16), dp(4), dp(16), dp(4))
        setOnClickListener { onClick() }
    }

    private fun icon(
        icon: Int,
        description: Int,
        style: ButtonStyle = ButtonStyle.Key,
        radius: Int = 12,
        onClick: () -> Unit,
    ) = ImageButton(context).apply {
        style(icon, context.getString(description), style, radius)
        minimumWidth = 0
        setOnClickListener { onClick() }
    }

    /** Holding the key repeats it, like a normal backspace. */
    private fun repeating(button: View): View {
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
