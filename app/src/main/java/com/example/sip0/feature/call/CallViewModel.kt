package com.example.sip0.feature.call

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.util.Log
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.sip0.Sip0Application
import com.example.sip0.call.CallService
import com.example.sip0.call.CallState
import com.example.sip0.call.CallType
import com.example.sip0.call.VideoFailureStage
import com.example.sip0.call.VideoSessionEvent
import com.example.sip0.sip.SdpBuilder
import com.example.sip0.sip.SdpInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

data class CallUiState(
    val username: String = "100",
    val password: String = "100",
    val serverIp: String = "10.129.46.75",
    val messagingServerHost: String = "",
    val status: String = "Not logged in",
    val loggedIn: Boolean = false,
    val targetNumber: String = "101",
    val callState: CallState = CallState.IDLE,
    val remoteUser: String = "",
    val isMuted: Boolean = false,
    val isSpeaker: Boolean = false,
    val callDuration: Int = 0,
    val callType: CallType = CallType.AUDIO_ONLY,
    val incomingCallId: String? = null,
    val incomingCaller: String = "",
    val videoStarting: Boolean = false,
    val videoReady: Boolean = false,
    val videoErrorMessage: String? = null,
    val canSwitchCamera: Boolean = false,
    val isLocalPreviewReady: Boolean = false,
    val isRemoteVideoReady: Boolean = false
)

