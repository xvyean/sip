package com.example.sip0.ui

import com.example.sip0.domain.model.MessageStatus
import com.example.sip0.messaging.contract.GroupCallParticipantTileState
import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.groupCallMemberStateSummary
import com.example.sip0.messaging.contract.groupCallParticipantTileState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun avatarInitial(name: String): String {
    return name.trim().take(1).uppercase().ifBlank { "?" }
}

fun messageStatusLabel(status: MessageStatus): String {
    return when (status) {
        MessageStatus.PENDING -> "发送中"
        MessageStatus.UPLOADING -> "上传中"
        MessageStatus.SENT -> "已发送"
        MessageStatus.DELIVERED -> "已送达"
        MessageStatus.READ -> "已读"
        MessageStatus.FAILED -> "失败"
    }
}

fun shortMessageTime(epochMillis: Long, zoneId: String = ZoneId.systemDefault().id): String {
    if (epochMillis <= 0L) return ""
    val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of(zoneId))
    return formatter.format(Instant.ofEpochMilli(epochMillis))
}

enum class PipCorner {
    TopStart,
    TopEnd,
    BottomStart,
    BottomEnd
}

data class PipSafeArea(
    val start: Int,
    val top: Int,
    val end: Int,
    val bottom: Int
)

data class PipPoint(
    val x: Int,
    val y: Int
)

fun pipOffsetForCorner(
    corner: PipCorner,
    containerWidth: Int,
    containerHeight: Int,
    pipWidth: Int,
    pipHeight: Int,
    safeArea: PipSafeArea
): PipPoint {
    val minX = safeArea.start.coerceAtLeast(0)
    val minY = safeArea.top.coerceAtLeast(0)
    val maxX = (containerWidth - safeArea.end - pipWidth).coerceAtLeast(minX)
    val maxY = (containerHeight - safeArea.bottom - pipHeight).coerceAtLeast(minY)
    return when (corner) {
        PipCorner.TopStart -> PipPoint(minX, minY)
        PipCorner.TopEnd -> PipPoint(maxX, minY)
        PipCorner.BottomStart -> PipPoint(minX, maxY)
        PipCorner.BottomEnd -> PipPoint(maxX, maxY)
    }
}

fun nearestPipCorner(
    draggedX: Int,
    draggedY: Int,
    containerWidth: Int,
    containerHeight: Int,
    pipWidth: Int,
    pipHeight: Int,
    safeArea: PipSafeArea
): PipCorner {
    val candidates = PipCorner.entries.associateWith {
        pipOffsetForCorner(it, containerWidth, containerHeight, pipWidth, pipHeight, safeArea)
    }
    val draggedCenterX = draggedX + pipWidth / 2
    val draggedCenterY = draggedY + pipHeight / 2
    return candidates.minBy { (_, point) ->
        val centerX = point.x + pipWidth / 2
        val centerY = point.y + pipHeight / 2
        val dx = draggedCenterX - centerX
        val dy = draggedCenterY - centerY
        dx * dx + dy * dy
    }.key
}

