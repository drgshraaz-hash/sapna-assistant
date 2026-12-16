package com.sapna.assistant.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.sapna.assistant.ai.ModeManager
import com.sapna.assistant.core.Prefs
import com.sapna.assistant.core.SpeechRecognizerManager
import com.sapna.assistant.core.TtsManager
import com.sapna.assistant.databinding.FragmentHomeBinding
import com.sapna.assistant.voice.IdleState
import com.sapna.assistant.voice.SapnaEngine
import com.sapna.assistant.voice.WakeWordService
import kotlinx.coroutines.launch

/** Home tab: the animated orb, tap-to-speak, wake-word toggles and examples. */
class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var recognizer: SpeechRecognizerManager
    private val handler = Handler(Looper.getMainLooper())
    private var listening = false
    private var speaking = false

    private val replyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val text = intent?.getStringExtra(SapnaEngine.EXTRA_TEXT).orEmpty()
            if (text.isNotBlank()) _binding?.statusText?.text = text
        }
    }

    private val poller = object : Runnable {
        override fun run() {
            updateOrbState()
            handler.postDelayed(this, 400)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        recognizer = SpeechRecognizerManager(requireContext())
        recognizer.listener = object : SpeechRecognizerManager.Listener {
            override fun onPartial(text: String) {
                _binding?.statusText?.text = text
            }

            override fun onFinalResult(text: String) {
                listening = false
                runCommand(text)
            }

            override fun onError(code: Int, message: String) {
                listening = false
                if (code != android.speech.SpeechRecognizer.ERROR_NO_MATCH &&
                    code != android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                ) {
                    _binding?.statusText?.text = "Mic error: $message"
                }
                updateOrbState()
            }

            override fun onListeningStopped() { listening = false }

            override fun onRmsChanged(rms: Float) {
                _binding?.orb?.setAmplitude(((rms + 2f) / 12f).coerceIn(0f, 1f))
            }
        }

        binding.greetingText.text = "नमस्ते ${Prefs.userName}!"
        binding.modeText.text = "Mode: ${ModeManager.modeLabel(requireContext())}"

        binding.micButton.setOnClickListener { toggleListening() }

        binding.switchMaster.isChecked = Prefs.assistantEnabled
        binding.switchWake.isChecked = Prefs.wakeWordEnabled
        binding.switchContinuous.isChecked = Prefs.continuousListening
        applyMasterUi(Prefs.assistantEnabled)

        binding.switchMaster.setOnCheckedChangeListener { _, checked ->
            if (checked && !hasMic()) {
                binding.switchMaster.isChecked = false
                requestMic()
                toast("पहले microphone permission दें")
                return@setOnCheckedChangeListener
            }
            Prefs.assistantEnabled = checked
            if (!checked) {
                // Hard stop: background listening, TTS and any in-flight capture.
                runCatching { WakeWordService.shutdown(requireContext()) }
                TtsManager.stop()
                recognizer.cancel()
                listening = false
                toast("SAPNA बंद ✅")
            } else {
                if (binding.switchWake.isChecked) {
                    WakeWordService.start(requireContext())
                    ensureNotificationPermission()
                }
                toast("SAPNA चालू ✅")
            }
            applyMasterUi(checked)
            updateOrbState()
        }

        binding.switchWake.setOnCheckedChangeListener { _, checked ->
            if (checked && !hasMic()) {
                binding.switchWake.isChecked = false
                requestMic()
                toast("पहले microphone permission दें")
                return@setOnCheckedChangeListener
            }
            Prefs.wakeWordEnabled = checked
            if (checked) {
                WakeWordService.start(requireContext())
                toast("“Hey Sapna” सुनना शुरू कर दिया")
                ensureNotificationPermission()
            } else {
                WakeWordService.requestStop(requireContext())
            }
        }
        binding.switchContinuous.setOnCheckedChangeListener { _, checked ->
            Prefs.continuousListening = checked
        }

        populateChips()
        updateOrbState()
    }

    private fun populateChips() {
        val group = binding.chipGroup
        for (i in 0 until group.childCount) {
            val chip = group.getChildAt(i) as? com.google.android.material.chip.Chip ?: continue
            chip.setOnClickListener { runCommand(chip.text.toString()) }
            chip.isCheckable = false
            chip.isClickable = true
        }
    }

    private fun applyMasterUi(on: Boolean) {
        val b = _binding ?: return
        b.switchWake.isEnabled = on
        b.switchContinuous.isEnabled = on
        val alpha = if (on) 1f else 0.45f
        b.switchWake.alpha = alpha
        b.switchContinuous.alpha = alpha
        b.masterStatus.text = if (on)
            "चालू ✅ — background में “Hey Sapna” सुन रही है"
        else
            "बंद ⛔ — background listening OFF · नीचे mic button से manually बोल सकते हैं"
    }

    private fun updateOrbState() {
        val b = _binding ?: return
        val mode = when {
            speaking -> OrbView.Mode.SPEAKING
            listening || IdleState.isAwaitingCommand -> OrbView.Mode.LISTENING
            IdleState.isProcessing -> OrbView.Mode.PROCESSING
            else -> OrbView.Mode.IDLE
        }
        b.orb.setMode(mode)
        b.micButton.text = if (listening) "सुन रही हूँ… (रोकने के लिए दबाएँ)" else getString(com.sapna.assistant.R.string.tap_to_speak)
    }

    private fun toggleListening() {
        if (listening) {
            recognizer.cancel()
            listening = false
            updateOrbState()
            return
        }
        if (!hasMic()) { requestMic(); toast("Microphone permission चाहिए"); return }
        listening = true
        _binding?.statusText?.text = getString(com.sapna.assistant.R.string.listening)
        recognizer.continuous = false
        recognizer.startListening()
        updateOrbState()
    }

    private fun runCommand(text: String) {
        if (text.isBlank()) return
        _binding?.statusText?.text = getString(com.sapna.assistant.R.string.thinking)
        lifecycleScope.launch {
            speaking = true
            updateOrbState()
            val reply = SapnaEngine.process(requireContext(), text, speak = true)
            _binding?.statusText?.text = reply
            speaking = false
            updateOrbState()
        }
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(
        requireContext(), Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    private fun requestMic() {
        (activity as? MainActivity)?.requestCorePermissions()
    }

    private fun ensureNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            (activity as? MainActivity)?.requestCorePermissions()
        }
    }

    private fun toast(msg: String) =
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            requireContext(), replyReceiver,
            IntentFilter(SapnaEngine.ACTION_REPLY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        handler.post(poller)
        _binding?.let { b ->
            b.modeText.text = "Mode: ${ModeManager.modeLabel(requireContext())}"
            // Keep switches in sync (e.g. after the power switch was toggled
            // from the notification "Stop" action while this tab was paused).
            b.switchMaster.isChecked = Prefs.assistantEnabled
            b.switchWake.isChecked = Prefs.wakeWordEnabled
            b.switchContinuous.isChecked = Prefs.continuousListening
            applyMasterUi(Prefs.assistantEnabled)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poller)
        runCatching { requireContext().unregisterReceiver(replyReceiver) }
        recognizer.cancel()
        listening = false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
