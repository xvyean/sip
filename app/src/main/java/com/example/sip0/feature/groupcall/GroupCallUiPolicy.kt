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

/**
 * Chooses the number of columns and rows that best fill the available area for [count] video
 * tiles. The grid is balanced against the area orientation ([areaAspect] = width / height) so a
 * tall phone favours stacked tiles while a wide desktop window favours side-by-side tiles. The
 * winning layout maximises the displayed area of a [tileAspect] (16:9 by default) frame inside its
 * cell, which keeps tiles as large as possible and minimises cropping.
 *
 * Returns a `columns to rows` pair; `rows` is the number of rows needed to hold every tile, so the
 * last row may be partially filled and should be centred by the caller.
 */
internal fun groupCallVideoGridDimensions(
    count: Int,
    areaAspect: Float,
    tileAspect: Float = 16f / 9f
): Pair<Int, Int> {
    if (count <= 1) return 1 to 1
    val safeArea = if (areaAspect.isFinite() && areaAspect > 0f) areaAspect else 1f
    val preferMoreColumnsOnTie = safeArea >= 1f
    var bestColumns = 1
    var bestRows = count
    var bestArea = -1.0
    for (columns in 1..count) {
        val rows = (count + columns - 1) / columns
        val cellWidth = safeArea / columns
        val cellHeight = 1f / rows
        val cellAspect = cellWidth / cellHeight
        val usedWidth: Float
        val usedHeight: Float
        if (cellAspect > tileAspect) {
            usedHeight = cellHeight
            usedWidth = cellHeight * tileAspect
        } else {
            usedWidth = cellWidth
            usedHeight = cellWidth / tileAspect
        }
        val area = (usedWidth * usedHeight).toDouble()
        val better = when {
            area > bestArea + 1e-6 -> true
            area > bestArea - 1e-6 -> preferMoreColumnsOnTie
            else -> false
        }
        if (better) {
            bestArea = area
            bestColumns = columns
            bestRows = rows
        }
    }
    return bestColumns to bestRows
}

internal fun groupCallMemberStatusListShouldScroll(memberCount: Int): Boolean {
    return memberCount > 4
}
