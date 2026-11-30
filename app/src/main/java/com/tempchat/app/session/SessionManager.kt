package com.tempchat.app.session

import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothController
import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.bluetooth.BluetoothTransportEvent
import com.tempchat.app.protocol.PacketType
import com.tempchat.app.protocol.ProtocolFrame
import com.tempchat.app.storage.CleanupResult
import com.tempchat.app.storage.TempStorageCleaner
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Single lifecycle owner for the active TempChat session, Bluetooth connection state,
 * in-memory ephemeral chat messages, and temporary storage cleanup.
 */
class SessionManager(
    private val storageCleaner: TempStorageCleaner,
    private val bluetoothController: BluetoothController,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            bluetoothController.events.collect { event ->
                handleTransportEvent(event)
            }
        }
    }

    fun runStartupCleanup() {
        _uiState.update { it.copy(cleanupStatus = CleanupStatus.CLEANING, failedCleanupCount = 0) }
        scope.launch {
            performCleanup()
        }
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
        val outgoing = ChatMessage(
            id = messageId,
            sender = MessageSender.LOCAL,
            text = text,
            timestampMillis = System.currentTimeMillis(),
            deliveryStatus = MessageDeliveryStatus.SENDING,
        )
        _uiState.update { state ->
            state.copy(
                messages = state.messages + outgoing,
                statusMessage = null,
            )
        }

        scope.launch {
            val sent = bluetoothController.sendFrame(ProtocolFrame.text(text))
            _uiState.update { state ->
                val updatedMessages = state.messages.map { item ->
                    if (item.id == messageId) {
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
                    messages = updatedMessages,
                    statusMessage = if (sent) {
                        state.statusMessage
                    } else {
                        "Pesan gagal dikirim. Periksa apakah koneksi Bluetooth masih tersambung."
                    },
                )
            }
        }
    }

    fun cancelSetupOrDiscovery() {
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
                messages = emptyList(),
                statusMessage = null,
            )
        }
    }

    fun endSession() {
        val wasConnected = _uiState.value.connectionStatus == ConnectionStatus.CONNECTED
        _uiState.update {
            it.copy(
                connectionStatus = ConnectionStatus.ENDED,
                isScanning = false,
                connectingPeerName = null,
                connectedPeerName = null,
                messages = emptyList(),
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
                messages = emptyList(),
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
                        messages = emptyList(),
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
                        messages = emptyList(),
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
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.CONNECTED,
                        connectedPeerName = event.peerName,
                        connectingPeerName = null,
                        isScanning = false,
                        messages = emptyList(),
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
                            messages = emptyList(),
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
                    scope.launch { performCleanup() }
                }
                _uiState.update { state ->
                    if (shouldMoveToDisconnected) {
                        state.copy(
                            connectionStatus = ConnectionStatus.DISCONNECTED,
                            connectedPeerName = null,
                            connectingPeerName = null,
                            isScanning = false,
                            messages = emptyList(),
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
                if (current == ConnectionStatus.CONNECTED) {
                    scope.launch { performCleanup() }
                    _uiState.update {
                        it.copy(
                            connectionStatus = ConnectionStatus.DISCONNECTED,
                            connectedPeerName = null,
                            connectingPeerName = null,
                            isScanning = false,
                            messages = emptyList(),
                            bluetoothDisabledPrompt = true,
                            statusMessage = "Bluetooth dimatikan. Koneksi sesi terputus.",
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            connectionStatus = ConnectionStatus.IDLE,
                            activeRole = SessionRole.NONE,
                            isScanning = false,
                            connectingPeerName = null,
                            messages = emptyList(),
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
        when (frame.type) {
            PacketType.TEXT -> {
                val incomingText = frame.payloadAsUtf8()
                if (incomingText.isEmpty()) return
                val message = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    sender = MessageSender.PEER,
                    text = incomingText,
                    timestampMillis = System.currentTimeMillis(),
                    deliveryStatus = MessageDeliveryStatus.SENT,
                )
                _uiState.update { state ->
                    state.copy(messages = state.messages + message)
                }
            }

            else -> Unit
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
