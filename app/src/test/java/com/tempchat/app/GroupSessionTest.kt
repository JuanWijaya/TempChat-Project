package com.tempchat.app

import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothController
import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.bluetooth.BluetoothTransportEvent
import com.tempchat.app.protocol.AttachmentKind
import com.tempchat.app.protocol.AttachmentMetadata
import com.tempchat.app.protocol.AttachmentProtocol
import com.tempchat.app.protocol.GroupAttachmentOfferPayload
import com.tempchat.app.protocol.GroupMemberInfo
import com.tempchat.app.protocol.GroupProtocol
import com.tempchat.app.protocol.GroupTextPayload
import com.tempchat.app.protocol.GroupWelcomePayload
import com.tempchat.app.protocol.PacketType
import com.tempchat.app.protocol.ProtocolFrame
import com.tempchat.app.protocol.TransferChunk
import com.tempchat.app.session.AttachmentMessageItem
import com.tempchat.app.session.AttachmentTransferStatus
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.MessageSender
import com.tempchat.app.session.SessionManager
import com.tempchat.app.session.SessionMode
import com.tempchat.app.session.SessionRole
import com.tempchat.app.session.TextMessageItem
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

class GroupSessionTest {

    @Test
    fun groupProtocolRoundTripsAllGroupFrames() {
        val hello = GroupProtocol.encodeJoinHello("Budi")
        assertEquals("Budi", GroupProtocol.decodeJoinHello(hello.payload))

        val members = listOf(
            GroupMemberInfo("host", "Host Phone", isHost = true),
            GroupMemberInfo("peer-1", "Budi", isHost = false),
        )
        val welcome = GroupWelcomePayload(assignedPeerId = "peer-1", hostName = "Host Phone", members = members)
        val decodedWelcome = GroupProtocol.decodeWelcome(GroupProtocol.encodeWelcome(welcome).payload)
        assertEquals(welcome, decodedWelcome)

        val decodedList = GroupProtocol.decodeMemberList(GroupProtocol.encodeMemberList(members).payload)
        assertEquals(members, decodedList)

        val groupText = GroupTextPayload("msg-1", "peer-1", "Budi", "Halo grup!", 1234567L)
        val decodedText = GroupProtocol.decodeGroupText(GroupProtocol.encodeGroupText(groupText).payload)
        assertEquals(groupText, decodedText)

        val meta = AttachmentMetadata("att-g-1", "foto.jpg", "image/jpeg", 1024L, AttachmentKind.PHOTO)
        val offer = GroupAttachmentOfferPayload("peer-1", "Budi", meta)
        val decodedOffer = GroupProtocol.decodeGroupAttachmentOffer(GroupProtocol.encodeGroupAttachmentOffer(offer).payload)
        assertEquals(offer, decodedOffer)
    }

