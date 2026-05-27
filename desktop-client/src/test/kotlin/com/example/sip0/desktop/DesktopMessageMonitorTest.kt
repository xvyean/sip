package com.example.sip0.desktop

import com.example.sip0.messaging.contract.MessageDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DesktopMessageMonitorTest {

    @Test
    fun `starts empty and records sent counts by type`() {
        val monitor = DesktopMessageMonitor(clock = { 1_000L })

        monitor.recordSent("TEXT")
        monitor.recordSent("AUDIO")
        monitor.recordSent("AUDIO")

        val snapshot = monitor.snapshot.value
        assertEquals(3, snapshot.sentTotal)
        assertEquals(1, snapshot.sentByType[DesktopMonitoredMessageType.TEXT])
        assertEquals(2, snapshot.sentByType[DesktopMonitoredMessageType.AUDIO])
        assertEquals(1_000L, snapshot.sentLastAtByType[DesktopMonitoredMessageType.TEXT])
        assertEquals(1_000L, snapshot.sentLastAtByType[DesktopMonitoredMessageType.AUDIO])
        assertEquals(0, snapshot.receivedTotal)
    }

    @Test
    fun `records received message only when current owner is receiver`() {
        val monitor = DesktopMessageMonitor(clock = { 2_000L })

        monitor.recordReceivedIfIncoming(ownerUserId = "101", message = message(receiverUserId = "101", type = "VIDEO"))
        monitor.recordReceivedIfIncoming(ownerUserId = "101", message = message(receiverUserId = "202", type = "TEXT"))

        val snapshot = monitor.snapshot.value
        assertEquals(1, snapshot.receivedTotal)
        assertEquals(1, snapshot.receivedByType[DesktopMonitoredMessageType.VIDEO])
        assertEquals(2_000L, snapshot.receivedLastAtByType[DesktopMonitoredMessageType.VIDEO])
        assertEquals(0, snapshot.receivedByType[DesktopMonitoredMessageType.TEXT])
    }

    @Test
    fun `records video call lifecycle`() {
        var now = 10_000L
        val monitor = DesktopMessageMonitor(clock = { now })

        monitor.recordVideoCallRequested(
            callId = "call-1",
            peerUserId = "101",
            direction = DesktopVideoCallDirection.OUTGOING
        )
        now = 11_000L
        monitor.recordVideoCallAnswered("call-1")
        now = 12_000L
        monitor.recordVideoCallFirstRemoteFrame("call-1")
        now = 13_000L
        monitor.recordVideoCallEnded("call-1", DesktopVideoCallResult.ENDED)

        val record = monitor.snapshot.value.recentVideoCalls.single()
        assertEquals("call-1", record.callId)
        assertEquals(DesktopVideoCallDirection.OUTGOING, record.direction)
        assertEquals(10_000L, record.requestedAt)
        assertEquals(11_000L, record.answeredAt)
        assertEquals(12_000L, record.firstRemoteFrameAt)
        assertEquals(13_000L, record.endedAt)
        assertEquals(DesktopVideoCallResult.ENDED, record.result)
    }

    @Test
    fun `reset clears all counters`() {
        val monitor = DesktopMessageMonitor()
        monitor.recordSent("FILE")
        monitor.recordReceivedIfIncoming(ownerUserId = "101", message = message(receiverUserId = "101", type = "TEXT"))

        monitor.reset()

        val snapshot = monitor.snapshot.value
        assertEquals(0, snapshot.sentTotal)
        assertEquals(0, snapshot.receivedTotal)
        DesktopMonitoredMessageType.entries.forEach { type ->
            assertEquals(0, snapshot.sentByType[type])
            assertEquals(0, snapshot.receivedByType[type])
        }
        assertEquals(emptyList<DesktopVideoCallMonitorRecord>(), snapshot.recentVideoCalls)
    }

    private fun message(receiverUserId: String, type: String): MessageDto {
        return MessageDto(
            messageId = "message-$receiverUserId-$type",
            conversationId = "conversation-1",
            senderUserId = "202",
            receiverUserId = receiverUserId,
            type = type,
            createdAt = 1L
        )
    }
}
