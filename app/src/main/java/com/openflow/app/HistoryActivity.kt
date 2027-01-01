package com.openflow.app

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import java.text.DateFormat
import java.util.Date

/** Off by default, with "delete all" on the same screen (P12). */
class HistoryActivity : ScreenActivity() {

    override val screenTitle = R.string.history

    override fun build() {
        text(getString(R.string.history_help))
        toggle(R.string.history_keep, app.settings.historyEnabled) { app.settings.historyEnabled = it }
        val entries = app.userStore.history()
        button(R.string.history_delete_all, enabled = entries.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setMessage(R.string.history_delete_all_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.history_delete_all) { _, _ ->
                    app.userStore.clearHistory()
                    redraw()
                }
                .show()
        }
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        for (entry in entries) {
            heading(format.format(Date(entry.timeMillis)), 13f)
            text(entry.text)
            button(R.string.copy) {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), entry.text))
            }
            button(R.string.delete) {
                app.userStore.deleteHistory(entry.id)
                redraw()
            }
        }
    }
}
