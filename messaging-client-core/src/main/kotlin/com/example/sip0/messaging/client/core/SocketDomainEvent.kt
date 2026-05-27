package com.example.sip0.messaging.client.core

import com.example.sip0.messaging.contract.ConversationDeletedPayload
import com.example.sip0.messaging.contract.DeliveryReceiptPayload
import com.example.sip0.messaging.contract.FriendDto
import com.example.sip0.messaging.contract.FriendRequestDto
import com.example.sip0.messaging.contract.GroupCallSessionDto
import com.example.sip0.messaging.contract.GroupDto
import com.example.sip0.messaging.contract.MessageDto
import com.example.sip0.messaging.contract.SyncRequiredPayload

sealed interface SocketDomainEvent {
    val seq: Long

    data class FriendRequested(
        override val seq: Long,
        val payload: FriendRequestDto
    ) : SocketDomainEvent

    data class FriendAccepted(
        override val seq: Long,
        val payload: FriendDto
    ) : SocketDomainEvent

    data class MessageCreated(
        override val seq: Long,
        val payload: MessageDto
    ) : SocketDomainEvent

    data class GroupCreated(
        override val seq: Long,
        val payload: GroupDto
    ) : SocketDomainEvent

    data class GroupMessageCreated(
        override val seq: Long,
        val payload: MessageDto
    ) : SocketDomainEvent

    data class GroupCallInvite(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallCreate(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallRinging(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallJoin(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallLeave(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallReject(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallIgnore(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallMemberUpdate(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallMediaUpdate(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class GroupCallEnd(
        override val seq: Long,
        val payload: GroupCallSessionDto
    ) : SocketDomainEvent

    data class MessageDelivered(
        override val seq: Long,
        val payload: DeliveryReceiptPayload
    ) : SocketDomainEvent

    data class MessageRead(
        override val seq: Long,
        val payload: DeliveryReceiptPayload
    ) : SocketDomainEvent

    data class ConversationDeleted(
        override val seq: Long,
        val payload: ConversationDeletedPayload
    ) : SocketDomainEvent

    data class SyncRequired(
        override val seq: Long,
        val payload: SyncRequiredPayload
    ) : SocketDomainEvent
}
