package com.example.sip0.desktop

import com.example.sip0.messaging.contract.GroupCallProductState
import com.example.sip0.messaging.contract.GroupCallParticipantTileState
import com.example.sip0.messaging.contract.groupCallMemberStateSummary
import com.example.sip0.messaging.contract.groupCallParticipantTileState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun desktopAvatarInitial(name: String): String {
    return name.trim().take(1).uppercase().ifBlank { "?" }
}

fun desktopMessageStatusLabel(status: String): String {
    return when (status.uppercase()) {
        "PENDING" -> "发送中"
        "UPLOADING" -> "上传中"
        "SENT" -> "已发送"
        "DELIVERED" -> "已送达"
        "READ" -> "已读"
        "FAILED" -> "失败"
        else -> status
    }
}

fun desktopShortMessageTime(epochMillis: Long, zoneId: String = ZoneId.systemDefault().id): String {
    if (epochMillis <= 0L) return ""
    val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of(zoneId))
    return formatter.format(Instant.ofEpochMilli(epochMillis))
}

fun desktopCallStateLabel(state: String): String {
    return when (state.uppercase()) {
        "IDLE" -> "空闲"
        "TRYING" -> "正在呼叫"
        "RINGING" -> "对方振铃中"
        "ESTABLISHED" -> "通话中"
        else -> state
    }
}

fun desktopCallStatusLabel(status: String): String {
    return when {
        status.equals("Not logged in", ignoreCase = true) -> "未登录"
        status.equals("Logging in to SIP...", ignoreCase = true) -> "正在登录 SIP"
        status.equals("SIP ready", ignoreCase = true) -> "SIP 已就绪"
        status.startsWith("SIP registration failed:", ignoreCase = true) -> "SIP 注册失败：${status.substringAfter(':').trim()}"
        status.startsWith("SIP login failed:", ignoreCase = true) -> "SIP 登录失败：${status.substringAfter(':').trim()}"
        status.equals("Logged out", ignoreCase = true) -> "已退出登录"
        status.equals("Please log in first", ignoreCase = true) -> "请先登录"
        status.equals("Missing local IPv4", ignoreCase = true) -> "缺少本机 IPv4"
        status.equals("Unable to resolve local IPv4 route", ignoreCase = true) -> "无法解析本机 IPv4 路由"
        status.equals("Incoming video call", ignoreCase = true) -> "收到视频来电"
        status.equals("Incoming call", ignoreCase = true) -> "收到语音来电"
        status.equals("Remote ringing", ignoreCase = true) -> "对方振铃中"
        status.equals("In call", ignoreCase = true) -> "通话中"
        status.equals("Starting video", ignoreCase = true) -> "正在连接"
        status.equals("Starting video call...", ignoreCase = true) -> "正在发起视频通话"
        status.equals("Calling...", ignoreCase = true) -> "正在呼叫"
        status.equals("Video failed", ignoreCase = true) -> "视频失败"
        status.equals("Video call active", ignoreCase = true) -> "视频通话中"
        status.startsWith("Call failed:", ignoreCase = true) -> "通话失败：${status.substringAfter(':').trim()}"
        status.equals("Call ended", ignoreCase = true) -> "通话已结束"
        status.equals("Call rejected", ignoreCase = true) -> "已拒绝来电"
        status.equals("Group call started", ignoreCase = true) -> "群通话已发起"
        status.startsWith("Group call failed:", ignoreCase = true) -> "群通话失败：${status.substringAfter(':').trim()}"
        status.equals("Joined group call", ignoreCase = true) -> "已加入群通话"
        status.startsWith("Join failed:", ignoreCase = true) -> "加入失败：${status.substringAfter(':').trim()}"
        status.equals("No active call", ignoreCase = true) -> "暂无活跃通话"
        status.equals("Rejected group call", ignoreCase = true) -> "已拒绝群通话"
        status.equals("Invitation ignored", ignoreCase = true) -> "已稍后处理邀请"
        status.equals("Left group call", ignoreCase = true) -> "已退出群通话"
        status.equals("Group call ended", ignoreCase = true) -> "群通话已结束"
        status.equals("Incoming group call", ignoreCase = true) -> "收到群视频邀请"
        status.equals("Waiting for another member to join", ignoreCase = true) -> "等待其他成员加入"
        status.startsWith("Group media connected to", ignoreCase = true) -> "群媒体已连接"
        status.startsWith("Media state sync failed:", ignoreCase = true) -> "媒体状态同步失败：${status.substringAfter(':').trim()}"
        status.equals("Starting group video", ignoreCase = true) -> "群视频启动中"
        status.equals("Group video active", ignoreCase = true) -> "群视频通话中"
        status.equals("Group video failed", ignoreCase = true) -> "群视频启动失败"
        else -> status
    }
}

