package com.tempchat.app.protocol

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ProtocolFormatException(message: String) : IOException(message)

/**
 * Encodes and decodes TempChat frames with an explicit 8-byte header:
 * [magic: 2B ('TC')] [version: 1B (1)] [type: 1B] [payloadLength: 4B big-endian] [payload].
 * Never assumes a single InputStream.read() returns a complete frame.
 */
object FrameCodec {

    private const val MAGIC_0: Byte = 0x54 // 'T'
    private const val MAGIC_1: Byte = 0x43 // 'C'
    private const val PROTOCOL_VERSION: Byte = 0x01
    private const val HEADER_SIZE = 8
    const val MAX_PAYLOAD_BYTES = 1024 * 1024 // 1 MiB cap per frame

    fun writeFrame(output: OutputStream, frame: ProtocolFrame) {
        if (frame.payload.size > MAX_PAYLOAD_BYTES) {
            throw ProtocolFormatException(
                "Ukuran frame melebihi batas (${frame.payload.size} byte)."
            )
        }
        val header = ByteBuffer.allocate(HEADER_SIZE)
            .order(ByteOrder.BIG_ENDIAN)
            .put(MAGIC_0)
            .put(MAGIC_1)
            .put(PROTOCOL_VERSION)
            .put(frame.type.code)
            .putInt(frame.payload.size)
            .array()

        output.write(header)
        if (frame.payload.isNotEmpty()) {
            output.write(frame.payload)
        }
        output.flush()
    }

    /**
     * Reads the next complete frame from [input], returning null only on clean EOF before a header.
     */
    fun readFrame(input: InputStream): ProtocolFrame? {
        val header = ByteArray(HEADER_SIZE)
        val firstByte = input.read()
        if (firstByte == -1) {
            return null
        }
        header[0] = firstByte.toByte()
        readExact(input, header, offset = 1, length = HEADER_SIZE - 1)

        if (header[0] != MAGIC_0 || header[1] != MAGIC_1) {
            throw ProtocolFormatException("Header frame TempChat tidak valid.")
        }
        if (header[2] != PROTOCOL_VERSION) {
            throw ProtocolFormatException("Versi protokol tidak didukung.")
        }
        val packetType = PacketType.fromCode(header[3])
            ?: throw ProtocolFormatException("Tipe pesan tidak dikenal.")

        val payloadLength = ByteBuffer.wrap(header, 4, 4)
            .order(ByteOrder.BIG_ENDIAN)
            .int

        if (payloadLength < 0 || payloadLength > MAX_PAYLOAD_BYTES) {
            throw ProtocolFormatException("Panjang payload tidak valid: $payloadLength.")
        }

        val payload = ByteArray(payloadLength)
        if (payloadLength > 0) {
            readExact(input, payload, offset = 0, length = payloadLength)
        }
        return ProtocolFrame(type = packetType, payload = payload)
    }

    private fun readExact(
        input: InputStream,
        target: ByteArray,
        offset: Int,
        length: Int,
    ) {
        var totalRead = 0
        while (totalRead < length) {
            val read = input.read(target, offset + totalRead, length - totalRead)
            if (read == -1) {
                throw EOFException("Stream berakhir sebelum seluruh frame diterima.")
            }
            totalRead += read
        }
    }
}
