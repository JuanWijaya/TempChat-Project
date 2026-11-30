package com.tempchat.app

import android.app.Application
import com.tempchat.app.bluetooth.AndroidBluetoothController
import com.tempchat.app.bluetooth.BluetoothController
import com.tempchat.app.media.VoiceNotePlayer
import com.tempchat.app.media.VoiceNoteRecorder
import com.tempchat.app.session.SessionManager
import com.tempchat.app.storage.SharedPrefsSessionRecoveryTracker
import com.tempchat.app.storage.TempStorageManager

class TempChatApp : Application() {

    lateinit var tempStorageManager: TempStorageManager
        private set

    lateinit var bluetoothController: BluetoothController
        private set

    lateinit var sessionManager: SessionManager
        private set

    lateinit var voiceNoteRecorder: VoiceNoteRecorder
        private set

    lateinit var voiceNotePlayer: VoiceNotePlayer
        private set

    override fun onCreate() {
        super.onCreate()
        tempStorageManager = TempStorageManager(
            privateFilesDir = filesDir,
            privateCacheDir = cacheDir,
        )
        bluetoothController = AndroidBluetoothController(applicationContext)
        sessionManager = SessionManager(
            storageCleaner = tempStorageManager,
            bluetoothController = bluetoothController,
            recoveryTracker = SharedPrefsSessionRecoveryTracker(applicationContext),
        )
        voiceNoteRecorder = VoiceNoteRecorder(
            context = applicationContext,
            storageCleaner = tempStorageManager,
        )
        voiceNotePlayer = VoiceNotePlayer()

        // Clear any leftover temporary session files from a previous process termination (FR-08).
        sessionManager.runStartupCleanup()
    }
}
