package com.sapna.assistant.whatsapp

import android.app.Notification
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sapna.assistant.core.Prefs
import com.sapna.assistant.core.TtsManager

/**
 * Reads notifications aloud when the user enables it, and remembers recent
 * notifications so commands like "सपना, क्या message आया?" can read them back.
 *
 * Requires the user to explicitly grant Notification Access — nothing is read
 * before that, and SAPNA never touches ongoing/system-sensitive notifications
 * beyond their public title/text.
 */
class NotificationReaderService : NotificationListenerService() {

    data class Notif(val app: String, val title: String, val text: String, val ts: Long)

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val sbn2 = sbn ?: return
        if (sbn2.packageName == packageName || sbn2.packageName == "android") return
        if (sbn2.isOngoing) return

        val app = appLabel(sbn2.packageName)
        val extras: Bundle = sbn2.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        val notif = Notif(app, title, text, sbn2.postTime)
        synchronized(recent) {
            recent.add(0, notif)
            if (recent.size > 40) recent.removeAt(recent.lastIndex)
        }
        sendBroadcast(Intent(ACTION_NOTIFICATION).setPackage(packageName))

        if (Prefs.readNotificationsAloud) {
            val spoken = buildString {
                append("$app से")
                if (title.isNotBlank()) append(", $title")
                if (text.isNotBlank()) append(" का मैसेज: $text")
            }
            // Avoid talking over an active response.
            if (!TtsManager.isReady()) return
            TtsManager.speak(spoken)
        }
    }

    fun dumpRecent(limit: Int = 10): List<Notif> = synchronized(recent) { recent.take(limit) }

    fun readRecentAloud(): String {
        val items = dumpRecent(6)
        if (items.isEmpty()) return "अभी कोई नई notification नहीं है।"
        val sb = StringBuilder("आपकी हाल की notifications: ")
        items.forEachIndexed { i, n ->
            sb.append("${i + 1}. ${n.app} से")
            if (n.title.isNotBlank()) sb.append(" ${n.title}")
            if (n.text.isNotBlank()) sb.append(": ${n.text}")
            sb.append(". ")
        }
        return sb.toString()
    }

    private fun appLabel(pkg: String): String = try {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (t: Throwable) {
        pkg
    }

    companion object {
        const val ACTION_NOTIFICATION = "com.sapna.assistant.NOTIFICATION_POSTED"

        @Volatile
        var instance: NotificationReaderService? = null
            private set

        private val recent = ArrayList<Notif>()

        fun isConnected(): Boolean = instance != null

        fun recentNotifications(limit: Int = 10): List<Notif> =
            synchronized(recent) { recent.take(limit) }

        fun readRecentAloud(): String = instance?.readRecentAloud() ?: "Notification access चालू नहीं है।"
    }
}
