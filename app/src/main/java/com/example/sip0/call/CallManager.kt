package com.example.sip0.call

import android.content.Context
import android.util.Log
import android.view.Surface
import com.example.sip0.media.AudioEngine
import com.example.sip0.media.CameraEngine
import com.example.sip0.media.GlFrameRenderer
import com.example.sip0.media.RtpSession
import com.example.sip0.media.VideoDecoder
import com.example.sip0.media.VideoEncoder
import com.example.sip0.media.VideoRtpSession
import com.example.sip0.sip.SdpInfo
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

enum class CallState {
    IDLE,
    TRYING,
    RINGING,
    ESTABLISHED,
    ENDED
}

enum class CallType {
    AUDIO_ONLY,
    VIDEO
}

class CallManager {

    companion object {
        private const val TAG = "CallManager"
    }

    interface Listener {
        fun onCallStateChanged(state: CallState, info: String)
    }

    var listener: Listener? = null

    private val state = AtomicReference(CallState.IDLE)
    private val _videoEvents = MutableSharedFlow<VideoSessionEvent>(
        replay = 1,
        extraBufferCapacity = 32
    )

    private var rtpSession: RtpSession? = null
    private var audioEngine: AudioEngine? = null

    private var cameraEngine: CameraEngine? = null
    private var cameraInputSurface: Surface? = null
    private var cameraPreviewSurface: Surface? = null
    private var glFrameRenderer: GlFrameRenderer? = null
    private var videoEncoder: VideoEncoder? = null
    private var videoDecoder: VideoDecoder? = null
    private var videoRtpSession: VideoRtpSession? = null

    @Volatile
    private var videoMediaStarted = false
    @Volatile
    private var currentRemoteVideoTarget: String? = null
    private val firstEncodedNalLogged = AtomicBoolean(false)
    private val firstRemoteNalLogged = AtomicBoolean(false)
    private val localCaptureStarted = AtomicBoolean(false)
    private val remoteDecoderConfigured = AtomicBoolean(false)
    private val firstRemoteFrameRendered = AtomicBoolean(false)
    private val previewAttachmentCoordinator = PreviewAttachmentCoordinator<Surface>()

    var currentCallId: String? = null
        private set
    var remoteUser: String? = null
        private set
    var localRtpPort: Int = 0
        private set
    var localVideoRtpPort: Int = 0
        private set
    var callType: CallType = CallType.AUDIO_ONLY
        private set

    val callState: CallState
        get() = state.get()

    val isMuted: Boolean
        get() = audioEngine?.isMuted ?: false

    val videoEvents: Flow<VideoSessionEvent>
        get() = _videoEvents.asSharedFlow()

    fun describeVideoStartupState(): String {
        return buildString {
            append("localCaptureStarted=").append(localCaptureStarted.get())
            append(", remoteNalReceived=").append(firstRemoteNalLogged.get())
            append(", decoderConfigured=").append(remoteDecoderConfigured.get())
            append(", remoteFrameRendered=").append(firstRemoteFrameRendered.get())
            append(", remoteTarget=").append(currentRemoteVideoTarget ?: "none")
            append(", videoMediaStarted=").append(videoMediaStarted)
        }
    }

    fun updateState(newState: CallState, info: String = "") {
        state.set(newState)
        listener?.onCallStateChanged(newState, info)
    }

    fun prepareCall(
        callId: String,
        remoteUser: String,
        rtpPort: Int,
        type: CallType = CallType.AUDIO_ONLY
    ): Int {
        currentCallId = callId
        this.remoteUser = remoteUser
        localRtpPort = rtpPort
        callType = type
        localVideoRtpPort = if (type == CallType.VIDEO) rtpPort + 2 else 0
        return localRtpPort
    }

    fun startMedia(remoteSdp: SdpInfo) {
        val codec = remoteSdp.preferredCodec() ?: SdpInfo.CodecInfo(0, "PCMU", 8000)
        val rtp = RtpSession(localRtpPort, codec.payloadType)
        val audio = AudioEngine()

        audio.captureCallback = object : AudioEngine.CaptureCallback {
            override fun onCaptured(pcm: ShortArray) {
                rtp.sendFrame(pcm)
            }
        }

        rtp.listener = object : RtpSession.Listener {
            override fun onRtpReceived(pcmSamples: ShortArray) {
                audio.play(pcmSamples)
            }
        }

        rtp.start(remoteSdp.ip, remoteSdp.audioPort)
        audio.start()

        rtpSession = rtp
        audioEngine = audio

        updateState(CallState.ESTABLISHED, "In call")
        Log.i(
            TAG,
            "Audio media started: ${remoteSdp.ip}:${remoteSdp.audioPort} codec=${codec.name}"
        )
    }

