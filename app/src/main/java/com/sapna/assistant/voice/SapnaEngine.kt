package com.sapna.assistant.voice

import android.content.Context
import android.content.Intent
import com.sapna.assistant.ai.AiClient
import com.sapna.assistant.ai.CommandParser
import com.sapna.assistant.ai.LocalBrain
import com.sapna.assistant.ai.ModeManager
import com.sapna.assistant.ai.Personality
import com.sapna.assistant.automation.AppController
import com.sapna.assistant.automation.AutomationController
import com.sapna.assistant.automation.SapnaAccessibilityService
import com.sapna.assistant.automation.SystemController
import com.sapna.assistant.core.Action
import com.sapna.assistant.core.ChatMessage
import com.sapna.assistant.core.ParsedCommand
import com.sapna.assistant.core.Prefs
import com.sapna.assistant.core.SapnaApp
import com.sapna.assistant.core.TtsManager
import com.sapna.assistant.files.FileManager
import com.sapna.assistant.media.MediaScanner
import com.sapna.assistant.media.MusicPlayerService
import com.sapna.assistant.media.YouTubeController
import com.sapna.assistant.whatsapp.NotificationReaderService
import com.sapna.assistant.whatsapp.WhatsAppController
import java.io.File

/**
 * The brain of SAPNA. Turns an utterance (from voice or the chat box) into an
 * action, runs it, persists it to history and produces the spoken reply.
 *
 * Also owns the "confirm before sending/deleting" safety flow and the global
 * emergency stop.
 */
object SapnaEngine {

    enum class State { IDLE, LISTENING, PROCESSING, SPEAKING }

    const val ACTION_STATE = "com.sapna.assistant.STATE"
    const val ACTION_REPLY = "com.sapna.assistant.REPLY"
    const val EXTRA_STATE = "state"
    const val EXTRA_TEXT = "text"

    @Volatile var state: State = State.IDLE
        private set

    private var pending: ParsedCommand? = null
    private var pendingPrompt: String = ""

    fun hasPending(): Boolean = pending != null
    fun clearPending() { pending = null; pendingPrompt = "" }

    fun setState(context: Context, s: State) {
        state = s
        val i = Intent(ACTION_STATE).setPackage(context.packageName).putExtra(EXTRA_STATE, s.name)
        context.sendBroadcast(i)
    }

    // ---------------------------------------------------------------- entry

    /** Process a full utterance and return the reply text (also speaks it). */
    suspend fun process(context: Context, utterance: String, speak: Boolean = true): String {
        val app = context.applicationContext
        val text = utterance.trim()
        if (text.isEmpty()) return ""

        val reply = handle(app, text)

        SapnaApp.instance.db.addMessage("user", text)
        SapnaApp.instance.db.addMessage("assistant", reply)

        val i = Intent(ACTION_REPLY).setPackage(app.packageName).putExtra(EXTRA_TEXT, reply)
        app.sendBroadcast(i)

        if (speak && reply.isNotBlank()) {
            setState(app, State.SPEAKING)
            TtsManager.speak(reply)
        }
        return reply
    }

    private suspend fun handle(context: Context, text: String): String {
        setState(context, State.PROCESSING)

        // ---- confirmation flow ----
        pending?.let { p ->
            val first = CommandParser.parseFirst(text)
            when (first.action) {
                Action.CONFIRM_YES -> {
                    val cmd = p
                    clearPending()
                    return execute(context, cmd)
                }
                Action.CONFIRM_NO -> {
                    clearPending()
                    return "ठीक है, रद्द कर दिया।"
                }
                else -> clearPending()  // treat as a brand-new command
            }
        }

        // ---- memory / preference capture ----
        rememberIfAsked(context, text)

        val commands = CommandParser.parseAll(text)
        if (commands.isEmpty()) return "समझ नहीं आया, फिर बोलिए।"

        val sb = StringBuilder()
        for (cmd in commands) {
            val reply = execute(context, cmd)
            if (reply.isNotBlank()) {
                if (sb.isNotEmpty()) sb.append(" ")
                sb.append(reply)
            }
        }
        return sb.toString().ifBlank { "हो गया।" }
    }

