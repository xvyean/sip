package com.example.sip0.feature.groupcall

import com.example.sip0.messaging.contract.GroupCallMemberStateSummary
import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.GroupCallRoomUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupCallUiPolicyTest {
    @Test
    fun `room ui state maps active products to overlay modes`() {
        assertEquals(
            GroupCallOverlayMode.INVITE,
            groupCallOverlayMode(roomUiState(GroupCallProductState.INCOMING_INVITE))
        )
        assertEquals(
            GroupCallOverlayMode.MINIMIZED,
            groupCallOverlayMode(roomUiState(GroupCallProductState.MINIMIZED))
        )
        assertEquals(
            GroupCallOverlayMode.FULLSCREEN,
            groupCallOverlayMode(roomUiState(GroupCallProductState.IN_CALL))
        )
    }

    @Test
    fun `joining and degraded show fullscreen while joinable chat entry stays hidden`() {
        assertEquals(
            GroupCallOverlayMode.FULLSCREEN,
            groupCallOverlayMode(roomUiState(GroupCallProductState.JOINING))
        )
        assertEquals(
            GroupCallOverlayMode.FULLSCREEN,
            groupCallOverlayMode(roomUiState(GroupCallProductState.DEGRADED))
        )
        assertEquals(
            GroupCallOverlayMode.HIDDEN,
            groupCallOverlayMode(roomUiState(GroupCallProductState.JOINABLE_FROM_CHAT))
        )
    }

    @Test
    fun `joining can render fullscreen before session arrives`() {
        assertEquals(
            GroupCallOverlayMode.FULLSCREEN,
            groupCallOverlayMode(
                roomUiState(GroupCallProductState.JOINING),
                hasSession = false
            )
        )
        assertEquals(
            GroupCallOverlayMode.HIDDEN,
            groupCallOverlayMode(
                roomUiState(GroupCallProductState.INCOMING_INVITE),
                hasSession = false
            )
        )
    }

    @Test
    fun `legacy boolean overlay mode keeps invite priority`() {
        assertEquals(
            GroupCallOverlayMode.INVITE,
            groupCallOverlayMode(inviteVisible = true, inCall = true, isMinimized = true)
        )
    }

    @Test
    fun `active call can be minimized or shown full screen`() {
        assertEquals(
            GroupCallOverlayMode.MINIMIZED,
            groupCallOverlayMode(inviteVisible = false, inCall = true, isMinimized = true)
        )
        assertEquals(
            GroupCallOverlayMode.FULLSCREEN,
            groupCallOverlayMode(inviteVisible = false, inCall = true, isMinimized = false)
        )
    }

    @Test
    fun `no invite and no active call hides overlay`() {
        assertEquals(
            GroupCallOverlayMode.HIDDEN,
            groupCallOverlayMode(inviteVisible = false, inCall = false, isMinimized = true)
        )
    }

    @Test
    fun `switch camera control is only enabled in call with camera on`() {
        assertEquals(
            true,
            groupCallSwitchCameraEnabled(inCall = true, cameraEnabled = true)
        )
        assertEquals(
            false,
            groupCallSwitchCameraEnabled(inCall = false, cameraEnabled = true)
        )
        assertEquals(
            false,
            groupCallSwitchCameraEnabled(inCall = true, cameraEnabled = false)
        )
    }

    @Test
    fun `remote video grid uses mobile friendly columns and scroll threshold`() {
        assertEquals(1, groupCallRemoteGridColumns(remoteMemberCount = 1))
        assertEquals(2, groupCallRemoteGridColumns(remoteMemberCount = 2))
        assertEquals(2, groupCallRemoteGridColumns(remoteMemberCount = 7))

        assertEquals(false, groupCallRemoteGridShouldScroll(remoteMemberCount = 4))
        assertEquals(true, groupCallRemoteGridShouldScroll(remoteMemberCount = 5))
    }

    @Test
    fun `video grid balances columns against the available area`() {
        // A single tile always fills the whole area.
        assertEquals(1 to 1, groupCallVideoGridDimensions(count = 1, areaAspect = 0.46f))

        // A tall phone area keeps small groups stacked in a single column.
        assertEquals(1 to 2, groupCallVideoGridDimensions(count = 2, areaAspect = 0.46f))

        // A wide desktop area places two tiles side by side instead of stacking them.
        assertEquals(2 to 1, groupCallVideoGridDimensions(count = 2, areaAspect = 1.78f))

        // Four tiles on a wide area form a balanced 2x2 grid.
        assertEquals(2 to 2, groupCallVideoGridDimensions(count = 4, areaAspect = 1.78f))

        // Nine tiles on a wide area form a 3x3 grid that fits on one screen.
        assertEquals(3 to 3, groupCallVideoGridDimensions(count = 9, areaAspect = 1.78f))
    }

    @Test
    fun `member status list scrolls instead of truncating larger group calls`() {
        assertEquals(false, groupCallMemberStatusListShouldScroll(memberCount = 4))
        assertEquals(true, groupCallMemberStatusListShouldScroll(memberCount = 5))
    }

    @Test
    fun `system back minimizes full screen group call and dismisses invite`() {
        assertEquals(
            GroupCallOverlayBackAction.DISMISS_INVITE,
            groupCallOverlayBackAction(GroupCallOverlayMode.INVITE)
        )
        assertEquals(
            GroupCallOverlayBackAction.MINIMIZE_CALL,
            groupCallOverlayBackAction(GroupCallOverlayMode.FULLSCREEN)
        )
        assertEquals(
            GroupCallOverlayBackAction.NONE,
            groupCallOverlayBackAction(GroupCallOverlayMode.MINIMIZED)
        )
        assertEquals(
            GroupCallOverlayBackAction.NONE,
            groupCallOverlayBackAction(GroupCallOverlayMode.HIDDEN)
        )
    }

    @Test
    fun `fullscreen back and minimize controls wait until call can be minimized`() {
        assertEquals(
            GroupCallOverlayBackAction.NONE,
            groupCallOverlayBackAction(GroupCallOverlayMode.FULLSCREEN, canMinimize = false)
        )
        assertEquals(
            GroupCallOverlayBackAction.MINIMIZE_CALL,
            groupCallOverlayBackAction(GroupCallOverlayMode.FULLSCREEN, canMinimize = true)
        )
        assertEquals(false, groupCallMinimizeControlEnabled(inCall = false))
        assertEquals(true, groupCallMinimizeControlEnabled(inCall = true))
    }

    @Test
    fun `leave control stays visible for full screen and minimized active calls`() {
        assertEquals(
            true,
            groupCallLeaveControlVisible(GroupCallOverlayMode.FULLSCREEN, inCall = true)
        )
        assertEquals(
            true,
            groupCallLeaveControlVisible(GroupCallOverlayMode.MINIMIZED, inCall = true)
        )
        assertEquals(
            false,
            groupCallLeaveControlVisible(GroupCallOverlayMode.INVITE, inCall = true)
        )
        assertEquals(
            false,
            groupCallLeaveControlVisible(GroupCallOverlayMode.FULLSCREEN, inCall = false)
        )
    }

    private fun roomUiState(productState: GroupCallProductState): GroupCallRoomUiState {
        return GroupCallRoomUiState(
            callId = "call-1",
            groupId = "group-1",
            conversationId = "conversation-1",
            groupTitle = "Group",
            productState = productState,
            isCurrentUserInvited = productState == GroupCallProductState.INCOMING_INVITE,
            isCurrentUserJoined = productState in setOf(
                GroupCallProductState.JOINING,
                GroupCallProductState.IN_CALL,
                GroupCallProductState.MINIMIZED,
                GroupCallProductState.DEGRADED
            ),
            canJoinFromChat = productState == GroupCallProductState.JOINABLE_FROM_CHAT,
            canRestore = productState == GroupCallProductState.MINIMIZED,
            isMinimized = productState == GroupCallProductState.MINIMIZED,
            isTerminal = productState in setOf(
                GroupCallProductState.ENDED,
                GroupCallProductState.EXPIRED,
                GroupCallProductState.FAILED
            ),
            memberSummary = GroupCallMemberStateSummary(),
            participants = emptyList()
        )
    }
}
