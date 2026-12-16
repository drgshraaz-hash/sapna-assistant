package com.sapna.assistant.media

import android.content.Context
import android.database.Cursor
import android.provider.MediaStore
import com.sapna.assistant.core.Song
import java.io.File

/**
 * Finds local audio files. Uses MediaStore first (fast, indexed) and falls
 * back to a manual scan of common music folders for files MediaStore missed.
 */
object MediaScanner {

    private var cache: List<Song>? = null

    fun allSongs(context: Context, refresh: Boolean = false): List<Song> {
        if (!refresh) cache?.let { return it }
        val songs = LinkedHashMap<String, Song>()
        queryMediaStore(context).forEach { songs[it.path] = it }
        scanFolders(context).forEach { songs.putIfAbsent(it.path, it) }
        val list = songs.values.sortedBy { it.title.lowercase() }
        cache = list
        return list
    }

    fun search(context: Context, query: String, limit: Int = 25): List<Song> {
        if (query.isBlank()) return emptyList()
        val q = query.lowercase().trim()
        val all = allSongs(context)
        val exact = all.filter { it.title.lowercase() == q }
        val contains = all.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
        val words = q.split(" ").filter { it.length > 2 }
        val partial = all.filter { s -> words.any { s.title.lowercase().contains(it) } }
        return (exact + contains + partial).distinctBy { it.path }.take(limit)
    }

    fun invalidate() { cache = null }

    private fun queryMediaStore(context: Context): List<Song> {
        val out = ArrayList<Song>()
        val projection = arrayOf(
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION
        )
        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                MediaStore.Audio.Media.TITLE + " ASC"
            )?.use { c: Cursor ->
                val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (c.moveToNext()) {
                    val path = c.getString(iData) ?: continue
                    if (!File(path).exists()) continue
                    out.add(
                        Song(
                            path = path,
                            title = c.getString(iTitle) ?: File(path).nameWithoutExtension,
                            artist = c.getString(iArtist) ?: "Unknown",
                            durationMs = c.getLong(iDur)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private val audioExt = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac")

    private fun scanFolders(context: Context): List<Song> {
        val roots = buildList {
            File("/storage/emulated/0/Music").takeIf { it.exists() }?.let { add(it) }
            File("/storage/emulated/0/Download").takeIf { it.exists() }?.let { add(it) }
            File("/storage/emulated/0/WhatsApp/Media/WhatsApp Audio").takeIf { it.exists() }?.let { add(it) }
            context.getExternalFilesDir(null)?.let { add(it) }
        }
        val out = ArrayList<Song>()
        roots.forEach { root -> walk(root, out, depth = 0, max = 4000) }
        return out
    }

    private fun walk(dir: File, out: MutableList<Song>, depth: Int, max: Int) {
        if (depth > 5 || out.size >= max) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (out.size >= max) return
            if (f.isDirectory && !f.name.startsWith(".")) {
                walk(f, out, depth + 1, max)
            } else if (f.isFile && f.extension.lowercase() in audioExt) {
                out.add(
                    Song(
                        path = f.absolutePath,
                        title = f.nameWithoutExtension,
                        artist = "Unknown"
                    )
                )
            }
        }
    }
}
