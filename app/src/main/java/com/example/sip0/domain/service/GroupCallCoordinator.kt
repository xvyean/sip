package com.example.sip0.domain.service

import android.view.Surface
import com.example.sip0.app.session.SessionSnapshot
import com.example.sip0.call.AndroidGroupCallMediaPort
import com.example.sip0.call.AndroidGroupMediaPeer
import com.example.sip0.call.GroupVideoSessionEvent
import com.example.sip0.call.VideoFailureStage
import com.example.sip0.data.remote.api.GroupApi
import com.example.sip0.data.remote.dto.CreateGroupCallRequest
import com.example.sip0.data.remote.dto.GroupCallSessionDto
import com.example.sip0.data.remote.dto.InviteGroupCallParticipantsRequest
import com.example.sip0.data.remote.dto.JoinGroupCallRequest
import com.example.sip0.data.remote.dto.MediaEndpointDto
import com.example.sip0.data.remote.dto.UpdateGroupCallMediaStateRequest
import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.GroupCallRoomUiState
import com.example.sip0.messaging.contract.GroupCallRtpPortSelector
import com.example.sip0.messaging.contract.groupCallRoomUiState
import com.example.sip0.messaging.contract.reinvitableGroupCallUserIds
import com.example.sip0.messaging.contract.shouldShowGroupCallInvite
import com.example.sip0.sip.SdpInfo
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Collections
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class GroupCallUiState(
    val session: GroupCallSessionDto? = null,
    val inviteVisible: Boolean = false,
    val inCall: Boolean = false,
    val isMinimized: Boolean = false,
    val isJoining: Boolean = false,
    val micEnabled: Boolean = true,
    val cameraEnabled: Boolean = true,
    val videoStarting: Boolean = false,
    val videoReady: Boolean = false,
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
            hasMediaError = status.contains("failed", ignoreCase = true),
            isJoining = isJoining
        )

    val productState: GroupCallProductState
        get() = roomUiState.productState
}

