package com.example.sip0.messaging.server

import com.example.sip0.messaging.contract.ApiAckDto
import com.example.sip0.messaging.contract.AttachmentDto
import com.example.sip0.messaging.contract.AuthSessionRequest
import com.example.sip0.messaging.contract.AuthSessionResponse
import com.example.sip0.messaging.contract.ConversationDto
import com.example.sip0.messaging.contract.CreateGroupCallRequest
import com.example.sip0.messaging.contract.CreateGroupRequest
import com.example.sip0.messaging.contract.DeliveryReceiptPayload
import com.example.sip0.messaging.contract.FriendDto
import com.example.sip0.messaging.contract.FriendRequestDto
import com.example.sip0.messaging.contract.GroupCallParticipantDto
import com.example.sip0.messaging.contract.GroupCallSessionDto
import com.example.sip0.messaging.contract.GroupDto
import com.example.sip0.messaging.contract.GroupMemberDto
import com.example.sip0.messaging.contract.InviteGroupCallParticipantsRequest
import com.example.sip0.messaging.contract.JoinGroupCallRequest
import com.example.sip0.messaging.contract.LiveKitJoinInfoDto
import com.example.sip0.messaging.contract.MarkReadRequest
import com.example.sip0.messaging.contract.MediaEndpointDto
import com.example.sip0.messaging.contract.MessageDto
import com.example.sip0.messaging.contract.SendFileMessageRequest
import com.example.sip0.messaging.contract.SendFriendRequestRequest
import com.example.sip0.messaging.contract.SendGroupFileMessageRequest
import com.example.sip0.messaging.contract.SendGroupTextMessageRequest
import com.example.sip0.messaging.contract.SendTextMessageRequest
import com.example.sip0.messaging.contract.SocketEnvelopeDto
import com.example.sip0.messaging.contract.SocketEventTypes
import com.example.sip0.messaging.contract.SyncResponse
import com.example.sip0.messaging.contract.UpdateGroupCallMediaStateRequest
import com.example.sip0.messaging.contract.UserProfileDto
import com.example.sip0.messaging.contract.directConversationIdFor
import com.example.sip0.messaging.contract.groupConversationIdFor
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.exceptions.ExposedSQLException
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.Op
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greater
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.insertAndGetId
import org.jetbrains.exposed.sql.or
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.nio.file.Path
import java.util.UUID

