package com.tempchat.app

import android.Manifest
import android.os.Build
import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothController
import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.bluetooth.BluetoothPermissionHelper
import com.tempchat.app.bluetooth.BluetoothTransportEvent
import com.tempchat.app.protocol.PacketType
import com.tempchat.app.protocol.ProtocolFrame
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.MessageDeliveryStatus
import com.tempchat.app.session.MessageSender
import com.tempchat.app.session.SessionManager
import com.tempchat.app.session.SessionRole
import com.tempchat.app.session.TextMessageItem
import com.tempchat.app.storage.CleanupResult
import com.tempchat.app.storage.TempStorageCleaner
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionBluetoothConnectionTest {

    @Test
    fun permissionHelperSelectsCorrectPermissionsPerApiLevel() {
        val api36Host = BluetoothPermissionHelper.requiredPermissions(
            role = SessionRole.HOST,
            sdkInt = 36,
        )
        assertEquals(
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE),
            api36Host,
        )

        val api36Participant = BluetoothPermissionHelper.requiredPermissions(
            role = SessionRole.PARTICIPANT,
            sdkInt = 36,
        )
        assertEquals(
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
            api36Participant,
        )

        val api29Host = BluetoothPermissionHelper.requiredPermissions(
            role = SessionRole.HOST,
            sdkInt = Build.VERSION_CODES.Q,
        )
        assertTrue(api29Host.isEmpty())

        val api29Participant = BluetoothPermissionHelper.requiredPermissions(
            role = SessionRole.PARTICIPANT,
            sdkInt = Build.VERSION_CODES.Q,
        )
        assertEquals(listOf(Manifest.permission.ACCESS_FINE_LOCATION), api29Participant)
    }

    @Test
    fun hostFlowTransitionsWaitingConnectedAndEndedWithSessionEndSignal() {
        val cleaner = CountingCleaner()
        val controller = FakeBluetoothController()
        val manager = SessionManager(
            storageCleaner = cleaner,
            bluetoothController = controller,
            ioDispatcher = Dispatchers.Unconfined,
        )

        manager.startRoleEntry(SessionRole.HOST, hasRequiredPermissions = true)
        assertEquals(ConnectionStatus.WAITING, manager.uiState.value.connectionStatus)
        assertTrue(controller.hostingStarted)

        controller.emit(BluetoothTransportEvent.Connected("Pixel 9"))
        assertEquals(ConnectionStatus.CONNECTED, manager.uiState.value.connectionStatus)
        assertEquals("Pixel 9", manager.uiState.value.connectedPeerName)

        manager.sendTextMessage("Halo peer")
        val sentItem = manager.uiState.value.timelineItems.single() as TextMessageItem
        assertEquals(MessageSender.LOCAL, sentItem.sender)
        assertEquals(MessageDeliveryStatus.SENT, sentItem.deliveryStatus)
        assertEquals(PacketType.TEXT, controller.sentFrames.first().type)

        manager.endSession()
        assertEquals(ConnectionStatus.ENDED, manager.uiState.value.connectionStatus)
        assertNull(manager.uiState.value.connectedPeerName)
        assertTrue(manager.uiState.value.timelineItems.isEmpty())
        assertTrue(controller.sentSessionEndAndClosed)
        assertEquals(1, cleaner.cleanCount)
    }

    @Test
    fun receivingTextAndPeerSessionEndClearsEphemeralMessages() {
        val cleaner = CountingCleaner()
        val controller = FakeBluetoothController()
        val manager = SessionManager(
            storageCleaner = cleaner,
            bluetoothController = controller,
            ioDispatcher = Dispatchers.Unconfined,
        )

        manager.startRoleEntry(SessionRole.HOST, hasRequiredPermissions = true)
        controller.emit(BluetoothTransportEvent.Connected("Galaxy S25"))
        controller.emit(BluetoothTransportEvent.FrameReceived(ProtocolFrame.text("Pesan masuk")))

        val receivedItem = manager.uiState.value.timelineItems.single() as TextMessageItem
        assertEquals(MessageSender.PEER, receivedItem.sender)
        assertEquals("Pesan masuk", receivedItem.text)

        controller.emit(BluetoothTransportEvent.PeerEndedSession)
        assertEquals(ConnectionStatus.ENDED, manager.uiState.value.connectionStatus)
        assertTrue(manager.uiState.value.timelineItems.isEmpty())
        assertEquals(1, cleaner.cleanCount)
    }

    @Test
    fun participantConnectFailureReturnsToPickerWithErrorMessage() {
        val cleaner = CountingCleaner()
        val controller = FakeBluetoothController().apply {
            bonded = listOf(BluetoothDeviceItem("Phone A", "00:11:22:33:44:55", isBonded = true))
        }
        val manager = SessionManager(
            storageCleaner = cleaner,
            bluetoothController = controller,
            ioDispatcher = Dispatchers.Unconfined,
        )

        manager.startRoleEntry(SessionRole.PARTICIPANT, hasRequiredPermissions = true)
        assertEquals(ConnectionStatus.SEARCHING, manager.uiState.value.connectionStatus)
        assertEquals(1, manager.uiState.value.bondedDevices.size)

        val target = manager.uiState.value.bondedDevices.first()
        manager.connectToDevice(target)
        assertEquals(ConnectionStatus.CONNECTING, manager.uiState.value.connectionStatus)

        controller.emit(BluetoothTransportEvent.Error("Tidak dapat terhubung ke Phone A."))
        assertEquals(ConnectionStatus.SEARCHING, manager.uiState.value.connectionStatus)
        assertEquals("Tidak dapat terhubung ke Phone A.", manager.uiState.value.statusMessage)
    }

    @Test
    fun missingPermissionsPromptsRationaleBeforeSystemDialog() {
        val manager = SessionManager(
            storageCleaner = CountingCleaner(),
            bluetoothController = FakeBluetoothController(),
            ioDispatcher = Dispatchers.Unconfined,
        )

        manager.startRoleEntry(SessionRole.PARTICIPANT, hasRequiredPermissions = false)
        assertEquals(SessionRole.PARTICIPANT, manager.uiState.value.pendingPermissionRole)
        assertEquals(ConnectionStatus.IDLE, manager.uiState.value.connectionStatus)
    }

    private class CountingCleaner : TempStorageCleaner {
        var cleanCount = 0
        override fun cleanupSessionData(): CleanupResult {
            cleanCount += 1
            return CleanupResult.Success
        }

        override fun createTempAttachmentFile(attachmentId: String, fileName: String, directionPrefix: String): File =
            File.createTempFile("${directionPrefix}_$attachmentId", ".tmp")

        override fun deleteTempFile(path: String?) {
            if (!path.isNullOrBlank()) File(path).delete()
        }
    }

    private class FakeBluetoothController : BluetoothController {
        private val _events = MutableSharedFlow<BluetoothTransportEvent>(extraBufferCapacity = 16)
        override val events: Flow<BluetoothTransportEvent> = _events

        var availability: BluetoothAvailability = BluetoothAvailability.READY
        var bonded: List<BluetoothDeviceItem> = emptyList()
        var hostingStarted = false
        var closed = false
        var sentSessionEndAndClosed = false
        val sentFrames = mutableListOf<ProtocolFrame>()

        fun emit(event: BluetoothTransportEvent) {
            _events.tryEmit(event)
        }

        override fun checkAvailability(): BluetoothAvailability = availability
        override fun getBondedDevices(): List<BluetoothDeviceItem> = bonded
        override fun startHosting(isGroup: Boolean) {
            hostingStarted = true
            emit(BluetoothTransportEvent.WaitingForPeer)
        }

        override fun startDiscovery() = Unit
        override fun stopDiscovery() = Unit
        override fun connectToDevice(device: BluetoothDeviceItem, isGroup: Boolean) {
            emit(BluetoothTransportEvent.Connecting(device.name))
        }

        override suspend fun sendFrame(frame: ProtocolFrame): Boolean {
            sentFrames += frame
            return true
        }

        override suspend fun sendSessionEndAndClose() {
            sentSessionEndAndClosed = true
            closed = true
        }

        override fun closeSession() {
            closed = true
        }
    }
}
