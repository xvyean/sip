package com.example.sip0

import com.example.sip0.messaging.contract.GroupCallParticipantDto
import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.GroupCallSessionDto
import com.example.sip0.messaging.contract.MediaEndpointDto
import com.example.sip0.messaging.contract.canJoinGroupCallFromChat
import com.example.sip0.messaging.contract.groupCallProductState
import com.example.sip0.messaging.contract.shouldShowGroupCallInvite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupCallStateRulesTest {
    @Test
    fun `invited member sees incoming invite until it is dismissed`() {
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )

        assertEquals(
            GroupCallProductState.INCOMING_INVITE,
            groupCallProductState(
                session = session,
                selfUserId = "100",
                inCall = false,
                isMinimized = false,
                dismissedCallIds = emptySet()
            )
        )
        assertTrue(shouldShowGroupCallInvite(session, "100", inCall = false, dismissedCallIds = emptySet()))

        assertEquals(
            GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE,
            groupCallProductState(
                session = session,
                selfUserId = "100",
                inCall = false,
                isMinimized = false,
                dismissedCallIds = setOf("call-1")
            )
        )
        assertFalse(shouldShowGroupCallInvite(session, "100", inCall = false, dismissedCallIds = setOf("call-1")))
        assertTrue(canJoinGroupCallFromChat(session, "100"))
    }

    @Test
    fun `joined member product state distinguishes fullscreen minimized and degraded`() {
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )

        assertEquals(
            GroupCallProductState.IN_CALL,
            groupCallProductState(session, "100", inCall = true, isMinimized = false)
        )
        assertEquals(
            GroupCallProductState.MINIMIZED,
            groupCallProductState(session, "100", inCall = true, isMinimized = true)
        )
        assertEquals(
            GroupCallProductState.DEGRADED,
            groupCallProductState(session, "100", inCall = true, isMinimized = false, hasMediaError = true)
        )
    }

    @Test
    fun `active call remains joinable after ignored rejected or left states`() {
        listOf("IGNORED", "DECLINED", "REJECTED", "LEFT", "DISCONNECTED", "MISSED", "FAILED").forEach { state ->
            val session = groupCallSession(
                participants = listOf(
                    participant("100", "Me", state, null),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )

            assertEquals(
                "state=$state",
                GroupCallProductState.JOINABLE_FROM_CHAT,
                groupCallProductState(session, "100", inCall = false, isMinimized = false)
            )
            assertTrue("state=$state", canJoinGroupCallFromChat(session, "100"))
            assertFalse("state=$state", shouldShowGroupCallInvite(session, "100", inCall = false))
        }
    }

    @Test
    fun `ended and expired calls are terminal product states`() {
        val active = groupCallSession(
            participants = listOf(participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)))
        )

        assertEquals(
            GroupCallProductState.ENDED,
            groupCallProductState(active.copy(status = "ENDED"), "100", inCall = true, isMinimized = false)
        )
        assertEquals(
            GroupCallProductState.EXPIRED,
            groupCallProductState(active.copy(status = "EXPIRED"), "100", inCall = true, isMinimized = false)
        )
        assertEquals(
            GroupCallProductState.NO_CALL,
            groupCallProductState(session = null, selfUserId = "100", inCall = false, isMinimized = false)
        )
    }
}

private fun groupCallSession(
    participants: List<GroupCallParticipantDto>
): GroupCallSessionDto {
    return GroupCallSessionDto(
        callId = "call-1",
        groupId = "group-1",
        conversationId = "group:group-1",
        groupTitle = "Group",
        initiatorUserId = "100",
        status = "ACTIVE",
        participants = participants,
        createdAt = 1L,
        startedAt = 1L,
        expiresAt = 60_000L
    )
}

private fun participant(
    userId: String,
    displayName: String,
    state: String,
    endpoint: MediaEndpointDto?
): GroupCallParticipantDto {
    return GroupCallParticipantDto(
        callId = "call-1",
        userId = userId,
        displayName = displayName,
        state = state,
        endpoint = endpoint,
        updatedAt = 1L
    )
}

private fun mediaEndpoint(userId: String, basePort: Int): MediaEndpointDto {
    return MediaEndpointDto(
        userId = userId,
        ip = "127.0.0.1",
        audioPort = basePort,
        videoPort = basePort + 2
    )
}
