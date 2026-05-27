package com.example.sip0.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.sip0.data.local.entity.AttachmentEntity
import com.example.sip0.domain.model.AttachmentTransferStatus

@Dao
interface AttachmentDao {
    @Query(
        """
        SELECT * FROM attachments
        WHERE ownerUserId = :ownerUserId AND attachmentId = :attachmentId
        LIMIT 1
        """
    )
    suspend fun getAttachment(ownerUserId: String, attachmentId: String): AttachmentEntity?

    @Upsert
    suspend fun upsert(item: AttachmentEntity)

    @Query(
        """
        UPDATE attachments
        SET status = :status,
            transferProgress = :progress,
            remoteUrl = COALESCE(:remoteUrl, remoteUrl),
            thumbnailUrl = COALESCE(:thumbnailUrl, thumbnailUrl),
            localPath = COALESCE(:localPath, localPath)
        WHERE ownerUserId = :ownerUserId AND attachmentId = :attachmentId
        """
    )
    suspend fun updateTransferState(
        ownerUserId: String,
        attachmentId: String,
        status: AttachmentTransferStatus,
        progress: Int,
        remoteUrl: String? = null,
        thumbnailUrl: String? = null,
        localPath: String? = null
    )
}
