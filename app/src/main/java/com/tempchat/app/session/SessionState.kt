package com.tempchat.app.session

import com.tempchat.app.bluetooth.BluetoothDeviceItem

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

enum class MessageSender {
    LOCAL,
    PEER,
}

enum class MessageDeliveryStatus {
    SENDING,
    SENT,
    FAILED,
}

data class ChatMessage(
    val id: String,
    val sender: MessageSender,
    val text: String,
    val timestampMillis: Long,
    val deliveryStatus: MessageDeliveryStatus = MessageDeliveryStatus.SENT,
)

data class SessionUiState(
    val connectionStatus: ConnectionStatus = ConnectionStatus.IDLE,
    val activeRole: SessionRole = SessionRole.NONE,
    val cleanupStatus: CleanupStatus = CleanupStatus.IDLE,
    val failedCleanupCount: Int = 0,
    val pendingPermissionRole: SessionRole? = null,
    val permissionDeniedPermanently: Boolean = false,
    val bluetoothUnsupported: Boolean = false,
    val bluetoothDisabledPrompt: Boolean = false,
    val bondedDevices: List<BluetoothDeviceItem> = emptyList(),
    val discoveredDevices: List<BluetoothDeviceItem> = emptyList(),
    val isScanning: Boolean = false,
    val connectingPeerName: String? = null,
    val connectedPeerName: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val statusMessage: String? = null,
)
