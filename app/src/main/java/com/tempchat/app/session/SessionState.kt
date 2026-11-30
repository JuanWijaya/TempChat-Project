package com.tempchat.app.session

/**
 * Connection lifecycle states required across the TempChat session flow (FR-01).
 */
enum class ConnectionStatus {
    IDLE,
    SEARCHING,
    WAITING,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    ENDED,
}

enum class SessionRole {
    NONE,
    HOST,
    PARTICIPANT,
}

enum class CleanupStatus {
    IDLE,
    CLEANING,
    CLEAN,
    FAILED,
}

data class SessionUiState(
    val connectionStatus: ConnectionStatus = ConnectionStatus.IDLE,
    val activeRole: SessionRole = SessionRole.NONE,
    val cleanupStatus: CleanupStatus = CleanupStatus.IDLE,
    val failedCleanupCount: Int = 0,
    val previewRoleDialog: SessionRole? = null,
)
