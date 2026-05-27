package com.example.sip0.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.sip0.data.local.entity.SyncStateEntity

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_state WHERE ownerUserId = :ownerUserId LIMIT 1")
    suspend fun getState(ownerUserId: String): SyncStateEntity?

    @Upsert
    suspend fun upsert(item: SyncStateEntity)

    @Query(
        """
        UPDATE sync_state
        SET lastSeq = :lastSeq, lastSyncedAt = :lastSyncedAt
        WHERE ownerUserId = :ownerUserId
        """
    )
    suspend fun update(ownerUserId: String, lastSeq: Long, lastSyncedAt: Long)
}
