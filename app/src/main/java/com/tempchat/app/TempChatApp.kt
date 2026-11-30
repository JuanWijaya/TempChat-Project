package com.tempchat.app

import android.app.Application
import com.tempchat.app.session.SessionManager
import com.tempchat.app.storage.TempStorageManager

class TempChatApp : Application() {

    lateinit var tempStorageManager: TempStorageManager
        private set

    lateinit var sessionManager: SessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        tempStorageManager = TempStorageManager(
            privateFilesDir = filesDir,
            privateCacheDir = cacheDir,
        )
        sessionManager = SessionManager(tempStorageManager)
        // Clear any leftover temporary session files from a previous process termination (FR-08).
        sessionManager.runStartupCleanup()
    }
}
