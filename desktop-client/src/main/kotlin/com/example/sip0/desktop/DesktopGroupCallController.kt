package com.example.sip0.desktop

import com.example.sip0.messaging.client.core.SessionStorePort
import com.example.sip0.messaging.client.core.SocketDomainEvent
import com.example.sip0.messaging.client.core.api.GroupApi
import com.example.sip0.core.sip.SdpInfo
import com.example.sip0.messaging.contract.CreateGroupCallRequest
import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.GroupCallParticipantDto
import com.example.sip0.messaging.contract.GroupCallRtpPortSelector
import com.example.sip0.messaging.contract.GroupCallRoomUiState
import com.example.sip0.messaging.contract.GroupCallSessionDto
import com.example.sip0.messaging.contract.InviteGroupCallParticipantsRequest
import com.example.sip0.messaging.contract.JoinGroupCallRequest
import com.example.sip0.messaging.contract.MediaEndpointDto
import com.example.sip0.messaging.contract.UpdateGroupCallMediaStateRequest
import com.example.sip0.messaging.contract.groupCallRoomUiState
import com.example.sip0.messaging.contract.reinvitableGroupCallUserIds
import com.example.sip0.messaging.contract.shouldShowGroupCallInvite
import java.awt.image.BufferedImage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DesktopGroupCallState(
    val session: GroupCallSessionDto? = null,
    val inviteVisible: Boolean = false,
    val inCall: Boolean = false,
    val isMinimized: Boolean = false,
    val isJoining: Boolean = false,
    val micEnabled: Boolean = true,
    val cameraEnabled: Boolean = true,
    val videoStarting: Boolean = false,
    val videoReady: Boolean = false,
    val videoErrorMessage: String? = null,
    val isLocalPreviewReady: Boolean = false,
    val isRemoteVideoReady: Boolean = false,
    val mediaPeerUserId: String? = null,
    val mediaPeerUserIds: List<String> = emptyList(),
    val remoteVideoReadyUserIds: Set<String> = emptySet(),
    val selfUserId: String = "",
    val dismissedCallIds: Set<String> = emptySet(),
    val status: String = ""
) {
    val roomUiState: GroupCallRoomUiState
        get() = groupCallRoomUiState(
            session = session,
            selfUserId = selfUserId,
            inCall = inCall,
            isMinimized = isMinimized,
            dismissedCallIds = dismissedCallIds,
            remoteVideoReadyUserIds = remoteVideoReadyUserIds,
            hasMediaError = !videoErrorMessage.isNullOrBlank() ||
                status.contains("failed", ignoreCase = true),
            isJoining = isJoining
        )

    val productState: GroupCallProductState
        get() = roomUiState.productState
}

