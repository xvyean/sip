package com.example.sip0.desktop

import com.example.sip0.messaging.contract.MessageDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

@Serializable
enum class DesktopMonitoredMessageType {
    TEXT,
    IMAGE,
    AUDIO,
    VIDEO,
    FILE
}

@Serializable
enum class DesktopVideoCallDirection {
    INCOMING,
    OUTGOING
}

@Serializable
enum class DesktopVideoCallResult {
    REQUESTED,
    ANSWERED,
    REJECTED,
    MISSED,
    FAILED,
    ENDED
}

@Serializable
data class DesktopVideoCallMonitorRecord(
    val callId: String,
    val peerUserId: String,
    val direction: DesktopVideoCallDirection,
    val requestedAt: Long,
    val answeredAt: Long? = null,
    val firstRemoteFrameAt: Long? = null,
    val endedAt: Long? = null,
    val result: DesktopVideoCallResult = DesktopVideoCallResult.REQUESTED,
    val failureReason: String? = null
)

@Serializable
data class DesktopMessageMonitorSnapshot(
    val sentTotal: Int = 0,
    val receivedTotal: Int = 0,
    val sentByType: Map<DesktopMonitoredMessageType, Int> = emptyCounts(),
    val receivedByType: Map<DesktopMonitoredMessageType, Int> = emptyCounts(),
    val sentLastAtByType: Map<DesktopMonitoredMessageType, Long> = emptyLastTimes(),
    val receivedLastAtByType: Map<DesktopMonitoredMessageType, Long> = emptyLastTimes(),
    val recentVideoCalls: List<DesktopVideoCallMonitorRecord> = emptyList()
) {
    companion object {
        fun emptyCounts(): Map<DesktopMonitoredMessageType, Int> {
            return DesktopMonitoredMessageType.entries.associateWith { 0 }
        }

        fun emptyLastTimes(): Map<DesktopMonitoredMessageType, Long> {
            return DesktopMonitoredMessageType.entries.associateWith { 0L }
        }
    }
}

class DesktopMessageMonitor(
    private val store: DesktopMonitorStore? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val _snapshot = MutableStateFlow(store?.load() ?: DesktopMessageMonitorSnapshot())
    val snapshot: StateFlow<DesktopMessageMonitorSnapshot> = _snapshot.asStateFlow()

    fun recordSent(type: String) {
        val messageType = type.toMonitoredMessageType()
        updateSnapshot { current ->
            val now = clock()
            current.copy(
                sentTotal = current.sentTotal + 1,
                sentByType = current.sentByType.increment(messageType),
                sentLastAtByType = current.sentLastAtByType.withTime(messageType, now)
            )
        }
    }

    fun recordReceivedIfIncoming(ownerUserId: String, message: MessageDto) {
        if (message.receiverUserId != ownerUserId) return
        val messageType = message.type.toMonitoredMessageType()
        updateSnapshot { current ->
            val now = clock()
            current.copy(
                receivedTotal = current.receivedTotal + 1,
                receivedByType = current.receivedByType.increment(messageType),
                receivedLastAtByType = current.receivedLastAtByType.withTime(messageType, now)
            )
        }
    }

    fun recordVideoCallRequested(
        callId: String,
        peerUserId: String,
        direction: DesktopVideoCallDirection
    ) {
        val record = DesktopVideoCallMonitorRecord(
            callId = callId,
            peerUserId = peerUserId,
            direction = direction,
            requestedAt = clock()
        )
        updateSnapshot { current ->
            current.copy(recentVideoCalls = current.recentVideoCalls.upsert(record))
        }
    }

    fun recordVideoCallAnswered(callId: String) {
        updateVideoCall(callId) { record ->
            record.copy(answeredAt = record.answeredAt ?: clock(), result = DesktopVideoCallResult.ANSWERED)
        }
    }

    fun recordVideoCallFirstRemoteFrame(callId: String) {
        updateVideoCall(callId) { record ->
            record.copy(firstRemoteFrameAt = record.firstRemoteFrameAt ?: clock())
        }
    }

    fun recordVideoCallEnded(
        callId: String,
        result: DesktopVideoCallResult,
        failureReason: String? = null
    ) {
        updateVideoCall(callId) { record ->
            record.copy(
                endedAt = record.endedAt ?: clock(),
                result = result,
                failureReason = failureReason
            )
        }
    }

    fun reset() {
        val empty = DesktopMessageMonitorSnapshot()
        _snapshot.value = empty
        store?.save(empty)
    }

    private fun String.toMonitoredMessageType(): DesktopMonitoredMessageType {
        return when (uppercase()) {
            "TEXT" -> DesktopMonitoredMessageType.TEXT
            "IMAGE", "PHOTO", "PICTURE" -> DesktopMonitoredMessageType.IMAGE
            "AUDIO", "VOICE" -> DesktopMonitoredMessageType.AUDIO
            "VIDEO" -> DesktopMonitoredMessageType.VIDEO
            else -> DesktopMonitoredMessageType.FILE
        }
    }

    private fun updateVideoCall(
        callId: String,
        transform: (DesktopVideoCallMonitorRecord) -> DesktopVideoCallMonitorRecord
    ) {
        updateSnapshot { current ->
            current.copy(
                recentVideoCalls = current.recentVideoCalls.map { record ->
                    if (record.callId == callId) transform(record) else record
                }
            )
        }
    }

    private fun updateSnapshot(transform: (DesktopMessageMonitorSnapshot) -> DesktopMessageMonitorSnapshot) {
        _snapshot.update { current ->
            transform(current).also { next -> store?.save(next) }
        }
    }

    private fun Map<DesktopMonitoredMessageType, Int>.increment(
        type: DesktopMonitoredMessageType
    ): Map<DesktopMonitoredMessageType, Int> {
        return DesktopMonitoredMessageType.entries.associateWith { entry ->
            (this[entry] ?: 0) + if (entry == type) 1 else 0
        }
    }

    private fun Map<DesktopMonitoredMessageType, Long>.withTime(
        type: DesktopMonitoredMessageType,
        occurredAt: Long
    ): Map<DesktopMonitoredMessageType, Long> {
        return DesktopMonitoredMessageType.entries.associateWith { entry ->
            if (entry == type) occurredAt else this[entry] ?: 0L
        }
    }

    private fun List<DesktopVideoCallMonitorRecord>.upsert(
        record: DesktopVideoCallMonitorRecord
    ): List<DesktopVideoCallMonitorRecord> {
        return (listOf(record) + filterNot { it.callId == record.callId }).take(MAX_RECENT_VIDEO_CALLS)
    }

    private companion object {
        const val MAX_RECENT_VIDEO_CALLS = 100
    }
}
