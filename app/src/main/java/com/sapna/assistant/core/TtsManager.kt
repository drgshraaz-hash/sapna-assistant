package com.sapna.assistant.core

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Wraps Android's [TextToSpeech] engine. Picks the best matching Hindi/English
 * voice, applies the user's gender/pitch/rate preferences and notifies callers
 * when an utterance finishes (so the wake-word listener can resume).
 */
object TtsManager {

    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = ArrayList<String>()
    private var onDoneCallback: (() -> Unit)? = null

    var onReady: (() -> Unit)? = null

    /** True while the engine is actually producing audio (drives the avatar). */
    @Volatile var isSpeaking: Boolean = false
        private set

    /** Notified when speech starts/stops, so the avatar can switch state. */
    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    /**
     * Fired for every spoken text range ([android.speech.tts.UtteranceProgressListener.onRangeStart]).
     * Each callback is a real "the voice is talking right now" pulse, which the
     * avatar converts into mouth movement — i.e. genuine lip-sync against the audio.
     */
    var onRange: ((start: Int, end: Int) -> Unit)? = null

    fun init(context: Context) {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                applyPreferences()
                onReady?.invoke()
                val copy = ArrayList(pending); pending.clear()
                copy.forEach { speak(it) }
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (utteranceId == DONE_ID) {
                    isSpeaking = true
                    onSpeakingChanged?.invoke(true)
                }
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (utteranceId == DONE_ID) onRange?.invoke(start, end)
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == DONE_ID) {
                    isSpeaking = false
                    onSpeakingChanged?.invoke(false)
                    onDoneCallback?.invoke()
                }
            }

            @Deprecated("deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == DONE_ID) {
                    isSpeaking = false
                    onSpeakingChanged?.invoke(false)
                    onDoneCallback?.invoke()
                }
            }
        })
    }

    private const val DONE_ID = "sapna_speech_done"

    private fun localeFor(lang: String): Locale = when (lang) {
        "hi" -> Locale("hi", "IN")
        "en" -> Locale.US
        else -> {
            val sys = Locale.getDefault().language
            if (sys == "hi") Locale("hi", "IN") else Locale.US
        }
    }

    /** Re-applies engine voice, pitch and rate from [Prefs]. Call after settings change. */
    fun applyPreferences() {
        val engine = tts ?: return
        if (!ready) return
        val locale = localeFor(Prefs.voiceLanguage)

        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }

        val female = Prefs.voiceGender == "female"
        val voice = pickVoice(engine, locale, female)
        if (voice != null) {
            engine.voice = voice
        } else {
            // No explicit gender voice available — simulate with pitch.
            engine.setPitch(if (female) 1.28f else 0.82f)
        }
        engine.setPitch(if (female) Prefs.voicePitch.coerceAtLeast(1.05f) else Prefs.voicePitch.coerceAtMost(0.95f))
        engine.setSpeechRate(Prefs.voiceRate.coerceIn(0.5f, 2.0f))
    }

    private fun pickVoice(engine: TextToSpeech, locale: Locale, female: Boolean): Voice? {
        val voices = try {
            engine.voices ?: return null
        } catch (t: Throwable) {
            return null
        }
        val sameLang = voices.filter { it.locale.language == locale.language }
        if (sameLang.isEmpty()) return null

        val femaleHints = listOf("female", "woman", "-f-", "hif", "samantha", "siti", "swara", "kalpana")
        val maleHints = listOf("male", "man", "-m-", "him", "rishi", "daniel", "alex")

        val preferred = if (female) femaleHints else maleHints
        val disliked = if (female) maleHints else femaleHints

        val scored = sameLang.sortedByDescending { v ->
            val n = v.name.lowercase()
            var score = 0
            if (v.locale.country == locale.country) score += 2
            if (!v.isNetworkConnectionRequired) score += 3
            if (preferred.any { n.contains(it) }) score += 5
            if (disliked.any { n.contains(it) }) score -= 6
            score
        }.toMutableList()

        // Explicit saved voice wins if still present.
        val saved = Prefs.ttsVoiceName
        if (saved.isNotEmpty()) {
            sameLang.firstOrNull { it.name == saved }?.let { return it }
        }
        return scored.firstOrNull()
    }

    /** Returns the list of voices for the settings screen. */
    fun availableVoices(): List<Voice> = try {
        tts?.voices?.toList() ?: emptyList()
    } catch (t: Throwable) {
        emptyList()
    }

    fun isReady(): Boolean = ready

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (text.isBlank()) return
        if (!ready) {
            pending.add(text)
            return
        }
        onDoneCallback = onDone
        val params = Bundle()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, DONE_ID)
    }

    fun stop() {
        onDoneCallback = null
        tts?.stop()
        if (isSpeaking) {
            isSpeaking = false
            onSpeakingChanged?.invoke(false)
        }
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = false
        isSpeaking = false
    }
}
