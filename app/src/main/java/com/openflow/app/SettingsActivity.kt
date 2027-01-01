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
        button(
            getString(R.string.settings_language, current?.let { displayName(it) } ?: getString(R.string.none)),
            enabled = languages.size > 1,
        ) {
            AlertDialog.Builder(this)
                .setItems(languages.map { displayName(it) }.toTypedArray()) { _, i ->
                    settings.language = languages[i]
                    redraw()
                }
                .show()
        }
        open(R.string.packs, PacksActivity::class.java)

        heading(getString(R.string.settings_cleanup))
        toggle(R.string.settings_commands, settings.spokenCommands) { settings.spokenCommands = it }
        toggle(R.string.settings_fillers, settings.removeFillers) { settings.removeFillers = it }
        toggle(R.string.settings_dictionary, settings.useDictionary) { settings.useDictionary = it }
        button(R.string.dictionary) { startActivity(EntriesActivity.dictionary(this)) }
        toggle(R.string.settings_snippets, settings.useSnippets) { settings.useSnippets = it }
        button(R.string.snippets) { startActivity(EntriesActivity.snippets(this)) }

        heading(getString(R.string.settings_more))
        bubbleSection()
        open(R.string.history, HistoryActivity::class.java)
        open(R.string.polish, PolishActivity::class.java)
        open(R.string.licences, LicencesActivity::class.java)
    }

    private fun open(label: Int, target: Class<*>) {
        button(label) { startActivity(Intent(this, target)) }
    }

    private fun displayName(code: String) = Locale.forLanguageTag(code).displayLanguage.ifEmpty { code }
}
