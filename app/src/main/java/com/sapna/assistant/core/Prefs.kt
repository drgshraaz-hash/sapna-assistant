package com.sapna.assistant.core

import android.content.Context
import android.content.SharedPreferences

/**
 * Central settings store. The API key is stored encrypted via [Crypto]
 * so it is never written to disk in plain text.
 */
object Prefs {

    private const val FILE = "sapna_prefs"
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (!::sp.isInitialized) {
            sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        }
    }

    // ---- Wake word / listening ----
    /** Master power switch. When false, SAPNA stops ALL background listening. */
    var assistantEnabled: Boolean
        get() = sp.getBoolean("assistant_enabled", true)
        set(v) = sp.edit().putBoolean("assistant_enabled", v).apply()

    var wakeWordEnabled: Boolean
        get() = sp.getBoolean("wake_word_enabled", false)
        set(v) = sp.edit().putBoolean("wake_word_enabled", v).apply()

    var continuousListening: Boolean
        get() = sp.getBoolean("continuous_listening", false)
        set(v) = sp.edit().putBoolean("continuous_listening", v).apply()

    val wakeWords: List<String>
        get() = (sp.getString("wake_words", "hey sapna,सपना,हे सपना,hey सपना") ?: "")
            .split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    // ---- Voice ----
    var voiceGender: String            // "female" | "male"
        get() = sp.getString("voice_gender", "female")!!
        set(v) = sp.edit().putString("voice_gender", v).apply()

    var voicePitch: Float
        get() = sp.getFloat("voice_pitch", 1.12f)
        set(v) = sp.edit().putFloat("voice_pitch", v).apply()

    var voiceRate: Float
        get() = sp.getFloat("voice_rate", 1.0f)
        set(v) = sp.edit().putFloat("voice_rate", v).apply()

    var voiceLanguage: String          // "hi" | "en" | "auto"
        get() = sp.getString("voice_language", "auto")!!
        set(v) = sp.edit().putString("voice_language", v).apply()

    var ttsVoiceName: String
        get() = sp.getString("tts_voice_name", "")!!
        set(v) = sp.edit().putString("tts_voice_name", v).apply()

    // ---- Personality ----
    var personality: String            // "friendly" | "professional" | "casual"
        get() = sp.getString("personality", "friendly")!!
        set(v) = sp.edit().putString("personality", v).apply()

    var assistantName: String
        get() = sp.getString("assistant_name", "Sapna")!!
        set(v) = sp.edit().putString("assistant_name", v).apply()

    var userName: String
        get() = sp.getString("user_name", "Dost")!!
        set(v) = sp.edit().putString("user_name", v).apply()

    // ---- Theme ----
    var lightTheme: Boolean
        get() = sp.getBoolean("light_theme", false)
        set(v) = sp.edit().putBoolean("light_theme", v).apply()

    // ---- Behaviour / safety ----
    var confirmSensitive: Boolean
        get() = sp.getBoolean("confirm_sensitive", true)
        set(v) = sp.edit().putBoolean("confirm_sensitive", v).apply()

    var readNotificationsAloud: Boolean
        get() = sp.getBoolean("read_notifications", false)
        set(v) = sp.edit().putBoolean("read_notifications", v).apply()

    var batterySaver: Boolean
        get() = sp.getBoolean("battery_saver", true)
        set(v) = sp.edit().putBoolean("battery_saver", v).apply()

    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) = sp.edit().putBoolean("onboarded", v).apply()

    // ---- AI ----
    var aiBaseUrl: String
        get() = sp.getString("ai_base_url", "https://api.openai.com/v1")!!
        set(v) = sp.edit().putString("ai_base_url", v.trim()).apply()

    var aiModel: String
        get() = sp.getString("ai_model", "gpt-4o-mini")!!
        set(v) = sp.edit().putString("ai_model", v.trim()).apply()

    /** Encrypted API key at rest. */
    var apiKey: String
        get() = Crypto.decrypt(sp.getString("api_key_enc", "")) ?: ""
        set(v) = sp.edit().putString("api_key_enc", Crypto.encrypt(v) ?: "").apply()

    /**
     * Encrypts and stores the key. Returns false only when the key was non-empty
     * but encryption/keystore failed — so the caller can tell the user it was
     * NOT saved instead of silently pretending success.
     */
    fun setApiKeySecurely(plain: String): Boolean {
        if (plain.isBlank()) return true
        val enc = Crypto.encrypt(plain) ?: return false
        sp.edit().putString("api_key_enc", enc).apply()
        return Crypto.decrypt(enc) == plain
    }

    val hasApiKey: Boolean get() = apiKey.isNotBlank()

    /** Force offline even when network is available. */
    var offlineOnly: Boolean
        get() = sp.getBoolean("offline_only", false)
        set(v) = sp.edit().putBoolean("offline_only", v).apply()
}
