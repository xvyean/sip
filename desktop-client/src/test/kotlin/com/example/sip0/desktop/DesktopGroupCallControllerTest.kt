package com.example.sip0.desktop

import com.example.sip0.messaging.client.core.SessionSnapshot
import com.example.sip0.messaging.client.core.SessionStorePort
import com.example.sip0.messaging.client.core.SocketDomainEvent
import com.example.sip0.messaging.client.core.api.GroupApi
import com.example.sip0.messaging.contract.CreateGroupCallRequest
import com.example.sip0.messaging.contract.CreateGroupRequest
import com.example.sip0.messaging.contract.GroupCallParticipantDto
import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.GroupCallRtpPortSelector
import com.example.sip0.messaging.contract.GroupCallSessionDto
import com.example.sip0.messaging.contract.GroupCallUdpPortAvailability
import com.example.sip0.messaging.contract.GroupDto
import com.example.sip0.messaging.contract.InviteGroupCallParticipantsRequest
import com.example.sip0.messaging.contract.JoinGroupCallRequest
import com.example.sip0.messaging.contract.MediaEndpointDto
import com.example.sip0.messaging.contract.MessageDto
import com.example.sip0.messaging.contract.SendGroupFileMessageRequest
import com.example.sip0.messaging.contract.SendGroupTextMessageRequest
import com.example.sip0.messaging.contract.UpdateGroupCallMediaStateRequest
import java.awt.image.BufferedImage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DesktopGroupCallControllerTest {

    @Test
    fun `start call reports joining while create request is in flight`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val createCallGate = CompletableDeferred<Unit>()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            ),
            createCallGate = createCallGate
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")

            assertEquals(GroupCallProductState.JOINING, controller.state.value.productState)
            assertFalse(controller.state.value.inCall)
            assertEquals(0, media.startMediaCalls)

            createCallGate.complete(Unit)
            delay(100)

            assertEquals(GroupCallProductState.IN_CALL, controller.state.value.productState)
            assertTrue(controller.state.value.inCall)
            assertEquals(1, media.startMediaCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call sends selected invitees to group call api`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000))
                )
            )
        )
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1", invitedUserIds = listOf("101", "102"))
            delay(100)

            val request = groupApi.createRequests.single()
            assertEquals("group-1", request.first)
            assertEquals(listOf("101", "102"), request.second.invitedUserIds)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call waits for remote RTP peer before starting media`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = FakeGroupApi(
                createCallResult = groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 54000))
                    )
                )
            ),
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            assertEquals(0, media.startMediaCalls)
            assertEquals(emptyList<DesktopGroupMediaPeer>(), media.startedPeers)
            assertTrue(controller.state.value.inCall)
            assertEquals("Waiting for another member to join", controller.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call advertises fallback local endpoint when preferred ports are unavailable`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54404))
                )
            )
        )
        val busyPorts = setOf(54400, 54402)
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined,
            localRtpPortSelector = GroupCallRtpPortSelector(
                baseAudioPort = 54000,
                portAvailability = GroupCallUdpPortAvailability { port -> port !in busyPorts }
            )
        )
        try {
            controller.startCall("group-1")
            delay(100)

            val endpoint = groupApi.createRequests.single().second.endpoint
            assertEquals(54404, endpoint.audioPort)
            assertEquals(54406, endpoint.videoPort)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `join current call advertises fallback local endpoint when preferred ports are unavailable`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
            )
        )
        val joinedCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 54404)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
            )
        )
        val groupApi = FakeGroupApi(
            createCallResult = activeCall,
            joinCallResult = joinedCall
        )
        val busyPorts = setOf(54400, 54402)
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined,
            localRtpPortSelector = GroupCallRtpPortSelector(
                baseAudioPort = 54000,
                portAvailability = GroupCallUdpPortAvailability { port -> port !in busyPorts }
            )
        )
        try {
            controller.onSocketEvent(SocketDomainEvent.GroupCallInvite(seq = 1, payload = activeCall))
            delay(100)

            controller.joinCurrentCall()
            delay(100)

            val endpoint = groupApi.joinRequests.single().endpoint
            assertEquals(54404, endpoint.audioPort)
            assertEquals(54406, endpoint.videoPort)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `join active call reports joining while active request is in flight`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val activeCallGate = CompletableDeferred<Unit>()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(participants = emptyList()),
            activeCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "INVITED", null),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            ),
            joinCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            ),
            activeCallGate = activeCallGate
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.joinActiveCall("group-1")

            assertEquals(GroupCallProductState.JOINING, controller.state.value.productState)
            assertFalse(controller.state.value.inCall)
            assertEquals(0, media.startMediaCalls)

            activeCallGate.complete(Unit)
            delay(100)

            assertEquals(GroupCallProductState.IN_CALL, controller.state.value.productState)
            assertTrue(controller.state.value.inCall)
            assertEquals(1, groupApi.activeCallRequests.size)
            assertEquals(1, media.startMediaCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `reject failure during join request clears joining state`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val joinCallGate = CompletableDeferred<Unit>()
        val invitedSession = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
            )
        )
        val groupApi = FakeGroupApi(
            createCallResult = invitedSession,
            joinCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            ),
            joinCallGate = joinCallGate
        )
        groupApi.rejectCallFailure = RuntimeException("reject unavailable")
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.onSocketEvent(SocketDomainEvent.GroupCallInvite(seq = 1, payload = invitedSession))
            controller.joinCurrentCall()
            delay(100)
            assertEquals(GroupCallProductState.JOINING, controller.state.value.productState)

            controller.rejectCurrentCall()
            delay(100)

            assertFalse(controller.state.value.isJoining)
            assertEquals(GroupCallProductState.INCOMING_INVITE, controller.state.value.productState)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `leave failure during join request clears joining state`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val joinCallGate = CompletableDeferred<Unit>()
        val invitedSession = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
            )
        )
        val groupApi = FakeGroupApi(
            createCallResult = invitedSession,
            joinCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            ),
            joinCallGate = joinCallGate
        )
        groupApi.leaveCallFailure = RuntimeException("leave unavailable")
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.onSocketEvent(SocketDomainEvent.GroupCallInvite(seq = 1, payload = invitedSession))
            controller.joinCurrentCall()
            delay(100)
            assertEquals(GroupCallProductState.JOINING, controller.state.value.productState)

            controller.leaveCurrentCall()
            delay(100)

            assertFalse(controller.state.value.isJoining)
            assertEquals(GroupCallProductState.INCOMING_INVITE, controller.state.value.productState)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call connects media to every joined remote participant`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100)),
                    participant("102", "Bob", "JOINED", mediaEndpoint("102", 54200))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            assertEquals(listOf("101", "102"), media.startedPeers.map { it.userId })
            assertEquals(54400, media.localEndpoint?.audioPort)
            assertEquals("Group media connected to 2 members", controller.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `media startup failure keeps desktop group call alive and reports failure`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort().apply {
            startMediaFailure = RuntimeException("bind failed: EADDRINUSE")
        }
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            assertTrue(controller.state.value.inCall)
            assertEquals(1, media.startMediaCalls)
            assertEquals(1, media.stopMediaCalls)
            assertNull(controller.state.value.mediaPeerUserId)
            assertEquals(
                "Group media failed: bind failed: EADDRINUSE",
                controller.state.value.status
            )
            assertEquals(GroupCallProductState.DEGRADED, controller.state.value.roomUiState.productState)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call conflict fetches active call and joins it`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
            )
        )
        val joinedCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
            )
        )
        val groupApi = FakeGroupApi(
            createCallResult = joinedCall,
            activeCallResult = activeCall,
            joinCallResult = joinedCall
        )
        groupApi.createCallFailure = RuntimeException("HTTP 409 Conflict")
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            assertEquals(listOf("group-1"), groupApi.activeCallRequests)
            assertEquals(1, groupApi.joinRequests.size)
            assertTrue(controller.state.value.inCall)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invite missing participants only targets members who are no longer ringing or joined`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                participant("101", "Alice", "DECLINED", null),
                participant("102", "Bob", "IGNORED", null),
                participant("103", "Carol", "LEFT", null),
                participant("104", "Dan", "DISCONNECTED", null),
                participant("105", "Eve", "MISSED", null),
                participant("106", "Frank", "FAILED", null),
                participant("107", "Gina", "INVITED", null),
                participant("108", "Hank", "RINGING", null),
                participant("109", "Ivy", "JOINED", mediaEndpoint("109", 54900))
            )
        )
        val groupApi = FakeGroupApi(createCallResult = session)
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            controller.inviteMissingParticipants()
            delay(100)

            assertEquals("call-1", groupApi.inviteRequests.single().first)
            assertEquals(
                listOf("101", "102", "103", "104", "105", "106"),
                groupApi.inviteRequests.single().second.userIds
            )
            assertEquals("再次邀请 6 位成员", controller.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invite participants sends selected user ids to group call api`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
            )
        )
        val groupApi = FakeGroupApi(createCallResult = session)
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = FakeDesktopSessionStore(),
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            controller.inviteParticipants(listOf("102", "103"))
            delay(100)

            assertEquals("call-1", groupApi.inviteRequests.single().first)
            assertEquals(listOf("102", "103"), groupApi.inviteRequests.single().second.userIds)
            assertEquals("邀请 2 位成员", controller.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invite missing participants skips api call when nobody can be re-invited`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                participant("101", "Alice", "INVITED", null),
                participant("102", "Bob", "RINGING", null),
                participant("103", "Carol", "JOINED", mediaEndpoint("103", 54300))
            )
        )
        val groupApi = FakeGroupApi(createCallResult = session)
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            controller.inviteMissingParticipants()
            delay(100)

            assertTrue(groupApi.inviteRequests.isEmpty())
            assertEquals("暂无可再次邀请的成员", controller.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invite missing participants requires current user to be joined`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "DECLINED", null)
            )
        )
        val groupApi = FakeGroupApi(createCallResult = session)
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.onSocketEvent(SocketDomainEvent.GroupCallInvite(seq = 1L, payload = session))
            delay(100)

            controller.inviteMissingParticipants()
            delay(100)

            assertTrue(groupApi.inviteRequests.isEmpty())
            assertEquals("请先加入群视频通话", controller.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `minimize active group call keeps media running`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            controller.minimizeCall()

            assertTrue(controller.state.value.inCall)
            assertTrue(controller.state.value.isMinimized)
            assertTrue(controller.state.value.roomUiState.canRestore)
            assertTrue(controller.state.value.roomUiState.isMinimized)
            assertEquals(GroupCallProductState.MINIMIZED, controller.state.value.roomUiState.productState)
            assertEquals(0, media.stopMediaCalls)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `restore minimized group call keeps existing media session`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)
            controller.minimizeCall()

            controller.restoreCall()

            assertTrue(controller.state.value.inCall)
            assertFalse(controller.state.value.isMinimized)
            assertEquals(1, media.startMediaCalls)
            assertEquals(0, media.stopMediaCalls)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `refresh active call clears minimized state when current user is no longer joined`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            ),
            activeCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "LEFT", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)
            controller.minimizeCall()

            controller.refreshActiveCall("group-1")
            delay(100)

            assertFalse(controller.state.value.inCall)
            assertFalse(controller.state.value.isMinimized)
            assertEquals(1, media.stopMediaCalls)
            assertNull(controller.state.value.mediaPeerUserId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `camera off keeps group video receive state and does not stop video media`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)
            media.emit(DesktopGroupVideoEvent.FirstRemoteFrameReceived("101"))
            delay(100)

            controller.toggleCamera()

            assertEquals(listOf(false), media.cameraEnabledChanges)
            assertEquals(UpdateGroupCallMediaStateRequest(micEnabled = true, cameraEnabled = false), groupApi.mediaStateRequests.last())
            assertEquals(0, media.stopVideoMediaCalls)
            assertTrue(controller.state.value.isRemoteVideoReady)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `desktop group call tracks media peers and remote video readiness per participant`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100)),
                    participant("102", "Bob", "JOINED", mediaEndpoint("102", 54200))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            assertEquals(listOf("101", "102"), controller.state.value.mediaPeerUserIds)
            assertEquals(emptySet<String>(), controller.state.value.remoteVideoReadyUserIds)
            assertFalse(controller.state.value.isRemoteVideoReady)

            media.emit(DesktopGroupVideoEvent.FirstRemoteFrameReceived("102"))
            delay(100)

            assertEquals(setOf("102"), controller.state.value.remoteVideoReadyUserIds)
            assertTrue(controller.state.value.isRemoteVideoReady)

            media.emit(DesktopGroupVideoEvent.FirstRemoteFrameReceived("101"))
            delay(100)

            assertEquals(setOf("101", "102"), controller.state.value.remoteVideoReadyUserIds)
            assertTrue(controller.state.value.isRemoteVideoReady)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `desktop start call syncs actual bound endpoint when media binds fallback ports`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort().apply {
            actualLocalEndpoint = mediaEndpoint("100", 55000)
        }
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            val request = groupApi.mediaStateRequests.single()
            assertEquals(55000, request.endpoint?.audioPort)
            assertEquals(55002, request.endpoint?.videoPort)
            assertEquals("100", request.endpoint?.userId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `duplicate socket update updates peers without restarting media`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val media = FakeDesktopGroupCallMediaPort()
        val initialSession = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                participant("101", "Alice", "INVITED", null)
            )
        )
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = FakeGroupApi(createCallResult = initialSession),
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)
            val update = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )

            controller.onSocketEvent(SocketDomainEvent.GroupCallJoin(seq = 1, payload = update))
            delay(100)
            controller.onSocketEvent(SocketDomainEvent.GroupCallMemberUpdate(seq = 2, payload = update))
            delay(100)

            assertEquals(1, media.startMediaCalls)
            assertEquals(1, media.updatePeersCalls)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `concurrent socket updates do not start media more than once`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sessionStore = FakeDesktopSessionStore()
        val media = FakeDesktopGroupCallMediaPort().apply {
            startMediaDelayMillis = 150
        }
        val initialSession = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                participant("101", "Alice", "INVITED", null)
            )
        )
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = FakeGroupApi(createCallResult = initialSession),
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Default
        )
        try {
            controller.startCall("group-1")
            delay(100)
            val update = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )

            controller.onSocketEvent(SocketDomainEvent.GroupCallJoin(seq = 1, payload = update))
            controller.onSocketEvent(SocketDomainEvent.GroupCallMemberUpdate(seq = 2, payload = update))
            delay(500)

            assertEquals(1, media.startMediaCalls)
            assertEquals(1, media.updatePeersCalls)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }


    @Test
    fun `toggle mic publishes group call media state`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            controller.toggleMic()
            delay(100)

            assertEquals(UpdateGroupCallMediaStateRequest(micEnabled = false, cameraEnabled = true), groupApi.mediaStateRequests.last())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `remote media state update is reflected in current session`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)

            controller.onSocketEvent(
                SocketDomainEvent.GroupCallMemberUpdate(
                    seq = 3,
                    payload = groupCallSession(
                        participants = listOf(
                            participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                            participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100)).copy(
                                micEnabled = false,
                                cameraEnabled = false
                            )
                        )
                    )
                )
            )
            delay(100)

            val remote = controller.state.value.session?.participants?.first { it.userId == "101" }
            assertFalse(remote?.micEnabled ?: true)
            assertFalse(remote?.cameraEnabled ?: true)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `join active call fetches active session and starts media for a late joining member`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100)),
                participant("102", "Bob", "INVITED", null)
            )
        )
        val joinedCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100)),
                participant("102", "Bob", "INVITED", null)
            )
        )
        val groupApi = FakeGroupApi(
            createCallResult = joinedCall,
            activeCallResult = activeCall,
            joinCallResult = joinedCall
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.joinActiveCall("group-1")
            delay(100)

            assertEquals(1, groupApi.activeCallRequests.size)
            assertEquals("group-1", groupApi.activeCallRequests.single())
            assertEquals(1, groupApi.joinRequests.size)
            assertEquals("100", groupApi.joinRequests.single().endpoint.userId)
            assertTrue(controller.state.value.inCall)
            assertFalse(controller.state.value.inviteVisible)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
            assertEquals("Group media connected to 1 member", controller.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `incoming invite can be ignored through group call api`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(participant("100", "Me", "IGNORED", null))
            ),
            ringingCallResult = groupCallSession(
                participants = listOf(participant("100", "Me", "RINGING", null))
            )
        )
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.onSocketEvent(
                SocketDomainEvent.GroupCallInvite(
                    seq = 1,
                    payload = groupCallSession(
                        participants = listOf(participant("100", "Me", "INVITED", null))
                    )
                )
            )

            assertTrue(controller.state.value.inviteVisible)
            controller.ignoreInvite()
            delay(100)

            assertEquals(listOf("call-1"), groupApi.ignoreRequests)
            assertFalse(controller.state.value.inviteVisible)
            assertEquals("Invitation ignored", controller.state.value.status)
            assertEquals("IGNORED", controller.state.value.session?.participants?.first()?.state)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `ignored invite stays joinable and stale replay does not reopen modal`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val invite = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
            )
        )
        val ringing = invite.copy(
            participants = invite.participants.map { participant ->
                if (participant.userId == "100") participant.copy(state = "RINGING") else participant
            }
        )
        val ignored = invite.copy(
            participants = invite.participants.map { participant ->
                if (participant.userId == "100") participant.copy(state = "IGNORED") else participant
            }
        )
        val groupApi = FakeGroupApi(
            createCallResult = ignored,
            ringingCallResult = ringing
        )
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.onSocketEvent(SocketDomainEvent.GroupCallInvite(seq = 1, payload = invite))

            assertTrue(controller.state.value.inviteVisible)
            assertEquals(GroupCallProductState.INCOMING_INVITE, controller.state.value.productState)
            assertEquals(GroupCallProductState.INCOMING_INVITE, controller.state.value.roomUiState.productState)
            assertTrue(controller.state.value.roomUiState.isCurrentUserInvited)
            assertTrue(controller.state.value.roomUiState.canJoinFromChat)

            controller.ignoreInvite()
            delay(100)

            assertEquals(listOf("call-1"), groupApi.ignoreRequests)
            assertFalse(controller.state.value.inviteVisible)
            assertEquals(GroupCallProductState.JOINABLE_FROM_CHAT, controller.state.value.productState)
            assertEquals(GroupCallProductState.JOINABLE_FROM_CHAT, controller.state.value.roomUiState.productState)
            assertTrue(controller.state.value.roomUiState.canJoinFromChat)

            controller.onSocketEvent(SocketDomainEvent.GroupCallInvite(seq = 2, payload = invite))
            delay(100)

            assertFalse(controller.state.value.inviteVisible)
            assertEquals(
                GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE,
                controller.state.value.productState
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `incoming invite reports ringing once`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(participant("100", "Me", "RINGING", null))
            )
        )
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            val invite = groupCallSession(
                participants = listOf(participant("100", "Me", "INVITED", null))
            )
            controller.onSocketEvent(SocketDomainEvent.GroupCallInvite(seq = 1, payload = invite))
            delay(100)
            controller.onSocketEvent(SocketDomainEvent.GroupCallInvite(seq = 2, payload = invite))
            delay(100)

            assertEquals(listOf("call-1"), groupApi.ringingRequests)
            assertTrue(controller.state.value.inviteVisible)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `incoming invite can be rejected through group call api`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(participant("100", "Me", "REJECTED", null))
            ),
            ringingCallResult = groupCallSession(
                participants = listOf(participant("100", "Me", "RINGING", null))
            )
        )
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = FakeDesktopGroupCallMediaPort(),
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.onSocketEvent(
                SocketDomainEvent.GroupCallInvite(
                    seq = 1,
                    payload = groupCallSession(
                        participants = listOf(participant("100", "Me", "INVITED", null))
                    )
                )
            )
            assertTrue(controller.state.value.inviteVisible)

            controller.rejectCurrentCall()
            delay(100)

            assertEquals(listOf("call-1"), groupApi.rejectRequests)
            assertFalse(controller.state.value.inviteVisible)
            assertFalse(controller.state.value.inCall)
            assertEquals("Rejected group call", controller.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `socket update stops media and clears video state when current user is no longer joined`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)
            media.emit(DesktopGroupVideoEvent.FirstRemoteFrameReceived("101"))
            delay(100)

            controller.onSocketEvent(
                SocketDomainEvent.GroupCallLeave(
                    seq = 2,
                    payload = groupCallSession(
                        participants = listOf(
                            participant("100", "Me", "LEFT", mediaEndpoint("100", 54000)),
                            participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                        )
                    )
                )
            )

            assertFalse(controller.state.value.inCall)
            assertEquals(1, media.stopMediaCalls)
            assertFalse(controller.state.value.videoStarting)
            assertFalse(controller.state.value.videoReady)
            assertFalse(controller.state.value.isRemoteVideoReady)
            assertNull(controller.state.value.mediaPeerUserId)
            assertEquals(emptyList<String>(), controller.state.value.mediaPeerUserIds)
            assertEquals(emptySet<String>(), controller.state.value.remoteVideoReadyUserIds)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `leave call stops media and clears video state`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessionStore = FakeDesktopSessionStore()
        val groupApi = FakeGroupApi(
            createCallResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 54000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 54100))
                )
            )
        )
        val media = FakeDesktopGroupCallMediaPort()
        val controller = DesktopGroupCallController(
            scope = scope,
            sessionStore = sessionStore,
            groupApi = groupApi,
            groupMediaPort = media,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            controller.startCall("group-1")
            delay(100)
            media.emit(DesktopGroupVideoEvent.FirstRemoteFrameReceived("101"))
            delay(100)

            controller.leaveCurrentCall()
            delay(100)

            assertFalse(controller.state.value.inCall)
            assertEquals(1, media.stopMediaCalls)
            assertFalse(controller.state.value.videoStarting)
            assertFalse(controller.state.value.videoReady)
            assertFalse(controller.state.value.isRemoteVideoReady)
            assertNull(controller.state.value.mediaPeerUserId)
            assertEquals(emptyList<String>(), controller.state.value.mediaPeerUserIds)
            assertEquals(emptySet<String>(), controller.state.value.remoteVideoReadyUserIds)
        } finally {
            scope.cancel()
        }
    }
}

private class FakeDesktopGroupCallMediaPort : DesktopGroupCallMediaPort {
    private val local = MutableStateFlow<BufferedImage?>(null)
    private val remotes = MutableStateFlow<Map<String, BufferedImage?>>(emptyMap())
    private val events = MutableSharedFlow<DesktopGroupVideoEvent>(replay = 1, extraBufferCapacity = 16)

    var localEndpoint: MediaEndpointDto? = null
    var actualLocalEndpoint: MediaEndpointDto? = null
    var startedPeers: List<DesktopGroupMediaPeer> = emptyList()
    var startMediaCalls = 0
    var updatePeersCalls = 0
    var stopMediaCalls: Int = 0
    var stopVideoMediaCalls: Int = 0
    var startMediaDelayMillis: Long = 0
    var startMediaFailure: RuntimeException? = null
    val cameraEnabledChanges = mutableListOf<Boolean>()

    override val isMuted: Boolean = false
    override val localPreview: StateFlow<BufferedImage?> = local
    override val remotePreviews: StateFlow<Map<String, BufferedImage?>> = remotes
    override val videoEvents: Flow<DesktopGroupVideoEvent> = events

    @Synchronized
    override fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<DesktopGroupMediaPeer>
    ): MediaEndpointDto {
        startMediaCalls += 1
        if (startMediaDelayMillis > 0) {
            Thread.sleep(startMediaDelayMillis)
        }
        startMediaFailure?.let { throw it }
        this.localEndpoint = localEndpoint
        startedPeers = peers
        return actualLocalEndpoint ?: localEndpoint
    }

    @Synchronized
    override fun updatePeers(peers: List<DesktopGroupMediaPeer>): MediaEndpointDto? {
        updatePeersCalls += 1
        startedPeers = peers
        return actualLocalEndpoint ?: localEndpoint
    }

    @Synchronized
    override fun stopMedia() {
        stopMediaCalls += 1
    }
    override fun stopVideoMedia() {
        stopVideoMediaCalls += 1
    }

    override fun setCameraEnabled(enabled: Boolean) {
        cameraEnabledChanges += enabled
    }

    private var muted: Boolean = false

    override fun toggleMute(): Boolean {
        muted = !muted
        return muted
    }

    fun emit(event: DesktopGroupVideoEvent) {
        events.tryEmit(event)
    }
}

private class FakeDesktopSessionStore : SessionStorePort {
    private val snapshot = MutableStateFlow(
        SessionSnapshot(
            sipUserId = "100",
            accessToken = "token",
            refreshToken = "refresh",
            displayName = "Me",
            avatarUrl = null,
            serverHost = "127.0.0.1",
            wsUrl = "ws://127.0.0.1",
            lastSyncSeq = 0
        )
    )

    override val session: StateFlow<SessionSnapshot> = snapshot
    override val cached: SessionSnapshot
        get() = snapshot.value

    override suspend fun updateServerHost(serverHost: String) = Unit
    override suspend fun saveSession(
        sipUserId: String,
        accessToken: String,
        refreshToken: String,
        displayName: String,
        avatarUrl: String?,
        serverHost: String,
        wsUrl: String,
        lastSyncSeq: Long
    ) = Unit

    override suspend fun updateLastSyncSeq(lastSyncSeq: Long) = Unit
    override suspend fun clear() = Unit
}

private class FakeGroupApi(
    private val createCallResult: GroupCallSessionDto,
    private val activeCallResult: GroupCallSessionDto = createCallResult,
    private val joinCallResult: GroupCallSessionDto = createCallResult,
    private val ringingCallResult: GroupCallSessionDto = createCallResult,
    private val leaveCallResult: GroupCallSessionDto = createCallResult,
    private val createCallGate: CompletableDeferred<Unit>? = null,
    private val activeCallGate: CompletableDeferred<Unit>? = null,
    private val joinCallGate: CompletableDeferred<Unit>? = null
) : GroupApi {
    val mediaStateRequests = mutableListOf<UpdateGroupCallMediaStateRequest>()
    val activeCallRequests = mutableListOf<String>()
    val joinRequests = mutableListOf<JoinGroupCallRequest>()
    val rejectRequests = mutableListOf<String>()
    val ignoreRequests = mutableListOf<String>()
    val ringingRequests = mutableListOf<String>()
    val inviteRequests = mutableListOf<Pair<String, InviteGroupCallParticipantsRequest>>()
    val createRequests = mutableListOf<Pair<String, CreateGroupCallRequest>>()
    var createCallFailure: RuntimeException? = null
    var rejectCallFailure: RuntimeException? = null
    var leaveCallFailure: RuntimeException? = null

    override suspend fun createGroup(request: CreateGroupRequest): GroupDto {
        error("unused")
    }

    override suspend fun getGroups(): List<GroupDto> = emptyList()

    override suspend fun getGroup(groupId: String): GroupDto {
        error("unused")
    }

    override suspend fun sendText(groupId: String, request: SendGroupTextMessageRequest): MessageDto {
        error("unused")
    }

    override suspend fun sendFile(groupId: String, request: SendGroupFileMessageRequest): MessageDto {
        error("unused")
    }

    override suspend fun createCall(groupId: String, request: CreateGroupCallRequest): GroupCallSessionDto {
        createCallGate?.await()
        createCallFailure?.let { throw it }
        createRequests += groupId to request
        return createCallResult
    }

    override suspend fun activeCall(groupId: String): GroupCallSessionDto {
        activeCallGate?.await()
        activeCallRequests += groupId
        return activeCallResult
    }

    override suspend fun joinCall(callId: String, request: JoinGroupCallRequest): GroupCallSessionDto {
        joinCallGate?.await()
        joinRequests += request
        return joinCallResult
    }

    override suspend fun rejectCall(callId: String): GroupCallSessionDto {
        rejectCallFailure?.let { throw it }
        rejectRequests += callId
        return createCallResult
    }

    override suspend fun ringingCall(callId: String): GroupCallSessionDto {
        ringingRequests += callId
        return ringingCallResult
    }

    override suspend fun inviteParticipants(
        callId: String,
        request: InviteGroupCallParticipantsRequest
    ): GroupCallSessionDto {
        inviteRequests += callId to request
        return createCallResult.copy(
            participants = createCallResult.participants.map { participant ->
                if (participant.userId in request.userIds) {
                    participant.copy(state = "INVITED")
                } else {
                    participant
                }
            }
        )
    }

    override suspend fun ignoreCall(callId: String): GroupCallSessionDto {
        ignoreRequests += callId
        return createCallResult
    }

    override suspend fun leaveCall(callId: String): GroupCallSessionDto {
        leaveCallFailure?.let { throw it }
        return leaveCallResult
    }

    override suspend fun endCall(callId: String): GroupCallSessionDto {
        return createCallResult
    }

    override suspend fun updateMediaState(
        callId: String,
        request: UpdateGroupCallMediaStateRequest
    ): GroupCallSessionDto {
        mediaStateRequests += request
        return createCallResult.copy(
            participants = createCallResult.participants.map { participant ->
                if (participant.userId == "100") {
                    participant.copy(
                        endpoint = request.endpoint ?: participant.endpoint,
                        micEnabled = request.micEnabled,
                        cameraEnabled = request.cameraEnabled
                    )
                } else {
                    participant
                }
            }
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
