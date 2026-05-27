package com.example.sip0.domain.service

import com.example.sip0.data.local.entity.AttachmentEntity
import com.example.sip0.domain.model.MessageType

fun directConversationId(ownerUserId: String, peerUserId: String): String {
    return com.example.sip0.messaging.contract.directConversationIdFor(ownerUserId, peerUserId)
}

fun messagePreview(
    type: MessageType,
    textBody: String?,
    attachment: AttachmentEntity? = null
): String {
    return when (type) {
        MessageType.TEXT -> textBody.orEmpty().ifBlank { "Text message" }
        MessageType.AUDIO -> "Audio: ${attachment?.fileName ?: "voice"}"
        MessageType.VIDEO -> "Video: ${attachment?.fileName ?: "clip"}"
        MessageType.FILE -> "File: ${attachment?.fileName ?: "attachment"}"
    }
}
