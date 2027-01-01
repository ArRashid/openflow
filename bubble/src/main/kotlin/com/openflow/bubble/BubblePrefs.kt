package com.openflow.bubble

import android.content.Context

/** Bubble-only preferences: arming, consent (A2) and the last overlay position. */
object BubblePrefs {
    const val CONSENT_VERSION = 1

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("bubble", Context.MODE_PRIVATE)

    fun armed(context: Context) = prefs(context).getBoolean("armed", false)
    fun setArmed(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("armed", value).apply()
    }

    fun hasConsented(context: Context) =
        prefs(context).getInt("consentedVersion", 0) >= CONSENT_VERSION

    fun setConsented(context: Context) {
        prefs(context).edit().putInt("consentedVersion", CONSENT_VERSION).apply()
    }

    fun overlayX(context: Context) = prefs(context).getInt("overlayX", 0)
    // The default keeps a new bubble clear of the status bar, which would take its taps.
    fun overlayY(context: Context) =
        prefs(context).getInt("overlayY", (96 * context.resources.displayMetrics.density).toInt())
    fun setOverlayPosition(context: Context, x: Int, y: Int) {
        prefs(context).edit().putInt("overlayX", x).putInt("overlayY", y).apply()
    }
}
