package com.sapna.assistant.media

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.sapna.assistant.R
import com.sapna.assistant.core.Notifier
import com.sapna.assistant.core.Song
import java.io.File

/**
 * Foreground service that plays local MP3/audio files with a queue, background
 * playback, audio-focus handling and lock-screen style controls.
 *
 * Controlled from anywhere through the companion helpers.
 */
class MusicPlayerService : Service(), MediaPlayer.OnCompletionListener,
    AudioManager.OnAudioFocusChangeListener {

    private var player: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var queue: MutableList<Song> = mutableListOf()
    private var index = 0
    private var playing = false
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        Notifier.createChannels(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PATH -> intent.getStringExtra(EXTRA_PATH)?.let { playSingle(it) }
            ACTION_PLAY_QUEUE -> {
                val paths = intent.getStringArrayListExtra(EXTRA_QUEUE) ?: arrayListOf()
                index = intent.getIntExtra(EXTRA_INDEX, 0)
                queue = paths.map { Song(it, File(it).nameWithoutExtension) }.toMutableList()
                playCurrent()
            }
            ACTION_PAUSE -> pause()
            ACTION_RESUME -> resume()
            ACTION_NEXT -> next()
            ACTION_PREV -> prev()
            ACTION_TOGGLE -> toggle()
            ACTION_STOP -> {
                stopPlayback()
                stopSelf()
            }
        }
        return START_STICKY
    }

    // ------------------------------------------------------------ playback

    private fun playSingle(path: String) {
        queue = mutableListOf(Song(path, File(path).nameWithoutExtension))
        index = 0
        playCurrent()
    }

    private fun playCurrent() {
        if (queue.isEmpty()) return
        val song = queue[index.coerceIn(0, queue.lastIndex)]
        if (!File(song.path).exists()) {
            // skip missing file, try next once
            if (queue.size > 1) { index = (index + 1) % queue.size; playCurrent() }
            return
        }
        if (!requestFocus()) return
        try {
            player?.release()
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(song.path)
                setOnCompletionListener(this@MusicPlayerService)
                prepare()
                start()
            }
            playing = true
            currentTitle = song.title
            currentArtist = song.artist
            startForegroundWithNotification()
        } catch (t: Throwable) {
            playing = false
        }
    }

    private fun pause() {
        player?.let { if (it.isPlaying) { it.pause(); playing = false } }
        updateNotification()
    }

    private fun resume() {
        val p = player
        if (p == null) return
        if (!requestFocus()) return
        if (!p.isPlaying) { p.start(); playing = true }
        startForegroundWithNotification()
    }

    private fun toggle() { if (playing) pause() else resume() }

    private fun next() {
        if (queue.isEmpty()) return
        index = (index + 1) % queue.size
        playCurrent()
    }

    private fun prev() {
        if (queue.isEmpty()) return
        index = if (index - 1 < 0) queue.lastIndex else index - 1
        playCurrent()
    }

    private fun stopPlayback() {
        playing = false
        player?.runCatching { stop() }
        player?.runCatching { release() }
        player = null
        audioManager?.abandonAudioFocus(this)
        if (foreground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
        }
    }

    override fun onCompletion(mp: MediaPlayer?) {
        if (queue.size > 1) next() else { playing = false; stopSelf() }
    }

    override fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> { pause(); stopSelf() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_GAIN -> if (!playing) resume()
        }
    }

    private fun requestFocus(): Boolean {
        val am = audioManager ?: return true
        return am.requestAudioFocus(
            this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN
        ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    override fun onDestroy() {
        stopPlayback()
        super.onDestroy()
    }

    // ------------------------------------------------------------ notification

    private fun startForegroundWithNotification() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                Notifier.ID_MUSIC, notif,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(Notifier.ID_MUSIC, notif)
        }
        foreground = true
    }

    private fun updateNotification() {
        if (foreground) {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            nm?.notify(Notifier.ID_MUSIC, buildNotification())
        }
    }

    private fun buildNotification() = NotificationCompat.Builder(this, Notifier.CHANNEL_MUSIC)
        .setSmallIcon(R.drawable.ic_play)
        .setContentTitle(currentTitle.ifBlank { "SAPNA Music" })
        .setContentText(currentArtist.ifBlank { "अब चल रहा है" })
        .setOngoing(playing)
        .setOnlyAlertOnce(true)
        .addAction(R.drawable.ic_pause, "Prev", serviceIntent(ACTION_PREV, 1))
        .addAction(R.drawable.ic_play, if (playing) "Pause" else "Play", serviceIntent(ACTION_TOGGLE, 2))
        .addAction(R.drawable.ic_play, "Next", serviceIntent(ACTION_NEXT, 3))
        .build()

    private fun serviceIntent(action: String, req: Int): PendingIntent {
        val i = Intent(this, MusicPlayerService::class.java).setAction(action)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, req, i, flags)
    }

    companion object {
        const val ACTION_PLAY_PATH = "com.sapna.music.PLAY_PATH"
        const val ACTION_PLAY_QUEUE = "com.sapna.music.PLAY_QUEUE"
        const val ACTION_PAUSE = "com.sapna.music.PAUSE"
        const val ACTION_RESUME = "com.sapna.music.RESUME"
        const val ACTION_TOGGLE = "com.sapna.music.TOGGLE"
        const val ACTION_NEXT = "com.sapna.music.NEXT"
        const val ACTION_PREV = "com.sapna.music.PREV"
        const val ACTION_STOP = "com.sapna.music.STOP"
        const val EXTRA_PATH = "path"
        const val EXTRA_QUEUE = "queue"
        const val EXTRA_INDEX = "index"

        @Volatile var currentTitle: String = ""
        @Volatile var currentArtist: String = ""
        @Volatile var isPlaying: Boolean = false

        fun playPath(context: Context, path: String) {
            send(context, ACTION_PLAY_PATH) { it.putExtra(EXTRA_PATH, path) }
        }

        fun playQueue(context: Context, paths: List<String>, startIndex: Int) {
            send(context, ACTION_PLAY_QUEUE) {
                it.putStringArrayListExtra(EXTRA_QUEUE, ArrayList(paths))
                it.putExtra(EXTRA_INDEX, startIndex)
            }
        }

        fun pause(context: Context) = send(context, ACTION_PAUSE)
        fun resume(context: Context) = send(context, ACTION_RESUME)
        fun toggle(context: Context) = send(context, ACTION_TOGGLE)
        fun next(context: Context) = send(context, ACTION_NEXT)
        fun prev(context: Context) = send(context, ACTION_PREV)
        fun stop(context: Context) = context.startService(
            Intent(context, MusicPlayerService::class.java).setAction(ACTION_STOP)
        )

        private fun send(context: Context, action: String, extra: (Intent) -> Unit = {}) {
            val i = Intent(context, MusicPlayerService::class.java).setAction(action)
            extra(i)
            androidx.core.content.ContextCompat.startForegroundService(context, i)
        }
    }
}
