package com.rizz.app.service

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.rizz.app.data.AiRepository
import com.rizz.app.data.RizzVoice
import com.rizz.app.data.VoicePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class SpeechManager(
    context: Context,
    private val aiRepository: AiRepository = AiRepository()
) {
    private val appContext: Context = context.applicationContext
    private var localTts: TextToSpeech? = null
    @Volatile
    private var isLocalReady = false

    private var mediaPlayer: MediaPlayer? = null
    private var currentTempFile: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var currentSpeakJob: Job? = null
    private var playbackGeneration: Long = 0L
    private var activeStateCallback: ((Boolean) -> Unit)? = null

    var activeVoice: RizzVoice = VoicePreferences.getSavedVoice(appContext)
        private set

    init {
        cleanupStaleAudioCache()

        localTts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                localTts?.language = Locale.US
                localTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        handleLocalTtsFinished(utteranceId)
                    }

                    @Deprecated("Deprecated in API 21")
                    override fun onError(utteranceId: String?) {
                        handleLocalTtsFinished(utteranceId)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        Log.w(TAG, "Local TTS error code=$errorCode utterance=$utteranceId")
                        handleLocalTtsFinished(utteranceId)
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        handleLocalTtsFinished(utteranceId)
                    }
                })
                isLocalReady = true
            } else {
                Log.w(TAG, "Local TextToSpeech init failed with status=$status")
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
        if (text.isBlank()) {
            onStateChange?.invoke(false)
            return
        }

        val lockedVoice = voice ?: VoicePreferences.getSavedVoice(appContext)
        setVoice(lockedVoice)

        stopInternal()

        val gen = playbackGeneration
        activeStateCallback = onStateChange
        onStateChange?.invoke(true)

        currentSpeakJob = scope.launch {
            if (gen != playbackGeneration) return@launch

            val synthesizedAudio = aiRepository.synthesizeGeminiSpeech(text, lockedVoice)
            if (gen != playbackGeneration) return@launch

            if (synthesizedAudio.isSuccess) {
                playWavBytes(gen, synthesizedAudio.getOrThrow())
            } else {
                val reason = synthesizedAudio.exceptionOrNull()?.message ?: "Unknown error"
                Log.w(TAG, "Gemini TTS failed ($reason); falling back to local TTS.")
                speakWithLocalFallback(text, lockedVoice, gen)
            }
        }
    }

    private suspend fun playWavBytes(gen: Long, bytes: ByteArray) {
        val tempFile = try {
            withContext(Dispatchers.IO) {
                File(
                    appContext.cacheDir,
                    "${CACHE_PREFIX}${gen}_${System.currentTimeMillis()}.wav"
                ).apply {
                    writeBytes(bytes)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing TTS audio cache file", e)
            notifyFinishedIfCurrent(gen)
            return
        }

        if (gen != playbackGeneration) {
            withContext(Dispatchers.IO) { tempFile.delete() }
            return
        }

        try {
            releasePlayerOnly()
            currentTempFile = tempFile

            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(tempFile.absolutePath)
                setOnPreparedListener { mp ->
                    if (gen == playbackGeneration && mediaPlayer === mp) {
                        mp.start()
                    } else {
                        releasePlayerOnly()
                    }
                }
                setOnCompletionListener {
                    releasePlayerOnly()
                    notifyFinishedIfCurrent(gen)
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer playback error what=$what extra=$extra")
                    releasePlayerOnly()
                    notifyFinishedIfCurrent(gen)
                    true
                }
                prepareAsync()
            }
            mediaPlayer = player
        } catch (e: Exception) {
            Log.e(TAG, "Failed starting MediaPlayer", e)
            releasePlayerOnly()
            notifyFinishedIfCurrent(gen)
        }
    }

    private fun speakWithLocalFallback(text: String, voice: RizzVoice, gen: Long) {
        val tts = localTts
        if (!isLocalReady || tts == null) {
            notifyFinishedIfCurrent(gen)
            return
        }

        val cleanText = text
            .replace(Regex("[*#`_]"), "")
            .replace(Regex("\\[.*?]"), "")
            .replace(Regex("[\\p{So}\\p{Cn}\\uFE0F\\u200D]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (cleanText.isEmpty()) {
            notifyFinishedIfCurrent(gen)
            return
        }

        val chosenVoice = selectDistinctFallbackVoice(tts, voice)
        if (chosenVoice != null) {
            try {
                tts.voice = chosenVoice
            } catch (e: Exception) {
                Log.w(TAG, "Could not assign local voice ${chosenVoice.name}", e)
            }
        } else {
            tts.language = Locale.US
        }

        tts.setPitch(voice.fallbackPitch)
        tts.setSpeechRate(voice.fallbackRate)

        val utteranceId = "${UTTERANCE_PREFIX}${gen}_${System.currentTimeMillis()}"
        val result = tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            Log.e(TAG, "Local TextToSpeech.speak() returned ERROR")
            notifyFinishedIfCurrent(gen)
        }
    }

    private fun selectDistinctFallbackVoice(tts: TextToSpeech, voice: RizzVoice): Voice? {
        val englishVoices = try {
            tts.voices
                ?.filter {
                    !it.isNetworkConnectionRequired &&
                        it.locale?.language.equals("en", ignoreCase = true) &&
                        it.features?.contains("notInstalled") != true
                }
                ?.sortedWith(
                    compareByDescending<Voice> { it.quality }
                        .thenBy { it.name }
                )
        } catch (_: Exception) {
            null
        }.orEmpty()

        if (englishVoices.isEmpty()) return null

        val index = when (voice) {
            RizzVoice.FLARE -> 0
            RizzVoice.GLOW -> (englishVoices.size / 3).coerceAtMost(englishVoices.lastIndex)
            RizzVoice.MIDNIGHT -> ((englishVoices.size * 2) / 3).coerceAtMost(englishVoices.lastIndex)
            RizzVoice.SILK -> englishVoices.lastIndex
        }
        return englishVoices.getOrNull(index)
    }

    private fun handleLocalTtsFinished(utteranceId: String?) {
        val gen = utteranceId
            ?.removePrefix(UTTERANCE_PREFIX)
            ?.substringBefore('_')
            ?.toLongOrNull()
            ?: return

        scope.launch {
            notifyFinishedIfCurrent(gen)
        }
    }

    private fun notifyFinishedIfCurrent(gen: Long) {
        if (gen == playbackGeneration) {
            activeStateCallback?.invoke(false)
            activeStateCallback = null
        }
    }

    private fun releasePlayerOnly() {
        try {
            mediaPlayer?.setOnPreparedListener(null)
            mediaPlayer?.setOnCompletionListener(null)
            mediaPlayer?.setOnErrorListener(null)
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null

        val fileToDelete = currentTempFile
        currentTempFile = null
        if (fileToDelete != null && fileToDelete.exists()) {
            fileToDelete.delete()
        }
    }

    private fun cleanupStaleAudioCache() {
        scope.launch(Dispatchers.IO) {
            try {
                appContext.cacheDir.listFiles { file ->
                    file.name.startsWith(CACHE_PREFIX) && file.name.endsWith(".wav")
                }?.forEach { it.delete() }
            } catch (_: Exception) {
            }
        }
    }

    private fun stopInternal() {
        playbackGeneration++
        currentSpeakJob?.cancel()
        currentSpeakJob = null
        releasePlayerOnly()
        try {
            localTts?.stop()
        } catch (_: Exception) {
        }
        activeStateCallback?.invoke(false)
        activeStateCallback = null
    }

    fun stop() {
        stopInternal()
    }

    fun shutdown() {
        stopInternal()
        scope.cancel()
        try {
            localTts?.shutdown()
        } catch (_: Exception) {
        }
        localTts = null
        isLocalReady = false
    }

    private companion object {
        const val TAG = "SpeechManager"
        const val CACHE_PREFIX = "rizz_voice_"
        const val UTTERANCE_PREFIX = "RIZZ_"
    }
}