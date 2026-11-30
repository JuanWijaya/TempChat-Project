package com.tempchat.app.storage

import android.content.Context

/**
 * Tracks only whether a session was active prior to an unexpected process termination
 * so TempChat can clean leftover data and show an honest session-ended status on relaunch (FR-08).
 * Never stores chat messages, file names, or peer identifiers.
 */
interface SessionRecoveryTracker {
    fun markSessionActive()
    fun clearSessionActive()
    fun consumeInterruptedSessionFlag(): Boolean
}

class InMemorySessionRecoveryTracker : SessionRecoveryTracker {
    @Volatile
    private var active: Boolean = false

    override fun markSessionActive() {
        active = true
    }

    override fun clearSessionActive() {
        active = false
    }

    override fun consumeInterruptedSessionFlag(): Boolean {
        val wasActive = active
        active = false
        return wasActive
    }
}

class SharedPrefsSessionRecoveryTracker(
    context: Context,
) : SessionRecoveryTracker {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun markSessionActive() {
        prefs.edit().putBoolean(KEY_WAS_SESSION_ACTIVE, true).apply()
    }

    override fun clearSessionActive() {
        prefs.edit().putBoolean(KEY_WAS_SESSION_ACTIVE, false).apply()
    }

    override fun consumeInterruptedSessionFlag(): Boolean {
        val wasActive = prefs.getBoolean(KEY_WAS_SESSION_ACTIVE, false)
        if (wasActive) {
            prefs.edit().putBoolean(KEY_WAS_SESSION_ACTIVE, false).apply()
        }
        return wasActive
    }

    companion object {
        private const val PREFS_NAME = "tempchat_lifecycle_flags"
        private const val KEY_WAS_SESSION_ACTIVE = "was_session_active"
    }
}
