package com.rizz.app.data

import android.content.Context
import android.content.SharedPreferences

object VoicePreferences {
    private const val PREFS_NAME = "rizz_persistent_prefs"
    private const val KEY_VOICE_NAME = "selected_rizz_voice"
    private const val KEY_LANGUAGE_NAME = "selected_rizz_language"

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getSavedVoice(context: Context): RizzVoice {
        val savedName = prefs(context).getString(KEY_VOICE_NAME, null)
        if (savedName.isNullOrBlank()) return RizzVoice.FLARE
        return enumValues<RizzVoice>().firstOrNull {
            it.name.equals(savedName, ignoreCase = true)
        } ?: RizzVoice.FLARE
    }

    fun saveVoice(context: Context, voice: RizzVoice) {
        prefs(context)
            .edit()
            .putString(KEY_VOICE_NAME, voice.name)
            .apply()
    }

    fun getSavedLanguage(context: Context): RizzLanguage {
        val savedName = prefs(context).getString(KEY_LANGUAGE_NAME, null)
        if (savedName.isNullOrBlank()) {
            return SupportedLanguages.ALL.first()
        }
        return SupportedLanguages.ALL.firstOrNull {
            it.name.equals(savedName, ignoreCase = true)
        } ?: SupportedLanguages.ALL.first()
    }

    fun saveLanguage(context: Context, language: RizzLanguage) {
        prefs(context)
            .edit()
            .putString(KEY_LANGUAGE_NAME, language.name)
            .apply()
    }
}