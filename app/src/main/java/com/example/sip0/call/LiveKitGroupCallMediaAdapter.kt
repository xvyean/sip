package com.example.sip0.call

import android.util.Log
import android.view.Surface
import com.example.sip0.data.remote.dto.MediaEndpointDto
import com.example.sip0.messaging.contract.LiveKitJoinInfoDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge

interface LiveKitRoomConnector {
    fun connect(info: LiveKitJoinInfoDto)
    fun disconnect()
    fun setMicrophoneEnabled(enabled: Boolean)
    fun setCameraEnabled(enabled: Boolean)
}

class LoggingLiveKitRoomConnector : LiveKitRoomConnector {
    override fun connect(info: LiveKitJoinInfoDto) {
        Log.i("LiveKitRoomConnector", "Connect room=${info.roomName} identity=${info.participantIdentity}")
    }

    override fun disconnect() {
        Log.i("LiveKitRoomConnector", "Disconnect")
    }

    override fun setMicrophoneEnabled(enabled: Boolean) {
        Log.i("LiveKitRoomConnector", "Microphone enabled=$enabled")
    }

    override fun setCameraEnabled(enabled: Boolean) {
        Log.i("LiveKitRoomConnector", "Camera enabled=$enabled")
    }
}

class LiveKitGroupCallMediaAdapter(
    private val fallback: AndroidGroupCallMediaPort,
    private val connector: LiveKitRoomConnector = LoggingLiveKitRoomConnector()
) : AndroidGroupCallMediaPort {
    private val _videoEvents = MutableSharedFlow<GroupVideoSessionEvent>(
        replay = 1,
        extraBufferCapacity = 32
    )
    override val videoEvents: Flow<GroupVideoSessionEvent> = merge(_videoEvents, fallback.videoEvents)

    private var liveKitActive = false
    private var muted = false
    private var cameraEnabled = true

    override val isMuted: Boolean
        get() = if (liveKitActive) muted else fallback.isMuted

    override fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<AndroidGroupMediaPeer>,
        liveKit: LiveKitJoinInfoDto?
    ): MediaEndpointDto {
        if (liveKit?.joinToken.isNullOrBlank()) {
            liveKitActive = false
            return fallback.startMedia(localEndpoint, peers, liveKit)
        }
        liveKitActive = true
        connector.connect(liveKit!!)
        _videoEvents.tryEmit(GroupVideoSessionEvent.Starting)
        _videoEvents.tryEmit(GroupVideoSessionEvent.LocalCaptureStarted)
        return localEndpoint
    }

    override fun updatePeers(peers: List<AndroidGroupMediaPeer>, liveKit: LiveKitJoinInfoDto?): MediaEndpointDto? {
        return if (liveKitActive) null else fallback.updatePeers(peers, liveKit)
    }

    override fun attachPreviewSurface(previewSurface: Surface) {
        if (!liveKitActive) fallback.attachPreviewSurface(previewSurface)
    }

    override fun attachRemoteSurface(userId: String, surface: Surface) {
        if (!liveKitActive) fallback.attachRemoteSurface(userId, surface)
    }

    override fun detachRemoteSurface(userId: String) {
        if (!liveKitActive) fallback.detachRemoteSurface(userId)
    }

    override fun stopMedia() {
        if (liveKitActive) {
            connector.disconnect()
            liveKitActive = false
            _videoEvents.tryEmit(GroupVideoSessionEvent.Stopped)
        } else {
            fallback.stopMedia()
        }
    }

    override fun stopVideoMedia() {
        if (liveKitActive) {
            connector.setCameraEnabled(false)
        } else {
            fallback.stopVideoMedia()
        }
    }

    override fun setCameraEnabled(enabled: Boolean) {
        if (liveKitActive) {
            cameraEnabled = enabled
            connector.setCameraEnabled(enabled)
        } else {
            fallback.setCameraEnabled(enabled)
        }
    }

    override fun switchCamera() {
        if (!liveKitActive) fallback.switchCamera()
    }

    override fun toggleMute(): Boolean {
        return if (liveKitActive) {
            muted = !muted
            connector.setMicrophoneEnabled(!muted)
            muted
        } else {
            fallback.toggleMute()
        }
    }
}