class DesktopGroupCallController(
    private val scope: CoroutineScope,
    private val sessionStore: SessionStorePort,
    private val groupApi: GroupApi,
    private val groupMediaPort: DesktopGroupCallMediaPort = DesktopGroupRealtimeMediaPort(scope),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val localRtpPortSelector: GroupCallRtpPortSelector = GroupCallRtpPortSelector(baseAudioPort = 54000)
) {
    private val dismissedCallIds = mutableSetOf<String>()
    private val _state = MutableStateFlow(
        DesktopGroupCallState(
            selfUserId = sessionStore.cached.sipUserId,
            dismissedCallIds = dismissedCallIds.toSet()
        )
    )
    val state: StateFlow<DesktopGroupCallState> = _state.asStateFlow()
    val localPreview: StateFlow<BufferedImage?> = groupMediaPort.localPreview
    val remotePreviews: StateFlow<Map<String, BufferedImage?>> = groupMediaPort.remotePreviews

    private var localEndpoint: MediaEndpointDto? = null
    private var activeRemoteUserIds: Set<String> = emptySet()
    private val ringingReportedCallIds = mutableSetOf<String>()

    init {
        scope.launch {
            groupMediaPort.videoEvents.collect { event ->
                handleVideoEvent(event)
            }
        }
    }

    fun startCall(groupId: String, invitedUserIds: List<String>? = null) {
        logInfo("Starting group call group=$groupId invitees=${invitedUserIds ?: emptyList<String>()}")
        scope.launch(ioDispatcher) {
            _state.value = _state.value.copy(
                inviteVisible = false,
                inCall = false,
                isMinimized = false,
                isJoining = true,
                status = "Starting group call"
            )
            runCatching {
                val endpoint = localEndpoint()
                localEndpoint = endpoint
                logInfo("Create group call localEndpoint=${endpoint.describe()}")
                groupApi.createCall(groupId, CreateGroupCallRequest(endpoint, invitedUserIds))
            }.onSuccess { session ->
                logInfo("Group call created callId=${session.callId} participants=${session.participants.describeParticipants()}")
                _state.value = _state.value.copy(
                    session = session,
                    inviteVisible = false,
                    inCall = true,
                    isMinimized = false,
                    isJoining = false,
                    status = "Group call started"
                )
                startMediaIfPossible(session)
            }.onFailure { error ->
                if (error.isConflict()) {
                    logInfo("Create group call conflict; joining active call group=$groupId")
                    localEndpoint = null
                    joinActiveCall(groupId)
                } else {
                    logInfo("Create group call failed group=$groupId reason=${error.message}")
                    _state.value = _state.value.copy(
                        isJoining = false,
                        status = "Group call failed: ${error.message}"
                    )
                }
            }
        }
    }

    fun joinCurrentCall() {
        val session = _state.value.session ?: return
        logInfo("Joining current group call callId=${session.callId}")
        if (_state.value.inCall && selfParticipantState(session) == "JOINED") {
            _state.value = _state.value.copy(
                inviteVisible = false,
                isMinimized = false,
                isJoining = false,
                status = "Group video active"
            )
            return
        }
        val inviteVisibleBeforeJoin = _state.value.inviteVisible
        scope.launch(ioDispatcher) {
            _state.value = _state.value.copy(
                inviteVisible = inviteVisibleBeforeJoin,
                isMinimized = false,
                isJoining = true,
                status = "Joining group call"
            )
            runCatching {
                val endpoint = localEndpoint()
                localEndpoint = endpoint
                logInfo("Join group call localEndpoint=${endpoint.describe()}")
                groupApi.joinCall(session.callId, JoinGroupCallRequest(endpoint))
            }.onSuccess {
                logInfo("Joined group call callId=${it.callId} participants=${it.participants.describeParticipants()}")
                _state.value = _state.value.copy(
                    session = it,
                    inviteVisible = false,
                    inCall = true,
                    isMinimized = false,
                    isJoining = false,
                    status = "Joined group call"
                )
                startMediaIfPossible(it)
            }.onFailure {
                logInfo("Join group call failed callId=${session.callId} reason=${it.message}")
                _state.value = _state.value.copy(
                    isJoining = false,
                    inviteVisible = inviteVisibleBeforeJoin,
                    status = "Join failed: ${it.message}"
                )
            }
        }
    }

    fun joinActiveCall(groupId: String) {
        logInfo("Fetching active group call group=$groupId")
        scope.launch(ioDispatcher) {
            _state.value = _state.value.copy(
                inviteVisible = false,
                isMinimized = false,
                isJoining = true,
                status = "Joining group call"
            )
            runCatching { groupApi.activeCall(groupId) }
                .onSuccess {
                    logInfo("Active group call found callId=${it.callId} participants=${it.participants.describeParticipants()}")
                    _state.value = _state.value.copy(session = it)
                    joinCurrentCall()
                }
                .onFailure {
                    logInfo("No active group call group=$groupId reason=${it.message}")
                    _state.value = _state.value.copy(isJoining = false, status = "No active call")
                }
        }
    }

    fun refreshActiveCall(groupId: String) {
        scope.launch(ioDispatcher) {
            runCatching { groupApi.activeCall(groupId) }
                .onSuccess { session ->
                    if (session.status == "ACTIVE") {
                        if ((_state.value.inCall || _state.value.isMinimized) && !isCurrentUserJoined(session)) {
                            clearLocalCallState(session)
                        } else {
                            _state.value = _state.value.copy(session = session)
                        }
                    }
                }
        }
    }

    fun rejectCurrentCall() {
        val session = _state.value.session ?: return
        scope.launch(ioDispatcher) {
            runCatching { groupApi.rejectCall(session.callId) }
                .onSuccess {
                    _state.value = _state.value.copy(
                        session = it,
                        inviteVisible = false,
                        inCall = false,
                        isMinimized = false,
                        isJoining = false,
                        status = "Rejected group call"
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(
                        isJoining = false,
                        status = "Reject group call failed: ${error.message}"
                    )
                }
        }
    }

    fun ignoreInvite() {
        val session = _state.value.session ?: return
        dismissedCallIds += session.callId
        setState(_state.value.copy(inviteVisible = false, isJoining = false, status = "Invitation ignored"))
        scope.launch(ioDispatcher) {
            runCatching { groupApi.ignoreCall(session.callId) }
                .onSuccess {
                    setState(_state.value.copy(
                        session = it,
                        inviteVisible = false,
                        inCall = false,
                        isMinimized = false,
                        isJoining = false,
                        status = "Invitation ignored"
                    ))
                }
                .onFailure {
                    setState(_state.value.copy(inviteVisible = false, isJoining = false, status = "Invitation ignored"))
                }
        }
    }

    fun leaveCurrentCall() {
        val session = _state.value.session ?: return
        logInfo("Leaving group call callId=${session.callId}")
        scope.launch(ioDispatcher) {
            runCatching { groupApi.leaveCall(session.callId) }
                .onSuccess {
                    logInfo("Left group call callId=${session.callId}")
                    stopMedia()
                    _state.value = _state.value.copy(
                        session = it,
                        inviteVisible = false,
                        inCall = false,
                        isMinimized = false,
                        isJoining = false,
                        videoStarting = false,
                        videoReady = false,
                        videoErrorMessage = null,
                        isLocalPreviewReady = false,
                        isRemoteVideoReady = false,
                        mediaPeerUserId = null,
                        mediaPeerUserIds = emptyList(),
                        remoteVideoReadyUserIds = emptySet(),
                        status = "Left group call"
                    )
                }
                .onFailure { error ->
                    logInfo("Leave group call failed callId=${session.callId} reason=${error.message}")
                    _state.value = _state.value.copy(
                        isJoining = false,
                        status = "Leave group call failed: ${error.message}"
                    )
                }
        }
    }

    fun toggleMic() {
        val muted = groupMediaPort.toggleMute()
        _state.value = _state.value.copy(micEnabled = !muted)
        syncMediaState()
    }

    fun minimizeCall() {
        if (!_state.value.inCall) return
        _state.value = _state.value.copy(inviteVisible = false, isMinimized = true)
    }

    fun restoreCall() {
        if (!_state.value.inCall) return
        _state.value = _state.value.copy(isMinimized = false)
    }

    fun inviteMissingParticipants() {
        val session = _state.value.session ?: return
        if (!_state.value.inCall || selfParticipantState(session) != "JOINED") {
            _state.value = _state.value.copy(status = "请先加入群视频通话")
            return
        }
        val targetUserIds = reinvitableGroupCallUserIds(
            participants = session.participants,
            selfUserId = sessionStore.cached.sipUserId
        )
        if (targetUserIds.isEmpty()) {
            _state.value = _state.value.copy(status = "暂无可再次邀请的成员")
            return
        }
        scope.launch(ioDispatcher) {
            runCatching {
                groupApi.inviteParticipants(
                    session.callId,
                    InviteGroupCallParticipantsRequest(userIds = targetUserIds)
                )
            }.onSuccess { invited ->
                _state.value = _state.value.copy(
                    session = invited,
                    inviteVisible = false,
                    status = "再次邀请 ${targetUserIds.size} 位成员"
                )
            }.onFailure { error ->
                _state.value = _state.value.copy(status = "再次邀请失败: ${error.message}")
            }
        }
    }

    fun inviteParticipants(userIds: List<String>) {
        val session = _state.value.session ?: return
        if (!_state.value.inCall || selfParticipantState(session) != "JOINED") {
            _state.value = _state.value.copy(status = "请先加入群视频通话")
            return
        }
        val selfUserId = sessionStore.cached.sipUserId
        val targetUserIds = userIds
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != selfUserId }
            .distinct()
        if (targetUserIds.isEmpty()) {
            _state.value = _state.value.copy(status = "请选择要邀请的成员")
            return
        }
        scope.launch(ioDispatcher) {
            runCatching {
                groupApi.inviteParticipants(
                    session.callId,
                    InviteGroupCallParticipantsRequest(userIds = targetUserIds)
                )
            }.onSuccess { invited ->
                _state.value = _state.value.copy(
                    session = invited,
                    inviteVisible = false,
                    status = "邀请 ${targetUserIds.size} 位成员"
                )
            }.onFailure { error ->
                _state.value = _state.value.copy(status = "邀请成员失败: ${error.message}")
            }
        }
    }

    fun toggleCamera() {
        val next = !_state.value.cameraEnabled
        logInfo("Toggle group camera enabled=$next")
        _state.value = _state.value.copy(cameraEnabled = next)
        if (!next) {
            groupMediaPort.setCameraEnabled(false)
            _state.value = _state.value.copy(
                videoStarting = false,
                videoReady = _state.value.isRemoteVideoReady,
                isLocalPreviewReady = false,
                isRemoteVideoReady = _state.value.isRemoteVideoReady
            )
        } else {
            groupMediaPort.setCameraEnabled(true)
            _state.value.session?.let { session ->
                scope.launch(ioDispatcher) { startMediaIfPossible(session) }
            }
        }
        syncMediaState()
    }

    fun onSocketEvent(event: SocketDomainEvent) {
        when (event) {
            is SocketDomainEvent.GroupCallInvite -> applyInvite(event.payload)
            is SocketDomainEvent.GroupCallRinging -> applyInvite(event.payload)
            is SocketDomainEvent.GroupCallCreate,
            is SocketDomainEvent.GroupCallJoin,
            is SocketDomainEvent.GroupCallLeave,
            is SocketDomainEvent.GroupCallReject,
            is SocketDomainEvent.GroupCallIgnore,
            is SocketDomainEvent.GroupCallMemberUpdate,
            is SocketDomainEvent.GroupCallMediaUpdate -> {
                val payload = when (event) {
                    is SocketDomainEvent.GroupCallCreate -> event.payload
                    is SocketDomainEvent.GroupCallJoin -> event.payload
                    is SocketDomainEvent.GroupCallLeave -> event.payload
                    is SocketDomainEvent.GroupCallReject -> event.payload
                    is SocketDomainEvent.GroupCallIgnore -> event.payload
                    is SocketDomainEvent.GroupCallMemberUpdate -> event.payload
                    is SocketDomainEvent.GroupCallMediaUpdate -> event.payload
                    else -> return
                }
                val stillInCall = payload.participants.any {
                    it.userId == sessionStore.cached.sipUserId && it.state == "JOINED"
                }
                if (stillInCall) {
                    logInfo("Socket group call update ${event::class.simpleName} callId=${payload.callId} stillInCall=true")
                    _state.value = _state.value.copy(
                        session = payload,
                        inCall = true,
                        inviteVisible = false,
                        isJoining = false
                    )
                    scope.launch(ioDispatcher) { startMediaIfPossible(payload) }
                } else {
                    logInfo("Socket group call update ${event::class.simpleName} callId=${payload.callId} stillInCall=false")
                    clearLocalCallState(payload)
                }
            }
            is SocketDomainEvent.GroupCallEnd -> {
                logInfo("Socket group call ended callId=${event.payload.callId}")
                stopMedia()
                _state.value = DesktopGroupCallState(
                    session = event.payload,
                    status = "Group call ended"
                )
            }
            else -> Unit
        }
    }

    private fun applyInvite(session: GroupCallSessionDto) {
        logInfo("Incoming group call invite callId=${session.callId} participants=${session.participants.describeParticipants()}")
        setState(_state.value.copy(
            session = session,
            inviteVisible = shouldShowInvite(session),
            status = "Incoming group call"
        ))
        reportRingingIfNeeded(session)
    }

    private fun shouldShowInvite(session: GroupCallSessionDto): Boolean {
        return shouldShowGroupCallInvite(
            session = session,
            selfUserId = sessionStore.cached.sipUserId,
            inCall = _state.value.inCall,
            dismissedCallIds = dismissedCallIds
        )
    }

    private fun setState(state: DesktopGroupCallState) {
        _state.value = state.copy(
            selfUserId = sessionStore.cached.sipUserId,
            dismissedCallIds = dismissedCallIds.toSet()
        )
    }

    private fun startMediaIfPossible(session: GroupCallSessionDto) {
        if (!_state.value.inCall) return
        val joinedRemotes = session.participants.filter {
            it.userId != sessionStore.cached.sipUserId &&
                it.state == "JOINED" &&
                it.endpoint != null
        }
        val ownEndpoint = localEndpoint ?: session.participants
            .firstOrNull { it.userId == sessionStore.cached.sipUserId }
            ?.endpoint
            ?: return
        val peers = joinedRemotes.mapNotNull { participant ->
            val endpoint = participant.endpoint ?: return@mapNotNull null
            DesktopGroupMediaPeer(
                userId = participant.userId,
                displayName = participant.displayName,
                endpoint = endpoint,
                sdp = endpoint.toSdpInfo()
            )
        }
        val hasLiveKitJoinInfo = !session.liveKit?.joinToken.isNullOrBlank()
        if (peers.isEmpty() && !hasLiveKitJoinInfo) {
            logInfo("Group media waiting for remote participants callId=${session.callId}")
            if (activeRemoteUserIds.isNotEmpty()) {
                stopMedia()
                _state.value = _state.value.copy(
                    mediaPeerUserId = null,
                    videoStarting = false,
                    videoReady = false,
                    videoErrorMessage = null,
                    isLocalPreviewReady = false,
                    isRemoteVideoReady = false,
                    mediaPeerUserIds = emptyList(),
                    remoteVideoReadyUserIds = emptySet(),
                    status = "Waiting for another member to join"
                )
            }
            return
        }

        val peerIds = peers.map { it.userId }.toSet()
        logInfo(
            "Starting/updating group media callId=${session.callId} " +
                "local=${ownEndpoint.describe()} peers=${peers.describePeers()}"
        )
        val actualEndpoint = runCatching {
            if (activeRemoteUserIds.isEmpty()) {
                groupMediaPort.startMedia(ownEndpoint, peers, session.liveKit)
            } else {
                groupMediaPort.updatePeers(peers, session.liveKit) ?: ownEndpoint
            }
        }.getOrElse { error ->
            logInfo("Group media startup failed callId=${session.callId} reason=${error.message}")
            handleMediaStartupFailure(error)
            return
        }
        logInfo("Group media connected callId=${session.callId} actualLocal=${actualEndpoint.describe()} peers=$peerIds")
        syncActualEndpointIfNeeded(actualEndpoint)
        activeRemoteUserIds = peerIds
        val retainedReadyPeers = _state.value.remoteVideoReadyUserIds.intersect(peerIds)
        _state.value = _state.value.copy(
            mediaPeerUserId = peers.firstOrNull()?.userId,
            mediaPeerUserIds = peers.map { it.userId },
            remoteVideoReadyUserIds = retainedReadyPeers,
            isRemoteVideoReady = retainedReadyPeers.isNotEmpty(),
            videoErrorMessage = null,
            status = if (peers.isEmpty()) {
                "LiveKit room connected"
            } else {
                "Group media connected to ${peers.size} member${if (peers.size == 1) "" else "s"}"
            }
        )
    }

    private fun handleMediaStartupFailure(error: Throwable) {
        stopMedia()
        val message = error.readableMessage("unknown media startup error")
        logInfo("Group media failed: $message")
        _state.value = _state.value.copy(
            mediaPeerUserId = null,
            videoStarting = false,
            videoReady = false,
            videoErrorMessage = message,
            isLocalPreviewReady = false,
            isRemoteVideoReady = false,
            mediaPeerUserIds = emptyList(),
            remoteVideoReadyUserIds = emptySet(),
            status = "Group media failed: $message"
        )
    }

    private fun stopMedia() {
        logInfo("Stopping group media activePeers=$activeRemoteUserIds")
        runCatching { groupMediaPort.stopMedia() }
        activeRemoteUserIds = emptySet()
    }

    private fun Throwable.readableMessage(fallback: String): String {
        return message?.takeIf { it.isNotBlank() } ?: this::class.java.simpleName.ifBlank { fallback }
    }

    private fun isCurrentUserJoined(session: GroupCallSessionDto): Boolean {
        return session.participants.any {
            it.userId == sessionStore.cached.sipUserId && it.state == "JOINED"
        }
    }

    private fun clearLocalCallState(session: GroupCallSessionDto) {
        stopMedia()
        _state.value = _state.value.copy(
            session = session,
            inCall = false,
            isMinimized = false,
            inviteVisible = false,
            isJoining = false,
            videoStarting = false,
            videoReady = false,
            videoErrorMessage = null,
            isLocalPreviewReady = false,
            isRemoteVideoReady = false,
            mediaPeerUserId = null,
            mediaPeerUserIds = emptyList(),
            remoteVideoReadyUserIds = emptySet()
        )
    }

    private fun syncActualEndpointIfNeeded(actualEndpoint: MediaEndpointDto) {
        val previous = localEndpoint ?: return
        if (previous.sameMediaAddress(actualEndpoint)) return
        logInfo("Syncing fallback group media endpoint previous=${previous.describe()} actual=${actualEndpoint.describe()}")
        localEndpoint = actualEndpoint
        syncMediaState(endpoint = actualEndpoint)
    }

    private fun syncMediaState(endpoint: MediaEndpointDto? = null) {
        val current = _state.value
        val callId = current.session?.callId ?: return
        if (!current.inCall) return
        val request = UpdateGroupCallMediaStateRequest(
            micEnabled = current.micEnabled,
            cameraEnabled = current.cameraEnabled,
            endpoint = endpoint
        )
        scope.launch(ioDispatcher) {
            runCatching { groupApi.updateMediaState(callId, request) }
                .onSuccess { session ->
                    logInfo(
                        "Synced group media state callId=$callId mic=${request.micEnabled} " +
                            "camera=${request.cameraEnabled} endpoint=${request.endpoint?.describe() ?: "unchanged"}"
                    )
                    _state.value = _state.value.copy(session = session)
                }
                .onFailure { error ->
                    logInfo("Media state sync failed callId=$callId reason=${error.message}")
                    _state.value = _state.value.copy(status = "Media state sync failed: ${error.message}")
                }
        }
    }

    private fun MediaEndpointDto.sameMediaAddress(other: MediaEndpointDto): Boolean {
        return userId == other.userId &&
            ip == other.ip &&
            audioPort == other.audioPort &&
            videoPort == other.videoPort &&
            audioPayloadType == other.audioPayloadType &&
            videoPayloadType == other.videoPayloadType &&
            hasAudio == other.hasAudio &&
            hasVideo == other.hasVideo
    }

    private fun handleVideoEvent(event: DesktopGroupVideoEvent) {
        logInfo("Group video event $event")
        when (event) {
            is DesktopGroupVideoEvent.Starting -> _state.value = _state.value.copy(
                status = "Starting group video",
                videoStarting = true,
                videoReady = false,
                videoErrorMessage = null,
                isLocalPreviewReady = false,
                isRemoteVideoReady = false,
                remoteVideoReadyUserIds = emptySet()
            )

            is DesktopGroupVideoEvent.LocalCaptureStarted -> _state.value = _state.value.copy(
                status = if (_state.value.isRemoteVideoReady) "Group video active" else "Starting group video",
                videoReady = true,
                videoErrorMessage = null,
                isLocalPreviewReady = true
            )

            is DesktopGroupVideoEvent.FirstRemoteFrameReceived -> {
                val userId = event.userId
                if (userId != null && userId !in activeRemoteUserIds) {
                    return
                }
                val readyPeers = if (userId == null) {
                    _state.value.remoteVideoReadyUserIds
                } else {
                    _state.value.remoteVideoReadyUserIds + userId
                }
                _state.value = _state.value.copy(
                    status = "Group video active",
                    videoStarting = false,
                    videoReady = true,
                    videoErrorMessage = null,
                    isRemoteVideoReady = readyPeers.isNotEmpty() || userId == null,
                    remoteVideoReadyUserIds = readyPeers
                )
            }

            is DesktopGroupVideoEvent.Failed -> _state.value = _state.value.copy(
                status = "Group video failed",
                videoStarting = false,
                videoReady = false,
                videoErrorMessage = "${event.stage.label}: ${event.message}",
                isLocalPreviewReady = false,
                isRemoteVideoReady = false,
                remoteVideoReadyUserIds = emptySet()
            )

            DesktopGroupVideoEvent.Stopped -> Unit
        }
    }

    private fun MediaEndpointDto.toSdpInfo(): SdpInfo {
        return SdpInfo(
            ip = ip,
            audioPort = audioPort,
            codecs = listOf(SdpInfo.CodecInfo(audioPayloadType, if (audioPayloadType == 8) "PCMA" else "PCMU", 8000)),
            videoPort = videoPort,
            videoCodecs = if (hasVideo) listOf(SdpInfo.CodecInfo(videoPayloadType, "H264", 90000)) else emptyList(),
            videoFmtp = if (hasVideo) {
                mapOf(videoPayloadType to "profile-level-id=42e01f;packetization-mode=1")
            } else {
                emptyMap()
            }
        )
    }

    private fun localEndpoint(): MediaEndpointDto {
        val userId = sessionStore.cached.sipUserId
        val ports = localRtpPortSelector.selectForUser(userId)
        return MediaEndpointDto(
            userId = userId,
            ip = resolveDesktopLocalIpv4(sessionStore.cached.serverHost, 5060).orEmpty(),
            audioPort = ports.audioPort,
            videoPort = ports.videoPort,
            audioPayloadType = 0,
            videoPayloadType = 96,
            hasAudio = true,
            hasVideo = true
        )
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

    private fun List<GroupCallParticipantDto>.describeParticipants(): String {
        if (isEmpty()) return "[]"
        return joinToString(prefix = "[", postfix = "]") { participant ->
            "${participant.userId}:${participant.state}:${participant.endpoint?.describe() ?: "no-endpoint"}"
        }
    }

    private fun logInfo(message: String) {
        println("DesktopGroupCallController: $message")
    }

    private fun reportRingingIfNeeded(session: GroupCallSessionDto) {
        val userId = sessionStore.cached.sipUserId
        val participant = session.participants.firstOrNull { it.userId == userId } ?: return
        if (session.status != "ACTIVE" || participant.state != "INVITED") return
        if (!ringingReportedCallIds.add(session.callId)) return
        scope.launch(ioDispatcher) {
            runCatching { groupApi.ringingCall(session.callId) }
                .onSuccess { applyInvite(it) }
        }
    }

    private fun selfParticipantState(session: GroupCallSessionDto): String? {
        return session.participants.firstOrNull { it.userId == sessionStore.cached.sipUserId }?.state
    }

    private fun Throwable.isConflict(): Boolean {
        val text = message.orEmpty()
        return text.contains("409", ignoreCase = true) ||
            text.contains("conflict", ignoreCase = true) ||
            text.contains("active call", ignoreCase = true)
    }
}
