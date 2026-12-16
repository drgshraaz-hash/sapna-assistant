package com.sapna.assistant.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Thin wrapper around [SpeechRecognizer] that supports continuous listening,
 * partial results (needed for wake-word spotting) and automatic restart.
 *
 * Uses the on-device recognizer when available, otherwise the online one.
 * Respects the user's Hindi/English preference.
 */
class SpeechRecognizerManager(private val context: Context) {

    interface Listener {
        fun onPartial(text: String)
        fun onFinalResult(text: String)
        fun onError(code: Int, message: String)
        fun onListeningStopped()
        fun onRmsChanged(rms: Float) {}
    }

    var listener: Listener? = null
    var continuous: Boolean = false
    var onDevice: Boolean = true

    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var listening = false
    private var destroyed = false

    fun startListening(languageTag: String = defaultLanguageTag()) {
        if (destroyed) return
        handler.post {
            ensureRecognizer()
            if (recognizer == null) return@post
            if (listening) {
                try { recognizer?.cancel() } catch (_: Throwable) {}
            }
            val intent = buildIntent(languageTag)
            try {
                recognizer?.startListening(intent)
                listening = true
            } catch (se: SecurityException) {
                listener?.onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, "Microphone permission missing")
            } catch (t: Throwable) {
                listener?.onError(-1, t.message ?: "start failed")
            }
        }
    }

    private fun defaultLanguageTag(): String = when (Prefs.voiceLanguage) {
        "hi" -> "hi-IN"
        "en" -> "en-US"
        else -> if (android.os.Build.VERSION.SDK_INT >= 24) {
            val sys = java.util.Locale.getDefault().language
            if (sys == "hi") "hi-IN" else "en-IN"
        } else "en-US"
    }

    private fun buildIntent(languageTag: String): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            if (onDevice && android.os.Build.VERSION.SDK_INT >= 31) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !Prefs.hasApiKey || Prefs.offlineOnly)
            }
        }

    private fun ensureRecognizer() {
        if (recognizer != null) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener?.onError(-2, "Speech recognition not available on this device")
            return
        }
        try {
            recognizer = if (android.os.Build.VERSION.SDK_INT >= 31 && onDevice &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            ) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        } catch (t: Throwable) {
            recognizer = try { SpeechRecognizer.createSpeechRecognizer(context) } catch (e: Throwable) { null }
        }
        recognizer?.setRecognitionListener(recognitionListener)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) { listener?.onRmsChanged(rmsdB) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            listening = false
            listener?.onError(error, errorText(error))
            if (continuous) scheduleRestart()
        }

        override fun onResults(results: Bundle?) {
            listening = false
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            if (text.isNotEmpty()) listener?.onFinalResult(text)
            listener?.onListeningStopped()
            if (continuous) scheduleRestart()
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            if (text.isNotEmpty()) listener?.onPartial(text)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun scheduleRestart() {
        if (destroyed) return
        handler.removeCallbacksAndMessages(RESTART_TOKEN)
        handler.postDelayed({
            if (continuous && !destroyed) startListening()
        }, RESTART_DELAY_MS)
    }

    fun stopListening() {
        handler.post {
            try { recognizer?.stopListening() } catch (_: Throwable) {}
            listening = false
        }
    }

    fun cancel() {
        handler.post {
            continuous = false
            try { recognizer?.cancel() } catch (_: Throwable) {}
            listening = false
        }
    }

    fun isListening(): Boolean = listening

    fun destroy() {
        destroyed = true
        continuous = false
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.destroy() } catch (_: Throwable) {}
        recognizer = null
        listening = false
    }

    private fun errorText(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "audio error"
        SpeechRecognizer.ERROR_CLIENT -> "client error"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permission denied"
        SpeechRecognizer.ERROR_NETWORK -> "network error"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network timeout"
        SpeechRecognizer.ERROR_NO_MATCH -> "no match"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
        SpeechRecognizer.ERROR_SERVER -> "server error"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "speech timeout"
        else -> "error $error"
    }

    companion object {
        private const val RESTART_DELAY_MS = 350L
        private const val RESTART_TOKEN = "restart"
        private const val TAG = "SapnaSTT"

        fun log(msg: String) = Log.d(TAG, msg)
    }
}
