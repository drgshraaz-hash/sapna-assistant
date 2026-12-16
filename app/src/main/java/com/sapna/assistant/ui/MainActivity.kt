package com.sapna.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.sapna.assistant.R
import com.sapna.assistant.core.Prefs
import com.sapna.assistant.databinding.ActivityMainBinding

/**
 * Hosts the four main tabs (Home, Chat, Voice, You) and requests the runtime
 * permissions SAPNA needs. Every permission is explained in the UI before it is
 * requested.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* results handled where needed */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Apply theme before the view hierarchy is created.
        setTheme(if (Prefs.lightTheme) R.style.Theme_Sapna_Light else R.style.Theme_Sapna)
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState == null) {
            switchTo(HomeFragment(), "home")
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.tab_home -> switchTo(HomeFragment(), "home")
                R.id.tab_chat -> switchTo(ChatFragment(), "chat")
                R.id.tab_voice -> switchTo(VoiceFragment(), "voice")
                R.id.tab_you -> switchTo(YouFragment(), "you")
            }
            true
        }
        binding.bottomNav.selectedItemId = R.id.tab_home

        requestCorePermissions()
    }

    private fun switchTo(fragment: Fragment, tag: String) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.container, fragment, tag)
            .commit()
    }

    /** Requests the essential runtime permissions, skipping any already granted. */
    fun requestCorePermissions() {
        val wanted = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wanted += Manifest.permission.POST_NOTIFICATIONS
            wanted += Manifest.permission.READ_MEDIA_AUDIO
            wanted += Manifest.permission.READ_MEDIA_IMAGES
            wanted += Manifest.permission.READ_MEDIA_VIDEO
        } else {
            wanted += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            wanted += Manifest.permission.BLUETOOTH_CONNECT
        }
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }

    /** Called by fragments after the user changes the theme. */
    fun recreateForTheme() {
        recreate()
    }

    /** Programmatically select a bottom-nav tab (used by the Home header icons). */
    fun selectTab(itemId: Int) {
        binding.bottomNav.selectedItemId = itemId
    }
}
