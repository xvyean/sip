package com.example.sip0.messaging.contract

enum class GroupCallProductState {
    NO_CALL,
    INCOMING_INVITE,
    INVITE_DISMISSED_BUT_ACTIVE,
    JOINABLE_FROM_CHAT,
    JOINING,
    IN_CALL,
    MINIMIZED,
    ENDED,
    EXPIRED,
    DEGRADED,
    FAILED
}

enum class GroupCallParticipantTileState {
    VIDEO_READY,
    CAMERA_OFF,
    WAITING_VIDEO,
    INVITED,
    RINGING,
    DECLINED,
    IGNORED,
    LEFT,
    DISCONNECTED,
    MISSED,
    FAILED,
    UNKNOWN
}

enum class GroupCallEntryAction {
    START,
    JOIN,
    RESTORE
}

enum class GroupCallSurfaceMode {
    HIDDEN,
    INVITE,
    CHAT_CARD,
    ROOM,
    FLOATING,
    ENDED
}

enum class GroupCallPrimaryAction {
    NONE,
    ACCEPT,
    JOIN,
    RESTORE
}

enum class GroupCallInvitePolicy {
    HIDDEN,
    MODAL,
    CHAT_CARD_ONLY
}

enum class GroupCallControl {
    MUTE,
    CAMERA,
    SWITCH_CAMERA,
    INVITE,
    MINIMIZE,
    LEAVE
}

data class GroupCallMemberStateSummary(
    val totalCount: Int = 0,
    val joinedCount: Int = 0,
    val ringingCount: Int = 0,
    val invitedCount: Int = 0,
    val declinedCount: Int = 0,
    val ignoredCount: Int = 0,
    val leftCount: Int = 0,
    val disconnectedCount: Int = 0,
    val missedCount: Int = 0,
    val failedCount: Int = 0
) {
    val reinvitableCount: Int
        get() = declinedCount + ignoredCount + leftCount + disconnectedCount + missedCount + failedCount
}

data class GroupCallParticipantViewItem(
    val userId: String,
    val displayName: String,
    val avatarUrl: String?,
    val rawState: String,
    val tileState: GroupCallParticipantTileState,
    val micEnabled: Boolean,
    val cameraEnabled: Boolean,
    val hasMediaPeer: Boolean,
    val isSelf: Boolean
)

data class GroupCallInviteCandidate(
    val userId: String,
    val displayName: String,
    val avatarUrl: String?,
    val selected: Boolean
)

data class GroupCallRoomUiState(
    val callId: String?,
    val groupId: String?,
    val conversationId: String?,
    val groupTitle: String?,
    val productState: GroupCallProductState,
    val surfaceMode: GroupCallSurfaceMode = GroupCallSurfaceMode.HIDDEN,
    val primaryAction: GroupCallPrimaryAction = GroupCallPrimaryAction.NONE,
    val invitePolicy: GroupCallInvitePolicy = GroupCallInvitePolicy.HIDDEN,
    val availableControls: Set<GroupCallControl> = emptySet(),
    val isCurrentUserInvited: Boolean,
    val isCurrentUserJoined: Boolean,
    val canJoinFromChat: Boolean,
    val canRestore: Boolean,
    val isMinimized: Boolean,
    val isTerminal: Boolean,
    val memberSummary: GroupCallMemberStateSummary,
    val participants: List<GroupCallParticipantViewItem>
)

const val GROUP_CALL_STATUS_ACTIVE = "ACTIVE"
const val GROUP_CALL_STATUS_ENDED = "ENDED"
const val GROUP_CALL_STATUS_EXPIRED = "EXPIRED"

const val GROUP_CALL_PARTICIPANT_INVITED = "INVITED"
const val GROUP_CALL_PARTICIPANT_RINGING = "RINGING"
const val GROUP_CALL_PARTICIPANT_JOINED = "JOINED"
const val GROUP_CALL_PARTICIPANT_DECLINED = "DECLINED"
const val GROUP_CALL_PARTICIPANT_REJECTED = "REJECTED"
const val GROUP_CALL_PARTICIPANT_IGNORED = "IGNORED"
const val GROUP_CALL_PARTICIPANT_LEFT = "LEFT"
const val GROUP_CALL_PARTICIPANT_DISCONNECTED = "DISCONNECTED"
const val GROUP_CALL_PARTICIPANT_MISSED = "MISSED"
const val GROUP_CALL_PARTICIPANT_FAILED = "FAILED"

