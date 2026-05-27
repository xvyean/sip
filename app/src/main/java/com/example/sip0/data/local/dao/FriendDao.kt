package com.example.sip0.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.sip0.data.local.entity.FriendEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FriendDao {
    @Query(
        """
        SELECT * FROM friends
        WHERE ownerUserId = :ownerUserId
        ORDER BY COALESCE(alias, displayName) COLLATE NOCASE ASC
        """
    )
    fun observeFriends(ownerUserId: String): Flow<List<FriendEntity>>

    @Query(
        """
        SELECT * FROM friends
        WHERE ownerUserId = :ownerUserId AND friendUserId = :friendUserId
        LIMIT 1
        """
    )
    suspend fun getFriend(ownerUserId: String, friendUserId: String): FriendEntity?

    @Upsert
    suspend fun upsertAll(items: List<FriendEntity>)

    @Query("DELETE FROM friends WHERE ownerUserId = :ownerUserId")
    suspend fun clearOwner(ownerUserId: String)
}
