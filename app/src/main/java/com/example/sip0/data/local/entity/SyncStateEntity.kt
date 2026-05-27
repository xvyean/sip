package com.example.sip0.data.local.entity

import androidx.room.Entity

@Entity(tableName = "sync_state", primaryKeys = ["ownerUserId"])
data class SyncStateEntity(
    val ownerUserId: String,
    val lastSeq: Long = 0L,
    val lastSyncedAt: Long = 0L
)