/**
 * Chooses the number of columns and rows that best fill the available area for [count] video
 * tiles. The grid is balanced against the area orientation ([areaAspect] = width / height) so a
 * wide window favours side-by-side tiles while a tall window favours stacked tiles. The winning
 * layout maximises the displayed area of a [tileAspect] (16:9 by default) frame inside its cell,
 * which keeps tiles as large as possible and minimises cropping.
 *
 * Returns a `columns to rows` pair; `rows` is the number of rows needed to hold every tile, so the
 * last row may be partially filled and should be centred by the caller.
 */
fun desktopVideoGridDimensions(
    count: Int,
    areaAspect: Double,
    tileAspect: Double = 16.0 / 9.0
): Pair<Int, Int> {
    if (count <= 1) return 1 to 1
    val safeArea = if (areaAspect.isFinite() && areaAspect > 0.0) areaAspect else 1.0
    val preferMoreColumnsOnTie = safeArea >= 1.0
    var bestColumns = 1
    var bestRows = count
    var bestArea = -1.0
    for (columns in 1..count) {
        val rows = (count + columns - 1) / columns
        val cellWidth = safeArea / columns
        val cellHeight = 1.0 / rows
        val cellAspect = cellWidth / cellHeight
        val usedWidth: Double
        val usedHeight: Double
        if (cellAspect > tileAspect) {
            usedHeight = cellHeight
            usedWidth = cellHeight * tileAspect
        } else {
            usedWidth = cellWidth
            usedHeight = cellWidth / tileAspect
        }
        val area = usedWidth * usedHeight
        val better = when {
            area > bestArea + 1e-9 -> true
            area > bestArea - 1e-9 -> preferMoreColumnsOnTie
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

fun desktopGroupVideoPlaceholderLabel(
    hasError: Boolean,
    isStarting: Boolean,
    hasPeer: Boolean,
    isRemoteReady: Boolean
): String {
    return when {
        hasError -> "群视频启动失败"
        isStarting -> "群视频启动中"
        !hasPeer -> "等待其他成员加入"
        !isRemoteReady -> "等待对方视频"
        else -> "群视频通话中"
    }
}

fun desktopGroupCallEntryTitle(inCall: Boolean): String {
    return desktopGroupCallEntryTitle(
        if (inCall) GroupCallProductState.IN_CALL else GroupCallProductState.JOINABLE_FROM_CHAT
    )
}

fun desktopGroupCallEntryTitle(productState: GroupCallProductState): String {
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

fun desktopGroupCallEntryActionLabel(productState: GroupCallProductState): String {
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

fun desktopGroupCallEntrySubtitle(joinedCount: Int, participantCount: Int): String {
    val safeJoined = joinedCount.coerceAtLeast(0)
    val safeParticipantCount = participantCount.coerceAtLeast(safeJoined)
    return "$safeJoined 人已加入，$safeParticipantCount 人受邀"
}

fun desktopGroupCallEntrySubtitle(states: List<String>): String {
    val summary = groupCallMemberStateSummary(states)
    return desktopGroupCallEntrySubtitle(summary.joinedCount, summary.totalCount)
}

fun desktopGroupCallMemberSummary(states: List<String>): String {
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

fun desktopGroupCallMissingInviteCount(states: List<String>): Int {
    return groupCallMemberStateSummary(states).reinvitableCount
}

fun desktopGroupParticipantStatusLabel(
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

fun desktopGroupCallMemberRowLabel(
    displayName: String,
    state: String,
    micEnabled: Boolean = true,
    cameraEnabled: Boolean = true
): String {
    val safeName = displayName.ifBlank { "成员" }
    return "$safeName · ${desktopGroupParticipantStatusLabel(state, micEnabled, cameraEnabled)}"
}

fun desktopGroupCallParticipantTileLabel(
    displayName: String,
    state: String,
    cameraEnabled: Boolean = true,
    hasMediaPeer: Boolean = false,
    isRemoteVideoReady: Boolean = false
): String {
    val safeName = displayName.ifBlank { "成员" }
    return "$safeName · ${desktopGroupCallParticipantTileStateLabel(state, cameraEnabled, hasMediaPeer, isRemoteVideoReady)}"
}

fun desktopGroupCallParticipantTileStateLabel(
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
