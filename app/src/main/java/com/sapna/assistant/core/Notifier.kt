package com.sapna.assistant.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.sapna.assistant.R
import com.sapna.assistant.ui.MainActivity

/** Central place for notification channels and notification building. */
object Notifier {

    const val CHANNEL_LISTENING = "sapna_listening"
    const val CHANNEL_MUSIC = "sapna_music"
    const val CHANNEL_ALERTS = "sapna_alerts"

    const val ID_LISTENING = 1001
    const val ID_MUSIC = 1002

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_LISTENING,
                "SAPNA Listening",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Shows when SAPNA is listening for the wake word" }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MUSIC,
                "SAPNA Music",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Local MP3 playback controls" }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERTS,
                "SAPNA Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Important SAPNA confirmations" }
        )
    }

    private fun contentIntent(context: Context): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, 0, i, flags)
    }

    /**
     * "Stop SAPNA" action for the listening notification. Uses the class name
     * string so this core module does not need to depend on the voice module.
     */
    private fun stopIntent(context: Context): PendingIntent {
        val i = Intent()
            .setClassName(context, "com.sapna.assistant.voice.WakeWordService")
            .setAction("com.sapna.assistant.SHUTDOWN")
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(context, 1, i, flags)
    }

    fun listeningNotification(context: Context, text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_LISTENING)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(context.getString(R.string.wake_word_notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(contentIntent(context))
            .addAction(R.drawable.ic_mic, "Stop SAPNA ⛔", stopIntent(context))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    fun musicNotification(
        context: Context,
        title: String,
        artist: String,
        playing: Boolean
    ): Notification =
        NotificationCompat.Builder(context, CHANNEL_MUSIC)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(title)
            .setContentText(artist)
            .setOngoing(playing)
            .setContentIntent(contentIntent(context))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
}
