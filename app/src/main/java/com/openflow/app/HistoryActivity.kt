package com.openflow.app

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.view.Gravity
import com.openflow.ui.ButtonStyle
import com.openflow.ui.dp
import com.openflow.ui.R as UiR
import java.text.DateFormat
import java.util.Date

/** Off by default, with "delete all" on the same screen (P12). */
class HistoryActivity : ScreenActivity() {

    override val screenTitle = R.string.history

    override fun build() {
        val entries = app.userStore.history()
        card {
            text(getString(R.string.history_help))
            toggle(R.string.history_keep, app.settings.historyEnabled) { app.settings.historyEnabled = it }
            button(R.string.history_delete_all, enabled = entries.isNotEmpty(), style = ButtonStyle.Danger) {
                AlertDialog.Builder(this)
                    .setMessage(R.string.history_delete_all_confirm)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.history_delete_all) { _, _ ->
                        app.userStore.clearHistory()
                        redraw()
                    }
                    .show()
            }
        }
        if (entries.isEmpty()) {
            text(getString(R.string.history_empty)).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(24), 0, 0)
            }
        }
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        for (entry in entries) {
            card {
                add(label(format.format(Date(entry.timeMillis)), 13f, UiR.color.of_text_secondary))
                text(entry.text, UiR.color.of_text).setTextIsSelectable(true)
                button(R.string.copy) {
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), entry.text))
                }
                button(R.string.delete, style = ButtonStyle.Danger) {
                    app.userStore.deleteHistory(entry.id)
                    redraw()
                }
            }
        }
    }
}
