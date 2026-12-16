package com.sapna.assistant.core

import android.app.Application

/**
 * Application entry point. Initialises settings, the local database,
 * notification channels and the text-to-speech engine once for the whole app.
 */
class SapnaApp : Application() {

    lateinit var db: SapnaDatabase
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        db = SapnaDatabase(this)
        Notifier.createChannels(this)
        TtsManager.init(this)
    }

    companion object {
        lateinit var instance: SapnaApp
            private set
    }
}
