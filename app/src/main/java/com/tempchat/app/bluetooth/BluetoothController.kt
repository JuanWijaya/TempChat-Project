package com.tempchat.app.bluetooth

import com.tempchat.app.protocol.ProtocolFrame
import kotlinx.coroutines.flow.Flow

const val DEFAULT_PEER_ID = "peer"
const val MAX_GROUP_PARTICIPANTS = 5

/**
 * Events emitted by the isolated Bluetooth Classic RFCOMM transport.
 */
sealed interface BluetoothTransportEvent {
    data object WaitingForPeer : BluetoothTransportEvent
    data class Connecting(val peerName: String) : BluetoothTransportEvent
    data class Connected(
        val peerName: String,
        val peerId: String = DEFAULT_PEER_ID,
    ) : BluetoothTransportEvent

    data class PeerJoined(
        val peerId: String,
        val peerName: String,
    ) : BluetoothTransportEvent

    data class PeerLeft(
        val peerId: String,
        val peerName: String,
        val reason: String?,
    ) : BluetoothTransportEvent

    data class DiscoveryUpdated(val devices: List<BluetoothDeviceItem>, val isScanning: Boolean) :
        BluetoothTransportEvent

    data class FrameReceived(
        val frame: ProtocolFrame,
        val peerId: String = DEFAULT_PEER_ID,
    ) : BluetoothTransportEvent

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
    fun getLocalDeviceName(): String = "Perangkat Ini"
    fun getBondedDevices(): List<BluetoothDeviceItem>
    fun startHosting(isGroup: Boolean = false)
    fun startDiscovery()
    fun stopDiscovery()
    fun connectToDevice(device: BluetoothDeviceItem, isGroup: Boolean = false)
    suspend fun sendFrame(frame: ProtocolFrame): Boolean
    suspend fun sendFrameToPeer(peerId: String, frame: ProtocolFrame): Boolean = sendFrame(frame)
    suspend fun broadcastFrame(frame: ProtocolFrame, excludePeerId: String? = null): Boolean = sendFrame(frame)
    suspend fun sendGroupLeaveAndClose() = closeSession()
    suspend fun sendSessionEndAndClose()
    fun closeSession()
}
