package com.example.sip0.desktop

import com.example.sip0.core.sip.SdpInfo
import java.awt.image.BufferedImage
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
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class DesktopCallControllerTest {

    @BeforeEach
    fun setUp() {
        desktopLocalIpv4Resolver = { _, _ -> "10.10.10.5" }
    }

    @AfterEach
    fun tearDown() {
        desktopLocalIpv4Resolver = ::resolveDesktopLocalIpv4
    }

    @Test
    fun `video call updates state to trying and uses video sdp`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val signaling = FakeDesktopSignalingPort()
        val media = FakeDesktopMediaPort()
        val monitor = DesktopMessageMonitor(clock = { 1_000L })
        val controller = DesktopCallController(scope, signaling, media, messageMonitor = monitor)
        try {
            controller.onUsernameChanged("101")
            controller.onPasswordChanged("101")
            controller.onServerIpChanged("127.0.0.1")
            controller.establishSipSession("101", "101", "127.0.0.1")

            controller.makeVideoCall()
            delay(50)

            val state = controller.state.value
            assertEquals("TRYING", state.callState)
            assertTrue(state.videoEnabled)
            assertTrue(state.videoStarting)
            assertTrue(signaling.startedLocalIp == "10.10.10.5")
            assertTrue(signaling.lastInviteSdp?.contains("c=IN IP4 10.10.10.5") == true)
            assertTrue(signaling.lastInviteSdp?.contains("m=video") == true)
            val record = monitor.snapshot.value.recentVideoCalls.single()
            assertEquals(DesktopVideoCallDirection.OUTGOING, record.direction)
            assertEquals("101", record.peerUserId)
            assertEquals(1_000L, record.requestedAt)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `incoming video call can be answered and starts media`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val signaling = FakeDesktopSignalingPort()
        val media = FakeDesktopMediaPort(
            autoEventsOnVideoStart = listOf(
                VideoSessionEvent.Starting,
                VideoSessionEvent.LocalCaptureStarted,
                VideoSessionEvent.FirstRemoteFrameReceived
            )
        )
        var now = 2_000L
        val monitor = DesktopMessageMonitor(clock = { now })
        val controller = DesktopCallController(scope, signaling, media, messageMonitor = monitor)
        try {
            controller.onUsernameChanged("101")
            controller.onPasswordChanged("101")
            controller.onServerIpChanged("127.0.0.1")
            controller.establishSipSession("101", "101", "127.0.0.1")

            signaling.listener?.onIncomingCall("call-1", "sip:100@test", "100", videoRemoteSdp())
            now = 3_000L
            controller.answerIncomingCall()
            delay(100)

            val state = controller.state.value
            assertTrue(media.audioStarted)
            assertTrue(media.videoStarted)
            assertTrue(signaling.lastAnswerSdp?.contains("c=IN IP4 10.10.10.5") == true)
            assertTrue(signaling.lastAnswerSdp?.contains("m=video") == true)
            assertEquals("ESTABLISHED", state.callState)
            assertTrue(state.videoReady)
            assertTrue(state.isLocalPreviewReady)
            assertTrue(state.isRemoteVideoReady)
            assertEquals("Video call active", state.status)
            val record = monitor.snapshot.value.recentVideoCalls.single()
            assertEquals("call-1", record.callId)
            assertEquals(DesktopVideoCallDirection.INCOMING, record.direction)
            assertEquals(2_000L, record.requestedAt)
            assertEquals(3_000L, record.answeredAt)
            assertEquals(3_000L, record.firstRemoteFrameAt)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `remote video stays not ready until first remote frame arrives`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val signaling = FakeDesktopSignalingPort()
        val media = FakeDesktopMediaPort(
            autoEventsOnVideoStart = listOf(
                VideoSessionEvent.Starting,
                VideoSessionEvent.LocalCaptureStarted
            )
        )
        val controller = DesktopCallController(scope, signaling, media, remoteVideoTimeoutMs = 5_000L)
        try {
            controller.onUsernameChanged("101")
            controller.onPasswordChanged("101")
            controller.onServerIpChanged("127.0.0.1")
            controller.establishSipSession("101", "101", "127.0.0.1")

            signaling.listener?.onIncomingCall("call-1", "sip:100@test", "100", videoRemoteSdp())
            controller.answerIncomingCall()
            delay(100)

            val beforeRemoteFrame = controller.state.value
            assertTrue(beforeRemoteFrame.videoReady)
            assertTrue(beforeRemoteFrame.isLocalPreviewReady)
            assertFalse(beforeRemoteFrame.isRemoteVideoReady)
            assertTrue(beforeRemoteFrame.videoStarting)

            media.emit(VideoSessionEvent.FirstRemoteFrameReceived)
            delay(50)

            val afterRemoteFrame = controller.state.value
            assertTrue(afterRemoteFrame.isRemoteVideoReady)
            assertFalse(afterRemoteFrame.videoStarting)
            assertEquals("Video call active", afterRemoteFrame.status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `video timeout surfaces failure when remote frame never arrives`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val signaling = FakeDesktopSignalingPort()
        val media = FakeDesktopMediaPort(
            autoEventsOnVideoStart = listOf(
                VideoSessionEvent.Starting,
                VideoSessionEvent.LocalCaptureStarted
            )
        )
        val controller = DesktopCallController(scope, signaling, media, remoteVideoTimeoutMs = 100L)
        try {
            controller.onUsernameChanged("101")
            controller.onPasswordChanged("101")
            controller.onServerIpChanged("127.0.0.1")
            controller.establishSipSession("101", "101", "127.0.0.1")

            signaling.listener?.onIncomingCall("call-1", "sip:100@test", "100", videoRemoteSdp())
            controller.answerIncomingCall()
            delay(250)

            val state = controller.state.value
            assertEquals("Video failed", state.status)
            assertFalse(state.videoStarting)
            assertFalse(state.isRemoteVideoReady)
            assertTrue(state.videoErrorMessage?.contains("Timeout") == true)
            assertTrue(state.isLocalPreviewReady)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `login fails when desktop local ipv4 cannot be resolved`() = runBlocking {
        desktopLocalIpv4Resolver = { _, _ -> null }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val signaling = FakeDesktopSignalingPort()
        val controller = DesktopCallController(scope, signaling, FakeDesktopMediaPort())
        try {
            val result = controller.establishSipSession("101", "101", "127.0.0.1")
            assertTrue(result.isFailure)
            assertEquals("Unable to resolve local IPv4 route", controller.state.value.status)
            assertEquals(null, signaling.startedLocalIp)
        } finally {
            scope.cancel()
        }
    }
}

private fun videoRemoteSdp(): SdpInfo {
    return SdpInfo(
        ip = "127.0.0.1",
        audioPort = 50000,
        codecs = listOf(SdpInfo.CodecInfo(0, "PCMU", 8000)),
        videoPort = 50002,
        videoCodecs = listOf(SdpInfo.CodecInfo(96, "H264", 90000))
    )
}

private class FakeDesktopSignalingPort : DesktopCallSignalingPort {
    override var listener: DesktopCallSignalingListener? = null
    var startedLocalIp: String? = null
    var startedLocalPort: Int? = null
    var lastInviteSdp: String? = null
    var lastAnswerSdp: String? = null

    override fun start(localIp: String, localSipPort: Int, serverIp: String, serverPort: Int) {
        startedLocalIp = localIp
        startedLocalPort = localSipPort
    }

    override fun register(username: String, password: String, timeoutSeconds: Long): Boolean = true

    override fun invite(target: String, localSdp: String): String {
        lastInviteSdp = localSdp
        return "call-1"
    }

    override fun answer(callId: String, localSdp: String) {
        lastAnswerSdp = localSdp
    }

    override fun reject(callId: String) = Unit

    override fun hangup(callId: String) = Unit

    override fun stop() = Unit
}

private class FakeDesktopMediaPort(
    private val autoEventsOnVideoStart: List<VideoSessionEvent> = emptyList()
) : DesktopCallMediaPort {
    private val local = MutableStateFlow<BufferedImage?>(null)
    private val remote = MutableStateFlow<BufferedImage?>(null)
    private val events = MutableSharedFlow<VideoSessionEvent>(replay = 1, extraBufferCapacity = 16)

    var audioStarted = false
    var videoStarted = false

    override val isMuted: Boolean = false
    override val localPreview: StateFlow<BufferedImage?> = local
    override val remotePreview: StateFlow<BufferedImage?> = remote
    override val videoEvents: Flow<VideoSessionEvent> = events
    override val hasCamera: Boolean = true

    override fun prepareCall(callId: String, remoteUser: String, rtpPort: Int, enableVideo: Boolean): Int = rtpPort

    override fun startAudioMedia(remoteSdp: SdpInfo) {
        audioStarted = true
    }

    override fun startVideoMedia(remoteSdp: SdpInfo) {
        videoStarted = true
        autoEventsOnVideoStart.forEach { event ->
            when (event) {
                VideoSessionEvent.LocalCaptureStarted -> {
                    local.value = BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB)
                }

                VideoSessionEvent.FirstRemoteFrameReceived -> {
                    remote.value = BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB)
                }

                else -> Unit
            }
            events.tryEmit(event)
        }
    }

    override fun stopMedia() = Unit

    override fun stopVideoMedia() = Unit

    override fun toggleMute(): Boolean = false

    fun emit(event: VideoSessionEvent) {
        if (event == VideoSessionEvent.FirstRemoteFrameReceived) {
            remote.value = BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB)
        }
        events.tryEmit(event)
    }
}
