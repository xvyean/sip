package com.example.sip0.messaging.server

import com.example.sip0.messaging.contract.SocketEnvelopeDto
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.dao.id.LongIdTable
import org.jetbrains.exposed.sql.Table
import java.io.File

data class FileRecord(
    val file: File,
    val fileName: String,
    val mimeType: String
)

data class OperationResult<T>(
    val response: T,
    val events: List<DirectedSocketEvent> = emptyList()
)

data class DirectedSocketEvent(
    val ownerUserId: String,
    val envelope: SocketEnvelopeDto
)

class ApiException(
    val status: HttpStatusCode,
    override val message: String
) : RuntimeException(message)

enum class FriendRequestStatusDb {
    PENDING,
    ACCEPTED,
    REJECTED
}

enum class GroupMemberRoleDb {
    OWNER,
    ADMIN,
    MEMBER
}

enum class GroupMemberStateDb {
    ACTIVE,
    REMOVED
}

enum class GroupCallStatusDb {
    ACTIVE,
    ENDED,
    EXPIRED
}

enum class GroupCallParticipantStateDb {
    INVITED,
    RINGING,
    JOINED,
    DECLINED,
    REJECTED,
    IGNORED,
    LEFT,
    DISCONNECTED,
    MISSED,
    FAILED
}

object UsersTable : Table("users") {
    val userId = varchar("user_id", 64)
    val displayName = varchar("display_name", 128)
    val avatarUrl = varchar("avatar_url", 512).nullable()
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(userId)
}

object SessionTokensTable : Table("session_tokens") {
    val accessToken = varchar("access_token", 128)
    val refreshToken = varchar("refresh_token", 128)
    val userId = varchar("user_id", 64)
    val deviceId = varchar("device_id", 128)
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(accessToken)
}

object FriendRequestsTable : Table("friend_requests") {
    val requestId = varchar("request_id", 64)
    val requesterUserId = varchar("requester_user_id", 64)
    val targetUserId = varchar("target_user_id", 64)
    val message = text("message").nullable()
    val status = varchar("status", 16)
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(requestId)
}

object FriendshipsTable : Table("friendships") {
    val ownerUserId = varchar("owner_user_id", 64)
    val friendUserId = varchar("friend_user_id", 64)
    val displayName = varchar("display_name", 128)
    val avatarUrl = varchar("avatar_url", 512).nullable()
    val alias = varchar("alias", 128).nullable()
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(ownerUserId, friendUserId)
}

object ConversationStatesTable : Table("conversation_states") {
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

object AttachmentsTable : Table("attachments") {
    val fileId = varchar("file_id", 64)
    val uploaderUserId = varchar("uploader_user_id", 64)
    val fileName = varchar("file_name", 255)
    val mimeType = varchar("mime_type", 128)
    val sizeBytes = long("size_bytes")
    val filePath = text("file_path")
    val publicUrl = text("public_url")
    val thumbnailUrl = text("thumbnail_url").nullable()
    val durationMs = long("duration_ms").nullable()
    val width = integer("width").nullable()
    val height = integer("height").nullable()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(fileId)
}

object MessagesTable : Table("messages") {
    val messageId = varchar("message_id", 64)
    val clientMessageId = varchar("client_message_id", 64).nullable()
    val conversationId = varchar("conversation_id", 128)
    val senderUserId = varchar("sender_user_id", 64)
    val receiverUserId = varchar("receiver_user_id", 64)
    val type = varchar("type", 16)
    val textBody = text("text_body").nullable()
    val attachmentFileId = varchar("attachment_file_id", 64).nullable()
    val createdAt = long("created_at")
    val deliveredAt = long("delivered_at").nullable()
    val readAt = long("read_at").nullable()
    override val primaryKey = PrimaryKey(messageId)
}

object GroupsTable : Table("groups") {
    val groupId = varchar("group_id", 64)
    val name = varchar("name", 128)
    val avatarUrl = varchar("avatar_url", 512).nullable()
    val ownerUserId = varchar("owner_user_id", 64)
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(groupId)
}

object GroupMembersTable : Table("group_members") {
    val groupId = varchar("group_id", 64)
    val userId = varchar("user_id", 64)
    val role = varchar("role", 16)
    val state = varchar("state", 16)
    val joinedAt = long("joined_at")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(groupId, userId)
}

object GroupMessagesTable : Table("group_messages") {
    val messageId = varchar("message_id", 64)
    val clientMessageId = varchar("client_message_id", 64).nullable()
    val groupId = varchar("group_id", 64)
    val conversationId = varchar("conversation_id", 128)
    val senderUserId = varchar("sender_user_id", 64)
    val type = varchar("type", 16)
    val textBody = text("text_body").nullable()
    val attachmentFileId = varchar("attachment_file_id", 64).nullable()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(messageId)
}

object GroupCallSessionsTable : Table("group_call_sessions") {
    val callId = varchar("call_id", 64)
    val groupId = varchar("group_id", 64)
    val conversationId = varchar("conversation_id", 128)
    val initiatorUserId = varchar("initiator_user_id", 64)
    val mediaType = varchar("media_type", 16)
    val status = varchar("status", 16)
    val createdAt = long("created_at")
    val startedAt = long("started_at").nullable()
    val endedAt = long("ended_at").nullable()
    val expiresAt = long("expires_at")
    override val primaryKey = PrimaryKey(callId)
}

object GroupCallParticipantsTable : Table("group_call_participants") {
    val callId = varchar("call_id", 64)
    val userId = varchar("user_id", 64)
    val state = varchar("state", 16)
    val mediaIp = varchar("media_ip", 64).nullable()
    val audioPort = integer("audio_port").nullable()
    val videoPort = integer("video_port").nullable()
    val audioPayloadType = integer("audio_payload_type").nullable()
    val videoPayloadType = integer("video_payload_type").nullable()
    val hasAudio = bool("has_audio").default(true)
    val hasVideo = bool("has_video").default(true)
    val micEnabled = bool("mic_enabled").default(true)
    val cameraEnabled = bool("camera_enabled").default(true)
    val joinedAt = long("joined_at").nullable()
    val leftAt = long("left_at").nullable()
    val updatedAt = long("updated_at")
    val participantInstanceId = varchar("participant_instance_id", 128).default("")
    override val primaryKey = PrimaryKey(callId, userId)
}

object SyncEventsTable : LongIdTable("sync_events") {
    val ownerUserId = varchar("owner_user_id", 64)
    val type = varchar("type", 64)
    val payloadJson = text("payload_json")
    val actorUserId = varchar("actor_user_id", 64).nullable()
    val reason = varchar("reason", 64).nullable()
    val changedUserIdsJson = text("changed_user_ids_json").default("[]")
    val deviceId = varchar("device_id", 128).nullable()
    val participantInstanceId = varchar("participant_instance_id", 128).nullable()
    val createdAt = long("created_at")
}
