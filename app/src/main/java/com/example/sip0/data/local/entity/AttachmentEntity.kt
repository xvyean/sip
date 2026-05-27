package com.example.sip0.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import com.example.sip0.domain.model.AttachmentTransferStatus

@Entity(
    tableName = "attachments",
    primaryKeys = ["ownerUserId", "attachmentId"],
    indices = [Index(value = ["ownerUserId", "messageLocalId"])]
)
data class AttachmentEntity(
    val ownerUserId: String,
    val attachmentId: String,
    val messageLocalId: String? = null,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localPath: String? = null,
    val remoteUrl: String? = null,
    val thumbnailUrl: String? = null,
    val durationMs: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val status: AttachmentTransferStatus = AttachmentTransferStatus.LOCAL_ONLY,
    val transferProgress: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
