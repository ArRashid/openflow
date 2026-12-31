package com.openflow.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

/**
 * Phase 0.1 scaffold: shows the app name and nothing else. Phase 1 will host
 * the onboarding flow here. Kept deliberately minimal and dependency-free.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val title = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 24f
            isSingleLine = true
            text = getString(R.string.app_name)
        }
        setContentView(title)
    }
}
