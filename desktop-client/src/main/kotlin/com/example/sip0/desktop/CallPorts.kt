package com.example.sip0.desktop

import com.example.sip0.core.sip.SdpInfo
import java.awt.image.BufferedImage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface DesktopCallSignalingListener {
    fun onRegistered(username: String, contact: String)
    fun onRegisterFailed(username: String, reason: String)
    fun onIncomingCall(callId: String, callerUri: String, callerDisplay: String, remoteSdp: SdpInfo?)
    fun onCallRinging(callId: String)
    fun onCallEstablished(callId: String, remoteSdp: SdpInfo?)
    fun onCallEnded(callId: String, reason: String)
    fun onCallFailed(callId: String, reason: String)
}

interface DesktopCallSignalingPort {
    var listener: DesktopCallSignalingListener?
    fun start(localIp: String, localSipPort: Int, serverIp: String, serverPort: Int)
    fun register(username: String, password: String, timeoutSeconds: Long = 16): Boolean
    fun invite(target: String, localSdp: String): String
    fun answer(callId: String, localSdp: String)
    fun reject(callId: String)
    fun hangup(callId: String)
    fun stop()
}

interface DesktopCallMediaPort {
    val isMuted: Boolean
    val localPreview: StateFlow<BufferedImage?>
    val remotePreview: StateFlow<BufferedImage?>
    val videoEvents: Flow<VideoSessionEvent>
    val hasCamera: Boolean
    fun prepareCall(callId: String, remoteUser: String, rtpPort: Int, enableVideo: Boolean): Int
    fun startAudioMedia(remoteSdp: SdpInfo)
    fun startVideoMedia(remoteSdp: SdpInfo)
    fun stopMedia()
    fun stopVideoMedia()
    fun toggleMute(): Boolean
}
