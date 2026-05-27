package com.example.sip0.messaging.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupCallStateRulesTest {
    @Test
    fun groupCallEntryActionRestoresWhenAlreadyInCall() {
        assertEquals(
            GroupCallEntryAction.START,
            groupCallEntryAction(hasActiveGroupCall = false, groupCallInCall = false)
        )
        assertEquals(
            GroupCallEntryAction.JOIN,
            groupCallEntryAction(hasActiveGroupCall = true, groupCallInCall = false)
        )
        assertEquals(
            GroupCallEntryAction.RESTORE,
            groupCallEntryAction(hasActiveGroupCall = true, groupCallInCall = true)
        )
    }

    @Test
    fun groupCallEntryIsDisabledForBusyDirectCallButAllowsRestoringCurrentGroupCall() {
        assertFalse(
            groupCallEntryEnabled(
                isDirectCallBusy = true,
                groupCallInCall = false,
                groupCallInCurrentChat = false
            )
        )
        assertTrue(
            groupCallEntryEnabled(
                isDirectCallBusy = true,
                groupCallInCall = true,
                groupCallInCurrentChat = true
            )
        )
    }

    @Test
    fun groupCallEntryIsDisabledWhenAnotherGroupCallIsActive() {
        assertTrue(
            groupCallEntryEnabled(
                groupCallInCall = false,
                groupCallInCurrentChat = false
            )
        )
        assertTrue(
            groupCallEntryEnabled(
                groupCallInCall = true,
                groupCallInCurrentChat = true
            )
        )
        assertFalse(
            groupCallEntryEnabled(
                groupCallInCall = true,
                groupCallInCurrentChat = false
            )
        )
    }

    @Test
    fun groupCallActiveEntryOnlyAppearsForTheCurrentActiveGroup() {
        val active = groupCallSession(groupId = "group-1", status = "active")

        assertTrue(hasActiveGroupCallForGroup(active, "group-1"))
        assertFalse(hasActiveGroupCallForGroup(active, "group-2"))
        assertFalse(hasActiveGroupCallForGroup(active.copy(status = "ENDED"), "group-1"))
        assertFalse(hasActiveGroupCallForGroup(null, "group-1"))
        assertFalse(hasActiveGroupCallForGroup(active, ""))
    }

    @Test
    fun groupCallInCurrentGroupRequiresLocalCallAndActiveMatchingSession() {
        val active = groupCallSession(groupId = "group-1", status = "active")

        assertTrue(isInActiveGroupCallForGroup(active, "group-1", inCall = true))
        assertFalse(isInActiveGroupCallForGroup(active, "group-1", inCall = false))
        assertFalse(isInActiveGroupCallForGroup(active, "group-2", inCall = true))
        assertFalse(isInActiveGroupCallForGroup(active.copy(status = "ENDED"), "group-1", inCall = true))
        assertFalse(isInActiveGroupCallForGroup(null, "group-1", inCall = true))
    }

    @Test
    fun groupCallMemberStateSummaryCountsEveryVisibleMemberState() {
        val summary = groupCallMemberStateSummary(
            listOf(
                "joined",
                "RINGING",
                "INVITED",
                "DECLINED",
                "REJECTED",
                "IGNORED",
                "LEFT",
                "DISCONNECTED",
                "MISSED",
                "FAILED",
                "UNKNOWN"
            )
        )

        assertEquals(11, summary.totalCount)
        assertEquals(1, summary.joinedCount)
        assertEquals(1, summary.ringingCount)
        assertEquals(1, summary.invitedCount)
        assertEquals(2, summary.declinedCount)
        assertEquals(1, summary.ignoredCount)
        assertEquals(1, summary.leftCount)
        assertEquals(1, summary.disconnectedCount)
        assertEquals(1, summary.missedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(7, summary.reinvitableCount)

        assertEquals(GroupCallMemberStateSummary(), groupCallMemberStateSummary(emptyList()))
    }

    @Test
    fun groupCallRoomUiStateShowsIncomingInviteUntilLocallyDismissed() {
        val session = groupCallSession(
            groupId = "group-1",
            status = "active",
            participants = listOf(
                groupCallParticipant(userId = "self", state = "ringing"),
                groupCallParticipant(userId = "100", state = "joined", hasEndpoint = true)
            )
        )

        val invited = groupCallRoomUiState(
            session = session,
            selfUserId = "self",
            inCall = false,
            isMinimized = false,
            dismissedCallIds = emptySet(),
            remoteVideoReadyUserIds = setOf("100")
        )

        assertEquals("call-1", invited.callId)
        assertEquals("group-1", invited.groupId)
        assertEquals("group:group-1", invited.conversationId)
        assertEquals("Group", invited.groupTitle)
        assertEquals(GroupCallProductState.INCOMING_INVITE, invited.productState)
        assertEquals(GroupCallSurfaceMode.INVITE, invited.surfaceMode)
        assertEquals(GroupCallPrimaryAction.ACCEPT, invited.primaryAction)
        assertEquals(GroupCallInvitePolicy.MODAL, invited.invitePolicy)
        assertEquals(emptySet<GroupCallControl>(), invited.availableControls)
        assertTrue(invited.isCurrentUserInvited)
        assertFalse(invited.isCurrentUserJoined)
        assertTrue(invited.canJoinFromChat)
        assertFalse(invited.canRestore)
        assertFalse(invited.isMinimized)
        assertFalse(invited.isTerminal)
        assertEquals(2, invited.memberSummary.totalCount)
        assertEquals(1, invited.memberSummary.ringingCount)
        assertEquals(1, invited.memberSummary.joinedCount)
        assertEquals(
            GroupCallParticipantTileState.RINGING,
            invited.participants.first { it.isSelf }.tileState
        )
        assertEquals(
            GroupCallParticipantTileState.VIDEO_READY,
            invited.participants.first { it.userId == "100" }.tileState
        )

        val dismissed = groupCallRoomUiState(
            session = session,
            selfUserId = "self",
            inCall = false,
            isMinimized = false,
            dismissedCallIds = setOf("call-1"),
            remoteVideoReadyUserIds = setOf("100")
        )

        assertEquals(GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE, dismissed.productState)
        assertEquals(GroupCallSurfaceMode.CHAT_CARD, dismissed.surfaceMode)
        assertEquals(GroupCallPrimaryAction.JOIN, dismissed.primaryAction)
        assertEquals(GroupCallInvitePolicy.CHAT_CARD_ONLY, dismissed.invitePolicy)
        assertTrue(dismissed.isCurrentUserInvited)
        assertTrue(dismissed.canJoinFromChat)
        assertFalse(dismissed.canRestore)
    }

    @Test
    fun groupCallRoomUiStateIsJoinableAfterIgnoredOrWhenSelfIsNotParticipant() {
        val ignored = groupCallRoomUiState(
            session = groupCallSession(
                groupId = "group-1",
                status = "active",
                participants = listOf(groupCallParticipant(userId = "self", state = "ignored"))
            ),
            selfUserId = "self",
            inCall = false,
            isMinimized = false
        )

        assertEquals(GroupCallProductState.JOINABLE_FROM_CHAT, ignored.productState)
        assertEquals(GroupCallSurfaceMode.CHAT_CARD, ignored.surfaceMode)
        assertEquals(GroupCallPrimaryAction.JOIN, ignored.primaryAction)
        assertEquals(GroupCallInvitePolicy.HIDDEN, ignored.invitePolicy)
        assertFalse(ignored.isCurrentUserInvited)
        assertFalse(ignored.isCurrentUserJoined)
        assertTrue(ignored.canJoinFromChat)

        listOf("declined", "left").forEach { selfState ->
            val joinable = groupCallRoomUiState(
                session = groupCallSession(
                    groupId = "group-1",
                    status = "active",
                    participants = listOf(groupCallParticipant(userId = "self", state = selfState))
                ),
                selfUserId = "self",
                inCall = false,
                isMinimized = false
            )

            assertEquals(GroupCallProductState.JOINABLE_FROM_CHAT, joinable.productState)
            assertFalse(joinable.isCurrentUserInvited)
            assertFalse(joinable.isCurrentUserJoined)
            assertTrue(joinable.canJoinFromChat)
        }

        val notParticipant = groupCallRoomUiState(
            session = groupCallSession(
                groupId = "group-1",
                status = "active",
                participants = listOf(groupCallParticipant(userId = "100", state = "joined"))
            ),
            selfUserId = "self",
            inCall = false,
            isMinimized = false
        )

        assertEquals(GroupCallProductState.JOINABLE_FROM_CHAT, notParticipant.productState)
        assertTrue(notParticipant.canJoinFromChat)
    }

    @Test
    fun groupCallRoomUiStateShowsJoiningOnlyForNonTerminalCalls() {
        val activeJoining = groupCallRoomUiState(
            session = groupCallSession(
                groupId = "group-1",
                status = "active",
                participants = listOf(groupCallParticipant(userId = "self", state = "invited"))
            ),
            selfUserId = "self",
            inCall = false,
            isMinimized = false,
            isJoining = true
        )

        assertEquals(GroupCallProductState.JOINING, activeJoining.productState)
        assertFalse(activeJoining.isTerminal)

        val endedJoining = groupCallRoomUiState(
            session = groupCallSession(groupId = "group-1", status = "ended"),
            selfUserId = "self",
            inCall = false,
            isMinimized = false,
            isJoining = true
        )

        assertEquals(GroupCallProductState.ENDED, endedJoining.productState)
        assertTrue(endedJoining.isTerminal)

        val expiredJoining = groupCallRoomUiState(
            session = groupCallSession(groupId = "group-1", status = "expired"),
            selfUserId = "self",
            inCall = false,
            isMinimized = false,
            isJoining = true
        )

        assertEquals(GroupCallProductState.EXPIRED, expiredJoining.productState)
        assertTrue(expiredJoining.isTerminal)
    }

    @Test
    fun groupCallRoomUiStateCapturesInCallMinimizedAndDegradedRoomSemantics() {
        val session = groupCallSession(
            groupId = "group-1",
            status = "active",
            participants = listOf(
                groupCallParticipant(userId = "self", state = "joined", cameraEnabled = false),
                groupCallParticipant(userId = "100", state = "joined", hasEndpoint = true)
            )
        )

        val minimized = groupCallRoomUiState(
            session = session,
            selfUserId = "self",
            inCall = true,
            isMinimized = true,
            remoteVideoReadyUserIds = setOf("100")
        )

        assertEquals(GroupCallProductState.MINIMIZED, minimized.productState)
        assertEquals(GroupCallSurfaceMode.FLOATING, minimized.surfaceMode)
        assertEquals(GroupCallPrimaryAction.RESTORE, minimized.primaryAction)
        assertEquals(setOf(GroupCallControl.LEAVE), minimized.availableControls)
        assertTrue(minimized.isCurrentUserJoined)
        assertFalse(minimized.canJoinFromChat)
        assertTrue(minimized.canRestore)
        assertTrue(minimized.isMinimized)
        assertEquals(
            GroupCallParticipantTileState.CAMERA_OFF,
            minimized.participants.first { it.isSelf }.tileState
        )
        assertEquals(
            GroupCallParticipantTileState.VIDEO_READY,
            minimized.participants.first { it.userId == "100" }.tileState
        )

        val degraded = groupCallRoomUiState(
            session = session,
            selfUserId = "self",
            inCall = true,
            isMinimized = true,
            remoteVideoReadyUserIds = setOf("100"),
            hasMediaError = true
        )

        assertEquals(GroupCallProductState.DEGRADED, degraded.productState)
        assertEquals(GroupCallSurfaceMode.ROOM, degraded.surfaceMode)
        assertEquals(GroupCallPrimaryAction.NONE, degraded.primaryAction)
        assertTrue(degraded.canRestore)
        assertTrue(degraded.isMinimized)
    }

    @Test
    fun groupCallRoomUiStateExposesSharedRoomControlsForJoinedCalls() {
        val state = groupCallRoomUiState(
            session = groupCallSession(
                groupId = "group-1",
                status = "active",
                participants = listOf(
                    groupCallParticipant(userId = "self", state = "joined", hasEndpoint = true),
                    groupCallParticipant(userId = "100", state = "joined", hasEndpoint = true)
                )
            ),
            selfUserId = "self",
            inCall = true,
            isMinimized = false,
            canSwitchCamera = true,
            localCameraEnabled = true
        )

        assertEquals(GroupCallProductState.IN_CALL, state.productState)
        assertEquals(GroupCallSurfaceMode.ROOM, state.surfaceMode)
        assertEquals(GroupCallPrimaryAction.NONE, state.primaryAction)
        assertEquals(GroupCallInvitePolicy.HIDDEN, state.invitePolicy)
        assertEquals(
            setOf(
                GroupCallControl.MUTE,
                GroupCallControl.CAMERA,
                GroupCallControl.SWITCH_CAMERA,
                GroupCallControl.INVITE,
                GroupCallControl.MINIMIZE,
                GroupCallControl.LEAVE
            ),
            state.availableControls
        )

        val cameraOff = groupCallRoomUiState(
            session = stateSessionWithCameraOff(),
            selfUserId = "self",
            inCall = true,
            isMinimized = false,
            canSwitchCamera = true,
            localCameraEnabled = false
        )

        assertFalse(GroupCallControl.SWITCH_CAMERA in cameraOff.availableControls)
        assertTrue(GroupCallControl.CAMERA in cameraOff.availableControls)
    }

    @Test
    fun groupCallRoomUiStateMarksEndedAndExpiredSessionsTerminal() {
        val ended = groupCallRoomUiState(
            session = groupCallSession(groupId = "group-1", status = "ended"),
            selfUserId = "self",
            inCall = false,
            isMinimized = false
        )

        assertEquals(GroupCallProductState.ENDED, ended.productState)
        assertEquals(GroupCallSurfaceMode.ENDED, ended.surfaceMode)
        assertEquals(GroupCallPrimaryAction.NONE, ended.primaryAction)
        assertEquals(emptySet<GroupCallControl>(), ended.availableControls)
        assertTrue(ended.isTerminal)
        assertFalse(ended.canJoinFromChat)
        assertFalse(ended.canRestore)

        val expired = groupCallRoomUiState(
            session = groupCallSession(groupId = "group-1", status = "expired"),
            selfUserId = "self",
            inCall = false,
            isMinimized = false
        )

        assertEquals(GroupCallProductState.EXPIRED, expired.productState)
        assertEquals(GroupCallSurfaceMode.ENDED, expired.surfaceMode)
        assertTrue(expired.isTerminal)
    }

    @Test
    fun groupCallInviteCandidatesDefaultToActiveMembersExceptSelf() {
        val members = listOf(
            groupMember("group-1", "100", "Me"),
            groupMember("group-1", "101", "Alice"),
            groupMember("group-1", "102", "Bob", state = "REMOVED"),
            groupMember("group-1", "103", "Carol")
        )

        val candidates = groupCallInviteCandidates(members, selfUserId = "100")

        assertEquals(listOf("101", "103"), candidates.map { it.userId })
        assertTrue(candidates.all { it.selected })
        assertEquals(listOf("101", "103"), selectedGroupCallInviteUserIds(candidates))
    }

    @Test
    fun groupCallInviteCandidatesCanRestoreExplicitSelection() {
        val members = listOf(
            groupMember("group-1", "100", "Me"),
            groupMember("group-1", "101", "Alice"),
            groupMember("group-1", "102", "Bob")
        )

        val candidates = groupCallInviteCandidates(
            members = members,
            selfUserId = "100",
            selectedUserIds = setOf("102")
        )

        assertEquals(false, candidates.first { it.userId == "101" }.selected)
        assertEquals(true, candidates.first { it.userId == "102" }.selected)
        assertEquals(listOf("102"), selectedGroupCallInviteUserIds(candidates))
    }

    @Test
    fun groupCallInviteCandidateTogglePreservesOrderAndSelection() {
        val candidates = listOf(
            GroupCallInviteCandidate("101", "Alice", avatarUrl = null, selected = true),
            GroupCallInviteCandidate("102", "Bob", avatarUrl = null, selected = false),
            GroupCallInviteCandidate("103", "Carol", avatarUrl = null, selected = true)
        )

        val toggled = toggleGroupCallInviteCandidate(candidates, userId = "102")

        assertEquals(listOf("101", "102", "103"), toggled.map { it.userId })
        assertEquals(listOf("101", "102", "103"), selectedGroupCallInviteUserIds(toggled))
    }

    @Test
    fun groupCallInviteCandidatesCanBeSelectedOrClearedTogether() {
        val candidates = listOf(
            GroupCallInviteCandidate("101", "Alice", avatarUrl = null, selected = true),
            GroupCallInviteCandidate("102", "Bob", avatarUrl = null, selected = false)
        )

        val cleared = setAllGroupCallInviteCandidatesSelected(candidates, selected = false)
        val selected = setAllGroupCallInviteCandidatesSelected(candidates, selected = true)

        assertEquals(emptyList<String>(), selectedGroupCallInviteUserIds(cleared))
        assertEquals(listOf("101", "102"), selectedGroupCallInviteUserIds(selected))
    }

    @Test
    fun groupCallAdditionalInviteCandidatesExcludeActiveCallParticipantsButIncludeMissedAndNewMembers() {
        val members = listOf(
            groupMember("group-1", "100", "Me"),
            groupMember("group-1", "101", "Alice"),
            groupMember("group-1", "102", "Bob"),
            groupMember("group-1", "103", "Carol"),
            groupMember("group-1", "104", "Dan"),
            groupMember("group-1", "105", "Eve"),
            groupMember("group-1", "106", "Frank"),
            groupMember("group-1", "107", "Gina"),
            groupMember("group-1", "108", "Hank"),
            groupMember("group-1", "109", "Ivy"),
            groupMember("group-1", "110", "Removed", state = "REMOVED")
        )
        val session = groupCallSession(
            groupId = "group-1",
            status = "ACTIVE",
            participants = listOf(
                groupCallParticipant("100", "JOINED", displayName = "Me", hasEndpoint = true),
                groupCallParticipant("101", "JOINED", displayName = "Alice", hasEndpoint = true),
                groupCallParticipant("102", "INVITED", displayName = "Bob"),
                groupCallParticipant("103", "RINGING", displayName = "Carol"),
                groupCallParticipant("104", "DECLINED", displayName = "Dan"),
                groupCallParticipant("105", "IGNORED", displayName = "Eve"),
                groupCallParticipant("106", "LEFT", displayName = "Frank")
            )
        )

        val candidates = groupCallAdditionalInviteCandidates(
            members = members,
            session = session,
            selfUserId = "100"
        )

        assertEquals(listOf("104", "105", "106", "107", "108", "109"), candidates.map { it.userId })
        assertTrue(candidates.all { it.selected })
    }
}

private fun groupCallSession(
    groupId: String,
    status: String,
    participants: List<GroupCallParticipantDto> = emptyList()
): GroupCallSessionDto {
    return GroupCallSessionDto(
        callId = "call-1",
        groupId = groupId,
        conversationId = "group:$groupId",
        groupTitle = "Group",
        initiatorUserId = "100",
        status = status,
        participants = participants,
        createdAt = 1L,
        startedAt = 1L,
        expiresAt = 60_000L
    )
}

private fun groupCallParticipant(
    userId: String,
    state: String,
    displayName: String = "User $userId",
    avatarUrl: String? = "https://example.test/$userId.png",
    micEnabled: Boolean = true,
    cameraEnabled: Boolean = true,
    hasEndpoint: Boolean = false
): GroupCallParticipantDto {
    return GroupCallParticipantDto(
        callId = "call-1",
        userId = userId,
        displayName = displayName,
        avatarUrl = avatarUrl,
        state = state,
        endpoint = if (hasEndpoint) {
            MediaEndpointDto(
                userId = userId,
                ip = "127.0.0.1",
                audioPort = 4000,
                videoPort = 4002
            )
        } else {
            null
        },
        micEnabled = micEnabled,
        cameraEnabled = cameraEnabled,
        updatedAt = 1L
    )
}

private fun stateSessionWithCameraOff(): GroupCallSessionDto {
    return groupCallSession(
        groupId = "group-1",
        status = "active",
        participants = listOf(
            groupCallParticipant(userId = "self", state = "joined", cameraEnabled = false, hasEndpoint = true),
            groupCallParticipant(userId = "100", state = "joined", hasEndpoint = true)
        )
    )
}

private fun groupMember(
    groupId: String,
    userId: String,
    displayName: String,
    state: String = "ACTIVE"
): GroupMemberDto {
    return GroupMemberDto(
        groupId = groupId,
        userId = userId,
        displayName = displayName,
        role = "MEMBER",
        state = state,
        joinedAt = 1L,
        updatedAt = 1L
    )
}
