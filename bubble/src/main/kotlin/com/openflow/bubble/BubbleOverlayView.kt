package com.openflow.bubble

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.openflow.dictation.DictationState
import com.openflow.dictation.SpeechPreview
import com.openflow.ui.ButtonStyle
import com.openflow.ui.dp
import com.openflow.ui.rounded
import com.openflow.ui.style
import kotlin.math.hypot
import com.openflow.ui.R as UiR

/**
 * The floating mic button and preview. Dragging moves it; tapping runs dictation.
 * [onDrag] gets how far the finger moved since the last call.
 */
class BubbleOverlayView(
    context: Context,
    private val onTap: () -> Unit,
    private val onDrag: (Int, Int) -> Unit,
) : LinearLayout(context) {

    private val micButton = ImageButton(context).apply {
        style(UiR.drawable.of_ic_mic, context.getString(R.string.bubble_mic), ButtonStyle.Filled, radius = 32)
        elevation = context.dp(6).toFloat()
    }
    private val previewView = TextView(context).apply {
        setTextIsSelectable(false)
        textSize = 15f
        setTextColor(context.getColor(UiR.color.of_text))
        background = context.rounded(UiR.color.of_surface, radius = 16, outline = UiR.color.of_outline)
        setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
        maxWidth = context.dp(240)
        maxLines = 4
        visibility = GONE
    }

    private var shownListening = false
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    init {
        orientation = VERTICAL
        gravity = Gravity.END
        // Room for the button's shadow, which the window would otherwise cut off.
        setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
        clipToPadding = false
        addView(micButton, LayoutParams(context.dp(64), context.dp(64)))
        addView(
            previewView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(8) },
        )
        micButton.setOnClickListener { onTap() }
        // The button drags the bubble too; a drag must not also count as a tap.
        micButton.setOnTouchListener { view, event -> drag(view, event) }
        previewView.setOnTouchListener { view, event ->
            drag(view, event)
            false
        }
    }

    /** Moves by the finger's travel once it passes the touch slop. True if the event was a drag. */
    private fun drag(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && hypot(dx, dy) < ViewConfiguration.get(context).scaledTouchSlop) return false
                dragging = true
                onDrag(dx.toInt(), dy.toInt())
                downX += dx.toInt()
                downY += dy.toInt()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) view.isPressed = false
                return dragging
            }
        }
        return false
    }

    fun render(state: DictationState, preview: SpeechPreview?, message: String?) {
        val listening = state is DictationState.Listening
        micButton.isEnabled = state is DictationState.Idle || listening || state is DictationState.Failed
        // Only on change: every redraw of the overlay raises another accessibility event.
        if (listening != shownListening) {
            shownListening = listening
            micButton.style(
                if (listening) UiR.drawable.of_ic_stop else UiR.drawable.of_ic_mic,
                context.getString(if (listening) R.string.bubble_stop else R.string.bubble_mic),
                if (listening) ButtonStyle.Recording else ButtonStyle.Filled,
                radius = 32,
            )
        }
        val words = when (state) {
            is DictationState.Held -> state.text
            is DictationState.Processing -> state.rawText
            else -> preview?.let { (it.committed + it.open + it.tail).joinToString(" ") }?.takeIf { it.isNotEmpty() }
                ?: message
                ?: ""
        }
        if (previewView.text.toString() != words) previewView.text = words
        previewView.visibility = if (words.isEmpty()) GONE else VISIBLE
    }
}
