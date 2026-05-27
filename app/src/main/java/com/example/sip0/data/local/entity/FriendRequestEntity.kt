package com.example.sip0.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import com.example.sip0.domain.model.FriendRequestDirection
import com.example.sip0.domain.model.FriendRequestStatus

@Entity(
    tableName = "friend_requests",
    primaryKeys = ["ownerUserId", "requestId"],
    indices = [Index(value = ["ownerUserId", "peerUserId"])]
)
data class FriendRequestEntity(
    val ownerUserId: String,
    val requestId: String,
    val peerUserId: String,
    val peerDisplayName: String,
    val message: String? = null,
    val avatarUrl: String? = null,
    val direction: FriendRequestDirection,
    val status: FriendRequestStatus,
    val createdAt: Long,
    val updatedAt: Long
)
