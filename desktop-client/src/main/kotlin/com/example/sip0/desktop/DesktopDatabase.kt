package com.example.sip0.desktop

import com.example.sip0.messaging.contract.AttachmentDto
import com.example.sip0.messaging.contract.ConversationDto
import com.example.sip0.messaging.contract.FriendDto
import com.example.sip0.messaging.contract.FriendRequestDto
import com.example.sip0.messaging.contract.MessageDto
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import org.jetbrains.exposed.sql.Table
import java.io.File

data class DesktopAttachment(
    val attachmentId: String,
    val fileId: String,
    val fileName: String,
    val mimeType: String,
    val remoteUrl: String,
    val thumbnailUrl: String? = null,
    val localPath: String? = null,
    val size: Long = 0L,
    val durationMs: Long? = null
)

data class DesktopMessage(
    val serverMessageId: String,
    val clientMessageId: String?,
    val conversationId: String,
    val senderUserId: String,
    val receiverUserId: String,
    val type: String,
    val textBody: String?,
    val createdAt: Long,
    val deliveredAt: Long?,
    val readAt: Long?,
    val seq: Long?,
    val attachment: DesktopAttachment?,
    val voiceListened: Boolean = false
)

data class DesktopConversation(
    val conversationId: String,
    val peerUserId: String,
    val title: String,
    val avatarUrl: String?,
    val lastMessagePreview: String,
    val lastMessageAt: Long,
    val unreadCount: Int,
    val updatedAt: Long
)

data class DesktopFriend(
    val userId: String,
    val displayName: String,
    val avatarUrl: String?,
    val alias: String?,
    val updatedAt: Long
)

data class DesktopFriendRequest(
    val requestId: String,
    val peerUserId: String,
    val peerDisplayName: String,
    val message: String?,
    val avatarUrl: String?,
    val direction: String,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long
)

