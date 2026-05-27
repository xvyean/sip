package com.example.sip0.messaging.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

object SocketEventTypes {
    const val FRIEND_REQUESTED = "friend.requested"
    const val FRIEND_ACCEPTED = "friend.accepted"
    const val MESSAGE_CREATED = "message.created"
    const val MESSAGE_DELIVERED = "message.delivered"
    const val MESSAGE_READ = "message.read"
    const val CONVERSATION_DELETED = "conversation.deleted"
    const val SYNC_REQUIRED = "sync.required"
    const val GROUP_CREATED = "group_created"
    const val GROUP_MESSAGE_CREATED = "group_message_created"
    const val GROUP_CALL_CREATE = "group_call_create"
    const val GROUP_CALL_INVITE = "group_call_invite"
    const val GROUP_CALL_RINGING = "group_call_ringing"
    const val GROUP_CALL_JOIN = "group_call_join"
    const val GROUP_CALL_LEAVE = "group_call_leave"
    const val GROUP_CALL_REJECT = "group_call_reject"
    const val GROUP_CALL_IGNORE = "group_call_ignore"
    const val GROUP_CALL_MEMBER_UPDATE = "group_call_member_update"
    const val GROUP_CALL_MEDIA_UPDATE = "group_call_media_update"
    const val GROUP_CALL_END = "group_call_end"
}

@Serializable
data class AuthSessionRequest(
    val sipUserId: String,
    val password: String,
    val deviceId: String
)

@Serializable
data class UserProfileDto(
    val userId: String,
    val displayName: String,
    val avatarUrl: String? = null
)

@Serializable
data class AuthSessionResponse(
    val accessToken: String,
    val refreshToken: String,
    val wsUrl: String? = null,
    val userProfile: UserProfileDto,
    val lastSyncSeq: Long = 0L
)

@Serializable
data class FriendDto(
    val userId: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val alias: String? = null,
    val updatedAt: Long
)

@Serializable
data class FriendRequestDto(
    val requestId: String,
    val peerUserId: String,
    val peerDisplayName: String,
    val message: String? = null,
    val avatarUrl: String? = null,
    val direction: String,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class SendFriendRequestRequest(
    val targetUserId: String,
    val message: String? = null
)

@Serializable
data class AttachmentDto(
    val fileId: String,
    val url: String,
    val thumbnailUrl: String? = null,
    val mimeType: String,
    val fileName: String,
    val size: Long,
    val durationMs: Long? = null,
    val width: Int? = null,
    val height: Int? = null
)

@Serializable
data class ConversationDto(
    val conversationId: String,
    val peerUserId: String,
    val title: String,
    val avatarUrl: String? = null,
    val lastMessagePreview: String = "",
    val lastMessageAt: Long = 0L,
    val unreadCount: Int = 0,
    val updatedAt: Long = 0L,
    val conversationType: String = "DIRECT",
    val groupId: String? = null,
    val memberCount: Int? = null
)

@Serializable
data class MessageDto(
    val messageId: String,
    val clientMessageId: String? = null,
    val conversationId: String,
    val senderUserId: String,
    val receiverUserId: String,
    val type: String,
    val textBody: String? = null,
    val attachment: AttachmentDto? = null,
    val createdAt: Long,
    val deliveredAt: Long? = null,
    val readAt: Long? = null,
    val seq: Long? = null,
    val conversationType: String = "DIRECT",
    val groupId: String? = null
)

@Serializable
data class SendTextMessageRequest(
    val clientMessageId: String,
    val conversationId: String,
    val receiverUserId: String,
    val text: String
)

@Serializable
data class SendFileMessageRequest(
    val clientMessageId: String,
    val conversationId: String,
    val receiverUserId: String,
    val type: String,
    val fileId: String,
    val textBody: String? = null
)

@Serializable
data class CreateGroupRequest(
    val name: String,
    val memberUserIds: List<String>
)

@Serializable
data class AddGroupMembersRequest(
    val memberUserIds: List<String>
)

@Serializable
data class GroupMemberDto(
    val groupId: String,
    val userId: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val role: String,
    val state: String = "ACTIVE",
    val joinedAt: Long,
    val updatedAt: Long
)

@Serializable
data class GroupDto(
    val groupId: String,
    val conversationId: String,
    val name: String,
    val avatarUrl: String? = null,
    val ownerUserId: String,
    val members: List<GroupMemberDto> = emptyList(),
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class SendGroupTextMessageRequest(
    val clientMessageId: String,
    val text: String
)

@Serializable
data class SendGroupFileMessageRequest(
    val clientMessageId: String,
    val type: String,
    val fileId: String,
    val textBody: String? = null
)

@Serializable
data class MediaEndpointDto(
    val userId: String,
    val ip: String,
    val audioPort: Int,
    val videoPort: Int,
    val audioPayloadType: Int = 0,
    val videoPayloadType: Int = 96,
    val hasAudio: Boolean = true,
    val hasVideo: Boolean = true,
    val updatedAt: Long = 0L
)

@Serializable
data class LiveKitJoinInfoDto(
    val roomName: String,
    val participantIdentity: String,
    val liveKitUrl: String,
    val joinToken: String? = null
)

@Serializable
data class CreateGroupCallRequest(
    val endpoint: MediaEndpointDto,
    val invitedUserIds: List<String>? = null
)

@Serializable
data class JoinGroupCallRequest(
    val endpoint: MediaEndpointDto
)

@Serializable
data class InviteGroupCallParticipantsRequest(
    val userIds: List<String>
)

@Serializable
data class UpdateGroupCallMediaStateRequest(
    val micEnabled: Boolean,
    val cameraEnabled: Boolean,
    val endpoint: MediaEndpointDto? = null
)

@Serializable
data class GroupCallParticipantDto(
    val callId: String,
    val userId: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val state: String,
    val endpoint: MediaEndpointDto? = null,
    val micEnabled: Boolean = true,
    val cameraEnabled: Boolean = true,
    val joinedAt: Long? = null,
    val leftAt: Long? = null,
    val updatedAt: Long
)

@Serializable
data class GroupCallSessionDto(
    val callId: String,
    val groupId: String,
    val conversationId: String,
    val groupTitle: String,
    val initiatorUserId: String,
    val mediaType: String = "VIDEO",
    val status: String,
    val participants: List<GroupCallParticipantDto> = emptyList(),
    val createdAt: Long,
    val startedAt: Long? = null,
    val endedAt: Long? = null,
    val expiresAt: Long,
    val liveKit: LiveKitJoinInfoDto? = null
)

@Serializable
data class MarkReadRequest(
    val conversationId: String,
    val messageIds: List<String>
)

@Serializable
data class ApiAckDto(
    val success: Boolean = true,
    val message: String? = null
)

@Serializable
data class SyncResponse(
    val events: List<SocketEnvelopeDto> = emptyList()
)

@Serializable
data class SocketEnvelopeDto(
    val type: String,
    val seq: Long,
    val payload: JsonObject? = null,
    val actorUserId: String? = null,
    val serverTime: Long? = null,
    val changedUserIds: List<String> = emptyList(),
    val reason: String? = null,
    val deviceId: String? = null,
    val participantInstanceId: String? = null
)

@Serializable
data class DeliveryReceiptPayload(
    val localMessageId: String? = null,
    val clientMessageId: String? = null,
    val serverMessageId: String? = null,
    val deliveredAt: Long? = null,
    val readAt: Long? = null
)

@Serializable
data class ConversationDeletedPayload(
    val conversationId: String
)

@Serializable
data class SyncRequiredPayload(
    @SerialName("sinceSeq")
    val sinceSeq: Long? = null
)
