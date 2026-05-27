package com.example.sip0.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import com.example.sip0.domain.model.MessageDirection
import com.example.sip0.domain.model.MessageStatus
import com.example.sip0.domain.model.MessageType

@Entity(
    tableName = "messages",
    primaryKeys = ["ownerUserId", "localMessageId"],
    indices = [
        Index(value = ["ownerUserId", "conversationId", "createdAt"]),
        Index(value = ["ownerUserId", "clientMessageId"], unique = true),
        Index(value = ["ownerUserId", "serverMessageId"], unique = false)
    ]
)
data class MessageEntity(
    val ownerUserId: String,
    val localMessageId: String,
    val conversationId: String,
    val clientMessageId: String? = null,
    val serverMessageId: String? = null,
    val senderUserId: String,
    val receiverUserId: String,
    val type: MessageType,
    val direction: MessageDirection,
    val textBody: String? = null,
    val attachmentId: String? = null,
    val status: MessageStatus = MessageStatus.PENDING,
    val createdAt: Long,
    val deliveredAt: Long? = null,
    val readAt: Long? = null,
    val seq: Long? = null
)
