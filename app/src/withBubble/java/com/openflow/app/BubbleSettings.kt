package com.openflow.app

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.openflow.bubble.BubbleForegroundService
import com.openflow.bubble.BubblePrefs

fun SettingsActivity.bubbleSection() {
    heading(getString(R.string.bubble_settings))
    card(top = 8) {
        text(getString(R.string.bubble_arm_help))
        toggle(R.string.bubble_arm, BubblePrefs.armed(this)) { armBubble(it) }
        row(getString(R.string.bubble_accessibility)) { openAccessibilitySettings() }
    }
}

private fun SettingsActivity.armBubble(on: Boolean) {
    if (!on) {
        BubbleForegroundService.stop(this)
        BubblePrefs.setArmed(this, false)
        redraw()
        return
    }
    if (!BubblePrefs.hasConsented(this)) {
        AlertDialog.Builder(this)
            .setTitle(R.string.bubble_consent_title)
            .setMessage(R.string.bubble_consent)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.bubble_agree) { _, _ ->
                BubblePrefs.setConsented(this)
                startBubble()
            }
            // Cancel, Back or a tap outside must not leave the switch showing "on".
            .setOnDismissListener { redraw() }
            .show()
        return
    }
    startBubble()
}

private fun SettingsActivity.startBubble() {
    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
    }
    BubbleForegroundService.start(this)
    BubblePrefs.setArmed(this, true)
    redraw()
}

private fun SettingsActivity.openAccessibilitySettings() {
    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}
