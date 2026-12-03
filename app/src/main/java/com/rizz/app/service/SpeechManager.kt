package com.rizz.app.service

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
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
    private var playbackGeneration: Long = 0L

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

        currentSpeakJob?.cancel()
        releasePlayerOnly()
        localTts?.stop()

        val gen = ++playbackGeneration

        currentSpeakJob = scope.launch {
            if (gen != playbackGeneration) return@launch
            onStateChange?.invoke(true)

            val synthesizedAudio = aiRepository.synthesizeGeminiSpeech(text, lockedVoice)
            if (gen != playbackGeneration) {
                onStateChange?.invoke(false)
                return@launch
            }

            if (synthesizedAudio.isSuccess) {
                playWavBytes(gen, synthesizedAudio.getOrThrow()) {
                    if (gen == playbackGeneration) {
                        onStateChange?.invoke(false)
                    }
                }
            } else {
                speakWithLocalFallback(text, lockedVoice)
                if (gen == playbackGeneration) {
                    onStateChange?.invoke(false)
                }
            }
        }
    }

    private fun selectDistinctFallbackVoice(voice: RizzVoice): Voice? {
        val tts = localTts ?: return null
        val voices = try {
            tts.voices?.filter { !it.isNetworkConnectionRequired }?.sortedBy { it.name }
        } catch (_: Exception) {
            null
        }.orEmpty()

        if (voices.isEmpty()) return null

        val index = when (voice) {
            RizzVoice.FLARE -> 0
            RizzVoice.GLOW -> voices.size / 3
            RizzVoice.MIDNIGHT -> (voices.size * 2) / 3
            RizzVoice.SILK -> (voices.size - 1).coerceAtLeast(0)
        }
        return voices.getOrNull(index)
    }

    private fun playWavBytes(gen: Long, bytes: ByteArray, onComplete: () -> Unit) {
        try {
            if (gen != playbackGeneration) {
                onComplete()
                return
            }
            releasePlayerOnly()
            val tempFile = File(appContext.cacheDir, "rizz_voice_${gen}_${System.currentTimeMillis()}.wav")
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
                if (gen == playbackGeneration) {
                    start()
                } else {
                    tempFile.delete()
                    release()
                    onComplete()
                }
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

        val chosenVoice = selectDistinctFallbackVoice(voice)
        if (chosenVoice != null) {
            try {
                localTts?.voice = chosenVoice
            } catch (_: Exception) {
            }
        }

        localTts?.setPitch(voice.fallbackPitch)
        localTts?.setSpeechRate(voice.fallbackRate)
        localTts?.speak(
            cleanText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "RIZZ_${voice.name}_${System.currentTimeMillis()}"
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
        playbackGeneration++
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
