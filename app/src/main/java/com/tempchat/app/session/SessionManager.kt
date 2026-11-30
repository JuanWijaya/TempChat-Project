package com.tempchat.app.session

import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothController
import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.bluetooth.BluetoothTransportEvent
import com.tempchat.app.bluetooth.DEFAULT_PEER_ID
import com.tempchat.app.protocol.AttachmentMetadata
import com.tempchat.app.protocol.AttachmentProtocol
import com.tempchat.app.protocol.GroupAttachmentOfferPayload
import com.tempchat.app.protocol.GroupMemberInfo
import com.tempchat.app.protocol.GroupProtocol
import com.tempchat.app.protocol.GroupTextPayload
import com.tempchat.app.protocol.GroupWelcomePayload
import com.tempchat.app.protocol.PacketType
import com.tempchat.app.protocol.ProtocolFormatException
import com.tempchat.app.protocol.ProtocolFrame
import com.tempchat.app.protocol.TransferChunk
import com.tempchat.app.storage.CleanupResult
import com.tempchat.app.storage.InMemorySessionRecoveryTracker
import com.tempchat.app.storage.SessionRecoveryTracker
import com.tempchat.app.storage.TempStorageCleaner
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Single lifecycle owner for the active TempChat session (1-on-1 or star-topology Group),
 * Bluetooth connection state, ephemeral timeline items, Model 1 attachment streaming, export,
 * and temporary storage cleanup.
 */
