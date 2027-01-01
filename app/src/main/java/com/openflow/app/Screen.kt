package com.openflow.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.view.inputmethod.EditorInfo

/** A scrolling column with a title, plus the few widgets the settings screens need. */
abstract class ScreenActivity : Activity() {

    protected val app: OpenFlowApp get() = application as OpenFlowApp
    protected lateinit var column: LinearLayout

    protected abstract val screenTitle: Int

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }
        val scroll = ScrollView(this).apply {
            addView(column)
            clipToPadding = false
            // targetSdk 36 draws edge to edge: keep content clear of bars and the keyboard.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setOnApplyWindowInsetsListener { view, insets ->
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    WindowInsets.CONSUMED
                }
            } else {
                fitsSystemWindows = true
            }
        }
        setContentView(scroll)
        setTitle(screenTitle)
    }

    override fun onResume() {
        super.onResume()
        redraw()
    }

    /** Rebuilds the whole column from current state. */
    protected fun redraw() {
        column.removeAllViews()
        heading(getString(screenTitle), 26f)
        build()
    }

    protected abstract fun build()

    protected fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun <V : View> add(view: V, top: Int = 8): V {
        column.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
        return view
    }

    protected fun heading(text: CharSequence, size: Float = 18f): TextView = add(
        TextView(this).apply {
            this.text = text
            textSize = size
            isAccessibilityHeading = true
        },
        top = 16,
    )

    protected fun text(text: CharSequence): TextView = add(
        TextView(this).apply {
            this.text = text
            textSize = 15f
        },
    )

    protected fun button(label: CharSequence, enabled: Boolean = true, onClick: () -> Unit): Button = add(
        Button(this).apply {
            text = label
            isAllCaps = false
            isEnabled = enabled
            setOnClickListener { onClick() }
        },
    )

    protected fun button(label: Int, enabled: Boolean = true, onClick: () -> Unit) =
        button(getString(label), enabled, onClick)

    protected fun toggle(label: Int, checked: Boolean, onChange: (Boolean) -> Unit): Switch = add(
        Switch(this).apply {
            setText(label)
            textSize = 16f
            isChecked = checked
            minHeight = dp(48)
            setOnCheckedChangeListener { _, value -> onChange(value) }
        },
    )

    protected fun field(hint: Int, value: String = "", type: Int = EditorInfo.TYPE_CLASS_TEXT): EditText = add(
        EditText(this).apply {
            setHint(hint)
            inputType = type
            setText(value)
        },
    )
}