val reinvitableGroupCallStates: Set<String> = setOf(
    GROUP_CALL_PARTICIPANT_DECLINED,
    GROUP_CALL_PARTICIPANT_REJECTED,
    GROUP_CALL_PARTICIPANT_IGNORED,
    GROUP_CALL_PARTICIPANT_LEFT,
    GROUP_CALL_PARTICIPANT_DISCONNECTED,
    GROUP_CALL_PARTICIPANT_MISSED,
    GROUP_CALL_PARTICIPANT_FAILED
)

fun isGroupCallReinvitableState(state: String): Boolean {
    return state.uppercase() in reinvitableGroupCallStates
}

fun groupCallMemberStateSummary(states: List<String>): GroupCallMemberStateSummary {
    val counts = states.groupingBy { it.uppercase() }.eachCount()
    return GroupCallMemberStateSummary(
        totalCount = states.size,
        joinedCount = counts[GROUP_CALL_PARTICIPANT_JOINED].orZero(),
        ringingCount = counts[GROUP_CALL_PARTICIPANT_RINGING].orZero(),
        invitedCount = counts[GROUP_CALL_PARTICIPANT_INVITED].orZero(),
        declinedCount = counts[GROUP_CALL_PARTICIPANT_DECLINED].orZero() +
            counts[GROUP_CALL_PARTICIPANT_REJECTED].orZero(),
        ignoredCount = counts[GROUP_CALL_PARTICIPANT_IGNORED].orZero(),
        leftCount = counts[GROUP_CALL_PARTICIPANT_LEFT].orZero(),
        disconnectedCount = counts[GROUP_CALL_PARTICIPANT_DISCONNECTED].orZero(),
        missedCount = counts[GROUP_CALL_PARTICIPANT_MISSED].orZero(),
        failedCount = counts[GROUP_CALL_PARTICIPANT_FAILED].orZero()
    )
}

fun reinvitableGroupCallUserIds(
    participants: List<GroupCallParticipantDto>,
    selfUserId: String
): List<String> {
    return participants
        .filter { participant ->
            participant.userId != selfUserId && isGroupCallReinvitableState(participant.state)
        }
        .map { it.userId }
        .distinct()
}

fun groupCallSelfParticipant(
    session: GroupCallSessionDto?,
    selfUserId: String
): GroupCallParticipantDto? {
    if (selfUserId.isBlank()) return null
    return session?.participants?.firstOrNull { it.userId == selfUserId }
}

fun isGroupCallInviteState(state: String?): Boolean {
    return when (state?.uppercase()) {
        GROUP_CALL_PARTICIPANT_INVITED,
        GROUP_CALL_PARTICIPANT_RINGING -> true
        else -> false
    }
}

fun isGroupCallJoinedState(state: String?): Boolean {
    return state?.uppercase() == GROUP_CALL_PARTICIPANT_JOINED
}

fun groupCallInviteCandidates(
    members: List<GroupMemberDto>,
    selfUserId: String,
    selectedUserIds: Set<String>? = null
): List<GroupCallInviteCandidate> {
    return members
        .filter { member ->
            member.userId != selfUserId && member.state.equals("ACTIVE", ignoreCase = true)
        }
        .map { member ->
            GroupCallInviteCandidate(
                userId = member.userId,
                displayName = member.displayName,
                avatarUrl = member.avatarUrl,
                selected = selectedUserIds?.contains(member.userId) ?: true
            )
        }
}

fun groupCallAdditionalInviteCandidates(
    members: List<GroupMemberDto>,
    session: GroupCallSessionDto,
    selfUserId: String,
    selectedUserIds: Set<String>? = null
): List<GroupCallInviteCandidate> {
    val activeParticipantStates = session.participants.associate { participant ->
        participant.userId to participant.state.uppercase()
    }
    return groupCallInviteCandidates(
        members = members,
        selfUserId = selfUserId,
        selectedUserIds = selectedUserIds
    ).filter { candidate ->
        when (activeParticipantStates[candidate.userId]) {
            GROUP_CALL_PARTICIPANT_JOINED,
            GROUP_CALL_PARTICIPANT_INVITED,
            GROUP_CALL_PARTICIPANT_RINGING -> false
            else -> true
        }
    }
}

