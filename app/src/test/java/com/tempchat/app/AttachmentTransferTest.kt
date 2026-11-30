package com.tempchat.app

import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothController
import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.bluetooth.BluetoothTransportEvent
import com.tempchat.app.media.VoiceNoteRecorder
import com.tempchat.app.protocol.AttachmentKind
import com.tempchat.app.protocol.AttachmentMetadata
import com.tempchat.app.protocol.AttachmentProtocol
import com.tempchat.app.protocol.PacketType
import com.tempchat.app.protocol.ProtocolFrame
import com.tempchat.app.protocol.TransferChunk
import com.tempchat.app.session.AttachmentMessageItem
import com.tempchat.app.session.AttachmentTransferStatus
import com.tempchat.app.session.ExportStatus
import com.tempchat.app.session.SessionManager
import com.tempchat.app.session.SessionRole
import com.tempchat.app.storage.TempStorageManager
import com.tempchat.app.transfer.AttachmentFileHelper
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentTransferTest {

    @Test
    fun attachmentProtocolRoundTripsOfferDecisionAndChunk() {
        val meta = AttachmentMetadata(
            id = "att-1",
            fileName = "catatan.pdf",
            mimeType = "application/pdf",
            sizeBytes = 40_000L,
            kind = AttachmentKind.VOICE_NOTE,
            durationMillis = 12_345L,
        )
        val offerFrame = AttachmentProtocol.encodeOffer(meta)
        assertEquals(meta, AttachmentProtocol.decodeOffer(offerFrame.payload))

        val acceptFrame = AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_ACCEPT, "att-1")
        assertEquals("att-1", AttachmentProtocol.decodeAttachmentId(acceptFrame.payload))

        val chunk = TransferChunk("att-1", 3, byteArrayOf(1, 2, 3, 4))
        val chunkFrame = AttachmentProtocol.encodeChunk(chunk)
        assertEquals(chunk, AttachmentProtocol.decodeChunk(chunkFrame.payload))
    }

    @Test
    fun outgoingAttachmentWaitsForAcceptThenStreamsInChunks() {
        val sandbox = Files.createTempDirectory("tempchat_out_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = RecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.HOST, hasRequiredPermissions = true)
            controller.emit(BluetoothTransportEvent.Connected("Peer Phone"))

            val payloadBytes = ByteArray(40 * 1024) { index -> (index % 251).toByte() }
            val meta = AttachmentMetadata(
                id = "att-out-1",
                fileName = "laporan.bin",
                mimeType = "application/octet-stream",
                sizeBytes = payloadBytes.size.toLong(),
                kind = AttachmentKind.FILE,
            )

            manager.sendAttachment(meta) { tempFile ->
                tempFile.writeBytes(payloadBytes)
            }

            // Before receiver accepts, only ATTACHMENT_OFFER is sent and no chunk frames exist.
            assertEquals(listOf(PacketType.ATTACHMENT_OFFER), controller.sentFrames.map { it.type })
            val waitingItem = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.WAITING_ACCEPT, waitingItem.transferStatus)

            // Receiver accepts -> chunks + TRANSFER_COMPLETE are streamed.
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_ACCEPT, "att-out-1")
                )
            )

            val completedItem = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.COMPLETED, completedItem.transferStatus)
            assertEquals(payloadBytes.size.toLong(), completedItem.bytesTransferred)
            assertTrue(controller.sentFrames.count { it.type == PacketType.TRANSFER_CHUNK } == 3)
            assertEquals(PacketType.TRANSFER_COMPLETE, controller.sentFrames.last().type)
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun incomingAttachmentAssemblesChunksIntoTempFileAfterAcceptAndCleansOnCancel() {
        val sandbox = Files.createTempDirectory("tempchat_in_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = RecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.PARTICIPANT, hasRequiredPermissions = true)
            controller.emit(BluetoothTransportEvent.Connected("Host Phone"))

            val expectedData = ByteArray(20_000) { (it % 199).toByte() }
            val meta = AttachmentMetadata(
                id = "att-in-1",
                fileName = "dokumen.txt",
                mimeType = "text/plain",
                sizeBytes = expectedData.size.toLong(),
                kind = AttachmentKind.FILE,
            )

            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeOffer(meta)))
            val offeredItem = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.READY_TO_DOWNLOAD, offeredItem.transferStatus)

            manager.downloadAttachment("att-in-1")
            assertEquals(PacketType.ATTACHMENT_ACCEPT, controller.sentFrames.last().type)

            val chunk0 = expectedData.copyOfRange(0, 16_384)
            val chunk1 = expectedData.copyOfRange(16_384, expectedData.size)
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeChunk(TransferChunk("att-in-1", 0, chunk0))
                )
            )
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeChunk(TransferChunk("att-in-1", 1, chunk1))
                )
            )
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_COMPLETE, "att-in-1")
                )
            )

            val doneItem = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.COMPLETED, doneItem.transferStatus)
            assertNotNull(doneItem.localTempFilePath)
            assertArrayEquals(expectedData, File(doneItem.localTempFilePath!!).readBytes())

            // Cancelling a separate incoming transfer deletes partial temp file.
            val meta2 = meta.copy(id = "att-in-2", sizeBytes = 5_000L)
            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeOffer(meta2)))
            manager.downloadAttachment("att-in-2")
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeChunk(TransferChunk("att-in-2", 0, ByteArray(1_000)))
                )
            )
            manager.cancelAttachmentTransfer("att-in-2")

            val cancelledItem = manager.uiState.value.timelineItems.last() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.CANCELLED, cancelledItem.transferStatus)
            assertEquals(PacketType.TRANSFER_CANCEL, controller.sentFrames.last().type)
            val leftoverPartial = storage.sessionFilesRoot().listFiles()?.any { it.name.contains("att-in-2") } == true
            assertFalse(leftoverPartial)
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun zeroByteAttachmentIsRejectedLocallyWithoutSendingOffer() {
        val sandbox = Files.createTempDirectory("tempchat_zero_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = RecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.HOST, hasRequiredPermissions = true)
            controller.emit(BluetoothTransportEvent.Connected("Peer"))

            val zeroMeta = AttachmentMetadata(
                id = "att-zero",
                fileName = "kosong.txt",
                mimeType = "text/plain",
                sizeBytes = 0L,
                kind = AttachmentKind.FILE,
            )
            manager.sendAttachment(zeroMeta) {}

            assertTrue(controller.sentFrames.isEmpty())
            assertTrue(manager.uiState.value.timelineItems.isEmpty())
            assertNotNull(manager.uiState.value.statusMessage)
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun voiceNotePreservesDurationMetadataAndCleansUpOnSessionEnd() {
        val sandbox = Files.createTempDirectory("tempchat_vn_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = RecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.PARTICIPANT, hasRequiredPermissions = true)
            controller.emit(BluetoothTransportEvent.Connected("Host Phone"))

            val audioBytes = ByteArray(1_024) { 7 }
            val vnMeta = AttachmentMetadata(
                id = "vn-1",
                fileName = "voice_note.m4a",
                mimeType = "audio/mp4",
                sizeBytes = audioBytes.size.toLong(),
                kind = AttachmentKind.VOICE_NOTE,
                durationMillis = 65_000L,
            )

            assertEquals("00:00", VoiceNoteRecorder.formatDuration(0L))
            assertEquals("01:05", VoiceNoteRecorder.formatDuration(65_000L))

            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeOffer(vnMeta)))
            // Model 1 auto-transfers voice notes into temp storage without requiring manual accept.
            assertEquals(PacketType.ATTACHMENT_ACCEPT, controller.sentFrames.last().type)
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeChunk(TransferChunk("vn-1", 0, audioBytes))
                )
            )
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_COMPLETE, "vn-1")
                )
            )

            val receivedVn = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.COMPLETED, receivedVn.transferStatus)
            assertEquals(65_000L, receivedVn.metadata.durationMillis)
            val savedPath = receivedVn.localTempFilePath
            assertNotNull(savedPath)
            assertTrue(File(savedPath!!).exists())

            manager.endSession()
            assertFalse(File(savedPath).exists())
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun photoAttachmentStreamsAfterAcceptAndDeletesOnDisconnect() {
        val sandbox = Files.createTempDirectory("tempchat_photo_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = RecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.HOST, hasRequiredPermissions = true)
            controller.emit(BluetoothTransportEvent.Connected("Peer Phone"))

            val jpegHeaderBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
            val photoBytes = ByteArray(18_000) { idx ->
                if (idx < jpegHeaderBytes.size) jpegHeaderBytes[idx] else (idx % 127).toByte()
            }
            val photoMeta = AttachmentMetadata(
                id = "photo-1",
                fileName = "foto_uji.jpg",
                mimeType = "image/jpeg",
                sizeBytes = photoBytes.size.toLong(),
                kind = AttachmentKind.PHOTO,
            )

            manager.sendAttachment(photoMeta) { dest -> dest.writeBytes(photoBytes) }
            val waiting = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(AttachmentKind.PHOTO, waiting.metadata.kind)
            assertEquals(AttachmentTransferStatus.WAITING_ACCEPT, waiting.transferStatus)

            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_ACCEPT, "photo-1")
                )
            )
            val completed = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.COMPLETED, completed.transferStatus)
            val stagedPath = completed.localTempFilePath
            assertNotNull(stagedPath)
            assertTrue(File(stagedPath!!).exists())

            controller.emit(BluetoothTransportEvent.Disconnected(reason = null))
            assertFalse(File(stagedPath).exists())
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun exportedAttachmentSurvivesSessionEndWhileTempFileIsDeleted() {
        val sandbox = Files.createTempDirectory("tempchat_export_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val externalExportDir = File(sandbox, "user_downloads").apply { mkdirs() }
            val exportedCopy = File(externalExportDir, "saved_photo.jpg")
            val controller = RecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.PARTICIPANT, hasRequiredPermissions = true)
            controller.emit(BluetoothTransportEvent.Connected("Host"))

            val content = ByteArray(4_096) { idx -> (idx % 97).toByte() }
            val meta = AttachmentMetadata(
                id = "exp-1",
                fileName = "saved_photo.jpg",
                mimeType = "image/jpeg",
                sizeBytes = content.size.toLong(),
                kind = AttachmentKind.PHOTO,
            )

            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeOffer(meta)))
            // Model 1 auto-transfers lightweight photos (<= 2 MB) into temp storage.
            assertEquals(PacketType.ATTACHMENT_ACCEPT, controller.sentFrames.last().type)
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeChunk(TransferChunk("exp-1", 0, content))
                )
            )
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_COMPLETE, "exp-1")
                )
            )

            val received = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            val tempFilePath = received.localTempFilePath!!
            assertTrue(File(tempFilePath).exists())

            manager.exportAttachment("exp-1") { sourceFile ->
                FileOutputStream(exportedCopy).use { out ->
                    AttachmentFileHelper.exportTempFileToStream(sourceFile, out)
                }
            }

            val savedItem = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(ExportStatus.SAVED, savedItem.exportStatus)
            assertTrue(exportedCopy.exists())
            assertArrayEquals(content, exportedCopy.readBytes())

            manager.endSession()
            assertFalse(File(tempFilePath).exists())
            assertTrue(exportedCopy.exists())
            assertArrayEquals(content, exportedCopy.readBytes())
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun multipleOffersCanBeSentWithoutWaitingAndMutualOffersDoNotDeadlock() {
        val sandbox = Files.createTempDirectory("tempchat_multi_offer_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = RecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.HOST, hasRequiredPermissions = true)
            controller.emit(BluetoothTransportEvent.Connected("Peer"))

            val bytes1 = ByteArray(1_024) { 1 }
            val bytes2 = ByteArray(2_048) { 2 }
            val offer1 = AttachmentMetadata("m-1", "satu.txt", "text/plain", bytes1.size.toLong(), AttachmentKind.FILE)
            val offer2 = AttachmentMetadata("m-2", "dua.jpg", "image/jpeg", bytes2.size.toLong(), AttachmentKind.PHOTO)

            // Send second offer even though first offer is still WAITING_ACCEPT.
            manager.sendAttachment(offer1) { it.writeBytes(bytes1) }
            manager.sendAttachment(offer2) { it.writeBytes(bytes2) }

            val items = manager.uiState.value.timelineItems.filterIsInstance<AttachmentMessageItem>()
            assertEquals(2, items.size)
            assertTrue(items.all { it.transferStatus == AttachmentTransferStatus.WAITING_ACCEPT })
            assertEquals(listOf(PacketType.ATTACHMENT_OFFER, PacketType.ATTACHMENT_OFFER), controller.sentFrames.map { it.type })

            // Having pending WAITING_ACCEPT outgoing offers must NOT block downloading an incoming offer.
            val peerOffer = AttachmentMetadata("p-1", "balasan.txt", "text/plain", 512L, AttachmentKind.FILE)
            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeOffer(peerOffer)))
            manager.downloadAttachment("p-1")
            assertEquals(PacketType.ATTACHMENT_ACCEPT, controller.sentFrames.last().type)

            // Receiver accepts both outgoing offers -> both complete cleanly.
            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_ACCEPT, "m-2")))
            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_ACCEPT, "m-1")))

            val updated = manager.uiState.value.timelineItems.filterIsInstance<AttachmentMessageItem>()
            assertEquals(AttachmentTransferStatus.COMPLETED, updated.first { it.id == "m-1" }.transferStatus)
            assertEquals(AttachmentTransferStatus.COMPLETED, updated.first { it.id == "m-2" }.transferStatus)
        } finally {
            sandbox.deleteRecursively()
        }
    }

    private class RecordingBluetoothController : BluetoothController {
        private val _events = MutableSharedFlow<BluetoothTransportEvent>(extraBufferCapacity = 32)
        override val events: Flow<BluetoothTransportEvent> = _events
        val sentFrames = mutableListOf<ProtocolFrame>()

        fun emit(event: BluetoothTransportEvent) {
            _events.tryEmit(event)
        }

        override fun checkAvailability(): BluetoothAvailability = BluetoothAvailability.READY
        override fun getBondedDevices(): List<BluetoothDeviceItem> = emptyList()
        override fun startHosting(isGroup: Boolean) = Unit
        override fun startDiscovery() = Unit
        override fun stopDiscovery() = Unit
        override fun connectToDevice(device: BluetoothDeviceItem, isGroup: Boolean) = Unit
        override suspend fun sendFrame(frame: ProtocolFrame): Boolean {
            sentFrames += frame
            return true
        }

        override suspend fun sendSessionEndAndClose() = Unit
        override fun closeSession() = Unit
    }
}
