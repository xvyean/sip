package com.example.sip0.core.rtp

import java.net.DatagramPacket
import java.net.BindException
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.random.Random

data class RtpPeerEndpoint(
    val peerId: String,
    val ip: String,
    val port: Int
)

class MultiPeerRtpSession(
    private val localPort: Int,
    private val payloadType: Int = 0
) {
    companion object {
        private const val TAG = "MultiPeerRtpSession"
        private const val RTP_HEADER_SIZE = 12
    }

    interface Listener {
        fun onRtpReceived(peerId: String?, pcmSamples: ShortArray)
    }

    private data class ResolvedPeer(
        val peerId: String,
        val address: InetAddress,
        val port: Int
    ) {
        val sourceKey: String = "${address.hostAddress}:$port"
    }

    var listener: Listener? = null

    @Volatile
    var boundLocalPort: Int = 0
        private set

    private var socket: DatagramSocket? = null
    private val running = AtomicBoolean(false)
    private var recvThread: Thread? = null

    @Volatile
    private var peers: List<ResolvedPeer> = emptyList()

    private var ssrc: Int = Random.nextInt()
    private var sequenceNumber: Int = Random.nextInt(0, 65536)
    private var timestamp: Long = Random.nextLong(0, 0xFFFFFFFFL)

    // Learned SSRC -> peerId attribution; see MultiPeerVideoRtpSession for the rationale.
    // Demuxing by source IP:port alone is fragile in multi-party calls, so once a stream is
    // confidently attributed we pin its SSRC and keep delivering it there for the session.
    private val ssrcToPeerId = ConcurrentHashMap<Int, String>()

    fun start(initialPeers: List<RtpPeerEndpoint> = emptyList()) {
        if (running.get()) {
            updatePeers(initialPeers)
            return
        }
        updatePeers(initialPeers)
        val boundSocket = bindSocket(localPort)
        socket = boundSocket
        boundLocalPort = boundSocket.localPort
        running.set(true)
        recvThread = thread(name = "multi-rtp-recv", isDaemon = true) {
            val buffer = ByteArray(2048)
            while (running.get()) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket?.receive(packet) ?: break
                    processIncomingPacket(packet)
                } catch (_: Exception) {
                    if (!running.get()) break
                }
            }
        }
    }

    fun updatePeers(nextPeers: List<RtpPeerEndpoint>) {
        peers = nextPeers.map { peer ->
            ResolvedPeer(
                peerId = peer.peerId,
                address = InetAddress.getByName(peer.ip),
                port = peer.port
            )
        }
        val activeIds = peers.mapTo(mutableSetOf()) { it.peerId }
        ssrcToPeerId.entries.removeAll { it.value !in activeIds }
    }

    fun stop() {
        running.set(false)
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        boundLocalPort = 0
        recvThread = null
        peers = emptyList()
        ssrcToPeerId.clear()
    }

    fun sendFrame(pcm: ShortArray) {
        val currentPeers = peers
        if (currentPeers.isEmpty()) return
        val encoded = G711Codec.encode(payloadType, pcm, 0, pcm.size)
        val packet = buildRtpPacket(encoded)
        currentPeers.forEach { peer ->
            try {
                socket?.send(DatagramPacket(packet, packet.size, peer.address, peer.port))
            } catch (e: Exception) {
                Log.w(TAG, "RTP send failed to ${peer.peerId}: ${e.message}")
            }
        }
        sequenceNumber = (sequenceNumber + 1) and 0xFFFF
        timestamp += RtpSession.FRAME_SIZE
    }

    private fun buildRtpPacket(payload: ByteArray): ByteArray {
        val packet = ByteArray(RTP_HEADER_SIZE + payload.size)
        packet[0] = 0x80.toByte()
        packet[1] = (payloadType and 0x7F).toByte()
        packet[2] = (sequenceNumber shr 8).toByte()
        packet[3] = (sequenceNumber and 0xFF).toByte()

        val ts = timestamp.toInt()
        packet[4] = (ts shr 24).toByte()
        packet[5] = (ts shr 16).toByte()
        packet[6] = (ts shr 8).toByte()
        packet[7] = (ts and 0xFF).toByte()

        packet[8] = (ssrc shr 24).toByte()
        packet[9] = (ssrc shr 16).toByte()
        packet[10] = (ssrc shr 8).toByte()
        packet[11] = (ssrc and 0xFF).toByte()
        System.arraycopy(payload, 0, packet, RTP_HEADER_SIZE, payload.size)
        return packet
    }

    private fun processIncomingPacket(packet: DatagramPacket) {
        if (packet.length < RTP_HEADER_SIZE) return
        val payloadType = packet.data[1].toInt() and 0x7F
        val payloadOffset = RTP_HEADER_SIZE
        val payloadLen = packet.length - payloadOffset
        if (payloadLen <= 0) return

        val sourceIp = packet.address.hostAddress
        val peerId = resolvePeerId("$sourceIp:${packet.port}", sourceIp, readSsrc(packet.data))
        val decoded = G711Codec.decode(payloadType, packet.data, payloadOffset, payloadLen)
        listener?.onRtpReceived(peerId, decoded)
    }

    private fun readSsrc(data: ByteArray): Int {
        return ((data[8].toInt() and 0xFF) shl 24) or
            ((data[9].toInt() and 0xFF) shl 16) or
            ((data[10].toInt() and 0xFF) shl 8) or
            (data[11].toInt() and 0xFF)
    }

    /**
     * Resolves which configured peer a packet belongs to, tolerating a source port that
     * differs from the advertised one (ephemeral-bind fallback, rebind, NAT) and a
     * multi-homed sender egressing from a different interface. Once attributed, the SSRC is
     * pinned so the stream stays stable. See MultiPeerVideoRtpSession.resolvePeerId.
     */
    private fun resolvePeerId(sourceKey: String, sourceIp: String, ssrc: Int): String? {
        val currentPeers = peers
        ssrcToPeerId[ssrc]?.let { pinned ->
            if (currentPeers.any { it.peerId == pinned }) return pinned
            ssrcToPeerId.remove(ssrc)
        }
        val pinnedPeerIds = ssrcToPeerId.values.toSet()
        val unpinned = currentPeers.filter { it.peerId !in pinnedPeerIds }
        val resolved = currentPeers.firstOrNull { it.sourceKey == sourceKey }
            ?: unpinned.singleOrNull { it.address.hostAddress == sourceIp }
            ?: unpinned.singleOrNull()
        val peerId = resolved?.peerId ?: return null
        ssrcToPeerId[ssrc] = peerId
        return peerId
    }

    private fun bindSocket(requestedPort: Int): DatagramSocket {
        return try {
            DatagramSocket(requestedPort)
        } catch (error: BindException) {
            if (requestedPort == 0) throw error
            Log.w(TAG, "RTP port $requestedPort is busy; binding ephemeral fallback")
            DatagramSocket(0)
        }
    }
}
