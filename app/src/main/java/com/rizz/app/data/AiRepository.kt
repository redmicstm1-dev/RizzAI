package com.rizz.app.data

import com.rizz.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ChatMessage(
    val id: String = System.nanoTime().toString(),
    val text: String,
    val isUser: Boolean,
    val tag: String? = null
)

class AiRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun generateRizz(
        history: List<ChatMessage>,
        mood: RizzMood
    ): Result<String> = withContext(Dispatchers.IO) {
        val systemPrompt = RizzPersonaEngine.buildSystemPrompt(mood)

        // 1. Primary: Google Gemini Flash
        if (BuildConfig.GEMINI_API_KEY.isNotBlank()) {
            val geminiResult = callGemini(systemPrompt, history)
            if (geminiResult.isSuccess) return@withContext geminiResult
        }

        // 2. Automatic Failover: Groq High-Speed Inference
        if (BuildConfig.GROQ_API_KEY.isNotBlank()) {
            val groqResult = callGroq(systemPrompt, history)
            if (groqResult.isSuccess) return@withContext groqResult
        }

        Result.failure(Exception("Network busy or API keys not configured in GitHub Secrets."))
    }

    suspend fun translateText(
        text: String,
        targetLanguage: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val systemPrompt = RizzPersonaEngine.buildTranslationPrompt(targetLanguage)
        val singleMessage = listOf(ChatMessage(text = text, isUser = true))

        if (BuildConfig.GEMINI_API_KEY.isNotBlank()) {
            val res = callGemini(systemPrompt, singleMessage)
            if (res.isSuccess) return@withContext res
        }
        if (BuildConfig.GROQ_API_KEY.isNotBlank()) {
            val res = callGroq(systemPrompt, singleMessage)
            if (res.isSuccess) return@withContext res
        }
        Result.failure(Exception("Translation unavailable right now."))
    }

    private fun callGemini(systemPrompt: String, history: List<ChatMessage>): Result<String> {
        return try {
            val contents = JSONArray()
            history.takeLast(12).forEach { msg ->
                contents.put(
                    JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "model")
                        put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                    }
                )
            }

            val payload = JSONObject().apply {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                })
                put("contents", contents)
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.88)
                    put("maxOutputTokens", 700)
                })
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${BuildConfig.GEMINI_API_KEY}"
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) return Result.failure(Exception("Gemini HTTP ${response.code}"))
                val json = JSONObject(body)
                val reply = json.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                Result.success(reply.trim())
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun callGroq(systemPrompt: String, history: List<ChatMessage>): Result<String> {
        return try {
            val messages = JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                history.takeLast(12).forEach { msg ->
                    put(JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "assistant")
                        put("content", msg.text)
                    })
                }
            }

            val payload = JSONObject().apply {
                put("model", "llama-3.3-70b-versatile")
                put("messages", messages)
                put("temperature", 0.85)
                put("max_tokens", 700)
            }

            val request = Request.Builder()
                .url("https://api.groq.com/openai/v1/chat/completions")
                .addHeader("Authorization", "Bearer ${BuildConfig.GROQ_API_KEY}")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) return Result.failure(Exception("Groq HTTP ${response.code}"))
                val reply = JSONObject(body)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                Result.success(reply.trim())
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}