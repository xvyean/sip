package com.example.sip0.core.rtp

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MultiPeerVideoRtpSessionTest {

    @Test
    fun `binds an ephemeral video port when local port is zero`() {
        val session = MultiPeerVideoRtpSession(0, payloadType = 96)
        try {
            session.start()

            assertTrue(session.boundLocalPort > 0)
        } finally {
            session.stop()
        }
    }

    @Test
    fun `falls back to an ephemeral video port when requested port is already bound`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        val busySocket = DatagramSocket(0, loopback)
        val session = MultiPeerVideoRtpSession(busySocket.localPort, payloadType = 96)
        try {
            session.start()

            assertTrue(session.boundLocalPort > 0)
            assertTrue(session.boundLocalPort != busySocket.localPort)
        } finally {
            session.stop()
            busySocket.close()
        }
    }

    @Test
    fun `sends one encoded nal unit to every configured remote`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        val receiverA = DatagramSocket(0, loopback)
        val receiverB = DatagramSocket(0, loopback)
        val session = MultiPeerVideoRtpSession(freeUdpPort(), payloadType = 96)
        try {
            session.start(
                listOf(
                    RtpPeerEndpoint("101", "127.0.0.1", receiverA.localPort),
                    RtpPeerEndpoint("102", "127.0.0.1", receiverB.localPort)
                )
            )

            val nal = byteArrayOf(0x65, 0x11, 0x22, 0x33)
            session.sendNalUnit(nal, presentationTimeUs = 10_000, isLastNalOfFrame = true)

            val packetA = receivePacket(receiverA)
            val packetB = receivePacket(receiverB)
            assertEquals(12 + nal.size, packetA.size)
            assertEquals(12 + nal.size, packetB.size)
            assertEquals(96, packetA[1].toInt() and 0x7F)
            assertEquals(96, packetB[1].toInt() and 0x7F)
            assertArrayEquals(nal, packetA.copyOfRange(12, packetA.size))
            assertArrayEquals(nal, packetB.copyOfRange(12, packetB.size))
        } finally {
            session.stop()
            receiverA.close()
            receiverB.close()
        }
    }

    @Test
    fun `received nal units are attributed to their source peer`() {
        val receiverPort = freeUdpPort()
        val senderAPort = freeUdpPort()
        val senderBPort = freeUdpPort()
        val receiver = MultiPeerVideoRtpSession(receiverPort, payloadType = 96)
        val senderA = VideoRtpSession(senderAPort, payloadType = 96)
        val senderB = VideoRtpSession(senderBPort, payloadType = 96)
        val received = Collections.synchronizedMap(mutableMapOf<String, ByteArray>())
        val latch = CountDownLatch(2)
        receiver.listener = object : MultiPeerVideoRtpSession.Listener {
            override fun onVideoNalReceived(peerId: String?, nalData: ByteArray, timestampUs: Long) {
                if (peerId != null) {
                    received[peerId] = nalData
                    latch.countDown()
                }
            }
        }

        try {
            receiver.start(
                listOf(
                    RtpPeerEndpoint("101", "127.0.0.1", senderAPort),
                    RtpPeerEndpoint("102", "127.0.0.1", senderBPort)
                )
            )
            senderA.start("127.0.0.1", receiverPort)
            senderB.start("127.0.0.1", receiverPort)

            val nalA = byteArrayOf(0x65, 0x01, 0x02)
            val nalB = byteArrayOf(0x65, 0x03, 0x04)
            senderA.sendNalUnit(nalA, presentationTimeUs = 11_000, isLastNalOfFrame = true)
            senderB.sendNalUnit(nalB, presentationTimeUs = 12_000, isLastNalOfFrame = true)

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertArrayEquals(nalA, received["101"])
            assertArrayEquals(nalB, received["102"])
        } finally {
            senderA.stop()
            senderB.stop()
            receiver.stop()
        }
    }

    @Test
    fun `single configured peer is used when source port does not match registered endpoint`() {
        val receiverPort = freeUdpPort()
        val registeredPort = freeUdpPort()
        val actualSenderPort = freeUdpPort()
        val receiver = MultiPeerVideoRtpSession(receiverPort, payloadType = 96)
        val sender = VideoRtpSession(actualSenderPort, payloadType = 96)
        var receivedPeerId: String? = null
        var receivedNal: ByteArray? = null
        val latch = CountDownLatch(1)
        receiver.listener = object : MultiPeerVideoRtpSession.Listener {
            override fun onVideoNalReceived(peerId: String?, nalData: ByteArray, timestampUs: Long) {
                receivedPeerId = peerId
                receivedNal = nalData
                latch.countDown()
            }
        }

        try {
            receiver.start(listOf(RtpPeerEndpoint("101", "127.0.0.1", registeredPort)))
            sender.start("127.0.0.1", receiverPort)

            val nal = byteArrayOf(0x65, 0x01, 0x02)
            sender.sendNalUnit(nal, presentationTimeUs = 11_000, isLastNalOfFrame = true)

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertEquals("101", receivedPeerId)
            assertArrayEquals(nal, receivedNal)
        } finally {
            sender.stop()
            receiver.stop()
        }
    }

    @Test
    fun `three endpoint mesh delivers video nal units to every other joined endpoint`() {
        val ports = freeUdpPorts(3)
        val sessionA = MultiPeerVideoRtpSession(ports[0], payloadType = 96)
        val sessionB = MultiPeerVideoRtpSession(ports[1], payloadType = 96)
        val sessionC = MultiPeerVideoRtpSession(ports[2], payloadType = 96)
        val received = mapOf(
            "100" to ConcurrentHashMap<String, ByteArray>(),
            "101" to ConcurrentHashMap<String, ByteArray>(),
            "102" to ConcurrentHashMap<String, ByteArray>()
        )
        val latch = CountDownLatch(6)

        fun listener(receiverId: String) = object : MultiPeerVideoRtpSession.Listener {
            override fun onVideoNalReceived(peerId: String?, nalData: ByteArray, timestampUs: Long) {
                if (peerId == null) return
                val previous = received.getValue(receiverId).putIfAbsent(peerId, nalData)
                if (previous == null) latch.countDown()
            }
        }

        val nalA = byteArrayOf(0x65, 0x10, 0x11)
        val nalB = byteArrayOf(0x65, 0x20, 0x21)
        val nalC = byteArrayOf(0x65, 0x30, 0x31)

        try {
            sessionA.listener = listener("100")
            sessionB.listener = listener("101")
            sessionC.listener = listener("102")
            sessionA.start(
                listOf(
                    RtpPeerEndpoint("101", "127.0.0.1", ports[1]),
                    RtpPeerEndpoint("102", "127.0.0.1", ports[2])
                )
            )
            sessionB.start(
                listOf(
                    RtpPeerEndpoint("100", "127.0.0.1", ports[0]),
                    RtpPeerEndpoint("102", "127.0.0.1", ports[2])
                )
            )
            sessionC.start(
                listOf(
                    RtpPeerEndpoint("100", "127.0.0.1", ports[0]),
                    RtpPeerEndpoint("101", "127.0.0.1", ports[1])
                )
            )

            sessionA.sendNalUnit(nalA, presentationTimeUs = 10_000, isLastNalOfFrame = true)
            sessionB.sendNalUnit(nalB, presentationTimeUs = 20_000, isLastNalOfFrame = true)
            sessionC.sendNalUnit(nalC, presentationTimeUs = 30_000, isLastNalOfFrame = true)

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertArrayEquals(nalB, received.getValue("100")["101"])
            assertArrayEquals(nalC, received.getValue("100")["102"])
            assertArrayEquals(nalA, received.getValue("101")["100"])
            assertArrayEquals(nalC, received.getValue("101")["102"])
            assertArrayEquals(nalA, received.getValue("102")["100"])
            assertArrayEquals(nalB, received.getValue("102")["101"])
        } finally {
            sessionA.stop()
            sessionB.stop()
            sessionC.stop()
        }
    }

    @Test
    fun `late joined endpoint receives video and is received after peer update`() {
        val ports = freeUdpPorts(3)
        val sessionA = MultiPeerVideoRtpSession(ports[0], payloadType = 96)
        val sessionB = MultiPeerVideoRtpSession(ports[1], payloadType = 96)
        val sessionC = MultiPeerVideoRtpSession(ports[2], payloadType = 96)
        val received = mapOf(
            "100" to ConcurrentHashMap<String, ByteArray>(),
            "101" to ConcurrentHashMap<String, ByteArray>(),
            "102" to ConcurrentHashMap<String, ByteArray>()
        )
        val expectedPairs = setOf(
            "100" to "102",
            "101" to "102",
            "102" to "100",
            "102" to "101"
        )
        val latch = CountDownLatch(4)

        fun listener(receiverId: String) = object : MultiPeerVideoRtpSession.Listener {
            override fun onVideoNalReceived(peerId: String?, nalData: ByteArray, timestampUs: Long) {
                if (peerId == null) return
                val previous = received.getValue(receiverId).putIfAbsent(peerId, nalData)
                if (previous == null && receiverId to peerId in expectedPairs) latch.countDown()
            }
        }

        val nalA = byteArrayOf(0x65, 0x10, 0x11)
        val nalB = byteArrayOf(0x65, 0x20, 0x21)
        val nalC = byteArrayOf(0x65, 0x30, 0x31)

        try {
            sessionA.listener = listener("100")
            sessionB.listener = listener("101")
            sessionC.listener = listener("102")
            sessionA.start(listOf(RtpPeerEndpoint("101", "127.0.0.1", ports[1])))
            sessionB.start(listOf(RtpPeerEndpoint("100", "127.0.0.1", ports[0])))

            sessionC.start(
                listOf(
                    RtpPeerEndpoint("100", "127.0.0.1", ports[0]),
                    RtpPeerEndpoint("101", "127.0.0.1", ports[1])
                )
            )
            sessionA.updatePeers(
                listOf(
                    RtpPeerEndpoint("101", "127.0.0.1", ports[1]),
                    RtpPeerEndpoint("102", "127.0.0.1", ports[2])
                )
            )
            sessionB.updatePeers(
                listOf(
                    RtpPeerEndpoint("100", "127.0.0.1", ports[0]),
                    RtpPeerEndpoint("102", "127.0.0.1", ports[2])
                )
            )

            sessionC.sendNalUnit(nalC, presentationTimeUs = 30_000, isLastNalOfFrame = true)
            sessionA.sendNalUnit(nalA, presentationTimeUs = 10_000, isLastNalOfFrame = true)
            sessionB.sendNalUnit(nalB, presentationTimeUs = 20_000, isLastNalOfFrame = true)

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertArrayEquals(nalC, received.getValue("100")["102"])
            assertArrayEquals(nalC, received.getValue("101")["102"])
            assertArrayEquals(nalA, received.getValue("102")["100"])
            assertArrayEquals(nalB, received.getValue("102")["101"])
        } finally {
            sessionA.stop()
            sessionB.stop()
            sessionC.stop()
        }
    }

    @Test
    fun `attributes a port-mismatched peer once the matching peers are identified`() {
        // Reproduces the multi-party bug: a peer (e.g. a PC behind an ephemeral-port
        // fallback or a multi-homed interface) sends video from a source port that does
        // not match the port it advertised. With 2+ registered peers the old demux had no
        // fallback and silently dropped that stream. Once the well-behaved peers are
        // identified, the odd one out must still be attributed to the remaining peer.
        val receiverPort = freeUdpPort()
        val senderAPort = freeUdpPort()
        val senderBPort = freeUdpPort()
        val mismatchedRegisteredPort = freeUdpPort()
        val receiver = MultiPeerVideoRtpSession(receiverPort, payloadType = 96)
        val senderA = VideoRtpSession(senderAPort, payloadType = 96)
        val senderB = VideoRtpSession(senderBPort, payloadType = 96)
        val received = Collections.synchronizedMap(mutableMapOf<String, ByteArray>())
        val latchA = CountDownLatch(1)
        val latchB = CountDownLatch(1)
        receiver.listener = object : MultiPeerVideoRtpSession.Listener {
            override fun onVideoNalReceived(peerId: String?, nalData: ByteArray, timestampUs: Long) {
                if (peerId == null) return
                received[peerId] = nalData
                if (peerId == "101") latchA.countDown()
                if (peerId == "102") latchB.countDown()
            }
        }

        try {
            receiver.start(
                listOf(
                    // 101 advertises the port it really sends from (symmetric RTP, e.g. a phone).
                    RtpPeerEndpoint("101", "127.0.0.1", senderAPort),
                    // 102 advertises a port that does NOT match its real source port (the odd PC).
                    RtpPeerEndpoint("102", "127.0.0.1", mismatchedRegisteredPort)
                )
            )
            senderA.start("127.0.0.1", receiverPort)
            senderB.start("127.0.0.1", receiverPort)

            val nalA = byteArrayOf(0x65, 0x01, 0x02)
            senderA.sendNalUnit(nalA, presentationTimeUs = 11_000, isLastNalOfFrame = true)
            assertTrue(latchA.await(3, TimeUnit.SECONDS), "matching peer 101 should be received")

            val nalB = byteArrayOf(0x65, 0x03, 0x04)
            senderB.sendNalUnit(nalB, presentationTimeUs = 12_000, isLastNalOfFrame = true)
            assertTrue(latchB.await(3, TimeUnit.SECONDS), "port-mismatched peer 102 should still be attributed")

            assertArrayEquals(nalA, received["101"])
            assertArrayEquals(nalB, received["102"])
        } finally {
            senderA.stop()
            senderB.stop()
            receiver.stop()
        }
    }

    private fun receivePacket(socket: DatagramSocket): ByteArray {
        socket.soTimeout = 2_000
        val buffer = ByteArray(2048)
        val packet = DatagramPacket(buffer, buffer.size)
        socket.receive(packet)
        return packet.data.copyOf(packet.length)
    }

    private fun freeUdpPort(): Int {
        DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { socket ->
            return socket.localPort
        }
    }

    private fun freeUdpPorts(count: Int): List<Int> {
        val loopback = InetAddress.getByName("127.0.0.1")
        val sockets = List(count) { DatagramSocket(0, loopback) }
        return try {
            sockets.map { it.localPort }
        } finally {
            sockets.forEach { it.close() }
        }
    }
}
