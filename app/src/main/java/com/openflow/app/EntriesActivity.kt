package com.openflow.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import com.openflow.data.UserStore

/** Edits the personal dictionary or the snippets: both are "say this, get that" lists. */
class EntriesActivity : ScreenActivity() {

    private var table = UserStore.Table.words

    override val screenTitle: Int
        get() = if (table == UserStore.Table.words) R.string.dictionary else R.string.snippets

    override fun onCreate(savedInstanceState: Bundle?) {
        table = UserStore.Table.valueOf(intent.getStringExtra(TABLE) ?: UserStore.Table.words.name)
        super.onCreate(savedInstanceState)
    }

    override fun build() {
        val words = table == UserStore.Table.words
        text(getString(if (words) R.string.dictionary_help else R.string.snippets_help))
        val key = field(if (words) R.string.dictionary_spoken else R.string.snippets_trigger)
        val value = field(
            if (words) R.string.dictionary_written else R.string.snippets_body,
            type = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE,
        )
        button(R.string.save) {
            if (key.text.isNotBlank() && value.text.isNotBlank()) {
                app.userStore.put(table, key.text.toString(), value.text.toString())
                redraw()
            }
        }
        for (entry in app.userStore.entries(table)) {
            text(getString(R.string.entry, entry.key, entry.value))
            button(getString(R.string.delete_named, entry.key)) {
                app.userStore.delete(table, entry.id)
                redraw()
            }
        }
    }

    companion object {
        private const val TABLE = "table"

        private fun intent(context: Context, table: UserStore.Table) =
            Intent(context, EntriesActivity::class.java).putExtra(TABLE, table.name)

        fun dictionary(context: Context) = intent(context, UserStore.Table.words)

        fun snippets(context: Context) = intent(context, UserStore.Table.snippets)
    }
}
