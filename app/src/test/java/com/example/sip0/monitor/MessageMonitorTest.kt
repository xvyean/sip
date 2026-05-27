package com.example.sip0.monitor

import com.example.sip0.domain.model.MessageType
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageMonitorTest {
    @Test
    fun recordsSentAndReceivedTotalsByType() {
        val monitor = MessageMonitor()

        monitor.recordSent(MessageType.TEXT)
        monitor.recordSent(MessageType.AUDIO)
        monitor.recordSent(MessageType.AUDIO)
        monitor.recordReceived(MessageType.VIDEO)
        monitor.recordReceived(MessageType.FILE)

        val snapshot = monitor.snapshot.value
        assertEquals(3, snapshot.totalSent)
        assertEquals(2, snapshot.totalReceived)
        assertEquals(1, snapshot.sentByType.getValue(MessageType.TEXT))
        assertEquals(2, snapshot.sentByType.getValue(MessageType.AUDIO))
        assertEquals(1, snapshot.receivedByType.getValue(MessageType.VIDEO))
        assertEquals(1, snapshot.receivedByType.getValue(MessageType.FILE))
        assertEquals(0, snapshot.receivedByType.getValue(MessageType.TEXT))
    }

    @Test
    fun resetClearsAllCounts() {
        val monitor = MessageMonitor()

        monitor.recordSent(MessageType.TEXT)
        monitor.recordReceived(MessageType.AUDIO)
        monitor.reset()

        val snapshot = monitor.snapshot.value
        assertEquals(0, snapshot.totalSent)
        assertEquals(0, snapshot.totalReceived)
        MessageType.entries.forEach { type ->
            assertEquals(0, snapshot.sentByType.getValue(type))
            assertEquals(0, snapshot.receivedByType.getValue(type))
        }
    }
}
