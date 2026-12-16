package com.sapna.assistant.core

/** A single chat turn stored in history. */
data class ChatMessage(
    val id: Long = 0,
    val role: String,          // "user" | "assistant"
    val text: String,
    val ts: Long = System.currentTimeMillis()
)

/** A user-approved preference / fact SAPNA remembers. */
data class Memory(
    val id: Long = 0,
    val key: String,
    val value: String,
    val ts: Long = System.currentTimeMillis()
)

/** A journal / diary entry. */
data class JournalEntry(
    val id: Long = 0,
    val title: String,
    val body: String,
    val ts: Long = System.currentTimeMillis()
)

/** A local audio file discovered on the device. */
data class Song(
    val path: String,
    val title: String,
    val artist: String = "Unknown",
    val durationMs: Long = 0
)

data class Playlist(
    val id: Long = 0,
    val name: String,
    val ts: Long = System.currentTimeMillis()
)

/** Result of parsing one spoken/typed command. */
data class ParsedCommand(
    val action: Action,
    val slots: Map<String, String> = emptyMap(),
    val rawText: String = "",
    val requiresConfirmation: Boolean = false,
    val speak: String? = null     // what SAPNA should say first (optional)
)

enum class Action {
    NONE,
    CHAT,                 // general AI conversation / question
    OPEN_APP,
    CLOSE_APP,
    BACK,
    HOME,
    RECENTS,
    SCROLL_UP,
    SCROLL_DOWN,
    CLICK_TEXT,
    TYPE_TEXT,
    SEARCH_WEB,
    BRIGHTNESS_UP,
    BRIGHTNESS_DOWN,
    BRIGHTNESS_SET,
    VOLUME_UP,
    VOLUME_DOWN,
    VOLUME_MUTE,
    SET_VOLUME,
    WIFI_ON,
    WIFI_OFF,
    BLUETOOTH_ON,
    BLUETOOTH_OFF,
    LOCK_SCREEN,
    READ_NOTIFICATIONS,
    OPEN_FILE,
    SEARCH_FILE,
    DELETE_FILE,
    CREATE_FOLDER,
    COPY_FILE,
    MOVE_FILE,
    RENAME_FILE,
    SHARE_FILE,
    WHATSAPP_SEND,
    WHATSAPP_READ_CHAT,
    WHATSAPP_VOICE_MESSAGE,
    WHATSAPP_SHARE_FILE,
    WHATSAPP_CALL,
    YOUTUBE_SEARCH,
    YOUTUBE_PLAY,
    PLAY_LOCAL_SONG,
    PAUSE_MUSIC,
    RESUME_MUSIC,
    NEXT_TRACK,
    PREV_TRACK,
    STOP_MUSIC,
    CREATE_PLAYLIST,
    EMERGENCY_STOP,
    CONFIRM_YES,
    CONFIRM_NO,
    HELP
}
