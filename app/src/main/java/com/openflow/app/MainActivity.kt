package com.openflow.app

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.openflow.ui.ButtonStyle
import com.openflow.ui.dp
import com.openflow.ui.rounded
import com.openflow.ui.R as UiR

/**
 * Onboarding and home. Each step reads the real system state, so a user who leaves halfway
 * comes back to the right place.
 */
class MainActivity : ScreenActivity() {

    override val screenTitle = R.string.app_name
    override val showTitleBar = false
    private var practiceText = ""
    private var micDenied = false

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
        header(done.all { it })
        if (done.all { it }) {
            card(top = 16, fill = UiR.color.of_primary_container) {
                val color = UiR.color.of_on_primary_container
                add(label(getString(R.string.ready_title), 18f, color, bold = true))
                text(getString(R.string.home_ready), color)
            }
        } else {
            setup(done)
        }

        heading(getString(R.string.practice))
        card(top = 8) {
            val practice = field(
                R.string.practice_hint,
                practiceText,
                EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE,
            )
            practice.minLines = 3
            practice.gravity = Gravity.TOP
            practice.addTextChangedListener(AfterTextChanged { practiceText = it })
        }

        card(top = 16) {
            row(getString(R.string.settings), getString(R.string.settings_summary)) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
    }

    private fun header(ready: Boolean) {
        val bar = horizontal()
        val badge = ImageView(this).apply {
            setImageResource(UiR.drawable.of_ic_mic)
            imageTintList = ColorStateList.valueOf(getColor(UiR.color.of_on_primary))
            background = rounded(UiR.color.of_primary, radius = 28)
            scaleType = ImageView.ScaleType.CENTER
        }
        bar.addView(badge, LinearLayout.LayoutParams(dp(56), dp(56)))
        val title = label(getString(R.string.app_name), 28f, bold = true).apply { isAccessibilityHeading = true }
        bar.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
        add(bar, top = 16)
        if (!ready) text(getString(R.string.home_intro)).setPadding(dp(4), dp(8), dp(4), 0)
    }

    private fun setup(done: List<Boolean>) {
        val steps = listOf(
            Step(R.string.step_mic, R.string.step_mic_action) { askForMic() },
            Step(R.string.step_pack, R.string.step_pack_action) {
                startActivity(Intent(this, PacksActivity::class.java))
            },
            Step(R.string.step_enable, R.string.step_enable_action) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            },
            Step(R.string.step_select, R.string.step_select_action) {
                getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            },
        )
        val next = done.indexOf(false)
        card(top = 16) {
            add(label(getString(R.string.setup_progress, done.count { it }, steps.size), 14f, bold = true))
            progress(done.count { it }.toFloat() / steps.size)
            steps.forEachIndexed { index, step ->
                val line = row(
                    getString(step.title),
                    trailing = badge(index + 1, done[index]),
                    // A finished step needs no tap; any other may be done out of order.
                    onClick = step.run.takeIf { !done[index] && index != next },
                )
                if (done[index]) line.contentDescription = getString(R.string.step_done, getString(step.title))
                if (index == next) {
                    button(step.action, style = ButtonStyle.Filled, onClick = step.run)
                    if (index == 0 && micDenied) text(getString(R.string.mic_denied), UiR.color.of_error)
                }
            }
        }
    }

    /** The step number, or a tick once the step is finished. */
    private fun badge(number: Int, done: Boolean): View {
        val fill = if (done) UiR.color.of_primary else UiR.color.of_surface_variant
        val face = if (done) {
            ImageView(this).apply {
                setImageResource(UiR.drawable.of_ic_check)
                imageTintList = ColorStateList.valueOf(getColor(UiR.color.of_on_primary))
                scaleType = ImageView.ScaleType.CENTER
            }
        } else {
            label(number.toString(), 14f, bold = true).apply { gravity = Gravity.CENTER }
        }
        face.background = rounded(fill, radius = 16)
        return FrameLayout(this).apply {
            addView(face, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
        }
    }

    private class Step(val title: Int, val action: Int, val run: () -> Unit)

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
        micDenied = !micGranted()
        redraw()
    }

    private companion object {
        const val ASKED = "askedMic"
        const val PRACTICE = "practice"
    }
}
