package com.example.sip0.data.local.entity

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "conversations",
    primaryKeys = ["ownerUserId", "conversationId"],
    indices = [Index(value = ["ownerUserId", "updatedAt"])]
)
data class ConversationEntity(
    val ownerUserId: String,
    val conversationId: String,
    val peerUserId: String,
    val title: String,
    val avatarUrl: String? = null,
    val lastMessagePreview: String = "",
    val lastMessageAt: Long = 0L,
    val unreadCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)
