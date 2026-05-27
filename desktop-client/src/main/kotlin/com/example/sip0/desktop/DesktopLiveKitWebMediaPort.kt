package com.example.sip0.desktop

import com.example.sip0.messaging.contract.LiveKitJoinInfoDto
import com.example.sip0.messaging.contract.MediaEndpointDto
import java.awt.Desktop
import java.awt.image.BufferedImage
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge

internal fun liveKitWebCallUrl(info: LiveKitJoinInfoDto): String {
    val base = "https://meet.livekit.io/custom"
    return base + listOf(
        "liveKitUrl" to info.liveKitUrl,
        "token" to info.joinToken.orEmpty(),
        "roomName" to info.roomName,
        "identity" to info.participantIdentity
    ).joinToString(prefix = "?", separator = "&") { (key, value) ->
        "${encodeUrl(key)}=${encodeUrl(value)}"
    }
}

private fun encodeUrl(value: String): String {
    return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}

fun interface DesktopLiveKitLauncher {
    fun open(url: String)
}

class DesktopLiveKitWebMediaPort(
    private val fallback: DesktopGroupCallMediaPort,
    private val launcher: DesktopLiveKitLauncher = DesktopLiveKitLauncher { url ->
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().browse(URI(url))
        }
    }
) : DesktopGroupCallMediaPort {
    private val events = MutableSharedFlow<DesktopGroupVideoEvent>(replay = 1, extraBufferCapacity = 16)
    private val emptyLocalPreview = MutableStateFlow<BufferedImage?>(null)
    private val emptyRemotePreviews = MutableStateFlow<Map<String, BufferedImage?>>(emptyMap())
    private var liveKitActive = false
    private var muted = false
    private var cameraEnabled = true

    override val isMuted: Boolean
        get() = if (liveKitActive) muted else fallback.isMuted

    override val localPreview: StateFlow<BufferedImage?>
        get() = if (liveKitActive) emptyLocalPreview else fallback.localPreview

    override val remotePreviews: StateFlow<Map<String, BufferedImage?>>
        get() = if (liveKitActive) emptyRemotePreviews else fallback.remotePreviews

    override val videoEvents: Flow<DesktopGroupVideoEvent> = merge(events, fallback.videoEvents)

    override fun startMedia(
        localEndpoint: MediaEndpointDto,
        peers: List<DesktopGroupMediaPeer>,
        liveKit: LiveKitJoinInfoDto?
    ): MediaEndpointDto {
        if (liveKit?.joinToken.isNullOrBlank()) {
            liveKitActive = false
            return fallback.startMedia(localEndpoint, peers, liveKit)
        }
        liveKitActive = true
        launcher.open(liveKitWebCallUrl(liveKit!!))
        events.tryEmit(DesktopGroupVideoEvent.Starting(null))
        events.tryEmit(DesktopGroupVideoEvent.LocalCaptureStarted(null))
        return localEndpoint
    }

    override fun updatePeers(peers: List<DesktopGroupMediaPeer>, liveKit: LiveKitJoinInfoDto?): MediaEndpointDto? {
        return if (liveKitActive) null else fallback.updatePeers(peers, liveKit)
    }

    override fun stopMedia() {
        if (liveKitActive) {
            liveKitActive = false
            events.tryEmit(DesktopGroupVideoEvent.Stopped)
        } else {
            fallback.stopMedia()
        }
    }

    override fun stopVideoMedia() {
        if (liveKitActive) {
            events.tryEmit(DesktopGroupVideoEvent.Stopped)
        } else {
            fallback.stopVideoMedia()
        }
    }

    override fun setCameraEnabled(enabled: Boolean) {
        if (liveKitActive) {
            cameraEnabled = enabled
        } else {
            fallback.setCameraEnabled(enabled)
        }
    }

    override fun toggleMute(): Boolean {
        return if (liveKitActive) {
            muted = !muted
            muted
        } else {
            fallback.toggleMute()
        }
    }
}