class DesktopDatabase(
    dbFile: File
) {
    private val database = Database.connect("jdbc:sqlite:${dbFile.absolutePath}")

    init {
        transaction(database) {
            SchemaUtils.create(
                FriendsTable,
                FriendRequestsTable,
                ConversationsTable,
                AttachmentsTable,
                MessagesTable,
                VoicePlaybackStatesTable,
                SyncStateTable
            )
        }
    }

    fun replaceFriends(ownerUserId: String, friends: List<FriendDto>) = tx {
        FriendsTable.deleteWhere { FriendsTable.ownerUserId eq ownerUserId }
        friends.forEach { friend ->
            FriendsTable.insert {
                it[FriendsTable.ownerUserId] = ownerUserId
                it[friendUserId] = friend.userId
                it[displayName] = friend.displayName
                it[avatarUrl] = friend.avatarUrl
                it[alias] = friend.alias
                it[updatedAt] = friend.updatedAt
            }
        }
    }

    fun replaceFriendRequests(ownerUserId: String, requests: List<FriendRequestDto>) = tx {
        FriendRequestsTable.deleteWhere { FriendRequestsTable.ownerUserId eq ownerUserId }
        requests.forEach { request ->
            FriendRequestsTable.insert {
                it[FriendRequestsTable.ownerUserId] = ownerUserId
                it[requestId] = request.requestId
                it[peerUserId] = request.peerUserId
                it[peerDisplayName] = request.peerDisplayName
                it[message] = request.message
                it[avatarUrl] = request.avatarUrl
                it[direction] = request.direction
                it[status] = request.status
                it[createdAt] = request.createdAt
                it[updatedAt] = request.updatedAt
            }
        }
    }

    fun replaceConversations(ownerUserId: String, conversations: List<ConversationDto>) = tx {
        ConversationsTable.deleteWhere { ConversationsTable.ownerUserId eq ownerUserId }
        conversations.forEach { conversation ->
            ConversationsTable.insert {
                it[ConversationsTable.ownerUserId] = ownerUserId
                it[conversationId] = conversation.conversationId
                it[peerUserId] = conversation.peerUserId
                it[title] = conversation.title
                it[avatarUrl] = conversation.avatarUrl
                it[lastMessagePreview] = conversation.lastMessagePreview
                it[lastMessageAt] = conversation.lastMessageAt
                it[unreadCount] = conversation.unreadCount
                it[updatedAt] = conversation.updatedAt
            }
        }
    }

    fun replaceMessages(ownerUserId: String, conversationId: String, messages: List<MessageDto>) = tx {
        MessagesTable.deleteWhere {
            (MessagesTable.ownerUserId eq ownerUserId) and (MessagesTable.conversationId eq conversationId)
        }
        messages.forEach { message ->
            val attachment = message.attachment
            val attachmentId = attachment?.fileId
            if (attachment != null && attachmentId != null) {
                upsertAttachment(ownerUserId, attachmentId, attachment, preserveLocalPath = true)
            }
            MessagesTable.insert {
                it[MessagesTable.ownerUserId] = ownerUserId
                it[serverMessageId] = message.messageId
                it[clientMessageId] = message.clientMessageId
                it[MessagesTable.conversationId] = message.conversationId
                it[senderUserId] = message.senderUserId
                it[receiverUserId] = message.receiverUserId
                it[type] = message.type
                it[textBody] = message.textBody
                it[MessagesTable.attachmentId] = attachmentId
                it[createdAt] = message.createdAt
                it[deliveredAt] = message.deliveredAt
                it[readAt] = message.readAt
                it[seq] = message.seq
            }
        }
    }

    fun updateAttachmentLocalPath(ownerUserId: String, fileId: String, localPath: String) = tx {
        AttachmentsTable.update({
            (AttachmentsTable.ownerUserId eq ownerUserId) and (AttachmentsTable.fileId eq fileId)
        }) {
            it[AttachmentsTable.localPath] = localPath
        }
    }

    fun getAttachment(ownerUserId: String, fileId: String): DesktopAttachment? = tx {
        AttachmentsTable.selectAll()
            .where { (AttachmentsTable.ownerUserId eq ownerUserId) and (AttachmentsTable.fileId eq fileId) }
            .singleOrNull()
            ?.toAttachment()
    }

    fun getUnreadServerIds(ownerUserId: String, conversationId: String): List<String> = tx {
        MessagesTable.selectAll()
            .where {
                (MessagesTable.ownerUserId eq ownerUserId) and
                    (MessagesTable.conversationId eq conversationId) and
                    (MessagesTable.receiverUserId eq ownerUserId) and
                    MessagesTable.readAt.isNull()
            }
            .map { it[MessagesTable.serverMessageId] }
    }

    fun getFriends(ownerUserId: String): List<DesktopFriend> = tx {
        FriendsTable.selectAll()
            .where { FriendsTable.ownerUserId eq ownerUserId }
            .orderBy(FriendsTable.updatedAt, SortOrder.DESC)
            .map { row ->
                DesktopFriend(
                    userId = row[FriendsTable.friendUserId],
                    displayName = row[FriendsTable.displayName],
                    avatarUrl = row[FriendsTable.avatarUrl],
                    alias = row[FriendsTable.alias],
                    updatedAt = row[FriendsTable.updatedAt]
                )
            }
    }

    fun getFriendRequests(ownerUserId: String): List<DesktopFriendRequest> = tx {
        FriendRequestsTable.selectAll()
            .where { FriendRequestsTable.ownerUserId eq ownerUserId }
            .orderBy(FriendRequestsTable.updatedAt, SortOrder.DESC)
            .map { row ->
                DesktopFriendRequest(
                    requestId = row[FriendRequestsTable.requestId],
                    peerUserId = row[FriendRequestsTable.peerUserId],
                    peerDisplayName = row[FriendRequestsTable.peerDisplayName],
                    message = row[FriendRequestsTable.message],
                    avatarUrl = row[FriendRequestsTable.avatarUrl],
                    direction = row[FriendRequestsTable.direction],
                    status = row[FriendRequestsTable.status],
                    createdAt = row[FriendRequestsTable.createdAt],
                    updatedAt = row[FriendRequestsTable.updatedAt]
                )
            }
    }

    fun getConversations(ownerUserId: String): List<DesktopConversation> = tx {
        ConversationsTable.selectAll()
            .where { ConversationsTable.ownerUserId eq ownerUserId }
            .orderBy(ConversationsTable.updatedAt, SortOrder.DESC)
            .map { row ->
                DesktopConversation(
                    conversationId = row[ConversationsTable.conversationId],
                    peerUserId = row[ConversationsTable.peerUserId],
                    title = row[ConversationsTable.title],
                    avatarUrl = row[ConversationsTable.avatarUrl],
                    lastMessagePreview = row[ConversationsTable.lastMessagePreview],
                    lastMessageAt = row[ConversationsTable.lastMessageAt],
                    unreadCount = row[ConversationsTable.unreadCount],
                    updatedAt = row[ConversationsTable.updatedAt]
                )
            }
    }

    fun getMessages(ownerUserId: String, conversationId: String): List<DesktopMessage> = tx {
        MessagesTable.selectAll()
            .where {
                (MessagesTable.ownerUserId eq ownerUserId) and (MessagesTable.conversationId eq conversationId)
            }
            .orderBy(MessagesTable.createdAt, SortOrder.ASC)
            .map { row ->
                DesktopMessage(
                    serverMessageId = row[MessagesTable.serverMessageId],
                    clientMessageId = row[MessagesTable.clientMessageId],
                    conversationId = row[MessagesTable.conversationId],
                    senderUserId = row[MessagesTable.senderUserId],
                    receiverUserId = row[MessagesTable.receiverUserId],
                    type = row[MessagesTable.type],
                    textBody = row[MessagesTable.textBody],
                    createdAt = row[MessagesTable.createdAt],
                    deliveredAt = row[MessagesTable.deliveredAt],
                    readAt = row[MessagesTable.readAt],
                    seq = row[MessagesTable.seq],
                    attachment = row[MessagesTable.attachmentId]?.let { attachmentId ->
                        AttachmentsTable.selectAll()
                            .where {
                                (AttachmentsTable.ownerUserId eq ownerUserId) and
                                    (AttachmentsTable.fileId eq attachmentId)
                            }
                            .singleOrNull()
                            ?.toAttachment()
                    },
                    voiceListened = VoicePlaybackStatesTable.selectAll()
                        .where {
                            (VoicePlaybackStatesTable.ownerUserId eq ownerUserId) and
                                (VoicePlaybackStatesTable.messageId eq row[MessagesTable.serverMessageId])
                        }
                        .singleOrNull() != null
                )
            }
    }

    fun markVoiceListened(ownerUserId: String, messageId: String) = tx {
        VoicePlaybackStatesTable.insertIgnore {
            it[VoicePlaybackStatesTable.ownerUserId] = ownerUserId
            it[VoicePlaybackStatesTable.messageId] = messageId
            it[listenedAt] = System.currentTimeMillis()
        }
    }

    fun getLastSeq(ownerUserId: String): Long = tx {
        SyncStateTable.selectAll()
            .where { SyncStateTable.ownerUserId eq ownerUserId }
            .singleOrNull()
            ?.get(SyncStateTable.lastSeq)
            ?: 0L
    }

    fun setLastSeq(ownerUserId: String, seq: Long) = tx {
        val updated = SyncStateTable.update({ SyncStateTable.ownerUserId eq ownerUserId }) {
            it[lastSeq] = seq
            it[updatedAt] = System.currentTimeMillis()
        }
        if (updated == 0) {
            SyncStateTable.insert {
                it[SyncStateTable.ownerUserId] = ownerUserId
                it[lastSeq] = seq
                it[updatedAt] = System.currentTimeMillis()
            }
        }
    }

    private fun upsertAttachment(
        ownerUserId: String,
        fileId: String,
        attachment: AttachmentDto,
        preserveLocalPath: Boolean
    ) {
        val existingLocalPath = if (preserveLocalPath) {
            AttachmentsTable.selectAll()
                .where {
                    (AttachmentsTable.ownerUserId eq ownerUserId) and
                        (AttachmentsTable.fileId eq fileId)
                }
                .singleOrNull()
                ?.get(AttachmentsTable.localPath)
        } else {
            null
        }
        val updated = AttachmentsTable.update({
            (AttachmentsTable.ownerUserId eq ownerUserId) and (AttachmentsTable.fileId eq fileId)
        }) {
            it[AttachmentsTable.remoteUrl] = attachment.url
            it[fileName] = attachment.fileName
            it[mimeType] = attachment.mimeType
            it[sizeBytes] = attachment.size
            it[thumbnailUrl] = attachment.thumbnailUrl
            it[durationMs] = attachment.durationMs
            it[width] = attachment.width
            it[height] = attachment.height
            if (!preserveLocalPath || existingLocalPath == null) {
                it[localPath] = null
            }
        }
        if (updated == 0) {
            AttachmentsTable.insert {
                it[AttachmentsTable.ownerUserId] = ownerUserId
                it[AttachmentsTable.fileId] = fileId
                it[fileName] = attachment.fileName
                it[mimeType] = attachment.mimeType
                it[remoteUrl] = attachment.url
                it[thumbnailUrl] = attachment.thumbnailUrl
                it[sizeBytes] = attachment.size
                it[durationMs] = attachment.durationMs
                it[width] = attachment.width
                it[height] = attachment.height
                it[localPath] = existingLocalPath
            }
        }
    }

    private fun ResultRow.toAttachment(): DesktopAttachment {
        return DesktopAttachment(
            attachmentId = this[AttachmentsTable.fileId],
            fileId = this[AttachmentsTable.fileId],
            fileName = this[AttachmentsTable.fileName],
            mimeType = this[AttachmentsTable.mimeType],
            remoteUrl = this[AttachmentsTable.remoteUrl],
            thumbnailUrl = this[AttachmentsTable.thumbnailUrl],
            localPath = this[AttachmentsTable.localPath],
            size = this[AttachmentsTable.sizeBytes],
            durationMs = this[AttachmentsTable.durationMs]
        )
    }

    private fun <T> tx(block: () -> T): T = transaction(database) { block() }
}

