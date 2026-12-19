package com.opensky.android

import android.app.Application
import com.opensky.android.debug.CrashLogger
import com.opensky.android.security.SecurePrefs

class OpenSkyApp : Application() {
    lateinit var prefs: SecurePrefs
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        CrashLogger.install(this)
        prefs = SecurePrefs(this)
    }

    companion object {
        lateinit var instance: OpenSkyApp
            private set
    }
}
