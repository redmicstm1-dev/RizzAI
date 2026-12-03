package com.rizz.app.service

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class SpeechManager(context: Context) {
    private var tts: TextToSpeech? = null
    private var isReady = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setPitch(0.92f)      // Slightly deeper, calm charismatic tone
                tts?.setSpeechRate(0.96f) // Smooth, unhurried delivery
                isReady = true
            }
        }
    }

    fun speak(text: String) {
        if (!isReady || text.isBlank()) return
        val cleanText = text
            .replace(Regex("[*#`_]"), "")
            .replace(Regex("\\[.*?]"), "")
            .trim()
        tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "RIZZ_TTS_${System.currentTimeMillis()}")
    }

    fun stop() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
    }
}