fun callStatusLabel(status: String): String {
    return when {
        status.equals("Not logged in", ignoreCase = true) -> "未登录"
        status.equals("Logging in", ignoreCase = true) -> "正在登录"
        status.equals("SIP registered", ignoreCase = true) -> "SIP 已注册"
        status.startsWith("Registration failed:", ignoreCase = true) -> "注册失败：${status.substringAfter(':').trim()}"
        status.equals("SIP registration timed out", ignoreCase = true) -> "SIP 注册超时"
        status.equals("SIP ready", ignoreCase = true) -> "SIP 已就绪"
        status.equals("Logged in", ignoreCase = true) -> "已登录"
        status.equals("Logged out", ignoreCase = true) -> "已退出登录"
        status.startsWith("SIP ready, messaging unavailable:", ignoreCase = true) ->
            "SIP 已就绪，消息服务不可用：${status.substringAfter(':').trim()}"
        status.equals("Incoming video call", ignoreCase = true) -> "收到视频来电"
        status.equals("Incoming call", ignoreCase = true) -> "收到语音来电"
        status.equals("Remote ringing", ignoreCase = true) -> "对方振铃中"
        status.equals("Starting video", ignoreCase = true) -> "正在连接"
        status.equals("In call", ignoreCase = true) -> "通话中"
        status.equals("Starting video call", ignoreCase = true) -> "正在发起视频通话"
        status.equals("Calling", ignoreCase = true) -> "正在呼叫"
        status.equals("Video failed", ignoreCase = true) -> "视频失败"
        status.equals("Video call active", ignoreCase = true) -> "视频通话中"
        status.startsWith("Call failed:", ignoreCase = true) -> "通话失败：${status.substringAfter(':').trim()}"
        status.equals("Call ended", ignoreCase = true) -> "通话已结束"
        status.equals("Call rejected", ignoreCase = true) -> "已拒绝来电"
        status.equals("Remote hangup", ignoreCase = true) -> "对方已挂断"
        status.equals("Connecting messaging", ignoreCase = true) -> "正在连接消息服务"
        status.equals("Unable to resolve local IPv4", ignoreCase = true) -> "无法解析本机 IPv4"
        status.equals("Missing local IP", ignoreCase = true) -> "缺少本机 IP"
        status.equals("Please log in to SIP first", ignoreCase = true) -> "请先完成 SIP 登录"
        status.startsWith("Switch camera failed:", ignoreCase = true) -> "切换摄像头失败：${status.substringAfter(':').trim()}"
        else -> status
    }
}

fun groupCallEntryTitle(inCall: Boolean): String {
    return groupCallEntryTitle(
        if (inCall) GroupCallProductState.IN_CALL else GroupCallProductState.JOINABLE_FROM_CHAT
    )
}

fun groupCallEntryTitle(productState: GroupCallProductState): String {
    return when (productState) {
        GroupCallProductState.INCOMING_INVITE -> "收到群视频邀请"
        GroupCallProductState.IN_CALL,
        GroupCallProductState.MINIMIZED -> "你已在群视频通话中"
        GroupCallProductState.DEGRADED -> "群视频通话连接异常"
        GroupCallProductState.ENDED -> "群视频通话已结束"
        GroupCallProductState.EXPIRED -> "群视频通话已过期"
        GroupCallProductState.FAILED -> "群视频通话异常"
        GroupCallProductState.NO_CALL -> "群视频通话"
        GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE,
        GroupCallProductState.JOINABLE_FROM_CHAT,
        GroupCallProductState.JOINING -> "群视频通话正在进行"
    }
}

fun groupCallEntryActionLabel(productState: GroupCallProductState): String {
    return when (productState) {
        GroupCallProductState.INCOMING_INVITE -> "接听"
        GroupCallProductState.IN_CALL,
        GroupCallProductState.MINIMIZED,
        GroupCallProductState.DEGRADED -> "查看"
        GroupCallProductState.JOINING -> "加入中"
        GroupCallProductState.NO_CALL,
        GroupCallProductState.ENDED,
        GroupCallProductState.EXPIRED,
        GroupCallProductState.FAILED -> "视频"
        GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE,
        GroupCallProductState.JOINABLE_FROM_CHAT -> "加入"
    }
}

fun groupCallEntrySubtitle(joinedCount: Int, participantCount: Int): String {
    val safeJoined = joinedCount.coerceAtLeast(0)
    val safeParticipantCount = participantCount.coerceAtLeast(safeJoined)
    return "$safeJoined 人已加入，$safeParticipantCount 人受邀"
}

fun groupCallEntrySubtitle(states: List<String>): String {
    val summary = groupCallMemberStateSummary(states)
    return groupCallEntrySubtitle(summary.joinedCount, summary.totalCount)
}

