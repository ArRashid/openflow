package com.openflow.app

import android.Manifest
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
    // Arming without these permissions leaves the bubble invisible: the overlay
    // addView throws and the foreground notification cannot be posted. Guide the
    // user to the permission instead of reporting "armed" while nothing shows.
    if (!canDisplayOverlays()) {
        startActivity(Intent("android.settings.action.MANAGE_OVERLAY_WINDOW", Uri.parse("package:" + packageName)))
        redraw()
        return
    }
    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        redraw()
        return
    }
    BubbleForegroundService.start(this)
    BubblePrefs.setArmed(this, true)
    redraw()
}

private fun SettingsActivity.canDisplayOverlays(): Boolean = try {
    val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    // OP_SYSTEM_ALERT_WINDOW is hidden in the SDK; the op name is the permission string.
    appOps.checkOpNoThrow(
        "android.permission.SYSTEM_ALERT_WINDOW",
        android.os.Process.myUid(),
        packageName,
    ) == AppOpsManager.MODE_ALLOWED
} catch (e: Exception) { false }

private fun SettingsActivity.openAccessibilitySettings() {
    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}
