package com.rizz.app.data

import android.util.Base64
import com.rizz.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

data class ChatMessage(
    val id: String = System.nanoTime().toString(),
    val text: String,
    val isUser: Boolean,
    val tag: String? = null
)

data class DualTranslation(
    val translatedInput: String,
    val translatedOutput: String
)

enum class RizzVoice(
    val displayName: String,
    val subtitle: String,
    val geminiVoiceName: String,
    val fallbackPitch: Float,
    val fallbackRate: Float
) {
    FLARE(
        displayName = "Flare",
        subtitle = "Bold • Warm • Magnetic",
        geminiVoiceName = "Orus",
        fallbackPitch = 0.92f,
        fallbackRate = 0.96f
    ),
    GLOW(
        displayName = "Glow",
        subtitle = "Velvet • Radiant • Intimate",
        geminiVoiceName = "Aoede",
        fallbackPitch = 1.04f,
        fallbackRate = 0.95f
    ),
    MIDNIGHT(
        displayName = "Midnight",
        subtitle = "Deep • Calm • Commanding",
        geminiVoiceName = "Charon",
        fallbackPitch = 0.84f,
        fallbackRate = 0.93f
    ),
    SILK(
        displayName = "Silk",
        subtitle = "Soft • Breathy • Seductive",
        geminiVoiceName = "Enceladus",
        fallbackPitch = 0.90f,
        fallbackRate = 0.94f
    )
}

class AiRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val geminiTextModels = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash"
    )

    private val geminiTtsModels = listOf(
        "gemini-2.5-flash-tts",
        "gemini-2.5-flash-preview-tts",
        "gemini-2.5-flash-lite-preview-tts"
    )

    private val groqModels = listOf(
        "llama-3.1-8b-instant",
        "openai/gpt-oss-20b",
        "openai/gpt-oss-120b",
        "llama-3.3-70b-versatile"
    )

    suspend fun generateRizz(
        history: List<ChatMessage>,
        mood: RizzMood
    ): Result<String> = withContext(Dispatchers.IO) {
        val basePrompt = RizzPersonaEngine.buildSystemPrompt(mood)
        val systemPrompt = """
            $basePrompt

            STRICT OUTPUT RULE:
            - Output ONLY ONE single, intentional, high-impact response.
            - Never give options, numbered lists, alternatives, or explanations.
            - Write one sharp, natural message ready to send immediately.
        """.trimIndent()

        val boundedHistory = history.takeLast(6).map { msg ->
            msg.copy(
                text = if (msg.text.length > 1800) {
                    msg.text.take(1800) + "..."
                } else {
                    msg.text
                }
            )
        }

        val errors = mutableListOf<String>()

        if (BuildConfig.GEMINI_API_KEY.isNotBlank()) {
            for (model in geminiTextModels) {
                val res = callGeminiText(model, systemPrompt, boundedHistory)
                if (res.isSuccess) return@withContext Result.success(singleResponseOnly(res.getOrThrow()))
                errors.add(res.exceptionOrNull()?.message ?: "$model failed")
            }
        } else {
            errors.add("GEMINI_API_KEY missing")
        }

        if (BuildConfig.GROQ_API_KEY.isNotBlank()) {
            for (model in groqModels) {
                val groqResult = callGroq(model, systemPrompt, boundedHistory)
                if (groqResult.isSuccess) return@withContext Result.success(singleResponseOnly(groqResult.getOrThrow()))
                errors.add(groqResult.exceptionOrNull()?.message ?: "$model failed")
            }
        }

        Result.failure(Exception("Signal dropped (${errors.joinToString(" | ")}). Tap again to retry."))
    }

    private fun singleResponseOnly(raw: String): String {
        val trimmed = raw.trim()
        val firstBlock = trimmed.split(Regex("\\n\\s*\\n")).firstOrNull()?.trim().orEmpty()
        return firstBlock.ifEmpty { trimmed }
            .replace(Regex("^(Option\\s*1[:.-]?|1\\.\\s*|Reply[:.-]?\\s*)", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    suspend fun translateText(
        text: String,
        language: RizzLanguage
    ): Result<String> = withContext(Dispatchers.IO) {
        val systemPrompt = """
            You are Rizz's cultural and emotional translator.
            Translate the user's text into ${language.name}.
            Style & Cultural Nuance: ${language.styleHint}.
            CRITICAL RULES:
            - Preserve the exact flirting subtext, emotional warmth, slang, humor, and romantic rhythm.
            - Never produce stiff textbook translations.
            - Output ONLY the translated text—no explanations or quotes.
        """.trimIndent()

        val boundedInput = if (text.length > 2200) text.take(2200) else text
        val singleMessage = listOf(ChatMessage(text = boundedInput, isUser = true))
        val errors = mutableListOf<String>()

        if (BuildConfig.GEMINI_API_KEY.isNotBlank()) {
            for (model in geminiTextModels) {
                val res = callGeminiText(model, systemPrompt, singleMessage)
                if (res.isSuccess) return@withContext res
                errors.add(res.exceptionOrNull()?.message ?: "$model failed")
            }
        }

        if (BuildConfig.GROQ_API_KEY.isNotBlank()) {
            for (model in groqModels) {
                val res = callGroq(model, systemPrompt, singleMessage)
                if (res.isSuccess) return@withContext res
                errors.add(res.exceptionOrNull()?.message ?: "$model failed")
            }
        }

        Result.failure(Exception("Translation dropped (${errors.joinToString(" | ")})."))
    }

    suspend fun translateBothSides(
        receivedMessage: String,
        generatedResponse: String,
        language: RizzLanguage
    ): Result<DualTranslation> = withContext(Dispatchers.IO) {
        val translatedIn = translateText(receivedMessage, language)
        if (translatedIn.isFailure) {
            return@withContext Result.failure(
                translatedIn.exceptionOrNull() ?: Exception("Input translation failed")
            )
        }
        val translatedOut = translateText(generatedResponse, language)
        if (translatedOut.isFailure) {
            return@withContext Result.failure(
                translatedOut.exceptionOrNull() ?: Exception("Output translation failed")
            )
        }
        Result.success(
            DualTranslation(
                translatedInput = translatedIn.getOrThrow(),
                translatedOutput = translatedOut.getOrThrow()
            )
        )
    }

    suspend fun synthesizeGeminiSpeech(
        text: String,
        voice: RizzVoice
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (BuildConfig.GEMINI_API_KEY.isBlank()) {
            return@withContext Result.failure(Exception("No Gemini key"))
        }

        val cleanText = text
            .replace(Regex("[*#`_]"), "")
            .replace(Regex("\\[.*?]"), "")
            .replace(Regex("[💜🌹🔥✨🎙️🔊🌍📋]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(800)

        if (cleanText.isEmpty()) {
            return@withContext Result.failure(Exception("Empty speech text"))
        }

        var lastError = "TTS failed"

        for (model in geminiTtsModels) {
            try {
                val payload = JSONObject().apply {
                    put(
                        "contents",
                        JSONArray().put(
                            JSONObject().apply {
                                put("role", "user")
                                put("parts", JSONArray().put(JSONObject().put("text", cleanText)))
                            }
                        )
                    )
                    put(
                        "generationConfig",
                        JSONObject().apply {
                            put("responseModalities", JSONArray().put("AUDIO"))
                            put(
                                "speechConfig",
                                JSONObject().apply {
                                    put(
                                        "voiceConfig",
                                        JSONObject().apply {
                                            put(
                                                "prebuiltVoiceConfig",
                                                JSONObject().apply {
                                                    put("voiceName", voice.geminiVoiceName)
                                                }
                                            )
                                        }
                                    )
                                }
                            )
                        }
                    )
                }

                val url =
                    "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${BuildConfig.GEMINI_API_KEY}"
                val request = Request.Builder()
                    .url(url)
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()

                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        lastError = "$model HTTP ${response.code}"
                        return@use
                    }

                    val json = JSONObject(body)
                    val inlineData = json.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optJSONObject("inlineData")

                    if (inlineData == null) {
                        lastError = "$model missing audio part"
                        return@use
                    }

                    val mimeType = inlineData.optString("mimeType", "audio/L16;rate=24000")
                    val base64Audio = inlineData.optString("data", "")
                    if (base64Audio.isBlank()) {
                        lastError = "$model empty audio data"
                        return@use
                    }

                    val rawBytes = Base64.decode(base64Audio, Base64.DEFAULT)
                    if (rawBytes.size < 16) {
                        lastError = "$model audio bytes too short"
                        return@use
                    }

                    val hasRiffHeader = rawBytes[0] == 'R'.code.toByte() &&
                        rawBytes[1] == 'I'.code.toByte() &&
                        rawBytes[2] == 'F'.code.toByte() &&
                        rawBytes[3] == 'F'.code.toByte()

                    val pcmBytes = if (hasRiffHeader && rawBytes.size > 44) {
                        rawBytes.copyOfRange(44, rawBytes.size)
                    } else {
                        rawBytes
                    }

                    val sampleRate = Regex("rate=(\\d+)")
                        .find(mimeType)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        ?: 24000

                    val wavBytes = pcmToWav(
                        pcmData = pcmBytes,
                        sampleRate = sampleRate,
                        channels = 1,
                        bitsPerSample = 16
                    )

                    return@withContext Result.success(wavBytes)
                }
            } catch (e: Exception) {
                lastError = e.message ?: "$model exception"
            }
        }

        Result.failure(Exception(lastError))
    }

    private fun pcmToWav(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = pcmData.size
        val chunkSize = 36 + dataSize

        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        out.write(header.array())
        out.write(pcmData)
        return out.toByteArray()
    }

    private fun callGeminiText(
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>
    ): Result<String> {
        return try {
            val contents = JSONArray()
            history.forEach { msg ->
                contents.put(
                    JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "model")
                        put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                    }
                )
            }

            val payload = JSONObject().apply {
                put(
                    "systemInstruction",
                    JSONObject().apply {
                        put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                    }
                )
                put("contents", contents)
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", 0.85)
                        put("maxOutputTokens", 900)
                    }
                )
            }

            val url =
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${BuildConfig.GEMINI_API_KEY}"
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(Exception("$model HTTP ${response.code}"))
                }
                val json = JSONObject(body)
                val candidates = json.optJSONArray("candidates")
                if (candidates == null || candidates.length() == 0) {
                    return Result.failure(Exception("$model empty candidate"))
                }
                val parts = candidates.getJSONObject(0)
                    .optJSONObject("content")
                    ?.optJSONArray("parts")
                val reply = parts?.optJSONObject(0)?.optString("text")?.trim().orEmpty()
                if (reply.isEmpty()) {
                    return Result.failure(Exception("$model blank text"))
                }
                Result.success(reply)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun callGroq(
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>
    ): Result<String> {
        return try {
            val messages = JSONArray().apply {
                put(
                    JSONObject().apply {
                        put("role", "system")
                        put("content", systemPrompt)
                    }
                )
                history.forEach { msg ->
                    put(
                        JSONObject().apply {
                            put("role", if (msg.isUser) "user" else "assistant")
                            put("content", msg.text)
                        }
                    )
                }
            }

            val payload = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                put("temperature", 0.85)
                put("max_tokens", 900)
            }

            val request = Request.Builder()
                .url("https://api.groq.com/openai/v1/chat/completions")
                .addHeader("Authorization", "Bearer ${BuildConfig.GROQ_API_KEY}")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(Exception("Groq($model) HTTP ${response.code}"))
                }
                val reply = JSONObject(body)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()
                if (reply.isEmpty()) {
                    return Result.failure(Exception("Groq($model) blank text"))
                }
                Result.success(reply)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
