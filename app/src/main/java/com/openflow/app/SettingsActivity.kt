package com.openflow.app

import android.app.AlertDialog
import android.content.Intent
import java.util.Locale

class SettingsActivity : ScreenActivity() {

    override val screenTitle = R.string.settings

    override fun build() {
        val settings = app.settings
        val languages = app.packs.languages()
        val current = settings.language.takeIf { it in languages } ?: languages.firstOrNull()
        heading(getString(R.string.settings_dictation))
        card(top = 8) {
            row(
                getString(R.string.settings_language),
                current?.let { displayName(it) } ?: getString(R.string.none),
                enabled = languages.size > 1,
                onClick = {
                    AlertDialog.Builder(this)
                        .setItems(languages.map { displayName(it) }.toTypedArray()) { _, i ->
                            settings.language = languages[i]
                            redraw()
                        }
                        .show()
                },
            )
            open(R.string.packs, PacksActivity::class.java)
            toggle(R.string.settings_detect_language, settings.detectLanguage) { settings.detectLanguage = it }
        }

        heading(getString(R.string.settings_cleanup))
        card(top = 8) {
            toggle(R.string.settings_commands, settings.spokenCommands) { settings.spokenCommands = it }
            toggle(R.string.settings_fillers, settings.removeFillers) { settings.removeFillers = it }
            toggle(R.string.settings_dictionary, settings.useDictionary) { settings.useDictionary = it }
            row(getString(R.string.dictionary)) { startActivity(EntriesActivity.dictionary(this)) }
            toggle(R.string.settings_snippets, settings.useSnippets) { settings.useSnippets = it }
            row(getString(R.string.snippets)) { startActivity(EntriesActivity.snippets(this)) }
        }

        bubbleSection()
        heading(getString(R.string.settings_more))
        card(top = 8) {
            open(R.string.history, HistoryActivity::class.java)
            open(R.string.polish, PolishActivity::class.java)
            open(R.string.licences, LicencesActivity::class.java)
        }
    }

    private fun open(label: Int, target: Class<*>) {
        row(getString(label)) { startActivity(Intent(this, target)) }
    }

    private fun displayName(code: String) = Locale.forLanguageTag(code).displayLanguage.ifEmpty { code }
}
