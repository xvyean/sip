package com.example.sip0.desktop

import com.example.sip0.core.rtp.LowLatencyPcmMixer
import com.example.sip0.core.rtp.MultiPeerRtpSession
import com.example.sip0.core.rtp.RtpPeerEndpoint
import com.example.sip0.core.sip.SdpInfo
import com.example.sip0.messaging.contract.MediaEndpointDto
import java.awt.image.BufferedImage
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class DesktopGroupMediaPeer(
    val userId: String,
    val displayName: String,
    val endpoint: MediaEndpointDto,
    val sdp: SdpInfo
)

sealed interface DesktopGroupVideoEvent {
    data class Starting(val userId: String?) : DesktopGroupVideoEvent
    data class LocalCaptureStarted(val userId: String?) : DesktopGroupVideoEvent
    data class FirstRemoteFrameReceived(val userId: String?) : DesktopGroupVideoEvent
    data class Failed(
        val userId: String?,
        val stage: VideoFailureStage,
        val message: String
    ) : DesktopGroupVideoEvent
    data object Stopped : DesktopGroupVideoEvent
}

interface DesktopGroupCallMediaPort {
    val isMuted: Boolean
    val localPreview: StateFlow<BufferedImage?>
    val remotePreviews: StateFlow<Map<String, BufferedImage?>>
    val videoEvents: Flow<DesktopGroupVideoEvent>
    fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<DesktopGroupMediaPeer>
    ): MediaEndpointDto
    fun updatePeers(peers: List<DesktopGroupMediaPeer>): MediaEndpointDto?
    fun stopMedia()
    fun stopVideoMedia()
    fun setCameraEnabled(enabled: Boolean)
    fun toggleMute(): Boolean
}