    @Test
    fun groupHostRelaysTextAndTracksJoiningAndLeavingParticipants() {
        val sandbox = Files.createTempDirectory("tempchat_group_host_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = GroupRecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(
                role = SessionRole.HOST,
                hasRequiredPermissions = true,
                mode = SessionMode.GROUP,
                displayName = "HostDevice",
            )
            assertTrue(controller.hostingAsGroup)
            assertEquals(ConnectionStatus.WAITING, manager.uiState.value.connectionStatus)
            assertFalse(manager.uiState.value.canEnterGroupRoom)

            // Peer 1 joins & sends GROUP_JOIN_HELLO
            controller.emit(BluetoothTransportEvent.PeerJoined("peer-1", "RawPhone1"))
            controller.emit(BluetoothTransportEvent.FrameReceived(GroupProtocol.encodeJoinHello("Ani"), "peer-1"))
            assertTrue(manager.uiState.value.canEnterGroupRoom)
            assertTrue(manager.uiState.value.groupMembers.any { it.id == "peer-1" && it.name == "Ani" })
            assertEquals(PacketType.GROUP_WELCOME, controller.sentToPeers.first { it.first == "peer-1" }.second.type)

            // Host enters group chat room
            manager.enterGroupRoomAsHost()
            assertEquals(ConnectionStatus.CONNECTED, manager.uiState.value.connectionStatus)

            // Peer 2 joins while host is already in chat room
            controller.emit(BluetoothTransportEvent.PeerJoined("peer-2", "RawPhone2"))
            controller.emit(BluetoothTransportEvent.FrameReceived(GroupProtocol.encodeJoinHello("Budi"), "peer-2"))
            assertEquals(3, manager.uiState.value.groupMembers.size)

            // Ani sends text -> Host displays with senderName="Ani" & relays to peer-2 only
            val incomingFromAni = GroupTextPayload("t-1", "peer-1", "Ani", "Halo semua!", 1000L)
            controller.emit(BluetoothTransportEvent.FrameReceived(GroupProtocol.encodeGroupText(incomingFromAni), "peer-1"))
            val chatMsg = manager.uiState.value.timelineItems.filterIsInstance<TextMessageItem>().single()
            assertEquals(MessageSender.PEER, chatMsg.sender)
            assertEquals("Ani", chatMsg.senderName)
            assertEquals(1, controller.broadcasts.count { it.first.type == PacketType.GROUP_TEXT && it.second == "peer-1" })

            // Budi leaves -> Group stays CONNECTED with 2 remaining members
            controller.emit(BluetoothTransportEvent.PeerLeft("peer-2", "Budi", reason = null))
            assertEquals(ConnectionStatus.CONNECTED, manager.uiState.value.connectionStatus)
            assertEquals(2, manager.uiState.value.groupMembers.size)
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun groupHostCachesParticipantUploadAndServesDownloadRequests() {
        val sandbox = Files.createTempDirectory("tempchat_group_relay_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = GroupRecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(
                role = SessionRole.HOST,
                hasRequiredPermissions = true,
                mode = SessionMode.GROUP,
                displayName = "HostDevice",
            )
            controller.emit(BluetoothTransportEvent.PeerJoined("peer-1", "Ani"))
            controller.emit(BluetoothTransportEvent.FrameReceived(GroupProtocol.encodeJoinHello("Ani"), "peer-1"))
            controller.emit(BluetoothTransportEvent.PeerJoined("peer-2", "Budi"))
            controller.emit(BluetoothTransportEvent.FrameReceived(GroupProtocol.encodeJoinHello("Budi"), "peer-2"))
            manager.enterGroupRoomAsHost()

            // Ani offers a PDF (large/document) -> Host pulls it from Ani first, then broadcasts offer to Budi
            val pdfBytes = ByteArray(20_000) { (it % 113).toByte() }
            val pdfMeta = AttachmentMetadata("doc-g-1", "materi.pdf", "application/pdf", pdfBytes.size.toLong(), AttachmentKind.FILE)
            val aniOffer = GroupAttachmentOfferPayload("peer-1", "Ani", pdfMeta)
            controller.emit(
                BluetoothTransportEvent.FrameReceived(GroupProtocol.encodeGroupAttachmentOffer(aniOffer), "peer-1")
            )

            // Host must request chunks directly from peer-1
            assertTrue(controller.sentToPeers.any { it.first == "peer-1" && it.second.type == PacketType.ATTACHMENT_ACCEPT })

            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeChunk(TransferChunk("doc-g-1", 0, pdfBytes.copyOfRange(0, 16_384))),
                    "peer-1",
                )
            )
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeChunk(TransferChunk("doc-g-1", 1, pdfBytes.copyOfRange(16_384, pdfBytes.size))),
                    "peer-1",
                )
            )
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeDecision(PacketType.TRANSFER_COMPLETE, "doc-g-1"),
                    "peer-1",
                )
            )

            val hostItem = manager.uiState.value.timelineItems.filterIsInstance<AttachmentMessageItem>().single()
            assertEquals(AttachmentTransferStatus.COMPLETED, hostItem.transferStatus)
            assertEquals("Ani", hostItem.senderName)
            assertTrue(
                controller.broadcasts.any {
                    it.first.type == PacketType.GROUP_ATTACHMENT_OFFER && it.second == "peer-1"
                }
            )

            // Budi taps Unduh -> sends ATTACHMENT_ACCEPT to Host -> Host streams chunks from relay cache to peer-2
            controller.sentToPeers.clear()
            controller.emit(
                BluetoothTransportEvent.FrameReceived(
                    AttachmentProtocol.encodeDecision(PacketType.ATTACHMENT_ACCEPT, "doc-g-1"),
                    "peer-2",
                )
            )
            val peer2Frames = controller.sentToPeers.filter { it.first == "peer-2" }.map { it.second.type }
            assertEquals(
                listOf(PacketType.TRANSFER_CHUNK, PacketType.TRANSFER_CHUNK, PacketType.TRANSFER_COMPLETE),
                peer2Frames,
            )
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun model1LargePhotoWaitsForManualDownloadWhileSmallPhotoAutoTransfers() {
        val sandbox = Files.createTempDirectory("tempchat_model1_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = GroupRecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.PARTICIPANT, hasRequiredPermissions = true, mode = SessionMode.ONE_TO_ONE)
            controller.emit(BluetoothTransportEvent.Connected("Host"))

            // Photo > 2 MB -> waits for user to tap Unduh (READY_TO_DOWNLOAD)
            val bigPhoto = AttachmentMetadata("big-p", "besar.jpg", "image/jpeg", 3L * 1024L * 1024L, AttachmentKind.PHOTO)
            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeOffer(bigPhoto)))
            val bigItem = manager.uiState.value.timelineItems.single() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.READY_TO_DOWNLOAD, bigItem.transferStatus)
            assertTrue(controller.sentToAll.isEmpty())

            // Small photo <= 2 MB -> auto-downloads immediately
            val smallPhoto = AttachmentMetadata("small-p", "kecil.jpg", "image/jpeg", 50_000L, AttachmentKind.PHOTO)
            controller.emit(BluetoothTransportEvent.FrameReceived(AttachmentProtocol.encodeOffer(smallPhoto)))
            val smallItem = manager.uiState.value.timelineItems.last() as AttachmentMessageItem
            assertEquals(AttachmentTransferStatus.TRANSFERRING, smallItem.transferStatus)
            assertEquals(PacketType.ATTACHMENT_ACCEPT, controller.sentToAll.single().type)
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun groupParticipantLeaveUsesGroupLeavePacketWhileHostUsesSessionEnd() {
        val sandbox = Files.createTempDirectory("tempchat_group_leave_test").toFile()
        try {
            val storage = TempStorageManager(File(sandbox, "files"), File(sandbox, "cache"))
            val controller = GroupRecordingBluetoothController()
            val manager = SessionManager(storage, controller, Dispatchers.Unconfined)

            manager.startRoleEntry(SessionRole.PARTICIPANT, hasRequiredPermissions = true, mode = SessionMode.GROUP, displayName = "Cici")
            controller.emit(BluetoothTransportEvent.Connected("HostDevice", peerId = GroupProtocol.HOST_PEER_ID))
            assertEquals(PacketType.GROUP_JOIN_HELLO, controller.sentToAll.single().type)

            manager.endSession()
            assertTrue(controller.sentGroupLeave)
            assertFalse(controller.sentSessionEnd)
            assertEquals(ConnectionStatus.ENDED, manager.uiState.value.connectionStatus)
        } finally {
            sandbox.deleteRecursively()
        }
    }

    private class GroupRecordingBluetoothController : BluetoothController {
        private val _events = MutableSharedFlow<BluetoothTransportEvent>(extraBufferCapacity = 64)
        override val events: Flow<BluetoothTransportEvent> = _events

        var hostingAsGroup = false
        var sentGroupLeave = false
        var sentSessionEnd = false
        val sentToAll = mutableListOf<ProtocolFrame>()
        val sentToPeers = mutableListOf<Pair<String, ProtocolFrame>>()
        val broadcasts = mutableListOf<Pair<ProtocolFrame, String?>>()

        fun emit(event: BluetoothTransportEvent) {
            _events.tryEmit(event)
        }

        override fun checkAvailability(): BluetoothAvailability = BluetoothAvailability.READY
        override fun getBondedDevices(): List<BluetoothDeviceItem> = emptyList()
        override fun startHosting(isGroup: Boolean) {
            hostingAsGroup = isGroup
            emit(BluetoothTransportEvent.WaitingForPeer)
        }

        override fun startDiscovery() = Unit
        override fun stopDiscovery() = Unit
        override fun connectToDevice(device: BluetoothDeviceItem, isGroup: Boolean) = Unit

        override suspend fun sendFrame(frame: ProtocolFrame): Boolean {
            sentToAll += frame
            return true
        }

        override suspend fun sendFrameToPeer(peerId: String, frame: ProtocolFrame): Boolean {
            sentToPeers += peerId to frame
            return true
        }

        override suspend fun broadcastFrame(frame: ProtocolFrame, excludePeerId: String?): Boolean {
            broadcasts += frame to excludePeerId
            return true
        }

        override suspend fun sendGroupLeaveAndClose() {
            sentGroupLeave = true
        }

        override suspend fun sendSessionEndAndClose() {
            sentSessionEnd = true
        }

        override fun closeSession() = Unit
    }
}
