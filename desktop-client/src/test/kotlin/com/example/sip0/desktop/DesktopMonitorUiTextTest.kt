package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DesktopMonitorUiTextTest {
    @Test
    fun `formats monitor message type labels in Chinese`() {
        assertEquals("\u6587\u672c", DesktopMonitoredMessageType.TEXT.displayLabel())
        assertEquals("\u56fe\u7247", DesktopMonitoredMessageType.IMAGE.displayLabel())
        assertEquals("\u8bed\u97f3", DesktopMonitoredMessageType.AUDIO.displayLabel())
        assertEquals("\u89c6\u9891", DesktopMonitoredMessageType.VIDEO.displayLabel())
        assertEquals("\u6587\u4ef6", DesktopMonitoredMessageType.FILE.displayLabel())
    }

    @Test
    fun `formats video call lifecycle summary`() {
        val record = DesktopVideoCallMonitorRecord(
            callId = "call-1",
            peerUserId = "1002",
            direction = DesktopVideoCallDirection.INCOMING,
            requestedAt = 10_000L,
            answeredAt = 11_000L,
            firstRemoteFrameAt = 13_500L,
            endedAt = 70_000L,
            result = DesktopVideoCallResult.ENDED
        )

        assertEquals("\u6765\u7535", record.direction.displayLabel())
        assertEquals("\u5df2\u7ed3\u675f", record.result.displayLabel())
        assertEquals("\u901a\u8bdd 59\u79d2 \u00b7 \u9996\u5e27 2.5\u79d2", record.summaryLabel())
    }

    @Test
    fun `formats missing video call timing as waiting`() {
        val record = DesktopVideoCallMonitorRecord(
            callId = "call-2",
            peerUserId = "1003",
            direction = DesktopVideoCallDirection.OUTGOING,
            requestedAt = 20_000L,
            result = DesktopVideoCallResult.REQUESTED
        )

        assertEquals("\u53bb\u7535", record.direction.displayLabel())
        assertEquals("\u547c\u53eb\u4e2d", record.result.displayLabel())
        assertEquals("\u7b49\u5f85\u63a5\u542c \u00b7 \u7b49\u5f85\u9996\u5e27", record.summaryLabel())
    }
}
