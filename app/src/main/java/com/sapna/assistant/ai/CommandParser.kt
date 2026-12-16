package com.sapna.assistant.ai

import com.sapna.assistant.core.Action
import com.sapna.assistant.core.ParsedCommand
import java.util.Locale

/**
 * Parses Hindi / English / Hinglish spoken (or typed) commands into a
 * [ParsedCommand]. This runs fully offline and powers most phone actions
 * without needing the cloud AI. Anything that does not match falls back to
 * a CHAT action handled by [SapnaEngine] (online AI or [LocalBrain]).
 *
 * Supports multiple commands in one sentence split by "aur / and / then / phir".
 */
object CommandParser {

    // ---------------------------------------------------------------- public

    fun parseAll(input: String): List<ParsedCommand> {
        val cleaned = stripWakeWord(input)
        if (cleaned.isBlank()) return listOf(ParsedCommand(Action.NONE, rawText = input))
        val parts = splitCommands(cleaned)
        return parts.map { parseOne(it) }
    }

    fun parseFirst(input: String): ParsedCommand = parseAll(input).firstOrNull()
        ?: ParsedCommand(Action.NONE, rawText = input)

    // ---------------------------------------------------------------- helpers

    private fun stripWakeWord(input: String): String {
        var s = input.trim()
        val wake = listOf(
            "hey sapna", "hey सपना", "hi sapna", "ok sapna", "अरे सपना",
            "sapna", "सपना", "सप्ना"
        ).sortedByDescending { it.length }
        for (w in wake) {
            if (s.lowercase(Locale.ROOT).startsWith(w)) {
                s = s.substring(w.length).trimStart(' ', ',', '.', '!', '?', ':', '-')
                break
            }
        }
        return s.trim()
    }