class CallViewModel internal constructor(
    application: Application,
    private val messagingSessionPort: MessagingSessionPort,
    private val overlayPort: OverlayPort,
    private val signalingPort: CallSignalingPort,
    private val mediaPort: CallMediaPort,
    private val audioRoutePort: AudioRoutePort,
    private val remoteVideoTimeoutMs: Long = DEFAULT_REMOTE_VIDEO_TIMEOUT_MS
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "CallViewModel"
        private const val DEFAULT_REMOTE_VIDEO_TIMEOUT_MS = 15_000L
    }

    constructor(application: Application) : this(
        application = application,
        messagingSessionPort = AppMessagingSessionPort(
            (application as Sip0Application).appContainer.messagingSessionManager
        ),
        overlayPort = OverlayPort((application as Sip0Application).appContainer.callOverlayCoordinator),
        signalingPort = AndroidSipSignalingAdapter(),
        mediaPort = AndroidCallMediaAdapter(application),
        audioRoutePort = AndroidAudioRoutePort(
            application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        )
    )

    private val _uiState = MutableStateFlow(CallUiState())
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    private var localIp: String = ""
    private var activeCallId: String? = null
    private var incomingSdp: SdpInfo? = null
    private var activeRemoteSdp: SdpInfo? = null
    private var remoteSurface: Surface? = null
    private var localPreviewSurface: Surface? = null
    private var durationJob: Job? = null
    private var remoteVideoTimeoutJob: Job? = null
    private var remoteSurfaceStopJob: Job? = null

    init {
        viewModelScope.launch {
            mediaPort.videoEvents.collect { event ->
                handleVideoEvent(event)
            }
        }

        signalingPort.listener = object : CallSignalingListener {
            override fun onRegistered(username: String, contact: String) {
                _uiState.value = _uiState.value.copy(status = "SIP registered")
            }

            override fun onRegisterFailed(username: String, reason: String) {
                _uiState.value = _uiState.value.copy(status = "Registration failed: $reason")
            }

            override fun onIncomingCall(
                callId: String,
                callerUri: String,
                callerDisplay: String,
                remoteSdp: SdpInfo?
            ) {
                incomingSdp = remoteSdp
                _uiState.value = _uiState.value.copy(
                    incomingCallId = callId,
                    incomingCaller = callerDisplay.ifBlank {
                        callerUri.removePrefix("sip:").substringBefore('@')
                    },
                    callType = if (remoteSdp?.hasVideo() == true) CallType.VIDEO else CallType.AUDIO_ONLY,
                    status = if (remoteSdp?.hasVideo() == true) {
                        "Incoming video call"
                    } else {
                        "Incoming call"
                    },
                    videoStarting = false,
                    videoReady = false,
                    videoErrorMessage = null,
                    canSwitchCamera = false,
                    isLocalPreviewReady = false,
                    isRemoteVideoReady = false
                )
                updateOverlay()
            }

            override fun onCallRinging(callId: String) {
                if (activeCallId == callId) {
                    _uiState.value = _uiState.value.copy(
                        callState = CallState.RINGING,
                        status = "Remote ringing"
                    )
                    updateOverlay()
                }
            }

            override fun onCallEstablished(callId: String, remoteSdp: SdpInfo?) {
                if (activeCallId != callId) return
                activeRemoteSdp = remoteSdp
                if (remoteSdp != null) {
                    viewModelScope.launch(Dispatchers.IO) {
                        runCatching { mediaPort.startAudioMedia(remoteSdp) }
                    }
                }
                val expectsVideo = _uiState.value.callType == CallType.VIDEO
                _uiState.value = _uiState.value.copy(
                    callState = CallState.ESTABLISHED,
                    status = if (expectsVideo) "Starting video" else "In call",
                    videoStarting = expectsVideo,
                    videoReady = false,
                    videoErrorMessage = null,
                    canSwitchCamera = false,
                    isLocalPreviewReady = false,
                    isRemoteVideoReady = false
                )
                maybeStartVideo()
                startDurationTicker()
                updateOverlay()
            }

            override fun onCallEnded(callId: String, reason: String) {
                if (activeCallId != null && activeCallId != callId) return
                resetCallUiState(reason.ifBlank { "Remote hangup" })
            }

            override fun onCallFailed(callId: String, reason: String) {
                if (activeCallId != null && activeCallId != callId) return
                resetCallUiState("Call failed: $reason")
            }
        }
    }

    fun onUsernameChanged(value: String) {
        _uiState.value = _uiState.value.copy(username = value)
    }

    fun onPasswordChanged(value: String) {
        _uiState.value = _uiState.value.copy(password = value)
    }

    fun onServerIpChanged(value: String) {
        _uiState.value = _uiState.value.copy(serverIp = value)
    }

    fun onMessagingServerHostChanged(value: String) {
        _uiState.value = _uiState.value.copy(messagingServerHost = value)
    }

    fun onTargetChanged(value: String) {
        _uiState.value = _uiState.value.copy(targetNumber = value)
    }

    fun login() {
        val state = _uiState.value
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = state.copy(status = "Logging in")
            val ip = findLanIpv4()
            if (ip.isNullOrBlank()) {
                _uiState.value = state.copy(status = "Unable to resolve local IPv4")
                return@launch
            }

            localIp = ip
            val userNum = state.username.toIntOrNull() ?: 0
            val sipPort = 40000 + (userNum % 10_000)

            runCatching {
                signalingPort.start(ip, sipPort, state.serverIp, 5060)
                signalingPort.register(state.username, state.password)
            }.onSuccess { sipRegistered ->
                if (!sipRegistered) {
                    _uiState.value = state.copy(status = "SIP registration timed out")
                    return@onSuccess
                }
                _uiState.value = state.copy(
                    loggedIn = true,
                    status = "SIP ready",
                    callState = CallState.IDLE
                )
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        messagingSessionPort.establishSession(
                            sipUserId = state.username,
                            password = state.password,
                            serverHost = state.messagingHostOrSipServer()
                        )
                    }.onSuccess {
                        _uiState.value = _uiState.value.copy(status = "Logged in")
                    }.onFailure {
                        _uiState.value = _uiState.value.copy(
                            status = "SIP ready, messaging unavailable: ${it.message}"
                        )
                    }
                }
            }.onFailure {
                _uiState.value = state.copy(status = "Login failed: ${it.message}")
            }
        }
    }

    fun logout() {
        viewModelScope.launch(Dispatchers.IO) {
            resetCallUiState("Logged out")
            signalingPort.stop()
            runCatching { messagingSessionPort.logout() }
            _uiState.value = CallUiState(status = "Logged out")
        }
    }

    fun retryMessagingSession() {
        val state = _uiState.value
        if (!state.loggedIn) {
            _uiState.value = state.copy(status = "Please log in to SIP first")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(status = "Connecting messaging")
            runCatching {
                messagingSessionPort.establishSession(
                    sipUserId = state.username,
                    password = state.password,
                    serverHost = state.messagingHostOrSipServer()
                )
            }.onSuccess {
                _uiState.value = _uiState.value.copy(status = "Logged in")
            }.onFailure {
                _uiState.value = _uiState.value.copy(
                    status = "SIP ready, messaging unavailable: ${it.message}"
                )
            }
        }
    }

    fun makeCall(type: CallType) {
        val state = _uiState.value
        if (localIp.isBlank()) {
            _uiState.value = state.copy(status = "Missing local IP")
            return
        }

        val userNum = state.username.toIntOrNull() ?: 0
        val rtpPort = 50000 + (userNum % 1000) * 2
        val target = state.targetNumber
        val localSdp = if (type == CallType.VIDEO) {
            SdpBuilder.build(
                sessionId = System.currentTimeMillis().toString(),
                localIp = localIp,
                audioPort = rtpPort,
                videoPort = rtpPort + 2
            )
        } else {
            SdpBuilder.build(
                sessionId = System.currentTimeMillis().toString(),
                localIp = localIp,
                audioPort = rtpPort
            )
        }

        activeRemoteSdp = null
        incomingSdp = null
        mediaPort.prepareCall(UUID.randomUUID().toString(), target, rtpPort, type)
        _uiState.value = state.copy(
            callState = CallState.TRYING,
            remoteUser = target,
            callType = type,
            status = if (type == CallType.VIDEO) "Starting video call" else "Calling",
            videoStarting = type == CallType.VIDEO,
            videoReady = false,
            videoErrorMessage = null,
            canSwitchCamera = false,
            isLocalPreviewReady = false,
            isRemoteVideoReady = false
        )
        updateOverlay()

        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val sipCallId = signalingPort.invite(target, localSdp)
                activeCallId = sipCallId
                startCallService(type == CallType.VIDEO)
            }.onFailure {
                resetCallUiState("Call failed: ${it.message}")
            }
        }
    }

    fun answerIncomingCall() {
        val incomingCallId = _uiState.value.incomingCallId ?: return
        val remoteSdp = incomingSdp
        if (localIp.isBlank()) {
            _uiState.value = _uiState.value.copy(status = "Missing local IP")
            return
        }

        val userNum = _uiState.value.username.toIntOrNull() ?: 0
        val rtpPort = 50000 + (userNum % 1000) * 2
        val type = if (remoteSdp?.hasVideo() == true) CallType.VIDEO else CallType.AUDIO_ONLY
        val localSdp = if (type == CallType.VIDEO) {
            SdpBuilder.build(
                sessionId = System.currentTimeMillis().toString(),
                localIp = localIp,
                audioPort = rtpPort,
                videoPort = rtpPort + 2
            )
        } else {
            SdpBuilder.build(
                sessionId = System.currentTimeMillis().toString(),
                localIp = localIp,
                audioPort = rtpPort
            )
        }

        activeCallId = incomingCallId
        activeRemoteSdp = remoteSdp
        mediaPort.prepareCall(incomingCallId, _uiState.value.incomingCaller, rtpPort, type)
        _uiState.value = _uiState.value.copy(
            incomingCallId = null,
            callState = CallState.ESTABLISHED,
            callType = type,
            remoteUser = _uiState.value.incomingCaller,
            status = if (type == CallType.VIDEO) "Starting video" else "In call",
            videoStarting = type == CallType.VIDEO,
            videoReady = false,
            videoErrorMessage = null,
            canSwitchCamera = false,
            isLocalPreviewReady = false,
            isRemoteVideoReady = false
        )
        startCallService(type == CallType.VIDEO)
        startDurationTicker()
        updateOverlay()

        viewModelScope.launch(Dispatchers.IO) {
            signalingPort.answer(incomingCallId, localSdp)
            remoteSdp?.let { runCatching { mediaPort.startAudioMedia(it) } }
            maybeStartVideo()
        }
    }

    fun rejectIncomingCall() {
        val callId = _uiState.value.incomingCallId ?: return
        signalingPort.reject(callId)
        incomingSdp = null
        _uiState.value = _uiState.value.copy(
            incomingCallId = null,
            incomingCaller = "",
            status = "Call rejected"
        )
        updateOverlay()
    }

    fun hangup() {
        val callId = activeCallId
        resetCallUiState("Call ended")
        if (callId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                signalingPort.hangup(callId)
            }
        }
    }

    fun toggleMute() {
        _uiState.value = _uiState.value.copy(isMuted = mediaPort.toggleMute())
    }

    fun toggleSpeaker() {
        val next = !_uiState.value.isSpeaker
        audioRoutePort.isSpeakerOn = next
        _uiState.value = _uiState.value.copy(isSpeaker = next)
    }

    fun switchCamera() {
        if (!_uiState.value.canSwitchCamera) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { mediaPort.switchCamera() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        videoErrorMessage = "Switch camera failed: ${it.message}",
                        status = "Video failed"
                    )
                }
        }
    }

    fun onRemoteSurfaceAvailable(surface: Surface) {
        cancelPendingRemoteSurfaceStop()
        remoteSurface = surface
        val snapshot = _uiState.value
        if (
            snapshot.callType == CallType.VIDEO &&
            snapshot.callState == CallState.ESTABLISHED &&
            snapshot.videoStarting &&
            !snapshot.isRemoteVideoReady
        ) {
            startRemoteVideoTimeout()
        }
        maybeStartVideo()
    }

    fun onRemoteSurfaceDestroyed() {
        remoteSurface = null
        cancelRemoteVideoTimeout()
        cancelPendingRemoteSurfaceStop()
        if (
            _uiState.value.callType == CallType.VIDEO &&
            _uiState.value.callState == CallState.ESTABLISHED
        ) {
            remoteSurfaceStopJob = viewModelScope.launch {
                delay(300)
                if (remoteSurface == null) {
                    runCatching { mediaPort.stopVideoMedia() }
                    _uiState.value = _uiState.value.copy(
                        videoReady = false,
                        isRemoteVideoReady = false,
                        canSwitchCamera = false,
                        videoStarting = true
                    )
                }
            }
        }
    }

    fun onLocalPreviewSurfaceAvailable(surface: Surface) {
        localPreviewSurface = surface
        if (
            _uiState.value.callType == CallType.VIDEO &&
            _uiState.value.callState == CallState.ESTABLISHED
        ) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { mediaPort.attachPreviewSurface(surface) }
                    .onFailure { Log.w(TAG, "Failed to attach preview surface", it) }
            }
        }
        maybeStartVideo()
    }

    fun onLocalPreviewSurfaceDestroyed() {
        localPreviewSurface = null
        _uiState.value = _uiState.value.copy(isLocalPreviewReady = false)
    }

    private fun maybeStartVideo() {
        val state = _uiState.value
        val remoteSdp = activeRemoteSdp ?: return
        val remote = remoteSurface ?: return
        val preview = localPreviewSurface
        if (state.callState != CallState.ESTABLISHED || state.callType != CallType.VIDEO) return
        if (!remoteSdp.hasVideo()) {
            _uiState.value = _uiState.value.copy(
                videoStarting = false,
                videoReady = false,
                videoErrorMessage = "Remote side did not negotiate video",
                status = "Video failed"
            )
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                mediaPort.startVideoMedia(remoteSdp, preview, remote)
            }.onFailure {
                _uiState.value = _uiState.value.copy(
                    status = "Video failed",
                    videoStarting = false,
                    videoReady = false,
                    videoErrorMessage = formatVideoError(
                        VideoSessionEvent.Failed(
                            VideoFailureStage.UNKNOWN,
                            it.message ?: "Video start failed"
                        )
                    ),
                    canSwitchCamera = false,
                    isLocalPreviewReady = false,
                    isRemoteVideoReady = false
                )
            }
        }
    }

    private fun startDurationTicker() {
        durationJob?.cancel()
        durationJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(callDuration = 0)
            while (true) {
                delay(1_000)
                _uiState.value = _uiState.value.copy(callDuration = _uiState.value.callDuration + 1)
            }
        }
    }

    private fun stopCallService() {
        runCatching {
            getApplication<Application>().stopService(
                Intent(getApplication(), CallService::class.java)
            )
        }
    }

    private fun startCallService(isVideo: Boolean) {
        runCatching {
            getApplication<Application>().startService(
                Intent(getApplication(), CallService::class.java).apply {
                    putExtra(CallService.EXTRA_IS_VIDEO, isVideo)
                }
            )
        }
    }

    private fun resetCallUiState(status: String) {
        cancelPendingRemoteSurfaceStop()
        cancelRemoteVideoTimeout()
        mediaPort.stopMedia()
        durationJob?.cancel()
        durationJob = null
        activeCallId = null
        incomingSdp = null
        activeRemoteSdp = null
        remoteSurface = null
        localPreviewSurface = null
        audioRoutePort.isSpeakerOn = false
        stopCallService()
        _uiState.value = _uiState.value.copy(
            callState = CallState.IDLE,
            remoteUser = "",
            incomingCallId = null,
            incomingCaller = "",
            isMuted = false,
            isSpeaker = false,
            callDuration = 0,
            callType = CallType.AUDIO_ONLY,
            status = status,
            videoStarting = false,
            videoReady = false,
            videoErrorMessage = null,
            canSwitchCamera = false,
            isLocalPreviewReady = false,
            isRemoteVideoReady = false
        )
        updateOverlay()
    }

    private fun updateOverlay() {
        val state = _uiState.value
        overlayPort.update(
            callState = state.callState,
            remoteUser = state.remoteUser.ifBlank { state.incomingCaller },
            isVideoCall = state.callType == CallType.VIDEO,
            hasIncomingCall = state.incomingCallId != null
        )
    }

    override fun onCleared() {
        cancelPendingRemoteSurfaceStop()
        cancelRemoteVideoTimeout()
        signalingPort.stop()
        mediaPort.stopMedia()
        super.onCleared()
    }

    private fun handleVideoEvent(event: VideoSessionEvent) {
        if (_uiState.value.callType != CallType.VIDEO && event !is VideoSessionEvent.Stopped) {
            return
        }

        when (event) {
            VideoSessionEvent.Starting -> {
                startRemoteVideoTimeout()
                _uiState.value = _uiState.value.copy(
                    status = "Starting video",
                    videoStarting = true,
                    videoReady = false,
                    videoErrorMessage = null,
                    canSwitchCamera = false,
                    isLocalPreviewReady = false,
                    isRemoteVideoReady = false
                )
            }

            VideoSessionEvent.LocalCaptureStarted -> {
                val snapshot = _uiState.value
                _uiState.value = snapshot.copy(
                    status = if (snapshot.isRemoteVideoReady) "Video call active" else "Starting video",
                    videoReady = true,
                    videoErrorMessage = null,
                    canSwitchCamera = true,
                    isLocalPreviewReady = true
                )
            }

            VideoSessionEvent.FirstRemoteFrameReceived -> {
                cancelRemoteVideoTimeout()
                _uiState.value = _uiState.value.copy(
                    status = "Video call active",
                    videoStarting = false,
                    videoReady = true,
                    videoErrorMessage = null,
                    isRemoteVideoReady = true
                )
            }

            is VideoSessionEvent.Failed -> {
                cancelRemoteVideoTimeout()
                _uiState.value = _uiState.value.copy(
                    status = "Video failed",
                    videoStarting = false,
                    videoReady = false,
                    videoErrorMessage = formatVideoError(event),
                    canSwitchCamera = false,
                    isLocalPreviewReady = false,
                    isRemoteVideoReady = false
                )
            }

            VideoSessionEvent.Stopped -> {
                cancelRemoteVideoTimeout()
            }
        }
    }

    private fun startRemoteVideoTimeout() {
        cancelRemoteVideoTimeout()
        remoteVideoTimeoutJob = viewModelScope.launch {
            delay(remoteVideoTimeoutMs)
            val snapshot = _uiState.value
            if (
                snapshot.callType == CallType.VIDEO &&
                snapshot.callState == CallState.ESTABLISHED &&
                !snapshot.isRemoteVideoReady
            ) {
                val diagnostics = (mediaPort as? AndroidCallMediaAdapter)?.describeVideoStartupState()
                runCatching {
                    Log.w(
                        TAG,
                        "Remote video timeout for ${snapshot.remoteUser}: ${diagnostics ?: "diagnostics unavailable"}"
                    )
                }
                _uiState.value = snapshot.copy(
                    status = "Video failed",
                    videoStarting = false,
                    videoErrorMessage = formatVideoError(
                        VideoSessionEvent.Failed(
                            VideoFailureStage.TIMEOUT,
                            "Timed out waiting for remote video frame"
                        )
                    )
                )
            }
        }
    }

    private fun cancelRemoteVideoTimeout() {
        remoteVideoTimeoutJob?.cancel()
        remoteVideoTimeoutJob = null
    }

    private fun cancelPendingRemoteSurfaceStop() {
        remoteSurfaceStopJob?.cancel()
        remoteSurfaceStopJob = null
    }

    private fun formatVideoError(event: VideoSessionEvent.Failed): String {
        return "${event.stage.label}: ${event.message}"
    }

    private fun findLanIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}

internal fun CallUiState.messagingHostOrSipServer(): String {
    return messagingServerHost.ifBlank { serverIp }
}
