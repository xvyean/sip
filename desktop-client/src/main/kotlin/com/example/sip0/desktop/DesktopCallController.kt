package com.example.sip0.desktop

import com.example.sip0.core.rtp.RtpSession
import com.example.sip0.core.sip.SdpBuilder
import com.example.sip0.core.sip.SdpInfo
import com.example.sip0.core.sip.SipClient
import java.awt.image.BufferedImage
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DesktopCallState(
    val username: String = "100",
    val password: String = "100",
    val serverIp: String = "10.129.46.75",
    val status: String = "Not logged in",
    val loggedIn: Boolean = false,
    val targetNumber: String = "101",
    val callState: String = "IDLE",
    val remoteUser: String = "",
    val incomingCallId: String? = null,
    val incomingCaller: String = "",
    val isMuted: Boolean = false,
    val videoEnabled: Boolean = false,
    val videoStarting: Boolean = false,
    val videoReady: Boolean = false,
    val videoErrorMessage: String? = null,
    val isLocalPreviewReady: Boolean = false,
    val isRemoteVideoReady: Boolean = false
) {
    val isInCall: Boolean
        get() = callState == "RINGING" || callState == "TRYING" || callState == "ESTABLISHED"
}

internal var desktopLocalIpv4Resolver: (String, Int) -> String? = ::resolveDesktopLocalIpv4

internal fun resolveDesktopLocalIpv4(serverIp: String, serverPort: Int): String? {
    val routedAddress = buildList {
        if (!isLoopbackHost(serverIp)) {
            add(serverIp to serverPort)
        }
        add("8.8.8.8" to 53)
    }
        .firstNotNullOfOrNull { (host, port) -> resolveRoutedIpv4(host, port) }

    val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
    val candidates = interfaces
        .filter { !it.isLoopback && it.isUp }
        .flatMap { nif ->
            Collections.list(nif.inetAddresses)
                .filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress && !it.isAnyLocalAddress }
                .map { addr -> scoreDesktopAddress(nif.displayName.orEmpty(), addr.hostAddress ?: "") to addr }
        }
    val routedCandidate = candidates.firstOrNull { it.second.hostAddress == routedAddress }
    if (routedCandidate != null && routedCandidate.first >= 50) {
        return routedCandidate.second.hostAddress
    }

    val bestInterfaceAddress = candidates
        .sortedByDescending { it.first }
        .firstOrNull { it.first >= 50 }
        ?.second
        ?.hostAddress
    return bestInterfaceAddress ?: routedAddress
}

private fun resolveRoutedIpv4(remoteHost: String, remotePort: Int): String? {
    return runCatching {
        DatagramSocket().use { socket ->
            socket.connect(InetSocketAddress(remoteHost, remotePort))
            val local = socket.localAddress
            if (
                local is Inet4Address &&
                !local.isLoopbackAddress &&
                !local.isAnyLocalAddress
            ) {
                local.hostAddress
            } else {
                null
            }
        }
    }.getOrNull()
}

private fun isLoopbackHost(host: String): Boolean {
    return host.equals("localhost", ignoreCase = true) || host == "127.0.0.1"
}

private fun scoreDesktopAddress(interfaceName: String, hostAddress: String): Int {
    var score = 0
    val normalizedName = interfaceName.lowercase()
    if (hostAddress.startsWith("10.") || hostAddress.startsWith("172.") || hostAddress.startsWith("192.168.")) {
        score += 50
    }
    if ("wi-fi" in normalizedName || "wifi" in normalizedName || "wireless" in normalizedName || "wlan" in normalizedName) {
        score += 35
    }
    if ("ethernet" in normalizedName || "realtek" in normalizedName || "intel" in normalizedName) {
        score += 25
    }
    if ("virtual" in normalizedName) score -= 80
    if ("vmware" in normalizedName) score -= 80
    if ("hyper-v" in normalizedName) score -= 80
    if ("docker" in normalizedName) score -= 80
    if ("vethernet" in normalizedName) score -= 80
    if ("wsl" in normalizedName) score -= 80
    if ("tailscale" in normalizedName) score -= 20
    return score
}

private fun logDesktopSdpSummary(label: String, sdp: String) {
    val parsed = SdpBuilder.parse(sdp)
    println(
        "DesktopCallController: $label SDP c=${parsed?.ip ?: "unknown"} audio=${parsed?.audioPort ?: 0} video=${parsed?.videoPort ?: 0} fmtp=${parsed?.videoFmtp ?: emptyMap<Int, String>()}"
    )
}