class DesktopGroupRealtimeMediaPort(
    private val scope: CoroutineScope
) : DesktopGroupCallMediaPort {
    private val videoEngine = DesktopGroupVideoEngine()

    private var localEndpoint: MediaEndpointDto? = null
    private var audioEngine: DesktopAudioEngine? = null
    private var audioSession: MultiPeerRtpSession? = null
    private var audioMixer: LowLatencyPcmMixer? = null
    private val audioPlayoutRunning = AtomicBoolean(false)
    private var audioPlayoutThread: Thread? = null

    override val isMuted: Boolean
        get() = audioEngine?.isMuted ?: false

    override val localPreview: StateFlow<BufferedImage?> = videoEngine.localPreview
    override val remotePreviews: StateFlow<Map<String, BufferedImage?>> = videoEngine.remotePreviews
    override val videoEvents: Flow<DesktopGroupVideoEvent> = videoEngine.videoEvents

    override fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<DesktopGroupMediaPeer>
    ): MediaEndpointDto {
        logInfo("Starting group media local=${localEndpoint.describe()} peers=${peers.describePeers()}")
        this.localEndpoint = localEndpoint
        val actualEndpoint = localEndpoint.copy(
            audioPort = startOrUpdateAudio(localEndpoint, peers),
            videoPort = startOrUpdateVideo(localEndpoint, peers)
        )
        this.localEndpoint = actualEndpoint
        logInfo("Group media started actualLocal=${actualEndpoint.describe()}")
        return actualEndpoint
    }

    override fun updatePeers(peers: List<DesktopGroupMediaPeer>): MediaEndpointDto? {
        val local = localEndpoint ?: return null
        logInfo("Updating group media peers=${peers.describePeers()}")
        val actualEndpoint = local.copy(
            audioPort = startOrUpdateAudio(local, peers),
            videoPort = startOrUpdateVideo(local, peers)
        )
        localEndpoint = actualEndpoint
        logInfo("Group media updated actualLocal=${actualEndpoint.describe()}")
        return actualEndpoint
    }

    override fun stopMedia() {
        logInfo("Stopping group media")
        stopAudio()
        stopVideoMedia()
        localEndpoint = null
    }

    override fun stopVideoMedia() {
        logInfo("Stopping group video media")
        videoEngine.stop()
    }

    override fun setCameraEnabled(enabled: Boolean) {
        logInfo("Setting group camera enabled=$enabled")
        videoEngine.setCameraEnabled(enabled)
    }

    override fun toggleMute(): Boolean {
        val next = !(audioEngine?.isMuted ?: false)
        audioEngine?.isMuted = next
        return next
    }

    private fun startOrUpdateAudio(localEndpoint: MediaEndpointDto, peers: List<DesktopGroupMediaPeer>): Int {
        if (peers.isEmpty()) {
            stopAudio()
            return localEndpoint.audioPort
        }
        val endpoints = peers.map { peer ->
            RtpPeerEndpoint(peer.userId, peer.sdp.ip, peer.sdp.audioPort)
        }
        logInfo("Starting/updating group audio local=${localEndpoint.audioPort} peers=${endpoints.describeRtpPeers()}")
        val session = audioSession
        if (session != null) {
            session.updatePeers(endpoints)
            return session.boundLocalPort.takeIf { it > 0 } ?: localEndpoint.audioPort
        }

        val codec = peers.firstOrNull()?.sdp?.preferredCodec() ?: SdpInfo.CodecInfo(0, "PCMU", 8000)
        val nextSession = MultiPeerRtpSession(localEndpoint.audioPort, codec.payloadType)
        val nextAudio = DesktopAudioEngine()
        val nextMixer = LowLatencyPcmMixer()
        nextAudio.captureCallback = object : DesktopAudioEngine.CaptureCallback {
            override fun onCaptured(pcm: ShortArray) {
                nextSession.sendFrame(pcm)
            }
        }
        nextSession.listener = object : MultiPeerRtpSession.Listener {
            override fun onRtpReceived(peerId: String?, pcmSamples: ShortArray) {
                nextMixer.offer(peerId, pcmSamples)
            }
        }
        nextSession.start(endpoints)
        nextAudio.start()
        startAudioPlayout(nextAudio, nextMixer)
        audioSession = nextSession
        audioEngine = nextAudio
        audioMixer = nextMixer
        return nextSession.boundLocalPort.takeIf { it > 0 } ?: localEndpoint.audioPort
    }

    private fun startOrUpdateVideo(localEndpoint: MediaEndpointDto, peers: List<DesktopGroupMediaPeer>): Int {
        val videoPeers = peers.filter { it.sdp.hasVideo() }
        if (videoPeers.isEmpty()) {
            stopVideoMedia()
            return localEndpoint.videoPort
        }
        logInfo("Starting/updating group video local=${localEndpoint.videoPort} peers=${videoPeers.describePeers()}")
        return videoEngine.start(localEndpoint.videoPort, videoPeers)
    }

    private fun stopAudio() {
        logInfo("Stopping group audio")
        stopAudioPlayout()
        runCatching { audioEngine?.stop() }
        runCatching { audioSession?.stop() }
        audioMixer?.clear()
        audioEngine = null
        audioSession = null
        audioMixer = null
    }

    private fun startAudioPlayout(audio: DesktopAudioEngine, mixer: LowLatencyPcmMixer) {
        if (!audioPlayoutRunning.compareAndSet(false, true)) return
        audioPlayoutThread = thread(name = "desktop-group-audio-playout", isDaemon = true) {
            while (audioPlayoutRunning.get()) {
                val frame = mixer.takeMixedFrame()
                if (frame != null) {
                    audio.play(frame)
                } else {
                    Thread.sleep(5)
                }
            }
        }
    }

    private fun stopAudioPlayout() {
        audioPlayoutRunning.set(false)
        audioPlayoutThread = null
    }

    private fun MediaEndpointDto.describe(): String {
        return "$userId@$ip:$audioPort/$videoPort"
    }

    private fun List<DesktopGroupMediaPeer>.describePeers(): String {
        if (isEmpty()) return "[]"
        return joinToString(prefix = "[", postfix = "]") { peer ->
            "${peer.userId}@${peer.sdp.ip}:${peer.sdp.audioPort}/${peer.sdp.videoPort}"
        }
    }

    private fun List<RtpPeerEndpoint>.describeRtpPeers(): String {
        if (isEmpty()) return "[]"
        return joinToString(prefix = "[", postfix = "]") { peer ->
            "${peer.peerId}@${peer.ip}:${peer.port}"
        }
    }

    private fun logInfo(message: String) {
        println("DesktopGroupRealtimeMediaPort: $message")
    }
}
