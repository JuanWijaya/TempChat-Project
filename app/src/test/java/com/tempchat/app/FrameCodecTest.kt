package com.tempchat.app

import com.tempchat.app.protocol.FrameCodec
import com.tempchat.app.protocol.PacketType
import com.tempchat.app.protocol.ProtocolFormatException
import com.tempchat.app.protocol.ProtocolFrame
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class FrameCodecTest {

    @Test
    fun roundTripsMultipleFramesOverFragmentedOneByteReads() {
        val out = ByteArrayOutputStream()
        val first = ProtocolFrame.text("Halo dari perangkat A 👋")
        val second = ProtocolFrame(PacketType.HEARTBEAT, ByteArray(0))
        val third = ProtocolFrame.text("Pesan kedua dengan panjang berbeda.")

        FrameCodec.writeFrame(out, first)
        FrameCodec.writeFrame(out, second)
        FrameCodec.writeFrame(out, third)

        val oneByteAtATimeStream = SingleByteInputStream(out.toByteArray())

        assertEquals(first, FrameCodec.readFrame(oneByteAtATimeStream))
        assertEquals(second, FrameCodec.readFrame(oneByteAtATimeStream))
        assertEquals(third, FrameCodec.readFrame(oneByteAtATimeStream))
        assertNull(FrameCodec.readFrame(oneByteAtATimeStream))
    }

    @Test
    fun throwsEofWhenStreamEndsMidPayload() {
        val out = ByteArrayOutputStream()
        FrameCodec.writeFrame(out, ProtocolFrame.text("Potongan tidak lengkap"))
        val truncated = out.toByteArray().copyOf(out.size() - 3)

        assertThrows(EOFException::class.java) {
            FrameCodec.readFrame(ByteArrayInputStream(truncated))
        }
    }

    @Test
    fun throwsProtocolFormatExceptionOnInvalidMagic() {
        val badBytes = byteArrayOf(0x00, 0x01, 0x01, 0x01, 0x00, 0x00, 0x00, 0x00)

        assertThrows(ProtocolFormatException::class.java) {
            FrameCodec.readFrame(ByteArrayInputStream(badBytes))
        }
    }

    private class SingleByteInputStream(private val data: ByteArray) : InputStream() {
        private var index = 0

        override fun read(): Int {
            if (index >= data.size) return -1
            return data[index++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (index >= data.size) return -1
            val next = read()
            if (next == -1) return -1
            b[off] = next.toByte()
            return 1
        }
    }
}
