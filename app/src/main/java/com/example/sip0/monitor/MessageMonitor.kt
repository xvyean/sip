package com.example.sip0.monitor

import com.example.sip0.domain.model.MessageType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class MessageMonitorSnapshot(
    val totalSent: Int = 0,
    val totalReceived: Int = 0,
    val sentByType: Map<MessageType, Int> = zeroCounts(),
    val receivedByType: Map<MessageType, Int> = zeroCounts()
)

class MessageMonitor {
    private val _snapshot = MutableStateFlow(MessageMonitorSnapshot())
    val snapshot: StateFlow<MessageMonitorSnapshot> = _snapshot

    fun recordSent(type: MessageType) {
        _snapshot.update { current ->
            current.copy(
                totalSent = current.totalSent + 1,
                sentByType = current.sentByType.increment(type)
            )
        }
    }

    fun recordReceived(type: MessageType) {
        _snapshot.update { current ->
            current.copy(
                totalReceived = current.totalReceived + 1,
                receivedByType = current.receivedByType.increment(type)
            )
        }
    }

    fun reset() {
        _snapshot.value = MessageMonitorSnapshot()
    }
}

private fun Map<MessageType, Int>.increment(type: MessageType): Map<MessageType, Int> {
    return toMutableMap().apply {
        put(type, getValue(type) + 1)
    }
}

private fun zeroCounts(): Map<MessageType, Int> {
    return MessageType.entries.associateWith { 0 }
}