    // ---------------------------------------------------------------- execution

    private suspend fun execute(context: Context, cmd: ParsedCommand): String {
        // Commands that need confirmation before running (unless the user turned
        // the "confirm sensitive actions" setting off).
        if (cmd.requiresConfirmation && Prefs.confirmSensitive) {
            pending = cmd
            pendingPrompt = describePending(cmd)
            return pendingPrompt
        }
        return run(context, cmd)
    }

    private fun describePending(cmd: ParsedCommand): String = when (cmd.action) {
        Action.WHATSAPP_SEND ->
            "'${cmd.slots["message"]}' message ${cmd.slots["contact"]} को भेजना है — confirm करें?"
        Action.WHATSAPP_SHARE_FILE ->
            "${cmd.slots["query"]} ${cmd.slots["contact"]} को भेजना है — confirm करें?"
        Action.DELETE_FILE ->
            "'${cmd.slots["query"]}' delete करना है — confirm करें?"
        else -> "यह करना है — confirm करें?"
    }

    private suspend fun run(context: Context, cmd: ParsedCommand): String {
        val s = cmd.slots
        return when (cmd.action) {
            Action.EMERGENCY_STOP -> emergencyStop(context)
            Action.CONFIRM_YES -> "कोई pending काम नहीं है।"
            Action.CONFIRM_NO -> "ठीक है।"
            Action.HELP -> helpText()

            // ---- apps ----
            Action.OPEN_APP -> {
                val name = s["app"].orEmpty()
                when {
                    name.contains("youtube music") -> if (YouTubeController.openMusic(context)) "YouTube Music खोल दिया।" else "YouTube Music नहीं मिला।"
                    else -> {
                        val pkg = AppController.resolvePackage(context, name)
                        if (pkg == null) "मुझे '$name' नाम का कोई app नहीं मिला।"
                        else if (AppController.launchPackage(context, pkg)) "$name खोल दिया।" else "$name नहीं खुल पाया।"
                    }
                }
            }
            Action.CLOSE_APP -> if (AppController.close(context, s["app"].orEmpty())) "${s["app"]} बंद कर दिया।" else "माफ़ करें, ${s["app"]} को बंद नहीं कर पाई।"

            // ---- navigation ----
            Action.BACK -> gestureReply(context) { it.back() } ?: "बैक हो गया।"
            Action.HOME -> gestureReply(context) { it.goHome() } ?: "होम स्क्रीन खोल दी।"
            Action.RECENTS -> gestureReply(context) { it.recents() } ?: "हाल के ऐप्स खोल दिए।"
            Action.SCROLL_UP -> gestureReply(context) { it.scrollBackward() } ?: "ऊपर scroll कर दिया।"
            Action.SCROLL_DOWN -> gestureReply(context) { it.scrollForward() } ?: "नीचे scroll कर दिया।"
            Action.CLICK_TEXT -> {
                val target = s["text"].orEmpty()
                if (AutomationController.isReady() && AutomationController.waitAndClickByText(target, 4000))
                    "'$target' पर tap कर दिया।"
                else needAccessibility("'$target' पर tap करने")
            }
            Action.TYPE_TEXT -> {
                val target = s["text"].orEmpty()
                if (AutomationController.isReady() && (SapnaAccessibilityService.instance?.typeText(target) == true))
                    "टाइप कर दिया।"
                else needAccessibility("टाइप करने")
            }

            // ---- system ----
            Action.VOLUME_UP -> "आवाज़ बढ़ा दी (${SystemController.volumeUp(context)}%)."
            Action.VOLUME_DOWN -> "आवाज़ कम कर दी (${SystemController.volumeDown(context)}%)."
            Action.VOLUME_MUTE -> { SystemController.mute(context); "म्यूट कर दिया।" }
            Action.SET_VOLUME -> {
                val lvl = s["level"]?.toIntOrNull() ?: 50
                SystemController.setVolumePercent(context, lvl); "आवाज़ $lvl% कर दी।"
            }
            Action.BRIGHTNESS_UP -> "ब्राइटनेस बढ़ा दी (${SystemController.brightnessUp(context)}%)."
            Action.BRIGHTNESS_DOWN -> "ब्राइटनेस कम कर दी (${SystemController.brightnessDown(context)}%)."
            Action.BRIGHTNESS_SET -> {
                val lvl = s["level"]?.toIntOrNull() ?: 60
                if (SystemController.setBrightnessPercent(context, lvl)) "ब्राइटनेस $lvl% कर दी।"
                else "ब्राइटनेस बदलने के लिए 'Modify system settings' permission चाहिए, स्क्रीन खोल दी है।"
            }
            Action.WIFI_ON -> if (SystemController.setWifi(context, true)) "Wi-Fi चालू कर दिया।" else "Wi-Fi toggle के लिए panel खोल दिया — Android 10+ पर यही तरीका allowed है।"
            Action.WIFI_OFF -> if (SystemController.setWifi(context, false)) "Wi-Fi बंद कर दिया।" else "Wi-Fi panel खोल दिया।"
            Action.BLUETOOTH_ON -> if (SystemController.setBluetooth(context, true)) "Bluetooth चालू कर दिया।" else "Bluetooth settings खोल दी — नया Android सीधे toggle allowed नहीं करता।"
            Action.BLUETOOTH_OFF -> if (SystemController.setBluetooth(context, false)) "Bluetooth बंद कर दिया।" else "Bluetooth settings खोल दी।"
            Action.LOCK_SCREEN -> if (SystemController.lockScreen()) "स्क्रीन लॉक कर दी।" else needAccessibility("स्क्रीन लॉक करने")
            Action.READ_NOTIFICATIONS -> NotificationReaderService.readRecentAloud()

            // ---- web ----
            Action.SEARCH_WEB -> {
                val q = s["query"].orEmpty()
                if (openWebSearch(context, q)) "'$q' गूगल पर खोल दिया।" else "browser नहीं खुल पाया।"
            }

            // ---- files ----
            Action.OPEN_FILE, Action.SEARCH_FILE -> {
                val q = s["query"].orEmpty()
                val file = resolveFile(context, q)
                if (file == null) "'$q' नहीं मिली।"
                else if (cmd.action == Action.OPEN_FILE && FileManager.open(context, file)) "${file.name} खोल दी।"
                else if (cmd.action == Action.SEARCH_FILE) "${file.name} मिल गई (${FileManager.sizeLabel(file)})."
                else file.absolutePath
            }
            Action.DELETE_FILE -> {
                val q = s["query"].orEmpty()
                val file = resolveFile(context, q)
                if (file == null) "'$q' नहीं मिली, delete नहीं कर पाई।"
                else if (FileManager.delete(file)) "${file.name} delete कर दी।"
                else "delete नहीं कर पाई (permission?)."
            }
            Action.CREATE_FOLDER -> {
                val parent = FileManager.storageRoots().firstOrNull() ?: context.filesDir
                val f = FileManager.createFolder(parent, s["name"].orEmpty())
                if (f != null) "फ़ोल्डर ${f.name} बना दिया।" else "फ़ोल्डर नहीं बना पाई।"
            }
            Action.RENAME_FILE -> {
                val f = resolveFile(context, s["query"].orEmpty())
                if (f == null) "फाइल नहीं मिली।"
                else {
                    val r = FileManager.rename(f, s["newName"].orEmpty())
                    if (r != null) "नाम बदल दिया: ${r.name}." else "नाम नहीं बदल पाई।"
                }
            }
            Action.COPY_FILE, Action.MOVE_FILE -> {
                val f = resolveFile(context, s["query"].orEmpty())
                val destDir = File(s["destination"].orEmpty())
                if (f == null || !destDir.exists()) "फाइल या गंतव्य नहीं मिला।"
                else {
                    val r = if (cmd.action == Action.COPY_FILE) FileManager.copy(f, destDir) else FileManager.move(f, destDir)
                    if (r != null) "${f.name} ${if (cmd.action == Action.COPY_FILE) "copy" else "move"} कर दी।" else "नहीं कर पाई।"
                }
            }
            Action.SHARE_FILE -> {
                val f = resolveFile(context, s["query"].orEmpty())
                if (f == null) "फाइल नहीं मिली।"
                else if (FileManager.share(context, f)) "${f.name} share करने का option खोल दिया।"
                else "share नहीं कर पाई।"
            }

            // ---- WhatsApp ----
            Action.WHATSAPP_SEND -> {
                val contact = s["contact"].orEmpty()
                if (contact.isBlank()) "किसे मैसेज भेजना है, नाम बताइए।"
                else WhatsAppController.sendMessage(context, contact, s["message"].orEmpty())
            }
            Action.WHATSAPP_VOICE_MESSAGE -> WhatsAppController.sendVoiceMessage(context, s["contact"].orEmpty())
            Action.WHATSAPP_CALL -> WhatsAppController.call(context, s["contact"].orEmpty())
            Action.WHATSAPP_READ_CHAT -> WhatsAppController.readChat(context, s["contact"].orEmpty().ifBlank { null })
            Action.WHATSAPP_SHARE_FILE -> {
                val contact = s["contact"].orEmpty()
                val query = s["query"].orEmpty()
                val file = resolveMediaForShare(context, query)
                if (file == null) "'$query' जैसी कोई फाइल नहीं मिली।"
                else WhatsAppController.shareFile(context, contact, FileManager.uriFor(context, file), FileManager.mimeOf(file))
            }

            // ---- YouTube / music ----
            Action.YOUTUBE_SEARCH -> YouTubeController.play(context, s["query"].orEmpty(), music = s["query"]?.contains("music", true) == true)
            Action.PLAY_LOCAL_SONG -> playLocal(context, s["query"].orEmpty())
            Action.PAUSE_MUSIC -> { MusicPlayerService.pause(context); "म्यूजिक रोक दिया।" }
            Action.RESUME_MUSIC -> { MusicPlayerService.resume(context); "म्यूजिक चला दिया।" }
            Action.NEXT_TRACK -> { MusicPlayerService.next(context); "अगला गाना चला दिया।" }
            Action.PREV_TRACK -> { MusicPlayerService.prev(context); "पिछला गाना चला दिया।" }
            Action.STOP_MUSIC -> { MusicPlayerService.stop(context); "म्यूजिक बंद कर दिया।" }
            Action.CREATE_PLAYLIST -> {
                val name = s["name"].orEmpty().ifBlank { "My Playlist" }
                SapnaApp.instance.db.createPlaylist(name); "'$name' playlist बना दी।"
            }

            // ---- chat / AI ----
            Action.CHAT -> answerWithAi(context, s["text"] ?: cmd.rawText)
            else -> "यह काम अभी नहीं कर पाती।"
        }
    }

