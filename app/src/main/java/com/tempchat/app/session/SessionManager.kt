package com.tempchat.app.session

import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothController
import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.bluetooth.BluetoothTransportEvent
import com.tempchat.app.protocol.AttachmentMetadata
import com.tempchat.app.protocol.AttachmentProtocol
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
 * Single lifecycle owner for the active TempChat session, Bluetooth connection state,
 * ephemeral timeline items, attachment chunk streaming, export, and temporary storage cleanup.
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
    private val incomingOffers = ConcurrentHashMap<String, AttachmentMetadata>()
    private val outgoingQueueLock = Any()
    private val outgoingQueue = ArrayDeque<String>()

    @Volatile
    private var activeOutgoingId: String? = null

    @Volatile
    private var activeIncoming: IncomingTransfer? = null

    private data class OutgoingTransfer(
        val metadata: AttachmentMetadata,
        val tempFile: File,
        var job: Job? = null,
    )

    private class IncomingTransfer(
        val metadata: AttachmentMetadata,
        val tempFile: File,
        val outputStream: BufferedOutputStream,
        var expectedSeq: Int = 0,
        var receivedBytes: Long = 0L,
    )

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

    fun startRoleEntry(role: SessionRole, hasRequiredPermissions: Boolean) {
        if (role == SessionRole.NONE) return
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
                bluetoothUnsupported = false,
                permissionDeniedPermanently = false,
                previousSessionEndedNotice = false,
                statusMessage = null,
            )
        }

        if (!hasRequiredPermissions) {
            _uiState.update { it.copy(pendingPermissionRole = role) }
            return
        }

        proceedAfterPermissionsGranted(role)
    }

    fun dismissPermissionRationale() {
        _uiState.update { it.copy(pendingPermissionRole = null) }
    }

    fun clearPendingPermissionPrompt() {
        _uiState.update { it.copy(pendingPermissionRole = null) }
    }

    fun onPermissionsResult(role: SessionRole, granted: Boolean, permanentlyDenied: Boolean) {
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
        proceedAfterPermissionsGranted(role)
    }

    fun onBluetoothEnableResult(role: SessionRole, enabled: Boolean, hasRequiredPermissions: Boolean) {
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
            proceedAfterPermissionsGranted(role)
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
        _uiState.update {
            it.copy(
                connectionStatus = ConnectionStatus.CONNECTING,
                connectingPeerName = device.name,
                statusMessage = null,
            )
        }
        bluetoothController.connectToDevice(device)
    }

    fun sendTextMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
            return
        }
        val messageId = UUID.randomUUID().toString()
        val outgoing = TextMessageItem(
            id = messageId,
            sender = MessageSender.LOCAL,
            text = text,
            timestampMillis = System.currentTimeMillis(),
            deliveryStatus = MessageDeliveryStatus.SENDING,
        )
        _uiState.update { state ->
            state.copy(
                timelineItems = state.timelineItems + outgoing,
                statusMessage = null,
            )
        }

        scope.launch {
            val sent = bluetoothController.sendFrame(ProtocolFrame.text(text))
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
                state.copy(
                    timelineItems = updated,
                    statusMessage = if (sent) {
                        state.statusMessage
                    } else {
                        "Pesan gagal dikirim. Periksa apakah koneksi Bluetooth masih tersambung."
                    },
                )
            }
        }
    }

    fun sendAttachment(
        metadata: AttachmentMetadata,
        stageToTempFile: (File) -> Unit,
    ) {
        if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) return
        if (_uiState.value.isStagingAttachment) {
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

        val item = AttachmentMessageItem(
            id = metadata.id,
            sender = MessageSender.LOCAL,
            timestampMillis = System.currentTimeMillis(),
            metadata = metadata,
            transferStatus = AttachmentTransferStatus.STAGING,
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
                outgoingTransfers[finalMeta.id] = OutgoingTransfer(finalMeta, tempFile)
                updateAttachmentItem(finalMeta.id) { current ->
                    current.copy(
                        metadata = finalMeta,
                        transferStatus = AttachmentTransferStatus.WAITING_ACCEPT,
                        localTempFilePath = tempFile.absolutePath,
                    )
                }

                val sent = bluetoothController.sendFrame(AttachmentProtocol.encodeOffer(finalMeta))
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

    fun acceptIncomingAttachment(attachmentId: String) {
        if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) return
        if (activeIncoming != null || _uiState.value.hasActiveIncomingTransfer) {
            _uiState.update {
                it.copy(statusMessage = "Masih ada transfer masuk lain yang berjalan. Tunggu hingga selesai.")
            }
            return
        }
        val metadata = incomingOffers.remove(attachmentId) ?: return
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
                    tempFile = tempFile,
                    outputStream = stream,
                )
                updateAttachmentItem(attachmentId) { current ->
                    current.copy(
                        transferStatus = AttachmentTransferStatus.TRANSFERRING,
                        bytesTransferred = 0L,
                        errorReason = null,
                    )
                }
                val sent = bluetoothController.sendFrame(
                    AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_ACCEPT, attachmentId)
                )
                if (!sent) {
                    closeAndCleanupActiveIncoming(attachmentId, AttachmentTransferStatus.FAILED, "Gagal mengirim persetujuan.")
                }
            } catch (_: IOException) {
                storageCleaner.deleteTempFile(tempFile.absolutePath)
                updateAttachmentItem(attachmentId) { current ->
                    current.copy(
                        transferStatus = AttachmentTransferStatus.FAILED,
                        errorReason = "Gagal menyiapkan penyimpanan sementara.",
                    )
                }
            }
        }
    }

    fun rejectIncomingAttachment(attachmentId: String) {
        incomingOffers.remove(attachmentId) ?: return
        updateAttachmentItem(attachmentId) { current ->
            current.copy(transferStatus = AttachmentTransferStatus.REJECTED)
        }
        scope.launch {
            bluetoothController.sendFrame(
                AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_REJECT, attachmentId)
            )
        }
    }

    fun cancelAttachmentTransfer(attachmentId: String) {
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
            closeAndCleanupActiveIncoming(attachmentId, AttachmentTransferStatus.CANCELLED, null)
            scope.launch {
                bluetoothController.sendFrame(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_CANCEL, attachmentId)
                )
            }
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
        recoveryTracker.clearSessionActive()
        bluetoothController.closeSession()
        _uiState.update {
            it.copy(
                connectionStatus = ConnectionStatus.IDLE,
                activeRole = SessionRole.NONE,
                bondedDevices = emptyList(),
                discoveredDevices = emptyList(),
                isScanning = false,
                connectingPeerName = null,
                connectedPeerName = null,
                timelineItems = emptyList(),
                statusMessage = null,
            )
        }
    }

    fun endSession() {
        val wasConnected = _uiState.value.connectionStatus == ConnectionStatus.CONNECTED
        recoveryTracker.clearSessionActive()
        abortAllActiveTransfers()
        _uiState.update {
            it.copy(
                connectionStatus = ConnectionStatus.ENDED,
                isScanning = false,
                connectingPeerName = null,
                connectedPeerName = null,
                timelineItems = emptyList(),
                statusMessage = null,
            )
        }
        scope.launch {
            if (wasConnected) {
                bluetoothController.sendSessionEndAndClose()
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
                connectionStatus = ConnectionStatus.IDLE,
                activeRole = SessionRole.NONE,
                bondedDevices = emptyList(),
                discoveredDevices = emptyList(),
                isScanning = false,
                connectingPeerName = null,
                connectedPeerName = null,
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

    private fun proceedAfterPermissionsGranted(role: SessionRole) {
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
                        activeRole = role,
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
                _uiState.update {
                    it.copy(
                        activeRole = SessionRole.HOST,
                        connectionStatus = ConnectionStatus.WAITING,
                        bluetoothDisabledPrompt = false,
                        timelineItems = emptyList(),
                        statusMessage = null,
                    )
                }
                bluetoothController.startHosting()
            }

            SessionRole.PARTICIPANT -> {
                val bonded = bluetoothController.getBondedDevices()
                _uiState.update {
                    it.copy(
                        activeRole = SessionRole.PARTICIPANT,
                        connectionStatus = ConnectionStatus.SEARCHING,
                        bondedDevices = bonded,
                        discoveredDevices = emptyList(),
                        bluetoothDisabledPrompt = false,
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
                handleIncomingFrame(event.frame)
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
                            timelineItems = emptyList(),
                            bluetoothDisabledPrompt = true,
                            statusMessage = "Bluetooth dimatikan. Aktifkan Bluetooth untuk memulai sesi.",
                        )
                    }
                }
            }
        }
    }

    private fun handleIncomingFrame(frame: ProtocolFrame) {
        if (_uiState.value.connectionStatus != ConnectionStatus.CONNECTED) return
        try {
            when (frame.type) {
                PacketType.TEXT -> {
                    val incomingText = frame.payloadAsUtf8()
                    if (incomingText.isEmpty()) return
                    val message = TextMessageItem(
                        id = UUID.randomUUID().toString(),
                        sender = MessageSender.PEER,
                        text = incomingText,
                        timestampMillis = System.currentTimeMillis(),
                        deliveryStatus = MessageDeliveryStatus.SENT,
                    )
                    _uiState.update { state ->
                        state.copy(timelineItems = state.timelineItems + message)
                    }
                }

                PacketType.ATTACHMENT_OFFER -> {
                    val metadata = AttachmentProtocol.decodeOffer(frame.payload)
                    if (metadata.sizeBytes <= 0L || metadata.sizeBytes > AttachmentProtocol.MAX_ATTACHMENT_BYTES) {
                        scope.launch {
                            bluetoothController.sendFrame(
                                AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_REJECT, metadata.id)
                            )
                        }
                        return
                    }
                    incomingOffers[metadata.id] = metadata
                    val offerItem = AttachmentMessageItem(
                        id = metadata.id,
                        sender = MessageSender.PEER,
                        timestampMillis = System.currentTimeMillis(),
                        metadata = metadata,
                        transferStatus = AttachmentTransferStatus.AWAITING_DECISION,
                    )
                    _uiState.update { state ->
                        state.copy(timelineItems = state.timelineItems + offerItem)
                    }
                }

                PacketType.ATTACHMENT_ACCEPT -> {
                    val id = AttachmentProtocol.decodeAttachmentId(frame.payload)
                    startOutgoingChunkStream(id)
                }

                PacketType.ATTACHMENT_REJECT -> {
                    val id = AttachmentProtocol.decodeAttachmentId(frame.payload)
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
                    handleRemoteCancel(id)
                }

                else -> Unit
            }
        } catch (_: ProtocolFormatException) {
            _uiState.update {
                it.copy(statusMessage = "Menerima paket lampiran yang tidak valid.")
            }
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

    private fun handleIncomingChunk(chunk: TransferChunk) {
        val incoming = activeIncoming ?: return
        if (incoming.metadata.id != chunk.attachmentId) return

        if (chunk.sequenceIndex != incoming.expectedSeq) {
            closeAndCleanupActiveIncoming(
                chunk.attachmentId,
                AttachmentTransferStatus.FAILED,
                "Urutan data transfer tidak sesuai.",
            )
            scope.launch {
                bluetoothController.sendFrame(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_CANCEL, chunk.attachmentId)
                )
            }
            return
        }

        val nextBytes = incoming.receivedBytes + chunk.data.size
        if (nextBytes > incoming.metadata.sizeBytes) {
            closeAndCleanupActiveIncoming(
                chunk.attachmentId,
                AttachmentTransferStatus.FAILED,
                "Ukuran data diterima melebihi metadata penawaran.",
            )
            scope.launch {
                bluetoothController.sendFrame(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_CANCEL, chunk.attachmentId)
                )
            }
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
            closeAndCleanupActiveIncoming(
                chunk.attachmentId,
                AttachmentTransferStatus.FAILED,
                "Gagal menyimpan potongan file ke penyimpanan sementara.",
            )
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
            storageCleaner.deleteTempFile(incoming.tempFile.absolutePath)
            updateAttachmentItem(attachmentId) { current ->
                current.copy(
                    transferStatus = AttachmentTransferStatus.FAILED,
                    errorReason = "Gagal menutup file sementara yang diterima.",
                )
            }
            return
        }

        if (incoming.receivedBytes != incoming.metadata.sizeBytes) {
            storageCleaner.deleteTempFile(incoming.tempFile.absolutePath)
            updateAttachmentItem(attachmentId) { current ->
                current.copy(
                    transferStatus = AttachmentTransferStatus.FAILED,
                    errorReason = "File diterima tidak lengkap.",
                )
            }
            return
        }

        updateAttachmentItem(attachmentId) { current ->
            current.copy(
                transferStatus = AttachmentTransferStatus.COMPLETED,
                bytesTransferred = incoming.receivedBytes,
                localTempFilePath = incoming.tempFile.absolutePath,
            )
        }
    }

    private fun handleRemoteCancel(attachmentId: String) {
        incomingOffers.remove(attachmentId)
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
            return
        }

        updateAttachmentItem(attachmentId) { current ->
            if (current.transferStatus == AttachmentTransferStatus.AWAITING_DECISION) {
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

    private fun abortAllActiveTransfers() {
        incomingOffers.clear()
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
}
