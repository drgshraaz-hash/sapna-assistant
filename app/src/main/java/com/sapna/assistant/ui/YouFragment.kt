package com.sapna.assistant.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.sapna.assistant.R
import com.sapna.assistant.ai.AiClient
import com.sapna.assistant.ai.ModeManager
import com.sapna.assistant.automation.SapnaAccessibilityService
import com.sapna.assistant.automation.SystemController
import com.sapna.assistant.core.Prefs
import com.sapna.assistant.core.SapnaApp
import com.sapna.assistant.databinding.FragmentYouBinding
import kotlinx.coroutines.launch

/** "You" tab: personality, name, theme, AI settings, permissions, memories, journal, battery. */
class YouFragment : Fragment() {

    private var _binding: FragmentYouBinding? = null
    private val binding get() = _binding!!

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermissions() }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.let { showBattery(it) }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _binding = FragmentYouBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // ---- personality ----
        binding.togglePersonality.check(
            when (Prefs.personality) {
                "professional" -> binding.pProfessional.id
                "casual" -> binding.pCasual.id
                else -> binding.pFriendly.id
            }
        )
        binding.togglePersonality.addOnButtonCheckedListener { _, id, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            Prefs.personality = when (id) {
                binding.pProfessional.id -> "professional"
                binding.pCasual.id -> "casual"
                else -> "friendly"
            }
            binding.personalityDesc.text = personalityDesc()
        }
        binding.personalityDesc.text = personalityDesc()

        // ---- name ----
        binding.editName.setText(Prefs.userName)
        binding.editName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val n = binding.editName.text.toString().trim()
                if (n.isNotEmpty()) Prefs.userName = n
            }
        }

        // ---- theme ----
        binding.switchTheme.isChecked = Prefs.lightTheme
        binding.switchTheme.setOnCheckedChangeListener { _, checked ->
            if (checked != Prefs.lightTheme) {
                Prefs.lightTheme = checked
                (activity as? MainActivity)?.recreateForTheme()
            }
        }

        // ---- notification reading ----
        binding.switchReadNotif.isChecked = Prefs.readNotificationsAloud
        binding.switchReadNotif.setOnCheckedChangeListener { _, checked ->
            Prefs.readNotificationsAloud = checked
        }

        // ---- AI settings ----
        binding.editBaseUrl.setText(Prefs.aiBaseUrl)
        binding.editModel.setText(Prefs.aiModel)
        binding.editApiKey.hint = if (Prefs.hasApiKey) "API key saved (encrypted) — blank रखने पर वही रहेगी" else "API key (stored encrypted)"

        // ---- AI provider presets: plug in ANY company's OpenAI-compatible key ----
        val presets = mapOf(
            binding.presetOpenai to ("https://api.openai.com/v1" to "gpt-4o-mini"),
            binding.presetDeepseek to ("https://api.deepseek.com/v1" to "deepseek-chat"),
            binding.presetGemini to ("https://generativelanguage.googleapis.com/v1beta/openai" to "gemini-1.5-flash"),
            binding.presetOpenrouter to ("https://openrouter.ai/api/v1" to "openai/gpt-4o-mini"),
            binding.presetGroq to ("https://api.groq.com/openai/v1" to "llama-3.3-70b-versatile")
        )
        // Pre-select the preset that matches the saved base URL.
        val currentBase = Prefs.aiBaseUrl.trimEnd('/')
        presets.entries.firstOrNull { it.value.first.trimEnd('/') == currentBase }?.key?.isChecked = true
        binding.providerChips.setOnCheckedStateChangeListener { _, checkedIds ->
            if (checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val chip = binding.providerChips.findViewById<com.google.android.material.chip.Chip>(checkedIds[0])
            val preset = presets[chip]
            if (preset != null) {
                binding.editBaseUrl.setText(preset.first)
                binding.editModel.setText(preset.second)
                toast("Provider set — अब API key डालकर “Save AI settings” दबाएँ")
            } else {
                toast("Custom: अपनी base URL + model + key डालिए (कोई भी company)")
            }
        }

        binding.switchOffline.isChecked = Prefs.offlineOnly
        binding.switchOffline.setOnCheckedChangeListener { _, checked ->
            Prefs.offlineOnly = checked
            refreshAiStatus()
        }
        binding.btnSaveAi.setOnClickListener { saveAi() }
        binding.btnTestAi.setOnClickListener { testAi() }
        refreshAiStatus()

        // ---- battery ----
        binding.switchBatterySaver.isChecked = Prefs.batterySaver
        binding.switchBatterySaver.setOnCheckedChangeListener { _, checked ->
            Prefs.batterySaver = checked
        }
        binding.btnBatteryOpt.setOnClickListener { requestIgnoreBatteryOptimizations() }

        // ---- dynamic sections ----
        refreshPermissions()
        refreshMemories()
        refreshJournal()
        binding.btnAddMemory.setOnClickListener { addMemoryDialog() }
        binding.btnAddJournal.setOnClickListener { addJournalDialog() }
    }

    // ------------------------------------------------------------ AI

    private fun personalityDesc(): String = when (Prefs.personality) {
        "professional" -> "Pro — pyaar bhara, caring girlfriend (hamesha respectful)"
        "casual" -> "Normal — relaxed, neutral, apna natural self"
        else -> "Friendly — warm, loyal dost, teeno me sabse apnapan"
    }

    private fun saveAi() {
        Prefs.aiBaseUrl = binding.editBaseUrl.text.toString().trim().ifBlank { "https://api.openai.com/v1" }
        Prefs.aiModel = binding.editModel.text.toString().trim().ifBlank { "gpt-4o-mini" }
        val key = binding.editApiKey.text.toString().trim()

        // Actually verify the key was encrypted + stored — do not claim success blindly.
        if (key.isNotEmpty() && !Prefs.setApiKeySecurely(key)) {
            refreshAiStatus()
            binding.aiStatus.text = "⚠️ Key save नहीं हो पाई (Keystore/encryption fail). दोबारा try करें।"
            toast("API key save नहीं हो पाई ⚠️")
            return
        }

        // A freshly saved key is useless while "offline only" blocks the cloud.
        if (key.isNotEmpty() && binding.switchOffline.isChecked) {
            binding.switchOffline.isChecked = false
            toast("Key save ✅ — “Offline only” off कर दिया ताकि AI चले")
        } else if (key.isNotEmpty()) {
            toast("API key save हो गई ✅ अब “Test AI” दबाएँ")
        } else {
            toast("AI settings save हो गईं")
        }
        Prefs.offlineOnly = binding.switchOffline.isChecked
        binding.editApiKey.setText("")
        binding.editApiKey.hint =
            if (Prefs.hasApiKey) "API key saved (encrypted) — blank रखने पर वही रहेगी"
            else "API key (stored encrypted)"
        refreshAiStatus()
    }

    private fun refreshAiStatus() {
        val b = _binding ?: return
        b.aiStatus.text = when {
            !Prefs.hasApiKey -> "AI: ऑफ़लाइन — कोई API key save नहीं है"
            Prefs.offlineOnly -> "AI: बंद — “Offline only” चालू है (key मौजूद है)"
            ModeManager.isOnline(requireContext()) -> "AI: ऑनलाइन तैयार ✓ (${Prefs.aiModel})"
            else -> "AI: key है, पर इंटरनेट नहीं — अभी ऑफ़लाइन जवाब"
        }
    }

    private fun testAi() {
        val b = _binding ?: return
        if (!Prefs.hasApiKey) {
            toast("पहले API key save करें")
            return
        }
        b.btnTestAi.isEnabled = false
        b.aiStatus.text = "AI test… भेज रही हूँ…"
        viewLifecycleOwner.lifecycleScope.launch {
            val reply = AiClient.chat(
                systemPrompt = "You are a helpful assistant. Reply in one short line.",
                history = emptyList(),
                userText = "Reply exactly: SAPNA ready"
            )
            if (_binding == null) return@launch
            b.btnTestAi.isEnabled = true
            if (reply.startsWith("ERR:")) {
                b.aiStatus.text = "❌ AI fail: ${reply.removePrefix("ERR:").take(140)}"
                toast("AI नहीं चला — status देखें")
            } else {
                b.aiStatus.text = "✅ AI काम कर रहा है · जवाब: ${reply.take(80)}"
                toast("AI काम कर रहा है ✅")
            }
        }
    }

    // ------------------------------------------------------------ permissions

    private fun refreshPermissions() {
        val c = binding.permContainer
        c.removeAllViews()
        val ctx = requireContext()
        val pkg = ctx.packageName

        fun granted(perm: String) =
            ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

        addPermRow("Microphone (voice commands)", granted(Manifest.permission.RECORD_AUDIO)) {
            permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
        }
        addPermRow("Contacts (find contact by name)", granted(Manifest.permission.READ_CONTACTS)) {
            permLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addPermRow("Notifications", granted(Manifest.permission.POST_NOTIFICATIONS)) {
                permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
            addPermRow("Media files (music/photos/videos)", granted(Manifest.permission.READ_MEDIA_AUDIO)) {
                permLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_MEDIA_AUDIO,
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO
                    )
                )
            }
        } else {
            addPermRow("Storage (music/photos/files)", granted(Manifest.permission.READ_EXTERNAL_STORAGE)) {
                permLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            addPermRow("Bluetooth", granted(Manifest.permission.BLUETOOTH_CONNECT)) {
                permLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
            }
        }

        addPermRow("Accessibility Service (tap/type/scroll)", isAccessibilityEnabled()) {
            openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }
        addPermRow("Notification access (read aloud)", isNotificationAccessEnabled()) {
            openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
        addPermRow("Modify system settings (brightness)", SystemController.canWriteSettings(ctx)) {
            SystemController.requestWriteSettings(ctx)
        }

        binding.permDashboardText.text =
            "SAPNA only uses Android-supported APIs and explains each request. Nothing is bypassed."
    }

    private fun addPermRow(label: String, granted: Boolean, onFix: () -> Unit) {
        val row = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val name = TextView(requireContext()).apply {
            text = label
            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val status = TextView(requireContext()).apply {
            text = if (granted) "Granted ✓" else "Grant"
            setTextColor(ContextCompat.getColor(requireContext(), if (granted) R.color.neon_cyan else R.color.neon_pink))
            textSize = 13f
            setPadding(dp(12), 0, 0, 0)
            isClickable = true
            setOnClickListener { if (!granted) onFix() else Toast.makeText(context, "Already granted", Toast.LENGTH_SHORT).show() }
        }
        row.addView(name)
        row.addView(status)
        binding.permContainer.addView(row)
    }

    private fun isAccessibilityEnabled(): Boolean {
        if (SapnaAccessibilityService.instance != null) return true
        val enabled = Settings.Secure.getString(
            requireContext().contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any {
            it.contains(requireContext().packageName) && it.contains("SapnaAccessibilityService")
        }
    }

    private fun isNotificationAccessEnabled(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(requireContext())
            .contains(requireContext().packageName)

    private fun openSettings(action: String) {
        runCatching {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { toast("Settings नहीं खुल पाई") }
    }

    // ------------------------------------------------------------ memories

    private fun refreshMemories() {
        val c = binding.memoryContainer
        c.removeAllViews()
        val list = SapnaApp.instance.db.memories()
        if (list.isEmpty()) {
            c.addView(hint("कुछ भी याद नहीं है। बोलिए “yaad rakho …”"))
            return
        }
        list.forEach { m ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val tv = TextView(requireContext()).apply {
                text = m.value
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val del = TextView(requireContext()).apply {
                text = "✕"
                setTextColor(ContextCompat.getColor(requireContext(), R.color.neon_pink))
                textSize = 16f
                setPadding(dp(12), 0, dp(4), 0)
                setOnClickListener {
                    SapnaApp.instance.db.deleteMemory(m.id)
                    refreshMemories()
                }
            }
            row.addView(tv)
            row.addView(del)
            c.addView(row)
        }
    }

    private fun addMemoryDialog() {
        val input = EditText(requireContext()).apply {
            hint = "क्या याद रखना है?"
            setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
        }
        AlertDialog.Builder(requireContext())
            .setTitle("Add a memory")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val fact = input.text.toString().trim()
                if (fact.isNotEmpty()) {
                    SapnaApp.instance.db.upsertMemory(fact.take(60), fact)
                    refreshMemories()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------ journal

    private fun refreshJournal() {
        val c = binding.journalContainer
        c.removeAllViews()
        val list = SapnaApp.instance.db.journal()
        if (list.isEmpty()) {
            c.addView(hint("कोई journal entry नहीं है।"))
            return
        }
        list.forEach { e ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val title = TextView(requireContext()).apply {
                text = e.title
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            val body = TextView(requireContext()).apply {
                text = e.body
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary))
                textSize = 13f
            }
            row.addView(title)
            row.addView(body)
            row.setOnLongClickListener {
                SapnaApp.instance.db.deleteJournal(e.id)
                refreshJournal()
                true
            }
            c.addView(row)
        }
    }

    private fun addJournalDialog() {
        val ctx = requireContext()
        val title = EditText(ctx).apply {
            hint = "Title"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
        }
        val body = EditText(ctx).apply {
            hint = "आज क्या हुआ?"
            setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            minLines = 3
        }
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(title)
            addView(body)
        }
        AlertDialog.Builder(ctx)
            .setTitle("New journal entry")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val t = title.text.toString().trim().ifBlank { "Journal" }
                val b = body.text.toString().trim()
                if (b.isNotEmpty()) {
                    SapnaApp.instance.db.addJournal(t, b)
                    refreshJournal()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------ battery

    private fun showBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (level < 0 || scale <= 0) return
        val pct = level * 100 / scale
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        _binding?.batteryText?.text =
            "Battery: $pct% — ${if (charging) "charging" else "on battery"}. " +
                "Wake-word listening ${if (Prefs.batterySaver) "pauses when screen off to save power" else "stays active"}."
    }

    private fun requestIgnoreBatteryOptimizations() {
        val ctx = requireContext()
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        if (pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true) {
            toast("Already ignoring battery optimisation")
            return
        }
        val ok = runCatching {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(android.net.Uri.parse("package:${ctx.packageName}"))
            )
        }.isSuccess
        if (!ok) openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }

    // ------------------------------------------------------------ helpers

    private fun hint(text: String) = TextView(requireContext()).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted))
        textSize = 13f
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()

    override fun onResume() {
        super.onResume()
        requireContext().registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        refreshPermissions()
        refreshAiStatus()
    }

    override fun onPause() {
        super.onPause()
        runCatching { requireContext().unregisterReceiver(batteryReceiver) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
