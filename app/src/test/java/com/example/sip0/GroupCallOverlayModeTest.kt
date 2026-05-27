package com.example.sip0

import com.example.sip0.feature.groupcall.GroupCallOverlayBackAction
import com.example.sip0.feature.groupcall.GroupCallOverlayMode
import com.example.sip0.feature.groupcall.groupCallMemberStatusListShouldScroll
import com.example.sip0.feature.groupcall.groupCallOverlayBackAction
import com.example.sip0.feature.groupcall.groupCallOverlayMode
import com.example.sip0.feature.groupcall.groupCallRemoteGridColumns
import com.example.sip0.feature.groupcall.groupCallRemoteGridShouldScroll
import com.example.sip0.feature.groupcall.groupCallSwitchCameraEnabled
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupCallOverlayModeTest {
    @Test
    fun `invite is shown before call room`() {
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
}
