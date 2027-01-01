package com.openflow.data

import android.content.Context

/** User preferences. Everything that can send or keep data is off by default. */
class Settings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var language: String
        get() = prefs.getString("language", "en") ?: "en"
        set(v) = prefs.edit().putString("language", v).apply()

    var spokenCommands: Boolean
        get() = prefs.getBoolean("spokenCommands", true)
        set(v) = prefs.edit().putBoolean("spokenCommands", v).apply()

    var removeFillers: Boolean
        get() = prefs.getBoolean("removeFillers", true)
        set(v) = prefs.edit().putBoolean("removeFillers", v).apply()

    var useDictionary: Boolean
        get() = prefs.getBoolean("useDictionary", true)
        set(v) = prefs.edit().putBoolean("useDictionary", v).apply()

    var useSnippets: Boolean
        get() = prefs.getBoolean("useSnippets", true)
        set(v) = prefs.edit().putBoolean("useSnippets", v).apply()

    var historyEnabled: Boolean
        get() = prefs.getBoolean("history", false)
        set(v) = prefs.edit().putBoolean("history", v).apply()

    var polishEnabled: Boolean
        get() = prefs.getBoolean("polish", false)
        set(v) = prefs.edit().putBoolean("polish", v).apply()

    var polishUrl: String
        get() = prefs.getString("polishUrl", "") ?: ""
        set(v) = prefs.edit().putString("polishUrl", v).apply()

    var polishModel: String
        get() = prefs.getString("polishModel", "") ?: ""
        set(v) = prefs.edit().putString("polishModel", v).apply()

    var polishTone: String
        get() = prefs.getString("polishTone", "light") ?: "light"
        set(v) = prefs.edit().putString("polishTone", v).apply()

    /** Phase 5.1: optional tinylid detection among installed languages; off by default. */
    var detectLanguage: Boolean
        get() = prefs.getBoolean("detectLanguage", false)
        set(v) = prefs.edit().putBoolean("detectLanguage", v).apply()

    /** The exact address the user agreed to send text to; any change asks again (P5). */
    var polishConsentUrl: String
        get() = prefs.getString("polishConsentUrl", "") ?: ""
        set(v) = prefs.edit().putString("polishConsentUrl", v).apply()
}
