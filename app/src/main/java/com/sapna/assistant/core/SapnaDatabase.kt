package com.sapna.assistant.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Small, dependency-free persistence layer for chat history, memories,
 * journal entries and playlists. Plain SQLite keeps the APK light.
 */
class SapnaDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "sapna.db"
        private const val DB_VERSION = 1
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE messages(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                role TEXT NOT NULL,
                text TEXT NOT NULL,
                ts INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE memories(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                key TEXT NOT NULL,
                value TEXT NOT NULL,
                ts INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE journal(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                ts INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE playlists(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                ts INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE playlist_items(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                playlist_id INTEGER NOT NULL,
                path TEXT NOT NULL,
                title TEXT NOT NULL)"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 — no migrations yet
    }

    // ---- Messages ----
    fun addMessage(role: String, text: String) {
        val cv = ContentValues().apply {
            put("role", role); put("text", text); put("ts", System.currentTimeMillis())
        }
        writableDatabase.insert("messages", null, cv)
    }

    fun recentMessages(limit: Int = 200): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        readableDatabase.rawQuery(
            "SELECT id,role,text,ts FROM messages ORDER BY ts DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(ChatMessage(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }
        out.reverse()
        return out
    }

    fun clearMessages() = writableDatabase.delete("messages", null, null)

    // ---- Memories ----
    fun upsertMemory(key: String, value: String) {
        writableDatabase.delete("memories", "key = ?", arrayOf(key))
        val cv = ContentValues().apply {
            put("key", key); put("value", value); put("ts", System.currentTimeMillis())
        }
        writableDatabase.insert("memories", null, cv)
    }

    fun memories(): List<Memory> {
        val out = ArrayList<Memory>()
        readableDatabase.rawQuery(
            "SELECT id,key,value,ts FROM memories ORDER BY ts DESC", null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(Memory(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }
        return out
    }

    fun findMemory(key: String): String? {
        readableDatabase.rawQuery(
            "SELECT value FROM memories WHERE key = ?", arrayOf(key)
        ).use { c -> if (c.moveToFirst()) return c.getString(0) }
        return null
    }

    fun deleteMemory(id: Long) = writableDatabase.delete("memories", "id = ?", arrayOf(id.toString()))

    // ---- Journal ----
    fun addJournal(title: String, body: String) {
        val cv = ContentValues().apply {
            put("title", title); put("body", body); put("ts", System.currentTimeMillis())
        }
        writableDatabase.insert("journal", null, cv)
    }

    fun journal(): List<JournalEntry> {
        val out = ArrayList<JournalEntry>()
        readableDatabase.rawQuery(
            "SELECT id,title,body,ts FROM journal ORDER BY ts DESC", null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(JournalEntry(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }
        return out
    }

    fun deleteJournal(id: Long) = writableDatabase.delete("journal", "id = ?", arrayOf(id.toString()))

    // ---- Playlists ----
    fun createPlaylist(name: String): Long {
        val cv = ContentValues().apply { put("name", name); put("ts", System.currentTimeMillis()) }
        return writableDatabase.insert("playlists", null, cv)
    }

    fun playlists(): List<Playlist> {
        val out = ArrayList<Playlist>()
        readableDatabase.rawQuery("SELECT id,name,ts FROM playlists ORDER BY ts DESC", null).use { c ->
            while (c.moveToNext()) out.add(Playlist(c.getLong(0), c.getString(1), c.getLong(2)))
        }
        return out
    }

    fun addSongToPlaylist(playlistId: Long, path: String, title: String) {
        val cv = ContentValues().apply {
            put("playlist_id", playlistId); put("path", path); put("title", title)
        }
        writableDatabase.insert("playlist_items", null, cv)
    }

    fun playlistSongs(playlistId: Long): List<Song> {
        val out = ArrayList<Song>()
        readableDatabase.rawQuery(
            "SELECT path,title FROM playlist_items WHERE playlist_id = ?", arrayOf(playlistId.toString())
        ).use { c -> while (c.moveToNext()) out.add(Song(c.getString(0), c.getString(1))) }
        return out
    }
}
