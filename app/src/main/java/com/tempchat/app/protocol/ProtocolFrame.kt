package com.tempchat.app.protocol

import java.nio.charset.StandardCharsets

data class ProtocolFrame(
    val type: PacketType,
    val payload: ByteArray,
) {
    fun payloadAsUtf8(): String = String(payload, StandardCharsets.UTF_8)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProtocolFrame) return false
        return type == other.type && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }

    companion object {
        fun text(message: String): ProtocolFrame =
            ProtocolFrame(PacketType.TEXT, message.toByteArray(StandardCharsets.UTF_8))

        fun sessionEnd(): ProtocolFrame = ProtocolFrame(PacketType.SESSION_END, ByteArray(0))

        fun heartbeat(): ProtocolFrame = ProtocolFrame(PacketType.HEARTBEAT, ByteArray(0))
    }
}
