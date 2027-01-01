package com.openflow.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

/** A filled rectangle with rounded corners and an optional 1dp outline. */
fun Context.rounded(color: Int, radius: Int = 16, outline: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(getColor(color))
        cornerRadius = dp(radius).toFloat()
        if (outline != 0) setStroke(dp(1), getColor(outline))
    }

/** Adds touch feedback; the ripple stays inside the shape of [content]. */
fun Context.pressable(content: Drawable, radius: Int = 16): RippleDrawable = RippleDrawable(
    ColorStateList.valueOf((getColor(R.color.of_text) and 0x00FFFFFF) or 0x24000000),
    content,
    GradientDrawable().apply {
        setColor(Color.WHITE)
        cornerRadius = dp(radius).toFloat()
    },
)

private fun Context.faded(color: Int) = ColorStateList(
    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
    intArrayOf((getColor(color) and 0x00FFFFFF) or 0x61000000, getColor(color)),
)

enum class ButtonStyle(val fill: Int, val content: Int) {
    Filled(R.color.of_primary, R.color.of_on_primary),
    Tonal(R.color.of_primary_container, R.color.of_on_primary_container),
    Key(R.color.of_surface_variant, R.color.of_text),
    Plain(0, R.color.of_primary),
    Danger(0, R.color.of_error),
    Recording(R.color.of_error, R.color.of_on_error),
}

private fun Context.fill(style: ButtonStyle, radius: Int): RippleDrawable {
    val shape = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        if (style.fill != 0) color = faded(style.fill) else setColor(Color.TRANSPARENT)
    }
    return pressable(shape, radius)
}

fun Button.style(style: ButtonStyle, radius: Int = 24) {
    background = context.fill(style, radius)
    setTextColor(context.faded(style.content))
    isAllCaps = false
    textSize = 15f
    stateListAnimator = null
    gravity = Gravity.CENTER
    minHeight = context.dp(48)
    minimumHeight = context.dp(48)
    setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(8))
}

/** An icon-only button; [description] is what TalkBack reads. */
fun ImageButton.style(icon: Int, description: CharSequence, style: ButtonStyle, radius: Int = 24) {
    background = context.fill(style, radius)
    setImageResource(icon)
    imageTintList = context.faded(style.content)
    scaleType = ImageView.ScaleType.CENTER
    stateListAnimator = null
    contentDescription = description
    minimumWidth = context.dp(48)
    minimumHeight = context.dp(48)
    setPadding(0, 0, 0, 0)
}
