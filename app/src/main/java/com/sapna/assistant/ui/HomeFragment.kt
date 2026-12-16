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
import android.widget.PopupMenu
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.sapna.assistant.R
import com.sapna.assistant.core.Prefs
import com.sapna.assistant.core.SpeechRecognizerManager
import com.sapna.assistant.core.TtsManager
import com.sapna.assistant.databinding.FragmentHomeBinding
import com.sapna.assistant.voice.IdleState
import com.sapna.assistant.voice.SapnaEngine
import com.sapna.assistant.voice.WakeWordService
import kotlinx.coroutines.launch

/**
 * Home tab: the full-screen animated POOJA avatar, glowing tap-to-speak, live
 * waveform, wake-word toggles and quick prompts. All existing voice/AI features
 * are preserved — only the presentation changed.
 */
class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var recognizer: SpeechRecognizerManager
    private val handler = Handler(Looper.getMainLooper())
    private var listening = false
    private var thinking = false

    private val quickPrompts = listOf(
        "Rahul ko WhatsApp par Hi likh do",
        "YouTube par Arijit Singh ka gaana chalao",
        "Volume 40 karo",
        "Instagram kholo",
        "Kya message aaya?"
    )

    private val replyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                SapnaEngine.ACTION_REPLY -> {
                    val text = intent.getStringExtra(SapnaEngine.EXTRA_TEXT).orEmpty()
                    if (text.isNotBlank()) _binding?.statusText?.text = text
                }
                SapnaEngine.ACTION_STATE -> {
                    thinking = intent.getStringExtra(SapnaEngine.EXTRA_STATE) == SapnaEngine.State.PROCESSING.name
                    refreshAvatarState()
                }
            }
        }
    }

    private val poller = object : Runnable {
        override fun run() {
            refreshAvatarState()
            handler.postDelayed(this, 300)
        }
    }

    // ---- real lip-sync: driven by the TTS engine's own range callbacks ----
    private val onRange: (Int, Int) -> Unit = { start, end ->
        val strength = (0.6f + (end - start) / 6f).coerceIn(0.5f, 1.6f)
        _binding?.avatar?.pulseMouth(strength)
    }
    private val onSpeakingChanged: (Boolean) -> Unit = { speaking ->
        _binding?.avatar?.setSpeaking(speaking)
        refreshAvatarState()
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
                refreshAvatarState()
            }

            override fun onListeningStopped() {
                listening = false
                refreshAvatarState()
            }

            override fun onRmsChanged(rms: Float) {
                val level = ((rms + 2f) / 12f).coerceIn(0f, 1f)
                _binding?.waveform?.setLevel(level)
                // reflect the user's voice on her lips too (she "listens") — subtle
                _binding?.avatar?.setMouthLevel(level * 0.25f)
            }
        }

        binding.modeText.text = getString(R.string.mode_online)

        binding.micButton.setOnClickListener { toggleListening() }

        // header actions
        binding.btnSettings.setOnClickListener {
            (activity as? MainActivity)?.selectTab(R.id.tab_you)
        }
        binding.btnMenu.setOnClickListener { v -> showMenu(v) }

        // power switches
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
            refreshAvatarState()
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
        refreshAvatarState()
    }

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.menu.add(0, 1, 0, getString(R.string.menu_settings))
        popup.menu.add(0, 2, 1, getString(R.string.menu_power))
        popup.menu.add(0, 3, 2, getString(R.string.menu_restart))
        popup.menu.add(0, 4, 3, getString(R.string.menu_stop))
        popup.menu.add(0, 5, 4, getString(R.string.menu_about))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> (activity as? MainActivity)?.selectTab(R.id.tab_you)
                2 -> {
                    val panel = _binding?.powerPanel ?: return@setOnMenuItemClickListener false
                    panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
                3 -> {
                    if (Prefs.assistantEnabled) {
                        WakeWordService.start(requireContext())
                        toast("फिर से सुनना शुरू ✅")
                    } else toast("पहले SAPNA चालू करें")
                }
                4 -> _binding?.switchMaster?.isChecked = false
                5 -> showAbout()
            }
            true
        }
        popup.show()
    }

    private fun showAbout() {
        androidx.appcompat.app.AlertDialog.Builder(requireContext())
            .setTitle("POOJA AI")
            .setMessage("आपकी पर्सनल AI साथी — आवाज़ से फ़ोन चलाइए, बात कीजिए और काम करवाइए.\n\nWake word: “Hey Sapna”")
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun populateChips() {
        val group = binding.chipGroup
        group.removeAllViews()
        for (p in quickPrompts) {
            val chip = com.google.android.material.chip.Chip(requireContext())
            chip.text = p
            chip.isCheckable = false
            chip.isClickable = true
            chip.setOnClickListener { runCommand(p) }
            group.addView(chip)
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

    private fun refreshAvatarState() {
        val b = _binding ?: return
        val speakingNow = TtsManager.isSpeaking
        val mode = when {
            speakingNow -> AvatarView.Mode.SPEAKING
            listening || IdleState.isAwaitingCommand -> AvatarView.Mode.LISTENING
            thinking || IdleState.isProcessing -> AvatarView.Mode.THINKING
            else -> AvatarView.Mode.IDLE
        }
        b.avatar.setMode(mode)
        b.avatar.setSpeaking(speakingNow)

        val activeAudio = mode == AvatarView.Mode.LISTENING || mode == AvatarView.Mode.SPEAKING
        b.waveform.setActive(activeAudio)
        if (!activeAudio) b.waveform.setLevel(0f)

        b.micLabel.text = when (mode) {
            AvatarView.Mode.LISTENING -> getString(R.string.listening)
            AvatarView.Mode.THINKING -> getString(R.string.thinking)
            AvatarView.Mode.SPEAKING -> getString(R.string.speaking)
            else -> getString(R.string.tap_to_speak)
        }
    }

    private fun toggleListening() {
        if (listening) {
            recognizer.cancel()
            listening = false
            refreshAvatarState()
            return
        }
        if (!hasMic()) {
            requestMic()
            toast("Microphone permission चाहिए")
            return
        }
        listening = true
        _binding?.statusText?.text = getString(R.string.listening)
        recognizer.continuous = false
        recognizer.startListening()
        refreshAvatarState()
    }

    private fun runCommand(text: String) {
        if (text.isBlank()) return
        _binding?.statusText?.text = getString(R.string.thinking)
        thinking = true
        refreshAvatarState()
        lifecycleScope.launch {
            val reply = SapnaEngine.process(requireContext(), text, speak = true)
            _binding?.statusText?.text = reply
            thinking = false
            refreshAvatarState()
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
        val filter = IntentFilter().apply {
            addAction(SapnaEngine.ACTION_REPLY)
            addAction(SapnaEngine.ACTION_STATE)
        }
        ContextCompat.registerReceiver(
            requireContext(), replyReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        TtsManager.onRange = onRange
        TtsManager.onSpeakingChanged = onSpeakingChanged
        handler.post(poller)
        _binding?.let { b ->
            b.modeText.text = getString(R.string.mode_online)
            b.switchMaster.isChecked = Prefs.assistantEnabled
            b.switchWake.isChecked = Prefs.wakeWordEnabled
            b.switchContinuous.isChecked = Prefs.continuousListening
            applyMasterUi(Prefs.assistantEnabled)
            refreshAvatarState()
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poller)
        runCatching { requireContext().unregisterReceiver(replyReceiver) }
        if (TtsManager.onRange === onRange) TtsManager.onRange = null
        if (TtsManager.onSpeakingChanged === onSpeakingChanged) TtsManager.onSpeakingChanged = null
        recognizer.cancel()
        listening = false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
