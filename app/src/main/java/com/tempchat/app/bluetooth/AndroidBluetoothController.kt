package com.tempchat.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.tempchat.app.protocol.FrameCodec
import com.tempchat.app.protocol.GroupProtocol
import com.tempchat.app.protocol.PacketType
import com.tempchat.app.protocol.ProtocolFormatException
import com.tempchat.app.protocol.ProtocolFrame
import com.tempchat.app.session.SessionRole
import java.io.BufferedInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Isolated Bluetooth Classic RFCOMM implementation supporting both 1-on-1 connections
 * and star-topology Group sessions (Host server accepting up to [MAX_GROUP_PARTICIPANTS]).
 */
class AndroidBluetoothController(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BluetoothController {

    private data class PeerConnection(
        val id: String,
        val name: String,
        val socket: BluetoothSocket,
        val writeMutex: Mutex = Mutex(),
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val _events = MutableSharedFlow<BluetoothTransportEvent>(extraBufferCapacity = 128)
    override val events: Flow<BluetoothTransportEvent> = _events.asSharedFlow()

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    }

    private val sessionGeneration = AtomicLong(0L)
    private val peerCounter = AtomicInteger(0)
    private val writeMutex = Mutex()
    private val discoveredMap = LinkedHashMap<String, BluetoothDeviceItem>()
    private val groupPeers = ConcurrentHashMap<String, PeerConnection>()

    @Volatile
    private var isGroupHostMode: Boolean = false

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null

    @Volatile
    private var activeSocket: BluetoothSocket? = null

    private var connectionJob: Job? = null
    private var discoveryReceiver: BroadcastReceiver? = null
    private var adapterStateReceiver: BroadcastReceiver? = null

    override fun checkAvailability(): BluetoothAvailability {
        val adapter = bluetoothAdapter ?: return BluetoothAvailability.UNSUPPORTED
        return if (adapter.isEnabled) {
            BluetoothAvailability.READY
        } else {
            BluetoothAvailability.DISABLED
        }
    }

    @SuppressLint("MissingPermission")
    override fun getLocalDeviceName(): String {
        val adapterName = try {
            if (BluetoothPermissionHelper.hasAllPermissions(context, SessionRole.HOST)) {
                bluetoothAdapter?.name
            } else {
                null
            }
        } catch (_: SecurityException) {
            null
        }
        if (!adapterName.isNullOrBlank()) return adapterName
        return Build.MODEL?.takeIf { it.isNotBlank() } ?: "Perangkat Bluetooth"
    }

    @SuppressLint("MissingPermission")
    override fun getBondedDevices(): List<BluetoothDeviceItem> {
        val adapter = bluetoothAdapter ?: return emptyList()
        if (!BluetoothPermissionHelper.hasAllPermissions(context, SessionRole.PARTICIPANT)) {
            return emptyList()
        }
        return try {
            adapter.bondedDevices.orEmpty()
                .map { device ->
                    BluetoothDeviceItem(
                        name = friendlyDeviceName(device),
                        address = device.address,
                        isBonded = true,
                    )
                }
                .sortedBy { it.name.lowercase() }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    override fun startHosting(isGroup: Boolean) {
        val adapter = bluetoothAdapter ?: run {
            _events.tryEmit(BluetoothTransportEvent.Error("Perangkat ini tidak mendukung Bluetooth."))
            return
        }
        if (!BluetoothPermissionHelper.hasAllPermissions(context, SessionRole.HOST)) {
            _events.tryEmit(BluetoothTransportEvent.Error("Izin Bluetooth untuk Pembuat sesi belum diberikan."))
            return
        }

        val generation = resetTransportAndBumpGeneration()
        isGroupHostMode = isGroup
        ensureAdapterStateReceiver()

        connectionJob = scope.launch {
            var localServer: BluetoothServerSocket? = null
            try {
                val serviceName = if (isGroup) GROUP_SERVICE_NAME else SERVICE_NAME
                val serviceUuid = if (isGroup) GROUP_SERVICE_UUID else SERVICE_UUID
                localServer = adapter.listenUsingRfcommWithServiceRecord(serviceName, serviceUuid)
                serverSocket = localServer
                _events.tryEmit(BluetoothTransportEvent.WaitingForPeer)

                if (!isGroup) {
                    val accepted = localServer.accept()
                    closeQuietly(localServer)
                    serverSocket = null

                    if (generation != sessionGeneration.get()) {
                        closeQuietly(accepted)
                        return@launch
                    }

                    activeSocket = accepted
                    val peerName = friendlyDeviceName(accepted.remoteDevice)
                    _events.tryEmit(BluetoothTransportEvent.Connected(peerName))
                    monitorIncomingStream(accepted, generation, DEFAULT_PEER_ID)
                } else {
                    while (generation == sessionGeneration.get()) {
                        val accepted = localServer.accept()
                        if (generation != sessionGeneration.get()) {
                            closeQuietly(accepted)
                            break
                        }
                        if (groupPeers.size >= MAX_GROUP_PARTICIPANTS) {
                            closeQuietly(accepted)
                            continue
                        }
                        val peerId = "peer-${peerCounter.incrementAndGet()}"
                        val peerName = friendlyDeviceName(accepted.remoteDevice)
                        val conn = PeerConnection(id = peerId, name = peerName, socket = accepted)
                        groupPeers[peerId] = conn
                        _events.tryEmit(BluetoothTransportEvent.PeerJoined(peerId = peerId, peerName = peerName))
                        scope.launch {
                            monitorGroupHostPeerStream(conn, generation)
                        }
                    }
                    closeQuietly(localServer)
                    serverSocket = null
                }
            } catch (cancelled: CancellationException) {
                closeQuietly(localServer)
                throw cancelled
            } catch (_: SecurityException) {
                closeQuietly(localServer)
                if (generation == sessionGeneration.get()) {
                    _events.tryEmit(BluetoothTransportEvent.Error("Izin Bluetooth tidak mencukupi untuk menerima koneksi."))
                }
            } catch (_: IOException) {
                closeQuietly(localServer)
                if (generation == sessionGeneration.get()) {
                    _events.tryEmit(
                        BluetoothTransportEvent.Error(
                            "Gagal menunggu koneksi Bluetooth. Pastikan Bluetooth aktif lalu coba lagi."
                        )
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun startDiscovery() {
        val adapter = bluetoothAdapter ?: run {
            _events.tryEmit(BluetoothTransportEvent.Error("Perangkat ini tidak mendukung Bluetooth."))
            return
        }
        if (!BluetoothPermissionHelper.hasAllPermissions(context, SessionRole.PARTICIPANT)) {
            _events.tryEmit(BluetoothTransportEvent.Error("Izin untuk memindai perangkat Bluetooth belum diberikan."))
            return
        }

        ensureAdapterStateReceiver()
        stopDiscoveryInternal()
        discoveredMap.clear()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val device = extractBluetoothDevice(intent) ?: return
                        val address = device.address ?: return
                        val item = try {
                            BluetoothDeviceItem(
                                name = friendlyDeviceName(device),
                                address = address,
                                isBonded = device.bondState == BluetoothDevice.BOND_BONDED,
                            )
                        } catch (_: SecurityException) {
                            return
                        }
                        synchronized(discoveredMap) {
                            discoveredMap[address] = item
                            _events.tryEmit(
                                BluetoothTransportEvent.DiscoveryUpdated(
                                    devices = discoveredMap.values.toList(),
                                    isScanning = true,
                                )
                            )
                        }
                    }

                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                        unregisterDiscoveryReceiver()
                        synchronized(discoveredMap) {
                            _events.tryEmit(
                                BluetoothTransportEvent.DiscoveryUpdated(
                                    devices = discoveredMap.values.toList(),
                                    isScanning = false,
                                )
                            )
                        }
                    }
                }
            }
        }

        discoveryReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)

        try {
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
            val started = adapter.startDiscovery()
            if (started) {
                _events.tryEmit(BluetoothTransportEvent.DiscoveryUpdated(emptyList(), isScanning = true))
            } else {
                unregisterDiscoveryReceiver()
                _events.tryEmit(
                    BluetoothTransportEvent.Error(
                        "Pemindaian Bluetooth tidak dapat dimulai. Pastikan Bluetooth aktif dan izin lokasi/nearby diberikan."
                    )
                )
            }
        } catch (_: SecurityException) {
            unregisterDiscoveryReceiver()
            _events.tryEmit(BluetoothTransportEvent.Error("Izin Bluetooth ditolak untuk memindai perangkat."))
        }
    }

    @SuppressLint("MissingPermission")
    override fun stopDiscovery() {
        stopDiscoveryInternal()
        synchronized(discoveredMap) {
            _events.tryEmit(
                BluetoothTransportEvent.DiscoveryUpdated(
                    devices = discoveredMap.values.toList(),
                    isScanning = false,
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    override fun connectToDevice(device: BluetoothDeviceItem, isGroup: Boolean) {
        val adapter = bluetoothAdapter ?: run {
            _events.tryEmit(BluetoothTransportEvent.Error("Perangkat ini tidak mendukung Bluetooth."))
            return
        }
        if (!BluetoothPermissionHelper.hasAllPermissions(context, SessionRole.PARTICIPANT)) {
            _events.tryEmit(BluetoothTransportEvent.Error("Izin Bluetooth belum lengkap untuk terhubung."))
            return
        }

        stopDiscovery()
        val generation = resetTransportAndBumpGeneration()
        isGroupHostMode = false
        ensureAdapterStateReceiver()
        _events.tryEmit(BluetoothTransportEvent.Connecting(device.name))

        connectionJob = scope.launch {
            var localSocket: BluetoothSocket? = null
            try {
                try {
                    if (adapter.isDiscovering) {
                        adapter.cancelDiscovery()
                    }
                } catch (_: SecurityException) {
                    // Best-effort cancellation before connect.
                }

                val remote = adapter.getRemoteDevice(device.address)
                val targetUuid = if (isGroup) GROUP_SERVICE_UUID else SERVICE_UUID
                localSocket = remote.createRfcommSocketToServiceRecord(targetUuid)
                localSocket.connect()

                if (generation != sessionGeneration.get()) {
                    closeQuietly(localSocket)
                    return@launch
                }

                activeSocket = localSocket
                val peerName = friendlyDeviceName(remote).ifBlank { device.name }
                val peerId = if (isGroup) GroupProtocol.HOST_PEER_ID else DEFAULT_PEER_ID
                _events.tryEmit(BluetoothTransportEvent.Connected(peerName = peerName, peerId = peerId))
                monitorIncomingStream(localSocket, generation, peerId)
            } catch (cancelled: CancellationException) {
                closeQuietly(localSocket)
                throw cancelled
            } catch (_: SecurityException) {
                closeQuietly(localSocket)
                if (generation == sessionGeneration.get()) {
                    _events.tryEmit(BluetoothTransportEvent.Error("Izin Bluetooth ditolak saat mencoba terhubung."))
                }
            } catch (_: IOException) {
                closeQuietly(localSocket)
                if (generation == sessionGeneration.get()) {
                    val modeLabel = if (isGroup) "Buat sesi grup" else "Buat sesi"
                    _events.tryEmit(
                        BluetoothTransportEvent.Error(
                            "Tidak dapat terhubung ke ${device.name}. Pastikan perangkat Host sedang membuka $modeLabel di TempChat dan dalam jarak dekat."
                        )
                    )
                }
            }
        }
    }

    override suspend fun sendFrame(frame: ProtocolFrame): Boolean {
        return if (isGroupHostMode) {
            broadcastFrame(frame, excludePeerId = null)
        } else {
            withContext(ioDispatcher) {
                writeMutex.withLock {
                    val socket = activeSocket ?: return@withLock false
                    if (!socket.isConnected) return@withLock false
                    try {
                        FrameCodec.writeFrame(socket.outputStream, frame)
                        true
                    } catch (_: IOException) {
                        false
                    }
                }
            }
        }
    }

    override suspend fun sendFrameToPeer(peerId: String, frame: ProtocolFrame): Boolean {
        if (!isGroupHostMode) {
            return sendFrame(frame)
        }
        return withContext(ioDispatcher) {
            val peer = groupPeers[peerId] ?: return@withContext false
            peer.writeMutex.withLock {
                if (!peer.socket.isConnected) return@withLock false
                try {
                    FrameCodec.writeFrame(peer.socket.outputStream, frame)
                    true
                } catch (_: IOException) {
                    false
                }
            }
        }
    }

    override suspend fun broadcastFrame(frame: ProtocolFrame, excludePeerId: String?): Boolean {
        if (!isGroupHostMode) {
            return sendFrame(frame)
        }
        return withContext(ioDispatcher) {
            val targets = groupPeers.values.filter { it.id != excludePeerId }
            if (targets.isEmpty()) return@withContext false
            var anySuccess = false
            for (peer in targets) {
                val sent = peer.writeMutex.withLock {
                    if (!peer.socket.isConnected) {
                        false
                    } else {
                        try {
                            FrameCodec.writeFrame(peer.socket.outputStream, frame)
                            true
                        } catch (_: IOException) {
                            false
                        }
                    }
                }
                if (sent) {
                    anySuccess = true
                }
            }
            anySuccess
        }
    }

    override suspend fun sendGroupLeaveAndClose() {
        withContext(ioDispatcher) {
            writeMutex.withLock {
                val socket = activeSocket
                if (socket != null && socket.isConnected) {
                    try {
                        FrameCodec.writeFrame(socket.outputStream, GroupProtocol.encodeGroupLeave())
                    } catch (_: IOException) {
                        // Host may already be disconnected; continue closing cleanly.
                    }
                }
            }
            closeSession()
        }
    }

    override suspend fun sendSessionEndAndClose() {
        withContext(ioDispatcher) {
            if (isGroupHostMode) {
                for (peer in groupPeers.values.toList()) {
                    peer.writeMutex.withLock {
                        if (peer.socket.isConnected) {
                            try {
                                FrameCodec.writeFrame(peer.socket.outputStream, ProtocolFrame.sessionEnd())
                            } catch (_: IOException) {
                                // Peer may already be disconnected.
                            }
                        }
                    }
                }
            } else {
                writeMutex.withLock {
                    val socket = activeSocket
                    if (socket != null && socket.isConnected) {
                        try {
                            FrameCodec.writeFrame(socket.outputStream, ProtocolFrame.sessionEnd())
                        } catch (_: IOException) {
                            // Peer may already be disconnected; continue closing cleanly.
                        }
                    }
                }
            }
            closeSession()
        }
    }

    override fun closeSession() {
        stopDiscoveryInternal()
        resetTransportAndBumpGeneration()
        unregisterAdapterStateReceiver()
    }

    private fun monitorIncomingStream(socket: BluetoothSocket, generation: Long, peerId: String) {
        var peerEndedGracefully = false
        var disconnectReason: String? = null
        try {
            val bufferedInput = BufferedInputStream(socket.inputStream, STREAM_BUFFER_BYTES)
            while (generation == sessionGeneration.get()) {
                val frame = FrameCodec.readFrame(bufferedInput) ?: break
                when (frame.type) {
                    PacketType.SESSION_END -> {
                        peerEndedGracefully = true
                        sessionGeneration.incrementAndGet()
                        _events.tryEmit(BluetoothTransportEvent.PeerEndedSession)
                        break
                    }

                    PacketType.HEARTBEAT -> Unit
                    else -> _events.tryEmit(BluetoothTransportEvent.FrameReceived(frame = frame, peerId = peerId))
                }
            }
        } catch (_: ProtocolFormatException) {
            disconnectReason = "Data sesi tidak sesuai protokol sehingga koneksi dihentikan."
        } catch (_: IOException) {
            // Stream closed or connection dropped.
        } finally {
            closeQuietly(socket)
            if (activeSocket === socket) {
                activeSocket = null
            }
            if (!peerEndedGracefully && generation == sessionGeneration.get()) {
                _events.tryEmit(BluetoothTransportEvent.Disconnected(reason = disconnectReason))
            }
        }
    }

    private fun monitorGroupHostPeerStream(conn: PeerConnection, generation: Long) {
        var leftGracefully = false
        var disconnectReason: String? = null
        try {
            val bufferedInput = BufferedInputStream(conn.socket.inputStream, STREAM_BUFFER_BYTES)
            while (generation == sessionGeneration.get()) {
                val frame = FrameCodec.readFrame(bufferedInput) ?: break
                when (frame.type) {
                    PacketType.GROUP_LEAVE,
                    PacketType.SESSION_END -> {
                        leftGracefully = true
                        break
                    }

                    PacketType.HEARTBEAT -> Unit
                    else -> _events.tryEmit(
                        BluetoothTransportEvent.FrameReceived(frame = frame, peerId = conn.id)
                    )
                }
            }
        } catch (_: ProtocolFormatException) {
            disconnectReason = "${conn.name} mengirim data tidak sesuai protokol."
        } catch (_: IOException) {
            // Peer socket closed or dropped.
        } finally {
            closeQuietly(conn.socket)
            groupPeers.remove(conn.id, conn)
            if (generation == sessionGeneration.get()) {
                _events.tryEmit(
                    BluetoothTransportEvent.PeerLeft(
                        peerId = conn.id,
                        peerName = conn.name,
                        reason = if (leftGracefully) null else disconnectReason,
                    )
                )
            }
        }
    }

    private fun resetTransportAndBumpGeneration(): Long {
        val nextGen = sessionGeneration.incrementAndGet()
        isGroupHostMode = false
        connectionJob?.cancel()
        connectionJob = null
        closeQuietly(serverSocket)
        serverSocket = null
        closeQuietly(activeSocket)
        activeSocket = null
        val peers = groupPeers.values.toList()
        groupPeers.clear()
        for (peer in peers) {
            closeQuietly(peer.socket)
        }
        return nextGen
    }

    @SuppressLint("MissingPermission")
    private fun stopDiscoveryInternal() {
        unregisterDiscoveryReceiver()
        val adapter = bluetoothAdapter ?: return
        try {
            if (BluetoothPermissionHelper.hasAllPermissions(context, SessionRole.PARTICIPANT) &&
                adapter.isDiscovering
            ) {
                adapter.cancelDiscovery()
            }
        } catch (_: SecurityException) {
            // Ignore if permission was revoked while stopping discovery.
        }
    }

    private fun unregisterDiscoveryReceiver() {
        val receiver = discoveryReceiver ?: return
        discoveryReceiver = null
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        }
    }

    private fun ensureAdapterStateReceiver() {
        if (adapterStateReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                    resetTransportAndBumpGeneration()
                    stopDiscoveryInternal()
                    _events.tryEmit(BluetoothTransportEvent.BluetoothTurnedOff)
                }
            }
        }
        adapterStateReceiver = receiver
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    private fun unregisterAdapterStateReceiver() {
        val receiver = adapterStateReceiver ?: return
        adapterStateReceiver = null
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        }
    }

    @SuppressLint("MissingPermission")
    private fun friendlyDeviceName(device: BluetoothDevice): String {
        val rawName = try {
            device.name
        } catch (_: SecurityException) {
            null
        }
        if (!rawName.isNullOrBlank()) return rawName
        val suffix = device.address?.takeLast(5).orEmpty()
        return if (suffix.isNotBlank()) "Perangkat ($suffix)" else "Perangkat Bluetooth"
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    private fun closeQuietly(socket: BluetoothServerSocket?) {
        try {
            socket?.close()
        } catch (_: IOException) {
            // Safe close.
        }
    }

    private fun closeQuietly(socket: BluetoothSocket?) {
        try {
            socket?.close()
        } catch (_: IOException) {
            // Safe close.
        }
    }

    companion object {
        private const val SERVICE_NAME = "TempChatRFCOMM"
        private const val GROUP_SERVICE_NAME = "TempChatGroupRFCOMM"
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private val SERVICE_UUID: UUID = UUID.fromString("7d4c2a10-8f3b-4c5e-9a1d-2e6b8c4f1001")
        private val GROUP_SERVICE_UUID: UUID = UUID.fromString("7d4c2a10-8f3b-4c5e-9a1d-2e6b8c4f1002")
    }
}
