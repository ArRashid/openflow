package com.openflow.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

/**
 * Onboarding and home. Each step reads the real system state, so a user who leaves halfway
 * comes back to the right place.
 */
class MainActivity : ScreenActivity() {

    override val screenTitle = R.string.app_name
    private var practiceText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        practiceText = savedInstanceState?.getString(PRACTICE).orEmpty()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PRACTICE, practiceText)
    }

    private var drawn: List<Boolean> = emptyList()

    /** The keyboard picker is a dialog, so it returns focus without resuming the activity. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && steps() != drawn) redraw()
    }

    private fun micGranted() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun keyboardEnabled() = getSystemService(InputMethodManager::class.java)
        .enabledInputMethodList.any { it.packageName == packageName }

    private fun keyboardSelected() =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true

    private fun steps() = listOf(micGranted(), app.packs.languages().isNotEmpty(), keyboardEnabled(), keyboardSelected())

    override fun build() {
        val done = steps().also { drawn = it }
        text(getString(if (done.all { it }) R.string.home_ready else R.string.home_intro))

        step(1, R.string.step_mic, done[0], R.string.step_mic_action) { askForMic() }
        step(2, R.string.step_pack, done[1], R.string.step_pack_action) {
            startActivity(Intent(this, PacksActivity::class.java))
        }
        step(3, R.string.step_enable, done[2], R.string.step_enable_action) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        step(4, R.string.step_select, done[3], R.string.step_select_action) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }

        heading(getString(R.string.practice))
        val practice = field(
            R.string.practice_hint,
            practiceText,
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE,
        )
        practice.minLines = 3
        practice.addTextChangedListener(AfterTextChanged { practiceText = it })

        button(R.string.settings) { startActivity(Intent(this, SettingsActivity::class.java)) }
    }

    private fun step(number: Int, title: Int, done: Boolean, action: Int, onClick: () -> Unit) {
        heading(getString(if (done) R.string.step_done else R.string.step_todo, number, getString(title)))
        if (!done) button(action, onClick = onClick)
    }

    private fun askForMic() {
        val asked = getPreferences(MODE_PRIVATE).getBoolean(ASKED, false)
        // After "don't ask again" the system dialog no longer appears; only settings can help.
        if (asked && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            return
        }
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.isEmpty()) return
        getPreferences(MODE_PRIVATE).edit().putBoolean(ASKED, true).apply()
        redraw()
        if (!micGranted()) text(getString(R.string.mic_denied))
    }

    private companion object {
        const val ASKED = "askedMic"
        const val PRACTICE = "practice"
    }
}