    @Synchronized
    fun startVideoMedia(
        remoteSdp: SdpInfo,
        context: Context,
        previewSurface: Surface?,
        remoteSurface: Surface
    ) {
        if (!remoteSdp.hasVideo()) {
            Log.w(TAG, "Remote SDP has no video, skipping video media")
            emitVideoEvent(
                VideoSessionEvent.Failed(
                    VideoFailureStage.NEGOTIATION,
                    "Remote SDP has no video"
                )
            )
            return
        }
        if (videoMediaStarted) {
            Log.i(TAG, "Video media already started, skipping duplicate start")
            return
        }

        emitVideoEvent(VideoSessionEvent.Starting)
        Log.i(TAG, "Starting video media for ${remoteSdp.ip}:${remoteSdp.videoPort}")

        currentRemoteVideoTarget = "${remoteSdp.ip}:${remoteSdp.videoPort}"
        firstEncodedNalLogged.set(false)
        firstRemoteNalLogged.set(false)
        localCaptureStarted.set(false)
        remoteDecoderConfigured.set(false)
        firstRemoteFrameRendered.set(false)

        val videoSession = try {
            VideoRtpSession(localVideoRtpPort, payloadType = 96).also { session ->
                Log.i(
                    TAG,
                    "Binding video RTP local=$localVideoRtpPort remote=${remoteSdp.ip}:${remoteSdp.videoPort}"
                )
                session.start(remoteSdp.ip, remoteSdp.videoPort)
            }
        } catch (e: Exception) {
            handleVideoFailure(
                VideoFailureStage.RTP,
                e.message ?: "Failed to start video RTP session",
                e
            )
            return
        }
        videoRtpSession = videoSession

        val decoder = VideoDecoder().also { decoderInstance ->
            decoderInstance.listener = object : VideoDecoder.Listener {
                override fun onDecoderConfigured() {
                    remoteDecoderConfigured.set(true)
                    Log.i(TAG, "Video decoder configured")
                }

                override fun onFirstFrameRendered() {
                    firstRemoteFrameRendered.set(true)
                    Log.i(TAG, "First remote video frame rendered")
                    emitVideoEvent(VideoSessionEvent.FirstRemoteFrameReceived)
                }

                override fun onDecoderError(error: String) {
                    handleVideoFailure(VideoFailureStage.DECODER, error)
                }
            }
        }
        try {
            decoder.start(remoteSurface)
        } catch (e: Exception) {
            handleVideoFailure(
                VideoFailureStage.DECODER,
                e.message ?: "Failed to start video decoder",
                e
            )
            return
        }
        videoDecoder = decoder

        videoSession.listener = object : VideoRtpSession.Listener {
            override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                if (firstRemoteNalLogged.compareAndSet(false, true)) {
                    Log.i(TAG, "First remote video NAL received (${nalData.size} bytes)")
                }
                decoder.feedNalUnit(nalData, timestampUs)
            }
        }

        val encoder = VideoEncoder()
        encoder.callback = object : VideoEncoder.EncoderCallback {
            override fun onEncodedNal(
                nalData: ByteArray,
                isKeyFrame: Boolean,
                presentationTimeUs: Long
            ) {
                if (firstEncodedNalLogged.compareAndSet(false, true)) {
                    val nalType = nalData.firstOrNull()?.toInt()?.and(0x1F) ?: -1
                    Log.i(
                        TAG,
                        "First encoded video NAL sent (${nalData.size} bytes, type=$nalType, key=$isKeyFrame)"
                    )
                }
                videoSession.sendNalUnit(
                    nalData = nalData,
                    presentationTimeUs = presentationTimeUs,
                    isLastNalOfFrame = shouldMarkFrameEnd(nalData)
                )
            }
        }
        val encoderSurface = try {
            encoder.start()
        } catch (e: Exception) {
            handleVideoFailure(
                VideoFailureStage.ENCODER,
                e.message ?: "Failed to start video encoder",
                e
            )
            return
        }
        videoEncoder = encoder

        val camera = CameraEngine(context)
        camera.listener = object : CameraEngine.Listener {
            override fun onCameraOpened() {
                if (localCaptureStarted.compareAndSet(false, true)) {
                    Log.i(TAG, "Local camera capture started")
                    emitVideoEvent(VideoSessionEvent.LocalCaptureStarted)
                }

                val deferredPreview = previewAttachmentCoordinator.onSessionReady()
                val inputSurface = cameraInputSurface
                if (deferredPreview != null && inputSurface != null) {
                    cameraPreviewSurface = deferredPreview
                    camera.attachPreviewSurface(deferredPreview, inputSurface)
                    Log.i(TAG, "Attached deferred preview surface after camera session became ready")
                }
            }

            override fun onCameraError(error: String) {
                handleVideoFailure(VideoFailureStage.CAMERA, error)
            }
        }

