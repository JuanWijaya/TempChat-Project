package com.tempchat.app.session

import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.protocol.AttachmentMetadata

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

enum class AttachmentTransferStatus {
    STAGING,
    WAITING_ACCEPT,
    AWAITING_DECISION,
    TRANSFERRING,
    COMPLETED,
    REJECTED,
    CANCELLED,
    FAILED,
}

enum class ExportStatus {
    NOT_SAVED,
    SAVING,
    SAVED,
    FAILED,
}

sealed interface SessionTimelineItem {
    val id: String
    val sender: MessageSender
    val timestampMillis: Long
}

data class TextMessageItem(
    override val id: String,
    override val sender: MessageSender,
    val text: String,
    override val timestampMillis: Long,
    val deliveryStatus: MessageDeliveryStatus = MessageDeliveryStatus.SENT,
) : SessionTimelineItem

data class AttachmentMessageItem(
    override val id: String,
    override val sender: MessageSender,
    override val timestampMillis: Long,
    val metadata: AttachmentMetadata,
    val transferStatus: AttachmentTransferStatus,
    val bytesTransferred: Long = 0L,
    val localTempFilePath: String? = null,
    val errorReason: String? = null,
    val exportStatus: ExportStatus = ExportStatus.NOT_SAVED,
    val exportError: String? = null,
) : SessionTimelineItem

data class SessionUiState(
    val connectionStatus: ConnectionStatus = ConnectionStatus.IDLE,
    val activeRole: SessionRole = SessionRole.NONE,
    val cleanupStatus: CleanupStatus = CleanupStatus.IDLE,
    val failedCleanupCount: Int = 0,
    val previousSessionEndedNotice: Boolean = false,
    val pendingPermissionRole: SessionRole? = null,
    val permissionDeniedPermanently: Boolean = false,
    val bluetoothUnsupported: Boolean = false,
    val bluetoothDisabledPrompt: Boolean = false,
    val bondedDevices: List<BluetoothDeviceItem> = emptyList(),
    val discoveredDevices: List<BluetoothDeviceItem> = emptyList(),
    val isScanning: Boolean = false,
    val connectingPeerName: String? = null,
    val connectedPeerName: String? = null,
    val timelineItems: List<SessionTimelineItem> = emptyList(),
    val statusMessage: String? = null,
) {
    val isStagingAttachment: Boolean
        get() = timelineItems.any { item ->
            item is AttachmentMessageItem && item.transferStatus == AttachmentTransferStatus.STAGING
        }

    val hasActiveIncomingTransfer: Boolean
        get() = timelineItems.any { item ->
            item is AttachmentMessageItem &&
                item.sender == MessageSender.PEER &&
                item.transferStatus == AttachmentTransferStatus.TRANSFERRING
        }
}
