package com.example.sip0.media

import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoRtpSessionTest {

    @Test
    fun `fragmented nal unit with slight packet reordering is reassembled`() {
        val receiver = VideoRtpSession(53125, 96)
        val received = AtomicReference<ByteArray>()
        receiver.listener = object : VideoRtpSession.Listener {
            override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                received.set(nalData)
            }
        }

        receiver.processForTest(fuAPacket(sequence = 20, timestamp = 90, start = true, end = false, payload = byteArrayOf(0x11, 0x22)))
        receiver.processForTest(fuAPacket(sequence = 22, timestamp = 90, start = false, end = true, payload = byteArrayOf(0x55, 0x66)))
        receiver.processForTest(fuAPacket(sequence = 21, timestamp = 90, start = false, end = false, payload = byteArrayOf(0x33, 0x44)))

        assertArrayEquals(byteArrayOf(0x65, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66), received.get())
    }

    @Test
    fun `rtp payload leaves headroom below common network mtu`() {
        assertTrue(
            "video RTP payload should avoid IP fragmentation on WiFi, VPN, and virtual adapters",
            VideoRtpSession.MAX_RTP_PAYLOAD <= 1200,
        )
    }

    @Test
    fun `fragmented nal unit with missing packet waits for the next complete unit`() {
        val receiver = VideoRtpSession(53126, 96)
        val received = mutableListOf<ByteArray>()
        receiver.listener = object : VideoRtpSession.Listener {
            override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                received += nalData
            }
        }

        receiver.processForTest(fuAPacket(sequence = 30, timestamp = 90, start = true, end = false, payload = byteArrayOf(0x11, 0x22)))
        receiver.processForTest(fuAPacket(sequence = 32, timestamp = 90, start = false, end = true, payload = byteArrayOf(0x55, 0x66)))
        receiver.processForTest(singleNalPacket(sequence = 33, timestamp = 180, nal = byteArrayOf(0x67, 0x42, 0x00, 0x1f)))

        assertEquals(1, received.size)
        assertArrayEquals(byteArrayOf(0x67, 0x42, 0x00, 0x1f), received.single())
    }

    private fun VideoRtpSession.processForTest(packet: ByteArray) {
        val method = VideoRtpSession::class.java.getDeclaredMethod(
            "processIncomingPacket",
            ByteArray::class.java,
            Int::class.javaPrimitiveType
        )
        method.isAccessible = true
        method.invoke(this, packet, packet.size)
    }

    private fun fuAPacket(
        sequence: Int,
        timestamp: Long,
        start: Boolean,
        end: Boolean,
        payload: ByteArray
    ): ByteArray {
        val packet = ByteArray(12 + 2 + payload.size)
        packet[0] = 0x80.toByte()
        packet[1] = 96.toByte()
        packet[2] = (sequence shr 8).toByte()
        packet[3] = sequence.toByte()
        packet[4] = (timestamp.toInt() shr 24).toByte()
        packet[5] = (timestamp.toInt() shr 16).toByte()
        packet[6] = (timestamp.toInt() shr 8).toByte()
        packet[7] = timestamp.toInt().toByte()
        packet[12] = 0x7c.toByte()
        packet[13] = ((if (start) 0x80 else 0) or (if (end) 0x40 else 0) or 5).toByte()
        System.arraycopy(payload, 0, packet, 14, payload.size)
        return packet
    }

    private fun singleNalPacket(
        sequence: Int,
        timestamp: Long,
        nal: ByteArray
    ): ByteArray {
        val packet = ByteArray(12 + nal.size)
        packet[0] = 0x80.toByte()
        packet[1] = 96.toByte()
        packet[2] = (sequence shr 8).toByte()
        packet[3] = sequence.toByte()
        packet[4] = (timestamp.toInt() shr 24).toByte()
        packet[5] = (timestamp.toInt() shr 16).toByte()
        packet[6] = (timestamp.toInt() shr 8).toByte()
        packet[7] = timestamp.toInt().toByte()
        System.arraycopy(nal, 0, packet, 12, nal.size)
        return packet
    }
}
