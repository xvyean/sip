package com.example.sip0.media

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * RTP session: sends and receives RTP packets over UDP.
 * Uses G.711 PCMU or PCMA codec for audio payload.
 */
class RtpSession(
    private val localPort: Int,
    private val payloadType: Int = 0  // 0=PCMU, 8=PCMA
) {
    companion object {
        private const val TAG = "RtpSession"
        private const val RTP_HEADER_SIZE = 12
        const val FRAME_SIZE = 160          // 20ms @ 8kHz
    }

    interface Listener {
        fun onRtpReceived(pcmSamples: ShortArray)
    }

    var listener: Listener? = null

    private var socket: DatagramSocket? = null
    private val running = AtomicBoolean(false)
    private var recvThread: Thread? = null
    private var remoteAddress: InetAddress? = null
    private var remotePort: Int = 0

    private var ssrc: Int = Random.nextInt()
    private var sequenceNumber: Int = Random.nextInt(0, 65536)
    private var timestamp: Long = Random.nextLong(0, 0xFFFFFFFFL)

    fun start(remoteIp: String, remotePort: Int) {
        this.remoteAddress = InetAddress.getByName(remoteIp)
        this.remotePort = remotePort
        socket = DatagramSocket(localPort)
        running.set(true)

        recvThread = thread(name = "rtp-recv", isDaemon = true) {
            val buf = ByteArray(2048)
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
    }

    fun stop() {
        running.set(false)
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        recvThread = null
    }

    /** Send one frame of 16-bit PCM (160 samples = 20ms @ 8kHz). */
    fun sendFrame(pcm: ShortArray) {
        val encoded = G711Codec.encode(payloadType, pcm, 0, pcm.size)
        val packet = buildRtpPacket(encoded)
        try {
            val addr = remoteAddress ?: return
            socket?.send(DatagramPacket(packet, packet.size, addr, remotePort))
        } catch (e: Exception) {
            Log.w(TAG, "RTP send failed: ${e.message}")
        }
        sequenceNumber = (sequenceNumber + 1) and 0xFFFF
        timestamp += FRAME_SIZE
    }

    private fun buildRtpPacket(payload: ByteArray): ByteArray {
        val packet = ByteArray(RTP_HEADER_SIZE + payload.size)
        // V=2, P=0, X=0, CC=0
        packet[0] = 0x80.toByte()
        // M=0, PT
        packet[1] = (payloadType and 0x7F).toByte()
        // Sequence number
        packet[2] = (sequenceNumber shr 8).toByte()
        packet[3] = (sequenceNumber and 0xFF).toByte()
        // Timestamp
        val ts = timestamp.toInt()
        packet[4] = (ts shr 24).toByte()
        packet[5] = (ts shr 16).toByte()
        packet[6] = (ts shr 8).toByte()
        packet[7] = (ts and 0xFF).toByte()
        // SSRC
        packet[8] = (ssrc shr 24).toByte()
        packet[9] = (ssrc shr 16).toByte()
        packet[10] = (ssrc shr 8).toByte()
        packet[11] = (ssrc and 0xFF).toByte()
        // Payload
        System.arraycopy(payload, 0, packet, RTP_HEADER_SIZE, payload.size)
        return packet
    }

    private fun processIncomingPacket(data: ByteArray, length: Int) {
        if (length < RTP_HEADER_SIZE) return
        val pt = data[1].toInt() and 0x7F
        val payloadOffset = RTP_HEADER_SIZE
        val payloadLen = length - payloadOffset
        if (payloadLen <= 0) return

        val decoded = G711Codec.decode(pt, data, payloadOffset, payloadLen)
        listener?.onRtpReceived(decoded)
    }
}
