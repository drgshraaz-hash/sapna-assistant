package com.sapna.assistant.ai

import com.sapna.assistant.core.ChatMessage
import com.sapna.assistant.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Talks to any OpenAI-compatible chat-completions endpoint (OpenAI, Groq,
 * OpenRouter, Together, a local server, …). The base URL / model / key are all
 * user-configurable in the app, so no vendor is hard-coded.
 */
object AiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val JSON = "application/json; charset=utf-8".toMediaType()

    /** Returns the assistant reply, or an error string prefixed with "ERR:". */
    suspend fun chat(
        systemPrompt: String,
        history: List<ChatMessage>,
        userText: String
    ): String = withContext(Dispatchers.IO) {
        val key = Prefs.apiKey
        if (key.isBlank()) return@withContext "ERR:no_api_key"

        val base = Prefs.aiBaseUrl.trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"

        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        // keep the last few turns for context
        history.takeLast(12).forEach { m ->
            messages.put(JSONObject().put("role", m.role).put("content", m.text))
        }
        messages.put(JSONObject().put("role", "user").put("content", userText))

        val body = JSONObject()
            .put("model", Prefs.aiModel)
            .put("messages", messages)
            .put("temperature", 0.7)
            .put("max_tokens", 700)
            .toString()

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $key")
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody(JSON))
            .build()

        try {
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext "ERR:http_${resp.code}:${text.take(200)}"
                }
                val json = JSONObject(text)
                val content = json.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                if (content.isNullOrBlank()) "ERR:empty_response" else content.trim()
            }
        } catch (t: Throwable) {
            "ERR:${t.javaClass.simpleName}:${t.message?.take(120) ?: ""}"
        }
    }
}
