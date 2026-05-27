package com.example.sip0.domain.service

import android.view.Surface
import com.example.sip0.app.session.SessionSnapshot
import com.example.sip0.call.AndroidGroupCallMediaPort
import com.example.sip0.call.AndroidGroupMediaPeer
import com.example.sip0.call.GroupVideoSessionEvent
import com.example.sip0.call.VideoFailureStage
import com.example.sip0.data.remote.api.GroupApi
import com.example.sip0.data.remote.dto.CreateGroupCallRequest
import com.example.sip0.data.remote.dto.CreateGroupRequest
import com.example.sip0.data.remote.dto.GroupCallSessionDto
import com.example.sip0.data.remote.dto.GroupDto
import com.example.sip0.data.remote.dto.InviteGroupCallParticipantsRequest
import com.example.sip0.data.remote.dto.JoinGroupCallRequest
import com.example.sip0.data.remote.dto.MediaEndpointDto
import com.example.sip0.data.remote.dto.MessageDto
import com.example.sip0.data.remote.dto.SendGroupFileMessageRequest
import com.example.sip0.data.remote.dto.SendGroupTextMessageRequest
import com.example.sip0.messaging.contract.GroupCallParticipantDto
import com.example.sip0.messaging.contract.GroupCallParticipantTileState
import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.GroupCallRtpPortSelector
import com.example.sip0.messaging.contract.GroupCallUdpPortAvailability
import com.example.sip0.messaging.contract.LiveKitJoinInfoDto
import com.example.sip0.messaging.contract.UpdateGroupCallMediaStateRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GroupCallCoordinatorTest {

    @Test
    fun `start call reports joining while create request is in flight`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val createCallGate = CompletableDeferred<Unit>()
        val media = FakeAndroidGroupCallMediaPort()
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(
                callResult = groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                    )
                ),
                createCallGate = createCallGate
            ),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            val startJob = scope.launch { coordinator.startCall("group-1") }
            advanceUntilIdle()

            assertEquals(GroupCallProductState.JOINING, coordinator.state.value.productState)
            assertFalse(coordinator.state.value.inCall)
            assertEquals(0, media.startMediaCalls)

            createCallGate.complete(Unit)
            advanceUntilIdle()
            startJob.join()

            assertEquals(GroupCallProductState.IN_CALL, coordinator.state.value.productState)
            assertTrue(coordinator.state.value.inCall)
            assertEquals(1, media.startMediaCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call sends selected invitees to group call api`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1", invitedUserIds = listOf("101", "102"))
            advanceUntilIdle()

            val request = groupApi.createRequests.single()
            assertEquals("group-1", request.first)
            assertEquals(listOf("101", "102"), request.second.invitedUserIds)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call connects LiveKit media before any remote RTP peer joins`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val liveKit = LiveKitJoinInfoDto(
            roomName = "group-call-call-1",
            participantIdentity = "100",
            liveKitUrl = "ws://127.0.0.1:7880",
            joinToken = "header.payload.signature"
        )
        val media = FakeAndroidGroupCallMediaPort()
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(
                callResult = groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000))
                    ),
                    liveKit = liveKit
                )
            ),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            assertEquals(1, media.startMediaCalls)
            assertEquals(emptyList<AndroidGroupMediaPeer>(), media.startedPeers)
            assertEquals(liveKit, media.startedLiveKit)
            assertTrue(coordinator.state.value.inCall)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call advertises fallback local endpoint when preferred ports are unavailable`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52404))
                )
            )
        )
        val busyPorts = setOf(52400, 52402)
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher,
            localRtpPortSelector = GroupCallRtpPortSelector(
                baseAudioPort = 52000,
                portAvailability = GroupCallUdpPortAvailability { port -> port !in busyPorts }
            )
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            val endpoint = groupApi.createRequests.single().second.endpoint
            assertEquals(52404, endpoint.audioPort)
            assertEquals(52406, endpoint.videoPort)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `join call advertises fallback local endpoint when preferred ports are unavailable`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val joinedCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52404)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val groupApi = FakeAndroidGroupApi(
            callResult = activeCall,
            joinCallResult = joinedCall
        )
        val busyPorts = setOf(52400, 52402)
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher,
            localRtpPortSelector = GroupCallRtpPortSelector(
                baseAudioPort = 52000,
                portAvailability = GroupCallUdpPortAvailability { port -> port !in busyPorts }
            )
        )
        try {
            coordinator.applyInvite(activeCall)
            advanceUntilIdle()

            coordinator.joinCall()
            advanceUntilIdle()

            val endpoint = groupApi.joinRequests.single().endpoint
            assertEquals(52404, endpoint.audioPort)
            assertEquals(52406, endpoint.videoPort)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call conflict fallback clears joining when active call lookup fails`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(participants = emptyList())
        )
        groupApi.createCallFailure = RuntimeException("HTTP 409 Conflict")
        groupApi.activeCallFailure = RuntimeException("network unavailable")
        val media = FakeAndroidGroupCallMediaPort()
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            assertEquals(GroupCallProductState.NO_CALL, coordinator.state.value.productState)
            assertFalse(coordinator.state.value.isJoining)
            assertFalse(coordinator.state.value.inCall)
            assertEquals(0, media.startMediaCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call connects media to every joined remote participant`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(
                callResult = groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100)),
                        participant("102", "Bob", "JOINED", mediaEndpoint("102", 52200))
                    )
                )
            ),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            assertEquals(listOf("101", "102"), media.startedPeers.map { it.userId })
            assertEquals("Group media connected to 2 members", coordinator.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call syncs actual bound endpoint when media binds fallback ports`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort().apply {
            actualLocalEndpoint = mediaEndpoint("100", 53000)
        }
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            val request = groupApi.mediaStateRequests.single()
            assertEquals(53000, request.endpoint?.audioPort)
            assertEquals(53002, request.endpoint?.videoPort)
            assertEquals("100", request.endpoint?.userId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `minimize active group call keeps media running and marks call minimized`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(
                callResult = groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                    )
                )
            ),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.minimizeCall()

            assertTrue(coordinator.state.value.inCall)
            assertTrue(coordinator.state.value.isMinimized)
            assertEquals(0, media.stopMediaCalls)
            assertEquals(listOf("101"), coordinator.state.value.mediaPeerUserIds)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `restore minimized group call keeps active media and returns full screen state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(
                callResult = groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                    )
                )
            ),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()
            coordinator.minimizeCall()

            coordinator.restoreCall()

            assertTrue(coordinator.state.value.inCall)
            assertFalse(coordinator.state.value.isMinimized)
            assertEquals(1, media.startMediaCalls)
            assertEquals(0, media.stopMediaCalls)
            assertEquals(listOf("101"), coordinator.state.value.mediaPeerUserIds)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `session update media startup failure keeps call alive and reports failure`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val initialSession = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "INVITED", null)
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(callResult = initialSession),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()
            media.startMediaFailure = UnsupportedOperationException("Cannot create AudioRecord")

            coordinator.applySessionUpdate(
                groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                    )
                )
            )
            advanceUntilIdle()

            assertTrue(coordinator.state.value.inCall)
            assertEquals(1, media.startMediaCalls)
            assertEquals(1, media.stopMediaCalls)
            assertEquals(emptyList<String>(), coordinator.state.value.mediaPeerUserIds)
            assertFalse(coordinator.state.value.videoStarting)
            assertFalse(coordinator.state.value.videoReady)
            assertFalse(coordinator.state.value.isRemoteVideoReady)
            assertEquals(
                "Group media failed: Cannot create AudioRecord",
                coordinator.state.value.status
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `duplicate session update updates peers without restarting media`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val initialSession = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "INVITED", null)
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(callResult = initialSession),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()
            val update = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )

            coordinator.applySessionUpdate(update)
            advanceUntilIdle()
            coordinator.applySessionUpdate(update)
            advanceUntilIdle()

            assertEquals(1, media.startMediaCalls)
            assertEquals(1, media.updatePeersCalls)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call non conflict failure keeps user out of call and reports failure`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000))
                )
            )
        )
        groupApi.createCallFailure = RuntimeException("HTTP 500 Server Error")
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            assertFalse(coordinator.state.value.inCall)
            assertEquals(0, media.startMediaCalls)
            assertEquals(
                "Start group call failed: HTTP 500 Server Error",
                coordinator.state.value.status
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invite missing participants only targets members who are no longer ringing or joined`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "DECLINED", null),
                participant("102", "Bob", "IGNORED", null),
                participant("103", "Carol", "LEFT", null),
                participant("104", "Dan", "DISCONNECTED", null),
                participant("105", "Eve", "MISSED", null),
                participant("106", "Frank", "FAILED", null),
                participant("107", "Gina", "INVITED", null),
                participant("108", "Hank", "RINGING", null),
                participant("109", "Ivy", "JOINED", mediaEndpoint("109", 52900))
            )
        )
        val groupApi = FakeAndroidGroupApi(callResult = session)
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.inviteMissingParticipants()
            advanceUntilIdle()

            assertEquals("call-1", groupApi.inviteRequests.single().first)
            assertEquals(
                listOf("101", "102", "103", "104", "105", "106"),
                groupApi.inviteRequests.single().second.userIds
            )
            assertEquals("再次邀请 6 位成员", coordinator.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invite participants sends selected user ids to group call api`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val groupApi = FakeAndroidGroupApi(callResult = session)
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.inviteParticipants(listOf("102", "103"))
            advanceUntilIdle()

            assertEquals("call-1", groupApi.inviteRequests.single().first)
            assertEquals(listOf("102", "103"), groupApi.inviteRequests.single().second.userIds)
            assertEquals("邀请 2 位成员", coordinator.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invite missing participants skips api call when nobody can be re-invited`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "INVITED", null),
                participant("102", "Bob", "RINGING", null),
                participant("103", "Carol", "JOINED", mediaEndpoint("103", 52300))
            )
        )
        val groupApi = FakeAndroidGroupApi(callResult = session)
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.inviteMissingParticipants()
            advanceUntilIdle()

            assertTrue(groupApi.inviteRequests.isEmpty())
            assertEquals("暂无可再次邀请的成员", coordinator.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invite missing participants requires current user to be joined`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "DECLINED", null)
            )
        )
        val groupApi = FakeAndroidGroupApi(callResult = session)
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.applyInvite(session)
            advanceUntilIdle()

            coordinator.inviteMissingParticipants()
            advanceUntilIdle()

            assertTrue(groupApi.inviteRequests.isEmpty())
            assertEquals("请先加入群视频通话", coordinator.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `start call conflict fetches active call and joins it`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val joinedCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val groupApi = FakeAndroidGroupApi(
            callResult = joinedCall,
            activeCallResult = activeCall,
            joinCallResult = joinedCall
        )
        groupApi.createCallFailure = RuntimeException("HTTP 409 Conflict")
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            assertEquals(listOf("group-1"), groupApi.activeCallRequests)
            assertEquals(1, groupApi.joinRequests.size)
            assertTrue(coordinator.state.value.inCall)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `camera off keeps group video receive state and does not stop video media`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("101"))
            advanceUntilIdle()

            coordinator.toggleCamera()
            advanceUntilIdle()

            assertEquals(listOf(false), media.cameraEnabledChanges)
            assertEquals(UpdateGroupCallMediaStateRequest(micEnabled = true, cameraEnabled = false), groupApi.mediaStateRequests.last())
            assertEquals(0, media.stopVideoMediaCalls)
            assertEquals(setOf("101"), coordinator.state.value.remoteVideoReadyUserIds)
            assertTrue(coordinator.state.value.isRemoteVideoReady)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `switch camera delegates to group media when local camera is enabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.switchCamera()

            assertEquals(1, media.switchCameraCalls)
            assertEquals(true, coordinator.state.value.cameraEnabled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `switch camera does not delegate before joining a group call`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(callResult = groupCallSession(participants = emptyList())),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.switchCamera()

            assertEquals(0, media.switchCameraCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `switch camera does not delegate when local camera is disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()
            coordinator.toggleCamera()
            advanceUntilIdle()

            coordinator.switchCamera()

            assertEquals(0, media.switchCameraCalls)
            assertFalse(coordinator.state.value.cameraEnabled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `switch camera failure writes clear status`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort().apply {
            switchCameraFailure = IllegalStateException("camera switch denied")
        }
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.switchCamera()

            assertEquals(1, media.switchCameraCalls)
            assertEquals("Switch group camera failed: camera switch denied", coordinator.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `toggle mic publishes group call media state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.toggleMic()
            advanceUntilIdle()

            assertEquals(UpdateGroupCallMediaStateRequest(micEnabled = false, cameraEnabled = true), groupApi.mediaStateRequests.last())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `remote media state update is reflected in current session`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.applySessionUpdate(
                groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100)).copy(
                            micEnabled = false,
                            cameraEnabled = false
                        )
                    )
                )
            )
            advanceUntilIdle()

            val remote = coordinator.state.value.session?.participants?.first { it.userId == "101" }
            assertFalse(remote?.micEnabled ?: true)
            assertFalse(remote?.cameraEnabled ?: true)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `session update removes departed remote from video ready state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100)),
                    participant("102", "Bob", "JOINED", mediaEndpoint("102", 52200))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()
            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("101"))
            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("102"))
            advanceUntilIdle()

            coordinator.applySessionUpdate(
                groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100)),
                        participant("102", "Bob", "LEFT", mediaEndpoint("102", 52200))
                    )
                )
            )
            advanceUntilIdle()

            assertEquals(listOf("101"), coordinator.state.value.mediaPeerUserIds)
            assertEquals(setOf("101"), coordinator.state.value.remoteVideoReadyUserIds)
            assertTrue(coordinator.state.value.isRemoteVideoReady)

            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("102"))
            advanceUntilIdle()

            assertEquals(setOf("101"), coordinator.state.value.remoteVideoReadyUserIds)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `late remote frame event after leaving call does not restore video ready state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("101"))
            advanceUntilIdle()

            coordinator.leaveCall()
            advanceUntilIdle()
            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("101"))
            advanceUntilIdle()

            assertFalse(coordinator.state.value.inCall)
            assertFalse(coordinator.state.value.isRemoteVideoReady)
            assertEquals(emptySet<String>(), coordinator.state.value.remoteVideoReadyUserIds)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `refresh active call then join connects media for a late joining member`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100)),
                participant("102", "Bob", "INVITED", null)
            )
        )
        val joinedCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100)),
                participant("102", "Bob", "INVITED", null)
            )
        )
        val groupApi = FakeAndroidGroupApi(
            callResult = joinedCall,
            activeCallResult = activeCall,
            joinCallResult = joinedCall
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.refreshActiveCall("group-1")
            advanceUntilIdle()
            assertTrue(coordinator.state.value.inviteVisible)

            coordinator.joinCall()
            advanceUntilIdle()

            assertEquals(1, groupApi.joinRequests.size)
            assertEquals("100", groupApi.joinRequests.single().endpoint.userId)
            assertTrue(coordinator.state.value.inCall)
            assertFalse(coordinator.state.value.inviteVisible)
            assertEquals(listOf("101"), media.startedPeers.map { it.userId })
            assertEquals("Group media connected to 1 member", coordinator.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `join call failure keeps invite visible and reports failure`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val groupApi = FakeAndroidGroupApi(
            callResult = activeCall,
            activeCallResult = activeCall,
            joinCallResult = activeCall
        )
        groupApi.joinCallFailure = RuntimeException("HTTP 409 Conflict")
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.refreshActiveCall("group-1")
            advanceUntilIdle()

            coordinator.joinCall()
            advanceUntilIdle()

            assertFalse(coordinator.state.value.inCall)
            assertTrue(coordinator.state.value.inviteVisible)
            assertEquals(0, media.startMediaCalls)
            assertEquals(
                "Join group call failed: HTTP 409 Conflict",
                coordinator.state.value.status
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `reject failure during join request clears joining state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val joinCallGate = CompletableDeferred<Unit>()
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val groupApi = FakeAndroidGroupApi(
            callResult = activeCall,
            activeCallResult = activeCall,
            joinCallGate = joinCallGate
        )
        groupApi.rejectCallFailure = RuntimeException("reject unavailable")
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.refreshActiveCall("group-1")
            advanceUntilIdle()

            val joinJob = scope.launch { coordinator.joinCall() }
            advanceUntilIdle()
            assertEquals(GroupCallProductState.JOINING, coordinator.state.value.productState)

            val rejectResult = runCatching { coordinator.rejectCall() }
            advanceUntilIdle()

            assertTrue(rejectResult.isSuccess)
            assertFalse(coordinator.state.value.isJoining)
            assertEquals(GroupCallProductState.INCOMING_INVITE, coordinator.state.value.productState)
            joinJob.cancel()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `leave failure during join request clears joining state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val joinCallGate = CompletableDeferred<Unit>()
        val activeCall = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val groupApi = FakeAndroidGroupApi(
            callResult = activeCall,
            activeCallResult = activeCall,
            joinCallGate = joinCallGate
        )
        groupApi.leaveCallFailure = RuntimeException("leave unavailable")
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.refreshActiveCall("group-1")
            advanceUntilIdle()

            val joinJob = scope.launch { coordinator.joinCall() }
            advanceUntilIdle()
            assertEquals(GroupCallProductState.JOINING, coordinator.state.value.productState)

            val leaveResult = runCatching { coordinator.leaveCall() }
            advanceUntilIdle()

            assertTrue(leaveResult.isSuccess)
            assertFalse(coordinator.state.value.isJoining)
            assertEquals(GroupCallProductState.INCOMING_INVITE, coordinator.state.value.productState)
            joinJob.cancel()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `incoming invite can be ignored through group call api`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(participant("100", "Me", "IGNORED", null))
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.applyInvite(
                groupCallSession(
                    participants = listOf(participant("100", "Me", "INVITED", null))
                )
            )

            assertTrue(coordinator.state.value.inviteVisible)
            coordinator.ignoreInvite()
            advanceUntilIdle()

            assertEquals(listOf("call-1"), groupApi.ignoreRequests)
            assertFalse(coordinator.state.value.inviteVisible)
            assertEquals("Invitation ignored", coordinator.state.value.status)
            assertEquals("IGNORED", coordinator.state.value.session?.participants?.first()?.state)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `ignored invite stays joinable and stale replay does not reopen modal`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val ignoredSession = groupCallSession(
            participants = listOf(
                participant("100", "Me", "IGNORED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val groupApi = FakeAndroidGroupApi(callResult = ignoredSession)
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            val invite = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "INVITED", null),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
            coordinator.applyInvite(invite)

            assertTrue(coordinator.state.value.inviteVisible)
            assertEquals(GroupCallProductState.INCOMING_INVITE, coordinator.state.value.productState)

            coordinator.ignoreInvite()
            advanceUntilIdle()

            assertEquals(listOf("call-1"), groupApi.ignoreRequests)
            assertFalse(coordinator.state.value.inviteVisible)
            assertEquals(GroupCallProductState.JOINABLE_FROM_CHAT, coordinator.state.value.productState)

            coordinator.applyInvite(invite)
            advanceUntilIdle()

            assertFalse(coordinator.state.value.inviteVisible)
            assertEquals(
                GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE,
                coordinator.state.value.productState
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `room ui state exposes incoming invite that can be joined from chat`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val session = groupCallSession(
            participants = listOf(
                participant("100", "Me", "INVITED", null),
                participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(callResult = session),
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.applyInvite(session)
            advanceUntilIdle()

            val roomUiState = coordinator.state.value.roomUiState

            assertEquals(GroupCallProductState.INCOMING_INVITE, roomUiState.productState)
            assertTrue(roomUiState.isCurrentUserInvited)
            assertFalse(roomUiState.isCurrentUserJoined)
            assertTrue(roomUiState.canJoinFromChat)
            assertFalse(roomUiState.canRestore)
            assertEquals("call-1", roomUiState.callId)
            assertEquals(
                GroupCallParticipantTileState.INVITED,
                roomUiState.participants.single { it.userId == "100" }.tileState
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `room ui state exposes minimized in call that can be restored`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(
                callResult = groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                    )
                )
            ),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("101"))
            advanceUntilIdle()

            coordinator.minimizeCall()

            val roomUiState = coordinator.state.value.roomUiState

            assertEquals(GroupCallProductState.MINIMIZED, roomUiState.productState)
            assertTrue(roomUiState.isCurrentUserJoined)
            assertFalse(roomUiState.isCurrentUserInvited)
            assertTrue(roomUiState.canRestore)
            assertTrue(roomUiState.isMinimized)
            assertFalse(roomUiState.canJoinFromChat)
            assertEquals(
                GroupCallParticipantTileState.VIDEO_READY,
                roomUiState.participants.single { it.userId == "101" }.tileState
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `room ui state maps media failure to degraded product state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val initialSession = groupCallSession(
            participants = listOf(
                participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                participant("101", "Alice", "INVITED", null)
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = FakeAndroidGroupApi(callResult = initialSession),
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()
            media.startMediaFailure = UnsupportedOperationException("Cannot create AudioRecord")

            coordinator.applySessionUpdate(
                groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                    )
                )
            )
            advanceUntilIdle()

            val roomUiState = coordinator.state.value.roomUiState

            assertEquals(GroupCallProductState.DEGRADED, roomUiState.productState)
            assertTrue(roomUiState.isCurrentUserJoined)
            assertTrue(roomUiState.canRestore)
            assertEquals(GroupCallProductState.DEGRADED, coordinator.state.value.productState)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `audio media failure degrades call without clearing ready video`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("101"))
            advanceUntilIdle()

            media.emit(GroupVideoSessionEvent.Failed(null, VideoFailureStage.AUDIO, "Cannot create AudioRecord"))
            advanceUntilIdle()

            assertTrue(coordinator.state.value.videoReady)
            assertTrue(coordinator.state.value.isRemoteVideoReady)
            assertEquals(setOf("101"), coordinator.state.value.remoteVideoReadyUserIds)
            assertTrue(coordinator.state.value.status.contains("Group audio failed"))
            assertEquals(GroupCallProductState.DEGRADED, coordinator.state.value.productState)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `incoming invite reports ringing once`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(participant("100", "Me", "RINGING", null))
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            val invite = groupCallSession(
                participants = listOf(participant("100", "Me", "INVITED", null))
            )
            coordinator.applyInvite(invite)
            advanceUntilIdle()
            coordinator.applyInvite(invite)
            advanceUntilIdle()

            assertEquals(listOf("call-1"), groupApi.ringingRequests)
            assertTrue(coordinator.state.value.inviteVisible)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `incoming invite can be rejected through group call api`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(participant("100", "Me", "REJECTED", null))
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = FakeAndroidGroupCallMediaPort(),
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.applyInvite(
                groupCallSession(
                    participants = listOf(participant("100", "Me", "INVITED", null))
                )
            )
            assertTrue(coordinator.state.value.inviteVisible)

            coordinator.rejectCall()
            advanceUntilIdle()

            assertEquals(listOf("call-1"), groupApi.rejectRequests)
            assertFalse(coordinator.state.value.inviteVisible)
            assertFalse(coordinator.state.value.inCall)
            assertEquals("Rejected group call", coordinator.state.value.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `session update stops media when current user is no longer joined`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            advanceUntilIdle()

            coordinator.applySessionUpdate(
                groupCallSession(
                    participants = listOf(
                        participant("100", "Me", "LEFT", mediaEndpoint("100", 52000)),
                        participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                    )
                )
            )
            advanceUntilIdle()

            assertFalse(coordinator.state.value.inCall)
            assertEquals(1, media.stopMediaCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `leave call stops media and clears video state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val media = FakeAndroidGroupCallMediaPort()
        val groupApi = FakeAndroidGroupApi(
            callResult = groupCallSession(
                participants = listOf(
                    participant("100", "Me", "JOINED", mediaEndpoint("100", 52000)),
                    participant("101", "Alice", "JOINED", mediaEndpoint("101", 52100))
                )
            )
        )
        val coordinator = GroupCallCoordinator(
            sessionStore = FakeGroupCallSessionStore(),
            groupApi = groupApi,
            mediaPort = media,
            scope = scope,
            ioDispatcher = dispatcher
        )
        try {
            coordinator.startCall("group-1")
            media.emit(GroupVideoSessionEvent.FirstRemoteFrameReceived("101"))
            advanceUntilIdle()

            coordinator.leaveCall()
            advanceUntilIdle()

            assertFalse(coordinator.state.value.inCall)
            assertEquals(1, media.stopMediaCalls)
            assertFalse(coordinator.state.value.videoStarting)
            assertFalse(coordinator.state.value.videoReady)
            assertFalse(coordinator.state.value.isRemoteVideoReady)
            assertEquals(emptyList<String>(), coordinator.state.value.mediaPeerUserIds)
            assertEquals(emptySet<String>(), coordinator.state.value.remoteVideoReadyUserIds)
        } finally {
            scope.cancel()
        }
    }
}

private class FakeGroupCallSessionStore : GroupCallSessionStorePort {
    override val cached: SessionSnapshot = SessionSnapshot(
        sipUserId = "100",
        accessToken = "token",
        refreshToken = "refresh",
        displayName = "Me",
        avatarUrl = null,
        serverHost = "127.0.0.1",
        wsUrl = "ws://127.0.0.1",
        lastSyncSeq = 0L
    )
}

private class FakeAndroidGroupCallMediaPort : AndroidGroupCallMediaPort {
    private val events = MutableSharedFlow<GroupVideoSessionEvent>(replay = 1, extraBufferCapacity = 16)

    var localEndpoint: MediaEndpointDto? = null
    var actualLocalEndpoint: MediaEndpointDto? = null
    var startedPeers: List<AndroidGroupMediaPeer> = emptyList()
    var startedLiveKit: LiveKitJoinInfoDto? = null
    var startMediaCalls = 0
    var updatePeersCalls = 0
    var stopMediaCalls = 0
    var stopVideoMediaCalls = 0
    var switchCameraCalls = 0
    var startMediaFailure: RuntimeException? = null
    var switchCameraFailure: RuntimeException? = null
    val cameraEnabledChanges = mutableListOf<Boolean>()

    override val isMuted: Boolean = false
    override val videoEvents: Flow<GroupVideoSessionEvent> = events

    override fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<AndroidGroupMediaPeer>,
        liveKit: LiveKitJoinInfoDto?
    ): MediaEndpointDto {
        startMediaCalls += 1
        startMediaFailure?.let { throw it }
        this.localEndpoint = localEndpoint
        startedPeers = peers
        startedLiveKit = liveKit
        return actualLocalEndpoint ?: localEndpoint
    }

    override fun updatePeers(peers: List<AndroidGroupMediaPeer>, liveKit: LiveKitJoinInfoDto?): MediaEndpointDto? {
        updatePeersCalls += 1
        startedPeers = peers
        startedLiveKit = liveKit
        return actualLocalEndpoint ?: localEndpoint
    }

    override fun attachPreviewSurface(previewSurface: Surface) = Unit
    override fun attachRemoteSurface(userId: String, surface: Surface) = Unit
    override fun detachRemoteSurface(userId: String) = Unit
    override fun stopMedia() {
        stopMediaCalls += 1
    }

    override fun stopVideoMedia() {
        stopVideoMediaCalls += 1
    }

    override fun setCameraEnabled(enabled: Boolean) {
        cameraEnabledChanges += enabled
    }

    override fun switchCamera() {
        switchCameraCalls += 1
        switchCameraFailure?.let { throw it }
    }

    private var muted: Boolean = false

    override fun toggleMute(): Boolean {
        muted = !muted
        return muted
    }

    fun emit(event: GroupVideoSessionEvent) {
        events.tryEmit(event)
    }
}

private class FakeAndroidGroupApi(
    private val callResult: GroupCallSessionDto,
    private val activeCallResult: GroupCallSessionDto = callResult,
    private val joinCallResult: GroupCallSessionDto = callResult,
    private val leaveCallResult: GroupCallSessionDto = callResult,
    private val createCallGate: CompletableDeferred<Unit>? = null,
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
    var activeCallFailure: RuntimeException? = null
    var joinCallFailure: RuntimeException? = null
    var rejectCallFailure: RuntimeException? = null
    var leaveCallFailure: RuntimeException? = null

    override suspend fun createGroup(request: CreateGroupRequest): GroupDto = error("unused")
    override suspend fun getGroups(): List<GroupDto> = emptyList()
    override suspend fun getGroup(groupId: String): GroupDto = error("unused")
    override suspend fun sendText(groupId: String, request: SendGroupTextMessageRequest): MessageDto = error("unused")
    override suspend fun sendFile(groupId: String, request: SendGroupFileMessageRequest): MessageDto = error("unused")
    override suspend fun createCall(groupId: String, request: CreateGroupCallRequest): GroupCallSessionDto {
        createCallGate?.await()
        createCallFailure?.let { throw it }
        createRequests += groupId to request
        return callResult
    }
    override suspend fun activeCall(groupId: String): GroupCallSessionDto {
        activeCallFailure?.let { throw it }
        activeCallRequests += groupId
        return activeCallResult
    }
    override suspend fun joinCall(callId: String, request: JoinGroupCallRequest): GroupCallSessionDto {
        joinCallGate?.await()
        joinCallFailure?.let { throw it }
        joinRequests += request
        return joinCallResult
    }
    override suspend fun rejectCall(callId: String): GroupCallSessionDto {
        rejectCallFailure?.let { throw it }
        rejectRequests += callId
        return callResult
    }
    override suspend fun ringingCall(callId: String): GroupCallSessionDto {
        ringingRequests += callId
        return callResult
    }
    override suspend fun inviteParticipants(
        callId: String,
        request: InviteGroupCallParticipantsRequest
    ): GroupCallSessionDto {
        inviteRequests += callId to request
        return callResult.copy(
            participants = callResult.participants.map { participant ->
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
        return callResult
    }
    override suspend fun leaveCall(callId: String): GroupCallSessionDto {
        leaveCallFailure?.let { throw it }
        return leaveCallResult
    }
    override suspend fun endCall(callId: String): GroupCallSessionDto = callResult
    override suspend fun updateMediaState(
        callId: String,
        request: UpdateGroupCallMediaStateRequest
    ): GroupCallSessionDto {
        mediaStateRequests += request
        return callResult.copy(
            participants = callResult.participants.map { participant ->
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
    participants: List<GroupCallParticipantDto>,
    liveKit: LiveKitJoinInfoDto? = null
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
        expiresAt = 60_000L,
        liveKit = liveKit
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
