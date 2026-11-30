package com.tempchat.app.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

data class GroupMemberInfo(
    val id: String,
    val name: String,
    val isHost: Boolean,
)

data class GroupWelcomePayload(
    val assignedPeerId: String,
    val hostName: String,
    val members: List<GroupMemberInfo>,
)

data class GroupTextPayload(
    val messageId: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val timestampMillis: Long,
)

data class GroupAttachmentOfferPayload(
    val senderId: String,
    val senderName: String,
    val metadata: AttachmentMetadata,
)

/**
 * Pure JVM binary encoders/decoders for Bluetooth star-topology group session packets.
 */
object GroupProtocol {

    const val HOST_PEER_ID = "host"
    private const val MAX_GROUP_MEMBERS_COUNT = 32

    fun encodeJoinHello(displayName: String): ProtocolFrame {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            writeString(out, displayName.trim().ifBlank { "Peserta" }.take(64))
        }
        return ProtocolFrame(PacketType.GROUP_JOIN_HELLO, baos.toByteArray())
    }

    fun decodeJoinHello(payload: ByteArray): String {
        return decodeSafely("Payload perkenalan peserta grup rusak.") { input ->
            readString(input).ifBlank { "Peserta" }
        }(payload)
    }

    fun encodeWelcome(welcome: GroupWelcomePayload): ProtocolFrame {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            writeString(out, welcome.assignedPeerId)
            writeString(out, welcome.hostName)
            writeMembers(out, welcome.members)
        }
        return ProtocolFrame(PacketType.GROUP_WELCOME, baos.toByteArray())
    }

    fun decodeWelcome(payload: ByteArray): GroupWelcomePayload {
        return decodeSafely("Payload sambutan grup rusak.") { input ->
            val assignedId = readString(input)
            val hostName = readString(input)
            val members = readMembers(input)
            if (assignedId.isBlank()) {
                throw ProtocolFormatException("ID peserta grup tidak valid.")
            }
            GroupWelcomePayload(
                assignedPeerId = assignedId,
                hostName = hostName.ifBlank { "Host Grup" },
                members = members,
            )
        }(payload)
    }

    fun encodeMemberList(members: List<GroupMemberInfo>): ProtocolFrame {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            writeMembers(out, members)
        }
        return ProtocolFrame(PacketType.GROUP_MEMBER_LIST, baos.toByteArray())
    }

    fun decodeMemberList(payload: ByteArray): List<GroupMemberInfo> {
        return decodeSafely("Payload daftar anggota grup rusak.") { input ->
            readMembers(input)
        }(payload)
    }

    fun encodeGroupText(message: GroupTextPayload): ProtocolFrame {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            writeString(out, message.messageId)
            writeString(out, message.senderId)
            writeString(out, message.senderName)
            writeString(out, message.text)
            out.writeLong(message.timestampMillis)
        }
        return ProtocolFrame(PacketType.GROUP_TEXT, baos.toByteArray())
    }

    fun decodeGroupText(payload: ByteArray): GroupTextPayload {
        return decodeSafely("Payload pesan grup rusak.") { input ->
            val messageId = readString(input)
            val senderId = readString(input)
            val senderName = readString(input)
            val text = readString(input)
            val timestamp = input.readLong()
            if (messageId.isBlank() || senderId.isBlank() || text.isBlank()) {
                throw ProtocolFormatException("Data pesan grup tidak lengkap.")
            }
            GroupTextPayload(
                messageId = messageId,
                senderId = senderId,
                senderName = senderName.ifBlank { "Peserta" },
                text = text,
                timestampMillis = timestamp,
            )
        }(payload)
    }

    fun encodeGroupAttachmentOffer(offer: GroupAttachmentOfferPayload): ProtocolFrame {
        val baos = ByteArrayOutputStream()
        val metaBytes = AttachmentProtocol.encodeOffer(offer.metadata).payload
        DataOutputStream(baos).use { out ->
            writeString(out, offer.senderId)
            writeString(out, offer.senderName)
            out.writeInt(metaBytes.size)
            out.write(metaBytes)
        }
        return ProtocolFrame(PacketType.GROUP_ATTACHMENT_OFFER, baos.toByteArray())
    }

    fun decodeGroupAttachmentOffer(payload: ByteArray): GroupAttachmentOfferPayload {
        return decodeSafely("Payload lampiran grup rusak.") { input ->
            val senderId = readString(input)
            val senderName = readString(input)
            val metaLen = input.readInt()
            if (metaLen <= 0 || metaLen > FrameCodec.MAX_PAYLOAD_BYTES) {
                throw ProtocolFormatException("Panjang metadata lampiran grup tidak valid.")
            }
            val metaBytes = ByteArray(metaLen)
            input.readFully(metaBytes)
            val metadata = AttachmentProtocol.decodeOffer(metaBytes)
            GroupAttachmentOfferPayload(
                senderId = senderId.ifBlank { HOST_PEER_ID },
                senderName = senderName.ifBlank { "Peserta" },
                metadata = metadata,
            )
        }(payload)
    }

    fun encodeGroupLeave(): ProtocolFrame = ProtocolFrame(PacketType.GROUP_LEAVE, ByteArray(0))

    private fun writeMembers(out: DataOutputStream, members: List<GroupMemberInfo>) {
        out.writeInt(members.size)
        for (member in members) {
            writeString(out, member.id)
            writeString(out, member.name)
            out.writeBoolean(member.isHost)
        }
    }

    private fun readMembers(input: DataInputStream): List<GroupMemberInfo> {
        val count = input.readInt()
        if (count < 0 || count > MAX_GROUP_MEMBERS_COUNT) {
            throw ProtocolFormatException("Jumlah anggota grup tidak valid: $count.")
        }
        return List(count) {
            val id = readString(input)
            val name = readString(input)
            val isHost = input.readBoolean()
            GroupMemberInfo(
                id = id.ifBlank { "peer" },
                name = name.ifBlank { "Perangkat" },
                isHost = isHost,
            )
        }
    }

    private inline fun <T> decodeSafely(
        errorMessage: String,
        crossinline block: (DataInputStream) -> T,
    ): (ByteArray) -> T = { payload ->
        try {
            DataInputStream(ByteArrayInputStream(payload)).use { input ->
                block(input)
            }
        } catch (ex: IOException) {
            throw if (ex is ProtocolFormatException) ex else ProtocolFormatException(errorMessage)
        }
    }

    private fun writeString(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun readString(input: DataInputStream): String {
        val len = input.readInt()
        if (len < 0 || len > 128 * 1024) {
            throw ProtocolFormatException("Panjang string grup tidak valid.")
        }
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }
}
