package com.example.sip0.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import com.example.sip0.data.local.entity.AttachmentEntity
import com.example.sip0.data.local.entity.MessageEntity

data class MessageWithAttachment(
    @Embedded val message: MessageEntity,
    @Relation(
        parentColumn = "attachmentId",
        entityColumn = "attachmentId"
    )
    val attachment: AttachmentEntity? = null
)