class MessagingRepository(
    dataDir: Path,
    private val json: Json,
    private val liveKitTokenService: LiveKitTokenService? = null
) {
    private val database = Database.connect("jdbc:sqlite:${dataDir.resolve("messaging.db")}")

    init {
        transaction(database) {
            SchemaUtils.createMissingTablesAndColumns(
                UsersTable,
                SessionTokensTable,
                FriendRequestsTable,
                FriendshipsTable,
                ConversationStatesTable,
                AttachmentsTable,
                MessagesTable,
                GroupsTable,
                GroupMembersTable,
                GroupMessagesTable,
                GroupCallSessionsTable,
                GroupCallParticipantsTable,
                SyncEventsTable
            )
            repairLegacyDuplicateActiveGroupCalls()
            exec(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS group_call_sessions_active_group_unique_idx
                ON group_call_sessions(group_id)
                WHERE status = 'ACTIVE'
                """.trimIndent()
            )
        }
    }

    fun createSession(
        request: AuthSessionRequest,
        wsUrl: String
    ): AuthSessionResponse = db {
        val userId = request.sipUserId.trim()
        if (userId.isBlank() || request.password.isBlank()) {
            throw ApiException(HttpStatusCode.BadRequest, "sipUserId and password are required")
        }

        val now = System.currentTimeMillis()
        val existing = UsersTable.selectAll().where { UsersTable.userId eq userId }.singleOrNull()
        if (existing == null) {
            UsersTable.insert {
                it[UsersTable.userId] = userId
                it[displayName] = userId
                it[avatarUrl] = null
                it[createdAt] = now
                it[updatedAt] = now
            }
        } else {
            UsersTable.update({ UsersTable.userId eq userId }) {
                it[updatedAt] = now
            }
        }

        val accessToken = UUID.randomUUID().toString()
        val refreshToken = UUID.randomUUID().toString()
        SessionTokensTable.insert {
            it[SessionTokensTable.accessToken] = accessToken
            it[SessionTokensTable.refreshToken] = refreshToken
            it[SessionTokensTable.userId] = request.sipUserId.trim()
            it[deviceId] = request.deviceId
            it[createdAt] = now
        }

        val user = userRow(userId)
        AuthSessionResponse(
            accessToken = accessToken,
            refreshToken = refreshToken,
            wsUrl = wsUrl,
            userProfile = UserProfileDto(
                userId = userId,
                displayName = user[UsersTable.displayName],
                avatarUrl = user[UsersTable.avatarUrl]
            ),
            lastSyncSeq = latestSequence()
        )
    }

    fun requireUserId(authorizationHeader: String?): String = db {
        val token = authorizationHeader
            ?.removePrefix("Bearer ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: throw ApiException(HttpStatusCode.Unauthorized, "Missing bearer token")

        SessionTokensTable.selectAll()
            .where { SessionTokensTable.accessToken eq token }
            .singleOrNull()
            ?.get(SessionTokensTable.userId)
            ?: throw ApiException(HttpStatusCode.Unauthorized, "Invalid bearer token")
    }

    fun listFriends(userId: String): List<FriendDto> = db {
        FriendshipsTable.selectAll()
            .where { FriendshipsTable.ownerUserId eq userId }
            .orderBy(FriendshipsTable.updatedAt, SortOrder.DESC)
            .map { row ->
                FriendDto(
                    userId = row[FriendshipsTable.friendUserId],
                    displayName = row[FriendshipsTable.displayName],
                    avatarUrl = row[FriendshipsTable.avatarUrl],
                    alias = row[FriendshipsTable.alias],
                    updatedAt = row[FriendshipsTable.updatedAt]
                )
            }
    }

    fun listFriendRequests(userId: String): List<FriendRequestDto> = db {
        FriendRequestsTable.selectAll()
            .where {
                (FriendRequestsTable.targetUserId eq userId) and
                    (FriendRequestsTable.status eq FriendRequestStatusDb.PENDING.name)
            }
            .orderBy(FriendRequestsTable.updatedAt, SortOrder.DESC)
            .map { row ->
                val requester = userRow(row[FriendRequestsTable.requesterUserId])
                FriendRequestDto(
                    requestId = row[FriendRequestsTable.requestId],
                    peerUserId = row[FriendRequestsTable.requesterUserId],
                    peerDisplayName = requester[UsersTable.displayName],
                    message = row[FriendRequestsTable.message],
                    avatarUrl = requester[UsersTable.avatarUrl],
                    direction = "INCOMING",
                    status = row[FriendRequestsTable.status],
                    createdAt = row[FriendRequestsTable.createdAt],
                    updatedAt = row[FriendRequestsTable.updatedAt]
                )
            }
    }

    fun sendFriendRequest(
        userId: String,
        request: SendFriendRequestRequest
    ): OperationResult<ApiAckDto> = db {
        val targetUserId = request.targetUserId.trim()
        if (targetUserId.isBlank()) {
            throw ApiException(HttpStatusCode.BadRequest, "targetUserId is required")
        }
        if (targetUserId == userId) {
            throw ApiException(HttpStatusCode.BadRequest, "Cannot add yourself")
        }
        requireUserExists(targetUserId)

        if (isFriend(userId, targetUserId)) {
            return@db OperationResult(ApiAckDto(message = "Already friends"))
        }

        val reversePending = FriendRequestsTable.selectAll()
            .where {
                (FriendRequestsTable.requesterUserId eq targetUserId) and
                    (FriendRequestsTable.targetUserId eq userId) and
                    (FriendRequestsTable.status eq FriendRequestStatusDb.PENDING.name)
            }
            .singleOrNull()
        if (reversePending != null) {
            return@db acceptFriendRequestInternal(userId, reversePending[FriendRequestsTable.requestId])
        }

        val samePending = FriendRequestsTable.selectAll()
            .where {
                (FriendRequestsTable.requesterUserId eq userId) and
                    (FriendRequestsTable.targetUserId eq targetUserId) and
                    (FriendRequestsTable.status eq FriendRequestStatusDb.PENDING.name)
            }
            .singleOrNull()
        if (samePending != null) {
            return@db OperationResult(ApiAckDto(message = "Request already pending"))
        }

        val now = System.currentTimeMillis()
        val requestId = UUID.randomUUID().toString()
        FriendRequestsTable.insert {
            it[FriendRequestsTable.requestId] = requestId
            it[requesterUserId] = userId
            it[FriendRequestsTable.targetUserId] = targetUserId
            it[message] = request.message?.trim()?.ifBlank { null }
            it[status] = FriendRequestStatusDb.PENDING.name
            it[createdAt] = now
            it[updatedAt] = now
        }

        val requester = userRow(userId)
        val event = appendEvent(
            ownerUserId = targetUserId,
            type = SocketEventTypes.FRIEND_REQUESTED,
            serializer = FriendRequestDto.serializer(),
            payload = FriendRequestDto(
                requestId = requestId,
                peerUserId = userId,
                peerDisplayName = requester[UsersTable.displayName],
                message = request.message?.trim()?.ifBlank { null },
                avatarUrl = requester[UsersTable.avatarUrl],
                direction = "INCOMING",
                status = FriendRequestStatusDb.PENDING.name,
                createdAt = now,
                updatedAt = now
            )
        )
        OperationResult(
            response = ApiAckDto(message = "Friend request sent"),
            events = listOf(event)
        )
    }

    fun acceptFriendRequest(userId: String, requestId: String): OperationResult<ApiAckDto> = db {
        acceptFriendRequestInternal(userId, requestId)
    }

    fun rejectFriendRequest(userId: String, requestId: String): ApiAckDto = db {
        val request = FriendRequestsTable.selectAll()
            .where {
                (FriendRequestsTable.requestId eq requestId) and
                    (FriendRequestsTable.targetUserId eq userId) and
                    (FriendRequestsTable.status eq FriendRequestStatusDb.PENDING.name)
            }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "Friend request not found")

        FriendRequestsTable.update({ FriendRequestsTable.requestId eq request[FriendRequestsTable.requestId] }) {
            it[status] = FriendRequestStatusDb.REJECTED.name
            it[updatedAt] = System.currentTimeMillis()
        }
        ApiAckDto(message = "Friend request rejected")
    }

    fun createGroup(
        userId: String,
        request: CreateGroupRequest
    ): OperationResult<GroupDto> = db {
        val name = request.name.trim()
        if (name.isBlank()) {
            throw ApiException(HttpStatusCode.BadRequest, "Group name is required")
        }
        val memberIds = (request.memberUserIds + userId)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        if (memberIds.size < 2) {
            throw ApiException(HttpStatusCode.BadRequest, "At least two members are required")
        }
        memberIds.forEach(::requireUserExists)

        val now = System.currentTimeMillis()
        val groupId = UUID.randomUUID().toString()
        GroupsTable.insert {
            it[GroupsTable.groupId] = groupId
            it[GroupsTable.name] = name
            it[avatarUrl] = null
            it[ownerUserId] = userId
            it[createdAt] = now
            it[updatedAt] = now
        }
        memberIds.forEach { memberId ->
            GroupMembersTable.insert {
                it[GroupMembersTable.groupId] = groupId
                it[GroupMembersTable.userId] = memberId
                it[role] = if (memberId == userId) GroupMemberRoleDb.OWNER.name else GroupMemberRoleDb.MEMBER.name
                it[state] = GroupMemberStateDb.ACTIVE.name
                it[joinedAt] = now
                it[updatedAt] = now
            }
        }

        val dto = groupDto(groupId)
        OperationResult(
            response = dto,
            events = dto.members.map { member ->
                appendEvent(
                    ownerUserId = member.userId,
                    type = SocketEventTypes.GROUP_CREATED,
                    serializer = GroupDto.serializer(),
                    payload = dto
                )
            }
        )
    }

    fun listGroups(userId: String): List<GroupDto> = db {
        GroupMembersTable.selectAll()
            .where {
                (GroupMembersTable.userId eq userId) and
                    (GroupMembersTable.state eq GroupMemberStateDb.ACTIVE.name)
            }
            .map { groupDto(it[GroupMembersTable.groupId]) }
            .sortedByDescending { it.updatedAt }
    }

    fun getGroup(userId: String, groupId: String): GroupDto = db {
        requireActiveGroupMember(groupId, userId)
        groupDto(groupId)
    }

    fun sendGroupTextMessage(
        userId: String,
        groupId: String,
        request: SendGroupTextMessageRequest
    ): OperationResult<MessageDto> = db {
        requireActiveGroupMember(groupId, userId)
        val text = request.text.trim()
        val clientMessageId = request.clientMessageId.trim()
        if (text.isBlank() || clientMessageId.isBlank()) {
            throw ApiException(HttpStatusCode.BadRequest, "clientMessageId and text are required")
        }

        val existing = GroupMessagesTable.selectAll()
            .where {
                (GroupMessagesTable.senderUserId eq userId) and
                    (GroupMessagesTable.clientMessageId eq clientMessageId)
            }
            .singleOrNull()
        if (existing != null) {
            return@db OperationResult(existing.toGroupMessageDto())
        }

        val now = System.currentTimeMillis()
        val messageId = UUID.randomUUID().toString()
        val conversationId = groupConversationIdFor(groupId)
        GroupMessagesTable.insert {
            it[GroupMessagesTable.messageId] = messageId
            it[GroupMessagesTable.clientMessageId] = clientMessageId
            it[GroupMessagesTable.groupId] = groupId
            it[GroupMessagesTable.conversationId] = conversationId
            it[senderUserId] = userId
            it[type] = "TEXT"
            it[textBody] = text
            it[attachmentFileId] = null
            it[createdAt] = now
        }
        GroupsTable.update({ GroupsTable.groupId eq groupId }) {
            it[updatedAt] = now
        }

        val members = activeGroupMemberIds(groupId)
        val events = members.map { memberId ->
            appendEventWithSeq(
                ownerUserId = memberId,
                type = SocketEventTypes.GROUP_MESSAGE_CREATED
            ) { seq ->
                json.encodeToJsonElement(
                    MessageDto.serializer(),
                    groupMessageRow(messageId).toGroupMessageDto(seq = seq)
                ).jsonObject
            }
        }
        OperationResult(
            response = groupMessageRow(messageId).toGroupMessageDto(seq = events.firstOrNull()?.envelope?.seq),
            events = events
        )
    }

    fun sendGroupFileMessage(
        userId: String,
        groupId: String,
        request: SendGroupFileMessageRequest
    ): OperationResult<MessageDto> = db {
        requireActiveGroupMember(groupId, userId)
        val clientMessageId = request.clientMessageId.trim()
        val messageType = request.type.trim().uppercase()
        if (clientMessageId.isBlank() || messageType.isBlank()) {
            throw ApiException(HttpStatusCode.BadRequest, "clientMessageId and type are required")
        }
        val attachment = attachmentRowOrNull(request.fileId)
            ?: throw ApiException(HttpStatusCode.NotFound, "Attachment not found")
        if (attachment[AttachmentsTable.uploaderUserId] != userId) {
            throw ApiException(HttpStatusCode.Forbidden, "Attachment does not belong to current user")
        }

        val existing = GroupMessagesTable.selectAll()
            .where {
                (GroupMessagesTable.senderUserId eq userId) and
                    (GroupMessagesTable.clientMessageId eq clientMessageId)
            }
            .singleOrNull()
        if (existing != null) {
            return@db OperationResult(existing.toGroupMessageDto())
        }

        val now = System.currentTimeMillis()
        val messageId = UUID.randomUUID().toString()
        val conversationId = groupConversationIdFor(groupId)
        GroupMessagesTable.insert {
            it[GroupMessagesTable.messageId] = messageId
            it[GroupMessagesTable.clientMessageId] = clientMessageId
            it[GroupMessagesTable.groupId] = groupId
            it[GroupMessagesTable.conversationId] = conversationId
            it[senderUserId] = userId
            it[type] = messageType
            it[textBody] = request.textBody?.trim()?.ifBlank { null }
            it[attachmentFileId] = attachment[AttachmentsTable.fileId]
            it[createdAt] = now
        }
        GroupsTable.update({ GroupsTable.groupId eq groupId }) {
            it[updatedAt] = now
        }

        val members = activeGroupMemberIds(groupId)
        val events = members.map { memberId ->
            appendEventWithSeq(
                ownerUserId = memberId,
                type = SocketEventTypes.GROUP_MESSAGE_CREATED
            ) { seq ->
                json.encodeToJsonElement(
                    MessageDto.serializer(),
                    groupMessageRow(messageId).toGroupMessageDto(seq = seq)
                ).jsonObject
            }
        }
        OperationResult(
            response = groupMessageRow(messageId).toGroupMessageDto(seq = events.firstOrNull()?.envelope?.seq),
            events = events
        )
    }

    fun createGroupCall(
        userId: String,
        groupId: String,
        request: CreateGroupCallRequest
    ): OperationResult<GroupCallSessionDto> = db {
        requireActiveGroupMember(groupId, userId)
        if (request.endpoint.userId != userId) {
            throw ApiException(HttpStatusCode.BadRequest, "endpoint userId must match current user")
        }
        expireActiveGroupCallIfNeeded(groupId)
        activeGroupCallRow(groupId)?.let {
            throw ApiException(HttpStatusCode.Conflict, "Group already has an active call")
        }

        val now = System.currentTimeMillis()
        val callId = UUID.randomUUID().toString()
        try {
            GroupCallSessionsTable.insert {
                it[GroupCallSessionsTable.callId] = callId
                it[GroupCallSessionsTable.groupId] = groupId
                it[conversationId] = groupConversationIdFor(groupId)
                it[initiatorUserId] = userId
                it[mediaType] = "VIDEO"
                it[status] = GroupCallStatusDb.ACTIVE.name
                it[createdAt] = now
                it[startedAt] = now
                it[endedAt] = null
                it[expiresAt] = now + GROUP_CALL_TTL_MS
            }
        } catch (error: ExposedSQLException) {
            if (error.isActiveGroupCallUniqueConflict()) {
                throw ApiException(HttpStatusCode.Conflict, "Group already has an active call")
            }
            throw error
        }
        val activeMemberIds = activeGroupMemberIds(groupId)
        val invitedUserIds = request.invitedUserIds
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && it != userId }
            ?.distinct()
            ?: activeMemberIds.filter { it != userId }
        invitedUserIds.forEach { targetUserId ->
            requireActiveGroupMember(groupId, targetUserId)
        }
        (listOf(userId) + invitedUserIds).distinct().forEach { memberId ->
            insertGroupCallParticipant(
                callId = callId,
                userId = memberId,
                state = if (memberId == userId) {
                    GroupCallParticipantStateDb.JOINED.name
                } else {
                    GroupCallParticipantStateDb.INVITED.name
                },
                endpoint = if (memberId == userId) request.endpoint else null,
                micEnabled = memberId == userId && request.endpoint.hasAudio,
                cameraEnabled = memberId == userId && request.endpoint.hasVideo,
                joinedAt = if (memberId == userId) now else null,
                now = now
            )
        }
        val dto = groupCallDto(callId)
        val responseDto = dto.withLiveKitJoinInfo(userId)
        OperationResult(
            response = responseDto,
            events = groupCallEvents(
                groupId = groupId,
                type = SocketEventTypes.GROUP_CALL_CREATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = (listOf(userId) + invitedUserIds).distinct(),
                reason = "created"
            ) +
                invitedUserIds.map { memberId ->
                    appendEvent(
                        ownerUserId = memberId,
                        type = SocketEventTypes.GROUP_CALL_INVITE,
                        serializer = GroupCallSessionDto.serializer(),
                        payload = dto,
                        actorUserId = userId,
                        changedUserIds = listOf(memberId),
                        reason = "invited"
                    )
                }
        )
    }

    fun activeGroupCall(userId: String, groupId: String): GroupCallSessionDto = db {
        requireActiveGroupMember(groupId, userId)
        val row = activeGroupCallRow(groupId)
            ?: throw ApiException(HttpStatusCode.NotFound, "No active group call")
        expireIfNeeded(row[GroupCallSessionsTable.callId])
        val refreshed = activeGroupCallRow(groupId)
            ?: throw ApiException(HttpStatusCode.NotFound, "No active group call")
        groupCallDto(refreshed[GroupCallSessionsTable.callId])
    }

    fun joinGroupCall(
        userId: String,
        callId: String,
        request: JoinGroupCallRequest
    ): OperationResult<GroupCallSessionDto> = db {
        if (request.endpoint.userId != userId) {
            throw ApiException(HttpStatusCode.BadRequest, "endpoint userId must match current user")
        }
        val session = requireActiveGroupCallParticipant(
            userId = userId,
            callId = callId,
            allowLeftParticipant = true,
            allowMissingParticipant = true
        )
        val participant = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.userId eq userId)
            }
            .singleOrNull()
        if (
            participant != null &&
            participant[GroupCallParticipantsTable.state] == GroupCallParticipantStateDb.JOINED.name &&
            participant.matchesMediaEndpoint(request.endpoint)
        ) {
            return@db OperationResult(response = groupCallDto(callId).withLiveKitJoinInfo(userId), events = emptyList())
        }
        val now = System.currentTimeMillis()
        val updated = GroupCallParticipantsTable.update({
            (GroupCallParticipantsTable.callId eq callId) and
                (GroupCallParticipantsTable.userId eq userId)
        }) {
            it[state] = GroupCallParticipantStateDb.JOINED.name
            it[mediaIp] = request.endpoint.ip
            it[audioPort] = request.endpoint.audioPort
            it[videoPort] = request.endpoint.videoPort
            it[audioPayloadType] = request.endpoint.audioPayloadType
            it[videoPayloadType] = request.endpoint.videoPayloadType
            it[hasAudio] = request.endpoint.hasAudio
            it[hasVideo] = request.endpoint.hasVideo
            it[micEnabled] = request.endpoint.hasAudio
            it[cameraEnabled] = request.endpoint.hasVideo
            it[joinedAt] = now
            it[leftAt] = null
            it[updatedAt] = now
        }
        if (updated == 0) {
            insertGroupCallParticipant(
                callId = callId,
                userId = userId,
                state = GroupCallParticipantStateDb.JOINED.name,
                endpoint = request.endpoint,
                micEnabled = request.endpoint.hasAudio,
                cameraEnabled = request.endpoint.hasVideo,
                joinedAt = now,
                now = now
            )
        }
        val dto = groupCallDto(callId)
        val responseDto = dto.withLiveKitJoinInfo(userId)
        OperationResult(
            response = responseDto,
            events = groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_JOIN,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = "joined"
            ) + groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_MEMBER_UPDATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = "joined"
            )
        )
    }

    fun markGroupCallRinging(userId: String, callId: String): OperationResult<GroupCallSessionDto> = db {
        val session = requireActiveGroupCallParticipant(userId, callId)
        val participant = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.userId eq userId)
            }
            .single()
        if (
            participant[GroupCallParticipantsTable.state] == GroupCallParticipantStateDb.JOINED.name ||
            participant[GroupCallParticipantsTable.state] == GroupCallParticipantStateDb.RINGING.name
        ) {
            return@db OperationResult(response = groupCallDto(callId), events = emptyList())
        }

        val now = System.currentTimeMillis()
        GroupCallParticipantsTable.update({
            (GroupCallParticipantsTable.callId eq callId) and
                (GroupCallParticipantsTable.userId eq userId)
        }) {
            it[state] = GroupCallParticipantStateDb.RINGING.name
            it[updatedAt] = now
        }
        val dto = groupCallDto(callId)
        OperationResult(
            response = dto,
            events = groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_RINGING,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = "ringing"
            ) + groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_MEMBER_UPDATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = "ringing"
            )
        )
    }

    fun inviteGroupCallParticipants(
        userId: String,
        callId: String,
        request: InviteGroupCallParticipantsRequest
    ): OperationResult<GroupCallSessionDto> = db {
        val session = requireActiveGroupCallParticipant(userId, callId)
        val caller = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.userId eq userId)
            }
            .single()
        if (caller[GroupCallParticipantsTable.state] != GroupCallParticipantStateDb.JOINED.name) {
            throw ApiException(HttpStatusCode.Conflict, "Only joined members can invite participants")
        }

        val targetUserIds = request.userIds.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (targetUserIds.isEmpty()) {
            throw ApiException(HttpStatusCode.BadRequest, "No participants to invite")
        }

        val groupId = session[GroupCallSessionsTable.groupId]
        val now = System.currentTimeMillis()
        val invitedUserIds = mutableListOf<String>()
        targetUserIds.forEach { targetUserId ->
            requireActiveGroupMember(groupId, targetUserId)
            val participant = GroupCallParticipantsTable.selectAll()
                .where {
                    (GroupCallParticipantsTable.callId eq callId) and
                        (GroupCallParticipantsTable.userId eq targetUserId)
                }
                .singleOrNull()
            val currentState = participant?.get(GroupCallParticipantsTable.state)
            if (currentState == GroupCallParticipantStateDb.JOINED.name ||
                currentState == GroupCallParticipantStateDb.INVITED.name ||
                currentState == GroupCallParticipantStateDb.RINGING.name
            ) {
                return@forEach
            }
            if (participant == null) {
                GroupCallParticipantsTable.insert {
                    it[GroupCallParticipantsTable.callId] = callId
                    it[GroupCallParticipantsTable.userId] = targetUserId
                    it[state] = GroupCallParticipantStateDb.INVITED.name
                    it[mediaIp] = null
                    it[audioPort] = null
                    it[videoPort] = null
                    it[audioPayloadType] = null
                    it[videoPayloadType] = null
                    it[hasAudio] = true
                    it[hasVideo] = true
                    it[micEnabled] = false
                    it[cameraEnabled] = false
                    it[joinedAt] = null
                    it[leftAt] = null
                    it[updatedAt] = now
                    it[participantInstanceId] = participantInstanceIdFor(callId, targetUserId)
                }
            } else {
                GroupCallParticipantsTable.update({
                    (GroupCallParticipantsTable.callId eq callId) and
                        (GroupCallParticipantsTable.userId eq targetUserId)
                }) {
                    it[state] = GroupCallParticipantStateDb.INVITED.name
                    it[mediaIp] = null
                    it[audioPort] = null
                    it[videoPort] = null
                    it[audioPayloadType] = null
                    it[videoPayloadType] = null
                    it[micEnabled] = false
                    it[cameraEnabled] = false
                    it[joinedAt] = null
                    it[leftAt] = null
                    it[updatedAt] = now
                }
            }
            invitedUserIds += targetUserId
        }

        val dto = groupCallDto(callId)
        if (invitedUserIds.isEmpty()) {
            return@db OperationResult(response = dto, events = emptyList())
        }
        OperationResult(
            response = dto,
            events = invitedUserIds.map { targetUserId ->
                appendEvent(
                    ownerUserId = targetUserId,
                    type = SocketEventTypes.GROUP_CALL_INVITE,
                    serializer = GroupCallSessionDto.serializer(),
                    payload = dto,
                    actorUserId = userId,
                    changedUserIds = listOf(targetUserId),
                    reason = "invited"
                )
            } + groupCallEvents(
                groupId = groupId,
                type = SocketEventTypes.GROUP_CALL_MEMBER_UPDATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = invitedUserIds,
                reason = "invited"
            )
        )
    }

    fun updateGroupCallMediaState(
        userId: String,
        callId: String,
        request: UpdateGroupCallMediaStateRequest
    ): OperationResult<GroupCallSessionDto> = db {
        val endpoint = request.endpoint
        if (endpoint != null && endpoint.userId != userId) {
            throw ApiException(HttpStatusCode.BadRequest, "endpoint userId must match current user")
        }
        val session = requireActiveGroupCallParticipant(userId, callId)
        val participant = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.userId eq userId)
            }
            .single()
        if (participant[GroupCallParticipantsTable.state] != GroupCallParticipantStateDb.JOINED.name) {
            throw ApiException(HttpStatusCode.Conflict, "Participant is not joined")
        }

        val now = System.currentTimeMillis()
        GroupCallParticipantsTable.update({
            (GroupCallParticipantsTable.callId eq callId) and
                (GroupCallParticipantsTable.userId eq userId)
        }) {
            it[micEnabled] = request.micEnabled
            it[cameraEnabled] = request.cameraEnabled
            endpoint?.let { endpoint ->
                it[mediaIp] = endpoint.ip
                it[audioPort] = endpoint.audioPort
                it[videoPort] = endpoint.videoPort
                it[audioPayloadType] = endpoint.audioPayloadType
                it[videoPayloadType] = endpoint.videoPayloadType
                it[hasAudio] = endpoint.hasAudio
                it[hasVideo] = endpoint.hasVideo
            }
            it[updatedAt] = now
        }
        val dto = groupCallDto(callId)
        val mediaReason = if (endpoint != null) "media_endpoint_updated" else "media_state_updated"
        OperationResult(
            response = dto,
            events = groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_MEDIA_UPDATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = mediaReason
            ) + groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_MEMBER_UPDATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = mediaReason
            )
        )
    }

    fun rejectGroupCall(userId: String, callId: String): OperationResult<GroupCallSessionDto> = db {
        val session = requireActiveGroupCallParticipant(userId, callId)
        val participant = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.userId eq userId)
            }
            .single()
        if (participant[GroupCallParticipantsTable.state] in rejectedGroupCallParticipantStates) {
            return@db OperationResult(response = groupCallDto(callId), events = emptyList())
        }
        val now = System.currentTimeMillis()
        GroupCallParticipantsTable.update({
            (GroupCallParticipantsTable.callId eq callId) and
                (GroupCallParticipantsTable.userId eq userId)
        }) {
            it[state] = GroupCallParticipantStateDb.REJECTED.name
            it[micEnabled] = false
            it[cameraEnabled] = false
            it[leftAt] = now
            it[updatedAt] = now
        }
        val dto = groupCallDto(callId)
        OperationResult(
            response = dto,
            events = groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_REJECT,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = "rejected"
            ) + groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_MEMBER_UPDATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = "rejected"
            )
        )
    }

    fun ignoreGroupCall(userId: String, callId: String): OperationResult<GroupCallSessionDto> = db {
        val session = requireActiveGroupCallParticipant(userId, callId)
        val participant = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.userId eq userId)
            }
            .single()
        if (participant[GroupCallParticipantsTable.state] == GroupCallParticipantStateDb.IGNORED.name) {
            return@db OperationResult(response = groupCallDto(callId), events = emptyList())
        }
        val now = System.currentTimeMillis()
        GroupCallParticipantsTable.update({
            (GroupCallParticipantsTable.callId eq callId) and
                (GroupCallParticipantsTable.userId eq userId)
        }) {
            it[state] = GroupCallParticipantStateDb.IGNORED.name
            it[micEnabled] = false
            it[cameraEnabled] = false
            it[leftAt] = now
            it[updatedAt] = now
        }
        val dto = groupCallDto(callId)
        OperationResult(
            response = dto,
            events = groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_IGNORE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = "ignored"
            ) + groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_MEMBER_UPDATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = "ignored"
            )
        )
    }

    fun leaveGroupCall(userId: String, callId: String): OperationResult<GroupCallSessionDto> = db {
        GroupCallSessionsTable.selectAll()
            .where { GroupCallSessionsTable.callId eq callId }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "Group call not found")
        expireIfNeeded(callId)
        val session = GroupCallSessionsTable.selectAll()
            .where { GroupCallSessionsTable.callId eq callId }
            .single()
        requireActiveGroupMember(session[GroupCallSessionsTable.groupId], userId)
        val participant = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.userId eq userId)
            }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.Forbidden, "Not a group call participant")
        val participantState = participant[GroupCallParticipantsTable.state]
        if (session[GroupCallSessionsTable.status] != GroupCallStatusDb.ACTIVE.name) {
            if (participantState == GroupCallParticipantStateDb.LEFT.name) {
                return@db OperationResult(response = groupCallDto(callId), events = emptyList())
            }
            throw ApiException(HttpStatusCode.Conflict, "Group call is not active")
        }
        if (participantState == GroupCallParticipantStateDb.LEFT.name) {
            return@db OperationResult(response = groupCallDto(callId), events = emptyList())
        }
        val now = System.currentTimeMillis()
        GroupCallParticipantsTable.update({
            (GroupCallParticipantsTable.callId eq callId) and
                (GroupCallParticipantsTable.userId eq userId)
        }) {
            it[state] = GroupCallParticipantStateDb.LEFT.name
            it[micEnabled] = false
            it[cameraEnabled] = false
            it[leftAt] = now
            it[updatedAt] = now
        }
        val joinedCount = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.state eq GroupCallParticipantStateDb.JOINED.name)
            }
            .count()
        if (joinedCount == 0L) {
            endGroupCallInternal(callId, now)
        }
        val dto = groupCallDto(callId)
        val eventType = if (dto.status == GroupCallStatusDb.ENDED.name) {
            SocketEventTypes.GROUP_CALL_END
        } else {
            SocketEventTypes.GROUP_CALL_LEAVE
        }
        val reason = if (eventType == SocketEventTypes.GROUP_CALL_END) "ended_after_all_left" else "left"
        OperationResult(
            response = dto,
            events = groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = eventType,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = reason
            ) + groupCallEvents(
                groupId = session[GroupCallSessionsTable.groupId],
                type = SocketEventTypes.GROUP_CALL_MEMBER_UPDATE,
                payload = dto,
                actorUserId = userId,
                changedUserIds = listOf(userId),
                reason = reason
            )
        )
    }

    fun endGroupCall(userId: String, callId: String): OperationResult<GroupCallSessionDto> = db {
        requireActiveGroupCallParticipant(userId, callId)
        throw ApiException(HttpStatusCode.Conflict, "Group call ends only after every joined member leaves")
    }

    fun listConversations(userId: String): List<ConversationDto> = db {
        val direct = ConversationStatesTable.selectAll()
            .where { ConversationStatesTable.ownerUserId eq userId }
            .map { row ->
                ConversationDto(
                    conversationId = row[ConversationStatesTable.conversationId],
                    peerUserId = row[ConversationStatesTable.peerUserId],
                    title = row[ConversationStatesTable.title],
                    avatarUrl = row[ConversationStatesTable.avatarUrl],
                    lastMessagePreview = row[ConversationStatesTable.lastMessagePreview],
                    lastMessageAt = row[ConversationStatesTable.lastMessageAt],
                    unreadCount = row[ConversationStatesTable.unreadCount],
                    updatedAt = row[ConversationStatesTable.updatedAt]
                )
            }
        val groups = GroupMembersTable.selectAll()
            .where {
                (GroupMembersTable.userId eq userId) and
                    (GroupMembersTable.state eq GroupMemberStateDb.ACTIVE.name)
            }
            .map { member ->
                val group = groupRow(member[GroupMembersTable.groupId])
                val groupId = group[GroupsTable.groupId]
                val lastMessage = latestGroupMessage(groupId)
                ConversationDto(
                    conversationId = groupConversationIdFor(groupId),
                    peerUserId = "",
                    title = group[GroupsTable.name],
                    avatarUrl = group[GroupsTable.avatarUrl],
                    lastMessagePreview = lastMessage?.let { row ->
                        previewFor(
                            type = row[GroupMessagesTable.type],
                            textBody = row[GroupMessagesTable.textBody],
                            attachment = row[GroupMessagesTable.attachmentFileId]?.let(::attachmentRowOrNull),
                            outgoing = row[GroupMessagesTable.senderUserId] == userId
                        )
                    } ?: "Group created",
                    lastMessageAt = lastMessage?.get(GroupMessagesTable.createdAt) ?: group[GroupsTable.createdAt],
                    unreadCount = 0,
                    updatedAt = maxOf(group[GroupsTable.updatedAt], lastMessage?.get(GroupMessagesTable.createdAt) ?: 0L),
                    conversationType = "GROUP",
                    groupId = groupId,
                    memberCount = activeGroupMemberIds(groupId).size
                )
            }
        (direct + groups).sortedByDescending { it.updatedAt }
    }

    fun listMessages(
        userId: String,
        conversationId: String,
        cursor: String?
    ): List<MessageDto> = db {
        if (conversationId.startsWith("group:")) {
            val groupId = conversationId.removePrefix("group:")
            requireActiveGroupMember(groupId, userId)
            val cursorCreatedAt = cursor?.let(::groupMessageCreatedAt)
            return@db GroupMessagesTable.selectAll()
                .where { buildGroupMessageScope(groupId, cursorCreatedAt) }
                .orderBy(GroupMessagesTable.createdAt, SortOrder.DESC)
                .limit(100)
                .map { row -> row.toGroupMessageDto() }
        }
        val cursorCreatedAt = cursor?.let(::messageCreatedAt)
        MessagesTable.selectAll()
            .where { buildMessageScope(userId, conversationId, cursorCreatedAt) }
            .orderBy(MessagesTable.createdAt, SortOrder.DESC)
            .limit(100)
            .map { row -> row.toMessageDto() }
    }

    fun saveAttachment(
        userId: String,
        fileName: String,
        mimeType: String,
        size: Long,
        storedPath: Path,
        publicBaseUrl: String,
        durationMs: Long? = null,
        width: Int? = null,
        height: Int? = null
    ): AttachmentDto = db {
        val fileId = storedPath.fileName.toString().substringBefore('_')
        val now = System.currentTimeMillis()
        val publicUrl = "$publicBaseUrl/v1/files/content/$fileId"
        AttachmentsTable.insert {
            it[AttachmentsTable.fileId] = fileId
            it[uploaderUserId] = userId
            it[AttachmentsTable.fileName] = fileName
            it[AttachmentsTable.mimeType] = mimeType
            it[sizeBytes] = size
            it[filePath] = storedPath.toString()
            it[AttachmentsTable.publicUrl] = publicUrl
            it[thumbnailUrl] = null
            it[AttachmentsTable.durationMs] = durationMs
            it[AttachmentsTable.width] = width
            it[AttachmentsTable.height] = height
            it[createdAt] = now
        }
        attachmentRow(fileId).toAttachmentDto()
    }

    fun getAttachmentMetadata(fileId: String): AttachmentDto? = db {
        attachmentRowOrNull(fileId)?.toAttachmentDto()
    }

    fun getAttachmentContent(fileId: String): FileRecord? = db {
        attachmentRowOrNull(fileId)?.let { row ->
            FileRecord(
                file = java.io.File(row[AttachmentsTable.filePath]),
                fileName = row[AttachmentsTable.fileName],
                mimeType = row[AttachmentsTable.mimeType]
            )
        }
    }

    fun sendTextMessage(
        userId: String,
        request: SendTextMessageRequest
    ): OperationResult<MessageDto> = db {
        val text = request.text.trim()
        if (text.isBlank()) {
            throw ApiException(HttpStatusCode.BadRequest, "text is required")
        }
        createOrReuseMessage(
            senderUserId = userId,
            receiverUserId = request.receiverUserId.trim(),
            clientMessageId = request.clientMessageId.trim(),
            requestedConversationId = request.conversationId.trim(),
            type = "TEXT",
            textBody = text,
            attachment = null
        )
    }

    fun sendFileMessage(
        userId: String,
        request: SendFileMessageRequest
    ): OperationResult<MessageDto> = db {
        val attachment = attachmentRowOrNull(request.fileId)
            ?: throw ApiException(HttpStatusCode.NotFound, "Attachment not found")
        if (attachment[AttachmentsTable.uploaderUserId] != userId) {
            throw ApiException(HttpStatusCode.Forbidden, "Attachment does not belong to current user")
        }
        createOrReuseMessage(
            senderUserId = userId,
            receiverUserId = request.receiverUserId.trim(),
            clientMessageId = request.clientMessageId.trim(),
            requestedConversationId = request.conversationId.trim(),
            type = request.type.trim().uppercase(),
            textBody = request.textBody?.trim()?.ifBlank { null },
            attachment = attachment
        )
    }

    fun markRead(
        userId: String,
        request: MarkReadRequest
    ): OperationResult<ApiAckDto> = db {
        if (request.messageIds.isEmpty()) {
            return@db OperationResult(ApiAckDto(message = "Nothing to mark read"))
        }

        val rows = MessagesTable.selectAll()
            .where {
                (MessagesTable.messageId inList request.messageIds) and
                    (MessagesTable.receiverUserId eq userId) and
                    (MessagesTable.conversationId eq request.conversationId) and
                    MessagesTable.readAt.isNull()
            }
            .toList()
        if (rows.isEmpty()) {
            return@db OperationResult(ApiAckDto(message = "Nothing to mark read"))
        }

        val now = System.currentTimeMillis()
        MessagesTable.update({
            (MessagesTable.messageId inList rows.map { it[MessagesTable.messageId] }) and
                (MessagesTable.receiverUserId eq userId)
        }) {
            it[readAt] = now
        }
        refreshConversationUnread(userId, request.conversationId, now)

        OperationResult(
            response = ApiAckDto(message = "Marked as read"),
            events = rows.map { row ->
                appendEvent(
                    ownerUserId = row[MessagesTable.senderUserId],
                    type = SocketEventTypes.MESSAGE_READ,
                    serializer = DeliveryReceiptPayload.serializer(),
                    payload = DeliveryReceiptPayload(
                        clientMessageId = row[MessagesTable.clientMessageId],
                        serverMessageId = row[MessagesTable.messageId],
                        readAt = now
                    )
                )
            }
        )
    }

    fun sync(userId: String, sinceSeq: Long): SyncResponse = db {
        SyncResponse(
            events = SyncEventsTable.selectAll()
                .where {
                    (SyncEventsTable.ownerUserId eq userId) and
                        (SyncEventsTable.id greater sinceSeq)
                }
                .orderBy(SyncEventsTable.id, SortOrder.ASC)
                .map { row ->
                    SocketEnvelopeDto(
                        type = row[SyncEventsTable.type],
                        seq = row[SyncEventsTable.id].value,
                        payload = json.parseToJsonElement(row[SyncEventsTable.payloadJson]).jsonObject,
                        actorUserId = row[SyncEventsTable.actorUserId],
                        serverTime = row[SyncEventsTable.createdAt],
                        changedUserIds = decodeChangedUserIds(row[SyncEventsTable.changedUserIdsJson]),
                        reason = row[SyncEventsTable.reason],
                        deviceId = row[SyncEventsTable.deviceId],
                        participantInstanceId = row[SyncEventsTable.participantInstanceId]
                    )
                }
        )
    }

    fun currentSequence(): Long = db { latestSequence() }

    private fun acceptFriendRequestInternal(
        userId: String,
        requestId: String
    ): OperationResult<ApiAckDto> {
        val request = FriendRequestsTable.selectAll()
            .where {
                (FriendRequestsTable.requestId eq requestId) and
                    (FriendRequestsTable.targetUserId eq userId) and
                    (FriendRequestsTable.status eq FriendRequestStatusDb.PENDING.name)
            }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "Friend request not found")

        val requesterId = request[FriendRequestsTable.requesterUserId]
        val now = System.currentTimeMillis()
        FriendRequestsTable.update({ FriendRequestsTable.requestId eq requestId }) {
            it[status] = FriendRequestStatusDb.ACCEPTED.name
            it[updatedAt] = now
        }
        upsertFriendshipPair(requesterId, userId, now)

        val requester = userRow(requesterId)
        val acceptor = userRow(userId)
        return OperationResult(
            response = ApiAckDto(message = "Friend request accepted"),
            events = listOf(
                appendEvent(
                    ownerUserId = requesterId,
                    type = SocketEventTypes.FRIEND_ACCEPTED,
                    serializer = FriendDto.serializer(),
                    payload = FriendDto(
                        userId = userId,
                        displayName = acceptor[UsersTable.displayName],
                        avatarUrl = acceptor[UsersTable.avatarUrl],
                        alias = null,
                        updatedAt = now
                    )
                ),
                appendEvent(
                    ownerUserId = userId,
                    type = SocketEventTypes.FRIEND_ACCEPTED,
                    serializer = FriendDto.serializer(),
                    payload = FriendDto(
                        userId = requesterId,
                        displayName = requester[UsersTable.displayName],
                        avatarUrl = requester[UsersTable.avatarUrl],
                        alias = null,
                        updatedAt = now
                    )
                )
            )
        )
    }

    private fun createOrReuseMessage(
        senderUserId: String,
        receiverUserId: String,
        clientMessageId: String,
        requestedConversationId: String,
        type: String,
        textBody: String?,
        attachment: ResultRow?
    ): OperationResult<MessageDto> {
        if (receiverUserId.isBlank() || clientMessageId.isBlank()) {
            throw ApiException(HttpStatusCode.BadRequest, "receiverUserId and clientMessageId are required")
        }
        requireUserExists(receiverUserId)

        val conversationId = directConversationIdFor(senderUserId, receiverUserId)
        if (requestedConversationId.isNotBlank() && requestedConversationId != conversationId) {
            throw ApiException(HttpStatusCode.BadRequest, "conversationId does not match participants")
        }

        val existing = MessagesTable.selectAll()
            .where {
                (MessagesTable.senderUserId eq senderUserId) and
                    (MessagesTable.clientMessageId eq clientMessageId)
            }
            .singleOrNull()
        if (existing != null) {
            return OperationResult(existing.toMessageDto())
        }

        val messageId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        MessagesTable.insert {
            it[MessagesTable.messageId] = messageId
            it[MessagesTable.clientMessageId] = clientMessageId
            it[MessagesTable.conversationId] = conversationId
            it[MessagesTable.senderUserId] = senderUserId
            it[MessagesTable.receiverUserId] = receiverUserId
            it[MessagesTable.type] = type
            it[MessagesTable.textBody] = textBody
            it[attachmentFileId] = attachment?.get(AttachmentsTable.fileId)
            it[createdAt] = now
            it[deliveredAt] = now
            it[readAt] = null
        }

        val messageRow = messageRow(messageId)
        val createdEvent = appendEventWithSeq(
            ownerUserId = receiverUserId,
            type = SocketEventTypes.MESSAGE_CREATED
        ) { seq ->
            json.encodeToJsonElement(
                MessageDto.serializer(),
                messageRow.toMessageDto(seq = seq)
            ).jsonObject
        }
        val deliveredEvent = appendEvent(
            ownerUserId = senderUserId,
            type = SocketEventTypes.MESSAGE_DELIVERED,
            serializer = DeliveryReceiptPayload.serializer(),
            payload = DeliveryReceiptPayload(
                clientMessageId = clientMessageId,
                serverMessageId = messageId,
                deliveredAt = now
            )
        )

        updateConversationState(
            ownerUserId = senderUserId,
            peerUserId = receiverUserId,
            conversationId = conversationId,
            preview = previewFor(type, textBody, attachment, outgoing = true),
            eventTime = now,
            unreadCount = unreadCount(senderUserId, conversationId)
        )
        updateConversationState(
            ownerUserId = receiverUserId,
            peerUserId = senderUserId,
            conversationId = conversationId,
            preview = previewFor(type, textBody, attachment, outgoing = false),
            eventTime = now,
            unreadCount = unreadCount(receiverUserId, conversationId)
        )

        return OperationResult(
            response = messageRow.toMessageDto(seq = deliveredEvent.envelope.seq),
            events = listOf(createdEvent, deliveredEvent)
        )
    }

    private fun updateConversationState(
        ownerUserId: String,
        peerUserId: String,
        conversationId: String,
        preview: String,
        eventTime: Long,
        unreadCount: Int
    ) {
        val peer = userRow(peerUserId)
        val updated = ConversationStatesTable.update({
            (ConversationStatesTable.ownerUserId eq ownerUserId) and
                (ConversationStatesTable.conversationId eq conversationId)
        }) {
            it[ConversationStatesTable.peerUserId] = peerUserId
            it[title] = peer[UsersTable.displayName]
            it[avatarUrl] = peer[UsersTable.avatarUrl]
            it[lastMessagePreview] = preview
            it[lastMessageAt] = eventTime
            it[ConversationStatesTable.unreadCount] = unreadCount
            it[updatedAt] = eventTime
        }
        if (updated == 0) {
            ConversationStatesTable.insert {
                it[ConversationStatesTable.ownerUserId] = ownerUserId
                it[ConversationStatesTable.conversationId] = conversationId
                it[ConversationStatesTable.peerUserId] = peerUserId
                it[title] = peer[UsersTable.displayName]
                it[avatarUrl] = peer[UsersTable.avatarUrl]
                it[lastMessagePreview] = preview
                it[lastMessageAt] = eventTime
                it[ConversationStatesTable.unreadCount] = unreadCount
                it[updatedAt] = eventTime
            }
        }
    }

    private fun refreshConversationUnread(ownerUserId: String, conversationId: String, updatedAt: Long) {
        ConversationStatesTable.update({
            (ConversationStatesTable.ownerUserId eq ownerUserId) and
                (ConversationStatesTable.conversationId eq conversationId)
        }) {
            it[unreadCount] = unreadCount(ownerUserId, conversationId)
            it[ConversationStatesTable.updatedAt] = updatedAt
        }
    }

    private fun unreadCount(ownerUserId: String, conversationId: String): Int {
        return MessagesTable.selectAll()
            .where {
                (MessagesTable.receiverUserId eq ownerUserId) and
                    (MessagesTable.conversationId eq conversationId) and
                    MessagesTable.readAt.isNull()
            }
            .count()
            .toInt()
    }

    private fun upsertFriendshipPair(userA: String, userB: String, now: Long) {
        val userARow = userRow(userA)
        val userBRow = userRow(userB)
        upsertFriendship(userA, userB, userBRow[UsersTable.displayName], userBRow[UsersTable.avatarUrl], now)
        upsertFriendship(userB, userA, userARow[UsersTable.displayName], userARow[UsersTable.avatarUrl], now)
    }

    private fun upsertFriendship(
        ownerUserId: String,
        friendUserId: String,
        displayName: String,
        avatarUrl: String?,
        now: Long
    ) {
        val updated = FriendshipsTable.update({
            (FriendshipsTable.ownerUserId eq ownerUserId) and
                (FriendshipsTable.friendUserId eq friendUserId)
        }) {
            it[FriendshipsTable.displayName] = displayName
            it[FriendshipsTable.avatarUrl] = avatarUrl
            it[updatedAt] = now
        }
        if (updated == 0) {
            FriendshipsTable.insert {
                it[FriendshipsTable.ownerUserId] = ownerUserId
                it[FriendshipsTable.friendUserId] = friendUserId
                it[FriendshipsTable.displayName] = displayName
                it[FriendshipsTable.avatarUrl] = avatarUrl
                it[alias] = null
                it[createdAt] = now
                it[updatedAt] = now
            }
        }
    }

    private fun previewFor(
        type: String,
        textBody: String?,
        attachment: ResultRow?,
        outgoing: Boolean
    ): String {
        val base = when (type.uppercase()) {
            "TEXT" -> textBody.orEmpty().ifBlank { "Text message" }
            "AUDIO" -> "Audio: ${attachment?.get(AttachmentsTable.fileName) ?: "voice"}"
            "VIDEO" -> "Video: ${attachment?.get(AttachmentsTable.fileName) ?: "clip"}"
            else -> "File: ${attachment?.get(AttachmentsTable.fileName) ?: "attachment"}"
        }
        return if (outgoing) "You: $base" else base
    }

    private fun buildMessageScope(
        userId: String,
        conversationId: String,
        cursorCreatedAt: Long?
    ): Op<Boolean> {
        val participants = (MessagesTable.senderUserId eq userId) or (MessagesTable.receiverUserId eq userId)
        val base = (MessagesTable.conversationId eq conversationId) and participants
        return if (cursorCreatedAt == null) {
            base
        } else {
            base and (MessagesTable.createdAt less cursorCreatedAt)
        }
    }

    private fun messageCreatedAt(messageId: String): Long? {
        return MessagesTable.selectAll()
            .where { MessagesTable.messageId eq messageId }
            .singleOrNull()
            ?.get(MessagesTable.createdAt)
    }

    private fun groupMessageCreatedAt(messageId: String): Long? {
        return GroupMessagesTable.selectAll()
            .where { GroupMessagesTable.messageId eq messageId }
            .singleOrNull()
            ?.get(GroupMessagesTable.createdAt)
    }

    private fun buildGroupMessageScope(groupId: String, cursorCreatedAt: Long?): Op<Boolean> {
        val base = GroupMessagesTable.groupId eq groupId
        return if (cursorCreatedAt == null) {
            base
        } else {
            base and (GroupMessagesTable.createdAt less cursorCreatedAt)
        }
    }

    private fun latestGroupMessage(groupId: String): ResultRow? {
        return GroupMessagesTable.selectAll()
            .where { GroupMessagesTable.groupId eq groupId }
            .orderBy(GroupMessagesTable.createdAt, SortOrder.DESC)
            .limit(1)
            .singleOrNull()
    }

    private fun activeGroupMemberIds(groupId: String): List<String> {
        return GroupMembersTable.selectAll()
            .where {
                (GroupMembersTable.groupId eq groupId) and
                    (GroupMembersTable.state eq GroupMemberStateDb.ACTIVE.name)
            }
            .map { it[GroupMembersTable.userId] }
    }

    private fun requireActiveGroupMember(groupId: String, userId: String) {
        val exists = GroupMembersTable.selectAll()
            .where {
                (GroupMembersTable.groupId eq groupId) and
                    (GroupMembersTable.userId eq userId) and
                    (GroupMembersTable.state eq GroupMemberStateDb.ACTIVE.name)
            }
            .singleOrNull() != null
        if (!exists) {
            throw ApiException(HttpStatusCode.Forbidden, "Not a group member")
        }
    }

    private fun groupRow(groupId: String): ResultRow {
        return GroupsTable.selectAll()
            .where { GroupsTable.groupId eq groupId }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "Group not found")
    }

    private fun groupDto(groupId: String): GroupDto {
        val group = groupRow(groupId)
        val members = GroupMembersTable.selectAll()
            .where { GroupMembersTable.groupId eq groupId }
            .orderBy(GroupMembersTable.joinedAt, SortOrder.ASC)
            .map { row ->
                val user = userRow(row[GroupMembersTable.userId])
                GroupMemberDto(
                    groupId = groupId,
                    userId = row[GroupMembersTable.userId],
                    displayName = user[UsersTable.displayName],
                    avatarUrl = user[UsersTable.avatarUrl],
                    role = row[GroupMembersTable.role],
                    state = row[GroupMembersTable.state],
                    joinedAt = row[GroupMembersTable.joinedAt],
                    updatedAt = row[GroupMembersTable.updatedAt]
                )
            }
        return GroupDto(
            groupId = groupId,
            conversationId = groupConversationIdFor(groupId),
            name = group[GroupsTable.name],
            avatarUrl = group[GroupsTable.avatarUrl],
            ownerUserId = group[GroupsTable.ownerUserId],
            members = members,
            createdAt = group[GroupsTable.createdAt],
            updatedAt = group[GroupsTable.updatedAt]
        )
    }

    private fun groupMessageRow(messageId: String): ResultRow {
        return GroupMessagesTable.selectAll()
            .where { GroupMessagesTable.messageId eq messageId }
            .single()
    }

    private fun ResultRow.toGroupMessageDto(seq: Long? = null): MessageDto {
        val attachment = this[GroupMessagesTable.attachmentFileId]?.let { attachmentRow(it).toAttachmentDto() }
        return MessageDto(
            messageId = this[GroupMessagesTable.messageId],
            clientMessageId = this[GroupMessagesTable.clientMessageId],
            conversationId = this[GroupMessagesTable.conversationId],
            senderUserId = this[GroupMessagesTable.senderUserId],
            receiverUserId = "",
            type = this[GroupMessagesTable.type],
            textBody = this[GroupMessagesTable.textBody],
            attachment = attachment,
            createdAt = this[GroupMessagesTable.createdAt],
            deliveredAt = this[GroupMessagesTable.createdAt],
            readAt = null,
            seq = seq,
            conversationType = "GROUP",
            groupId = this[GroupMessagesTable.groupId]
        )
    }

    private fun activeGroupCallRow(groupId: String): ResultRow? {
        return GroupCallSessionsTable.selectAll()
            .where {
                (GroupCallSessionsTable.groupId eq groupId) and
                    (GroupCallSessionsTable.status eq GroupCallStatusDb.ACTIVE.name)
            }
            .orderBy(GroupCallSessionsTable.createdAt, SortOrder.DESC)
            .limit(1)
            .singleOrNull()
    }

    private fun expireActiveGroupCallIfNeeded(groupId: String) {
        val activeCallId = activeGroupCallRow(groupId)
            ?.get(GroupCallSessionsTable.callId)
            ?: return
        expireIfNeeded(activeCallId)
    }

    private fun repairLegacyDuplicateActiveGroupCalls() {
        val duplicateCallIds = GroupCallSessionsTable.selectAll()
            .where { GroupCallSessionsTable.status eq GroupCallStatusDb.ACTIVE.name }
            .toList()
            .groupBy { it[GroupCallSessionsTable.groupId] }
            .values
            .flatMap { rows ->
                rows.sortedWith(
                    compareByDescending<ResultRow> { it[GroupCallSessionsTable.createdAt] }
                        .thenBy { it[GroupCallSessionsTable.callId] }
                ).drop(1)
            }
            .map { it[GroupCallSessionsTable.callId] }

        if (duplicateCallIds.isEmpty()) return

        val now = System.currentTimeMillis()
        GroupCallSessionsTable.update({ GroupCallSessionsTable.callId inList duplicateCallIds }) {
            it[status] = GroupCallStatusDb.ENDED.name
            it[endedAt] = now
        }
    }

    private fun requireActiveGroupCallParticipant(
        userId: String,
        callId: String,
        allowLeftParticipant: Boolean = false,
        allowMissingParticipant: Boolean = false
    ): ResultRow {
        val session = GroupCallSessionsTable.selectAll()
            .where { GroupCallSessionsTable.callId eq callId }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "Group call not found")
        expireIfNeeded(callId)
        val refreshed = GroupCallSessionsTable.selectAll()
            .where { GroupCallSessionsTable.callId eq callId }
            .single()
        if (refreshed[GroupCallSessionsTable.status] != GroupCallStatusDb.ACTIVE.name) {
            throw ApiException(HttpStatusCode.Conflict, "Group call is not active")
        }
        requireActiveGroupMember(refreshed[GroupCallSessionsTable.groupId], userId)
        val participant = GroupCallParticipantsTable.selectAll()
            .where {
                (GroupCallParticipantsTable.callId eq callId) and
                    (GroupCallParticipantsTable.userId eq userId)
            }
            .singleOrNull()
            ?: if (allowMissingParticipant) {
                return session
            } else {
                throw ApiException(HttpStatusCode.Forbidden, "Not a group call participant")
            }
        if (
            !allowLeftParticipant &&
            participant[GroupCallParticipantsTable.state] == GroupCallParticipantStateDb.LEFT.name
        ) {
            throw ApiException(HttpStatusCode.Conflict, "Participant already left")
        }
        return session
    }

    private fun insertGroupCallParticipant(
        callId: String,
        userId: String,
        state: String,
        endpoint: MediaEndpointDto?,
        micEnabled: Boolean,
        cameraEnabled: Boolean,
        joinedAt: Long?,
        now: Long
    ) {
        GroupCallParticipantsTable.insert {
            it[GroupCallParticipantsTable.callId] = callId
            it[GroupCallParticipantsTable.userId] = userId
            it[GroupCallParticipantsTable.state] = state
            it[mediaIp] = endpoint?.ip
            it[audioPort] = endpoint?.audioPort
            it[videoPort] = endpoint?.videoPort
            it[audioPayloadType] = endpoint?.audioPayloadType
            it[videoPayloadType] = endpoint?.videoPayloadType
            it[hasAudio] = endpoint?.hasAudio ?: true
            it[hasVideo] = endpoint?.hasVideo ?: true
            it[GroupCallParticipantsTable.micEnabled] = micEnabled
            it[GroupCallParticipantsTable.cameraEnabled] = cameraEnabled
            it[GroupCallParticipantsTable.joinedAt] = joinedAt
            it[leftAt] = null
            it[updatedAt] = now
            it[participantInstanceId] = participantInstanceIdFor(callId, userId)
        }
    }

    private fun participantInstanceIdFor(callId: String, userId: String): String {
        return "$callId:$userId"
    }

    private fun expireIfNeeded(callId: String) {
        val session = GroupCallSessionsTable.selectAll()
            .where { GroupCallSessionsTable.callId eq callId }
            .singleOrNull()
            ?: return
        if (
            session[GroupCallSessionsTable.status] == GroupCallStatusDb.ACTIVE.name &&
            session[GroupCallSessionsTable.expiresAt] < System.currentTimeMillis()
        ) {
            GroupCallSessionsTable.update({ GroupCallSessionsTable.callId eq callId }) {
                it[status] = GroupCallStatusDb.EXPIRED.name
                it[endedAt] = System.currentTimeMillis()
            }
        }
    }

    private fun endGroupCallInternal(callId: String, endedAt: Long) {
        GroupCallSessionsTable.update({ GroupCallSessionsTable.callId eq callId }) {
            it[status] = GroupCallStatusDb.ENDED.name
            it[GroupCallSessionsTable.endedAt] = endedAt
        }
    }

    private fun groupCallDto(callId: String): GroupCallSessionDto {
        val session = GroupCallSessionsTable.selectAll()
            .where { GroupCallSessionsTable.callId eq callId }
            .singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "Group call not found")
        val group = groupRow(session[GroupCallSessionsTable.groupId])
        val participants = GroupCallParticipantsTable.selectAll()
            .where { GroupCallParticipantsTable.callId eq callId }
            .orderBy(GroupCallParticipantsTable.updatedAt, SortOrder.ASC)
            .map { row ->
                val user = userRow(row[GroupCallParticipantsTable.userId])
                GroupCallParticipantDto(
                    callId = callId,
                    userId = row[GroupCallParticipantsTable.userId],
                    displayName = user[UsersTable.displayName],
                    avatarUrl = user[UsersTable.avatarUrl],
                    state = row[GroupCallParticipantsTable.state],
                    endpoint = row.toMediaEndpointOrNull(),
                    micEnabled = row[GroupCallParticipantsTable.micEnabled],
                    cameraEnabled = row[GroupCallParticipantsTable.cameraEnabled],
                    joinedAt = row[GroupCallParticipantsTable.joinedAt],
                    leftAt = row[GroupCallParticipantsTable.leftAt],
                    updatedAt = row[GroupCallParticipantsTable.updatedAt]
                )
            }
        return GroupCallSessionDto(
            callId = callId,
            groupId = session[GroupCallSessionsTable.groupId],
            conversationId = session[GroupCallSessionsTable.conversationId],
            groupTitle = group[GroupsTable.name],
            initiatorUserId = session[GroupCallSessionsTable.initiatorUserId],
            mediaType = session[GroupCallSessionsTable.mediaType],
            status = session[GroupCallSessionsTable.status],
            participants = participants,
            liveKit = liveKitTokenService?.joinInfo(
                callId = callId,
                participantIdentity = ""
            )?.let { info ->
                LiveKitJoinInfoDto(
                    roomName = info.roomName,
                    participantIdentity = "",
                    liveKitUrl = info.liveKitUrl,
                    joinToken = null
                )
            },
            createdAt = session[GroupCallSessionsTable.createdAt],
            startedAt = session[GroupCallSessionsTable.startedAt],
            endedAt = session[GroupCallSessionsTable.endedAt],
            expiresAt = session[GroupCallSessionsTable.expiresAt]
        )
    }

    private fun GroupCallSessionDto.withLiveKitJoinInfo(userId: String): GroupCallSessionDto {
        val info = liveKitTokenService?.joinInfo(
            callId = callId,
            participantIdentity = userId
        ) ?: return this
        return copy(
            liveKit = LiveKitJoinInfoDto(
                roomName = info.roomName,
                participantIdentity = info.participantIdentity,
                liveKitUrl = info.liveKitUrl,
                joinToken = info.joinToken
            )
        )
    }

    private fun ResultRow.toMediaEndpointOrNull(): MediaEndpointDto? {
        val ip = this[GroupCallParticipantsTable.mediaIp] ?: return null
        val audioPort = this[GroupCallParticipantsTable.audioPort] ?: return null
        val videoPort = this[GroupCallParticipantsTable.videoPort] ?: return null
        return MediaEndpointDto(
            userId = this[GroupCallParticipantsTable.userId],
            ip = ip,
            audioPort = audioPort,
            videoPort = videoPort,
            audioPayloadType = this[GroupCallParticipantsTable.audioPayloadType] ?: 0,
            videoPayloadType = this[GroupCallParticipantsTable.videoPayloadType] ?: 96,
            hasAudio = this[GroupCallParticipantsTable.hasAudio],
            hasVideo = this[GroupCallParticipantsTable.hasVideo],
            updatedAt = this[GroupCallParticipantsTable.updatedAt]
        )
    }

    private fun ResultRow.matchesMediaEndpoint(endpoint: MediaEndpointDto): Boolean {
        return this[GroupCallParticipantsTable.userId] == endpoint.userId &&
            this[GroupCallParticipantsTable.mediaIp] == endpoint.ip &&
            this[GroupCallParticipantsTable.audioPort] == endpoint.audioPort &&
            this[GroupCallParticipantsTable.videoPort] == endpoint.videoPort &&
            this[GroupCallParticipantsTable.audioPayloadType] == endpoint.audioPayloadType &&
            this[GroupCallParticipantsTable.videoPayloadType] == endpoint.videoPayloadType &&
            this[GroupCallParticipantsTable.hasAudio] == endpoint.hasAudio &&
            this[GroupCallParticipantsTable.hasVideo] == endpoint.hasVideo
    }

    private fun groupCallEvents(
        groupId: String,
        type: String,
        payload: GroupCallSessionDto,
        actorUserId: String? = null,
        changedUserIds: List<String> = emptyList(),
        reason: String? = null
    ): List<DirectedSocketEvent> {
        return activeGroupMemberIds(groupId).map { memberId ->
            appendEvent(
                ownerUserId = memberId,
                type = type,
                serializer = GroupCallSessionDto.serializer(),
                payload = payload,
                actorUserId = actorUserId,
                changedUserIds = changedUserIds,
                reason = reason
            )
        }
    }

    private fun attachmentRow(fileId: String): ResultRow {
        return attachmentRowOrNull(fileId)
            ?: throw ApiException(HttpStatusCode.NotFound, "Attachment not found")
    }

    private fun attachmentRowOrNull(fileId: String): ResultRow? {
        return AttachmentsTable.selectAll().where { AttachmentsTable.fileId eq fileId }.singleOrNull()
    }

    private fun messageRow(messageId: String): ResultRow {
        return MessagesTable.selectAll().where { MessagesTable.messageId eq messageId }.single()
    }

    private fun userRow(userId: String): ResultRow {
        return UsersTable.selectAll().where { UsersTable.userId eq userId }.singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "User $userId not found")
    }

    private fun requireUserExists(userId: String) {
        if (UsersTable.selectAll().where { UsersTable.userId eq userId }.singleOrNull() == null) {
            throw ApiException(HttpStatusCode.NotFound, "User $userId not found")
        }
    }

    private fun isFriend(userA: String, userB: String): Boolean {
        return FriendshipsTable.selectAll()
            .where {
                (FriendshipsTable.ownerUserId eq userA) and
                    (FriendshipsTable.friendUserId eq userB)
            }
            .singleOrNull() != null
    }

    private fun ResultRow.toAttachmentDto(): AttachmentDto {
        return AttachmentDto(
            fileId = this[AttachmentsTable.fileId],
            url = this[AttachmentsTable.publicUrl],
            thumbnailUrl = this[AttachmentsTable.thumbnailUrl],
            mimeType = this[AttachmentsTable.mimeType],
            fileName = this[AttachmentsTable.fileName],
            size = this[AttachmentsTable.sizeBytes],
            durationMs = this[AttachmentsTable.durationMs],
            width = this[AttachmentsTable.width],
            height = this[AttachmentsTable.height]
        )
    }

    private fun ResultRow.toMessageDto(seq: Long? = null): MessageDto {
        val attachment = this[MessagesTable.attachmentFileId]?.let { attachmentRow(it).toAttachmentDto() }
        return MessageDto(
            messageId = this[MessagesTable.messageId],
            clientMessageId = this[MessagesTable.clientMessageId],
            conversationId = this[MessagesTable.conversationId],
            senderUserId = this[MessagesTable.senderUserId],
            receiverUserId = this[MessagesTable.receiverUserId],
            type = this[MessagesTable.type],
            textBody = this[MessagesTable.textBody],
            attachment = attachment,
            createdAt = this[MessagesTable.createdAt],
            deliveredAt = this[MessagesTable.deliveredAt],
            readAt = this[MessagesTable.readAt],
            seq = seq
        )
    }

    private fun <T> appendEvent(
        ownerUserId: String,
        type: String,
        serializer: SerializationStrategy<T>,
        payload: T,
        actorUserId: String? = null,
        changedUserIds: List<String> = emptyList(),
        reason: String? = null,
        deviceId: String? = null,
        participantInstanceId: String? = null
    ): DirectedSocketEvent {
        return appendEventWithSeq(
            ownerUserId = ownerUserId,
            type = type,
            actorUserId = actorUserId,
            changedUserIds = changedUserIds,
            reason = reason,
            deviceId = deviceId,
            participantInstanceId = participantInstanceId
        ) { _ ->
            json.encodeToJsonElement(serializer, payload).jsonObject
        }
    }

    private fun appendEventWithSeq(
        ownerUserId: String,
        type: String,
        actorUserId: String? = null,
        changedUserIds: List<String> = emptyList(),
        reason: String? = null,
        deviceId: String? = null,
        participantInstanceId: String? = null,
        payloadBuilder: (Long) -> JsonObject
    ): DirectedSocketEvent {
        val now = System.currentTimeMillis()
        val eventId = SyncEventsTable.insertAndGetId {
            it[SyncEventsTable.ownerUserId] = ownerUserId
            it[SyncEventsTable.type] = type
            it[payloadJson] = "{}"
            it[SyncEventsTable.actorUserId] = actorUserId
            it[SyncEventsTable.reason] = reason
            it[changedUserIdsJson] = JsonArray(changedUserIds.distinct().map(::JsonPrimitive)).toString()
            it[SyncEventsTable.deviceId] = deviceId
            it[SyncEventsTable.participantInstanceId] = participantInstanceId
            it[createdAt] = now
        }
        val payload = payloadBuilder(eventId.value)
        SyncEventsTable.update({ SyncEventsTable.id eq eventId }) {
            it[payloadJson] = payload.toString()
        }
        return DirectedSocketEvent(
            ownerUserId = ownerUserId,
            envelope = SocketEnvelopeDto(
                type = type,
                seq = eventId.value,
                payload = payload,
                actorUserId = actorUserId,
                serverTime = now,
                changedUserIds = changedUserIds,
                reason = reason,
                deviceId = deviceId,
                participantInstanceId = participantInstanceId
            )
        )
    }

    private fun latestSequence(): Long {
        return SyncEventsTable.selectAll()
            .orderBy(SyncEventsTable.id, SortOrder.DESC)
            .limit(1)
            .singleOrNull()
            ?.get(SyncEventsTable.id)
            ?.value
            ?: 0L
    }

    private fun decodeChangedUserIds(raw: String): List<String> {
        return runCatching {
            json.parseToJsonElement(raw).jsonArray.mapNotNull { element ->
                element.jsonPrimitive.contentOrNull
            }
        }.getOrDefault(emptyList())
    }

    private fun <T> db(block: org.jetbrains.exposed.sql.Transaction.() -> T): T {
        return transaction(database) { block() }
    }
}

private const val GROUP_CALL_TTL_MS = 2 * 60 * 60 * 1000L

private val rejectedGroupCallParticipantStates = setOf(
    GroupCallParticipantStateDb.DECLINED.name,
    GroupCallParticipantStateDb.REJECTED.name
)

private fun ExposedSQLException.isActiveGroupCallUniqueConflict(): Boolean {
    val details = listOfNotNull(message, cause?.message).joinToString(separator = "\n")
    return details.contains("group_call_sessions_active_group_unique_idx", ignoreCase = true) ||
        (
            details.contains("UNIQUE constraint failed", ignoreCase = true) &&
                details.contains("group_call_sessions.group_id", ignoreCase = true)
            )
}
