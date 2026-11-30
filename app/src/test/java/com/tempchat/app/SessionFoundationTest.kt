package com.tempchat.app

import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothController
import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.bluetooth.BluetoothTransportEvent
import com.tempchat.app.protocol.ProtocolFrame
import com.tempchat.app.session.CleanupStatus
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.SessionManager
import com.tempchat.app.storage.CleanupResult
import com.tempchat.app.storage.InMemorySessionRecoveryTracker
import com.tempchat.app.storage.TempStorageCleaner
import com.tempchat.app.storage.TempStorageManager
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionFoundationTest {

    @Test
    fun tempStorageManagerRemovesOnlyTempSessionDirectories() {
        val sandbox = Files.createTempDirectory("tempchat_test").toFile()
        try {
            val filesDir = File(sandbox, "files").apply { mkdirs() }
            val cacheDir = File(sandbox, "cache").apply { mkdirs() }
            val exportedFile = File(filesDir, "user_unrelated.txt").apply { writeText("keep") }

            val manager = TempStorageManager(privateFilesDir = filesDir, privateCacheDir = cacheDir)
            manager.sessionFilesRoot().mkdirs()
            manager.sessionCacheRoot().mkdirs()
            val tempMsgFile = File(manager.sessionFilesRoot(), "vn_1.m4a").apply { writeText("temp") }
            val tempChunkFile = File(manager.sessionCacheRoot(), "chunk_0.bin").apply { writeText("chunk") }

            val result = manager.cleanupSessionData()

            assertEquals(CleanupResult.Success, result)
            assertFalse(tempMsgFile.exists())
            assertFalse(tempChunkFile.exists())
            assertTrue(exportedFile.exists())
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun sessionManagerRecordsPartialCleanupFailureHonestly() {
        val failingCleaner = object : TempStorageCleaner {
            override fun cleanupSessionData(): CleanupResult = CleanupResult.PartialFailure(failedCount = 2)
            override fun createTempAttachmentFile(attachmentId: String, fileName: String, directionPrefix: String): File =
                File.createTempFile("unused", ".tmp")
            override fun deleteTempFile(path: String?) = Unit
        }
        val sessionManager = SessionManager(
            storageCleaner = failingCleaner,
            bluetoothController = NoOpBluetoothController(),
            ioDispatcher = Dispatchers.Unconfined,
        )

        sessionManager.runStartupCleanup()

        val state = sessionManager.uiState.value
        assertEquals(CleanupStatus.FAILED, state.cleanupStatus)
        assertEquals(2, state.failedCleanupCount)
        assertEquals(ConnectionStatus.IDLE, state.connectionStatus)
    }

    @Test
    fun startupCleanupFlagsInterruptedPreviousSessionAndCleansLeftoverFiles() {
        val sandbox = Files.createTempDirectory("tempchat_recovery_test").toFile()
        try {
            val filesDir = File(sandbox, "files").apply { mkdirs() }
            val cacheDir = File(sandbox, "cache").apply { mkdirs() }
            val storage = TempStorageManager(filesDir, cacheDir)
            val tracker = InMemorySessionRecoveryTracker().apply { markSessionActive() }
            val leftover = storage.createTempAttachmentFile("leftover", "msg.jpg", "in").apply {
                writeText("leftover")
            }

            val manager = SessionManager(
                storageCleaner = storage,
                bluetoothController = NoOpBluetoothController(),
                ioDispatcher = Dispatchers.Unconfined,
                recoveryTracker = tracker,
            )

            manager.runStartupCleanup()

            assertFalse(leftover.exists())
            assertEquals(CleanupStatus.CLEAN, manager.uiState.value.cleanupStatus)
            assertEquals(ConnectionStatus.IDLE, manager.uiState.value.connectionStatus)
            assertTrue(manager.uiState.value.previousSessionEndedNotice)

            manager.dismissPreviousSessionNotice()
            assertFalse(manager.uiState.value.previousSessionEndedNotice)
        } finally {
            sandbox.deleteRecursively()
        }
    }

    private class NoOpBluetoothController : BluetoothController {
        override val events: Flow<BluetoothTransportEvent> = MutableSharedFlow()
        override fun checkAvailability(): BluetoothAvailability = BluetoothAvailability.READY
        override fun getBondedDevices(): List<BluetoothDeviceItem> = emptyList()
        override fun startHosting(isGroup: Boolean) = Unit
        override fun startDiscovery() = Unit
        override fun stopDiscovery() = Unit
        override fun connectToDevice(device: BluetoothDeviceItem, isGroup: Boolean) = Unit
        override suspend fun sendFrame(frame: ProtocolFrame): Boolean = true
        override suspend fun sendSessionEndAndClose() = Unit
        override fun closeSession() = Unit
    }
}
