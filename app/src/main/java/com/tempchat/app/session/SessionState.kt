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

enum class SessionMode {
    ONE_TO_ONE,
    GROUP,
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
    SYSTEM,
}

enum class MessageDeliveryStatus {
    SENDING,
    SENT,
    FAILED,
}

enum class AttachmentTransferStatus {
    STAGING,
    WAITING_ACCEPT,
    READY_TO_DOWNLOAD,
    QUEUED_DOWNLOAD,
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

data class GroupMember(
    val id: String,
    val name: String,
    val isHost: Boolean,
)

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
    val senderId: String? = null,
    val senderName: String? = null,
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
    val senderId: String? = null,
    val senderName: String? = null,
) : SessionTimelineItem

data class SystemMessageItem(
    override val id: String,
    override val timestampMillis: Long,
    val text: String,
    override val sender: MessageSender = MessageSender.SYSTEM,
) : SessionTimelineItem

data class SessionUiState(
    val sessionMode: SessionMode = SessionMode.ONE_TO_ONE,
    val connectionStatus: ConnectionStatus = ConnectionStatus.IDLE,
    val activeRole: SessionRole = SessionRole.NONE,
    val cleanupStatus: CleanupStatus = CleanupStatus.IDLE,
    val failedCleanupCount: Int = 0,
    val previousSessionEndedNotice: Boolean = false,
    val pendingPermissionRole: SessionRole? = null,
    val pendingPermissionMode: SessionMode = SessionMode.ONE_TO_ONE,
    val permissionDeniedPermanently: Boolean = false,
    val bluetoothUnsupported: Boolean = false,
    val bluetoothDisabledPrompt: Boolean = false,
    val bondedDevices: List<BluetoothDeviceItem> = emptyList(),
    val discoveredDevices: List<BluetoothDeviceItem> = emptyList(),
    val isScanning: Boolean = false,
    val localPeerId: String = "",
    val localDisplayName: String = "",
    val connectingPeerName: String? = null,
    val connectedPeerName: String? = null,
    val groupMembers: List<GroupMember> = emptyList(),
    val timelineItems: List<SessionTimelineItem> = emptyList(),
    val statusMessage: String? = null,
) {
    val isGroupSession: Boolean
        get() = sessionMode == SessionMode.GROUP

    val isGroupHost: Boolean
        get() = sessionMode == SessionMode.GROUP && activeRole == SessionRole.HOST

    val canEnterGroupRoom: Boolean
        get() = isGroupHost && groupMembers.count { !it.isHost } >= 1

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
