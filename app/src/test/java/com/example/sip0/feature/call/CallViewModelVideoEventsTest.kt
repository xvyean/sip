package com.example.sip0.feature.call

import android.app.Application
import android.view.Surface
import com.example.sip0.call.CallState
import com.example.sip0.call.CallType
import com.example.sip0.call.VideoSessionEvent
import com.example.sip0.domain.service.CallOverlayCoordinator
import com.example.sip0.sip.SdpInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CallViewModelVideoEventsTest {

    private val dispatcher: TestDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `local capture event does not mark remote video ready before first remote frame`() = runTest {
        val mediaPort = FakeCallMediaPort()
        val viewModel = createViewModel(mediaPort, remoteVideoTimeoutMs = 5_000L)
        setUiState(
            viewModel,
            viewModel.uiState.value.copy(
                callState = CallState.ESTABLISHED,
                callType = CallType.VIDEO,
                videoStarting = true
            )
        )
        advanceUntilIdle()

        mediaPort.emit(VideoSessionEvent.Starting)
        advanceUntilIdle()
        mediaPort.emit(VideoSessionEvent.LocalCaptureStarted)
        advanceUntilIdle()

        val beforeRemoteFrame = viewModel.uiState.value
        assertTrue(beforeRemoteFrame.videoReady)
        assertTrue(beforeRemoteFrame.isLocalPreviewReady)
        assertFalse(beforeRemoteFrame.isRemoteVideoReady)
        assertEquals("Starting video", beforeRemoteFrame.status)

        mediaPort.emit(VideoSessionEvent.FirstRemoteFrameReceived)
        advanceUntilIdle()

        val afterRemoteFrame = viewModel.uiState.value
        assertTrue(afterRemoteFrame.isRemoteVideoReady)
        assertFalse(afterRemoteFrame.videoStarting)
        assertEquals("Video call active", afterRemoteFrame.status)
    }

    @Test
    fun `video startup times out when remote frame never arrives`() = runTest {
        val mediaPort = FakeCallMediaPort()
        val viewModel = createViewModel(mediaPort, remoteVideoTimeoutMs = 100L)
        setUiState(
            viewModel,
            viewModel.uiState.value.copy(
                callState = CallState.ESTABLISHED,
                callType = CallType.VIDEO,
                videoStarting = true
            )
        )
        advanceUntilIdle()

        mediaPort.emit(VideoSessionEvent.Starting)
        mediaPort.emit(VideoSessionEvent.LocalCaptureStarted)
        advanceUntilIdle()

        advanceTimeBy(100L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("Video failed", state.status)
        assertFalse(state.videoStarting)
        assertFalse(state.isRemoteVideoReady)
        assertTrue(state.videoErrorMessage?.contains("Timeout") == true)
        assertTrue(state.isLocalPreviewReady)
    }

    @Test
    fun `local preview destroy does not stop active video media`() = runTest {
        val mediaPort = FakeCallMediaPort()
        val viewModel = createViewModel(mediaPort, remoteVideoTimeoutMs = 5_000L)
        setUiState(
            viewModel,
            viewModel.uiState.value.copy(
                callState = CallState.ESTABLISHED,
                callType = CallType.VIDEO,
                isLocalPreviewReady = true,
                videoReady = true
            )
        )
        advanceUntilIdle()

        viewModel.onLocalPreviewSurfaceDestroyed()
        advanceUntilIdle()

        assertEquals(0, mediaPort.stopVideoMediaCalls)
        assertFalse(viewModel.uiState.value.isLocalPreviewReady)
        assertTrue(viewModel.uiState.value.videoReady)
    }

    @Test
    fun `remote surface destroy stops video only after debounce`() = runTest {
        val mediaPort = FakeCallMediaPort()
        val viewModel = createViewModel(mediaPort, remoteVideoTimeoutMs = 5_000L)
        setUiState(
            viewModel,
            viewModel.uiState.value.copy(
                callState = CallState.ESTABLISHED,
                callType = CallType.VIDEO,
                videoStarting = false,
                videoReady = true,
                isRemoteVideoReady = true,
                canSwitchCamera = true
            )
        )
        advanceUntilIdle()

        viewModel.onRemoteSurfaceDestroyed()
        advanceTimeBy(299L)
        runCurrent()

        assertEquals(0, mediaPort.stopVideoMediaCalls)

        advanceTimeBy(1L)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(1, mediaPort.stopVideoMediaCalls)
        assertTrue(state.videoStarting)
        assertFalse(state.videoReady)
        assertFalse(state.isRemoteVideoReady)
        assertFalse(state.canSwitchCamera)
    }

    @Test
    fun `messaging host overrides SIP server only when provided`() {
        assertEquals(
            "10.29.101.10",
            CallUiState(
                serverIp = "10.29.92.2",
                messagingServerHost = "10.29.101.10"
            ).messagingHostOrSipServer()
        )
        assertEquals(
            "10.29.92.2",
            CallUiState(
                serverIp = "10.29.92.2",
                messagingServerHost = ""
            ).messagingHostOrSipServer()
        )
    }
}

private fun createViewModel(
    mediaPort: FakeCallMediaPort,
    remoteVideoTimeoutMs: Long,
    messagingSessionPort: MessagingSessionPort = FakeMessagingSessionPort(),
    signalingPort: CallSignalingPort = FakeCallSignalingPort()
): CallViewModel {
    return CallViewModel(
        application = Application(),
        messagingSessionPort = messagingSessionPort,
        overlayPort = OverlayPort(CallOverlayCoordinator()),
        signalingPort = signalingPort,
        mediaPort = mediaPort,
        audioRoutePort = FakeAudioRoutePort(),
        remoteVideoTimeoutMs = remoteVideoTimeoutMs
    )
}

private fun setUiState(viewModel: CallViewModel, value: CallUiState) {
    val field = CallViewModel::class.java.getDeclaredField("_uiState")
    field.isAccessible = true
    @Suppress("UNCHECKED_CAST")
    val stateFlow = field.get(viewModel) as MutableStateFlow<CallUiState>
    stateFlow.value = value
}

private class FakeCallMediaPort : CallMediaPort {
    private val events = MutableSharedFlow<VideoSessionEvent>(replay = 1, extraBufferCapacity = 16)
    var stopVideoMediaCalls: Int = 0
    var attachPreviewSurfaceCalls: Int = 0

    override val isMuted: Boolean = false
    override val videoEvents: Flow<VideoSessionEvent> = events

    override fun prepareCall(callId: String, remoteUser: String, rtpPort: Int, type: CallType): Int = rtpPort

    override fun startAudioMedia(remoteSdp: SdpInfo) = Unit

    override fun startVideoMedia(remoteSdp: SdpInfo, previewSurface: Surface?, remoteSurface: Surface) = Unit

    override fun attachPreviewSurface(previewSurface: Surface) {
        attachPreviewSurfaceCalls += 1
    }

    override fun stopMedia() = Unit

    override fun stopVideoMedia() {
        stopVideoMediaCalls += 1
    }

    override fun toggleMute(): Boolean = false

    override fun switchCamera() = Unit

    fun emit(event: VideoSessionEvent) {
        events.tryEmit(event)
    }
}

private class FakeCallSignalingPort : CallSignalingPort {
    override var listener: CallSignalingListener? = null
    var startedServerIp: String? = null

    override fun start(localIp: String, localSipPort: Int, serverIp: String, serverPort: Int) {
        startedServerIp = serverIp
    }

    override fun register(username: String, password: String, timeoutSeconds: Long): Boolean = true

    override fun invite(target: String, localSdp: String): String = "call-1"

    override fun answer(callId: String, localSdp: String) = Unit

    override fun reject(callId: String) = Unit

    override fun hangup(callId: String) = Unit

    override fun stop() = Unit
}

private class FakeMessagingSessionPort : MessagingSessionPort {
    var establishedServerHost: String? = null

    override suspend fun establishSession(sipUserId: String, password: String, serverHost: String) {
        establishedServerHost = serverHost
    }

    override suspend fun logout() = Unit
}

private class FakeAudioRoutePort : AudioRoutePort {
    override var isSpeakerOn: Boolean = false
}
