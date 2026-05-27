package com.example.sip0.call

import android.content.Context
import android.util.Log
import android.view.Surface
import com.example.sip0.core.rtp.MultiPeerRtpSession
import com.example.sip0.core.rtp.MultiPeerVideoRtpSession
import com.example.sip0.core.rtp.RtpPeerEndpoint
import com.example.sip0.data.remote.dto.MediaEndpointDto
import com.example.sip0.messaging.contract.LiveKitJoinInfoDto
import com.example.sip0.media.CameraEngine
import com.example.sip0.media.GlFrameRenderer
import com.example.sip0.media.H264BootstrapNalCache
import com.example.sip0.media.VideoDecoder
import com.example.sip0.media.VideoEncoder
import com.example.sip0.sip.SdpInfo
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class AndroidGroupMediaPeer(
    val userId: String,
    val displayName: String,
    val endpoint: MediaEndpointDto,
    val sdp: SdpInfo
)

sealed interface GroupVideoSessionEvent {
    data object Starting : GroupVideoSessionEvent
    data object LocalCaptureStarted : GroupVideoSessionEvent
    data class FirstRemoteFrameReceived(val userId: String) : GroupVideoSessionEvent
    data class Failed(
        val userId: String?,
        val stage: VideoFailureStage,
        val message: String
    ) : GroupVideoSessionEvent
    data object Stopped : GroupVideoSessionEvent
}

interface AndroidGroupCallMediaPort {
    val isMuted: Boolean
    val videoEvents: Flow<GroupVideoSessionEvent>
    fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<AndroidGroupMediaPeer>,
        liveKit: LiveKitJoinInfoDto? = null
    ): MediaEndpointDto
    fun updatePeers(peers: List<AndroidGroupMediaPeer>, liveKit: LiveKitJoinInfoDto? = null): MediaEndpointDto?
    fun attachPreviewSurface(previewSurface: Surface)
    fun attachRemoteSurface(userId: String, surface: Surface)
    fun detachRemoteSurface(userId: String)
    fun stopMedia()
    fun stopVideoMedia()
    fun setCameraEnabled(enabled: Boolean)
    fun switchCamera()
    fun toggleMute(): Boolean
}

