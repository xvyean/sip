package com.example.sip0.data.remote

import com.example.sip0.data.local.entity.AttachmentEntity
import com.example.sip0.data.local.entity.ConversationEntity
import com.example.sip0.data.local.entity.FriendEntity
import com.example.sip0.data.local.entity.FriendRequestEntity
import com.example.sip0.data.local.entity.MessageEntity
import com.example.sip0.data.remote.dto.AttachmentDto
import com.example.sip0.data.remote.dto.ConversationDto
import com.example.sip0.data.remote.dto.FriendDto
import com.example.sip0.data.remote.dto.FriendRequestDto
import com.example.sip0.data.remote.dto.MessageDto
import com.example.sip0.domain.model.AttachmentTransferStatus
import com.example.sip0.domain.model.FriendRequestDirection
import com.example.sip0.domain.model.FriendRequestStatus
import com.example.sip0.domain.model.FriendStatus
import com.example.sip0.domain.model.MessageDirection
import com.example.sip0.domain.model.MessageStatus
import com.example.sip0.domain.model.MessageType
import java.util.UUID

fun FriendDto.toEntity(ownerUserId: String): FriendEntity {
    return FriendEntity(
        ownerUserId = ownerUserId,
        friendUserId = userId,
        displayName = displayName,
        avatarUrl = avatarUrl,
        alias = alias,
        status = FriendStatus.ACTIVE,
        updatedAt = updatedAt
    )
}

fun FriendRequestDto.toEntity(ownerUserId: String): FriendRequestEntity {
    return FriendRequestEntity(
        ownerUserId = ownerUserId,
        requestId = requestId,
        peerUserId = peerUserId,
        peerDisplayName = peerDisplayName,
        message = message,
        avatarUrl = avatarUrl,
        direction = FriendRequestDirection.valueOf(direction.uppercase()),
        status = FriendRequestStatus.valueOf(status.uppercase()),
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

fun ConversationDto.toEntity(ownerUserId: String): ConversationEntity {
    return ConversationEntity(
        ownerUserId = ownerUserId,
        conversationId = conversationId,
        peerUserId = peerUserId,
        title = title,
        avatarUrl = avatarUrl,
        lastMessagePreview = lastMessagePreview,
        lastMessageAt = lastMessageAt,
        unreadCount = unreadCount,
        updatedAt = updatedAt
    )
}

fun AttachmentDto.toEntity(
    ownerUserId: String,
    attachmentId: String,
    localMessageId: String?
): AttachmentEntity {
    return AttachmentEntity(
        ownerUserId = ownerUserId,
        attachmentId = attachmentId,
        messageLocalId = localMessageId,
        fileName = fileName,
        mimeType = mimeType,
        sizeBytes = size,
        localPath = null,
        remoteUrl = url,
        thumbnailUrl = thumbnailUrl,
        durationMs = durationMs,
        width = width,
        height = height,
        status = AttachmentTransferStatus.REMOTE,
        transferProgress = 100
    )
}

fun MessageDto.toEntity(
    ownerUserId: String,
    localMessageId: String,
    attachmentId: String?
): MessageEntity {
    val direction = if (senderUserId == ownerUserId) {
        MessageDirection.OUTGOING
    } else {
        MessageDirection.INCOMING
    }
    val status = when {
        readAt != null -> MessageStatus.READ
        deliveredAt != null -> MessageStatus.DELIVERED
        direction == MessageDirection.OUTGOING -> MessageStatus.SENT
        else -> MessageStatus.DELIVERED
    }
    return MessageEntity(
        ownerUserId = ownerUserId,
        localMessageId = localMessageId,
        conversationId = conversationId,
        clientMessageId = clientMessageId,
        serverMessageId = messageId,
        senderUserId = senderUserId,
        receiverUserId = receiverUserId,
        type = MessageType.valueOf(type.uppercase()),
        direction = direction,
        textBody = textBody,
        attachmentId = attachmentId,
        status = status,
        createdAt = createdAt,
        deliveredAt = deliveredAt,
        readAt = readAt,
        seq = seq
    )
}

fun newLocalMessageId(): String = UUID.randomUUID().toString()
