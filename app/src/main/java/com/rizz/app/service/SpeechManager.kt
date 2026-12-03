package com.rizz.app.service

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import com.rizz.app.data.AiRepository
import com.rizz.app.data.RizzVoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class SpeechManager(
    private val context: Context,
    private val aiRepository: AiRepository = AiRepository()
) {
    private var localTts: TextToSpeech? = null
    private var isLocalReady = false
    private var mediaPlayer: MediaPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentSpeakJob: Job? = null

    var activeVoice: RizzVoice = RizzVoice.FLARE

    init {
        localTts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                localTts?.language = Locale.US
                isLocalReady = true
            }
        }
    }

    fun speak(
        text: String,
        voice: RizzVoice = activeVoice,
        onStateChange: ((Boolean) -> Unit)? = null
    ) {
        if (text.isBlank()) return
        stop()

        currentSpeakJob = scope.launch {
            onStateChange?.invoke(true)
            val synthesizedAudio = aiRepository.synthesizeGeminiSpeech(text, voice)
            if (synthesizedAudio.isSuccess) {
                playWavBytes(synthesizedAudio.getOrThrow()) {
                    onStateChange?.invoke(false)
                }
            } else {
                speakWithLocalFallback(text, voice)
                onStateChange?.invoke(false)
            }
        }
    }

    private fun playWavBytes(bytes: ByteArray, onComplete: () -> Unit) {
        try {
            val tempFile = File(context.cacheDir, "rizz_voice_${System.currentTimeMillis()}.wav")
            tempFile.writeBytes(bytes)

            mediaPlayer = MediaPlayer().apply {
                setDataSource(tempFile.absolutePath)
                setOnCompletionListener {
                    tempFile.delete()
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    tempFile.delete()
                    onComplete()
                    true
                }
                prepare()
                start()
            }
        } catch (_: Exception) {
            onComplete()
        }
    }

    private fun speakWithLocalFallback(text: String, voice: RizzVoice) {
        if (!isLocalReady) return
        val cleanText = text
            .replace(Regex("[*#`_]"), "")
            .replace(Regex("\\[.*?]"), "")
            .trim()
        localTts?.setPitch(voice.fallbackPitch)
        localTts?.setSpeechRate(voice.fallbackRate)
        localTts?.speak(
            cleanText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "RIZZ_FALLBACK_${System.currentTimeMillis()}"
        )
    }

    fun stop() {
        currentSpeakJob?.cancel()
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        localTts?.stop()
    }

    fun shutdown() {
        stop()
        scope.cancel()
        localTts?.shutdown()
    }
}