class AndroidGroupCallMediaAdapter(
    context: Context
) : AndroidGroupCallMediaPort {
    companion object {
        private const val TAG = "AndroidGroupCallMedia"
    }

    private data class RemoteVideoDecoderSlot(
        val userId: String,
        val surface: Surface,
        val decoder: VideoDecoder,
        val firstFrameReceived: AtomicBoolean = AtomicBoolean(false)
    )

    private val appContext = context.applicationContext
    private val _videoEvents = MutableSharedFlow<GroupVideoSessionEvent>(
        replay = 1,
        extraBufferCapacity = 32
    )
    override val videoEvents: Flow<GroupVideoSessionEvent> = _videoEvents.asSharedFlow()

    private var localEndpoint: MediaEndpointDto? = null
    private var peers: List<AndroidGroupMediaPeer> = emptyList()

    private val audioController = GroupAudioMediaController(
        audioEngineFactory = { AndroidAudioEnginePort() },
        rtpSessionFactory = { localPort, payloadType ->
            MultiPeerAudioRtpSessionPort(MultiPeerRtpSession(localPort, payloadType))
        },
        onFailure = { error ->
            Log.w(TAG, "Group audio startup failed: ${error.message}")
            failVideo(null, VideoFailureStage.AUDIO, error.readableMessage("Failed to start group audio"))
        }
    )

    private var cameraEngine: CameraEngine? = null
    private var cameraInputSurface: Surface? = null
    private var cameraPreviewSurface: Surface? = null
    private var glFrameRenderer: GlFrameRenderer? = null
    private var videoEncoder: VideoEncoder? = null
    private var videoSession: MultiPeerVideoRtpSession? = null
    private val decodersByUserId = mutableMapOf<String, RemoteVideoDecoderSlot>()
    private val remoteSurfacesByUserId = mutableMapOf<String, Surface>()
    private val bootstrapCachesByUserId = mutableMapOf<String, H264BootstrapNalCache>()
    private val localCameraEnabled = AtomicBoolean(true)
    private val localCaptureStarted = AtomicBoolean(false)
    private val videoStarted = AtomicBoolean(false)
    private val localCaptureRunning = AtomicBoolean(false)
    private val previewAttachmentCoordinator = PreviewAttachmentCoordinator<Surface>()

    override val isMuted: Boolean
        get() = audioController.isMuted

    @Synchronized
    override fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<AndroidGroupMediaPeer>,
        liveKit: LiveKitJoinInfoDto?
    ): MediaEndpointDto {
        this.localEndpoint = localEndpoint
        this.peers = peers
        val actualEndpoint = localEndpoint.copy(
            audioPort = startOrUpdateAudio(localEndpoint, peers),
            videoPort = startOrUpdateVideo(localEndpoint, peers)
        )
        this.localEndpoint = actualEndpoint
        return actualEndpoint
    }

    @Synchronized
    override fun updatePeers(peers: List<AndroidGroupMediaPeer>, liveKit: LiveKitJoinInfoDto?): MediaEndpointDto? {
        this.peers = peers
        val local = localEndpoint ?: return null
        val actualEndpoint = local.copy(
            audioPort = startOrUpdateAudio(local, peers),
            videoPort = startOrUpdateVideo(local, peers)
        )
        localEndpoint = actualEndpoint
        return actualEndpoint
    }

    @Synchronized
    override fun attachPreviewSurface(previewSurface: Surface) {
        cameraPreviewSurface = previewSurface
        val camera = cameraEngine ?: return
        val input = cameraInputSurface ?: return
        val previewToAttach = previewAttachmentCoordinator.onPreviewAvailable(previewSurface)
            ?: return
        camera.attachPreviewSurface(previewToAttach, input)
    }

    @Synchronized
    override fun attachRemoteSurface(userId: String, surface: Surface) {
        remoteSurfacesByUserId[userId] = surface
        ensureDecoderFor(userId, surface)
    }

    @Synchronized
    override fun detachRemoteSurface(userId: String) {
        remoteSurfacesByUserId.remove(userId)
        decodersByUserId.remove(userId)?.decoder?.stop()
    }

    @Synchronized
    override fun stopMedia() {
        stopAudio()
        stopVideoMedia()
        localEndpoint = null
        peers = emptyList()
    }

    @Synchronized
    override fun stopVideoMedia() {
        videoStarted.set(false)
        stopLocalVideoCapture(clearPreviewSurface = true)
        videoSession?.stop()
        decodersByUserId.values.forEach { slot ->
            runCatching { slot.decoder.stop() }
        }
        videoSession = null
        decodersByUserId.clear()
        bootstrapCachesByUserId.clear()
        _videoEvents.tryEmit(GroupVideoSessionEvent.Stopped)
    }

    @Synchronized
    override fun setCameraEnabled(enabled: Boolean) {
        localCameraEnabled.set(enabled)
        if (!enabled) {
            stopLocalVideoCapture(clearPreviewSurface = false)
            return
        }
        val session = videoSession ?: return
        startLocalVideoCapture(session)
    }

    @Synchronized
    override fun switchCamera() {
        if (!localCameraEnabled.get()) return
        val camera = cameraEngine ?: return
        val inputSurface = cameraInputSurface ?: return
        previewAttachmentCoordinator.onVideoStart(cameraPreviewSurface)
        runCatching {
            camera.switchCamera(cameraPreviewSurface, inputSurface)
        }.onFailure {
            failVideo(null, VideoFailureStage.CAMERA, it.message ?: "Failed to switch group camera")
        }
    }

    override fun toggleMute(): Boolean {
        return audioController.toggleMute()
    }

    private fun startOrUpdateAudio(localEndpoint: MediaEndpointDto, peers: List<AndroidGroupMediaPeer>): Int {
        if (peers.isEmpty()) {
            stopAudio()
            return localEndpoint.audioPort
        }
        val endpoints = peers.map { peer ->
            RtpPeerEndpoint(peer.userId, peer.sdp.ip, peer.sdp.audioPort)
        }
        val codec = peers.firstOrNull()?.sdp?.preferredCodec() ?: SdpInfo.CodecInfo(0, "PCMU", 8000)
        return audioController.startOrUpdate(
            localPort = localEndpoint.audioPort,
            payloadType = codec.payloadType,
            peers = endpoints
        )
    }

    private fun stopAudio() {
        audioController.stop()
    }

    private fun startOrUpdateVideo(localEndpoint: MediaEndpointDto, peers: List<AndroidGroupMediaPeer>): Int {
        if (peers.isEmpty()) {
            stopVideoMedia()
            return localEndpoint.videoPort
        }
        val endpoints = peers
            .filter { it.sdp.hasVideo() }
            .map { peer -> RtpPeerEndpoint(peer.userId, peer.sdp.ip, peer.sdp.videoPort) }
        if (endpoints.isEmpty()) {
            stopVideoMedia()
            return localEndpoint.videoPort
        }
        val session = if (videoStarted.get()) {
            videoSession?.also { it.updatePeers(endpoints) }
        } else {
            startVideoSession(localEndpoint, endpoints)
        } ?: error("Failed to start group video RTP")

        val activePeerIds = endpoints.map { it.peerId }.toSet()
        removeStaleRemoteVideoState(activePeerIds)

        peers.forEach { peer ->
            remoteSurfacesByUserId[peer.userId]?.let { surface ->
                ensureDecoderFor(peer.userId, surface)
            }
        }
        if (localCameraEnabled.get()) {
            startLocalVideoCapture(session)
            videoEncoder?.requestKeyFrame()
        }
        return session.boundLocalPort.takeIf { it > 0 } ?: localEndpoint.videoPort
    }

    private fun removeStaleRemoteVideoState(activePeerIds: Set<String>) {
        decodersByUserId.keys.filter { it !in activePeerIds }.forEach { userId ->
            runCatching { decodersByUserId.remove(userId)?.decoder?.stop() }
        }
        remoteSurfacesByUserId.keys.filter { it !in activePeerIds }.forEach { userId ->
            remoteSurfacesByUserId.remove(userId)
        }
        bootstrapCachesByUserId.keys.filter { it !in activePeerIds }.forEach { userId ->
            bootstrapCachesByUserId.remove(userId)
        }
    }

    private fun startVideoSession(
        localEndpoint: MediaEndpointDto,
        endpoints: List<RtpPeerEndpoint>
    ): MultiPeerVideoRtpSession? {
        _videoEvents.tryEmit(GroupVideoSessionEvent.Starting)
        val session = MultiPeerVideoRtpSession(localEndpoint.videoPort, payloadType = 96)
        session.listener = object : MultiPeerVideoRtpSession.Listener {
            override fun onVideoNalReceived(peerId: String?, nalData: ByteArray, timestampUs: Long) {
                val userId = peerId ?: run {
                    Log.w(TAG, "Dropping group video NAL with unknown peer source")
                    return
                }
                val bootstrapSamples = bootstrapCachesByUserId.getOrPut(userId) { H264BootstrapNalCache() }
                    .observeAndBuildBootstrap(nalData, timestampUs)
                val surface = remoteSurfacesByUserId[userId] ?: return
                val existingSlot = decodersByUserId[userId]
                val slot = ensureDecoderFor(userId, surface) ?: return
                when {
                    bootstrapSamples.isNotEmpty() && existingSlot != null -> {
                        bootstrapSamples.forEach { sample ->
                            slot.decoder.feedNalUnit(sample.nalData, sample.timestampUs)
                        }
                    }

                    bootstrapSamples.isEmpty() -> {
                        slot.decoder.feedNalUnit(nalData, timestampUs)
                    }
                }
            }
        }
        runCatching { session.start(endpoints) }
            .onFailure {
                val message = it.message ?: "Failed to start group video RTP"
                failVideo(null, VideoFailureStage.RTP, message)
                runCatching { session.stop() }
                throw IllegalStateException(message, it)
            }
        videoSession = session
        videoStarted.set(true)
        return session
    }

    private fun startLocalVideoCapture(session: MultiPeerVideoRtpSession) {
        if (!localCameraEnabled.get()) return
        if (!localCaptureRunning.compareAndSet(false, true)) return
        localCaptureStarted.set(false)

        val encoder = VideoEncoder()
        encoder.callback = object : VideoEncoder.EncoderCallback {
            override fun onEncodedNal(nalData: ByteArray, isKeyFrame: Boolean, presentationTimeUs: Long) {
                session.sendNalUnit(
                    nalData = nalData,
                    presentationTimeUs = presentationTimeUs,
                    isLastNalOfFrame = shouldMarkFrameEnd(nalData)
                )
            }
        }
        val encoderSurface = runCatching { encoder.start() }
            .getOrElse {
                failVideo(null, VideoFailureStage.ENCODER, it.message ?: "Failed to start group video encoder")
                stopLocalVideoCapture(clearPreviewSurface = false)
                return
            }
        videoEncoder = encoder

        val camera = CameraEngine(appContext)
        camera.listener = object : CameraEngine.Listener {
            override fun onCameraOpened() {
                if (localCaptureStarted.compareAndSet(false, true)) {
                    _videoEvents.tryEmit(GroupVideoSessionEvent.LocalCaptureStarted)
                }
                val deferredPreview = previewAttachmentCoordinator.onSessionReady()
                val inputSurface = cameraInputSurface
                if (deferredPreview != null && inputSurface != null) {
                    cameraPreviewSurface = deferredPreview
                    camera.attachPreviewSurface(deferredPreview, inputSurface)
                }
            }

            override fun onCameraError(error: String) {
                failVideo(null, VideoFailureStage.CAMERA, error)
            }
        }

        val glRenderer = GlFrameRenderer()
        val cameraSurfaceTexture = runCatching {
            glRenderer.start(
                encoderSurface = encoderSurface,
                rotationDegrees = camera.getEncodeRotationDegrees(),
                mirrorHorizontally = false,
                outputWidth = VideoEncoder.WIDTH,
                outputHeight = VideoEncoder.HEIGHT
            )
        }.getOrElse {
            failVideo(null, VideoFailureStage.SURFACE, it.message ?: "Failed to create group GL renderer")
            stopLocalVideoCapture(clearPreviewSurface = false)
            return
        }
        glFrameRenderer = glRenderer

        val glSurface = Surface(cameraSurfaceTexture)
        cameraInputSurface = glSurface
        previewAttachmentCoordinator.onVideoStart(cameraPreviewSurface)
        cameraEngine = camera
        runCatching { camera.start(cameraPreviewSurface, glSurface) }
            .onFailure {
                failVideo(null, VideoFailureStage.CAMERA, it.message ?: "Failed to start group camera")
                stopLocalVideoCapture(clearPreviewSurface = false)
                return
            }
        videoEncoder?.requestKeyFrame()
    }

    private fun stopLocalVideoCapture(clearPreviewSurface: Boolean) {
        localCaptureRunning.set(false)
        cameraEngine?.stop()
        try {
            cameraInputSurface?.release()
        } catch (_: Exception) {
        }
        glFrameRenderer?.stop()
        videoEncoder?.stop()
        cameraEngine = null
        cameraInputSurface = null
        if (clearPreviewSurface) {
            cameraPreviewSurface = null
        }
        glFrameRenderer = null
        videoEncoder = null
        localCaptureStarted.set(false)
        previewAttachmentCoordinator.onStop()
    }

    private fun ensureDecoderFor(userId: String, surface: Surface): RemoteVideoDecoderSlot? {
        decodersByUserId[userId]?.let { slot ->
            if (slot.surface == surface) return slot
            runCatching { slot.decoder.stop() }
        }
        val decoder = VideoDecoder()
        val slot = RemoteVideoDecoderSlot(userId, surface, decoder)
        decoder.listener = object : VideoDecoder.Listener {
            override fun onDecoderConfigured() = Unit

            override fun onFirstFrameRendered() {
                if (slot.firstFrameReceived.compareAndSet(false, true)) {
                    _videoEvents.tryEmit(GroupVideoSessionEvent.FirstRemoteFrameReceived(userId))
                }
            }

            override fun onDecoderError(error: String) {
                failVideo(userId, VideoFailureStage.DECODER, error)
            }
        }
        runCatching { decoder.start(surface) }
            .onFailure {
                failVideo(userId, VideoFailureStage.DECODER, it.message ?: "Failed to start decoder")
                runCatching { decoder.stop() }
                decodersByUserId.remove(userId)
                return null
            }
        bootstrapCachesByUserId[userId]?.snapshotForDecoder()?.forEach { sample ->
            decoder.feedNalUnit(sample.nalData, sample.timestampUs)
        }
        decodersByUserId[userId] = slot
        return slot
    }

    private fun failVideo(userId: String?, stage: VideoFailureStage, message: String) {
        Log.w(TAG, "Group video failure peer=$userId stage=$stage message=$message")
        _videoEvents.tryEmit(GroupVideoSessionEvent.Failed(userId, stage, message))
    }

    private fun shouldMarkFrameEnd(nalData: ByteArray): Boolean {
        if (nalData.isEmpty()) return false
        val nalType = nalData[0].toInt() and 0x1F
        return nalType in 1..5
    }

    private fun Throwable.readableMessage(fallback: String): String {
        return message?.takeIf { it.isNotBlank() } ?: this::class.java.simpleName.ifBlank { fallback }
    }
}
