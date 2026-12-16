package com.sapna.assistant.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import com.sapna.assistant.automation.AutomationController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Opens YouTube / YouTube Music, runs voice searches and plays the first result.
 * Playback control (play/pause/next/prev) is sent as media-key events so it also
 * works for whatever media app is currently in the foreground.
 */
object YouTubeController {

    const val PKG = "com.google.android.youtube"
    const val PKG_MUSIC = "com.google.android.apps.youtube.music"

    fun open(context: Context): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(PKG) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launch) }.isSuccess
    }

    fun openMusic(context: Context): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(PKG_MUSIC) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launch) }.isSuccess
    }

    /** Opens YouTube search results for [query]. */
    fun search(context: Context, query: String, music: Boolean = false): Boolean {
        if (query.isBlank()) return open(context)
        val pkg = if (music && isInstalled(context, PKG_MUSIC)) PKG_MUSIC else PKG
        val intent = Intent(Intent.ACTION_SEARCH).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("query", query)
            putExtra("query_text", query)
            setPackage(pkg)
        }
        var ok = runCatching { context.startActivity(intent) }.isSuccess
        if (!ok) {
            // Fallback: open YouTube's watch/search URI, else the browser.
            val uri = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
            ok = runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (!ok) {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        return ok
    }

    /**
     * Searches and then attempts to start the first video through the
     * Accessibility Service (works when the user has enabled it).
     */
    suspend fun play(context: Context, query: String, music: Boolean = false): String =
        withContext(Dispatchers.Default) {
            val opened = search(context, query, music)
            if (!opened) return@withContext "YouTube नहीं मिला।"
            if (!AutomationController.isReady())
                return@withContext "YouTube पर '$query' के results खोल दिए।"
            delay(3200)
            // Tap the first result thumbnail.
            val node = AutomationController.waitForNode(5000) { svc ->
                svc.findByViewIdShort("thumbnail")
                    ?: svc.findByViewIdShort("image")
            }
            if (node != null) {
                val rect = android.graphics.Rect()
                node.getBoundsInScreen(rect)
                if (rect.height() > 0) {
                    AutomationController.tap((rect.centerX()).toFloat(), rect.centerY().toFloat())
                    delay(1500)
                    return@withContext "YouTube पर '$query' चला दिया।"
                }
            }
            "YouTube पर '$query' के results खोल दिए, play दबाना है।"
        }

    private fun isInstalled(context: Context, pkg: String) =
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    // ------------------------------------------------------------ media keys

    fun mediaPlay(context: Context) = key(context, KeyEvent.KEYCODE_MEDIA_PLAY)
    fun mediaPause(context: Context) = key(context, KeyEvent.KEYCODE_MEDIA_PAUSE)
    fun mediaNext(context: Context) = key(context, KeyEvent.KEYCODE_MEDIA_NEXT)
    fun mediaPrevious(context: Context) = key(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    fun mediaStop(context: Context) = key(context, KeyEvent.KEYCODE_MEDIA_STOP)

    private fun key(context: Context, keyCode: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }
}
