package com.example.sip0.core.rtp

import java.net.DatagramPacket
import java.net.BindException
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.random.Random

class MultiPeerVideoRtpSession(
    private val localPort: Int,
    private val payloadType: Int = 96
) {
    companion object {
        private const val TAG = "MultiPeerVideoRtpSession"
        private const val RTP_HEADER_SIZE = 12
        private const val MAX_FUA_PENDING_FRAGMENTS = 64
        const val MAX_RTP_PAYLOAD = 1400
        const val CLOCK_RATE = 90000
    }

    interface Listener {
        fun onVideoNalReceived(peerId: String?, nalData: ByteArray, timestampUs: Long)
    }

    private data class ResolvedPeer(
        val peerId: String,
        val address: InetAddress,
        val port: Int
    ) {
        val sourceKey: String = "${address.hostAddress}:$port"
    }

    private data class FuaAssembly(
        val reconstructedHeader: Byte,
        val timestampUs: Long,
        val rtpTimestamp: Long,
        val startSequence: Int,
        val fragments: MutableMap<Int, ByteArray> = mutableMapOf(),
        var endSequence: Int? = null
    )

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
    private val fuaAssemblies = mutableMapOf<String, FuaAssembly>()

    // Learned SSRC -> peerId attribution. Demuxing by source IP:port alone is fragile in
    // multi-party calls (a peer may send from an ephemeral fallback port or a different
    // interface than it advertised), so once a stream is confidently attributed to a peer
    // we pin its SSRC and keep delivering it there for the rest of the session.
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
        recvThread = thread(name = "multi-vrtp-recv", isDaemon = true) {
            val buffer = ByteArray(65536)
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
        Log.i(TAG, "Multi-peer video RTP started on port $boundLocalPort")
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
        fuaAssemblies.clear()
        ssrcToPeerId.clear()
        Log.i(TAG, "Multi-peer video RTP stopped")
    }

    fun sendNalUnit(
        nalData: ByteArray,
        presentationTimeUs: Long,
        isLastNalOfFrame: Boolean
    ) {
        if (nalData.isEmpty()) return
        val rtpTimestamp = toRtpTimestamp(presentationTimeUs)
        if (nalData.size <= MAX_RTP_PAYLOAD) {
            sendSingleNal(nalData, isLastNalOfFrame, rtpTimestamp)
        } else {
            sendFuA(nalData, isLastNalOfFrame, rtpTimestamp)
        }
    }

    private fun sendSingleNal(nalData: ByteArray, marker: Boolean, rtpTimestamp: Long) {
        val packet = ByteArray(RTP_HEADER_SIZE + nalData.size)
        writeRtpHeader(packet, marker, rtpTimestamp)
        System.arraycopy(nalData, 0, packet, RTP_HEADER_SIZE, nalData.size)
        sendPacketToPeers(packet)
        sequenceNumber = (sequenceNumber + 1) and 0xFFFF
    }

    private fun sendFuA(nalData: ByteArray, marker: Boolean, rtpTimestamp: Long) {
        val nalHeader = nalData[0].toInt() and 0xFF
        val fnri = nalHeader and 0xE0
        val nalType = nalHeader and 0x1F
        val fuIndicator = (fnri or 28).toByte()
        val maxPayload = MAX_RTP_PAYLOAD - 2
        var offset = 1
        var isStart = true

        while (offset < nalData.size) {
            val remaining = nalData.size - offset
            val chunkSize = minOf(remaining, maxPayload)
            val isEnd = offset + chunkSize >= nalData.size
            var fuHeader = nalType
            if (isStart) fuHeader = fuHeader or 0x80
            if (isEnd) fuHeader = fuHeader or 0x40

            val packet = ByteArray(RTP_HEADER_SIZE + 2 + chunkSize)
            writeRtpHeader(packet, marker && isEnd, rtpTimestamp)
            packet[RTP_HEADER_SIZE] = fuIndicator
            packet[RTP_HEADER_SIZE + 1] = fuHeader.toByte()
            System.arraycopy(nalData, offset, packet, RTP_HEADER_SIZE + 2, chunkSize)
            sendPacketToPeers(packet)
            sequenceNumber = (sequenceNumber + 1) and 0xFFFF

            offset += chunkSize
            isStart = false
        }
    }

    private fun writeRtpHeader(packet: ByteArray, marker: Boolean, rtpTimestamp: Long) {
        packet[0] = 0x80.toByte()
        packet[1] = ((if (marker) 0x80 else 0) or (payloadType and 0x7F)).toByte()
        packet[2] = (sequenceNumber shr 8).toByte()
        packet[3] = (sequenceNumber and 0xFF).toByte()

        val ts = (rtpTimestamp and 0xFFFFFFFFL).toInt()
        packet[4] = (ts shr 24).toByte()
        packet[5] = (ts shr 16).toByte()
        packet[6] = (ts shr 8).toByte()
        packet[7] = (ts and 0xFF).toByte()

        packet[8] = (ssrc shr 24).toByte()
        packet[9] = (ssrc shr 16).toByte()
        packet[10] = (ssrc shr 8).toByte()
        packet[11] = (ssrc and 0xFF).toByte()
    }

    private fun toRtpTimestamp(presentationTimeUs: Long): Long {
        return (presentationTimeUs * CLOCK_RATE) / 1_000_000L
    }

    private fun sendPacketToPeers(packet: ByteArray) {
        peers.forEach { peer ->
            try {
                socket?.send(DatagramPacket(packet, packet.size, peer.address, peer.port))
            } catch (e: Exception) {
                Log.w(TAG, "Video RTP send failed to ${peer.peerId}: ${e.message}")
            }
        }
    }

    private fun bindSocket(requestedPort: Int): DatagramSocket {
        return try {
            DatagramSocket(requestedPort)
        } catch (error: BindException) {
            if (requestedPort == 0) throw error
            Log.w(TAG, "Video RTP port $requestedPort is busy; binding ephemeral fallback")
            DatagramSocket(0)
        }
    }

    private fun readSsrc(data: ByteArray): Int {
        return ((data[8].toInt() and 0xFF) shl 24) or
            ((data[9].toInt() and 0xFF) shl 16) or
            ((data[10].toInt() and 0xFF) shl 8) or
            (data[11].toInt() and 0xFF)
    }

    /**
     * Resolves which configured peer an incoming packet belongs to. Source IP:port is the
     * most reliable signal when symmetric RTP holds, but in real multi-party calls a peer's
     * actual source port can differ from the port it advertised (ephemeral-bind fallback,
     * rebind, NAT) and a multi-homed host may egress from a different interface than it
     * advertised. So we fall back progressively and pin the SSRC once attributed, which
     * keeps that stream stable for the rest of the session.
     */
    private fun resolvePeerId(sourceKey: String, sourceIp: String, ssrc: Int): String? {
        val currentPeers = peers
        // 1. Already attributed: keep the stream on its peer while that peer is still present.
        ssrcToPeerId[ssrc]?.let { pinned ->
            if (currentPeers.any { it.peerId == pinned }) return pinned
            ssrcToPeerId.remove(ssrc)
        }
        val pinnedPeerIds = ssrcToPeerId.values.toSet()
        val unpinned = currentPeers.filter { it.peerId !in pinnedPeerIds }
        val resolved = currentPeers.firstOrNull { it.sourceKey == sourceKey }
            // Same IP, different port (ephemeral fallback / rebind): unambiguous IP match.
            ?: unpinned.singleOrNull { it.address.hostAddress == sourceIp }
            // The odd one out: every other peer is attributed, so the remaining stream must
            // belong to the only remaining peer (generalises the old single-peer fallback).
            ?: unpinned.singleOrNull()
        val peerId = resolved?.peerId ?: return null
        ssrcToPeerId[ssrc] = peerId
        return peerId
    }

    private fun processIncomingPacket(packet: DatagramPacket) {
        val data = packet.data
        val length = packet.length
        if (length < RTP_HEADER_SIZE + 1) return

        val sequence = ((data[2].toInt() and 0xFF) shl 8) or
            (data[3].toInt() and 0xFF)
        val rtpTimestamp = ((data[4].toLong() and 0xFF) shl 24) or
            ((data[5].toLong() and 0xFF) shl 16) or
            ((data[6].toLong() and 0xFF) shl 8) or
            (data[7].toLong() and 0xFF)
        val timestampUs = rtpTimestamp * 1_000_000 / CLOCK_RATE
        val sourceIp = packet.address.hostAddress
        val sourceKey = "$sourceIp:${packet.port}"
        val peerId = resolvePeerId(sourceKey, sourceIp, readSsrc(data))

        val payloadOffset = RTP_HEADER_SIZE
        val payloadLen = length - payloadOffset
        if (payloadLen <= 0) return

        val firstByte = data[payloadOffset].toInt() and 0xFF
        val nalType = firstByte and 0x1F
        when {
            nalType in 1..23 -> {
                fuaAssemblies.remove(sourceKey)
                val nal = ByteArray(payloadLen)
                System.arraycopy(data, payloadOffset, nal, 0, payloadLen)
                listener?.onVideoNalReceived(peerId, nal, timestampUs)
            }

            nalType == 24 -> {
                fuaAssemblies.remove(sourceKey)
                var pos = payloadOffset + 1
                while (pos + 2 < length) {
                    val nalSize =
                        ((data[pos].toInt() and 0xFF) shl 8) or
                            (data[pos + 1].toInt() and 0xFF)
                    pos += 2
                    if (pos + nalSize > length) break
                    val nal = ByteArray(nalSize)
                    System.arraycopy(data, pos, nal, 0, nalSize)
                    listener?.onVideoNalReceived(peerId, nal, timestampUs)
                    pos += nalSize
                }
            }

            nalType == 28 -> processFuA(
                data = data,
                length = length,
                payloadOffset = payloadOffset,
                payloadLen = payloadLen,
                sequence = sequence,
                rtpTimestamp = rtpTimestamp,
                timestampUs = timestampUs,
                sourceKey = sourceKey,
                peerId = peerId,
                firstByte = firstByte
            )
        }
    }

    private fun processFuA(
        data: ByteArray,
        length: Int,
        payloadOffset: Int,
        payloadLen: Int,
        sequence: Int,
        rtpTimestamp: Long,
        timestampUs: Long,
        sourceKey: String,
        peerId: String?,
        firstByte: Int
    ) {
        if (payloadLen < 2) return
        val fuHeader = data[payloadOffset + 1].toInt() and 0xFF
        val startBit = (fuHeader and 0x80) != 0
        val endBit = (fuHeader and 0x40) != 0
        val origNalType = fuHeader and 0x1F
        val fnri = firstByte and 0xE0

        if (startBit) {
            val reconstructedHeader = (fnri or origNalType).toByte()
            val fragmentData = ByteArray(payloadLen - 2)
            System.arraycopy(data, payloadOffset + 2, fragmentData, 0, payloadLen - 2)
            fuaAssemblies[sourceKey] = FuaAssembly(
                reconstructedHeader = reconstructedHeader,
                timestampUs = timestampUs,
                rtpTimestamp = rtpTimestamp,
                startSequence = sequence
            ).also { assembly ->
                assembly.fragments[sequence] = fragmentData
                if (endBit) assembly.endSequence = sequence
            }
            if (endBit) emitCompleteFuaIfReady(sourceKey, peerId)
            return
        }

        val assembly = fuaAssemblies[sourceKey] ?: return
        if (rtpTimestamp != assembly.rtpTimestamp) {
            fuaAssemblies.remove(sourceKey)
            return
        }
        val fragmentData = ByteArray(payloadLen - 2)
        System.arraycopy(data, payloadOffset + 2, fragmentData, 0, payloadLen - 2)
        assembly.fragments[sequence] = fragmentData
        if (endBit) assembly.endSequence = sequence
        if (assembly.fragments.size > MAX_FUA_PENDING_FRAGMENTS) {
            fuaAssemblies.remove(sourceKey)
            return
        }
        emitCompleteFuaIfReady(sourceKey, peerId)
    }

    private fun emitCompleteFuaIfReady(sourceKey: String, peerId: String?) {
        val assembly = fuaAssemblies[sourceKey] ?: return
        val endSequence = assembly.endSequence ?: return
        val orderedSequences = sequenceRange(assembly.startSequence, endSequence)
        if (orderedSequences.any { sequence -> assembly.fragments[sequence] == null }) return

        val payloadSize = orderedSequences.sumOf { sequence -> assembly.fragments.getValue(sequence).size }
        val nal = ByteArray(1 + payloadSize)
        nal[0] = assembly.reconstructedHeader
        var offset = 1
        orderedSequences.forEach { sequence ->
            val fragment = assembly.fragments.getValue(sequence)
            System.arraycopy(fragment, 0, nal, offset, fragment.size)
            offset += fragment.size
        }
        listener?.onVideoNalReceived(peerId, nal, assembly.timestampUs)
        fuaAssemblies.remove(sourceKey)
    }

    private fun sequenceRange(start: Int, end: Int): List<Int> {
        val result = mutableListOf<Int>()
        var current = start
        while (true) {
            result += current
            if (current == end) break
            current = (current + 1) and 0xFFFF
            if (result.size > MAX_FUA_PENDING_FRAGMENTS) break
        }
        return result
    }
}