private fun logDesktopRemoteSdp(label: String, remoteSdp: SdpInfo?) {
    if (remoteSdp == null) {
        println("DesktopCallController: $label remote SDP missing")
        return
    }
    println(
        "DesktopCallController: $label remote media ip=${remoteSdp.ip} audio=${remoteSdp.audioPort} video=${remoteSdp.videoPort} fmtp=${remoteSdp.videoFmtp}"
    )
}

private class ForwardingDesktopSipListener : SipClient.Listener {
    var delegate: DesktopCallSignalingListener? = null

    override fun onRegistered(username: String, contact: String) {
        delegate?.onRegistered(username, contact)
    }

    override fun onRegisterFailed(username: String, reason: String) {
        delegate?.onRegisterFailed(username, reason)
    }
}

class DesktopSipSignalingAdapter : DesktopCallSignalingPort {
    private val registrationForwarder = ForwardingDesktopSipListener()
    private val sipClient: SipClient = SipClient(registrationForwarder)

    override var listener: DesktopCallSignalingListener? = null
        set(value) {
            field = value
            registrationForwarder.delegate = value
            sipClient.setCallListener(
                object : SipClient.CallListener {
                    override fun onIncomingCall(
                        callId: String,
                        callerUri: String,
                        callerDisplay: String,
                        remoteSdp: SdpInfo?
                    ) {
                        value?.onIncomingCall(callId, callerUri, callerDisplay, remoteSdp)
                    }

                    override fun onCallRinging(callId: String) {
                        value?.onCallRinging(callId)
                    }

                    override fun onCallEstablished(callId: String, remoteSdp: SdpInfo?) {
                        value?.onCallEstablished(callId, remoteSdp)
                    }

                    override fun onCallEnded(callId: String, reason: String) {
                        value?.onCallEnded(callId, reason)
                    }

                    override fun onCallFailed(callId: String, reason: String) {
                        value?.onCallFailed(callId, reason)
                    }
                }
            )
        }

    override fun start(localIp: String, localSipPort: Int, serverIp: String, serverPort: Int) {
        sipClient.start(localIp, localSipPort, serverIp, serverPort)
    }

    override fun register(username: String, password: String, timeoutSeconds: Long): Boolean {
        return sipClient.register(username, password).get(timeoutSeconds, TimeUnit.SECONDS)
    }

    override fun invite(target: String, localSdp: String): String = sipClient.invite(target, localSdp)

    override fun answer(callId: String, localSdp: String) {
        sipClient.answer(callId, localSdp)
    }

    override fun reject(callId: String) {
        sipClient.reject(callId)
    }

    override fun hangup(callId: String) {
        sipClient.hangup(callId)
    }

    override fun stop() {
        sipClient.stop()
    }
}

class DesktopRealtimeMediaPort : DesktopCallMediaPort {
    private var baseRtpPort: Int = 0
    private var enableVideo: Boolean = false
    private var audioEngine: DesktopAudioEngine? = null
    private var rtpSession: RtpSession? = null
    private val videoEngine = DesktopVideoCallEngine()

    override val localPreview: StateFlow<BufferedImage?> = videoEngine.localPreview
    override val remotePreview: StateFlow<BufferedImage?> = videoEngine.remotePreview
    override val videoEvents = videoEngine.videoEvents

    override val isMuted: Boolean
        get() = audioEngine?.isMuted ?: false

    override val hasCamera: Boolean
        get() = videoEngine.hasCamera

    fun describeVideoStartupState(): String = videoEngine.describeStartupState()

    override fun prepareCall(
        callId: String,
        remoteUser: String,
        rtpPort: Int,
        enableVideo: Boolean
    ): Int {
        baseRtpPort = rtpPort
        this.enableVideo = enableVideo
        println(
            "DesktopRealtimeMediaPort: prepareCall callId=$callId remote=$remoteUser " +
                "audio=$rtpPort video=${if (enableVideo) rtpPort + 2 else 0} enableVideo=$enableVideo"
        )
        return rtpPort
    }

