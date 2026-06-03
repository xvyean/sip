package com.example.sip0.desktop

internal fun DesktopMonitoredMessageType.displayLabel(): String {
    return when (this) {
        DesktopMonitoredMessageType.TEXT -> "\u6587\u672c"
        DesktopMonitoredMessageType.IMAGE -> "\u56fe\u7247"
        DesktopMonitoredMessageType.AUDIO -> "\u8bed\u97f3"
        DesktopMonitoredMessageType.VIDEO -> "\u89c6\u9891"
        DesktopMonitoredMessageType.FILE -> "\u6587\u4ef6"
    }
}

internal fun DesktopVideoCallDirection.displayLabel(): String {
    return when (this) {
        DesktopVideoCallDirection.INCOMING -> "\u6765\u7535"
        DesktopVideoCallDirection.OUTGOING -> "\u53bb\u7535"
    }
}

internal fun DesktopVideoCallResult.displayLabel(): String {
    return when (this) {
        DesktopVideoCallResult.REQUESTED -> "\u547c\u53eb\u4e2d"
        DesktopVideoCallResult.ANSWERED -> "\u901a\u8bdd\u4e2d"
        DesktopVideoCallResult.REJECTED -> "\u5df2\u62d2\u7edd"
        DesktopVideoCallResult.MISSED -> "\u672a\u63a5\u542c"
        DesktopVideoCallResult.FAILED -> "\u5931\u8d25"
        DesktopVideoCallResult.ENDED -> "\u5df2\u7ed3\u675f"
    }
}

internal fun DesktopVideoCallMonitorRecord.summaryLabel(): String {
    val duration = when {
        answeredAt != null && endedAt != null -> "\u901a\u8bdd ${formatDuration(endedAt - answeredAt)}"
        answeredAt != null -> "\u5df2\u63a5\u542c"
        else -> "\u7b49\u5f85\u63a5\u542c"
    }
    val firstFrame = when {
        answeredAt != null && firstRemoteFrameAt != null -> "\u9996\u5e27 ${formatDuration(firstRemoteFrameAt - answeredAt)}"
        firstRemoteFrameAt != null -> "\u5df2\u6536\u5230\u9996\u5e27"
        else -> "\u7b49\u5f85\u9996\u5e27"
    }
    return "$duration \u00b7 $firstFrame"
}

private fun formatDuration(durationMillis: Long): String {
    val safeMillis = durationMillis.coerceAtLeast(0L)
    val totalSeconds = safeMillis / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val tenth = (safeMillis % 1_000L) / 100L
    return if (minutes > 0L) {
        "${minutes}\u5206${seconds.toString().padStart(2, '0')}\u79d2"
    } else if (tenth > 0L) {
        "$seconds.$tenth\u79d2"
    } else {
        "${seconds}\u79d2"
    }
}
