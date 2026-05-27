package com.example.sip0.messaging.client.core

import com.example.sip0.messaging.contract.ConversationDeletedPayload
import com.example.sip0.messaging.contract.DeliveryReceiptPayload
import com.example.sip0.messaging.contract.FriendDto
import com.example.sip0.messaging.contract.FriendRequestDto
import com.example.sip0.messaging.contract.GroupCallSessionDto
import com.example.sip0.messaging.contract.GroupDto
import com.example.sip0.messaging.contract.MessageDto
import com.example.sip0.messaging.contract.SocketEnvelopeDto
import com.example.sip0.messaging.contract.SocketEventTypes
import com.example.sip0.messaging.contract.SyncRequiredPayload
import kotlinx.serialization.json.Json

class SocketEventParser(
    private val json: Json
) {
    fun parse(raw: String): SocketDomainEvent? {
        return parse(json.decodeFromString(SocketEnvelopeDto.serializer(), raw))
    }

    fun parse(envelope: SocketEnvelopeDto): SocketDomainEvent? {
        val payload = envelope.payload ?: return null
        return when (envelope.type) {
            SocketEventTypes.FRIEND_REQUESTED -> SocketDomainEvent.FriendRequested(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(FriendRequestDto.serializer(), payload)
            )

            SocketEventTypes.FRIEND_ACCEPTED -> SocketDomainEvent.FriendAccepted(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(FriendDto.serializer(), payload)
            )

            SocketEventTypes.MESSAGE_CREATED -> SocketDomainEvent.MessageCreated(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(MessageDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CREATED -> SocketDomainEvent.GroupCreated(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_MESSAGE_CREATED -> SocketDomainEvent.GroupMessageCreated(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(MessageDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_INVITE -> SocketDomainEvent.GroupCallInvite(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_CREATE -> SocketDomainEvent.GroupCallCreate(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_RINGING -> SocketDomainEvent.GroupCallRinging(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_JOIN -> SocketDomainEvent.GroupCallJoin(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_LEAVE -> SocketDomainEvent.GroupCallLeave(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_REJECT -> SocketDomainEvent.GroupCallReject(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_IGNORE -> SocketDomainEvent.GroupCallIgnore(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_MEMBER_UPDATE -> SocketDomainEvent.GroupCallMemberUpdate(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_MEDIA_UPDATE -> SocketDomainEvent.GroupCallMediaUpdate(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.GROUP_CALL_END -> SocketDomainEvent.GroupCallEnd(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
            )

            SocketEventTypes.MESSAGE_DELIVERED -> SocketDomainEvent.MessageDelivered(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(DeliveryReceiptPayload.serializer(), payload)
            )

            SocketEventTypes.MESSAGE_READ -> SocketDomainEvent.MessageRead(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(DeliveryReceiptPayload.serializer(), payload)
            )

            SocketEventTypes.CONVERSATION_DELETED -> SocketDomainEvent.ConversationDeleted(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(ConversationDeletedPayload.serializer(), payload)
            )

            SocketEventTypes.SYNC_REQUIRED -> SocketDomainEvent.SyncRequired(
                seq = envelope.seq,
                payload = json.decodeFromJsonElement(SyncRequiredPayload.serializer(), payload)
            )

            else -> null
        }
    }
}
