package com.sapna.assistant.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/**
 * A voice-friendly file manager over shared storage. Uses scoped MediaStore
 * where possible, and full filesystem access when the user grants
 * "All files access" (MANAGE_EXTERNAL_STORAGE). Destructive operations are
 * always confirmed by the caller before being invoked.
 */
object FileManager {

    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")
    private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "3gp", "webm")
    private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac")
    private val DOC_EXT = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv")

    fun hasFullAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else true

    fun storageRoots(): List<File> = buildList {
        Environment.getExternalStorageDirectory()?.takeIf { it.exists() }?.let { add(it) }
    }

    fun listDir(dir: File): List<File> =
        (dir.listFiles() ?: emptyArray())
            .filter { !it.name.startsWith(".") }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))

    /** Search by name fragment (optionally filtered by extension). */
    fun search(context: Context, query: String, limit: Int = 40): List<File> {
        val q = query.lowercase().trim()
        if (q.isEmpty()) return emptyList()
        val results = LinkedHashMap<String, File>()
        val roots = if (hasFullAccess()) storageRoots() else listOfNotNull(context.getExternalFilesDir(null))
        val deadline = System.currentTimeMillis() + 6000
        for (root in roots) {
            walk(root, 0, results, q, limit, deadline)
            if (results.size >= limit) break
        }
        return results.values.take(limit)
    }

    private fun walk(dir: File, depth: Int, out: MutableMap<String, File>, q: String, limit: Int, deadline: Long) {
        if (depth > 8 || out.size >= limit || System.currentTimeMillis() > deadline) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (out.size >= limit || System.currentTimeMillis() > deadline) return
            if (f.isDirectory) {
                if (!f.name.startsWith(".") && f.name.lowercase().contains(q)) out[f.absolutePath] = f
                walk(f, depth + 1, out, q, limit, deadline)
            } else if (f.name.lowercase().contains(q)) {
                out[f.absolutePath] = f
            }
        }
    }

    /** Most recent image/video/audio from MediaStore — used for "meri photo bhejo". */
    fun latestMedia(context: Context, kind: String): File? {
        val (uri, sort) = when (kind) {
            "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to MediaStore.Video.Media.DATE_ADDED
            "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to MediaStore.Audio.Media.DATE_ADDED
            else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to MediaStore.Images.Media.DATE_ADDED
        }
        return try {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, "$sort DESC")
                ?.use { c -> if (c.moveToFirst()) File(c.getString(0)) else null }
        } catch (t: Throwable) {
            null
        }
    }

    fun mimeOf(file: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: when (file.extension.lowercase()) {
                in IMAGE_EXT -> "image/*"
                in VIDEO_EXT -> "video/*"
                in AUDIO_EXT -> "audio/*"
                in DOC_EXT -> "application/*"
                else -> "*/*"
            }

    fun isImage(f: File) = f.extension.lowercase() in IMAGE_EXT
    fun isVideo(f: File) = f.extension.lowercase() in VIDEO_EXT
    fun isAudio(f: File) = f.extension.lowercase() in AUDIO_EXT

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    // ------------------------------------------------------------ actions

    fun open(context: Context, file: File): Boolean {
        val uri = runCatching { uriFor(context, file) }.getOrElse { return false }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeOf(file))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun share(context: Context, file: File, caption: String? = null): Boolean {
        val uri = runCatching { uriFor(context, file) }.getOrElse { return false }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(file)
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!caption.isNullOrBlank()) putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(intent, "Share via").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    fun copy(file: File, destDir: File): File? = runCatching {
        if (!destDir.exists()) destDir.mkdirs()
        val dest = uniqueTarget(destDir, file.name)
        file.copyTo(dest, overwrite = false)
        dest
    }.getOrNull()

    fun move(file: File, destDir: File): File? = runCatching {
        if (!destDir.exists()) destDir.mkdirs()
        val dest = uniqueTarget(destDir, file.name)
        if (file.renameTo(dest)) dest else {
            val copied = file.copyTo(dest, overwrite = false); file.delete(); copied
        }
    }.getOrNull()

    fun rename(file: File, newName: String): File? = runCatching {
        val target = File(file.parentFile, newName)
        if (file.renameTo(target)) target else null
    }.getOrNull()

    fun createFolder(parent: File, name: String): File? = runCatching {
        val dir = File(parent, name)
        if (dir.mkdirs()) dir else null
    }.getOrNull()

    fun delete(file: File): Boolean = runCatching { file.deleteRecursively() }.getOrDefault(false)

    fun sizeLabel(file: File): String {
        val bytes = if (file.isDirectory) folderSize(file) else file.length()
        val kb = bytes / 1024.0
        return when {
            kb < 1024 -> String.format("%.0f KB", kb)
            kb < 1024 * 1024 -> String.format("%.1f MB", kb / 1024)
            else -> String.format("%.2f GB", kb / (1024 * 1024))
        }
    }

    private fun folderSize(dir: File): Long =
        dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    private fun uniqueTarget(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var i = 1
        while (target.exists()) {
            val n = if (ext.isEmpty()) "$base ($i)" else "$base ($i).$ext"
            target = File(dir, n)
            i++
        }
        return target
    }
}
