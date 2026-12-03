package com.rizz.app.service

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import com.rizz.app.data.AiRepository
import com.rizz.app.data.RizzVoice
import com.rizz.app.data.VoicePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class SpeechManager(
    context: Context,
    private val aiRepository: AiRepository = AiRepository()
) {
    private val appContext: Context = context.applicationContext
    private var localTts: TextToSpeech? = null
    private var isLocalReady = false
    private var mediaPlayer: MediaPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentSpeakJob: Job? = null

    var activeVoice: RizzVoice = VoicePreferences.getSavedVoice(appContext)
        private set

    init {
        localTts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                localTts?.language = Locale.US
                isLocalReady = true
            }
        }
    }

    fun setVoice(voice: RizzVoice) {
        activeVoice = voice
        VoicePreferences.saveVoice(appContext, voice)
    }

    fun speak(
        text: String,
        voice: RizzVoice? = null,
        onStateChange: ((Boolean) -> Unit)? = null
    ) {
        if (text.isBlank()) return
        val lockedVoice = voice ?: VoicePreferences.getSavedVoice(appContext)
        setVoice(lockedVoice)
        stop()

        currentSpeakJob = scope.launch {
            onStateChange?.invoke(true)
            val synthesizedAudio = aiRepository.synthesizeGeminiSpeech(text, lockedVoice)
            if (synthesizedAudio.isSuccess) {
                playWavBytes(synthesizedAudio.getOrThrow()) {
                    onStateChange?.invoke(false)
                }
            } else {
                speakWithLocalFallback(text, lockedVoice)
                onStateChange?.invoke(false)
            }
        }
    }

    private fun playWavBytes(bytes: ByteArray, onComplete: () -> Unit) {
        try {
            releasePlayerOnly()
            val tempFile = File(appContext.cacheDir, "rizz_voice_${System.currentTimeMillis()}.wav")
            tempFile.writeBytes(bytes)

            mediaPlayer = MediaPlayer().apply {
                setDataSource(tempFile.absolutePath)
                setOnCompletionListener {
                    tempFile.delete()
                    releasePlayerOnly()
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    tempFile.delete()
                    releasePlayerOnly()
                    onComplete()
                    true
                }
                prepare()
                start()
            }
        } catch (_: Exception) {
            releasePlayerOnly()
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
            "RIZZ_LOCKED_${voice.name}_${System.currentTimeMillis()}"
        )
    }

    private fun releasePlayerOnly() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    fun stop() {
        currentSpeakJob?.cancel()
        releasePlayerOnly()
        localTts?.stop()
    }

    fun shutdown() {
        stop()
        scope.cancel()
        localTts?.shutdown()
    }
}
