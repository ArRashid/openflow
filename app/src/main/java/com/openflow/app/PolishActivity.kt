package com.openflow.app

import android.app.AlertDialog
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.openflow.ui.ButtonStyle
import com.openflow.ui.R as UiR
import com.openflow.llm.OpenAiPolisher
import com.openflow.llm.Prompt

/** Opt-in AI polish: nothing is sent until the user agrees to the exact address. */
class PolishActivity : ScreenActivity() {

    override val screenTitle = R.string.polish
    private var note = ""

    override fun build() {
        val settings = app.settings
        card {
            text(getString(R.string.polish_help))
            text(getString(if (app.polishReady()) R.string.polish_on else R.string.polish_off), UiR.color.of_text)
        }
        card { form() }
        card {
            button(R.string.polish_test, enabled = app.polishReady()) { test() }
            button(
                R.string.polish_disable,
                enabled = settings.polishEnabled || app.vault.hasKey,
                style = ButtonStyle.Danger,
            ) {
                settings.polishEnabled = false
                settings.polishConsentUrl = ""
                app.vault.save("")
                show(getString(R.string.polish_removed))
            }
            if (note.isNotEmpty()) text(note, UiR.color.of_text)
        }
    }

    private fun form() {
        val settings = app.settings
        val url = field(
            R.string.polish_url,
            settings.polishUrl,
            EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI,
        )
        val model = field(R.string.polish_model, settings.polishModel)
        val key = field(
            if (app.vault.hasKey) R.string.polish_key_saved else R.string.polish_key,
            type = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD,
        )

        val tone = Prompt.Tone.entries.firstOrNull { it.name.equals(settings.polishTone, true) } ?: Prompt.Tone.LIGHT
        val tones = resources.getStringArray(R.array.polish_tones)
        // Updates only its own line, so what is typed but not yet saved stays.
        lateinit var toneRow: LinearLayout
        toneRow = row(getString(R.string.polish_tone), tones[tone.ordinal]) {
            AlertDialog.Builder(this)
                .setItems(tones) { _, i ->
                    settings.polishTone = Prompt.Tone.entries[i].name.lowercase()
                    ((toneRow.getChildAt(0) as LinearLayout).getChildAt(1) as TextView).text = tones[i]
                }
                .show()
        }

        button(R.string.polish_save, style = ButtonStyle.Filled) {
            val address = url.text.toString().trim()
            if (!OpenAiPolisher.isSecure(address) || model.text.isBlank()) {
                show(getString(R.string.polish_invalid))
                return@button
            }
            val apiKey = key.text.toString().trim()
            val apply = {
                // A key saved for one provider must never be sent to another.
                if (address != settings.polishUrl) app.vault.save("")
                if (apiKey.isNotEmpty()) app.vault.save(apiKey)
                settings.polishUrl = address
                settings.polishModel = model.text.toString().trim()
                settings.polishConsentUrl = address
                settings.polishEnabled = true
                show(getString(R.string.polish_saved))
            }
            if (address == settings.polishConsentUrl) {
                apply()
            } else {
                AlertDialog.Builder(this)
                    .setTitle(R.string.polish_consent_title)
                    .setMessage(getString(R.string.polish_consent, address))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.polish_agree) { _, _ -> apply() }
                    .show()
            }
        }
    }

    private fun show(message: String) {
        note = message
        redraw()
    }

    /** Sends a fixed sample, never the user's own text. */
    private fun test() {
        show(getString(R.string.polish_testing))
        val polisher = app.newPolisher(timeoutMillis = 15_000)
        Thread {
            val result = polisher.polish(getString(R.string.polish_sample))
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                show(
                    result.fold(
                        onSuccess = { getString(R.string.polish_test_ok, it) },
                        onFailure = { getString(R.string.polish_test_failed, it.message.orEmpty()) },
                    ),
                )
            }
        }.start()
    }
}