    private fun splitCommands(input: String): List<String> {
        val separators = listOf(" और ", " aur ", " then ", " then,", " phir ", " uske baad ", " and then ", " and ", " & ")
        var parts = listOf(input)
        for (sep in separators) {
            val next = ArrayList<String>()
            for (p in parts) next.addAll(p.split(sep))
            parts = next
        }
        return parts.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun n(v: Int?) = v?.toString() ?: ""

    /** Parses digits or common Hindi words to an Int. */
    fun parseNumber(s: String): Int? {
        val digits = Regex("\\d+").find(s)?.value?.toIntOrNull()
        if (digits != null) return digits
        val words = mapOf(
            "das" to 10, "bees" to 20, "tees" to 30, "chalis" to 40, "pachas" to 50,
            "saath" to 60, "sattar" to 70, "assi" to 80, "nabbe" to 90, "sau" to 100,
            "दस" to 10, "बीस" to 20, "तीस" to 30, "चालीस" to 40, "पचास" to 50,
            "साठ" to 60, "सत्तर" to 70, "अस्सी" to 80, "नब्बे" to 90
        )
        val l = s.lowercase(Locale.ROOT)
        words.entries.firstOrNull { l.contains(it.key) }?.let { return it.value }
        return null
    }

    // ---------------------------------------------------------------- core

    fun parseOne(input: String): ParsedCommand {
        val original = input.trim()
        val t = original.lowercase(Locale.ROOT)

        // ---- emergency stop ("Sapna Stop" and close Hindi variants) ----
        val stopWords = listOf("stop", "ruko", "रुको", "ruk jao", "रुक जाओ", "bas karo", "बस करो", "bas", "बस")
        if (t.contains("sapna") && stopWords.any { t.contains(it) }) {
            return ParsedCommand(Action.EMERGENCY_STOP, rawText = original)
        }
        if (t in listOf("stop", "emergency stop", "ruko", "रुको", "bas", "बस", "ruk jao")) {
            return ParsedCommand(Action.EMERGENCY_STOP, rawText = original)
        }

        // ---- yes / no confirmation ----
        if (t in listOf("yes", "haan", "ha", "haa", "ok", "okay", "confirm", "sure", "bhejo", "send", "bhej do", "हाँ", "हां", "ठीक है", "भेज दो")) {
            return ParsedCommand(Action.CONFIRM_YES, rawText = original)
        }
        if (t in listOf("no", "nahi", "na", "cancel", "mat bhejo", "stop", "नहीं", "ना", "मत भेजो", "रद्द")) {
            return ParsedCommand(Action.CONFIRM_NO, rawText = original)
        }

        // ================= WhatsApp call =================
        Regex("(?i)^(?:whatsapp\\s+(?:par|pe|per)\\s+)?(.+?)\\s+ko\\s+(?:whatsapp\\s+(?:par|pe|per)\\s+)?(?:call|phone|कॉल)\\s*(?:karo|kar do|kro|laga do|करो|लगाओ)?$")
            .find(original)?.let { m ->
                return ParsedCommand(Action.WHATSAPP_CALL, mapOf("contact" to m.groupValues[1].trim()), original)
            }

        // ================= WhatsApp: voice message =================
        if (t.contains("voice message") || (t.contains("voice") && t.contains("message"))) {
            Regex("(?i)^(.+?)\\s+ko\\s+(.+)$").find(original)?.let { m ->
                return ParsedCommand(
                    Action.WHATSAPP_VOICE_MESSAGE,
                    mapOf("contact" to m.groupValues[1].trim()), original
                )
            }
        }

        // ================= WhatsApp: share a file/photo =================
        Regex("(?i)^(?:whatsapp\\s+(?:par|pe)\\s+)?(.+?)\\s+ko\\s+(?:meri\\s+|mera\\s+|my\\s+)?(photo|image|picture|pic|video|document|doc|pdf|file|song|gaana|mp3|music)\\s*(?:bhej\\w*|send\\s*kar\\w*|share\\s*kar\\w*|भेज\\w*)?$")
            .find(original)?.let { m ->
                return ParsedCommand(
                    Action.WHATSAPP_SHARE_FILE,
                    mapOf("contact" to m.groupValues[1].trim(), "query" to m.groupValues[2].trim()),
                    original, requiresConfirmation = true
                )
            }

        // ================= WhatsApp: read chat =================
        if ((t.contains("whatsapp") || t.contains("व्हाट्सएप"))
            && (t.contains("padho") || t.contains("read") || t.contains("messages") || t.contains("सुनाओ") || t.contains("padh do"))) {
            val contact = Regex("(?i)^(.+?)\\s+(?:ke|ki|का|की)?\\s*whatsapp").find(original)?.groupValues?.get(1)?.trim().orEmpty()
            return ParsedCommand(Action.WHATSAPP_READ_CHAT, mapOf("contact" to contact), original)
        }

        // ================= WhatsApp: send message (multiple phrasings) =================
        val wa = parseWhatsAppSend(original)
        if (wa != null) return wa

        // ================= YouTube (must precede generic "play/gaana") =================
        if (t.contains("youtube") || t.contains("यूट्यूब") || t.contains("you tube")) {
            if (t.contains("kholo") || t.contains("open") || t.contains("chalu karo") || t.contains("launch")) {
                val q = extractAfterKeywordQuery(original)
                if (q.isNullOrBlank()) {
                    return ParsedCommand(Action.OPEN_APP, mapOf("app" to "youtube"), original)
                }
                return ParsedCommand(Action.YOUTUBE_SEARCH, mapOf("query" to q), original)
            }
            if (t.contains("music") && (t.contains("kholo") || t.contains("open")))
                return ParsedCommand(Action.OPEN_APP, mapOf("app" to "youtube music"), original)
            val q = extractYouTubeQuery(original)
            return ParsedCommand(Action.YOUTUBE_SEARCH, mapOf("query" to q.trim()), original)
        }

        // ================= Music playback =================
        if (matchesAny(t, "pause music", "music pause", "pause karo", "music roko", "gaana roko", "pause", "roko", "रोको")) {
            return ParsedCommand(Action.PAUSE_MUSIC, rawText = original)
        }
        if (matchesAny(t, "resume", "resume music", "continue music", "chalao dobara", "फिर चलाओ", "wahi chalao")) {
            return ParsedCommand(Action.RESUME_MUSIC, rawText = original)
        }
        if (matchesAny(t, "next song", "next track", "agla gaana", "agla gana", "next gaana", "अगला गाना", "agla", "next")) {
            if (t.contains("song") || t.contains("gaana") || t.contains("gana") || t.contains("गाना") ||
                t.contains("track") || t.contains("agla") || t == "next")
                return ParsedCommand(Action.NEXT_TRACK, rawText = original)
        }
        if (matchesAny(t, "previous song", "prev song", "pichla gaana", "pichla gana", "पिछला गाना", "previous", "prev")) {
            if (t.contains("song") || t.contains("gaana") || t.contains("gana") || t.contains("गाना") ||
                t.contains("pichla") || t == "previous" || t == "prev")
                return ParsedCommand(Action.PREV_TRACK, rawText = original)
        }
        if (matchesAny(t, "stop music", "music band", "music stop", "gaana band", "gaana roko", "music off", "म्यूजिक बंद", "गाना बंद", "music bund")) {
            return ParsedCommand(Action.STOP_MUSIC, rawText = original)
        }
        if (t.contains("playlist") && (t.contains("banao") || t.contains("create") || t.contains("banado") || t.contains("बनाओ"))) {
            val name = Regex("(?i)(?:playlist|प्लेलिस्ट)\\s*(?:banao|create|banado|बनाओ)?\\s*(.+)?$")
                .find(original)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            return ParsedCommand(Action.CREATE_PLAYLIST, mapOf("name" to name), original)
        }
        if (t.contains("gaana") || t.contains("gana") || t.contains("song") || t.contains("music") || t.contains("गाना") || t.contains("संगीत") || t.contains("bajao") || t.contains("play karo") || t.contains("chalao")) {
            val localHint = t.contains("local") || t.contains("offline") || t.contains("mp3") ||
                t.contains("phone me") || t.contains("download") || t.contains("meri") || t.contains("memory")
            val q = extractMusicQuery(original)
            if (q.isNotBlank()) {
                return if (localHint || !t.contains("youtube"))
                    ParsedCommand(Action.PLAY_LOCAL_SONG, mapOf("query" to q), original)
                else ParsedCommand(Action.YOUTUBE_SEARCH, mapOf("query" to q), original)
            }
            // bare "play"/"chalao" -> open YouTube Music / resume
            return ParsedCommand(Action.RESUME_MUSIC, rawText = original)
        }

        // ================= Volume =================
        if (t.contains("volume") || t.contains("awaaz") || t.contains("आवाज़") || t.contains("आवाज") || t.contains("sound")) {
            val num = Regex("(\\d{1,3})").find(t)?.value?.toIntOrNull()
            if (t.contains("mute") || t.contains("silent") || (t.contains("band") && num == null) || t.contains("शांत"))
                return ParsedCommand(Action.VOLUME_MUTE, rawText = original)
            if (num != null && (t.contains("set") || t.contains("percent") || t.contains("karo") || t.contains("%")))
                return ParsedCommand(Action.SET_VOLUME, mapOf("level" to num.coerceIn(0, 100).toString()), original)
            if (t.contains("up") || t.contains("badha") || t.contains("increase") || t.contains("tez") || t.contains("बढ़ा") || t.contains("zyada"))
                return ParsedCommand(Action.VOLUME_UP, rawText = original)
            if (t.contains("down") || t.contains("kam") || t.contains("decrease") || t.contains("reduce") || t.contains("कम") || t.contains("halka"))
                return ParsedCommand(Action.VOLUME_DOWN, rawText = original)
            if (t.contains("max") || t.contains("full"))
                return ParsedCommand(Action.SET_VOLUME, mapOf("level" to "100"), original)
        }

        // ================= Brightness =================
        if (t.contains("brightness") || t.contains("bright") || t.contains("चमक") || t.contains("screen light") || t.contains("display light")) {
            val num = Regex("(\\d{1,3})").find(t)?.value?.toIntOrNull()
            if (num != null && (t.contains("set") || t.contains("percent") || t.contains("karo") || t.contains("%")))
                return ParsedCommand(Action.BRIGHTNESS_SET, mapOf("level" to num.coerceIn(1, 100).toString()), original)
            if (t.contains("up") || t.contains("badha") || t.contains("increase") || t.contains("tez") || t.contains("बढ़ा") || t.contains("zyada") || t.contains("full"))
                return ParsedCommand(Action.BRIGHTNESS_UP, rawText = original)
            if (t.contains("down") || t.contains("kam") || t.contains("decrease") || t.contains("dim") || t.contains("कम") || t.contains("halka"))
                return ParsedCommand(Action.BRIGHTNESS_DOWN, rawText = original)
        }

        // ================= Wi-Fi =================
        if (t.contains("wifi") || t.contains("wi-fi") || t.contains("वाईफाई") || t.contains("वाई-फाई") || t.contains("internet on") || t.contains("internet off")) {
            val off = t.contains("off") || t.contains("band") || t.contains("बंद") || t.contains("disable")
            return ParsedCommand(if (off) Action.WIFI_OFF else Action.WIFI_ON, rawText = original)
        }

        // ================= Bluetooth =================
        if (t.contains("bluetooth") || t.contains("ब्लूटूथ") || (t.contains("bt") && (t.contains("on") || t.contains("off") || t.contains("band")))) {
            val off = t.contains("off") || t.contains("band") || t.contains("बंद") || t.contains("disable")
            return ParsedCommand(if (off) Action.BLUETOOTH_OFF else Action.BLUETOOTH_ON, rawText = original)
        }

        // ================= Lock screen =================
        if ((t.contains("lock") || t.contains("लॉक")) &&
            (t.contains("phone") || t.contains("screen") || t.contains("mobile") || t.contains("फोन") || t == "lock" || t.contains("lock karo") || t.contains("lock the")))
            return ParsedCommand(Action.LOCK_SCREEN, rawText = original)

        // ================= Read notifications =================
        if ((t.contains("notification") || t.contains("नोटिफिकेशन") || t.contains("messages aaye") || t.contains("kya message") || t.contains("kya aaya"))
            && (t.contains("read") || t.contains("padho") || t.contains("sunao") || t.contains("सुनाओ") || t.contains("batao") || t.contains("बताओ") || t.contains("kya")))
            return ParsedCommand(Action.READ_NOTIFICATIONS, rawText = original)

        // ================= Navigation =================
        if (t == "back" || t == "go back" || t.contains("peeche jao") || t.contains("पीछे जाओ") || t.contains("back karo") || t.contains("back button"))
            return ParsedCommand(Action.BACK, rawText = original)
        if (t == "home" || t == "home screen" || t.contains("home jao") || t.contains("घर जाओ") || t.contains("homescreen"))
            return ParsedCommand(Action.HOME, rawText = original)
        if (t.contains("recent apps") || t.contains("recents") || t.contains("recent") || t.contains("हाल के ऐप"))
            return ParsedCommand(Action.RECENTS, rawText = original)

        // ================= Scroll =================
        if (t.contains("scroll") || t.contains("neeche") || t.contains("नीचे") || t.contains("upar") || t.contains("ऊपर") || t.contains("page down") || t.contains("page up")) {
            val up = t.contains("scroll up") || t.contains("upar") || t.contains("ऊपर") || t.contains("page up")
            return ParsedCommand(if (up) Action.SCROLL_UP else Action.SCROLL_DOWN, rawText = original)
        }

        // ================= Click =================
        Regex("(?i)^(?:click|tap)\\s+(?:on\\s+)?(.+)$").find(original)?.let {
            return ParsedCommand(Action.CLICK_TEXT, mapOf("text" to it.groupValues[1].trim()), original)
        }
        Regex("(?i)^(.+?)\\s+(?:par|pe|पर|पे)\\s+(?:click|tap|क्लिक)\\s*(?:karo|करो|do)?$").find(original)?.let {
            return ParsedCommand(Action.CLICK_TEXT, mapOf("text" to it.groupValues[1].trim()), original)
        }
        Regex("(?i)^(.+?)\\s+(?:दबाओ|दबा दो|क्लिक करो)$").find(original)?.let {
            return ParsedCommand(Action.CLICK_TEXT, mapOf("text" to it.groupValues[1].trim()), original)
        }

        // ================= Type text =================
        Regex("(?i)^(?:type|write|likho|टाइप करो|लिखो)\\s+(.+)$").find(original)?.let {
            return ParsedCommand(Action.TYPE_TEXT, mapOf("text" to it.groupValues[1].trim()), original)
        }

        // ================= Web search =================
        Regex("(?i)^(?:search|google|dhundo|ढूंढो|सर्च करो)\\s+(?:on\\s+google\\s+|google\\s+)?(.+)$").find(original)?.let {
            return ParsedCommand(Action.SEARCH_WEB, mapOf("query" to it.groupValues[1].trim()), original)
        }
        Regex("(?i)^(.+?)\\s+(?:search karo|google karo|dhundo|ढूंढो|सर्च करो)$").find(original)?.let {
            return ParsedCommand(Action.SEARCH_WEB, mapOf("query" to it.groupValues[1].trim()), original)
        }

        // ================= File actions =================
        parseFileAction(original)?.let { return it }

        // ================= Open / close app =================
        Regex("(?i)^(?:open|launch|start|run)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$").find(original)?.let { m ->
            val app = m.groupValues[1].trim()
            if (!isFileLike(app)) return ParsedCommand(Action.OPEN_APP, mapOf("app" to app), original)
        }
        Regex("(?i)^(.+?)\\s+(?:kholo|khol do|khol|खोलो|खोल दो|खोल|open karo|chalu karo)\\s*$").find(original)?.let { m ->
            val app = m.groupValues[1].trim()
            if (!isFileLike(app)) return ParsedCommand(Action.OPEN_APP, mapOf("app" to app), original)
        }
        Regex("(?i)^(.+?)\\s+(?:band karo|close karo|बंद करो|close|band kar do|बंद)$").find(original)?.let { m ->
            return ParsedCommand(Action.CLOSE_APP, mapOf("app" to m.groupValues[1].trim()), original)
        }

        // ================= fallback -> AI chat =================
        return ParsedCommand(Action.CHAT, mapOf("text" to original), original)
    }

    // ---------------------------------------------------------------- sub-parsers

    private fun parseWhatsAppSend(original: String): ParsedCommand? {
        // 1) "Rahul ko WhatsApp par Hi likh do"
        Regex("(?i)^(.+?)\\s+ko\\s+(?:whatsapp|व्हाट्सएप|wa)\\s+(?:par|pe|per|पर|पे)\\s*(.+?)\\s+(?:likh do|likhdo|likho|bhej do|bhejdo|bhejo|send karo|send kar do|msg karo|message karo|लिख दो|भेज दो|भेजो)$")
            .find(original)?.let { return waCommand(it.groupValues[1], it.groupValues[2], original) }

        // 2) "WhatsApp par Rahul ko Hi likh do"
        Regex("(?i)^(?:whatsapp|व्हाट्सएप|wa)\\s+(?:par|pe|per|पर|पे)\\s+(.+?)\\s+ko\\s+(.+?)\\s+(?:likh do|likho|bhej do|bhejo|send karo|msg karo|लिख दो|भेज दो|भेजो)$")
            .find(original)?.let { return waCommand(it.groupValues[1], it.groupValues[2], original) }

        // 3) "Priya ko message bhejo ki main ghar aa raha hoon"
        Regex("(?i)^(.+?)\\s+ko\\s+(?:message|msg|मैसेज|संदेश)\\s+(?:bhej\\w*|likh\\w*|send\\s*kar\\w*|भेज\\w*|लिख\\w*)\\s+(?:ki\\s+|that\\s+|:)?(.+)$")
            .find(original)?.let { return waCommand(it.groupValues[1], it.groupValues[2], original) }

        // 4) "Rahul ko Hi bhejo" (generic, message unless it looks like a file)
        Regex("(?i)^(.+?)\\s+ko\\s+(.+?)\\s+(?:bhejo|bhej do|bhejdo|send karo|send kar do|likh do|likho|भेज दो|भेजो|लिख दो)$")
            .find(original)?.let { m ->
                val contact = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (contact.isNotBlank() && msg.isNotBlank() && !isFileLike(msg)) {
                    return waCommand(contact, msg, original)
                }
            }

        // 5) English: "send a message to Rahul saying Hi" / "message Rahul that I am coming home"
        Regex("(?i)^(?:send\\s+)?(?:a\\s+)?(?:whatsapp\\s+)?message\\s+to\\s+(.+?)\\s+(?:saying|that|:|,)\\s*(.+)$")
            .find(original)?.let { return waCommand(it.groupValues[1], it.groupValues[2], original) }

        // 6) English: "text Rahul hi" / "message Rahul I am coming home"
        Regex("(?i)^(?:text|message|whatsapp)\\s+(.+?)\\s+(?:saying\\s+|that\\s+|:)?(.+)$")
            .find(original)?.let { m ->
                val contact = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                if (contact.isNotBlank() && msg.isNotBlank() && !isFileLike(msg))
                    return waCommand(contact, msg, original)
            }

        return null
    }

    private fun waCommand(contact: String, message: String, original: String): ParsedCommand {
        val cleanMsg = message.trim().trim('"', '\'', '.', ' ')
        return ParsedCommand(
            Action.WHATSAPP_SEND,
            mapOf("contact" to contact.trim(), "message" to cleanMsg),
            original,
            // Sensitive by nature: SAPNA (in SapnaEngine) decides whether to actually
            // prompt, honouring the user's "confirm sensitive" setting.
            requiresConfirmation = true
        )
    }

    private fun parseFileAction(original: String): ParsedCommand? {
        val t = original.lowercase(Locale.ROOT)

        Regex("(?i)^(?:delete|remove|hatao|हटाओ|मिटाओ|delete karo)\\s+(.+)$").find(original)?.let {
            return ParsedCommand(Action.DELETE_FILE, mapOf("query" to it.groupValues[1].trim()), original, requiresConfirmation = true)
        }
        Regex("(?i)^(.+?)\\s+(?:delete karo|delete kar do|hatao|हटाओ|मिटाओ)$").find(original)?.let {
            return ParsedCommand(Action.DELETE_FILE, mapOf("query" to it.groupValues[1].trim()), original, requiresConfirmation = true)
        }
        Regex("(?i)^(?:create|make|banao|बनाओ|बना दो)\\s+(?:a\\s+)?(?:new\\s+)?folder\\s+(.+)$").find(original)?.let {
            return ParsedCommand(Action.CREATE_FOLDER, mapOf("name" to it.groupValues[1].trim()), original)
        }
        Regex("(?i)^(.+?)\\s+(?:naam\\s+)?(?:ka\\s+)?folder\\s+(?:banao|create karo|बनाओ)$").find(original)?.let {
            return ParsedCommand(Action.CREATE_FOLDER, mapOf("name" to it.groupValues[1].trim()), original)
        }
        Regex("(?i)^(?:rename)\\s+(.+?)\\s+to\\s+(.+)$").find(original)?.let {
            return ParsedCommand(Action.RENAME_FILE, mapOf("query" to it.groupValues[1].trim(), "newName" to it.groupValues[2].trim()), original)
        }
        Regex("(?i)^(?:copy)\\s+(.+?)\\s+to\\s+(.+)$").find(original)?.let {
            return ParsedCommand(Action.COPY_FILE, mapOf("query" to it.groupValues[1].trim(), "destination" to it.groupValues[2].trim()), original)
        }
        Regex("(?i)^(?:move)\\s+(.+?)\\s+to\\s+(.+)$").find(original)?.let {
            return ParsedCommand(Action.MOVE_FILE, mapOf("query" to it.groupValues[1].trim(), "destination" to it.groupValues[2].trim()), original)
        }
        // open file: "open X.pdf"
        Regex("(?i)^(?:open|kholो|kholo|खोलो)\\s+(.+?\\.\\w{2,5})$").find(original)?.let {
            return ParsedCommand(Action.OPEN_FILE, mapOf("query" to it.groupValues[1].trim()), original)
        }
        // share file (not whatsapp)
        Regex("(?i)^(?:share)\\s+(.+)$").find(original)?.let {
            return ParsedCommand(Action.SHARE_FILE, mapOf("query" to it.groupValues[1].trim()), original)
        }
        // find file
        Regex("(?i)^(?:find|locate|dhundo|dhoondo|ढूंढो|खोजो)\\s+(.+)$").find(original)?.let {
            val q = it.groupValues[1].trim()
            if (isFileLike(q) || t.contains("file")) return ParsedCommand(Action.SEARCH_FILE, mapOf("query" to q), original)
        }
        if (t.contains("file") && (t.contains("dhundo") || t.contains("dhoondo") || t.contains("find") || t.contains("search") || t.contains("ढूंढो"))) {
            return ParsedCommand(Action.SEARCH_FILE, mapOf("query" to t.replace(Regex("(?i)(file|dhundo|dhoondo|find|search|karo|ढूंढो)"), " ").trim()), original)
        }
        return null
    }

    private fun extractYouTubeQuery(original: String): String {
        var s = original
        s = s.replace(Regex("(?i)youtube|you\\s*tube|यूट्यूब"), " ")
        s = s.replace(Regex("(?i)\\b(par|pe|per|पर|पे|se|मे|में|on)\\b"), " ")
        s = s.replace(Regex("(?i)\\b(search\\s*karo|search|kholo|chalao|chala\\s*do|play\\s*karo|play|bajao|dhundo|ढूंढो|गाना|गीत|song|video|का|ki|ke|ka)\\b"), " ")
        return s.trim().replace(Regex("\\s+"), " ")
    }

    private fun extractMusicQuery(original: String): String {
        var s = original
        s = s.replace(Regex("(?i)\\b(playlist|local|offline|mp3|phone\\s*me|download|meri|mera|memory|music|song|gaana|gana|गाना|गीत|bajao|baja\\s*do|play\\s*karo|play|chalao|chala\\s*do|sunao|सुनाओ|करो|karo|do|ka|ki|ke|mera|मेरा)\\b"), " ")
        return s.trim().replace(Regex("\\s+"), " ")
    }

    private fun extractAfterKeywordQuery(original: String): String? {
        val afterPar = Regex("(?i)youtube\\s+(?:par|pe|per|पर|पे)\\s+(.+?)\\s+(?:kholo|open|chalu karo|launch|search karo|search)").find(original)
        return afterPar?.groupValues?.get(1)?.trim()
    }

    private fun isFileLike(s: String): Boolean {
        val l = s.lowercase(Locale.ROOT)
        return Regex("\\.(pdf|docx?|xlsx?|pptx?|txt|csv|jpe?g|png|gif|webp|bmp|heic|mp3|wav|m4a|aac|ogg|flac|mp4|mkv|avi|mov|3gp|apk|zip|rar|json|xml|html?)\\b").containsMatchIn(l)
            || l.contains("file") || l.contains("photo") || l.contains("image") || l.contains("video") || l.contains("document") || l.contains("folder")
    }

    private fun matchesAny(t: String, vararg needles: String) = needles.any { t.contains(it) }
}