fun groupCallMemberSummary(states: List<String>): String {
    if (states.isEmpty()) return "暂无成员"
    val summary = groupCallMemberStateSummary(states)
    val counts = mapOf(
        "JOINED" to summary.joinedCount,
        "RINGING" to summary.ringingCount,
        "INVITED" to summary.invitedCount,
        "DECLINED" to summary.declinedCount,
        "IGNORED" to summary.ignoredCount,
        "LEFT" to summary.leftCount,
        "DISCONNECTED" to summary.disconnectedCount,
        "MISSED" to summary.missedCount,
        "FAILED" to summary.failedCount
    )
    val parts = listOfNotNull(
        counts["JOINED"]?.takeIf { it > 0 }?.let { "$it 人已加入" },
        counts["RINGING"]?.takeIf { it > 0 }?.let { "$it 人响铃" },
        counts["INVITED"]?.takeIf { it > 0 }?.let { "$it 人待加入" },
        counts["DECLINED"].orZero()
            .takeIf { it > 0 }
            ?.let { "$it 人已拒绝" },
        counts["IGNORED"]?.takeIf { it > 0 }?.let { "$it 人稍后" },
        counts["LEFT"]?.takeIf { it > 0 }?.let { "$it 人已离开" },
        counts["DISCONNECTED"]?.takeIf { it > 0 }?.let { "$it 人断线" },
        counts["MISSED"]?.takeIf { it > 0 }?.let { "$it 人未接听" },
        counts["FAILED"]?.takeIf { it > 0 }?.let { "$it 人加入失败" }
    )
    return parts.ifEmpty { listOf("${states.size} 人受邀") }.joinToString(" · ")
}

fun groupCallMissingInviteCount(states: List<String>): Int {
    return groupCallMemberStateSummary(states).reinvitableCount
}

fun groupParticipantStatusLabel(
    state: String,
    micEnabled: Boolean = true,
    cameraEnabled: Boolean = true
): String {
    val normalized = state.uppercase()
    val base = when (normalized) {
        "INVITED" -> "已邀请"
        "RINGING" -> "响铃中"
        "JOINED" -> "已加入"
        "DECLINED", "REJECTED" -> "已拒绝"
        "IGNORED" -> "稍后处理"
        "LEFT" -> "已离开"
        "DISCONNECTED" -> "连接中断"
        "MISSED" -> "未接听"
        "FAILED" -> "加入失败"
        else -> state
    }
    if (normalized != "JOINED") return base
    val mic = if (micEnabled) "麦克风开" else "已静音"
    val camera = if (cameraEnabled) "摄像头开" else "摄像头关"
    return "$base · $mic · $camera"
}

fun groupCallMemberRowLabel(
    displayName: String,
    state: String,
    micEnabled: Boolean = true,
    cameraEnabled: Boolean = true
): String {
    val safeName = displayName.ifBlank { "成员" }
    return "$safeName · ${groupParticipantStatusLabel(state, micEnabled, cameraEnabled)}"
}

fun groupCallParticipantTileLabel(
    displayName: String,
    state: String,
    cameraEnabled: Boolean = true,
    hasMediaPeer: Boolean = false,
    isRemoteVideoReady: Boolean = false
): String {
    val safeName = displayName.ifBlank { "成员" }
    return "$safeName · ${groupCallParticipantTileStateLabel(state, cameraEnabled, hasMediaPeer, isRemoteVideoReady)}"
}

fun groupCallParticipantTileStateLabel(
    state: String,
    cameraEnabled: Boolean = true,
    hasMediaPeer: Boolean = false,
    isRemoteVideoReady: Boolean = false
): String {
    return when (
        groupCallParticipantTileState(
            state = state,
            cameraEnabled = cameraEnabled,
            hasMediaPeer = hasMediaPeer,
            isRemoteVideoReady = isRemoteVideoReady
        )
    ) {
        GroupCallParticipantTileState.VIDEO_READY -> "视频已连接"
        GroupCallParticipantTileState.CAMERA_OFF -> "摄像头已关闭"
        GroupCallParticipantTileState.WAITING_VIDEO -> "正在等待视频画面"
        GroupCallParticipantTileState.INVITED -> "已邀请"
        GroupCallParticipantTileState.RINGING -> "响铃中"
        GroupCallParticipantTileState.DECLINED -> "已拒绝"
        GroupCallParticipantTileState.IGNORED -> "稍后处理"
        GroupCallParticipantTileState.LEFT -> "已离开"
        GroupCallParticipantTileState.DISCONNECTED -> "连接中断"
        GroupCallParticipantTileState.MISSED -> "未接听"
        GroupCallParticipantTileState.FAILED -> "加入失败"
        GroupCallParticipantTileState.UNKNOWN -> state
    }
}

private fun Int?.orZero(): Int = this ?: 0
