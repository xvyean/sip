package com.example.sip0.feature.call

import android.content.Context
import android.media.AudioManager
import android.view.Surface
import com.example.sip0.call.CallManager
import com.example.sip0.call.CallType
import com.example.sip0.call.VideoSessionEvent
import com.example.sip0.domain.service.CallOverlayCoordinator
import com.example.sip0.domain.service.MessagingSessionManager
import com.example.sip0.sip.SdpInfo
import com.example.sip0.sip.SipClient
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.TimeUnit

private class ForwardingSipListener : SipClient.Listener {
    var delegate: CallSignalingListener? = null

    override fun onRegistered(username: String, contact: String) {
        delegate?.onRegistered(username, contact)
    }

    override fun onRegisterFailed(username: String, reason: String) {
        delegate?.onRegisterFailed(username, reason)
    }
}

interface CallSignalingListener {
    fun onRegistered(username: String, contact: String)
    fun onRegisterFailed(username: String, reason: String)
    fun onIncomingCall(callId: String, callerUri: String, callerDisplay: String, remoteSdp: SdpInfo?)
    fun onCallRinging(callId: String)
    fun onCallEstablished(callId: String, remoteSdp: SdpInfo?)
    fun onCallEnded(callId: String, reason: String)
    fun onCallFailed(callId: String, reason: String)
}

interface CallSignalingPort {
    var listener: CallSignalingListener?
    fun start(localIp: String, localSipPort: Int, serverIp: String, serverPort: Int)
    fun register(username: String, password: String, timeoutSeconds: Long = 16): Boolean
    fun invite(target: String, localSdp: String): String
    fun answer(callId: String, localSdp: String)
    fun reject(callId: String)
    fun hangup(callId: String)
    fun stop()
}

interface CallMediaPort {
    val isMuted: Boolean
    val videoEvents: Flow<VideoSessionEvent>
    fun prepareCall(callId: String, remoteUser: String, rtpPort: Int, type: CallType): Int
    fun startAudioMedia(remoteSdp: SdpInfo)
    fun startVideoMedia(remoteSdp: SdpInfo, previewSurface: Surface?, remoteSurface: Surface)
    fun attachPreviewSurface(previewSurface: Surface)
    fun stopMedia()
    fun stopVideoMedia()
    fun toggleMute(): Boolean
    fun switchCamera()
}

interface AudioRoutePort {
    var isSpeakerOn: Boolean
}

interface MessagingSessionPort {
    suspend fun establishSession(sipUserId: String, password: String, serverHost: String)
    suspend fun logout()
}

class AndroidSipSignalingAdapter : CallSignalingPort {
    private val registrationForwarder = ForwardingSipListener()
    private val sipClient: SipClient = SipClient(registrationForwarder)

    override var listener: CallSignalingListener? = null
        set(value) {
            field = value
            registrationForwarder.delegate = value
            sipClient.setCallListener(
                object : SipClient.CallListener {
                    override fun onIncomingCall(
                        callId: String,
                        callerUri: String,
                        callerDisplay: String,
                        remoteSdp: SdpInfo?
                    ) {
                        field?.onIncomingCall(callId, callerUri, callerDisplay, remoteSdp)
                    }

                    override fun onCallRinging(callId: String) {
                        field?.onCallRinging(callId)
                    }

                    override fun onCallEstablished(callId: String, remoteSdp: SdpInfo?) {
                        field?.onCallEstablished(callId, remoteSdp)
                    }

                    override fun onCallEnded(callId: String, reason: String) {
                        field?.onCallEnded(callId, reason)
                    }

                    override fun onCallFailed(callId: String, reason: String) {
                        field?.onCallFailed(callId, reason)
                    }
                }
            )
        }

    override fun start(localIp: String, localSipPort: Int, serverIp: String, serverPort: Int) {
        sipClient.start(localIp, localSipPort, serverIp, serverPort)
    }

    override fun register(username: String, password: String, timeoutSeconds: Long): Boolean {
        return sipClient.register(username, password).get(timeoutSeconds, TimeUnit.SECONDS)
    }

    override fun invite(target: String, localSdp: String): String = sipClient.invite(target, localSdp)

    override fun answer(callId: String, localSdp: String) {
        sipClient.answer(callId, localSdp)
    }

    override fun reject(callId: String) {
        sipClient.reject(callId)
    }

    override fun hangup(callId: String) {
        sipClient.hangup(callId)
    }

    override fun stop() {
        sipClient.stop()
    }
}

class AndroidCallMediaAdapter(
    context: Context,
    private val callManager: CallManager = CallManager()
) : CallMediaPort {
    private val appContext = context.applicationContext

    override val isMuted: Boolean
        get() = callManager.isMuted

    override val videoEvents: Flow<VideoSessionEvent>
        get() = callManager.videoEvents

    override fun prepareCall(callId: String, remoteUser: String, rtpPort: Int, type: CallType): Int {
        return callManager.prepareCall(callId, remoteUser, rtpPort, type)
    }

    override fun startAudioMedia(remoteSdp: SdpInfo) {
        callManager.startMedia(remoteSdp)
    }

    override fun startVideoMedia(remoteSdp: SdpInfo, previewSurface: Surface?, remoteSurface: Surface) {
        callManager.startVideoMedia(remoteSdp, appContext, previewSurface, remoteSurface)
    }

    override fun attachPreviewSurface(previewSurface: Surface) {
        callManager.attachPreviewSurface(previewSurface)
    }

    override fun stopMedia() {
        callManager.stopMedia()
    }

    override fun stopVideoMedia() {
        callManager.stopVideoMedia()
    }

    override fun toggleMute(): Boolean = callManager.toggleMute()

    override fun switchCamera() {
        callManager.switchCamera()
    }

    fun describeVideoStartupState(): String = callManager.describeVideoStartupState()
}

class AndroidAudioRoutePort(
    private val audioManager: AudioManager
) : AudioRoutePort {
    override var isSpeakerOn: Boolean
        get() = audioManager.isSpeakerphoneOn
        set(value) {
            audioManager.isSpeakerphoneOn = value
        }
}

class AppMessagingSessionPort(
    private val delegate: MessagingSessionManager
) : MessagingSessionPort {
    override suspend fun establishSession(sipUserId: String, password: String, serverHost: String) {
        delegate.establishSession(sipUserId, password, serverHost)
    }

    override suspend fun logout() {
        delegate.logout()
    }
}

class OverlayPort(
    private val coordinator: CallOverlayCoordinator
) {
    fun update(callState: com.example.sip0.call.CallState, remoteUser: String, isVideoCall: Boolean, hasIncomingCall: Boolean) {
        coordinator.update(callState, remoteUser, isVideoCall, hasIncomingCall)
    }
}
