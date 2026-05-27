package com.example.sip0.domain.service

import com.example.sip0.call.CallState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class CallOverlayState(
    val callState: CallState = CallState.IDLE,
    val remoteUser: String = "",
    val isVideoCall: Boolean = false,
    val hasIncomingCall: Boolean = false
) {
    val isBusy: Boolean
        get() = callState != CallState.IDLE
}

class CallOverlayCoordinator {
    private val _state = MutableStateFlow(CallOverlayState())
    val state: StateFlow<CallOverlayState> = _state

    fun update(
        callState: CallState,
        remoteUser: String,
        isVideoCall: Boolean,
        hasIncomingCall: Boolean
    ) {
        _state.value = CallOverlayState(
            callState = callState,
            remoteUser = remoteUser,
            isVideoCall = isVideoCall,
            hasIncomingCall = hasIncomingCall
        )
    }

    fun reset() {
        _state.value = CallOverlayState()
    }
}
