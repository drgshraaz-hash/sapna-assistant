package com.sapna.assistant.automation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo

/**
 * Launches and (best-effort) closes apps by the friendly name the user spoke.
 * Maps common Hinglish/English names to package ids and falls back to scanning
 * installed app labels.
 */
object AppController {

    /** Friendly name -> package id. */
    private val ALIASES: Map<String, String> = mapOf(
        "whatsapp" to "com.whatsapp",
        "whats app" to "com.whatsapp",
        "व्हाट्सएप" to "com.whatsapp",
        "wa" to "com.whatsapp",
        "whatsapp business" to "com.whatsapp.w4b",
        "youtube" to "com.google.android.youtube",
        "यूट्यूब" to "com.google.android.youtube",
        "youtube music" to "com.google.android.apps.youtube.music",
        "yt music" to "com.google.android.apps.youtube.music",
        "instagram" to "com.instagram.android",
        "insta" to "com.instagram.android",
        "facebook" to "com.facebook.katana",
        "fb" to "com.facebook.katana",
        "messenger" to "com.facebook.orca",
        "snapchat" to "com.snapchat.android",
        "telegram" to "org.telegram.messenger",
        "twitter" to "com.twitter.android",
        "x" to "com.twitter.android",
        "linkedin" to "com.linkedin.android",
        "spotify" to "com.spotify.music",
        "netflix" to "com.netflix.mediaclient",
        "google" to "com.google.android.googlequicksearchbox",
        "chrome" to "com.android.chrome",
        "browser" to "com.android.chrome",
        "gmail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "google maps" to "com.google.android.apps.maps",
        "phone" to "com.android.dialer",
        "dialer" to "com.android.dialer",
        "contacts" to "com.android.contacts",
        "messages" to "com.google.android.apps.messaging",
        "sms" to "com.google.android.apps.messaging",
        "camera" to "com.android.camera",
        "gallery" to "com.google.android.apps.photos",
        "photos" to "com.google.android.apps.photos",
        "settings" to "com.android.settings",
        "play store" to "com.android.vending",
        "playstore" to "com.android.vending",
        "calendar" to "com.google.android.calendar",
        "clock" to "com.google.android.deskclock",
        "alarm" to "com.google.android.deskclock",
        "calculator" to "com.google.android.calculator",
        "files" to "com.google.android.documentsui",
        "file manager" to "com.google.android.documentsui",
        "zoom" to "us.zoom.videomeetings",
        "meet" to "com.google.android.apps.meetings",
        "amazon" to "in.amazon.mShop.android.shopping",
        "paytm" to "net.one97.paytm",
        "gpay" to "com.google.android.apps.nbu.paisa.user",
        "google pay" to "com.google.android.apps.nbu.paisa.user",
        "phonepe" to "com.phonepe.app"
    )

    /** Optional storage location for downloaded/sent files handled elsewhere. */

    private var cachedApps: List<Pair<String, String>>? = null

    private fun installedApps(context: Context): List<Pair<String, String>> {
        cachedApps?.let { return it }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list: List<ResolveInfo> = pm.queryIntentActivities(intent, 0)
        val apps = list.map { ri ->
            ri.loadLabel(pm).toString() to ri.activityInfo.packageName
        }.distinctBy { it.second }
        cachedApps = apps
        return apps
    }

    fun invalidateCache() { cachedApps = null }

    /** Resolve a friendly name to a package id, or null if not found/installed. */
    fun resolvePackage(context: Context, appName: String): String? {
        val key = appName.lowercase().trim()
        ALIASES[key]?.let { pkg ->
            if (isInstalled(context, pkg)) return pkg
        }
        // direct package name?
        if (key.contains(".") && isInstalled(context, key)) return key
        // scan installed labels
        installedApps(context).firstOrNull { it.first.lowercase() == key }?.let { return it.second }
        installedApps(context).firstOrNull { it.first.lowercase().contains(key) }?.let { return it.second }
        installedApps(context).firstOrNull { key.contains(it.first.lowercase()) && it.first.length > 3 }?.let { return it.second }
        return null
    }

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (t: Throwable) {
        false
    }

    /** Launches the app and returns true on success. */
    fun launch(context: Context, appName: String): Boolean {
        val pkg = resolvePackage(context, appName) ?: return false
        return launchPackage(context, pkg)
    }

    fun launchPackage(context: Context, pkg: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(launchIntent)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Best-effort close: if the app is foreground we go home; otherwise recents. */
    fun close(context: Context, appName: String): Boolean {
        val svc = SapnaAccessibilityService.instance
        val pkg = resolvePackage(context, appName)
        if (svc != null) {
            if (pkg != null && svc.currentPackage() == pkg) {
                svc.goHome()
                return true
            }
            // not the foreground app — try to find and dismiss it in recents
            svc.recents()
            return true
        }
        return false
    }
}
