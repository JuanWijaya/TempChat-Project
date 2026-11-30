package com.tempchat.app.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

enum class AttachmentKind(val code: Byte) {
    FILE(0x01),
    VOICE_NOTE(0x02),
    PHOTO(0x03),
    ;

    companion object {
        fun fromCode(code: Byte): AttachmentKind? = entries.firstOrNull { it.code == code }
    }
}

data class AttachmentMetadata(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val kind: AttachmentKind,
    val durationMillis: Long? = null,
)

data class TransferChunk(
    val attachmentId: String,
    val sequenceIndex: Int,
    val data: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TransferChunk) return false
        return attachmentId == other.attachmentId &&
            sequenceIndex == other.sequenceIndex &&
            data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = attachmentId.hashCode()
        result = 31 * result + sequenceIndex
        result = 31 * result + data.contentHashCode()
        return result
    }
}

/**
 * Pure JVM binary encoders/decoders for attachment control and chunk frames.
 */
object AttachmentProtocol {

    const val CHUNK_SIZE_BYTES = 16 * 1024
    const val MAX_ATTACHMENT_BYTES = 25L * 1024L * 1024L
    const val AUTO_DOWNLOAD_MAX_BYTES = 2L * 1024L * 1024L

    /**
     * Model 1 rule: voice notes and lightweight photos (<= 2 MB) auto-transfer into temporary
     * session storage for instant playback/preview; larger photos and documents/files wait for
     * explicit "Unduh" by the receiver.
     */
    fun shouldAutoTransfer(metadata: AttachmentMetadata): Boolean {
        if (metadata.sizeBytes <= 0L || metadata.sizeBytes > MAX_ATTACHMENT_BYTES) return false
        return when (metadata.kind) {
            AttachmentKind.VOICE_NOTE -> true
            AttachmentKind.PHOTO -> metadata.sizeBytes <= AUTO_DOWNLOAD_MAX_BYTES
            AttachmentKind.FILE -> false
        }
    }

    fun encodeOffer(metadata: AttachmentMetadata): ProtocolFrame {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            writeString(out, metadata.id)
            writeString(out, metadata.fileName)
            writeString(out, metadata.mimeType)
            out.writeLong(metadata.sizeBytes)
            out.writeByte(metadata.kind.code.toInt())
            out.writeLong(metadata.durationMillis ?: -1L)
        }
        return ProtocolFrame(PacketType.ATTACHMENT_OFFER, baos.toByteArray())
    }

    fun decodeOffer(payload: ByteArray): AttachmentMetadata {
        return try {
            DataInputStream(ByteArrayInputStream(payload)).use { input ->
                val id = readString(input)
                val fileName = readString(input)
                val mimeType = readString(input)
                val sizeBytes = input.readLong()
                val kindCode = input.readByte()
                val rawDuration = input.readLong()
                val kind = AttachmentKind.fromCode(kindCode)
                    ?: throw ProtocolFormatException("Jenis lampiran tidak dikenal.")
                if (id.isBlank() || fileName.isBlank()) {
                    throw ProtocolFormatException("Metadata lampiran tidak lengkap.")
                }
                AttachmentMetadata(
                    id = id,
                    fileName = fileName,
                    mimeType = mimeType.ifBlank { "application/octet-stream" },
                    sizeBytes = sizeBytes,
                    kind = kind,
                    durationMillis = if (rawDuration >= 0L) rawDuration else null,
                )
            }
        } catch (ex: IOException) {
            throw if (ex is ProtocolFormatException) ex else ProtocolFormatException("Payload penawaran lampiran rusak.")
        }
    }

    fun encodeDecision(type: PacketType, attachmentId: String): ProtocolFrame {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            writeString(out, attachmentId)
        }
        return ProtocolFrame(type, baos.toByteArray())
    }

    fun decodeAttachmentId(payload: ByteArray): String {
        return try {
            DataInputStream(ByteArrayInputStream(payload)).use { input ->
                val id = readString(input)
                if (id.isBlank()) {
                    throw ProtocolFormatException("ID lampiran kosong.")
                }
                id
            }
        } catch (ex: IOException) {
            throw if (ex is ProtocolFormatException) ex else ProtocolFormatException("Payload ID lampiran rusak.")
        }
    }

    fun encodeChunk(chunk: TransferChunk): ProtocolFrame {
        val baos = ByteArrayOutputStream(chunk.data.size + 64)
        DataOutputStream(baos).use { out ->
            writeString(out, chunk.attachmentId)
            out.writeInt(chunk.sequenceIndex)
            out.writeInt(chunk.data.size)
            out.write(chunk.data)
        }
        return ProtocolFrame(PacketType.TRANSFER_CHUNK, baos.toByteArray())
    }

    fun decodeChunk(payload: ByteArray): TransferChunk {
        return try {
            DataInputStream(ByteArrayInputStream(payload)).use { input ->
                val attachmentId = readString(input)
                val sequenceIndex = input.readInt()
                val dataLength = input.readInt()
                if (attachmentId.isBlank() || sequenceIndex < 0 || dataLength <= 0 || dataLength > FrameCodec.MAX_PAYLOAD_BYTES) {
                    throw ProtocolFormatException("Chunk transfer tidak valid.")
                }
                val data = ByteArray(dataLength)
                input.readFully(data)
                TransferChunk(
                    attachmentId = attachmentId,
                    sequenceIndex = sequenceIndex,
                    data = data,
                )
            }
        } catch (ex: IOException) {
            throw if (ex is ProtocolFormatException) ex else ProtocolFormatException("Payload chunk transfer rusak.")
        }
    }

    private fun writeString(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun readString(input: DataInputStream): String {
        val len = input.readInt()
        if (len < 0 || len > 64 * 1024) {
            throw ProtocolFormatException("Panjang string metadata tidak valid.")
        }
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }
}
