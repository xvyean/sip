package com.example.sip0.core.rtp

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MultiPeerRtpSessionTest {

    @Test
    fun `binds an ephemeral audio port when local port is zero`() {
        val session = MultiPeerRtpSession(0, payloadType = 0)
        try {
            session.start()

            assertTrue(session.boundLocalPort > 0)
        } finally {
            session.stop()
        }
    }

    @Test
    fun `falls back to an ephemeral audio port when requested port is already bound`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        val busySocket = DatagramSocket(0, loopback)
        val session = MultiPeerRtpSession(busySocket.localPort, payloadType = 0)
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
    fun `sends one captured audio frame to every configured remote`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        val receiverA = DatagramSocket(0, loopback)
        val receiverB = DatagramSocket(0, loopback)
        val session = MultiPeerRtpSession(freeUdpPort(), payloadType = 0)
        try {
            session.start(
                listOf(
                    RtpPeerEndpoint("101", "127.0.0.1", receiverA.localPort),
                    RtpPeerEndpoint("102", "127.0.0.1", receiverB.localPort)
                )
            )

            session.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { it.toShort() })

            val packetA = receivePacket(receiverA)
            val packetB = receivePacket(receiverB)
            assertEquals(12 + RtpSession.FRAME_SIZE, packetA.size)
            assertEquals(12 + RtpSession.FRAME_SIZE, packetB.size)
            assertEquals(0, packetA[1].toInt() and 0x7F)
            assertEquals(0, packetB[1].toInt() and 0x7F)
            assertTrue(packetA.drop(12).any { it.toInt() != 0 })
            assertTrue(packetB.drop(12).any { it.toInt() != 0 })
        } finally {
            session.stop()
            receiverA.close()
            receiverB.close()
        }
    }

    @Test
    fun `three endpoint mesh delivers audio frames to every other joined endpoint`() {
        val ports = freeUdpPorts(3)
        val sessionA = MultiPeerRtpSession(ports[0], payloadType = 0)
        val sessionB = MultiPeerRtpSession(ports[1], payloadType = 0)
        val sessionC = MultiPeerRtpSession(ports[2], payloadType = 0)
        val received = mutableMapOf(
            "100" to Collections.synchronizedSet(mutableSetOf<String>()),
            "101" to Collections.synchronizedSet(mutableSetOf<String>()),
            "102" to Collections.synchronizedSet(mutableSetOf<String>())
        )
        val latch = CountDownLatch(6)

        fun listener(receiverId: String) = object : MultiPeerRtpSession.Listener {
            override fun onRtpReceived(peerId: String?, pcmSamples: ShortArray) {
                if (peerId == null || pcmSamples.isEmpty()) return
                val added = synchronized(received.getValue(receiverId)) {
                    received.getValue(receiverId).add(peerId)
                }
                if (added) latch.countDown()
            }
        }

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

            sessionA.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { (it + 1).toShort() })
            sessionB.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { (it + 2).toShort() })
            sessionC.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { (it + 3).toShort() })

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertEquals(setOf("101", "102"), received.getValue("100"))
            assertEquals(setOf("100", "102"), received.getValue("101"))
            assertEquals(setOf("100", "101"), received.getValue("102"))
        } finally {
            sessionA.stop()
            sessionB.stop()
            sessionC.stop()
        }
    }

    @Test
    fun `late joined endpoint receives audio and is received after peer update`() {
        val ports = freeUdpPorts(3)
        val sessionA = MultiPeerRtpSession(ports[0], payloadType = 0)
        val sessionB = MultiPeerRtpSession(ports[1], payloadType = 0)
        val sessionC = MultiPeerRtpSession(ports[2], payloadType = 0)
        val received = mutableMapOf(
            "100" to Collections.synchronizedSet(mutableSetOf<String>()),
            "101" to Collections.synchronizedSet(mutableSetOf<String>()),
            "102" to Collections.synchronizedSet(mutableSetOf<String>())
        )
        val expectedPairs = setOf(
            "100" to "102",
            "101" to "102",
            "102" to "100",
            "102" to "101"
        )
        val latch = CountDownLatch(4)

        fun listener(receiverId: String) = object : MultiPeerRtpSession.Listener {
            override fun onRtpReceived(peerId: String?, pcmSamples: ShortArray) {
                if (peerId == null || pcmSamples.isEmpty()) return
                val added = synchronized(received.getValue(receiverId)) {
                    received.getValue(receiverId).add(peerId)
                }
                if (added && receiverId to peerId in expectedPairs) latch.countDown()
            }
        }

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

            sessionC.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { (it + 3).toShort() })
            sessionA.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { (it + 1).toShort() })
            sessionB.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { (it + 2).toShort() })

            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertTrue(received.getValue("100").contains("102"))
            assertTrue(received.getValue("101").contains("102"))
            assertEquals(setOf("100", "101"), received.getValue("102"))
        } finally {
            sessionA.stop()
            sessionB.stop()
            sessionC.stop()
        }
    }

    @Test
    fun `attributes a port-mismatched peer once the matching peers are identified`() {
        // Same multi-party hazard as video: a peer whose real source port differs from the
        // port it advertised must still be attributed once the other peers are identified,
        // otherwise its audio is delivered with a null peerId (mixed under the wrong key).
        val receiverPort = freeUdpPort()
        val senderAPort = freeUdpPort()
        val senderBPort = freeUdpPort()
        val mismatchedRegisteredPort = freeUdpPort()
        val receiver = MultiPeerRtpSession(receiverPort, payloadType = 0)
        val senderA = MultiPeerRtpSession(senderAPort, payloadType = 0)
        val senderB = MultiPeerRtpSession(senderBPort, payloadType = 0)
        val received = Collections.synchronizedSet(mutableSetOf<String>())
        val latchA = CountDownLatch(1)
        val latchB = CountDownLatch(1)
        receiver.listener = object : MultiPeerRtpSession.Listener {
            override fun onRtpReceived(peerId: String?, pcmSamples: ShortArray) {
                if (peerId == null || pcmSamples.isEmpty()) return
                received.add(peerId)
                if (peerId == "101") latchA.countDown()
                if (peerId == "102") latchB.countDown()
            }
        }

        try {
            receiver.start(
                listOf(
                    RtpPeerEndpoint("101", "127.0.0.1", senderAPort),
                    RtpPeerEndpoint("102", "127.0.0.1", mismatchedRegisteredPort)
                )
            )
            senderA.start(listOf(RtpPeerEndpoint("recv", "127.0.0.1", receiverPort)))
            senderB.start(listOf(RtpPeerEndpoint("recv", "127.0.0.1", receiverPort)))

            senderA.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { (it + 1).toShort() })
            assertTrue(latchA.await(3, TimeUnit.SECONDS), "matching peer 101 should be received")

            senderB.sendFrame(ShortArray(RtpSession.FRAME_SIZE) { (it + 2).toShort() })
            assertTrue(latchB.await(3, TimeUnit.SECONDS), "port-mismatched peer 102 should still be attributed")

            assertEquals(setOf("101", "102"), received)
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
