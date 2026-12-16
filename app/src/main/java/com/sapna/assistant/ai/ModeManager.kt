package com.sapna.assistant.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.sapna.assistant.core.Prefs

/**
 * Decides whether SAPNA should run in ONLINE mode (cloud AI, web search: needs
 * network + API key) or OFFLINE mode (local commands, on-device speech).
 */
object ModeManager {

    fun isNetworkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** True when cloud AI is actually usable right now. */
    fun isOnline(context: Context): Boolean =
        isNetworkAvailable(context) && !Prefs.offlineOnly && Prefs.hasApiKey

    fun modeLabel(context: Context): String {
        if (Prefs.offlineOnly) return "Offline (manual)"
        return if (isNetworkAvailable(context)) {
            if (Prefs.hasApiKey) "Online" else "Online (no AI key)"
        } else "Offline"
    }
}