    // ---------------------------------------------------------------- AI

    private suspend fun answerWithAi(context: Context, text: String): String {
        if (text.isBlank()) return "जी, बताइए?"
        val memories = SapnaApp.instance.db.memories()
        if (ModeManager.isOnline(context)) {
            val history = SapnaApp.instance.db.recentMessages(12)
            val reply = AiClient.chat(Personality.systemPrompt(memories), history, text)
            if (!reply.startsWith("ERR:")) return reply
            // network/API failed mid-way — fall back gracefully
            LocalBrain.answer(context, text)?.let { return it }
            return offlineNotice(context)
        }
        LocalBrain.answer(context, text)?.let { return it }
        return offlineNotice(context)
    }

    private fun offlineNotice(context: Context): String =
        if (Prefs.hasApiKey) "अभी internet नहीं है, इसलिए सिर्फ local commands कर सकती हूँ।"
        else "AI जवाबों के लिए Settings में AI API key डालिए — तब तक मैं local commands चला सकती हूँ।"

    // ---------------------------------------------------------------- helpers

    private fun emergencyStop(context: Context): String {
        TtsManager.stop()
        MusicPlayerService.stop(context)
        clearPending()
        context.sendBroadcast(Intent(WakeWordService.ACTION_STOP_LISTENING).setPackage(context.packageName))
        setState(context, State.IDLE)
        return "ठीक है, रुक गई। आप command देते ही फिर तैयार हूँ।"
    }

