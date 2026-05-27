package com.example.sip0.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.sip0.data.local.entity.ConversationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query(
        """
        SELECT * FROM conversations
        WHERE ownerUserId = :ownerUserId
        ORDER BY updatedAt DESC
        """
    )
    fun observeConversations(ownerUserId: String): Flow<List<ConversationEntity>>

    @Query(
        """
        SELECT COALESCE(SUM(unreadCount), 0)
        FROM conversations
        WHERE ownerUserId = :ownerUserId
        """
    )
    fun observeUnreadCount(ownerUserId: String): Flow<Int>

    @Query(
        """
        SELECT * FROM conversations
        WHERE ownerUserId = :ownerUserId AND conversationId = :conversationId
        LIMIT 1
        """
    )
    suspend fun getConversation(ownerUserId: String, conversationId: String): ConversationEntity?

    @Upsert
    suspend fun upsert(item: ConversationEntity)

    @Upsert
    suspend fun upsertAll(items: List<ConversationEntity>)

    @Query(
        """
        UPDATE conversations
        SET unreadCount = :unreadCount,
            lastMessagePreview = :preview,
            lastMessageAt = :lastMessageAt,
            updatedAt = :updatedAt
        WHERE ownerUserId = :ownerUserId AND conversationId = :conversationId
        """
    )
    suspend fun updateSummary(
        ownerUserId: String,
        conversationId: String,
        unreadCount: Int,
        preview: String,
        lastMessageAt: Long,
        updatedAt: Long
    )

    @Query(
        """
        UPDATE conversations
        SET unreadCount = 0, updatedAt = :updatedAt
        WHERE ownerUserId = :ownerUserId AND conversationId = :conversationId
        """
    )
    suspend fun clearUnread(ownerUserId: String, conversationId: String, updatedAt: Long)

    @Query(
        """
        DELETE FROM conversations
        WHERE ownerUserId = :ownerUserId AND conversationId = :conversationId
        """
    )
    suspend fun deleteConversation(ownerUserId: String, conversationId: String)
}
