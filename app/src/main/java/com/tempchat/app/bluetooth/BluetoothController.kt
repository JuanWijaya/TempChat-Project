package com.tempchat.app.bluetooth

import com.tempchat.app.protocol.ProtocolFrame
import kotlinx.coroutines.flow.Flow

/**
 * Events emitted by the isolated Bluetooth Classic RFCOMM transport.
 */
sealed interface BluetoothTransportEvent {
    data object WaitingForPeer : BluetoothTransportEvent
    data class Connecting(val peerName: String) : BluetoothTransportEvent
    data class Connected(val peerName: String) : BluetoothTransportEvent
    data class DiscoveryUpdated(val devices: List<BluetoothDeviceItem>, val isScanning: Boolean) :
        BluetoothTransportEvent

    data class FrameReceived(val frame: ProtocolFrame) : BluetoothTransportEvent
    data object PeerEndedSession : BluetoothTransportEvent
    data class Disconnected(val reason: String?) : BluetoothTransportEvent
    data class Error(val message: String) : BluetoothTransportEvent
    data object BluetoothTurnedOff : BluetoothTransportEvent
}

/**
 * Abstraction over Android Bluetooth Classic APIs so SessionManager remains decoupled and testable.
 */
interface BluetoothController {
    val events: Flow<BluetoothTransportEvent>

    fun checkAvailability(): BluetoothAvailability
    fun getBondedDevices(): List<BluetoothDeviceItem>
    fun startHosting()
    fun startDiscovery()
    fun stopDiscovery()
    fun connectToDevice(device: BluetoothDeviceItem)
    suspend fun sendFrame(frame: ProtocolFrame): Boolean
    suspend fun sendSessionEndAndClose()
    fun closeSession()
}
