package com.openflow.bubble

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.openflow.dictation.DictationState
import com.openflow.dictation.SpeechPreview

/** The floating mic button and preview. Dragging moves it; tapping runs dictation. */
class BubbleOverlayView(
    context: Context,
    private val onTap: () -> Unit,
    private val onDrag: (Int, Int) -> Unit,
) : LinearLayout(context) {

    private val micButton = Button(context).apply {
        text = context.getString(R.string.bubble_mic)
        contentDescription = context.getString(R.string.bubble_mic)
    }
    private val previewView = TextView(context).apply {
        setTextIsSelectable(false)
    }

    init {
        orientation = VERTICAL
        addView(micButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(previewView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        micButton.setOnClickListener { onTap() }
        setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_MOVE) {
                onDrag(event.rawX.toInt(), event.rawY.toInt())
                true
            } else {
                false
            }
        }
    }

    fun render(state: DictationState, preview: SpeechPreview?, message: String?) {
        val listening = state is DictationState.Listening
        micButton.text = getContext().getString(if (listening) R.string.bubble_stop else R.string.bubble_mic)
        micButton.isEnabled = state is DictationState.Idle || listening || state is DictationState.Failed
        previewView.text = when (state) {
            is DictationState.Held -> state.text
            is DictationState.Processing -> state.rawText
            else -> preview?.let { (it.committed + it.open + it.tail).joinToString(" ") }?.takeIf { it.isNotEmpty() }
                ?: message
                ?: ""
        }
    }

    override fun setLayoutParams(params: ViewGroup.LayoutParams) {
        super.setLayoutParams(params)
    }
}
