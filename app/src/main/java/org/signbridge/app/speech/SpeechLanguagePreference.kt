package org.signbridge.app.speech

import android.content.Context
import androidx.core.content.edit

/** Remembers the user's [SpeechLanguage] choice between launches. Null until one is chosen. */
class SpeechLanguagePreference(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun get(): SpeechLanguage? =
        prefs.getString(KEY, null)?.let { name -> SpeechLanguage.entries.firstOrNull { it.name == name } }

    fun set(language: SpeechLanguage) {
        prefs.edit { putString(KEY, language.name) }
    }

    private companion object {
        const val FILE = "speech"
        const val KEY = "language"
    }
}