private object FriendsTable : Table("desktop_friends") {
    val ownerUserId = varchar("owner_user_id", 64)
    val friendUserId = varchar("friend_user_id", 64)
    val displayName = varchar("display_name", 128)
    val avatarUrl = varchar("avatar_url", 512).nullable()
    val alias = varchar("alias", 128).nullable()
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(ownerUserId, friendUserId)
}

private object FriendRequestsTable : Table("desktop_friend_requests") {
    val ownerUserId = varchar("owner_user_id", 64)
    val requestId = varchar("request_id", 64)
    val peerUserId = varchar("peer_user_id", 64)
    val peerDisplayName = varchar("peer_display_name", 128)
    val message = text("message").nullable()
    val avatarUrl = varchar("avatar_url", 512).nullable()
    val direction = varchar("direction", 16)
    val status = varchar("status", 16)
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(ownerUserId, requestId)
}

private object ConversationsTable : Table("desktop_conversations") {
    val ownerUserId = varchar("owner_user_id", 64)
    val conversationId = varchar("conversation_id", 128)
    val peerUserId = varchar("peer_user_id", 64)
    val title = varchar("title", 128)
    val avatarUrl = varchar("avatar_url", 512).nullable()
    val lastMessagePreview = text("last_message_preview")
    val lastMessageAt = long("last_message_at")
    val unreadCount = integer("unread_count")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(ownerUserId, conversationId)
}