class GroupCallCoordinator(
    private val sessionStore: GroupCallSessionStorePort,
    private val groupApi: GroupApi,
    private val mediaPort: AndroidGroupCallMediaPort,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val localRtpPortSelector: GroupCallRtpPortSelector = GroupCallRtpPortSelector(baseAudioPort = 52000)
) {
    private val dismissedCallIds = mutableSetOf<String>()
    private val _state = MutableStateFlow(
        GroupCallUiState(
            selfUserId = sessionStore.cached.sipUserId,
            dismissedCallIds = dismissedCallIds.toSet()
        )
    )
    val state: StateFlow<GroupCallUiState> = _state.asStateFlow()
    private var localEndpoint: MediaEndpointDto? = null
    private var activeRemoteUserIds: Set<String> = emptySet()
    private val ringingReportedCallIds = mutableSetOf<String>()

    init {
        scope.launch {
            mediaPort.videoEvents.collect { event ->
                when (event) {
                    GroupVideoSessionEvent.Starting -> _state.value = _state.value.copy(
                        videoStarting = true,
                        videoReady = false,
                        isRemoteVideoReady = false,
                        status = "Starting group video"
                    )
                    GroupVideoSessionEvent.LocalCaptureStarted -> _state.value = _state.value.copy(
                        videoReady = true,
                        status = "Group video active"
                    )
                    is GroupVideoSessionEvent.FirstRemoteFrameReceived -> {
                        if (!_state.value.inCall || event.userId !in activeRemoteUserIds) {
                            return@collect
                        }
                        val readyPeers = _state.value.remoteVideoReadyUserIds + event.userId
                        _state.value = _state.value.copy(
                            videoStarting = false,
                            videoReady = true,
                            isRemoteVideoReady = readyPeers.isNotEmpty(),
                            remoteVideoReadyUserIds = readyPeers,
                            status = "Group video active"
                        )
                    }
                    is GroupVideoSessionEvent.Failed -> {
                        _state.value = if (event.stage == VideoFailureStage.AUDIO) {
                            _state.value.copy(
                                status = "Group audio failed: ${event.stage.label}: ${event.message}"
                            )
                        } else {
                            _state.value.copy(
                                videoStarting = false,
                                videoReady = false,
                                isRemoteVideoReady = false,
                                status = "Group video failed: ${event.stage.label}: ${event.message}"
                            )
                        }
                    }
                    GroupVideoSessionEvent.Stopped -> Unit
                }
            }
        }
    }

    suspend fun refreshActiveCall(groupId: String) {
        runCatching { groupApi.activeCall(groupId) }
            .onSuccess { applySession(it, showInvite = shouldShowInvite(it)) }
    }

    suspend fun startCall(groupId: String, invitedUserIds: List<String>? = null) {
        _state.value = _state.value.copy(
            inviteVisible = false,
            inCall = false,
            isMinimized = false,
            isJoining = true,
            status = "Starting group call"
        )
        val endpoint = buildLocalEndpoint()
        val session = runCatching {
            groupApi.createCall(groupId, CreateGroupCallRequest(endpoint, invitedUserIds))
        }.getOrElse { error ->
            if (error.isConflict()) {
                localEndpoint = null
                joinActiveCall(groupId)
                return
            }
            localEndpoint = null
            _state.value = _state.value.copy(
                inCall = false,
                isMinimized = false,
                isJoining = false,
                inviteVisible = false,
                videoStarting = false,
                videoReady = false,
                isRemoteVideoReady = false,
                remoteVideoReadyUserIds = emptySet(),
                status = "Start group call failed: ${error.readableMessage("unknown start error")}"
            )
            return
        }
        localEndpoint = endpoint
        _state.value = _state.value.copy(
            session = session,
            inviteVisible = false,
            inCall = true,
            isMinimized = false,
            isJoining = false,
            status = "Group call started"
        )
        startMediaIfPossible(session)
    }

    suspend fun joinCall() {
        val session = _state.value.session ?: run {
            _state.value = _state.value.copy(isJoining = false)
            return
        }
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
        _state.value = _state.value.copy(
            inviteVisible = inviteVisibleBeforeJoin,
            isMinimized = false,
            isJoining = true,
            status = "Joining group call"
        )
        val endpoint = buildLocalEndpoint()
        val joined = runCatching {
            groupApi.joinCall(session.callId, JoinGroupCallRequest(endpoint))
        }.getOrElse { error ->
            _state.value = _state.value.copy(
                inCall = false,
                isMinimized = false,
                isJoining = false,
                inviteVisible = inviteVisibleBeforeJoin,
                videoStarting = false,
                videoReady = false,
                isRemoteVideoReady = false,
                remoteVideoReadyUserIds = emptySet(),
                status = "Join group call failed: ${error.readableMessage("unknown join error")}"
            )
            return
        }
        localEndpoint = endpoint
        _state.value = _state.value.copy(
            session = joined,
            inviteVisible = false,
            inCall = true,
            isMinimized = false,
            isJoining = false,
            status = "Joined group call"
        )
        startMediaIfPossible(joined)
    }

    suspend fun rejectCall() {
        val session = _state.value.session ?: return
        val rejected = runCatching { groupApi.rejectCall(session.callId) }
            .getOrElse { error ->
                _state.value = _state.value.copy(
                    isJoining = false,
                    status = "Reject group call failed: ${error.readableMessage("unknown reject error")}"
                )
                return
            }
        _state.value = _state.value.copy(
            session = rejected,
            inviteVisible = false,
            inCall = false,
            isMinimized = false,
            isJoining = false,
            status = "Rejected group call"
        )
    }

    fun ignoreInvite() {
        val session = _state.value.session ?: return
        dismissedCallIds += session.callId
        setState(_state.value.copy(inviteVisible = false, isJoining = false, status = "Invitation ignored"))
        scope.launch(ioDispatcher) {
            val ignored = runCatching { groupApi.ignoreCall(session.callId) }
                .getOrElse {
                    setState(_state.value.copy(inviteVisible = false, isJoining = false, status = "Invitation ignored"))
                    return@launch
                }
            setState(_state.value.copy(
                session = ignored,
                inviteVisible = false,
                inCall = false,
                isMinimized = false,
                isJoining = false,
                status = "Invitation ignored"
            ))
        }
    }

    suspend fun leaveCall() {
        val session = _state.value.session ?: return
        val left = runCatching { groupApi.leaveCall(session.callId) }
            .getOrElse { error ->
                _state.value = _state.value.copy(
                    isJoining = false,
                    status = "Leave group call failed: ${error.readableMessage("unknown leave error")}"
                )
                return
            }
        stopMedia()
        _state.value = _state.value.copy(
            session = left,
            inviteVisible = false,
            inCall = false,
            isMinimized = false,
            isJoining = false,
            mediaPeerUserId = null,
            mediaPeerUserIds = emptyList(),
            videoStarting = false,
            videoReady = false,
            isRemoteVideoReady = false,
            remoteVideoReadyUserIds = emptySet(),
            status = "Left group call"
        )
    }

    fun minimizeCall() {
        if (!_state.value.inCall) return
        _state.value = _state.value.copy(inviteVisible = false, isMinimized = true)
    }

    fun restoreCall() {
        if (!_state.value.inCall) return
        _state.value = _state.value.copy(isMinimized = false)
    }

    suspend fun inviteMissingParticipants() {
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
        val invited = runCatching {
            groupApi.inviteParticipants(
                session.callId,
                InviteGroupCallParticipantsRequest(userIds = targetUserIds)
            )
        }.getOrElse { error ->
            _state.value = _state.value.copy(
                status = "再次邀请失败: ${error.readableMessage("unknown invite error")}"
            )
            return
        }
        _state.value = _state.value.copy(
            session = invited,
            inviteVisible = false,
            status = "再次邀请 ${targetUserIds.size} 位成员"
        )
    }

    suspend fun inviteParticipants(userIds: List<String>) {
        val session = _state.value.session ?: return
        if (!_state.value.inCall || selfParticipantState(session) != "JOINED") {
            _state.value = _state.value.copy(status = "请先加入群视频通话")
            return
        }
        val targetUserIds = userIds.map { it.trim() }
            .filter { it.isNotEmpty() && it != sessionStore.cached.sipUserId }
            .distinct()
        if (targetUserIds.isEmpty()) {
            _state.value = _state.value.copy(status = "请选择要邀请的成员")
            return
        }
        val invited = runCatching {
            groupApi.inviteParticipants(
                session.callId,
                InviteGroupCallParticipantsRequest(userIds = targetUserIds)
            )
        }.getOrElse { error ->
            _state.value = _state.value.copy(
                status = "邀请成员失败: ${error.readableMessage("unknown invite error")}"
            )
            return
        }
        _state.value = _state.value.copy(
            session = invited,
            inviteVisible = false,
            status = "邀请 ${targetUserIds.size} 位成员"
        )
    }

    fun toggleMic() {
        val muted = mediaPort.toggleMute()
        _state.value = _state.value.copy(micEnabled = !muted)
        syncMediaState()
    }

    fun toggleCamera() {
        val next = !_state.value.cameraEnabled
        _state.value = _state.value.copy(cameraEnabled = next)
        if (!next) {
            mediaPort.setCameraEnabled(false)
        } else {
            mediaPort.setCameraEnabled(true)
            _state.value.session?.let { session ->
                scope.launch(ioDispatcher) { startMediaIfPossible(session) }
            }
        }
        syncMediaState()
    }

    fun switchCamera() {
        val current = _state.value
        if (!current.inCall || !current.cameraEnabled) return
        runCatching {
            mediaPort.switchCamera()
        }.onFailure { error ->
            _state.value = _state.value.copy(
                status = "Switch group camera failed: ${error.readableMessage("unknown camera switch error")}"
            )
        }
    }

    fun onRemoteSurfaceAvailable(surface: Surface) {
        val userId = _state.value.mediaPeerUserIds.firstOrNull() ?: return
        onRemoteSurfaceAvailable(userId, surface)
    }

    fun onRemoteSurfaceAvailable(userId: String, surface: Surface) {
        mediaPort.attachRemoteSurface(userId, surface)
    }

    fun onRemoteSurfaceDestroyed() {
        _state.value.mediaPeerUserIds.forEach { userId ->
            mediaPort.detachRemoteSurface(userId)
        }
        _state.value = _state.value.copy(isRemoteVideoReady = false, remoteVideoReadyUserIds = emptySet())
    }

    fun onRemoteSurfaceDestroyed(userId: String) {
        mediaPort.detachRemoteSurface(userId)
        val readyPeers = _state.value.remoteVideoReadyUserIds - userId
        _state.value = _state.value.copy(
            isRemoteVideoReady = readyPeers.isNotEmpty(),
            remoteVideoReadyUserIds = readyPeers
        )
    }

    fun onLocalPreviewSurfaceAvailable(surface: Surface) {
        mediaPort.attachPreviewSurface(surface)
    }

    fun onLocalPreviewSurfaceDestroyed() {
        Unit
    }

    fun applyInvite(session: GroupCallSessionDto) {
        applySession(session, showInvite = shouldShowInvite(session))
        reportRingingIfNeeded(session)
    }

    fun applySessionUpdate(session: GroupCallSessionDto) {
        val stillInCall = session.participants.any {
            it.userId == sessionStore.cached.sipUserId && it.state == "JOINED"
        }
        applySession(session, showInvite = false, forceInCall = stillInCall)
        if (stillInCall) {
            _state.value = _state.value.copy(isJoining = false)
            scope.launch(ioDispatcher) { startMediaIfPossible(session) }
        } else {
            stopMedia()
            _state.value = _state.value.copy(
                isMinimized = false,
                isJoining = false,
                mediaPeerUserId = null,
                mediaPeerUserIds = emptyList(),
                videoStarting = false,
                videoReady = false,
                isRemoteVideoReady = false,
                remoteVideoReadyUserIds = emptySet()
            )
        }
    }

    fun applyEnded(session: GroupCallSessionDto) {
        stopMedia()
        setState(GroupCallUiState(session = session, status = "Group call ended"))
    }

    private fun applySession(
        session: GroupCallSessionDto,
        showInvite: Boolean,
        forceInCall: Boolean = _state.value.inCall
    ) {
        val ended = session.status == "ENDED" || session.status == "EXPIRED"
        setState(_state.value.copy(
            session = session,
            inviteVisible = showInvite && !ended,
            inCall = forceInCall && !ended,
            isMinimized = _state.value.isMinimized && forceInCall && !ended,
            isJoining = _state.value.isJoining && !ended,
            status = if (ended) "Group call ended" else _state.value.status
        ))
    }

    private fun shouldShowInvite(session: GroupCallSessionDto): Boolean {
        return shouldShowGroupCallInvite(
            session = session,
            selfUserId = sessionStore.cached.sipUserId,
            inCall = _state.value.inCall,
            dismissedCallIds = dismissedCallIds
        )
    }

    private fun setState(state: GroupCallUiState) {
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
            AndroidGroupMediaPeer(
                userId = participant.userId,
                displayName = participant.displayName,
                endpoint = endpoint,
                sdp = endpoint.toSdpInfo()
            )
        }
        val hasLiveKitJoinInfo = !session.liveKit?.joinToken.isNullOrBlank()
        if (peers.isEmpty() && !hasLiveKitJoinInfo) {
            if (activeRemoteUserIds.isNotEmpty()) {
                stopMedia()
                _state.value = _state.value.copy(
                    mediaPeerUserId = null,
                    mediaPeerUserIds = emptyList(),
                    videoStarting = false,
                    videoReady = false,
                    isRemoteVideoReady = false,
                    remoteVideoReadyUserIds = emptySet(),
                    status = "Waiting for another member to join"
                )
            }
            return
        }
        val peerIds = peers.map { it.userId }.toSet()
        val actualEndpoint = runCatching {
            if (activeRemoteUserIds.isEmpty()) {
                mediaPort.startMedia(ownEndpoint, peers, session.liveKit)
            } else {
                mediaPort.updatePeers(peers, session.liveKit) ?: ownEndpoint
            }
        }.getOrElse { error ->
            handleMediaStartupFailure(error)
            return
        }
        syncActualEndpointIfNeeded(actualEndpoint)
        activeRemoteUserIds = peerIds
        val retainedReadyPeers = _state.value.remoteVideoReadyUserIds.intersect(peerIds)
        _state.value = _state.value.copy(
            mediaPeerUserId = peers.firstOrNull()?.userId,
            mediaPeerUserIds = peers.map { it.userId },
            isRemoteVideoReady = retainedReadyPeers.isNotEmpty(),
            remoteVideoReadyUserIds = retainedReadyPeers,
            status = if (peers.isEmpty()) {
                "LiveKit room connected"
            } else {
                "Group media connected to ${peers.size} member${if (peers.size == 1) "" else "s"}"
            }
        )
    }

    private fun handleMediaStartupFailure(error: Throwable) {
        stopMedia()
        _state.value = _state.value.copy(
            mediaPeerUserId = null,
            mediaPeerUserIds = emptyList(),
            videoStarting = false,
            videoReady = false,
            isRemoteVideoReady = false,
            remoteVideoReadyUserIds = emptySet(),
            status = "Group media failed: ${error.readableMessage("unknown media startup error")}"
        )
    }

    private fun stopMedia() {
        runCatching { mediaPort.stopMedia() }
        activeRemoteUserIds = emptySet()
    }

    private fun Throwable.readableMessage(fallback: String): String {
        return message?.takeIf { it.isNotBlank() } ?: this::class.java.simpleName.ifBlank { fallback }
    }

    private suspend fun joinActiveCall(groupId: String) {
        val activeSession = runCatching { groupApi.activeCall(groupId) }
            .getOrElse { error ->
                _state.value = _state.value.copy(
                    isJoining = false,
                    status = "No active group call: ${error.readableMessage("unknown lookup error")}"
                )
                return
            }
        applySession(activeSession, showInvite = shouldShowInvite(activeSession))
        joinCall()
    }

    private fun reportRingingIfNeeded(session: GroupCallSessionDto) {
        val userId = sessionStore.cached.sipUserId
        val participant = session.participants.firstOrNull { it.userId == userId } ?: return
        if (session.status != "ACTIVE" || participant.state != "INVITED") return
        if (!ringingReportedCallIds.add(session.callId)) return
        scope.launch(ioDispatcher) {
            runCatching { groupApi.ringingCall(session.callId) }
                .onSuccess { updated ->
                    applySession(updated, showInvite = shouldShowInvite(updated))
                }
        }
    }

    private fun selfParticipantState(session: GroupCallSessionDto): String? {
        return session.participants.firstOrNull { it.userId == sessionStore.cached.sipUserId }?.state
    }

    private fun Throwable.isConflict(): Boolean {
        return readableMessage("").contains("409", ignoreCase = true) ||
            readableMessage("").contains("conflict", ignoreCase = true) ||
            readableMessage("").contains("active call", ignoreCase = true)
    }

    private fun syncActualEndpointIfNeeded(actualEndpoint: MediaEndpointDto) {
        val previous = localEndpoint ?: return
        if (previous.sameMediaAddress(actualEndpoint)) return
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
                    applySession(session, showInvite = false, forceInCall = true)
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(
                        status = "Media state sync failed: ${error.message}"
                    )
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

    private fun buildLocalEndpoint(): MediaEndpointDto {
        val userId = sessionStore.cached.sipUserId
        val ports = localRtpPortSelector.selectForUser(userId)
        return MediaEndpointDto(
            userId = userId,
            ip = findLocalIpv4(sessionStore.cached.serverHost).orEmpty(),
            audioPort = ports.audioPort,
            videoPort = ports.videoPort,
            audioPayloadType = 0,
            videoPayloadType = 96,
            hasAudio = true,
            hasVideo = true
        )
    }

    private fun findLocalIpv4(serverHost: String): String? {
        runCatching {
            DatagramSocket().use { socket ->
                socket.connect(InetSocketAddress(serverHost.ifBlank { "8.8.8.8" }, 5060))
                val local = socket.localAddress
                if (local is Inet4Address && !local.isLoopbackAddress && !local.isAnyLocalAddress) {
                    return local.hostAddress
                }
            }
        }
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        return Collections.list(interfaces)
            .filter { it.isUp && !it.isLoopback }
            .flatMap { nif -> Collections.list(nif.inetAddresses).filterIsInstance<Inet4Address>() }
            .firstOrNull { !it.isLoopbackAddress && !it.isAnyLocalAddress }
            ?.hostAddress
    }
}

interface GroupCallSessionStorePort {
    val cached: SessionSnapshot
}
