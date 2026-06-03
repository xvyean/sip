package com.example.sip0.core.rtp

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VideoRtpSessionTest {

    @Test
    fun `single nal unit round trip`() {
        val sender = VideoRtpSession(53100, 96)
        val receiver = VideoRtpSession(53102, 96)
        val received = AtomicReference<ByteArray>()
        val latch = CountDownLatch(1)
        receiver.listener = object : VideoRtpSession.Listener {
            override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                received.set(nalData)
                latch.countDown()
            }
        }

        try {
            receiver.start("127.0.0.1", 53100)
            sender.start("127.0.0.1", 53102)
            val nal = byteArrayOf(0x65, 0x11, 0x22, 0x33, 0x44)
            sender.sendNalUnit(nal, presentationTimeUs = 1_000, isLastNalOfFrame = true)
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertArrayEquals(nal, received.get())
        } finally {
            sender.stop()
            receiver.stop()
        }
    }

    @Test
    fun `fragmented nal unit round trip`() {
        val sender = VideoRtpSession(53110, 96)
        val receiver = VideoRtpSession(53112, 96)
        val received = AtomicReference<ByteArray>()
        val latch = CountDownLatch(1)
        receiver.listener = object : VideoRtpSession.Listener {
            override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                received.set(nalData)
                latch.countDown()
            }
        }

        try {
            receiver.start("127.0.0.1", 53110)
            sender.start("127.0.0.1", 53112)
            val nal = ByteArray(VideoRtpSession.MAX_RTP_PAYLOAD * 2) { index ->
                if (index == 0) 0x65.toByte() else (index % 251).toByte()
            }
            sender.sendNalUnit(nal, presentationTimeUs = 2_000, isLastNalOfFrame = true)
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertArrayEquals(nal, received.get())
        } finally {
            sender.stop()
            receiver.stop()
        }
    }

    @Test
    fun `rtp payload leaves headroom below common network mtu`() {
        assertTrue(
            VideoRtpSession.MAX_RTP_PAYLOAD <= 1200,
            "video RTP payload should avoid IP fragmentation on WiFi, VPN, and virtual adapters"
        )
    }

    @Test
    fun `diagnostics report relative RTP arrival skew`() {
        val receiver = VideoRtpSession(53103, 96)

        receiver.processForTest(
            singleNalPacket(sequence = 1, timestamp = 90_000, nal = byteArrayOf(0x65, 0x01))
        )
        Thread.sleep(20)
        receiver.processForTest(
            singleNalPacket(sequence = 2, timestamp = 180_000, nal = byteArrayOf(0x41, 0x02))
        )

        val diagnostics = receiver.diagnosticsSnapshot()

        assertEquals(90_000L, diagnostics.firstRtpTimestamp)
        assertEquals(180_000L, diagnostics.lastRtpTimestamp)
        assertTrue(diagnostics.rtpMediaElapsedMs in 999.0..1001.0)
        assertTrue(diagnostics.rtpArrivalSkewMs < 0.0)
    }

    @Test
    fun `fragmented nal unit with missing packet is dropped`() {
        val receiver = VideoRtpSession(53122, 96)
        val received = mutableListOf<ByteArray>()
        receiver.listener = object : VideoRtpSession.Listener {
            override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                received += nalData
            }
        }

        receiver.processForTest(fuAPacket(sequence = 10, timestamp = 90, start = true, end = false, payload = byteArrayOf(0x11, 0x22)))
        receiver.processForTest(fuAPacket(sequence = 12, timestamp = 90, start = false, end = true, payload = byteArrayOf(0x55, 0x66)))

        assertEquals(0, received.size)
        val diagnostics = receiver.diagnosticsSnapshot()
        assertEquals(2, diagnostics.fuaPacketsReceived)
        assertEquals(1, diagnostics.fuaSequenceGaps)
        assertEquals(0, diagnostics.fuaIncompleteDrops)

        receiver.processForTest(singleNalPacket(sequence = 13, timestamp = 180, nal = byteArrayOf(0x65, 0x44, 0x55)))

        assertEquals(1, receiver.diagnosticsSnapshot().fuaIncompleteDrops)
    }

    @Test
    fun `fragmented nal unit with continuous sequence is reassembled`() {
        val receiver = VideoRtpSession(53124, 96)
        val received = AtomicReference<ByteArray>()
        receiver.listener = object : VideoRtpSession.Listener {
            override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                received.set(nalData)
            }
        }

        receiver.processForTest(fuAPacket(sequence = 20, timestamp = 90, start = true, end = false, payload = byteArrayOf(0x11, 0x22)))
        receiver.processForTest(fuAPacket(sequence = 21, timestamp = 90, start = false, end = false, payload = byteArrayOf(0x33, 0x44)))
        receiver.processForTest(fuAPacket(sequence = 22, timestamp = 90, start = false, end = true, payload = byteArrayOf(0x55, 0x66)))

        assertArrayEquals(byteArrayOf(0x65, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66), received.get())
        val diagnostics = receiver.diagnosticsSnapshot()
        assertEquals(3, diagnostics.fuaPacketsReceived)
        assertEquals(1, diagnostics.fuaNalUnitsCompleted)
        assertEquals(0, diagnostics.fuaSequenceGaps)
    }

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
        val diagnostics = receiver.diagnosticsSnapshot()
        assertEquals(3, diagnostics.fuaPacketsReceived)
        assertEquals(1, diagnostics.fuaNalUnitsCompleted)
    }

    @Test
    fun `diagnostics count single nal units`() {
        val receiver = VideoRtpSession(53126, 96)
        val received = mutableListOf<ByteArray>()
        receiver.listener = object : VideoRtpSession.Listener {
            override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                received += nalData
            }
        }

        receiver.processForTest(singleNalPacket(sequence = 30, timestamp = 180, nal = byteArrayOf(0x65, 0x44, 0x55)))

        assertEquals(1, received.size)
        val diagnostics = receiver.diagnosticsSnapshot()
        assertEquals(1, diagnostics.singleNalUnitsReceived)
        assertEquals(0, diagnostics.fuaPacketsReceived)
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
