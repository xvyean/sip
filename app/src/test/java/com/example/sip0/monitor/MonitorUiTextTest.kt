package com.example.sip0.monitor

import com.example.sip0.domain.model.MessageType
import org.junit.Assert.assertEquals
import org.junit.Test

class MonitorUiTextTest {
    @Test
    fun formatsMessageTypeLabelsInChinese() {
        assertEquals("\u6587\u672c", MessageType.TEXT.displayLabel())
        assertEquals("\u8bed\u97f3", MessageType.AUDIO.displayLabel())
        assertEquals("\u89c6\u9891", MessageType.VIDEO.displayLabel())
        assertEquals("\u6587\u4ef6", MessageType.FILE.displayLabel())
    }

    @Test
    fun formatsSnapshotTotals() {
        val snapshot = MessageMonitorSnapshot(totalSent = 3, totalReceived = 7)

        assertEquals("\u53d1\u9001 3", snapshot.sentTotalLabel())
        assertEquals("\u63a5\u6536 7", snapshot.receivedTotalLabel())
    }
}