fun selectedGroupCallInviteUserIds(candidates: List<GroupCallInviteCandidate>): List<String> {
    return candidates.filter { it.selected }.map { it.userId }
}

fun toggleGroupCallInviteCandidate(
    candidates: List<GroupCallInviteCandidate>,
    userId: String
): List<GroupCallInviteCandidate> {
    return candidates.map { candidate ->
        if (candidate.userId == userId) {
            candidate.copy(selected = !candidate.selected)
        } else {
            candidate
        }
    }
}

fun setAllGroupCallInviteCandidatesSelected(
    candidates: List<GroupCallInviteCandidate>,
    selected: Boolean
): List<GroupCallInviteCandidate> {
    return candidates.map { it.copy(selected = selected) }
}

fun groupCallParticipantTileState(
    state: String,
    cameraEnabled: Boolean = true,
    hasMediaPeer: Boolean = false,
    isRemoteVideoReady: Boolean = false
): GroupCallParticipantTileState {
    return when (state.uppercase()) {
        GROUP_CALL_PARTICIPANT_JOINED -> when {
            !cameraEnabled -> GroupCallParticipantTileState.CAMERA_OFF
            isRemoteVideoReady -> GroupCallParticipantTileState.VIDEO_READY
            hasMediaPeer -> GroupCallParticipantTileState.WAITING_VIDEO
            else -> GroupCallParticipantTileState.WAITING_VIDEO
        }
        GROUP_CALL_PARTICIPANT_INVITED -> GroupCallParticipantTileState.INVITED
        GROUP_CALL_PARTICIPANT_RINGING -> GroupCallParticipantTileState.RINGING
        GROUP_CALL_PARTICIPANT_DECLINED,
        GROUP_CALL_PARTICIPANT_REJECTED -> GroupCallParticipantTileState.DECLINED
        GROUP_CALL_PARTICIPANT_IGNORED -> GroupCallParticipantTileState.IGNORED
        GROUP_CALL_PARTICIPANT_LEFT -> GroupCallParticipantTileState.LEFT
        GROUP_CALL_PARTICIPANT_DISCONNECTED -> GroupCallParticipantTileState.DISCONNECTED
        GROUP_CALL_PARTICIPANT_MISSED -> GroupCallParticipantTileState.MISSED
        GROUP_CALL_PARTICIPANT_FAILED -> GroupCallParticipantTileState.FAILED
        else -> GroupCallParticipantTileState.UNKNOWN
    }
}

fun isGroupCallActive(session: GroupCallSessionDto?): Boolean {
    return session?.status?.uppercase() == GROUP_CALL_STATUS_ACTIVE
}

fun hasActiveGroupCallForGroup(
    session: GroupCallSessionDto?,
    groupId: String
): Boolean {
    return groupId.isNotBlank() &&
        session?.groupId == groupId &&
        isGroupCallActive(session)
}

fun isInActiveGroupCallForGroup(
    session: GroupCallSessionDto?,
    groupId: String,
    inCall: Boolean
): Boolean {
    return inCall && hasActiveGroupCallForGroup(session, groupId)
}

fun isGroupCallTerminal(session: GroupCallSessionDto?): Boolean {
    return when (session?.status?.uppercase()) {
        GROUP_CALL_STATUS_ENDED,
        GROUP_CALL_STATUS_EXPIRED -> true
        else -> false
    }
}

fun groupCallEntryAction(
    hasActiveGroupCall: Boolean,
    groupCallInCall: Boolean
): GroupCallEntryAction {
    return when {
        !hasActiveGroupCall -> GroupCallEntryAction.START
        groupCallInCall -> GroupCallEntryAction.RESTORE
        else -> GroupCallEntryAction.JOIN
    }
}

fun groupCallEntryEnabled(
    isDirectCallBusy: Boolean = false,
    groupCallInCall: Boolean,
    groupCallInCurrentChat: Boolean
): Boolean {
    return if (groupCallInCall) {
        groupCallInCurrentChat
    } else {
        !isDirectCallBusy
    }
}

