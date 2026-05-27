package com.example.sip0.feature.groupcall

import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.GroupCallRoomUiState

internal enum class GroupCallOverlayMode {
    HIDDEN,
    INVITE,
    FULLSCREEN,
    MINIMIZED
}

internal enum class GroupCallOverlayBackAction {
    NONE,
    DISMISS_INVITE,
    MINIMIZE_CALL
}

internal fun groupCallOverlayMode(roomUiState: GroupCallRoomUiState): GroupCallOverlayMode {
    return when (roomUiState.productState) {
        GroupCallProductState.INCOMING_INVITE -> GroupCallOverlayMode.INVITE
        GroupCallProductState.MINIMIZED -> GroupCallOverlayMode.MINIMIZED
        GroupCallProductState.JOINING,
        GroupCallProductState.IN_CALL,
        GroupCallProductState.DEGRADED -> GroupCallOverlayMode.FULLSCREEN
        GroupCallProductState.NO_CALL,
        GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE,
        GroupCallProductState.JOINABLE_FROM_CHAT,
        GroupCallProductState.ENDED,
        GroupCallProductState.EXPIRED,
        GroupCallProductState.FAILED -> GroupCallOverlayMode.HIDDEN
    }
}

internal fun groupCallOverlayMode(
    roomUiState: GroupCallRoomUiState,
    hasSession: Boolean
): GroupCallOverlayMode {
    val mode = groupCallOverlayMode(roomUiState)
    return when {
        mode == GroupCallOverlayMode.HIDDEN -> GroupCallOverlayMode.HIDDEN
        roomUiState.productState == GroupCallProductState.JOINING -> GroupCallOverlayMode.FULLSCREEN
        hasSession -> mode
        else -> GroupCallOverlayMode.HIDDEN
    }
}

internal fun groupCallOverlayMode(
    inviteVisible: Boolean,
    inCall: Boolean,
    isMinimized: Boolean
): GroupCallOverlayMode {
    return when {
        inviteVisible -> GroupCallOverlayMode.INVITE
        inCall && isMinimized -> GroupCallOverlayMode.MINIMIZED
        inCall -> GroupCallOverlayMode.FULLSCREEN
        else -> GroupCallOverlayMode.HIDDEN
    }
}

internal fun groupCallOverlayBackAction(mode: GroupCallOverlayMode): GroupCallOverlayBackAction {
    return groupCallOverlayBackAction(mode, canMinimize = true)
}

internal fun groupCallOverlayBackAction(
    mode: GroupCallOverlayMode,
    canMinimize: Boolean
): GroupCallOverlayBackAction {
    return when (mode) {
        GroupCallOverlayMode.INVITE -> GroupCallOverlayBackAction.DISMISS_INVITE
        GroupCallOverlayMode.FULLSCREEN -> if (canMinimize) {
            GroupCallOverlayBackAction.MINIMIZE_CALL
        } else {
            GroupCallOverlayBackAction.NONE
        }
        GroupCallOverlayMode.HIDDEN,
        GroupCallOverlayMode.MINIMIZED -> GroupCallOverlayBackAction.NONE
    }
}

internal fun groupCallSwitchCameraEnabled(
    inCall: Boolean,
    cameraEnabled: Boolean
): Boolean {
    return inCall && cameraEnabled
}

internal fun groupCallMinimizeControlEnabled(inCall: Boolean): Boolean {
    return inCall
}

internal fun groupCallLeaveControlVisible(
    mode: GroupCallOverlayMode,
    inCall: Boolean
): Boolean {
    return inCall && (mode == GroupCallOverlayMode.FULLSCREEN || mode == GroupCallOverlayMode.MINIMIZED)
}

internal fun groupCallRemoteGridColumns(remoteMemberCount: Int): Int {
    return if (remoteMemberCount <= 1) 1 else 2
}

internal fun groupCallRemoteGridShouldScroll(remoteMemberCount: Int): Boolean {
    return remoteMemberCount > 4
}

internal fun groupCallMemberStatusListShouldScroll(memberCount: Int): Boolean {
    return memberCount > 4
}
