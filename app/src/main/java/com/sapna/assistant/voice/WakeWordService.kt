package com.sapna.assistant.voice

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sapna.assistant.R
import com.sapna.assistant.core.Notifier
import com.sapna.assistant.core.Prefs
import com.sapna.assistant.core.SpeechRecognizerManager
import com.sapna.assistant.core.TtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Always-on foreground service that listens for "Hey Sapna" and then captures
 * the following command. Listening is fully user-controlled: it only runs when
 * the user has enabled the wake word, granted the microphone permission and
 * started the service (or rebooted with the setting on).
 *
 * While SAPNA is speaking the microphone is paused to avoid feedback, then
 * listening resumes automatically.
 */
class WakeWordService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var recognizer: SpeechRecognizerManager

    private var capturingCommand = false
    private var processing = false
    private var running = false

    override fun onCreate() {
        super.onCreate()
        recognizer = SpeechRecognizerManager(this)
        recognizer.listener = object : SpeechRecognizerManager.Listener {
            override fun onPartial(text: String) = handleTranscript(text, partial = true)
            override fun onFinalResult(text: String) = handleTranscript(text, partial = false)
            override fun onError(code: Int, message: String) { /* auto-restart handled inside */ }
            override fun onListeningStopped() {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_LISTENING -> { stopListening(); return START_STICKY }
            ACTION_SHUTDOWN -> { shutdown(); return START_NOT_STICKY }
        }
        // Never come back on its own (e.g. after START_STICKY restart) once the
        // user has switched SAPNA off.
        if (!Prefs.assistantEnabled || !Prefs.wakeWordEnabled) {
            shutdown()
            return START_NOT_STICKY
        }
        goForeground()
        startListening()
        return START_STICKY
    }

    // ------------------------------------------------------------- lifecycle

    private fun goForeground() {
        val notification = Notifier.listeningNotification(this, getString(R.string.wake_word_notif_text))
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            ServiceCompat.startForeground(this, Notifier.ID_LISTENING, notification, type)
        } catch (t: Throwable) {
            // If the platform rejects the type (e.g. permission missing) fall back.
            startForeground(Notifier.ID_LISTENING, notification)
        }
    }

    private fun startListening() {
        if (running) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        running = true
        recognizer.continuous = true
        recognizer.startListening()
    }

    private fun stopListening() {
        running = false
        recognizer.cancel()
        IdleState.isListening = false
    }

    private fun shutdown() {
        // Persist the "off" state so the service and BootReceiver don't bring it
        // back until the user switches SAPNA on again.
        Prefs.assistantEnabled = false
        Prefs.wakeWordEnabled = false
        stopListening()
        TtsManager.stop()
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        recognizer.destroy()
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        IdleState.isListening = false
        super.onDestroy()
    }

    // ------------------------------------------------------------- transcript

    private fun handleTranscript(text: String, partial: Boolean) {
        if (processing) return
        val clean = text.trim()
        if (clean.isEmpty()) return

        if (capturingCommand) {
            if (!partial) {
                capturingCommand = false
                handler.removeCallbacks(captureTimeout)
                runCommand(clean)
            }
            return
        }

        val remainder = findWakeRemainder(clean)
        if (remainder == null) {
            IdleState.lastHeard = clean
            return
        }
        IdleState.isListening = true
        if (remainder.length > 2) {
            runCommand(remainder)
        } else {
            // Wake word alone — wait briefly for the command that follows.
            capturingCommand = true
            IdleState.isAwaitingCommand = true
            handler.postDelayed(captureTimeout, CAPTURE_TIMEOUT_MS)
        }
    }

    private val captureTimeout = Runnable {
        capturingCommand = false
        IdleState.isAwaitingCommand = false
    }

    /** Returns the text after the wake word, or null if the wake word is absent. */
    private fun findWakeRemainder(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        var bestStart = -1
        var bestEnd = -1
        for (w in Prefs.wakeWords) {
            val idx = lower.indexOf(w)
            if (idx >= 0 && (bestStart == -1 || idx < bestStart)) {
                bestStart = idx
                bestEnd = idx + w.length
            }
        }
        if (bestStart == -1) return null
        return text.substring(bestEnd).trimStart(' ', ',', '.', '!', '?', ':', '-')
    }

    private fun runCommand(command: String) {
        if (processing) return
        processing = true
        capturingCommand = false
        IdleState.isAwaitingCommand = false
        recognizer.cancel()   // pause the mic while we think + speak
        IdleState.isProcessing = true

        scope.launch {
            val reply = try {
                SapnaEngine.process(this@WakeWordService, command, speak = false)
            } catch (t: Throwable) {
                "कुछ गड़बड़ हो गई, फिर बोलिए।"
            }
            IdleState.isProcessing = false
            if (reply.isNotBlank()) {
                TtsManager.speak(reply) { resumeAfterSpeech() }
            } else {
                resumeAfterSpeech()
            }
        }
    }

    private fun resumeAfterSpeech() {
        processing = false
        if (!running) return
        // Small delay so the tail of the speech is not captured.
        handler.postDelayed({
            if (running) {
                recognizer.continuous = true
                recognizer.startListening()
            }
        }, 300)
    }

    companion object {
        const val ACTION_STOP_LISTENING = "com.sapna.assistant.STOP_LISTENING"
        const val ACTION_START_LISTENING = "com.sapna.assistant.START_LISTENING"
        const val ACTION_SHUTDOWN = "com.sapna.assistant.SHUTDOWN"

        private const val CAPTURE_TIMEOUT_MS = 9000L

        fun start(context: Context) {
            val i = Intent(context, WakeWordService::class.java).setAction(ACTION_START_LISTENING)
            ContextCompat.startForegroundService(context, i)
        }

        fun requestStop(context: Context) {
            context.startService(Intent(context, WakeWordService::class.java).setAction(ACTION_STOP_LISTENING))
        }

        fun shutdown(context: Context) {
            context.startService(Intent(context, WakeWordService::class.java).setAction(ACTION_SHUTDOWN))
        }
    }
}

/** Small shared flags so the UI can show what SAPNA is doing. */
object IdleState {
    @Volatile var isListening = false
    @Volatile var isAwaitingCommand = false
    @Volatile var isProcessing = false
    @Volatile var lastHeard = ""
}
