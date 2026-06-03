package com.example.sip0.media

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.random.Random

class VideoRtpSession(
    private val localPort: Int,
    private val payloadType: Int = 96
) {

    companion object {
        private const val TAG = "VideoRtpSession"
        private const val RTP_HEADER_SIZE = 12
        private const val MAX_FUA_PENDING_FRAGMENTS = 64
        const val MAX_RTP_PAYLOAD = 1200
        const val CLOCK_RATE = 90000
    }

    interface Listener {
        fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long)
    }

    var listener: Listener? = null

    private var socket: DatagramSocket? = null
    private val running = AtomicBoolean(false)
    private var recvThread: Thread? = null
    private var remoteAddress: InetAddress? = null
    private var remotePort: Int = 0

    private var ssrc: Int = Random.nextInt()
    private var sequenceNumber: Int = Random.nextInt(0, 65536)
    private val sentPackets = AtomicLong(0)
    private val firstSentPacketNanos = AtomicLong(0L)

    private data class FuaAssembly(
        val reconstructedHeader: Byte,
        val timestampUs: Long,
        val rtpTimestamp: Long,
        val startSequence: Int,
        val fragments: MutableMap<Int, ByteArray> = mutableMapOf(),
        var endSequence: Int? = null
    )

    private var fuaAssembly: FuaAssembly? = null

    fun start(remoteIp: String, remotePort: Int) {
        this.remoteAddress = InetAddress.getByName(remoteIp)
        this.remotePort = remotePort
        socket = DatagramSocket(localPort).apply {
            receiveBufferSize = 1 shl 20
            sendBufferSize = 1 shl 20
        }
        running.set(true)

        recvThread = thread(name = "vrtp-recv", isDaemon = true) {
            val buf = ByteArray(65536)
            while (running.get()) {
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    socket?.receive(pkt) ?: break
                    processIncomingPacket(pkt.data, pkt.length)
                } catch (_: Exception) {
                    if (!running.get()) break
                }
            }
        }

        Log.i(TAG, "VideoRtpSession started on port $localPort -> $remoteIp:$remotePort")
    }

    fun stop() {
        running.set(false)
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        recvThread = null
        resetFuaBuffer()
        Log.i(TAG, "VideoRtpSession stopped")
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
        sendPacket(packet)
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

            sendPacket(packet)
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

    private fun sendPacket(packet: ByteArray) {
        try {
            val addr = remoteAddress ?: return
            socket?.send(DatagramPacket(packet, packet.size, addr, remotePort))
            val count = sentPackets.incrementAndGet()
            val now = System.nanoTime()
            firstSentPacketNanos.compareAndSet(0L, now)
            if (count <= 5 || count % 120L == 0L) {
                val elapsedSeconds = ((now - firstSentPacketNanos.get()) / 1_000_000_000.0)
                    .coerceAtLeast(0.001)
                val rate = count / elapsedSeconds
                val payloadType = packet[1].toInt() and 0x7F
                val marker = (packet[1].toInt() and 0x80) != 0
                val sequence = ((packet[2].toInt() and 0xFF) shl 8) or
                    (packet[3].toInt() and 0xFF)
                val nalType = if (packet.size > RTP_HEADER_SIZE) {
                    packet[RTP_HEADER_SIZE].toInt() and 0x1F
                } else {
                    -1
                }
                Log.i(
                    TAG,
                    "Video RTP sent count=$count bytes=${packet.size} to=${addr.hostAddress}:$remotePort " +
                        "rate=${"%.1f".format(rate)}/s payloadType=$payloadType marker=$marker " +
                        "sequence=$sequence nalType=$nalType"
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Video RTP send failed: ${e.message}")
        }
    }

    private fun processIncomingPacket(data: ByteArray, length: Int) {
        if (length < RTP_HEADER_SIZE + 1) return

        val sequence = ((data[2].toInt() and 0xFF) shl 8) or
            (data[3].toInt() and 0xFF)
        val rtpTimestamp = ((data[4].toLong() and 0xFF) shl 24) or
            ((data[5].toLong() and 0xFF) shl 16) or
            ((data[6].toLong() and 0xFF) shl 8) or
            (data[7].toLong() and 0xFF)
        val timestampUs = rtpTimestamp * 1_000_000 / CLOCK_RATE

        val payloadOffset = RTP_HEADER_SIZE
        val payloadLen = length - payloadOffset
        if (payloadLen <= 0) return

        val firstByte = data[payloadOffset].toInt() and 0xFF
        val nalType = firstByte and 0x1F

        when {
            nalType in 1..23 -> {
                resetFuaBuffer("interrupted by single NAL type $nalType")
                val nal = ByteArray(payloadLen)
                System.arraycopy(data, payloadOffset, nal, 0, payloadLen)
                listener?.onVideoNalReceived(nal, timestampUs)
            }

            nalType == 24 -> {
                resetFuaBuffer("interrupted by STAP-A")
                var pos = payloadOffset + 1
                while (pos + 2 < length) {
                    val nalSize =
                        ((data[pos].toInt() and 0xFF) shl 8) or
                            (data[pos + 1].toInt() and 0xFF)
                    pos += 2
                    if (pos + nalSize > length) break
                    val nal = ByteArray(nalSize)
                    System.arraycopy(data, pos, nal, 0, nalSize)
                    listener?.onVideoNalReceived(nal, timestampUs)
                    pos += nalSize
                }
            }

            nalType == 28 -> {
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

                    resetFuaBuffer("interrupted by new FU-A start")
                    fuaAssembly = FuaAssembly(
                        reconstructedHeader = reconstructedHeader,
                        timestampUs = timestampUs,
                        rtpTimestamp = rtpTimestamp,
                        startSequence = sequence
                    ).also { assembly ->
                        assembly.fragments[sequence] = fragmentData
                        if (endBit) {
                            assembly.endSequence = sequence
                        }
                    }
                    if (endBit) {
                        emitCompleteFuaIfReady()
                    }
                } else if (fuaAssembly != null) {
                    val assembly = fuaAssembly ?: return
                    if (rtpTimestamp != assembly.rtpTimestamp) {
                        resetFuaBuffer("FU-A timestamp changed")
                        return
                    }
                    val fragmentData = ByteArray(payloadLen - 2)
                    System.arraycopy(data, payloadOffset + 2, fragmentData, 0, payloadLen - 2)

                    assembly.fragments[sequence] = fragmentData
                    if (endBit) {
                        assembly.endSequence = sequence
                    }
                    if (assembly.fragments.size > MAX_FUA_PENDING_FRAGMENTS) {
                        resetFuaBuffer("FU-A reorder window overflow")
                        return
                    }
                    emitCompleteFuaIfReady()
                } else {
                    logDebug("Dropping FU-A fragment without start sequence=$sequence")
                }
            }

            else -> {
                logDebug("Ignoring RTP NAL type: $nalType")
            }
        }
    }

    private fun resetFuaBuffer(reason: String? = null) {
        if (reason != null && fuaAssembly != null) {
            logDebug("Dropping incomplete FU-A: $reason")
        }
        fuaAssembly = null
    }

    private fun emitCompleteFuaIfReady() {
        val assembly = fuaAssembly ?: return
        val endSequence = assembly.endSequence ?: return
        val orderedSequences = sequenceRange(assembly.startSequence, endSequence)
        if (orderedSequences.any { sequence -> assembly.fragments[sequence] == null }) {
            return
        }

        val payloadSize = orderedSequences.sumOf { sequence -> assembly.fragments.getValue(sequence).size }
        val nal = ByteArray(1 + payloadSize)
        nal[0] = assembly.reconstructedHeader
        var offset = 1
        orderedSequences.forEach { sequence ->
            val fragment = assembly.fragments.getValue(sequence)
            System.arraycopy(fragment, 0, nal, offset, fragment.size)
            offset += fragment.size
        }

        listener?.onVideoNalReceived(nal, assembly.timestampUs)
        resetFuaBuffer()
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

    private fun logDebug(message: String) {
        try {
            Log.d(TAG, message)
        } catch (_: RuntimeException) {
            // JVM unit tests do not provide android.util.Log.
        }
    }
}
