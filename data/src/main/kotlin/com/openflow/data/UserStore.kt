package com.openflow.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Dictionary, snippets and optional history. App backup is disabled, so none of it leaves. */
class UserStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "user.db", null, 1) {

    enum class Table { words, snippets }

    data class Pair(val id: Long, val key: String, val value: String)

    data class HistoryEntry(val id: Long, val timeMillis: Long, val text: String)

    override fun onCreate(db: SQLiteDatabase) {
        for (table in Table.entries) {
            db.execSQL("CREATE TABLE ${table.name} (id INTEGER PRIMARY KEY, k TEXT NOT NULL UNIQUE COLLATE NOCASE, v TEXT NOT NULL)")
        }
        db.execSQL("CREATE TABLE history (id INTEGER PRIMARY KEY, time INTEGER NOT NULL, text TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun entries(table: Table): List<Pair> =
        readableDatabase.rawQuery("SELECT id, k, v FROM ${table.name} ORDER BY k", null).use { c ->
            buildList { while (c.moveToNext()) add(Pair(c.getLong(0), c.getString(1), c.getString(2))) }
        }

    fun put(table: Table, key: String, value: String) {
        val row = ContentValues().apply {
            put("k", key.trim())
            put("v", value)
        }
        writableDatabase.insertWithOnConflict(table.name, null, row, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun delete(table: Table, id: Long) {
        writableDatabase.delete(table.name, "id = ?", arrayOf(id.toString()))
    }

    fun addHistory(text: String, nowMillis: Long) {
        writableDatabase.insert("history", null, ContentValues().apply {
            put("time", nowMillis)
            put("text", text)
        })
        writableDatabase.execSQL(
            "DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY id DESC LIMIT $HISTORY_LIMIT)",
        )
    }

    fun history(): List<HistoryEntry> =
        readableDatabase.rawQuery("SELECT id, time, text FROM history ORDER BY id DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(HistoryEntry(c.getLong(0), c.getLong(1), c.getString(2))) }
        }

    fun deleteHistory(id: Long) {
        writableDatabase.delete("history", "id = ?", arrayOf(id.toString()))
    }

    fun clearHistory() {
        writableDatabase.delete("history", null, null)
    }

    private companion object {
        const val HISTORY_LIMIT = 500
    }
}
