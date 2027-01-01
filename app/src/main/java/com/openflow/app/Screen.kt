package com.openflow.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.openflow.ui.ButtonStyle
import com.openflow.ui.dp
import com.openflow.ui.pressable
import com.openflow.ui.rounded
import com.openflow.ui.style
import com.openflow.ui.R as UiR

/** A scrolling column with a title bar, plus the cards and rows the screens are built from. */
abstract class ScreenActivity : Activity() {

    protected val app: OpenFlowApp get() = application as OpenFlowApp
    private lateinit var column: LinearLayout

    /** Where the helpers below add views: the screen itself, or the card being built. */
    private lateinit var target: LinearLayout

    protected abstract val screenTitle: Int

    /** The home screen draws its own header instead. */
    protected open val showTitleBar: Boolean get() = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        target = column
        val scroll = ScrollView(this).apply {
            addView(column)
            isFillViewport = true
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
    internal fun redraw() {
        column.removeAllViews()
        target = column
        if (showTitleBar) titleBar()
        build()
    }

    protected abstract fun build()

    private fun titleBar() {
        val bar = horizontal()
        val back = ImageButton(this).apply {
            style(UiR.drawable.of_ic_back, getString(R.string.back), ButtonStyle.Key)
            setOnClickListener { finish() }
        }
        bar.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        val title = label(getString(screenTitle), 24f, bold = true).apply { isAccessibilityHeading = true }
        bar.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        add(bar, top = 8)
    }

    internal fun <V : View> add(view: V, top: Int = 8): V {
        val gap = if (target.childCount == 0 && target !== column) 0 else top
        target.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(gap) })
        return view
    }

    internal fun horizontal() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    internal fun label(
        text: CharSequence,
        size: Float = 15f,
        color: Int = UiR.color.of_text,
        bold: Boolean = false,
    ) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(getColor(color))
        if (bold) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }

    /** A rounded surface grouping related controls. */
    internal fun card(top: Int = 12, fill: Int = UiR.color.of_surface, content: () -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(fill, radius = 20)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        add(card, top)
        val outer = target
        target = card
        content()
        target = outer
        return card
    }

    /** The label above a card. */
    internal fun heading(text: CharSequence): TextView = add(
        label(text, 14f, UiR.color.of_primary, bold = true).apply {
            isAccessibilityHeading = true
            setPadding(dp(4), 0, dp(4), 0)
        },
        top = 24,
    )

    internal fun text(text: CharSequence, color: Int = UiR.color.of_text_secondary): TextView =
        add(label(text, 15f, color).apply { setLineSpacing(0f, 1.15f) })

    internal fun button(
        label: CharSequence,
        enabled: Boolean = true,
        style: ButtonStyle = ButtonStyle.Tonal,
        onClick: () -> Unit,
    ): Button = add(
        Button(this).apply {
            text = label
            isEnabled = enabled
            style(style)
            setOnClickListener { onClick() }
        },
    )

    internal fun button(
        label: Int,
        enabled: Boolean = true,
        style: ButtonStyle = ButtonStyle.Tonal,
        onClick: () -> Unit,
    ) = button(getString(label), enabled, style, onClick)

    internal fun iconButton(
        icon: Int,
        description: CharSequence,
        enabled: Boolean = true,
        style: ButtonStyle = ButtonStyle.Tonal,
        onClick: () -> Unit,
    ) = ImageButton(this).apply {
        isEnabled = enabled
        style(icon, description, style)
        setOnClickListener { onClick() }
    }

    /** A title with an optional second line, and a chevron or [trailing] control. */
    internal fun row(
        title: CharSequence,
        subtitle: CharSequence? = null,
        trailing: View? = null,
        enabled: Boolean = true,
        onClick: (() -> Unit)? = null,
    ): LinearLayout {
        val row = horizontal().apply {
            minimumHeight = dp(56)
            setPadding(0, dp(4), 0, dp(4))
        }
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(label(title, 16f))
        if (!subtitle.isNullOrEmpty()) words.addView(label(subtitle, 13f, UiR.color.of_text_secondary))
        row.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (trailing != null) {
            row.addView(trailing, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        } else if (onClick != null && enabled) {
            val chevron = ImageView(this).apply {
                setImageResource(UiR.drawable.of_ic_chevron)
                imageTintList = android.content.res.ColorStateList.valueOf(getColor(UiR.color.of_text_secondary))
            }
            row.addView(chevron, LinearLayout.LayoutParams(dp(24), dp(24)))
        }
        if (onClick != null) {
            row.background = pressable(rounded(android.R.color.transparent, radius = 12), radius = 12)
            row.isEnabled = enabled
            row.setOnClickListener { onClick() }
        }
        return add(row, top = 4)
    }

    internal fun toggle(label: Int, checked: Boolean, onChange: (Boolean) -> Unit): Switch = add(
        Switch(this).apply {
            setText(label)
            textSize = 16f
            setTextColor(getColor(UiR.color.of_text))
            isChecked = checked
            minHeight = dp(56)
            setOnCheckedChangeListener { _, value -> onChange(value) }
        },
        top = 4,
    )

    internal fun field(hint: Int, value: String = "", type: Int = EditorInfo.TYPE_CLASS_TEXT): EditText = add(
        EditText(this).apply {
            setHint(hint)
            inputType = type
            setText(value)
            textSize = 16f
            setTextColor(getColor(UiR.color.of_text))
            setHintTextColor(getColor(UiR.color.of_text_secondary))
            background = android.graphics.drawable.StateListDrawable().apply {
                addState(
                    intArrayOf(android.R.attr.state_focused),
                    rounded(UiR.color.of_surface, radius = 12, outline = UiR.color.of_primary),
                )
                addState(intArrayOf(), rounded(UiR.color.of_surface, radius = 12, outline = UiR.color.of_outline))
            }
            minHeight = dp(52)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        },
    )

    internal fun progress(fraction: Float?): ProgressBar = add(
        ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = fraction == null
            max = 1000
            if (fraction != null) progress = (fraction * 1000).toInt()
        },
    )
}