class SessionManager(
    private val storageCleaner: TempStorageCleaner,
    private val bluetoothController: BluetoothController,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val recoveryTracker: SessionRecoveryTracker = InMemorySessionRecoveryTracker(),
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    private val outgoingTransfers = ConcurrentHashMap<String, OutgoingTransfer>()
    private val incomingOffers = ConcurrentHashMap<String, IncomingOffer>()
    private val outgoingQueueLock = Any()
    private val outgoingQueue = ArrayDeque<String>()

    private val incomingQueueLock = Any()
    private val incomingDownloadQueue = ArrayDeque<String>()

    private val groupRelayFiles = ConcurrentHashMap<String, GroupRelayEntry>()
    private val pendingGroupRelayOffers = ConcurrentHashMap<String, GroupRelayMeta>()
    private val peerOutgoingQueues = ConcurrentHashMap<String, PeerOutgoingQueueState>()

    @Volatile
    private var activeOutgoingId: String? = null

    @Volatile
    private var activeIncoming: IncomingTransfer? = null

    private data class OutgoingTransfer(
        val metadata: AttachmentMetadata,
        val tempFile: File,
        var job: Job? = null,
    )

    private data class IncomingOffer(
        val metadata: AttachmentMetadata,
        val sourcePeerId: String,
    )

    private class IncomingTransfer(
        val metadata: AttachmentMetadata,
        val sourcePeerId: String,
        val tempFile: File,
        val outputStream: BufferedOutputStream,
        var expectedSeq: Int = 0,
        var receivedBytes: Long = 0L,
    )

    private data class GroupRelayMeta(
        val senderId: String,
        val senderName: String,
        val metadata: AttachmentMetadata,
    )

    private data class GroupRelayEntry(
        val senderId: String,
        val senderName: String,
        val metadata: AttachmentMetadata,
        val tempFile: File,
    )

    private class PeerOutgoingQueueState {
        val lock = Any()
        val queue = ArrayDeque<String>()
        var activeAttachmentId: String? = null
        var activeJob: Job? = null
    }

    init {
        scope.launch {
            bluetoothController.events.collect { event ->
                handleTransportEvent(event)
            }
        }
    }

    fun runStartupCleanup() {
        val wasInterrupted = recoveryTracker.consumeInterruptedSessionFlag()
        _uiState.update {
            it.copy(
                cleanupStatus = CleanupStatus.CLEANING,
                failedCleanupCount = 0,
                previousSessionEndedNotice = it.previousSessionEndedNotice || wasInterrupted,
            )
        }
        scope.launch {
            performCleanup()
        }
    }

    fun dismissPreviousSessionNotice() {
        _uiState.update { it.copy(previousSessionEndedNotice = false) }
    }

    fun startRoleEntry(
        role: SessionRole,
        hasRequiredPermissions: Boolean,
        mode: SessionMode = SessionMode.ONE_TO_ONE,
        displayName: String? = null,
    ) {
        if (role == SessionRole.NONE) return
        val resolvedName = displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: _uiState.value.localDisplayName.takeIf { it.isNotBlank() }
            ?: bluetoothController.getLocalDeviceName()

        val availability = bluetoothController.checkAvailability()
        if (availability == BluetoothAvailability.UNSUPPORTED) {
            _uiState.update {
                it.copy(
                    bluetoothUnsupported = true,
                    bluetoothDisabledPrompt = false,
                    statusMessage = "Perangkat ini tidak mendukung Bluetooth.",
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                sessionMode = mode,
                localDisplayName = resolvedName,
                bluetoothUnsupported = false,
                permissionDeniedPermanently = false,
                previousSessionEndedNotice = false,
                statusMessage = null,
            )
        }

        if (!hasRequiredPermissions) {
            _uiState.update {
                it.copy(
                    pendingPermissionRole = role,
                    pendingPermissionMode = mode,
                )
            }
            return
        }

        proceedAfterPermissionsGranted(role, mode, resolvedName)
    }

    fun dismissPermissionRationale() {
        _uiState.update { it.copy(pendingPermissionRole = null) }
    }

    fun clearPendingPermissionPrompt() {
        _uiState.update { it.copy(pendingPermissionRole = null) }
    }

    fun onPermissionsResult(role: SessionRole, granted: Boolean, permanentlyDenied: Boolean) {
        val mode = _uiState.value.pendingPermissionMode
        val name = _uiState.value.localDisplayName.ifBlank { bluetoothController.getLocalDeviceName() }
        _uiState.update { it.copy(pendingPermissionRole = null) }
        if (!granted) {
            _uiState.update {
                it.copy(
                    permissionDeniedPermanently = permanentlyDenied,
                    statusMessage = if (permanentlyDenied) {
                        "Izin Bluetooth ditolak permanen. Aktifkan izin melalui Pengaturan aplikasi."
                    } else {
                        "Izin Bluetooth diperlukan untuk membuat atau bergabung ke sesi."
                    },
                )
            }
            return
        }
        proceedAfterPermissionsGranted(role, mode, name)
    }

    fun onBluetoothEnableResult(role: SessionRole, enabled: Boolean, hasRequiredPermissions: Boolean) {
        val mode = _uiState.value.sessionMode
        val name = _uiState.value.localDisplayName.ifBlank { bluetoothController.getLocalDeviceName() }
        _uiState.update { it.copy(bluetoothDisabledPrompt = false) }
        if (!enabled) {
            _uiState.update {
                it.copy(
                    statusMessage = "Bluetooth tetap nonaktif. Aktifkan Bluetooth terlebih dahulu untuk memulai sesi.",
                )
            }
            return
        }
        if (role != SessionRole.NONE && hasRequiredPermissions) {
            proceedAfterPermissionsGranted(role, mode, name)
        }
    }

    fun refreshBondedDevices() {
        val bonded = bluetoothController.getBondedDevices()
        _uiState.update { it.copy(bondedDevices = bonded) }
    }

    fun startDeviceDiscovery() {
        refreshBondedDevices()
        bluetoothController.startDiscovery()
    }

    fun stopDeviceDiscovery() {
        bluetoothController.stopDiscovery()
    }

    fun connectToDevice(device: BluetoothDeviceItem) {
        val isGroup = _uiState.value.sessionMode == SessionMode.GROUP
        _uiState.update {
            it.copy(
                connectionStatus = ConnectionStatus.CONNECTING,
                connectingPeerName = device.name,
                statusMessage = null,
            )
        }
        bluetoothController.connectToDevice(device, isGroup = isGroup)
    }

    fun enterGroupRoomAsHost() {
        val state = _uiState.value
        if (!state.isGroupHost || state.connectionStatus != ConnectionStatus.WAITING) return
        recoveryTracker.markSessionActive()
        _uiState.update { current ->
            current.copy(
                connectionStatus = ConnectionStatus.CONNECTED,
                connectedPeerName = buildGroupSummaryName(current.groupMembers.size),
                connectingPeerName = null,
                statusMessage = null,
            )
        }
    }

    fun sendTextMessage(rawText: String) {
        val text = rawText.trim()
        val stateSnapshot = _uiState.value
        if (text.isEmpty() || stateSnapshot.connectionStatus != ConnectionStatus.CONNECTED) {
            return
        }
        val messageId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val senderId = stateSnapshot.localPeerId.ifBlank { GroupProtocol.HOST_PEER_ID }
        val senderName = stateSnapshot.localDisplayName.ifBlank { "Anda" }

        val outgoing = TextMessageItem(
            id = messageId,
            sender = MessageSender.LOCAL,
            text = text,
            timestampMillis = now,
            deliveryStatus = MessageDeliveryStatus.SENDING,
            senderId = senderId,
            senderName = senderName,
        )
        _uiState.update { state ->
            state.copy(
                timelineItems = state.timelineItems + outgoing,
                statusMessage = null,
            )
        }

        scope.launch {
            val sent = if (stateSnapshot.sessionMode == SessionMode.GROUP) {
                val frame = GroupProtocol.encodeGroupText(
                    GroupTextPayload(
                        messageId = messageId,
                        senderId = senderId,
                        senderName = senderName,
                        text = text,
                        timestampMillis = now,
                    )
                )
                if (stateSnapshot.activeRole == SessionRole.HOST) {
                    bluetoothController.broadcastFrame(frame, excludePeerId = null)
                } else {
                    bluetoothController.sendFrame(frame)
                }
            } else {
                bluetoothController.sendFrame(ProtocolFrame.text(text))
            }

            _uiState.update { state ->
                val updated = state.timelineItems.map { item ->
                    if (item is TextMessageItem && item.id == messageId) {
                        item.copy(
                            deliveryStatus = if (sent) {
                                MessageDeliveryStatus.SENT
                            } else {
                                MessageDeliveryStatus.FAILED
                            }
                        )
                    } else {
                        item
                    }
                }
                val failHint = when {
                    sent -> state.statusMessage
                    state.isGroupHost && state.groupMembers.size <= 1 ->
                        "Belum ada peserta lain yang terhubung di grup."
                    else -> "Pesan gagal dikirim. Periksa apakah koneksi Bluetooth masih tersambung."
                }
                state.copy(
                    timelineItems = updated,
                    statusMessage = failHint,
                )
            }
        }
    }

    fun sendAttachment(
        metadata: AttachmentMetadata,
        stageToTempFile: (File) -> Unit,
    ) {
        val stateSnapshot = _uiState.value
        if (stateSnapshot.connectionStatus != ConnectionStatus.CONNECTED) return
        if (stateSnapshot.isStagingAttachment) {
            _uiState.update {
                it.copy(statusMessage = "Sedang menyiapkan lampiran sebelumnya. Coba sesaat lagi.")
            }
            return
        }
        if (metadata.sizeBytes <= 0L || metadata.sizeBytes > AttachmentProtocol.MAX_ATTACHMENT_BYTES) {
            _uiState.update {
                it.copy(statusMessage = "Ukuran lampiran tidak valid atau melebihi batas 25 MB.")
            }
            return
        }

        val senderId = stateSnapshot.localPeerId.ifBlank { GroupProtocol.HOST_PEER_ID }
        val senderName = stateSnapshot.localDisplayName.ifBlank { "Anda" }
        val item = AttachmentMessageItem(
            id = metadata.id,
            sender = MessageSender.LOCAL,
            timestampMillis = System.currentTimeMillis(),
            metadata = metadata,
            transferStatus = AttachmentTransferStatus.STAGING,
            senderId = senderId,
            senderName = senderName,
        )
        _uiState.update {
            it.copy(
                timelineItems = it.timelineItems + item,
                statusMessage = null,
            )
        }

        scope.launch {
            val tempFile = storageCleaner.createTempAttachmentFile(
                attachmentId = metadata.id,
                fileName = metadata.fileName,
                directionPrefix = "out",
            )
            try {
                stageToTempFile(tempFile)
                if (!tempFile.exists() || tempFile.length() <= 0L) {
                    throw IOException("File sementara tidak terbentuk atau berukuran 0 byte.")
                }
                val finalMeta = metadata.copy(sizeBytes = tempFile.length())

                if (stateSnapshot.isGroupHost) {
                    if (_uiState.value.groupMembers.size <= 1) {
                        storageCleaner.deleteTempFile(tempFile.absolutePath)
                        updateAttachmentItem(finalMeta.id) { current ->
                            current.copy(
                                transferStatus = AttachmentTransferStatus.FAILED,
                                localTempFilePath = null,
                                errorReason = "Belum ada peserta lain yang terhubung di grup.",
                            )
                        }
                        return@launch
                    }

                    groupRelayFiles[finalMeta.id] = GroupRelayEntry(
                        senderId = senderId,
                        senderName = senderName,
                        metadata = finalMeta,
                        tempFile = tempFile,
                    )
                    val offerFrame = GroupProtocol.encodeGroupAttachmentOffer(
                        GroupAttachmentOfferPayload(
                            senderId = senderId,
                            senderName = senderName,
                            metadata = finalMeta,
                        )
                    )
                    val sent = bluetoothController.broadcastFrame(offerFrame, excludePeerId = null)
                    if (!sent) {
                        groupRelayFiles.remove(finalMeta.id)
                        storageCleaner.deleteTempFile(tempFile.absolutePath)
                        updateAttachmentItem(finalMeta.id) { current ->
                            current.copy(
                                transferStatus = AttachmentTransferStatus.FAILED,
                                localTempFilePath = null,
                                errorReason = "Gagal menyebarkan penawaran lampiran ke peserta grup.",
                            )
                        }
                    } else {
                        updateAttachmentItem(finalMeta.id) { current ->
                            current.copy(
                                metadata = finalMeta,
                                transferStatus = AttachmentTransferStatus.COMPLETED,
                                bytesTransferred = finalMeta.sizeBytes,
                                localTempFilePath = tempFile.absolutePath,
                            )
                        }
                    }
                    return@launch
                }

                outgoingTransfers[finalMeta.id] = OutgoingTransfer(finalMeta, tempFile)
                updateAttachmentItem(finalMeta.id) { current ->
                    current.copy(
                        metadata = finalMeta,
                        transferStatus = AttachmentTransferStatus.WAITING_ACCEPT,
                        localTempFilePath = tempFile.absolutePath,
                    )
                }

                val offerFrame = if (stateSnapshot.sessionMode == SessionMode.GROUP) {
                    GroupProtocol.encodeGroupAttachmentOffer(
                        GroupAttachmentOfferPayload(
                            senderId = senderId,
                            senderName = senderName,
                            metadata = finalMeta,
                        )
                    )
                } else {
                    AttachmentProtocol.encodeOffer(finalMeta)
                }

                val sent = bluetoothController.sendFrame(offerFrame)
                if (!sent) {
                    outgoingTransfers.remove(finalMeta.id)
                    storageCleaner.deleteTempFile(tempFile.absolutePath)
                    updateAttachmentItem(finalMeta.id) { current ->
                        current.copy(
                            transferStatus = AttachmentTransferStatus.FAILED,
                            localTempFilePath = null,
                            errorReason = "Gagal mengirim penawaran lampiran.",
                        )
                    }
                }
            } catch (ex: Exception) {
                if (ex is CancellationException) throw ex
                storageCleaner.deleteTempFile(tempFile.absolutePath)
                updateAttachmentItem(metadata.id) { current ->
                    current.copy(
                        transferStatus = AttachmentTransferStatus.FAILED,
                        localTempFilePath = null,
                        errorReason = ex.message ?: "Gagal menyiapkan file untuk dikirim.",
                    )
                }
            }
        }
    }

    /**
     * Model 1: downloads an offered attachment into TempChat's temporary session storage so it
     * can be previewed or exported permanently. Queues cleanly if another download is active.
     */
    fun downloadAttachment(attachmentId: String) {
        if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) return
        val offer = incomingOffers[attachmentId] ?: return

        val shouldQueue = synchronized(incomingQueueLock) {
            if (activeIncoming != null) {
                if (activeIncoming?.metadata?.id != attachmentId && !incomingDownloadQueue.contains(attachmentId)) {
                    incomingDownloadQueue.addLast(attachmentId)
                }
                true
            } else {
                false
            }
        }

        if (shouldQueue) {
            updateAttachmentItem(attachmentId) { current ->
                if (current.transferStatus == AttachmentTransferStatus.READY_TO_DOWNLOAD) {
                    current.copy(transferStatus = AttachmentTransferStatus.QUEUED_DOWNLOAD)
                } else {
                    current
                }
            }
            return
        }

        startIncomingDownload(offer)
    }

    private fun startIncomingDownload(offer: IncomingOffer) {
        incomingOffers.remove(offer.metadata.id) ?: return
        val metadata = offer.metadata
        val tempFile = storageCleaner.createTempAttachmentFile(
            attachmentId = metadata.id,
            fileName = metadata.fileName,
            directionPrefix = "in",
        )

        scope.launch {
            try {
                val stream = BufferedOutputStream(FileOutputStream(tempFile))
                activeIncoming = IncomingTransfer(
                    metadata = metadata,
                    sourcePeerId = offer.sourcePeerId,
                    tempFile = tempFile,
                    outputStream = stream,
                )
                updateAttachmentItem(metadata.id) { current ->
                    current.copy(
                        transferStatus = AttachmentTransferStatus.TRANSFERRING,
                        bytesTransferred = 0L,
                        errorReason = null,
                    )
                }
                val acceptFrame = AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_ACCEPT, metadata.id)
                val sent = sendFrameToTarget(offer.sourcePeerId, acceptFrame)
                if (!sent) {
                    closeAndCleanupActiveIncoming(
                        metadata.id,
                        AttachmentTransferStatus.FAILED,
                        "Gagal meminta unduhan lampiran.",
                    )
                    startNextQueuedIncomingIfIdle()
                }
            } catch (_: IOException) {
                storageCleaner.deleteTempFile(tempFile.absolutePath)
                updateAttachmentItem(metadata.id) { current ->
                    current.copy(
                        transferStatus = AttachmentTransferStatus.FAILED,
                        errorReason = "Gagal menyiapkan penyimpanan sementara.",
                    )
                }
                startNextQueuedIncomingIfIdle()
            }
        }
    }

    private fun startNextQueuedIncomingIfIdle() {
        var nextOffer: IncomingOffer? = null
        synchronized(incomingQueueLock) {
            if (activeIncoming != null) return
            while (incomingDownloadQueue.isNotEmpty()) {
                val nextId = incomingDownloadQueue.removeFirst()
                val candidate = incomingOffers[nextId]
                if (candidate != null) {
                    nextOffer = candidate
                    break
                }
            }
        }
        nextOffer?.let { startIncomingDownload(it) }
    }

    fun cancelAttachmentTransfer(attachmentId: String) {
        val wasQueuedIncoming = synchronized(incomingQueueLock) {
            incomingDownloadQueue.remove(attachmentId)
        }
        if (wasQueuedIncoming) {
            incomingOffers.remove(attachmentId)
            updateAttachmentItem(attachmentId) { current ->
                current.copy(transferStatus = AttachmentTransferStatus.CANCELLED)
            }
            return
        }

        val wasActiveOutgoing: Boolean
        synchronized(outgoingQueueLock) {
            outgoingQueue.remove(attachmentId)
            wasActiveOutgoing = activeOutgoingId == attachmentId
            if (wasActiveOutgoing) {
                activeOutgoingId = null
            }
        }
        val outgoing = outgoingTransfers.remove(attachmentId)
        if (outgoing != null) {
            outgoing.job?.cancel()
            storageCleaner.deleteTempFile(outgoing.tempFile.absolutePath)
            updateAttachmentItem(attachmentId) { current ->
                current.copy(
                    transferStatus = AttachmentTransferStatus.CANCELLED,
                    localTempFilePath = null,
                )
            }
            scope.launch {
                bluetoothController.sendFrame(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_CANCEL, attachmentId)
                )
            }
            if (wasActiveOutgoing) {
                startNextQueuedOutgoingIfIdle()
            }
            return
        }

        val incoming = activeIncoming
        if (incoming != null && incoming.metadata.id == attachmentId) {
            val sourcePeerId = incoming.sourcePeerId
            pendingGroupRelayOffers.remove(attachmentId)
            closeAndCleanupActiveIncoming(attachmentId, AttachmentTransferStatus.CANCELLED, null)
            scope.launch {
                sendFrameToTarget(
                    sourcePeerId,
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_CANCEL, attachmentId),
                )
            }
            startNextQueuedIncomingIfIdle()
        }
    }

    fun exportAttachment(
        attachmentId: String,
        writeToDestination: (File) -> Unit,
    ) {
        val item = _uiState.value.timelineItems
            .filterIsInstance<AttachmentMessageItem>()
            .firstOrNull { it.id == attachmentId }
            ?: return

        val tempPath = item.localTempFilePath
        if (item.transferStatus != AttachmentTransferStatus.COMPLETED || tempPath.isNullOrBlank()) {
            return
        }

        updateAttachmentItem(attachmentId) { current ->
            current.copy(exportStatus = ExportStatus.SAVING, exportError = null)
        }

        scope.launch {
            try {
                writeToDestination(File(tempPath))
                updateAttachmentItem(attachmentId) { current ->
                    current.copy(exportStatus = ExportStatus.SAVED, exportError = null)
                }
            } catch (ex: Exception) {
                if (ex is CancellationException) throw ex
                updateAttachmentItem(attachmentId) { current ->
                    current.copy(
                        exportStatus = ExportStatus.FAILED,
                        exportError = ex.message ?: "Gagal menyimpan salinan ke perangkat.",
                    )
                }
            }
        }
    }

    fun reportUiError(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun cancelSetupOrDiscovery() {
        val snapshot = _uiState.value
        val notifyWaitingGroupPeers = snapshot.isGroupHost && snapshot.groupMembers.size > 1
        recoveryTracker.clearSessionActive()
        abortAllActiveTransfers()
        if (notifyWaitingGroupPeers) {
            scope.launch {
                bluetoothController.sendSessionEndAndClose()
            }
        } else {
            bluetoothController.closeSession()
        }
        _uiState.update {
            it.copy(
                sessionMode = SessionMode.ONE_TO_ONE,
                connectionStatus = ConnectionStatus.IDLE,
                activeRole = SessionRole.NONE,
                bondedDevices = emptyList(),
                discoveredDevices = emptyList(),
                isScanning = false,
                localPeerId = "",
                connectingPeerName = null,
                connectedPeerName = null,
                groupMembers = emptyList(),
                timelineItems = emptyList(),
                statusMessage = null,
            )
        }
    }

    fun endSession() {
        val snapshot = _uiState.value
        val hasConnectedPeers = snapshot.connectionStatus == ConnectionStatus.CONNECTED ||
            (snapshot.isGroupHost && snapshot.groupMembers.size > 1)
        val isGroupParticipant = snapshot.sessionMode == SessionMode.GROUP &&
            snapshot.activeRole == SessionRole.PARTICIPANT

        recoveryTracker.clearSessionActive()
        abortAllActiveTransfers()
        _uiState.update {
            it.copy(
                connectionStatus = ConnectionStatus.ENDED,
                isScanning = false,
                connectingPeerName = null,
                connectedPeerName = null,
                groupMembers = emptyList(),
                timelineItems = emptyList(),
                statusMessage = null,
            )
        }
        scope.launch {
            if (hasConnectedPeers) {
                if (isGroupParticipant) {
                    bluetoothController.sendGroupLeaveAndClose()
                } else {
                    bluetoothController.sendSessionEndAndClose()
                }
            } else {
                bluetoothController.closeSession()
            }
            performCleanup()
        }
    }

    fun returnToHome() {
        recoveryTracker.clearSessionActive()
        abortAllActiveTransfers()
        bluetoothController.closeSession()
        _uiState.update {
            it.copy(
                sessionMode = SessionMode.ONE_TO_ONE,
                connectionStatus = ConnectionStatus.IDLE,
                activeRole = SessionRole.NONE,
                bondedDevices = emptyList(),
                discoveredDevices = emptyList(),
                isScanning = false,
                localPeerId = "",
                connectingPeerName = null,
                connectedPeerName = null,
                groupMembers = emptyList(),
                timelineItems = emptyList(),
                statusMessage = null,
                bluetoothDisabledPrompt = false,
                permissionDeniedPermanently = false,
            )
        }
    }

    fun dismissNotice() {
        _uiState.update {
            it.copy(
                statusMessage = null,
                bluetoothDisabledPrompt = false,
                permissionDeniedPermanently = false,
            )
        }
    }

    private fun proceedAfterPermissionsGranted(
        role: SessionRole,
        mode: SessionMode,
        localDisplayName: String,
    ) {
        when (bluetoothController.checkAvailability()) {
            BluetoothAvailability.UNSUPPORTED -> {
                _uiState.update {
                    it.copy(
                        bluetoothUnsupported = true,
                        statusMessage = "Perangkat ini tidak mendukung Bluetooth.",
                    )
                }
                return
            }

            BluetoothAvailability.DISABLED -> {
                _uiState.update {
                    it.copy(
                        sessionMode = mode,
                        activeRole = role,
                        localDisplayName = localDisplayName,
                        bluetoothDisabledPrompt = true,
                        statusMessage = "Bluetooth sedang mati. Aktifkan Bluetooth untuk melanjutkan.",
                    )
                }
                return
            }

            BluetoothAvailability.READY -> Unit
        }

        when (role) {
            SessionRole.HOST -> {
                val initialMembers = if (mode == SessionMode.GROUP) {
                    listOf(
                        GroupMember(
                            id = GroupProtocol.HOST_PEER_ID,
                            name = localDisplayName,
                            isHost = true,
                        )
                    )
                } else {
                    emptyList()
                }
                _uiState.update {
                    it.copy(
                        sessionMode = mode,
                        activeRole = SessionRole.HOST,
                        connectionStatus = ConnectionStatus.WAITING,
                        bluetoothDisabledPrompt = false,
                        localPeerId = if (mode == SessionMode.GROUP) GroupProtocol.HOST_PEER_ID else "",
                        localDisplayName = localDisplayName,
                        groupMembers = initialMembers,
                        timelineItems = emptyList(),
                        statusMessage = null,
                    )
                }
                bluetoothController.startHosting(isGroup = mode == SessionMode.GROUP)
            }

            SessionRole.PARTICIPANT -> {
                val bonded = bluetoothController.getBondedDevices()
                _uiState.update {
                    it.copy(
                        sessionMode = mode,
                        activeRole = SessionRole.PARTICIPANT,
                        connectionStatus = ConnectionStatus.SEARCHING,
                        bondedDevices = bonded,
                        discoveredDevices = emptyList(),
                        bluetoothDisabledPrompt = false,
                        localPeerId = "",
                        localDisplayName = localDisplayName,
                        groupMembers = emptyList(),
                        timelineItems = emptyList(),
                        statusMessage = null,
                    )
                }
            }

            SessionRole.NONE -> Unit
        }
    }

    private fun handleTransportEvent(event: BluetoothTransportEvent) {
        when (event) {
            BluetoothTransportEvent.WaitingForPeer -> {
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.WAITING,
                        statusMessage = null,
                    )
                }
            }

            is BluetoothTransportEvent.Connecting -> {
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.CONNECTING,
                        connectingPeerName = event.peerName,
                        isScanning = false,
                    )
                }
            }

            is BluetoothTransportEvent.Connected -> {
                recoveryTracker.markSessionActive()
                val snapshot = _uiState.value
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.CONNECTED,
                        connectedPeerName = event.peerName,
                        connectingPeerName = null,
                        isScanning = false,
                        timelineItems = emptyList(),
                        statusMessage = null,
                    )
                }
                if (snapshot.sessionMode == SessionMode.GROUP && snapshot.activeRole == SessionRole.PARTICIPANT) {
                    val myName = snapshot.localDisplayName.ifBlank { bluetoothController.getLocalDeviceName() }
                    scope.launch {
                        bluetoothController.sendFrame(GroupProtocol.encodeJoinHello(myName))
                    }
                }
            }

            is BluetoothTransportEvent.PeerJoined -> {
                if (!_uiState.value.isGroupHost) return
                var updatedMembers: List<GroupMember> = emptyList()
                _uiState.update { state ->
                    val existing = state.groupMembers.any { it.id == event.peerId }
                    updatedMembers = if (existing) {
                        state.groupMembers
                    } else {
                        state.groupMembers + GroupMember(
                            id = event.peerId,
                            name = event.peerName,
                            isHost = false,
                        )
                    }
                    state.copy(
                        groupMembers = updatedMembers,
                        connectedPeerName = if (state.connectionStatus == ConnectionStatus.CONNECTED) {
                            buildGroupSummaryName(updatedMembers.size)
                        } else {
                            state.connectedPeerName
                        },
                    )
                }
            }

            is BluetoothTransportEvent.PeerLeft -> {
                if (!_uiState.value.isGroupHost) return
                peerOutgoingQueues.remove(event.peerId)?.activeJob?.cancel()
                pendingGroupRelayOffers.entries.removeAll { it.value.senderId == event.peerId }
                if (activeIncoming?.sourcePeerId == event.peerId) {
                    val activeId = activeIncoming?.metadata?.id
                    if (activeId != null) {
                        closeAndCleanupActiveIncoming(
                            activeId,
                            AttachmentTransferStatus.FAILED,
                            "${event.peerName} terputus saat mengirim lampiran.",
                        )
                        startNextQueuedIncomingIfIdle()
                    }
                }

                var updatedMembers: List<GroupMember> = emptyList()
                var leftName = event.peerName
                _uiState.update { state ->
                    val removed = state.groupMembers.firstOrNull { it.id == event.peerId }
                    if (removed != null) {
                        leftName = removed.name
                    }
                    updatedMembers = state.groupMembers.filterNot { it.id == event.peerId }
                    val notice = if (state.connectionStatus == ConnectionStatus.CONNECTED) {
                        listOf(
                            SystemMessageItem(
                                id = UUID.randomUUID().toString(),
                                timestampMillis = System.currentTimeMillis(),
                                text = "$leftName keluar dari grup.",
                            )
                        )
                    } else {
                        emptyList()
                    }
                    state.copy(
                        groupMembers = updatedMembers,
                        connectedPeerName = if (state.connectionStatus == ConnectionStatus.CONNECTED) {
                            buildGroupSummaryName(updatedMembers.size)
                        } else {
                            state.connectedPeerName
                        },
                        timelineItems = state.timelineItems + notice,
                    )
                }

                scope.launch {
                    val memberInfos = updatedMembers.map {
                        GroupMemberInfo(id = it.id, name = it.name, isHost = it.isHost)
                    }
                    bluetoothController.broadcastFrame(GroupProtocol.encodeMemberList(memberInfos))
                }
            }

            is BluetoothTransportEvent.DiscoveryUpdated -> {
                _uiState.update { state ->
                    if (state.connectionStatus == ConnectionStatus.SEARCHING) {
                        state.copy(
                            discoveredDevices = event.devices,
                            isScanning = event.isScanning,
                        )
                    } else {
                        state
                    }
                }
            }

            is BluetoothTransportEvent.FrameReceived -> {
                handleIncomingFrame(event.frame, event.peerId)
            }

            BluetoothTransportEvent.PeerEndedSession -> {
                abortAllActiveTransfers()
                scope.launch { performCleanup() }
                _uiState.update { state ->
                    if (state.connectionStatus == ConnectionStatus.CONNECTED ||
                        state.connectionStatus == ConnectionStatus.ENDED
                    ) {
                        state.copy(
                            connectionStatus = ConnectionStatus.ENDED,
                            connectedPeerName = null,
                            connectingPeerName = null,
                            groupMembers = emptyList(),
                            isScanning = false,
                            timelineItems = emptyList(),
                            statusMessage = null,
                        )
                    } else {
                        state
                    }
                }
            }

            is BluetoothTransportEvent.Disconnected -> {
                val shouldMoveToDisconnected = _uiState.value.connectionStatus == ConnectionStatus.CONNECTED
                if (shouldMoveToDisconnected) {
                    abortAllActiveTransfers()
                    scope.launch { performCleanup() }
                }
                _uiState.update { state ->
                    if (shouldMoveToDisconnected) {
                        state.copy(
                            connectionStatus = ConnectionStatus.DISCONNECTED,
                            connectedPeerName = null,
                            connectingPeerName = null,
                            groupMembers = emptyList(),
                            isScanning = false,
                            timelineItems = emptyList(),
                            statusMessage = event.reason,
                        )
                    } else {
                        state
                    }
                }
            }

            is BluetoothTransportEvent.Error -> {
                _uiState.update { state ->
                    val nextStatus = when (state.connectionStatus) {
                        ConnectionStatus.CONNECTING -> ConnectionStatus.SEARCHING
                        ConnectionStatus.WAITING -> ConnectionStatus.IDLE
                        else -> state.connectionStatus
                    }
                    val nextRole = if (nextStatus == ConnectionStatus.IDLE) SessionRole.NONE else state.activeRole
                    state.copy(
                        connectionStatus = nextStatus,
                        activeRole = nextRole,
                        connectingPeerName = null,
                        groupMembers = if (nextStatus == ConnectionStatus.IDLE) emptyList() else state.groupMembers,
                        isScanning = false,
                        statusMessage = event.message,
                    )
                }
            }

            BluetoothTransportEvent.BluetoothTurnedOff -> {
                val current = _uiState.value.connectionStatus
                abortAllActiveTransfers()
                if (current == ConnectionStatus.CONNECTED) {
                    scope.launch { performCleanup() }
                    _uiState.update {
                        it.copy(
                            connectionStatus = ConnectionStatus.DISCONNECTED,
                            connectedPeerName = null,
                            connectingPeerName = null,
                            groupMembers = emptyList(),
                            isScanning = false,
                            timelineItems = emptyList(),
                            bluetoothDisabledPrompt = true,
                            statusMessage = "Bluetooth dimatikan. Koneksi sesi terputus.",
                        )
                    }
                } else {
                    recoveryTracker.clearSessionActive()
                    _uiState.update {
                        it.copy(
                            connectionStatus = ConnectionStatus.IDLE,
                            activeRole = SessionRole.NONE,
                            isScanning = false,
                            connectingPeerName = null,
                            groupMembers = emptyList(),
                            timelineItems = emptyList(),
                            bluetoothDisabledPrompt = true,
                            statusMessage = "Bluetooth dimatikan. Aktifkan Bluetooth untuk memulai sesi.",
                        )
                    }
                }
            }
        }
    }

    private fun handleIncomingFrame(frame: ProtocolFrame, sourcePeerId: String) {
        val stateSnapshot = _uiState.value
        val allowGroupSetupFrame = stateSnapshot.isGroupHost &&
            stateSnapshot.connectionStatus == ConnectionStatus.WAITING &&
            frame.type == PacketType.GROUP_JOIN_HELLO

        if (stateSnapshot.connectionStatus != ConnectionStatus.CONNECTED && !allowGroupSetupFrame) {
            return
        }

        try {
            when (frame.type) {
                PacketType.GROUP_JOIN_HELLO -> {
                    if (!stateSnapshot.isGroupHost) return
                    val requestedName = GroupProtocol.decodeJoinHello(frame.payload)
                    var updatedMembers: List<GroupMember> = emptyList()
                    _uiState.update { state ->
                        val hasPeer = state.groupMembers.any { it.id == sourcePeerId }
                        updatedMembers = if (hasPeer) {
                            state.groupMembers.map { member ->
                                if (member.id == sourcePeerId) member.copy(name = requestedName) else member
                            }
                        } else {
                            state.groupMembers + GroupMember(
                                id = sourcePeerId,
                                name = requestedName,
                                isHost = false,
                            )
                        }
                        val notice = if (state.connectionStatus == ConnectionStatus.CONNECTED) {
                            listOf(
                                SystemMessageItem(
                                    id = UUID.randomUUID().toString(),
                                    timestampMillis = System.currentTimeMillis(),
                                    text = "$requestedName bergabung ke grup.",
                                )
                            )
                        } else {
                            emptyList()
                        }
                        state.copy(
                            groupMembers = updatedMembers,
                            connectedPeerName = if (state.connectionStatus == ConnectionStatus.CONNECTED) {
                                buildGroupSummaryName(updatedMembers.size)
                            } else {
                                state.connectedPeerName
                            },
                            timelineItems = state.timelineItems + notice,
                        )
                    }

                    val memberInfos = updatedMembers.map {
                        GroupMemberInfo(id = it.id, name = it.name, isHost = it.isHost)
                    }
                    val hostName = stateSnapshot.localDisplayName.ifBlank { "Host Grup" }
                    scope.launch {
                        bluetoothController.sendFrameToPeer(
                            sourcePeerId,
                            GroupProtocol.encodeWelcome(
                                GroupWelcomePayload(
                                    assignedPeerId = sourcePeerId,
                                    hostName = hostName,
                                    members = memberInfos,
                                )
                            ),
                        )
                        bluetoothController.broadcastFrame(
                            GroupProtocol.encodeMemberList(memberInfos),
                            excludePeerId = sourcePeerId,
                        )
                    }
                }

                PacketType.GROUP_WELCOME -> {
                    if (stateSnapshot.isGroupHost) return
                    val welcome = GroupProtocol.decodeWelcome(frame.payload)
                    val members = welcome.members.map {
                        GroupMember(id = it.id, name = it.name, isHost = it.isHost)
                    }
                    _uiState.update { state ->
                        state.copy(
                            localPeerId = welcome.assignedPeerId,
                            groupMembers = members,
                            connectedPeerName = buildGroupSummaryName(members.size),
                        )
                    }
                }

                PacketType.GROUP_MEMBER_LIST -> {
                    if (stateSnapshot.isGroupHost) return
                    val nextMembers = GroupProtocol.decodeMemberList(frame.payload).map {
                        GroupMember(id = it.id, name = it.name, isHost = it.isHost)
                    }
                    _uiState.update { state ->
                        val prevIds = state.groupMembers.map { it.id }.toSet()
                        val nextIds = nextMembers.map { it.id }.toSet()
                        val joinedNames = nextMembers.filter { it.id !in prevIds && it.id != state.localPeerId }
                            .map { it.name }
                        val leftNames = state.groupMembers.filter { it.id !in nextIds && it.id != state.localPeerId }
                            .map { it.name }

                        val notices = mutableListOf<SessionTimelineItem>()
                        if (prevIds.isNotEmpty()) {
                            for (name in joinedNames) {
                                notices += SystemMessageItem(
                                    id = UUID.randomUUID().toString(),
                                    timestampMillis = System.currentTimeMillis(),
                                    text = "$name bergabung ke grup.",
                                )
                            }
                            for (name in leftNames) {
                                notices += SystemMessageItem(
                                    id = UUID.randomUUID().toString(),
                                    timestampMillis = System.currentTimeMillis(),
                                    text = "$name keluar dari grup.",
                                )
                            }
                        }

                        state.copy(
                            groupMembers = nextMembers,
                            connectedPeerName = buildGroupSummaryName(nextMembers.size),
                            timelineItems = state.timelineItems + notices,
                        )
                    }
                }

                PacketType.TEXT -> {
                    val incomingText = frame.payloadAsUtf8()
                    if (incomingText.isEmpty()) return
                    val message = TextMessageItem(
                        id = UUID.randomUUID().toString(),
                        sender = MessageSender.PEER,
                        text = incomingText,
                        timestampMillis = System.currentTimeMillis(),
                        deliveryStatus = MessageDeliveryStatus.SENT,
                        senderId = sourcePeerId,
                        senderName = stateSnapshot.connectedPeerName,
                    )
                    _uiState.update { state ->
                        state.copy(timelineItems = state.timelineItems + message)
                    }
                }

                PacketType.GROUP_TEXT -> {
                    val payload = GroupProtocol.decodeGroupText(frame.payload)
                    if (stateSnapshot.isGroupHost) {
                        val resolvedName = stateSnapshot.groupMembers
                            .firstOrNull { it.id == sourcePeerId }
                            ?.name ?: payload.senderName
                        val message = TextMessageItem(
                            id = payload.messageId,
                            sender = MessageSender.PEER,
                            text = payload.text,
                            timestampMillis = payload.timestampMillis,
                            deliveryStatus = MessageDeliveryStatus.SENT,
                            senderId = sourcePeerId,
                            senderName = resolvedName,
                        )
                        _uiState.update { state ->
                            if (state.timelineItems.any { it.id == payload.messageId }) {
                                state
                            } else {
                                state.copy(timelineItems = state.timelineItems + message)
                            }
                        }
                        val relayPayload = payload.copy(
                            senderId = sourcePeerId,
                            senderName = resolvedName,
                        )
                        scope.launch {
                            bluetoothController.broadcastFrame(
                                GroupProtocol.encodeGroupText(relayPayload),
                                excludePeerId = sourcePeerId,
                            )
                        }
                    } else {
                        if (payload.senderId == stateSnapshot.localPeerId) return
                        val message = TextMessageItem(
                            id = payload.messageId,
                            sender = MessageSender.PEER,
                            text = payload.text,
                            timestampMillis = payload.timestampMillis,
                            deliveryStatus = MessageDeliveryStatus.SENT,
                            senderId = payload.senderId,
                            senderName = payload.senderName,
                        )
                        _uiState.update { state ->
                            if (state.timelineItems.any { it.id == payload.messageId }) {
                                state
                            } else {
                                state.copy(timelineItems = state.timelineItems + message)
                            }
                        }
                    }
                }

                PacketType.ATTACHMENT_OFFER -> {
                    val metadata = AttachmentProtocol.decodeOffer(frame.payload)
                    handleReceivedAttachmentOffer(
                        metadata = metadata,
                        sourcePeerId = sourcePeerId,
                        senderId = sourcePeerId,
                        senderName = stateSnapshot.connectedPeerName,
                        mustPullToHostRelay = false,
                    )
                }

                PacketType.GROUP_ATTACHMENT_OFFER -> {
                    val offer = GroupProtocol.decodeGroupAttachmentOffer(frame.payload)
                    if (stateSnapshot.isGroupHost) {
                        val resolvedName = stateSnapshot.groupMembers
                            .firstOrNull { it.id == sourcePeerId }
                            ?.name ?: offer.senderName
                        pendingGroupRelayOffers[offer.metadata.id] = GroupRelayMeta(
                            senderId = sourcePeerId,
                            senderName = resolvedName,
                            metadata = offer.metadata,
                        )
                        handleReceivedAttachmentOffer(
                            metadata = offer.metadata,
                            sourcePeerId = sourcePeerId,
                            senderId = sourcePeerId,
                            senderName = resolvedName,
                            mustPullToHostRelay = true,
                        )
                    } else {
                        if (offer.senderId == stateSnapshot.localPeerId) return
                        handleReceivedAttachmentOffer(
                            metadata = offer.metadata,
                            sourcePeerId = GroupProtocol.HOST_PEER_ID,
                            senderId = offer.senderId,
                            senderName = offer.senderName,
                            mustPullToHostRelay = false,
                        )
                    }
                }

                PacketType.ATTACHMENT_ACCEPT -> {
                    val id = AttachmentProtocol.decodeAttachmentId(frame.payload)
                    if (stateSnapshot.isGroupHost) {
                        val relayEntry = groupRelayFiles[id] ?: return
                        enqueuePeerRelayDownload(sourcePeerId, relayEntry)
                    } else {
                        startOutgoingChunkStream(id)
                    }
                }

                PacketType.ATTACHMENT_REJECT -> {
                    val id = AttachmentProtocol.decodeAttachmentId(frame.payload)
                    pendingGroupRelayOffers.remove(id)
                    synchronized(outgoingQueueLock) {
                        outgoingQueue.remove(id)
                    }
                    val outgoing = outgoingTransfers.remove(id) ?: return
                    outgoing.job?.cancel()
                    storageCleaner.deleteTempFile(outgoing.tempFile.absolutePath)
                    updateAttachmentItem(id) { current ->
                        current.copy(
                            transferStatus = AttachmentTransferStatus.REJECTED,
                            localTempFilePath = null,
                        )
                    }
                }

                PacketType.TRANSFER_CHUNK -> {
                    val chunk = AttachmentProtocol.decodeChunk(frame.payload)
                    handleIncomingChunk(chunk)
                }

                PacketType.TRANSFER_COMPLETE -> {
                    val id = AttachmentProtocol.decodeAttachmentId(frame.payload)
                    handleIncomingComplete(id)
                }

                PacketType.TRANSFER_CANCEL -> {
                    val id = AttachmentProtocol.decodeAttachmentId(frame.payload)
                    handleRemoteCancel(id, sourcePeerId)
                }

                else -> Unit
            }
        } catch (_: ProtocolFormatException) {
            _uiState.update {
                it.copy(statusMessage = "Menerima paket data yang tidak valid.")
            }
        }
    }

    private fun handleReceivedAttachmentOffer(
        metadata: AttachmentMetadata,
        sourcePeerId: String,
        senderId: String,
        senderName: String?,
        mustPullToHostRelay: Boolean,
    ) {
        if (metadata.sizeBytes <= 0L || metadata.sizeBytes > AttachmentProtocol.MAX_ATTACHMENT_BYTES) {
            pendingGroupRelayOffers.remove(metadata.id)
            scope.launch {
                sendFrameToTarget(
                    sourcePeerId,
                    AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_REJECT, metadata.id),
                )
            }
            return
        }

        incomingOffers[metadata.id] = IncomingOffer(
            metadata = metadata,
            sourcePeerId = sourcePeerId,
        )
        val offerItem = AttachmentMessageItem(
            id = metadata.id,
            sender = MessageSender.PEER,
            timestampMillis = System.currentTimeMillis(),
            metadata = metadata,
            transferStatus = AttachmentTransferStatus.READY_TO_DOWNLOAD,
            senderId = senderId,
            senderName = senderName,
        )
        _uiState.update { state ->
            if (state.timelineItems.any { it.id == metadata.id }) {
                state
            } else {
                state.copy(timelineItems = state.timelineItems + offerItem)
            }
        }

        if (mustPullToHostRelay || AttachmentProtocol.shouldAutoTransfer(metadata)) {
            downloadAttachment(metadata.id)
        }
    }

    private fun startOutgoingChunkStream(attachmentId: String) {
        val outgoing = outgoingTransfers[attachmentId] ?: return
        var shouldStartNow = false
        synchronized(outgoingQueueLock) {
            if (activeOutgoingId == attachmentId || outgoingQueue.contains(attachmentId)) {
                return
            }
            if (activeOutgoingId == null) {
                activeOutgoingId = attachmentId
                shouldStartNow = true
            } else {
                outgoingQueue.addLast(attachmentId)
            }
        }

        updateAttachmentItem(attachmentId) { current ->
            current.copy(transferStatus = AttachmentTransferStatus.TRANSFERRING, bytesTransferred = 0L)
        }

        if (!shouldStartNow) return

        launchOutgoingStreamJob(attachmentId, outgoing)
    }

    private fun startNextQueuedOutgoingIfIdle() {
        var nextEntry: Pair<String, OutgoingTransfer>? = null
        synchronized(outgoingQueueLock) {
            if (activeOutgoingId != null) return
            while (outgoingQueue.isNotEmpty()) {
                val candidateId = outgoingQueue.removeFirst()
                val candidate = outgoingTransfers[candidateId]
                if (candidate != null) {
                    activeOutgoingId = candidateId
                    nextEntry = candidateId to candidate
                    break
                }
            }
        }
        val entry = nextEntry ?: return
        launchOutgoingStreamJob(entry.first, entry.second)
    }

    private fun launchOutgoingStreamJob(attachmentId: String, outgoing: OutgoingTransfer) {
        outgoing.job = scope.launch {
            val buffer = ByteArray(AttachmentProtocol.CHUNK_SIZE_BYTES)
            var sentBytes = 0L
            var seq = 0
            try {
                BufferedInputStream(FileInputStream(outgoing.tempFile)).use { input ->
                    while (isActive && outgoingTransfers.containsKey(attachmentId)) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                        val chunkFrame = AttachmentProtocol.encodeChunk(
                            TransferChunk(
                                attachmentId = attachmentId,
                                sequenceIndex = seq++,
                                data = slice,
                            )
                        )
                        val ok = bluetoothController.sendFrame(chunkFrame)
                        if (!ok) {
                            throw IOException("Koneksi terputus saat mengirim data lampiran.")
                        }
                        sentBytes += read
                        updateAttachmentItem(attachmentId) { current ->
                            current.copy(bytesTransferred = sentBytes)
                        }
                    }
                }

                if (!isActive || !outgoingTransfers.containsKey(attachmentId)) {
                    return@launch
                }

                val completeSent = bluetoothController.sendFrame(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_COMPLETE, attachmentId)
                )
                outgoingTransfers.remove(attachmentId)
                if (completeSent) {
                    updateAttachmentItem(attachmentId) { current ->
                        current.copy(
                            transferStatus = AttachmentTransferStatus.COMPLETED,
                            bytesTransferred = sentBytes,
                        )
                    }
                } else {
                    throw IOException("Gagal mengonfirmasi penyelesaian transfer.")
                }
            } catch (ex: Exception) {
                if (ex is CancellationException) throw ex
                outgoingTransfers.remove(attachmentId)
                updateAttachmentItem(attachmentId) { current ->
                    current.copy(
                        transferStatus = AttachmentTransferStatus.FAILED,
                        errorReason = ex.message ?: "Transfer gagal dikirim.",
                    )
                }
            } finally {
                val clearedActive = synchronized(outgoingQueueLock) {
                    if (activeOutgoingId == attachmentId) {
                        activeOutgoingId = null
                        true
                    } else {
                        false
                    }
                }
                if (clearedActive) {
                    startNextQueuedOutgoingIfIdle()
                }
            }
        }
    }

    private fun enqueuePeerRelayDownload(peerId: String, entry: GroupRelayEntry) {
        val queueState = peerOutgoingQueues.computeIfAbsent(peerId) { PeerOutgoingQueueState() }
        var shouldStartNow = false
        synchronized(queueState.lock) {
            if (queueState.activeAttachmentId == entry.metadata.id || queueState.queue.contains(entry.metadata.id)) {
                return
            }
            if (queueState.activeAttachmentId == null) {
                queueState.activeAttachmentId = entry.metadata.id
                shouldStartNow = true
            } else {
                queueState.queue.addLast(entry.metadata.id)
            }
        }
        if (shouldStartNow) {
            launchPeerRelayJob(peerId, queueState, entry)
        }
    }

    private fun startNextPeerRelayIfIdle(peerId: String, queueState: PeerOutgoingQueueState) {
        var nextEntry: GroupRelayEntry? = null
        synchronized(queueState.lock) {
            if (queueState.activeAttachmentId != null) return
            while (queueState.queue.isNotEmpty()) {
                val nextId = queueState.queue.removeFirst()
                val candidate = groupRelayFiles[nextId]
                if (candidate != null && candidate.tempFile.exists()) {
                    queueState.activeAttachmentId = nextId
                    nextEntry = candidate
                    break
                }
            }
        }
        nextEntry?.let { launchPeerRelayJob(peerId, queueState, it) }
    }

    private fun launchPeerRelayJob(
        peerId: String,
        queueState: PeerOutgoingQueueState,
        entry: GroupRelayEntry,
    ) {
        val attachmentId = entry.metadata.id
        queueState.activeJob = scope.launch {
            val buffer = ByteArray(AttachmentProtocol.CHUNK_SIZE_BYTES)
            var seq = 0
            try {
                BufferedInputStream(FileInputStream(entry.tempFile)).use { input ->
                    while (isActive && groupRelayFiles.containsKey(attachmentId)) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                        val chunkFrame = AttachmentProtocol.encodeChunk(
                            TransferChunk(
                                attachmentId = attachmentId,
                                sequenceIndex = seq++,
                                data = slice,
                            )
                        )
                        val ok = bluetoothController.sendFrameToPeer(peerId, chunkFrame)
                        if (!ok) {
                            throw IOException("Koneksi peserta terputus saat relay lampiran.")
                        }
                    }
                }
                if (isActive && groupRelayFiles.containsKey(attachmentId)) {
                    bluetoothController.sendFrameToPeer(
                        peerId,
                        AttachmentProtocol.encodeDecision(PacketType.TRANSFER_COMPLETE, attachmentId),
                    )
                }
            } catch (_: IOException) {
                // Peer socket may have closed; PeerLeft handles membership cleanup.
            } finally {
                val cleared = synchronized(queueState.lock) {
                    if (queueState.activeAttachmentId == attachmentId) {
                        queueState.activeAttachmentId = null
                        queueState.activeJob = null
                        true
                    } else {
                        false
                    }
                }
                if (cleared) {
                    startNextPeerRelayIfIdle(peerId, queueState)
                }
            }
        }
    }

    private fun handleIncomingChunk(chunk: TransferChunk) {
        val incoming = activeIncoming ?: return
        if (incoming.metadata.id != chunk.attachmentId) return

        if (chunk.sequenceIndex != incoming.expectedSeq) {
            val sourcePeerId = incoming.sourcePeerId
            closeAndCleanupActiveIncoming(
                chunk.attachmentId,
                AttachmentTransferStatus.FAILED,
                "Urutan data transfer tidak sesuai.",
            )
            pendingGroupRelayOffers.remove(chunk.attachmentId)
            scope.launch {
                sendFrameToTarget(
                    sourcePeerId,
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_CANCEL, chunk.attachmentId),
                )
            }
            startNextQueuedIncomingIfIdle()
            return
        }

        val nextBytes = incoming.receivedBytes + chunk.data.size
        if (nextBytes > incoming.metadata.sizeBytes) {
            val sourcePeerId = incoming.sourcePeerId
            closeAndCleanupActiveIncoming(
                chunk.attachmentId,
                AttachmentTransferStatus.FAILED,
                "Ukuran data diterima melebihi metadata penawaran.",
            )
            pendingGroupRelayOffers.remove(chunk.attachmentId)
            scope.launch {
                sendFrameToTarget(
                    sourcePeerId,
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_CANCEL, chunk.attachmentId),
                )
            }
            startNextQueuedIncomingIfIdle()
            return
        }

        try {
            incoming.outputStream.write(chunk.data)
            incoming.expectedSeq += 1
            incoming.receivedBytes = nextBytes
            updateAttachmentItem(chunk.attachmentId) { current ->
                current.copy(bytesTransferred = nextBytes)
            }
        } catch (_: IOException) {
            pendingGroupRelayOffers.remove(chunk.attachmentId)
            closeAndCleanupActiveIncoming(
                chunk.attachmentId,
                AttachmentTransferStatus.FAILED,
                "Gagal menyimpan potongan file ke penyimpanan sementara.",
            )
            startNextQueuedIncomingIfIdle()
        }
    }

    private fun handleIncomingComplete(attachmentId: String) {
        val incoming = activeIncoming ?: return
        if (incoming.metadata.id != attachmentId) return
        activeIncoming = null

        try {
            incoming.outputStream.flush()
            incoming.outputStream.close()
        } catch (_: IOException) {
            pendingGroupRelayOffers.remove(attachmentId)
            storageCleaner.deleteTempFile(incoming.tempFile.absolutePath)
            updateAttachmentItem(attachmentId) { current ->
                current.copy(
                    transferStatus = AttachmentTransferStatus.FAILED,
                    errorReason = "Gagal menutup file sementara yang diterima.",
                )
            }
            startNextQueuedIncomingIfIdle()
            return
        }

        if (incoming.receivedBytes != incoming.metadata.sizeBytes) {
            pendingGroupRelayOffers.remove(attachmentId)
            storageCleaner.deleteTempFile(incoming.tempFile.absolutePath)
            updateAttachmentItem(attachmentId) { current ->
                current.copy(
                    transferStatus = AttachmentTransferStatus.FAILED,
                    errorReason = "File diterima tidak lengkap.",
                )
            }
            startNextQueuedIncomingIfIdle()
            return
        }

        updateAttachmentItem(attachmentId) { current ->
            current.copy(
                transferStatus = AttachmentTransferStatus.COMPLETED,
                bytesTransferred = incoming.receivedBytes,
                localTempFilePath = incoming.tempFile.absolutePath,
            )
        }

        val relayMeta = pendingGroupRelayOffers.remove(attachmentId)
        if (relayMeta != null && _uiState.value.isGroupHost) {
            groupRelayFiles[attachmentId] = GroupRelayEntry(
                senderId = relayMeta.senderId,
                senderName = relayMeta.senderName,
                metadata = relayMeta.metadata,
                tempFile = incoming.tempFile,
            )
            scope.launch {
                val broadcastFrame = GroupProtocol.encodeGroupAttachmentOffer(
                    GroupAttachmentOfferPayload(
                        senderId = relayMeta.senderId,
                        senderName = relayMeta.senderName,
                        metadata = relayMeta.metadata,
                    )
                )
                bluetoothController.broadcastFrame(broadcastFrame, excludePeerId = relayMeta.senderId)
            }
        }

        startNextQueuedIncomingIfIdle()
    }

    private fun handleRemoteCancel(attachmentId: String, sourcePeerId: String) {
        if (_uiState.value.isGroupHost) {
            val queueState = peerOutgoingQueues[sourcePeerId]
            if (queueState != null) {
                var wasActiveForPeer = false
                synchronized(queueState.lock) {
                    queueState.queue.remove(attachmentId)
                    if (queueState.activeAttachmentId == attachmentId) {
                        queueState.activeAttachmentId = null
                        queueState.activeJob?.cancel()
                        queueState.activeJob = null
                        wasActiveForPeer = true
                    }
                }
                if (wasActiveForPeer) {
                    startNextPeerRelayIfIdle(sourcePeerId, queueState)
                    return
                }
            }
        }

        pendingGroupRelayOffers.remove(attachmentId)
        incomingOffers.remove(attachmentId)
        synchronized(incomingQueueLock) {
            incomingDownloadQueue.remove(attachmentId)
        }

        val wasActiveOutgoing: Boolean
        synchronized(outgoingQueueLock) {
            outgoingQueue.remove(attachmentId)
            wasActiveOutgoing = activeOutgoingId == attachmentId
            if (wasActiveOutgoing) {
                activeOutgoingId = null
            }
        }
        val outgoing = outgoingTransfers.remove(attachmentId)
        if (outgoing != null) {
            outgoing.job?.cancel()
            storageCleaner.deleteTempFile(outgoing.tempFile.absolutePath)
            updateAttachmentItem(attachmentId) { current ->
                current.copy(
                    transferStatus = AttachmentTransferStatus.CANCELLED,
                    localTempFilePath = null,
                )
            }
            if (wasActiveOutgoing) {
                startNextQueuedOutgoingIfIdle()
            }
            return
        }

        val incoming = activeIncoming
        if (incoming != null && incoming.metadata.id == attachmentId) {
            closeAndCleanupActiveIncoming(attachmentId, AttachmentTransferStatus.CANCELLED, null)
            startNextQueuedIncomingIfIdle()
            return
        }

        updateAttachmentItem(attachmentId) { current ->
            if (current.transferStatus == AttachmentTransferStatus.READY_TO_DOWNLOAD ||
                current.transferStatus == AttachmentTransferStatus.QUEUED_DOWNLOAD
            ) {
                current.copy(transferStatus = AttachmentTransferStatus.CANCELLED)
            } else {
                current
            }
        }
    }

    private fun closeAndCleanupActiveIncoming(
        attachmentId: String,
        targetStatus: AttachmentTransferStatus,
        errorReason: String?,
    ) {
        val incoming = activeIncoming ?: return
        if (incoming.metadata.id != attachmentId) return
        activeIncoming = null
        try {
            incoming.outputStream.close()
        } catch (_: IOException) {
            // Safe close.
        }
        storageCleaner.deleteTempFile(incoming.tempFile.absolutePath)
        updateAttachmentItem(attachmentId) { current ->
            current.copy(
                transferStatus = targetStatus,
                localTempFilePath = null,
                errorReason = errorReason,
            )
        }
    }

    private suspend fun sendFrameToTarget(targetPeerId: String, frame: ProtocolFrame): Boolean {
        return if (_uiState.value.isGroupHost && targetPeerId != DEFAULT_PEER_ID) {
            bluetoothController.sendFrameToPeer(targetPeerId, frame)
        } else {
            bluetoothController.sendFrame(frame)
        }
    }

    private fun abortAllActiveTransfers() {
        incomingOffers.clear()
        pendingGroupRelayOffers.clear()
        synchronized(incomingQueueLock) {
            incomingDownloadQueue.clear()
        }
        synchronized(outgoingQueueLock) {
            outgoingQueue.clear()
            activeOutgoingId = null
        }
        val outgoingIds = outgoingTransfers.keys.toList()
        for (id in outgoingIds) {
            val transfer = outgoingTransfers.remove(id) ?: continue
            transfer.job?.cancel()
            storageCleaner.deleteTempFile(transfer.tempFile.absolutePath)
        }
        for (peerId in peerOutgoingQueues.keys.toList()) {
            val queueState = peerOutgoingQueues.remove(peerId) ?: continue
            synchronized(queueState.lock) {
                queueState.queue.clear()
                queueState.activeAttachmentId = null
                queueState.activeJob?.cancel()
                queueState.activeJob = null
            }
        }
        for (id in groupRelayFiles.keys.toList()) {
            val entry = groupRelayFiles.remove(id) ?: continue
            storageCleaner.deleteTempFile(entry.tempFile.absolutePath)
        }
        val incoming = activeIncoming
        if (incoming != null) {
            activeIncoming = null
            try {
                incoming.outputStream.close()
            } catch (_: IOException) {
                // Safe close.
            }
            storageCleaner.deleteTempFile(incoming.tempFile.absolutePath)
        }
    }

    private fun updateAttachmentItem(
        attachmentId: String,
        transform: (AttachmentMessageItem) -> AttachmentMessageItem,
    ) {
        _uiState.update { state ->
            state.copy(
                timelineItems = state.timelineItems.map { item ->
                    if (item is AttachmentMessageItem && item.id == attachmentId) {
                        transform(item)
                    } else {
                        item
                    }
                }
            )
        }
    }

    private fun performCleanup() {
        when (val result = storageCleaner.cleanupSessionData()) {
            CleanupResult.Success -> {
                _uiState.update {
                    it.copy(
                        cleanupStatus = CleanupStatus.CLEAN,
                        failedCleanupCount = 0,
                    )
                }
            }

            is CleanupResult.PartialFailure -> {
                _uiState.update {
                    it.copy(
                        cleanupStatus = CleanupStatus.FAILED,
                        failedCleanupCount = result.failedCount,
                    )
                }
            }
        }
    }

    private fun buildGroupSummaryName(memberCount: Int): String =
        "Grup TempChat ($memberCount anggota)"
}
