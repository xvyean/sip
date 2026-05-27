package com.example.sip0.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.example.sip0.data.local.dao.AttachmentDao
import com.example.sip0.data.local.dao.ConversationDao
import com.example.sip0.data.local.dao.FriendDao
import com.example.sip0.data.local.dao.FriendRequestDao
import com.example.sip0.data.local.dao.MessageDao
import com.example.sip0.data.local.dao.SyncStateDao
import com.example.sip0.data.local.entity.AttachmentEntity
import com.example.sip0.data.local.entity.ConversationEntity
import com.example.sip0.data.local.entity.FriendEntity
import com.example.sip0.data.local.entity.FriendRequestEntity
import com.example.sip0.data.local.entity.MessageEntity
import com.example.sip0.data.local.entity.SyncStateEntity

@Database(
    entities = [
        FriendEntity::class,
        FriendRequestEntity::class,
        ConversationEntity::class,
        AttachmentEntity::class,
        MessageEntity::class,
        SyncStateEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(ChatTypeConverters::class)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun friendDao(): FriendDao
    abstract fun friendRequestDao(): FriendRequestDao
    abstract fun conversationDao(): ConversationDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun messageDao(): MessageDao
    abstract fun syncStateDao(): SyncStateDao
}
