package com.rizz.app.data

import android.content.Context

object VoicePreferences {
    private const val PREFS_NAME = "rizz_persistent_prefs"
    private const val KEY_VOICE_NAME = "selected_rizz_voice"
    private const val KEY_LANGUAGE_NAME = "selected_rizz_language"

    fun getSavedVoice(context: Context): RizzVoice {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_VOICE_NAME, RizzVoice.FLARE.name)
        return try {
            RizzVoice.valueOf(saved ?: RizzVoice.FLARE.name)
        } catch (_: Exception) {
            RizzVoice.FLARE
        }
    }

    fun saveVoice(context: Context, voice: RizzVoice) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VOICE_NAME, voice.name)
            .apply()
    }

    fun getSavedLanguage(context: Context): RizzLanguage {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedName = prefs.getString(KEY_LANGUAGE_NAME, null)
        return SupportedLanguages.ALL.firstOrNull { it.name == savedName }
            ?: SupportedLanguages.ALL.first()
    }

    fun saveLanguage(context: Context, language: RizzLanguage) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE_NAME, language.name)
            .apply()
    }
}