    override fun startAudioMedia(remoteSdp: SdpInfo) {
        stopAudioMedia()
        val codec = remoteSdp.preferredCodec() ?: SdpInfo.CodecInfo(0, "PCMU", 8000)
        println(
            "DesktopRealtimeMediaPort: starting audio local=$baseRtpPort " +
                "remote=${remoteSdp.ip}:${remoteSdp.audioPort} payload=${codec.payloadType}/${codec.name}"
        )
        val rtp = RtpSession(baseRtpPort, codec.payloadType)
        val audio = DesktopAudioEngine()
        audio.captureCallback = object : DesktopAudioEngine.CaptureCallback {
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
        audioEngine = audio
        rtpSession = rtp
    }

    override fun startVideoMedia(remoteSdp: SdpInfo) {
        if (!enableVideo || !remoteSdp.hasVideo()) {
            throw IllegalStateException("Remote SDP has no video")
        }
        println(
            "DesktopRealtimeMediaPort: starting video local=${baseRtpPort + 2} " +
                "remote=${remoteSdp.ip}:${remoteSdp.videoPort}"
        )
        videoEngine.start(baseRtpPort + 2, remoteSdp.ip, remoteSdp.videoPort)
    }

    override fun stopMedia() {
        println("DesktopRealtimeMediaPort: stopping media")
        stopAudioMedia()
        stopVideoMedia()
    }

    override fun stopVideoMedia() {
        println("DesktopRealtimeMediaPort: stopping video")
        videoEngine.stop()
    }

    override fun toggleMute(): Boolean {
        val next = !(audioEngine?.isMuted ?: false)
        audioEngine?.isMuted = next
        return next
    }

    private fun stopAudioMedia() {
        runCatching { audioEngine?.stop() }
        runCatching { rtpSession?.stop() }
        audioEngine = null
        rtpSession = null
    }
}

class DesktopCallController(
    private val scope: CoroutineScope,
    private val signalingPort: DesktopCallSignalingPort = DesktopSipSignalingAdapter(),
    private val mediaPort: DesktopCallMediaPort = DesktopRealtimeMediaPort(),
    private val remoteVideoTimeoutMs: Long = DEFAULT_REMOTE_VIDEO_TIMEOUT_MS,
    private val messageMonitor: DesktopMessageMonitor? = null
) {
    companion object {
        private const val DEFAULT_REMOTE_VIDEO_TIMEOUT_MS = 15_000L
    }

    private val _state = MutableStateFlow(DesktopCallState())
    val state: StateFlow<DesktopCallState> = _state.asStateFlow()

    val localPreview: StateFlow<BufferedImage?> = mediaPort.localPreview
    val remotePreview: StateFlow<BufferedImage?> = mediaPort.remotePreview

    private var localIp: String = ""
    private var activeCallId: String? = null
    private var incomingSdp: SdpInfo? = null
    private var currentCallTypeVideo: Boolean = false
    private var remoteVideoTimeoutJob: Job? = null
    private var monitorCallId: String? = null

    init {
        scope.launch {
            mediaPort.videoEvents.collect { event ->
                handleVideoEvent(event)
            }
        }

        signalingPort.listener = object : DesktopCallSignalingListener {
            override fun onRegistered(username: String, contact: String) {
                _state.value = _state.value.copy(status = "SIP ready", loggedIn = true)
            }

            override fun onRegisterFailed(username: String, reason: String) {
                _state.value = _state.value.copy(status = "SIP registration failed: $reason")
            }

            override fun onIncomingCall(
                callId: String,
                callerUri: String,
                callerDisplay: String,
                remoteSdp: SdpInfo?
            ) {
                incomingSdp = remoteSdp
                logDesktopRemoteSdp("Incoming INVITE", remoteSdp)
                if (remoteSdp?.hasVideo() == true) {
                    monitorCallId = callId
                    messageMonitor?.recordVideoCallRequested(
                        callId = callId,
                        peerUserId = callerDisplay.ifBlank {
                            callerUri.removePrefix("sip:").substringBefore('@')
                        },
                        direction = DesktopVideoCallDirection.INCOMING
                    )
                }
                _state.value = _state.value.copy(
                    incomingCallId = callId,
                    incomingCaller = callerDisplay.ifBlank {
                        callerUri.removePrefix("sip:").substringBefore('@')
                    },
                    videoEnabled = remoteSdp?.hasVideo() == true,
                    videoStarting = false,
                    videoReady = false,
                    videoErrorMessage = null,
                    isLocalPreviewReady = false,
                    isRemoteVideoReady = false,
                    status = if (remoteSdp?.hasVideo() == true) {
                        "Incoming video call"
                    } else {
                        "Incoming call"
                    }
                )
            }

            override fun onCallRinging(callId: String) {
                if (activeCallId == callId) {
                    _state.value = _state.value.copy(callState = "RINGING", status = "Remote ringing")
                }
            }

            override fun onCallEstablished(callId: String, remoteSdp: SdpInfo?) {
                if (activeCallId != callId) return
                logDesktopRemoteSdp("Call established", remoteSdp)
                remoteSdp?.let { mediaPort.startAudioMedia(it) }
                _state.value = _state.value.copy(callState = "ESTABLISHED", status = "In call")
                if (currentCallTypeVideo && remoteSdp?.hasVideo() == true) {
                    monitorCallId?.let { messageMonitor?.recordVideoCallAnswered(it) }
                    startVideoMedia(remoteSdp)
                } else if (currentCallTypeVideo) {
                    monitorCallId?.let {
                        messageMonitor?.recordVideoCallEnded(
                            callId = it,
                            result = DesktopVideoCallResult.FAILED,
                            failureReason = "Negotiation: remote side did not offer video"
                        )
                    }
                    _state.value = _state.value.copy(
                        videoStarting = false,
                        videoReady = false,
                        videoErrorMessage = "Negotiation: remote side did not offer video",
                        status = "Video failed"
                    )
                }
            }

            override fun onCallEnded(callId: String, reason: String) {
                if (activeCallId == null || activeCallId == callId) {
                    resetCall(reason.ifBlank { "Call ended" })
                }
            }

            override fun onCallFailed(callId: String, reason: String) {
                if (activeCallId == null || activeCallId == callId) {
                    monitorCallId?.let {
                        messageMonitor?.recordVideoCallEnded(
                            callId = it,
                            result = DesktopVideoCallResult.FAILED,
                            failureReason = reason
                        )
                    }
                    resetCall("Call failed: $reason")
                }
            }
        }
    }

    fun onUsernameChanged(value: String) {
        _state.value = _state.value.copy(username = value)
    }

    fun onPasswordChanged(value: String) {
        _state.value = _state.value.copy(password = value)
    }

    fun onServerIpChanged(value: String) {
        _state.value = _state.value.copy(serverIp = value)
    }

    fun onTargetChanged(value: String) {
        _state.value = _state.value.copy(targetNumber = value)
    }

    fun logout() {
        scope.launch(Dispatchers.IO) {
            resetCall("Logged out")
            signalingPort.stop()
            _state.value = DesktopCallState(status = "Logged out")
        }
    }

    fun makeAudioCall() {
        makeCall(enableVideo = false)
    }

    fun makeVideoCall() {
        makeCall(enableVideo = true)
    }

    private fun makeCall(enableVideo: Boolean) {
        val snapshot = _state.value
        if (!snapshot.loggedIn) {
            logInfo("makeCall blocked: not logged in enableVideo=$enableVideo")
            _state.value = snapshot.copy(status = "Please log in first")
            return
        }
        if (localIp.isBlank()) {
            logInfo("makeCall blocked: missing local IPv4 enableVideo=$enableVideo")
            _state.value = snapshot.copy(status = "Missing local IPv4")
            return
        }

        val userNum = snapshot.username.toIntOrNull() ?: 0
        val rtpPort = 50000 + (userNum % 1000) * 2
        val localSdp = if (enableVideo) {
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
        logDesktopSdpSummary("Local INVITE", localSdp)
        logInfo(
            "Starting ${if (enableVideo) "video" else "audio"} call " +
                "target=${snapshot.targetNumber} local=$localIp audio=$rtpPort video=${if (enableVideo) rtpPort + 2 else 0}"
        )

        currentCallTypeVideo = enableVideo
        if (enableVideo) {
            monitorCallId = "outgoing-${System.nanoTime()}"
            messageMonitor?.recordVideoCallRequested(
                callId = monitorCallId.orEmpty(),
                peerUserId = snapshot.targetNumber,
                direction = DesktopVideoCallDirection.OUTGOING
            )
        }
        mediaPort.prepareCall("desktop", snapshot.targetNumber, rtpPort, enableVideo)
        _state.value = snapshot.copy(
            status = if (enableVideo) "Starting video call..." else "Calling...",
            callState = "TRYING",
            remoteUser = snapshot.targetNumber,
            videoEnabled = enableVideo,
            videoStarting = enableVideo,
            videoReady = false,
            videoErrorMessage = null,
            isLocalPreviewReady = false,
            isRemoteVideoReady = false
        )
        scope.launch(Dispatchers.IO) {
            runCatching {
                activeCallId = signalingPort.invite(snapshot.targetNumber, localSdp)
                logInfo("INVITE sent callId=${activeCallId ?: "unknown"} target=${snapshot.targetNumber}")
            }.onFailure {
                logInfo("INVITE failed target=${snapshot.targetNumber} reason=${it.message}")
                monitorCallId?.let { callId ->
                    messageMonitor?.recordVideoCallEnded(
                        callId = callId,
                        result = DesktopVideoCallResult.FAILED,
                        failureReason = it.message
                    )
                }
                resetCall("Call failed: ${it.message}")
            }
        }
    }

    fun answerIncomingCall() {
        val callId = _state.value.incomingCallId ?: return
        val remote = incomingSdp ?: return
        val userNum = _state.value.username.toIntOrNull() ?: 0
        val rtpPort = 50000 + (userNum % 1000) * 2
        val enableVideo = remote.hasVideo()
        val localSdp = if (enableVideo) {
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
        logDesktopSdpSummary("Local 200 OK", localSdp)
        logInfo(
            "Answering ${if (enableVideo) "video" else "audio"} call callId=$callId " +
                "remote=${_state.value.incomingCaller} local=$localIp audio=$rtpPort video=${if (enableVideo) rtpPort + 2 else 0}"
        )
        currentCallTypeVideo = enableVideo
        activeCallId = callId
        if (enableVideo) {
            monitorCallId = callId
            messageMonitor?.recordVideoCallAnswered(callId)
        }
        mediaPort.prepareCall(callId, _state.value.incomingCaller, rtpPort, enableVideo)
        _state.value = _state.value.copy(
            incomingCallId = null,
            callState = "ESTABLISHED",
            remoteUser = _state.value.incomingCaller,
            videoEnabled = enableVideo,
            videoStarting = enableVideo,
            videoReady = false,
            videoErrorMessage = null,
            isLocalPreviewReady = false,
            isRemoteVideoReady = false,
            status = if (enableVideo) "Starting video" else "In call"
        )
        scope.launch(Dispatchers.IO) {
            signalingPort.answer(callId, localSdp)
            mediaPort.startAudioMedia(remote)
            if (enableVideo) {
                startVideoMedia(remote)
            }
        }
    }

    fun rejectIncomingCall() {
        val callId = _state.value.incomingCallId ?: return
        signalingPort.reject(callId)
        incomingSdp = null
        _state.value = _state.value.copy(
            incomingCallId = null,
            incomingCaller = "",
            status = "Call rejected"
        )
    }

    fun hangup() {
        val callId = activeCallId
        resetCall("Call ended")
        if (callId != null) {
            scope.launch(Dispatchers.IO) {
                signalingPort.hangup(callId)
            }
        }
    }

    fun toggleMute() {
        _state.value = _state.value.copy(isMuted = mediaPort.toggleMute())
    }

    suspend fun establishSipSession(
        username: String,
        password: String,
        serverIp: String
    ): Result<Unit> {
        val snapshot = _state.value.copy(username = username, password = password, serverIp = serverIp)
        _state.value = snapshot.copy(status = "Logging in to SIP...")
        val ip = desktopLocalIpv4Resolver(serverIp, 5060)
        if (ip.isNullOrBlank()) {
            val failure = snapshot.copy(status = "Unable to resolve local IPv4 route")
            _state.value = failure
            return Result.failure(IllegalStateException(failure.status))
        }
        localIp = ip
        println("DesktopCallController: resolved local IPv4 $localIp for server $serverIp:5060")
        val userNum = username.toIntOrNull() ?: 0
        val sipPort = 40000 + (userNum % 10_000)
        return runCatching {
            signalingPort.start(localIp, sipPort, serverIp, 5060)
            signalingPort.register(username, password)
        }.mapCatching { ok ->
            if (!ok) {
                throw IllegalStateException("SIP registration timed out")
            }
            _state.value = _state.value.copy(loggedIn = true, status = "SIP ready")
            Unit
        }.onFailure {
            _state.value = snapshot.copy(status = "SIP login failed: ${it.message}")
        }
    }

    private fun startVideoMedia(remoteSdp: SdpInfo) {
        logInfo("Starting negotiated video media remote=${remoteSdp.ip}:${remoteSdp.videoPort}")
        runCatching {
            mediaPort.startVideoMedia(remoteSdp)
        }.onFailure {
            logInfo("Video media start failed: ${it.message}")
            cancelRemoteVideoTimeout()
            _state.value = _state.value.copy(
                status = "Video failed",
                videoStarting = false,
                videoReady = false,
                videoErrorMessage = it.message ?: "Failed to start video",
                isLocalPreviewReady = false,
                isRemoteVideoReady = false
            )
        }
    }

    private fun handleVideoEvent(event: VideoSessionEvent) {
        if (!currentCallTypeVideo && event !is VideoSessionEvent.Stopped) {
            return
        }

        logInfo("Video event $event")
        when (event) {
            VideoSessionEvent.Starting -> {
                startRemoteVideoTimeout()
                _state.value = _state.value.copy(
                    status = "Starting video",
                    videoStarting = true,
                    videoReady = false,
                    videoErrorMessage = null,
                    isLocalPreviewReady = false,
                    isRemoteVideoReady = false
                )
            }

            VideoSessionEvent.LocalCaptureStarted -> {
                val snapshot = _state.value
                _state.value = snapshot.copy(
                    status = if (snapshot.isRemoteVideoReady) "Video call active" else "Starting video",
                    videoReady = true,
                    videoErrorMessage = null,
                    isLocalPreviewReady = true
                )
            }

            VideoSessionEvent.FirstRemoteFrameReceived -> {
                cancelRemoteVideoTimeout()
                monitorCallId?.let { messageMonitor?.recordVideoCallFirstRemoteFrame(it) }
                _state.value = _state.value.copy(
                    status = "Video call active",
                    videoStarting = false,
                    videoReady = true,
                    videoErrorMessage = null,
                    isRemoteVideoReady = true
                )
            }

            is VideoSessionEvent.Failed -> {
                cancelRemoteVideoTimeout()
                logInfo("Video failed ${formatVideoError(event)}")
                monitorCallId?.let {
                    messageMonitor?.recordVideoCallEnded(
                        callId = it,
                        result = DesktopVideoCallResult.FAILED,
                        failureReason = formatVideoError(event)
                    )
                }
                _state.value = _state.value.copy(
                    status = "Video failed",
                    videoStarting = false,
                    videoReady = false,
                    videoErrorMessage = formatVideoError(event),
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
        remoteVideoTimeoutJob = scope.launch {
            delay(remoteVideoTimeoutMs)
            val snapshot = _state.value
            if (
                currentCallTypeVideo &&
                snapshot.callState == "ESTABLISHED" &&
                snapshot.videoEnabled &&
                !snapshot.isRemoteVideoReady
            ) {
                val diagnostics = (mediaPort as? DesktopRealtimeMediaPort)?.describeVideoStartupState()
                println(
                    "DesktopCallController: remote video timeout remote=${snapshot.remoteUser} diagnostics=${diagnostics ?: "unavailable"}"
                )
                monitorCallId?.let {
                    messageMonitor?.recordVideoCallEnded(
                        callId = it,
                        result = DesktopVideoCallResult.FAILED,
                        failureReason = "Timeout: Timed out waiting for remote video frame"
                    )
                }
                _state.value = snapshot.copy(
                    status = "Video failed",
                    videoStarting = false,
                    videoErrorMessage = "Timeout: Timed out waiting for remote video frame"
                )
            }
        }
    }

    private fun cancelRemoteVideoTimeout() {
        remoteVideoTimeoutJob?.cancel()
        remoteVideoTimeoutJob = null
    }

    private fun formatVideoError(event: VideoSessionEvent.Failed): String {
        return "${event.stage.label}: ${event.message}"
    }

    private fun resetCall(status: String) {
        logInfo("Reset call status=$status activeCallId=${activeCallId ?: "none"} video=$currentCallTypeVideo")
        cancelRemoteVideoTimeout()
        if (currentCallTypeVideo) {
            monitorCallId?.let {
                messageMonitor?.recordVideoCallEnded(it, DesktopVideoCallResult.ENDED)
            }
        }
        mediaPort.stopMedia()
        activeCallId = null
        incomingSdp = null
        currentCallTypeVideo = false
        monitorCallId = null
        _state.value = _state.value.copy(
            callState = "IDLE",
            remoteUser = "",
            incomingCallId = null,
            incomingCaller = "",
            isMuted = false,
            videoEnabled = false,
            videoStarting = false,
            videoReady = false,
            videoErrorMessage = null,
            isLocalPreviewReady = false,
            isRemoteVideoReady = false,
            status = status
        )
    }

    private fun logInfo(message: String) {
        println("DesktopCallController: $message")
    }

}
