package com.example.sip0.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import com.example.sip0.domain.model.FriendStatus

@Entity(
    tableName = "friends",
    primaryKeys = ["ownerUserId", "friendUserId"],
    indices = [Index(value = ["ownerUserId", "displayName"])]
)
data class FriendEntity(
    val ownerUserId: String,
    val friendUserId: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val alias: String? = null,
    val status: FriendStatus = FriendStatus.ACTIVE,
    val updatedAt: Long = System.currentTimeMillis()
)