        val glRenderer = GlFrameRenderer()
        val cameraSurfaceTexture = try {
            val sensorOrientation = camera.getSensorOrientation()
            val rotationDegrees = camera.getEncodeRotationDegrees()
            Log.i(
                TAG,
                "Sensor orientation=$sensorOrientation encodeRotation=$rotationDegrees front=${camera.isFrontCamera()}"
            )
            glRenderer.start(
                encoderSurface = encoderSurface,
                rotationDegrees = rotationDegrees,
                mirrorHorizontally = false,
                outputWidth = VideoEncoder.WIDTH,
                outputHeight = VideoEncoder.HEIGHT
            )
        } catch (e: Exception) {
            handleVideoFailure(
                VideoFailureStage.SURFACE,
                e.message ?: "Failed to create GL renderer",
                e
            )
            return
        }
        glFrameRenderer = glRenderer

        val glSurface = Surface(cameraSurfaceTexture)
        cameraInputSurface = glSurface
        cameraPreviewSurface = previewSurface
        previewAttachmentCoordinator.onVideoStart(previewSurface)
        Log.i(
            TAG,
            "Starting camera with previewSurface=${previewSurface != null} previewValid=${previewSurface?.isValid} encoderSurfaceValid=${glSurface.isValid}"
        )

        try {
            camera.start(previewSurface, glSurface)
        } catch (e: Exception) {
            handleVideoFailure(
                VideoFailureStage.CAMERA,
                e.message ?: "Failed to start camera capture",
                e
            )
            return
        }
        cameraEngine = camera
        videoMediaStarted = true
        Log.i(TAG, "Video media startup initiated")
        videoEncoder?.requestKeyFrame()
    }

    fun stopMedia() {
        audioEngine?.stop()
        rtpSession?.stop()
        audioEngine = null
        rtpSession = null

        stopVideoMedia()

        currentCallId = null
        remoteUser = null
        callType = CallType.AUDIO_ONLY
        updateState(CallState.ENDED, "Call ended")
    }

    @Synchronized
    fun stopVideoMedia() {
        val hadVideoResources = videoMediaStarted ||
            cameraEngine != null ||
            cameraInputSurface != null ||
            glFrameRenderer != null ||
            videoEncoder != null ||
            videoDecoder != null ||
            videoRtpSession != null

        videoMediaStarted = false
        cameraEngine?.stop()
        try {
            cameraInputSurface?.release()
        } catch (_: Exception) {
        }
        glFrameRenderer?.stop()
        videoEncoder?.stop()
        videoDecoder?.stop()
        videoRtpSession?.stop()

        cameraEngine = null
        cameraInputSurface = null
        cameraPreviewSurface = null
        glFrameRenderer = null
        videoEncoder = null
        videoDecoder = null
        videoRtpSession = null
        firstEncodedNalLogged.set(false)
        firstRemoteNalLogged.set(false)
        localCaptureStarted.set(false)
        remoteDecoderConfigured.set(false)
        firstRemoteFrameRendered.set(false)
        currentRemoteVideoTarget = null
        previewAttachmentCoordinator.onStop()

        if (hadVideoResources) {
            Log.i(TAG, "Video media stopped")
            emitVideoEvent(VideoSessionEvent.Stopped)
        }
    }

    fun toggleMute(): Boolean {
        val engine = audioEngine ?: return false
        engine.isMuted = !engine.isMuted
        return engine.isMuted
    }

    fun switchCamera() {
        val camera = cameraEngine ?: return
        val encoderSurface = cameraInputSurface ?: return
        previewAttachmentCoordinator.onVideoStart(cameraPreviewSurface)
        camera.switchCamera(cameraPreviewSurface, encoderSurface)
    }

    @Synchronized
    fun attachPreviewSurface(previewSurface: Surface) {
        if (!videoMediaStarted) return
        val camera = cameraEngine ?: return
        val glSurface = cameraInputSurface ?: return
        cameraPreviewSurface = previewSurface
        val previewToAttach = previewAttachmentCoordinator.onPreviewAvailable(previewSurface)
        if (previewToAttach == null) {
            Log.i(TAG, "Queued preview surface attachment until camera session is ready")
            return
        }
        camera.attachPreviewSurface(previewToAttach, glSurface)
        Log.i(TAG, "Preview surface attached to running video session")
    }

    fun reset() {
        stopMedia()
        state.set(CallState.IDLE)
    }

    private fun shouldMarkFrameEnd(nalData: ByteArray): Boolean {
        if (nalData.isEmpty()) return false
        val nalType = nalData[0].toInt() and 0x1F
        return nalType in 1..5
    }

    private fun emitVideoEvent(event: VideoSessionEvent) {
        _videoEvents.tryEmit(event)
    }

    private fun handleVideoFailure(
        stage: VideoFailureStage,
        message: String,
        throwable: Throwable? = null
    ) {
        if (!videoMediaStarted &&
            cameraEngine == null &&
            videoEncoder == null &&
            videoDecoder == null &&
            videoRtpSession == null
        ) {
            Log.w(TAG, "Video failure before startup completed [$stage]: $message", throwable)
        } else {
            Log.e(TAG, "Video failure [$stage]: $message", throwable)
        }
        emitVideoEvent(VideoSessionEvent.Failed(stage, message))
        stopVideoMedia()
    }
}
