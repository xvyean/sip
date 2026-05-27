package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DesktopNavigationPolicyTest {
    @Test
    fun `group call invite keeps the current workspace tab`() {
        assertEquals(
            DesktopTab.CHATS,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CHATS,
                inviteVisible = true,
                inCall = false
            )
        )
        assertEquals(
            DesktopTab.FRIENDS,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.FRIENDS,
                inviteVisible = true,
                inCall = false
            )
        )
    }

    @Test
    fun `joined group call opens the call tab`() {
        assertEquals(
            DesktopTab.CALL,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CHATS,
                inviteVisible = false,
                inCall = true,
                isMinimized = false
            )
        )
    }

    @Test
    fun `minimized group call keeps the current workspace tab`() {
        assertEquals(
            DesktopTab.CHATS,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CHATS,
                inviteVisible = false,
                inCall = true,
                isMinimized = true
            )
        )
        assertEquals(
            DesktopTab.FRIENDS,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CALL,
                inviteVisible = false,
                inCall = true,
                isMinimized = true,
                returnTab = DesktopTab.FRIENDS
            )
        )
    }

    @Test
    fun `group call navigation does not leave the call tab while a direct call is active`() {
        assertEquals(
            DesktopTab.CALL,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CALL,
                inviteVisible = false,
                inCall = false,
                wasInCall = true,
                returnTab = DesktopTab.CHATS,
                directCallActive = true
            )
        )
        assertEquals(
            DesktopTab.CALL,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CALL,
                inviteVisible = false,
                inCall = true,
                isMinimized = true,
                returnTab = DesktopTab.FRIENDS,
                directCallActive = true
            )
        )
    }

    @Test
    fun `group call return tab never records the temporary call tab`() {
        assertEquals(DesktopTab.CHATS, desktopGroupCallReturnTab(DesktopTab.CALL))
        assertEquals(DesktopTab.FRIENDS, desktopGroupCallReturnTab(DesktopTab.FRIENDS))
    }

    @Test
    fun `ended group call restores the previous workspace tab from the call tab`() {
        assertEquals(
            DesktopTab.CHATS,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CALL,
                inviteVisible = false,
                inCall = false,
                wasInCall = true,
                returnTab = DesktopTab.CHATS
            )
        )
        assertEquals(
            DesktopTab.FRIENDS,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CALL,
                inviteVisible = false,
                inCall = false,
                wasInCall = true,
                returnTab = DesktopTab.FRIENDS
            )
        )
    }

    @Test
    fun `ended minimized group call keeps the current workspace tab`() {
        assertEquals(
            DesktopTab.CHATS,
            nextDesktopTabForGroupCallState(
                currentTab = DesktopTab.CHATS,
                inviteVisible = false,
                inCall = false,
                wasInCall = true,
                returnTab = DesktopTab.FRIENDS
            )
        )
    }

    @Test
    fun `group call invite prompt appears outside the call tab`() {
        assertTrue(shouldShowGroupCallInvitePrompt(inviteVisible = true, currentTab = DesktopTab.CHATS))
        assertTrue(shouldShowGroupCallInvitePrompt(inviteVisible = true, currentTab = DesktopTab.FRIENDS))
        assertFalse(shouldShowGroupCallInvitePrompt(inviteVisible = true, currentTab = DesktopTab.CALL))
        assertFalse(shouldShowGroupCallInvitePrompt(inviteVisible = false, currentTab = DesktopTab.CHATS))
    }

    @Test
    fun `minimized group call prompt appears outside the call tab`() {
        assertTrue(
            shouldShowGroupCallMiniPrompt(
                inCall = true,
                isMinimized = true,
                currentTab = DesktopTab.CHATS
            )
        )
        assertFalse(
            shouldShowGroupCallMiniPrompt(
                inCall = true,
                isMinimized = false,
                currentTab = DesktopTab.CHATS
            )
        )
        assertFalse(
            shouldShowGroupCallMiniPrompt(
                inCall = true,
                isMinimized = true,
                currentTab = DesktopTab.CALL
            )
        )
    }

    @Test
    fun `direct call activity disables desktop group chat call entries unless restoring current group call`() {
        val directCallBusy = DesktopCallState(callState = "ESTABLISHED")
        val incomingDirectCall = DesktopCallState(incomingCallId = "call-1")

        assertFalse(
            desktopGroupCallEntryEnabled(
                callState = directCallBusy,
                groupCallInCall = false,
                groupCallInCurrentChat = false
            )
        )
        assertFalse(
            desktopGroupCallEntryEnabled(
                callState = incomingDirectCall,
                groupCallInCall = false,
                groupCallInCurrentChat = false
            )
        )
        assertTrue(
            desktopGroupCallEntryEnabled(
                callState = directCallBusy,
                groupCallInCall = true,
                groupCallInCurrentChat = true
            )
        )
        assertFalse(
            desktopGroupCallEntryEnabled(
                callState = DesktopCallState(callState = "IDLE"),
                groupCallInCall = true,
                groupCallInCurrentChat = false
            )
        )
    }
}
