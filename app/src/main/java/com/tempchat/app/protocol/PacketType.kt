package com.tempchat.app.protocol

/**
 * Explicit application-layer message types transmitted over the Bluetooth RFCOMM stream.
 */
enum class PacketType(val code: Byte) {
    TEXT(0x01),
    ATTACHMENT_OFFER(0x02),
    ATTACHMENT_ACCEPT(0x03),
    ATTACHMENT_REJECT(0x04),
    TRANSFER_CHUNK(0x05),
    TRANSFER_COMPLETE(0x06),
    TRANSFER_CANCEL(0x07),
    SESSION_END(0x08),
    HEARTBEAT(0x09),
    ;

    companion object {
        fun fromCode(code: Byte): PacketType? = entries.firstOrNull { it.code == code }
    }
}
