package com.example.sip0.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.example.sip0.data.local.entity.MessageEntity
import com.example.sip0.data.local.relation.MessageWithAttachment
import com.example.sip0.domain.model.MessageStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Transaction
    @Query(
        """
        SELECT * FROM messages
        WHERE ownerUserId = :ownerUserId AND conversationId = :conversationId
        ORDER BY createdAt ASC
        """
    )
    fun observeMessages(ownerUserId: String, conversationId: String): Flow<List<MessageWithAttachment>>

    @Query(
        """
        SELECT * FROM messages
        WHERE ownerUserId = :ownerUserId AND localMessageId = :localMessageId
        LIMIT 1
        """
    )
    suspend fun getByLocalId(ownerUserId: String, localMessageId: String): MessageEntity?

    @Query(
        """
        SELECT * FROM messages
        WHERE ownerUserId = :ownerUserId AND clientMessageId = :clientMessageId
        LIMIT 1
        """
    )
    suspend fun getByClientMessageId(ownerUserId: String, clientMessageId: String): MessageEntity?

    @Query(
        """
        SELECT * FROM messages
        WHERE ownerUserId = :ownerUserId AND serverMessageId = :serverMessageId
        LIMIT 1
        """
    )
    suspend fun getByServerMessageId(ownerUserId: String, serverMessageId: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<MessageEntity>)

    @Upsert
    suspend fun upsert(item: MessageEntity)

    @Query(
        """
        UPDATE messages
        SET status = :status,
            serverMessageId = COALESCE(:serverMessageId, serverMessageId),
            deliveredAt = COALESCE(:deliveredAt, deliveredAt),
            readAt = COALESCE(:readAt, readAt),
            seq = COALESCE(:seq, seq)
        WHERE ownerUserId = :ownerUserId AND localMessageId = :localMessageId
        """
    )
    suspend fun updateDelivery(
        ownerUserId: String,
        localMessageId: String,
        status: MessageStatus,
        serverMessageId: String? = null,
        deliveredAt: Long? = null,
        readAt: Long? = null,
        seq: Long? = null
    )

    @Query(
        """
        SELECT localMessageId FROM messages
        WHERE ownerUserId = :ownerUserId
          AND conversationId = :conversationId
          AND direction = 'INCOMING'
          AND readAt IS NULL
        """
    )
    suspend fun getUnreadIncomingLocalIds(ownerUserId: String, conversationId: String): List<String>

    @Query(
        """
        SELECT serverMessageId FROM messages
        WHERE ownerUserId = :ownerUserId
          AND conversationId = :conversationId
          AND direction = 'INCOMING'
          AND readAt IS NULL
          AND serverMessageId IS NOT NULL
        """
    )
    suspend fun getUnreadIncomingServerIds(ownerUserId: String, conversationId: String): List<String>

    @Query(
        """
        SELECT COUNT(*) FROM messages
        WHERE ownerUserId = :ownerUserId
          AND conversationId = :conversationId
          AND direction = 'INCOMING'
          AND readAt IS NULL
        """
    )
    suspend fun countUnreadIncoming(ownerUserId: String, conversationId: String): Int

    @Query(
        """
        UPDATE messages
        SET status = :status, readAt = :readAt
        WHERE ownerUserId = :ownerUserId AND localMessageId IN (:localIds)
        """
    )
    suspend fun markLocalIdsRead(
        ownerUserId: String,
        localIds: List<String>,
        status: MessageStatus,
        readAt: Long
    )

    @Query(
        """
        DELETE FROM messages
        WHERE ownerUserId = :ownerUserId AND conversationId = :conversationId
        """
    )
    suspend fun deleteConversation(ownerUserId: String, conversationId: String)
}
