package com.sapna.assistant.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sapna.assistant.core.Prefs

/** Restarts the wake-word listener after a reboot, if the user enabled it. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == "android.intent.action.QUICKBOOT_POWERON") {
            Prefs.init(context)
            if (Prefs.wakeWordEnabled && Prefs.assistantEnabled) {
                runCatching { WakeWordService.start(context) }
            }
        }
    }
}