    private fun helpText(): String =
        "मैं ऐप खोल सकती हूँ, WhatsApp पर मैसेज भेज सकती हूँ, गाने चला सकती हूँ, फाइलें ढूँढ सकती हूँ, " +
            "volume और brightness बदल सकती हूँ और सवालों के जवाब दे सकती हूँ। बोलिए क्या करना है?"

    private fun gestureReply(context: Context, block: (SapnaAccessibilityService) -> Boolean): String? {
        val svc = SapnaAccessibilityService.instance ?: return needAccessibility("यह करने")
        return if (block(svc)) null else needAccessibility("यह करने")
    }

    private fun needAccessibility(what: String): String =
        "$what के लिए Accessibility service चालू करें — Settings > Accessibility > SAPNA."

    private fun openWebSearch(context: Context, q: String): Boolean {
        val uri = android.net.Uri.parse("https://www.google.com/search?q=${android.net.Uri.encode(q)}")
        return runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    private fun resolveFile(context: Context, query: String): File? {
        val q = query.trim()
        if (q.isEmpty()) return null
        // direct path
        File(q).takeIf { it.exists() }?.let { return it }
        return FileManager.search(context, q, 1).firstOrNull()
    }

    private fun resolveMediaForShare(context: Context, query: String): File? {
        val q = query.lowercase()
        return when {
            q.contains("photo") || q.contains("image") || q.contains("pic") -> FileManager.latestMedia(context, "image")
            q.contains("video") -> FileManager.latestMedia(context, "video")
            q.contains("song") || q.contains("gaana") || q.contains("mp3") || q.contains("music") -> FileManager.latestMedia(context, "audio")
            else -> resolveFile(context, query)
        }
    }

    private fun playLocal(context: Context, query: String): String {
        val matches = MediaScanner.search(context, query)
        if (matches.isEmpty()) {
            // fall back to YouTube for online playback
            return if (ModeManager.isNetworkAvailable(context)) {
                YouTubeController.search(context, query)
                "local गाना नहीं मिला, YouTube पर '$query' खोल दिया।"
            } else "local music में '$query' नहीं मिला।"
        }
        val song = matches.first()
        val queue = matches.map { it.path }
        MusicPlayerService.playQueue(context, queue, 0)
        return "'${song.title}' चला दिया।"
    }

    private fun rememberIfAsked(context: Context, text: String) {
        val t = text.lowercase()
        val mem = Regex("(?i)^(?:yaad rakho|remember|note karo|याद रखो)\\s*(?:ki|that)?\\s*(.+)$").find(text)
        if (mem != null) {
            val fact = mem.groupValues[1].trim()
            if (fact.isNotBlank()) {
                SapnaApp.instance.db.upsertMemory(fact.take(60), fact)
                return
            }
        }
        val name = Regex("(?i)^(?:mera naam|my name is|i am)\\s+(.+?)\\s*(?:hai|is|है)?$").find(text)
        if (name != null && !t.contains("sapna")) {
            val n = name.groupValues[1].trim()
            if (n.length in 2..30) Prefs.userName = n.replaceFirstChar { it.uppercase() }
        }
    }
}
