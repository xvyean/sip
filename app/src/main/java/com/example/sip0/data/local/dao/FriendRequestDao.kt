package com.example.sip0.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.sip0.data.local.entity.FriendRequestEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FriendRequestDao {
    @Query(
        """
        SELECT * FROM friend_requests
        WHERE ownerUserId = :ownerUserId
        ORDER BY updatedAt DESC
        """
    )
    fun observeRequests(ownerUserId: String): Flow<List<FriendRequestEntity>>

    @Upsert
    suspend fun upsertAll(items: List<FriendRequestEntity>)

    @Query(
        """
        UPDATE friend_requests
        SET status = :statusName, updatedAt = :updatedAt
        WHERE ownerUserId = :ownerUserId AND requestId = :requestId
        """
    )
    suspend fun updateStatus(
        ownerUserId: String,
        requestId: String,
        statusName: String,
        updatedAt: Long
    )

    @Query("DELETE FROM friend_requests WHERE ownerUserId = :ownerUserId")
    suspend fun clearOwner(ownerUserId: String)
}