fun shouldShowGroupCallInvite(
    session: GroupCallSessionDto?,
    selfUserId: String,
    inCall: Boolean,
    dismissedCallIds: Set<String> = emptySet()
): Boolean {
    if (!isGroupCallActive(session) || inCall) return false
    val participant = groupCallSelfParticipant(session, selfUserId) ?: return false
    return isGroupCallInviteState(participant.state) && session?.callId !in dismissedCallIds
}

fun canJoinGroupCallFromChat(
    session: GroupCallSessionDto?,
    selfUserId: String
): Boolean {
    if (!isGroupCallActive(session) || selfUserId.isBlank()) return false
    val participant = groupCallSelfParticipant(session, selfUserId) ?: return true
    return !isGroupCallJoinedState(participant.state)
}

fun groupCallProductState(
    session: GroupCallSessionDto?,
    selfUserId: String,
    inCall: Boolean,
    isMinimized: Boolean,
    dismissedCallIds: Set<String> = emptySet(),
    hasMediaError: Boolean = false,
    isJoining: Boolean = false
): GroupCallProductState {
    if (session == null) {
        return if (isJoining) GroupCallProductState.JOINING else GroupCallProductState.NO_CALL
    }
    return when (session.status.uppercase()) {
        GROUP_CALL_STATUS_ENDED -> GroupCallProductState.ENDED
        GROUP_CALL_STATUS_EXPIRED -> GroupCallProductState.EXPIRED
        GROUP_CALL_STATUS_ACTIVE -> {
            when {
                isJoining -> GroupCallProductState.JOINING
                inCall && hasMediaError -> GroupCallProductState.DEGRADED
                inCall && isMinimized -> GroupCallProductState.MINIMIZED
                inCall -> GroupCallProductState.IN_CALL
                shouldShowGroupCallInvite(session, selfUserId, inCall, dismissedCallIds) ->
                    GroupCallProductState.INCOMING_INVITE
                isGroupCallInviteState(groupCallSelfParticipant(session, selfUserId)?.state) &&
                    session.callId in dismissedCallIds -> GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE
                canJoinGroupCallFromChat(session, selfUserId) -> GroupCallProductState.JOINABLE_FROM_CHAT
                else -> GroupCallProductState.NO_CALL
            }
        }
        else -> GroupCallProductState.FAILED
    }
}

fun groupCallSurfaceMode(productState: GroupCallProductState): GroupCallSurfaceMode {
    return when (productState) {
        GroupCallProductState.INCOMING_INVITE -> GroupCallSurfaceMode.INVITE
        GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE,
        GroupCallProductState.JOINABLE_FROM_CHAT -> GroupCallSurfaceMode.CHAT_CARD
        GroupCallProductState.JOINING,
        GroupCallProductState.IN_CALL,
        GroupCallProductState.DEGRADED -> GroupCallSurfaceMode.ROOM
        GroupCallProductState.MINIMIZED -> GroupCallSurfaceMode.FLOATING
        GroupCallProductState.ENDED,
        GroupCallProductState.EXPIRED -> GroupCallSurfaceMode.ENDED
        GroupCallProductState.NO_CALL,
        GroupCallProductState.FAILED -> GroupCallSurfaceMode.HIDDEN
    }
}

fun groupCallPrimaryAction(productState: GroupCallProductState): GroupCallPrimaryAction {
    return when (productState) {
        GroupCallProductState.INCOMING_INVITE -> GroupCallPrimaryAction.ACCEPT
        GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE,
        GroupCallProductState.JOINABLE_FROM_CHAT -> GroupCallPrimaryAction.JOIN
        GroupCallProductState.MINIMIZED -> GroupCallPrimaryAction.RESTORE
        GroupCallProductState.NO_CALL,
        GroupCallProductState.JOINING,
        GroupCallProductState.IN_CALL,
        GroupCallProductState.ENDED,
        GroupCallProductState.EXPIRED,
        GroupCallProductState.DEGRADED,
        GroupCallProductState.FAILED -> GroupCallPrimaryAction.NONE
    }
}

