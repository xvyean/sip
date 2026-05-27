package com.example.sip0.call

import android.view.Surface
import com.example.sip0.data.remote.dto.MediaEndpointDto
import com.example.sip0.messaging.contract.LiveKitJoinInfoDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveKitGroupCallMediaAdapterTest {
    @Test
    fun `livekit media adapter connects room and maps mic camera toggles to connector`() {
        val connector = FakeLiveKitRoomConnector()
        val fallback = FakeFallbackMediaPort()
        val adapter = LiveKitGroupCallMediaAdapter(fallback, connector)
        val info = LiveKitJoinInfoDto(
            roomName = "group-call-call-1",
            participantIdentity = "100",
            liveKitUrl = "ws://127.0.0.1:7880",
            joinToken = "header.payload.signature"
        )

        adapter.startMedia(mediaEndpoint("100", 52000), emptyList(), info)
        val muted = adapter.toggleMute()
        adapter.setCameraEnabled(false)
        adapter.stopMedia()

        assertEquals(listOf(info), connector.connected)
        assertTrue(muted)
        assertEquals(listOf(false), connector.microphoneEnabledChanges)
        assertEquals(listOf(false), connector.cameraEnabledChanges)
        assertEquals(1, connector.disconnectCalls)
        assertEquals(0, fallback.startMediaCalls)
    }

    @Test
    fun `livekit media adapter falls back to rtp when join token is missing`() {
        val connector = FakeLiveKitRoomConnector()
        val fallback = FakeFallbackMediaPort()
        val adapter = LiveKitGroupCallMediaAdapter(fallback, connector)

        adapter.startMedia(mediaEndpoint("100", 52000), emptyList(), null)

        assertTrue(connector.connected.isEmpty())
        assertEquals(1, fallback.startMediaCalls)
    }
}

private class FakeLiveKitRoomConnector : LiveKitRoomConnector {
    val connected = mutableListOf<LiveKitJoinInfoDto>()
    val microphoneEnabledChanges = mutableListOf<Boolean>()
    val cameraEnabledChanges = mutableListOf<Boolean>()
    var disconnectCalls = 0

    override fun connect(info: LiveKitJoinInfoDto) {
        connected += info
    }

    override fun disconnect() {
        disconnectCalls += 1
    }

    override fun setMicrophoneEnabled(enabled: Boolean) {
        microphoneEnabledChanges += enabled
    }

    override fun setCameraEnabled(enabled: Boolean) {
        cameraEnabledChanges += enabled
    }
}

private class FakeFallbackMediaPort : AndroidGroupCallMediaPort {
    override val isMuted: Boolean = false
    override val videoEvents: Flow<GroupVideoSessionEvent> = MutableSharedFlow()
    var startMediaCalls = 0

    override fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<AndroidGroupMediaPeer>,
        liveKit: LiveKitJoinInfoDto?
    ): MediaEndpointDto {
        startMediaCalls += 1
        return localEndpoint
    }

    override fun updatePeers(peers: List<AndroidGroupMediaPeer>, liveKit: LiveKitJoinInfoDto?): MediaEndpointDto? = null
    override fun attachPreviewSurface(previewSurface: Surface) = Unit
    override fun attachRemoteSurface(userId: String, surface: Surface) = Unit
    override fun detachRemoteSurface(userId: String) = Unit
    override fun stopMedia() = Unit
    override fun stopVideoMedia() = Unit
    override fun setCameraEnabled(enabled: Boolean) = Unit
    override fun switchCamera() = Unit
    override fun toggleMute(): Boolean = false
}

private fun mediaEndpoint(userId: String, basePort: Int): MediaEndpointDto {
    return MediaEndpointDto(
        userId = userId,
        ip = "127.0.0.1",
        audioPort = basePort,
        videoPort = basePort + 2
    )
}
