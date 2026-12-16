package com.sapna.assistant.automation

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Controls system features that Android exposes to apps: media volume (directly),
 * brightness (needs WRITE_SETTINGS), Wi-Fi / Bluetooth (direct toggle only where
 * the OS allows, otherwise the correct settings panel is opened), and screen lock
 * (via the accessibility service).
 *
 * Where a direct toggle is blocked by Android we deliberately open the official
 * panel rather than bypassing security.
 */
object SystemController {

    // ---------------------------------------------------------------- volume

    private fun audio(context: Context): AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun volumeUp(context: Context): Int {
        val am = audio(context)
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
        return percentOf(am.currentMusicVolume(), am.maxMusicVolume())
    }

    fun volumeDown(context: Context): Int {
        val am = audio(context)
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
        return percentOf(am.currentMusicVolume(), am.maxMusicVolume())
    }

    fun mute(context: Context): Int {
        val am = audio(context)
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
        return 0
    }

    fun setVolumePercent(context: Context, percent: Int): Int {
        val am = audio(context)
        val max = am.maxMusicVolume()
        val target = (max * percent.coerceIn(0, 100) / 100f).toInt()
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        return percent
    }

    private fun AudioManager.currentMusicVolume() = getStreamVolume(AudioManager.STREAM_MUSIC)
    private fun AudioManager.maxMusicVolume() = getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private fun percentOf(cur: Int, max: Int) = if (max <= 0) 0 else cur * 100 / max

    // ---------------------------------------------------------------- brightness

    fun canWriteSettings(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.System.canWrite(context) else true

    fun requestWriteSettings(context: Context) {
        val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(i) }
    }

    private fun currentBrightnessPercent(context: Context): Int {
        val v = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        return v * 100 / 255
    }

    fun setBrightnessPercent(context: Context, percent: Int): Boolean {
        if (!canWriteSettings(context)) {
            requestWriteSettings(context)
            return false
        }
        val value = (255 * percent.coerceIn(5, 100) / 100f).toInt()
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            true
        }.getOrDefault(false)
    }

    fun brightnessUp(context: Context): Int {
        val cur = currentBrightnessPercent(context)
        val target = (cur + 20).coerceAtMost(100)
        setBrightnessPercent(context, target)
        return target
    }

    fun brightnessDown(context: Context): Int {
        val cur = currentBrightnessPercent(context)
        val target = (cur - 20).coerceAtLeast(5)
        setBrightnessPercent(context, target)
        return target
    }

    // ---------------------------------------------------------------- wi-fi

    fun wifiEnabled(context: Context): Boolean {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        return wm?.isWifiEnabled == true
    }

    /**
     * Returns true if toggled directly. On Android 10+ apps cannot toggle Wi-Fi
     * programmatically, so the official Wi-Fi panel is opened and false returned.
     */
    fun setWifi(context: Context, enable: Boolean): Boolean {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            return runCatching { wm.setWifiEnabled(enable) }.getOrDefault(false)
        }
        if (wifiEnabled(context) == enable) return true
        openWifiPanel(context)
        return false
    }

    private fun openWifiPanel(context: Context) {
        val i = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    // ---------------------------------------------------------------- bluetooth

    private fun btAdapter(context: Context): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun bluetoothEnabled(context: Context): Boolean =
        runCatching { btAdapter(context)?.isEnabled == true }.getOrDefault(false)

    fun setBluetooth(context: Context, enable: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            openBluetoothSettings(context)
            return false
        }
        val adapter = btAdapter(context) ?: return false
        if (adapter.isEnabled == enable) return true
        // Modern Android blocks programmatic enable/disable for third-party apps.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            openBluetoothSettings(context)
            return false
        }
        val ok = runCatching {
            @Suppress("DEPRECATION")
            if (enable) adapter.enable() else adapter.disable()
        }.getOrDefault(false)
        if (!ok) openBluetoothSettings(context)
        return ok
    }

    private fun openBluetoothSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    // ---------------------------------------------------------------- lock

    fun lockScreen(): Boolean = SapnaAccessibilityService.instance?.lockScreen() ?: false

    // ---------------------------------------------------------------- misc

    fun openAppSettings(context: Context, pkg: String) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