fun groupCallInvitePolicy(productState: GroupCallProductState): GroupCallInvitePolicy {
    return when (productState) {
        GroupCallProductState.INCOMING_INVITE -> GroupCallInvitePolicy.MODAL
        GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE -> GroupCallInvitePolicy.CHAT_CARD_ONLY
        GroupCallProductState.NO_CALL,
        GroupCallProductState.JOINABLE_FROM_CHAT,
        GroupCallProductState.JOINING,
        GroupCallProductState.IN_CALL,
        GroupCallProductState.MINIMIZED,
        GroupCallProductState.ENDED,
        GroupCallProductState.EXPIRED,
        GroupCallProductState.DEGRADED,
        GroupCallProductState.FAILED -> GroupCallInvitePolicy.HIDDEN
    }
}

fun groupCallAvailableControls(
    productState: GroupCallProductState,
    inCall: Boolean,
    canSwitchCamera: Boolean = false,
    localCameraEnabled: Boolean = true
): Set<GroupCallControl> {
    if (productState == GroupCallProductState.MINIMIZED) {
        return setOf(GroupCallControl.LEAVE)
    }
    if (!inCall || productState !in roomControlStates) {
        return emptySet()
    }
    return buildSet {
        add(GroupCallControl.MUTE)
        add(GroupCallControl.CAMERA)
        if (canSwitchCamera && localCameraEnabled) {
            add(GroupCallControl.SWITCH_CAMERA)
        }
        add(GroupCallControl.INVITE)
        add(GroupCallControl.MINIMIZE)
        add(GroupCallControl.LEAVE)
    }
}

fun groupCallRoomUiState(
    session: GroupCallSessionDto?,
    selfUserId: String,
    inCall: Boolean,
    isMinimized: Boolean,
    dismissedCallIds: Set<String> = emptySet(),
    remoteVideoReadyUserIds: Set<String> = emptySet(),
    hasMediaError: Boolean = false,
    isJoining: Boolean = false,
    canSwitchCamera: Boolean = false,
    localCameraEnabled: Boolean = true
): GroupCallRoomUiState {
    val selfParticipant = groupCallSelfParticipant(session, selfUserId)
    val productState = groupCallProductState(
        session = session,
        selfUserId = selfUserId,
        inCall = inCall,
        isMinimized = isMinimized,
        dismissedCallIds = dismissedCallIds,
        hasMediaError = hasMediaError,
        isJoining = isJoining
    )
    val isActive = isGroupCallActive(session)
    val isTerminal = isGroupCallTerminal(session)
    return GroupCallRoomUiState(
        callId = session?.callId,
        groupId = session?.groupId,
        conversationId = session?.conversationId,
        groupTitle = session?.groupTitle,
        productState = productState,
        surfaceMode = groupCallSurfaceMode(productState),
        primaryAction = groupCallPrimaryAction(productState),
        invitePolicy = groupCallInvitePolicy(productState),
        availableControls = groupCallAvailableControls(
            productState = productState,
            inCall = inCall,
            canSwitchCamera = canSwitchCamera,
            localCameraEnabled = localCameraEnabled
        ),
        isCurrentUserInvited = isActive && isGroupCallInviteState(selfParticipant?.state),
        isCurrentUserJoined = isActive && isGroupCallJoinedState(selfParticipant?.state),
        canJoinFromChat = isActive && !inCall && canJoinGroupCallFromChat(session, selfUserId),
        canRestore = isActive && inCall,
        isMinimized = isActive && inCall && isMinimized,
        isTerminal = isTerminal,
        memberSummary = groupCallMemberStateSummary(session?.participants.orEmpty().map { it.state }),
        participants = session?.participants.orEmpty().map { participant ->
            val hasMediaPeer = participant.endpoint != null
            GroupCallParticipantViewItem(
                userId = participant.userId,
                displayName = participant.displayName,
                avatarUrl = participant.avatarUrl,
                rawState = participant.state,
                tileState = groupCallParticipantTileState(
                    state = participant.state,
                    cameraEnabled = participant.cameraEnabled,
                    hasMediaPeer = hasMediaPeer,
                    isRemoteVideoReady = participant.userId in remoteVideoReadyUserIds
                ),
                micEnabled = participant.micEnabled,
                cameraEnabled = participant.cameraEnabled,
                hasMediaPeer = hasMediaPeer,
                isSelf = participant.userId == selfUserId
            )
        }
    )
}

private val roomControlStates = setOf(
    GroupCallProductState.IN_CALL,
    GroupCallProductState.DEGRADED
)

private fun Int?.orZero(): Int = this ?: 0
