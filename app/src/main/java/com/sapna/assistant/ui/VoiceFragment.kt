package com.sapna.assistant.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.sapna.assistant.core.Prefs
import com.sapna.assistant.core.TtsManager
import com.sapna.assistant.databinding.FragmentVoiceBinding

/** Voice settings: gender, language, pitch and speaking speed. */
class VoiceFragment : Fragment() {

    private var _binding: FragmentVoiceBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _binding = FragmentVoiceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Gender
        binding.toggleGender.check(
            if (Prefs.voiceGender == "male") binding.btnMale.id else binding.btnFemale.id
        )
        binding.toggleGender.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            Prefs.voiceGender = if (checkedId == binding.btnMale.id) "male" else "female"
            TtsManager.applyPreferences()
        }

        // Language
        binding.toggleLanguage.check(
            when (Prefs.voiceLanguage) {
                "hi" -> binding.btnLangHi.id
                "en" -> binding.btnLangEn.id
                else -> binding.btnLangAuto.id
            }
        )
        binding.toggleLanguage.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            Prefs.voiceLanguage = when (checkedId) {
                binding.btnLangHi.id -> "hi"
                binding.btnLangEn.id -> "en"
                else -> "auto"
            }
            TtsManager.applyPreferences()
        }

        // Pitch (0.6 .. 1.8)
        binding.seekPitch.progress = pitchToProgress(Prefs.voicePitch)
        updatePitchLabel(Prefs.voicePitch)
        binding.seekPitch.setOnSeekBarChangeListener(object : SimpleSeek() {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val pitch = 0.6f + (progress / 100f) * 1.2f
                Prefs.voicePitch = pitch
                updatePitchLabel(pitch)
                TtsManager.applyPreferences()
            }
        })

        // Rate (0.5 .. 2.0)
        binding.seekRate.progress = rateToProgress(Prefs.voiceRate)
        updateRateLabel(Prefs.voiceRate)
        binding.seekRate.setOnSeekBarChangeListener(object : SimpleSeek() {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val rate = 0.5f + (progress / 100f) * 1.5f
                Prefs.voiceRate = rate
                updateRateLabel(rate)
                TtsManager.applyPreferences()
            }
        })

        binding.btnTest.setOnClickListener {
            TtsManager.applyPreferences()
            TtsManager.speak("नमस्ते, मैं सपना हूँ। Hello, I am SAPNA. आप कैसे हैं?")
        }

        updateEngineLabel()
        TtsManager.onReady = { _binding?.let { updateEngineLabel() } }
    }

    private fun updateEngineLabel() {
        binding.textEngine.text =
            if (TtsManager.isReady()) "TTS engine: ready ✓" else "TTS engine: initialising…"
    }

    private fun updatePitchLabel(p: Float) {
        binding.labelPitch.text = "Pitch: %.2f".format(p)
    }

    private fun updateRateLabel(r: Float) {
        binding.labelRate.text = "Speaking speed: %.2f×".format(r)
    }

    private fun pitchToProgress(p: Float) = ((p - 0.6f) / 1.2f * 100f).toInt().coerceIn(0, 100)
    private fun rateToProgress(r: Float) = ((r - 0.5f) / 1.5f * 100f).toInt().coerceIn(0, 100)

    override fun onDestroyView() {
        super.onDestroyView()
        TtsManager.onReady = null
        _binding = null
    }

    private abstract class SimpleSeek : android.widget.SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
        override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
    }
}
