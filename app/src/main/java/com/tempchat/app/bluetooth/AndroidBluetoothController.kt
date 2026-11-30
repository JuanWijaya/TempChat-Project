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
import com.tempchat.app.protocol.PacketType
import com.tempchat.app.protocol.ProtocolFormatException
import com.tempchat.app.protocol.ProtocolFrame
import com.tempchat.app.session.SessionRole
import java.io.BufferedInputStream
import java.io.IOException
import java.util.UUID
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
 * Isolated Bluetooth Classic RFCOMM implementation.
 * All socket and framing operations run off the UI thread and never log sensitive device addresses.
 */
class AndroidBluetoothController(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BluetoothController {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val _events = MutableSharedFlow<BluetoothTransportEvent>(extraBufferCapacity = 64)
    override val events: Flow<BluetoothTransportEvent> = _events.asSharedFlow()

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    }

    private val sessionGeneration = AtomicLong(0L)
    private val writeMutex = Mutex()
    private val discoveredMap = LinkedHashMap<String, BluetoothDeviceItem>()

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
    override fun startHosting() {
        val adapter = bluetoothAdapter ?: run {
            _events.tryEmit(BluetoothTransportEvent.Error("Perangkat ini tidak mendukung Bluetooth."))
            return
        }
        if (!BluetoothPermissionHelper.hasAllPermissions(context, SessionRole.HOST)) {
            _events.tryEmit(BluetoothTransportEvent.Error("Izin Bluetooth untuk Pembuat sesi belum diberikan."))
            return
        }

        val generation = resetTransportAndBumpGeneration()
        ensureAdapterStateReceiver()

        connectionJob = scope.launch {
            var localServer: BluetoothServerSocket? = null
            try {
                localServer = adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
                serverSocket = localServer
                _events.tryEmit(BluetoothTransportEvent.WaitingForPeer)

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
                monitorIncomingStream(accepted, generation)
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
    override fun connectToDevice(device: BluetoothDeviceItem) {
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
                localSocket = remote.createRfcommSocketToServiceRecord(SERVICE_UUID)
                localSocket.connect()

                if (generation != sessionGeneration.get()) {
                    closeQuietly(localSocket)
                    return@launch
                }

                activeSocket = localSocket
                val peerName = friendlyDeviceName(remote).ifBlank { device.name }
                _events.tryEmit(BluetoothTransportEvent.Connected(peerName))
                monitorIncomingStream(localSocket, generation)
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
                    _events.tryEmit(
                        BluetoothTransportEvent.Error(
                            "Tidak dapat terhubung ke ${device.name}. Pastikan perangkat lawan sedang membuka Buat sesi di TempChat dan dalam jarak dekat."
                        )
                    )
                }
            }
        }
    }

    override suspend fun sendFrame(frame: ProtocolFrame): Boolean {
        return withContext(ioDispatcher) {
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

    override suspend fun sendSessionEndAndClose() {
        withContext(ioDispatcher) {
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
            closeSession()
        }
    }

    override fun closeSession() {
        stopDiscoveryInternal()
        resetTransportAndBumpGeneration()
        unregisterAdapterStateReceiver()
    }

    private fun monitorIncomingStream(socket: BluetoothSocket, generation: Long) {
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
                    else -> _events.tryEmit(BluetoothTransportEvent.FrameReceived(frame))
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

    private fun resetTransportAndBumpGeneration(): Long {
        val nextGen = sessionGeneration.incrementAndGet()
        connectionJob?.cancel()
        connectionJob = null
        closeQuietly(serverSocket)
        serverSocket = null
        closeQuietly(activeSocket)
        activeSocket = null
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
        private const val STREAM_BUFFER_BYTES = 16 * 1024
        private val SERVICE_UUID: UUID = UUID.fromString("7d4c2a10-8f3b-4c5e-9a1d-2e6b8c4f1001")
    }
}