private object AttachmentsTable : Table("desktop_attachments") {
    val ownerUserId = varchar("owner_user_id", 64)
    val fileId = varchar("file_id", 64)
    val fileName = varchar("file_name", 255)
    val mimeType = varchar("mime_type", 128)
    val remoteUrl = text("remote_url")
    val thumbnailUrl = text("thumbnail_url").nullable()
    val sizeBytes = long("size_bytes")
    val localPath = text("local_path").nullable()
    val durationMs = long("duration_ms").nullable()
    val width = integer("width").nullable()
    val height = integer("height").nullable()
    override val primaryKey = PrimaryKey(ownerUserId, fileId)
}

private object MessagesTable : Table("desktop_messages") {
    val ownerUserId = varchar("owner_user_id", 64)
    val serverMessageId = varchar("server_message_id", 64)
    val clientMessageId = varchar("client_message_id", 64).nullable()
    val conversationId = varchar("conversation_id", 128)
    val senderUserId = varchar("sender_user_id", 64)
    val receiverUserId = varchar("receiver_user_id", 64)
    val type = varchar("type", 16)
    val textBody = text("text_body").nullable()
    val attachmentId = varchar("attachment_id", 64).nullable()
    val createdAt = long("created_at")
    val deliveredAt = long("delivered_at").nullable()
    val readAt = long("read_at").nullable()
    val seq = long("seq").nullable()
    override val primaryKey = PrimaryKey(ownerUserId, serverMessageId)
}

private object SyncStateTable : Table("desktop_sync_state") {
    val ownerUserId = varchar("owner_user_id", 64)
    val lastSeq = long("last_seq")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(ownerUserId)
}

private object VoicePlaybackStatesTable : Table("desktop_voice_playback_states") {
    val ownerUserId = varchar("owner_user_id", 64)
    val messageId = varchar("message_id", 64)
    val listenedAt = long("listened_at")
    override val primaryKey = PrimaryKey(ownerUserId, messageId)
}
