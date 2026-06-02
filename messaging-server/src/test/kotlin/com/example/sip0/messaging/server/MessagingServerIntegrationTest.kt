package com.example.sip0.messaging.server

import com.example.sip0.messaging.contract.ApiAckDto
import com.example.sip0.messaging.contract.AttachmentDto
import com.example.sip0.messaging.contract.AuthSessionRequest
import com.example.sip0.messaging.contract.AuthSessionResponse
import com.example.sip0.messaging.contract.ConversationDto
import com.example.sip0.messaging.contract.CreateGroupCallRequest
import com.example.sip0.messaging.contract.CreateGroupRequest
import com.example.sip0.messaging.contract.FriendDto
import com.example.sip0.messaging.contract.FriendRequestDto
import com.example.sip0.messaging.contract.GroupCallSessionDto
import com.example.sip0.messaging.contract.InviteGroupCallParticipantsRequest
import com.example.sip0.messaging.contract.GroupDto
import com.example.sip0.messaging.contract.JoinGroupCallRequest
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
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.client.statement.bodyAsText
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.SQLException

class MessagingServerIntegrationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Test
    fun protectedRoutesRejectMissingOrInvalidToken() = testApplication {
        configureMessagingServer()
        val unauthorized = client.get("/v1/friends")
        assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)

        val badToken = client.get("/v1/friends") {
            header(HttpHeaders.Authorization, "Bearer bad-token")
        }
        assertEquals(HttpStatusCode.Unauthorized, badToken.status)
    }

    @Test
    fun friendMessageReadAndSyncFlowWorks() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        postJson<ApiAckDto, SendFriendRequestRequest>(
            token = user100.accessToken,
            path = "/v1/friends/requests",
            body = SendFriendRequestRequest(targetUserId = "101", message = "hi")
        )

        val requests = getJson<List<FriendRequestDto>>(user101.accessToken, "/v1/friends/requests")
        assertEquals(1, requests.size)
        val requestId = requests.first().requestId

        postWithoutBody<ApiAckDto>(user101.accessToken, "/v1/friends/requests/$requestId/accept")

        val friends100 = getJson<List<FriendDto>>(user100.accessToken, "/v1/friends")
        assertTrue(friends100.any { it.userId == "101" })

        val sent = postJson<MessageDto, SendTextMessageRequest>(
            token = user100.accessToken,
            path = "/v1/messages/text",
            body = SendTextMessageRequest(
                clientMessageId = "cli-1",
                conversationId = "dm:100:101",
                receiverUserId = "101",
                text = "hello from 100"
            )
        )
        assertEquals("hello from 100", sent.textBody)
        assertNotNull(sent.deliveredAt)

        val conversations = getJson<List<ConversationDto>>(user101.accessToken, "/v1/conversations")
        val conversation = conversations.first { it.conversationId == "dm:100:101" }
        assertEquals(1, conversation.unreadCount)

        val messages = getJson<List<MessageDto>>(
            token = user101.accessToken,
            path = "/v1/conversations/dm:100:101/messages"
        )
        assertEquals("hello from 100", messages.first().textBody)

        val sync = getJson<SyncResponse>(user101.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(sync.events.any { it.type == SocketEventTypes.MESSAGE_CREATED })

        postJson<ApiAckDto, MarkReadRequest>(
            token = user101.accessToken,
            path = "/v1/messages/read",
            body = MarkReadRequest(
                conversationId = "dm:100:101",
                messageIds = listOf(sent.messageId)
            )
        )

        val senderSync = getJson<SyncResponse>(user100.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(senderSync.events.any { it.type == SocketEventTypes.MESSAGE_READ })
    }

    @Test
    fun fileUploadAndFileMessageFlowWorks() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")
        val originalBytes = byteArrayOf(
            0x00, 0x01, 0x02, 0x03,
            0x7F, 0x45, 0x4C, 0x46,
            0x0A, 0x0D, 0x10, 0x20
        )

        val upload = client.submitFormWithBinaryData(
            url = "/v1/files",
            formData = formData {
                append("durationMs", "12345")
                append(
                    key = "file",
                    value = originalBytes,
                    headers = Headers.build {
                        append(HttpHeaders.ContentDisposition, """filename="note.txt"""")
                        append(HttpHeaders.ContentType, "application/octet-stream")
                    }
                )
            }
        ) {
            header(HttpHeaders.Authorization, "Bearer ${user100.accessToken}")
        }
        assertEquals(HttpStatusCode.OK, upload.status)
        val attachment = json.decodeFromString(AttachmentDto.serializer(), upload.bodyAsText())
        assertEquals(12345L, attachment.durationMs)

        val fileMessage = postJson<MessageDto, SendFileMessageRequest>(
            token = user100.accessToken,
            path = "/v1/messages/file",
            body = SendFileMessageRequest(
                clientMessageId = "cli-file-1",
                conversationId = "dm:100:101",
                receiverUserId = "101",
                type = "FILE",
                fileId = attachment.fileId
            )
        )
        assertEquals(attachment.fileId, fileMessage.attachment?.fileId)
        assertEquals(12345L, fileMessage.attachment?.durationMs)

        val download = client.get("/v1/files/content/${attachment.fileId}") {
            header(HttpHeaders.Authorization, "Bearer ${user101.accessToken}")
        }
        assertEquals(HttpStatusCode.OK, download.status)
        assertTrue(download.headers[HttpHeaders.ContentDisposition].orEmpty().contains("note.txt"))
        assertEquals("application/octet-stream", download.headers[HttpHeaders.ContentType])
        assertArrayEquals(originalBytes, download.body<ByteArray>())
    }

    @Test
    fun groupFileMessageFlowWorksForActiveMembers() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Files group",
                memberUserIds = listOf("101")
            )
        )
        val upload = client.submitFormWithBinaryData(
            url = "/v1/files",
            formData = formData {
                append(
                    key = "file",
                    value = byteArrayOf(0x01, 0x02, 0x03),
                    headers = Headers.build {
                        append(HttpHeaders.ContentDisposition, """filename="photo.png"""")
                        append(HttpHeaders.ContentType, "image/png")
                    }
                )
            }
        ) {
            header(HttpHeaders.Authorization, "Bearer ${user100.accessToken}")
        }
        assertEquals(HttpStatusCode.OK, upload.status)
        val attachment = json.decodeFromString(AttachmentDto.serializer(), upload.bodyAsText())

        val groupMessage = postJson<MessageDto, SendGroupFileMessageRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/messages/file",
            body = SendGroupFileMessageRequest(
                clientMessageId = "group-file-cli-1",
                type = "FILE",
                fileId = attachment.fileId
            )
        )

        assertEquals("GROUP", groupMessage.conversationType)
        assertEquals(group.groupId, groupMessage.groupId)
        assertEquals("FILE", groupMessage.type)
        assertEquals(attachment.fileId, groupMessage.attachment?.fileId)
        assertEquals("photo.png", groupMessage.attachment?.fileName)

        val groupMessagesFor101 = getJson<List<MessageDto>>(
            token = user101.accessToken,
            path = "/v1/conversations/${group.conversationId}/messages"
        )
        assertEquals(attachment.fileId, groupMessagesFor101.first().attachment?.fileId)

        val user101Upload = client.submitFormWithBinaryData(
            url = "/v1/files",
            formData = formData {
                append(
                    key = "file",
                    value = byteArrayOf(0x04),
                    headers = Headers.build {
                        append(HttpHeaders.ContentDisposition, """filename="other.png"""")
                        append(HttpHeaders.ContentType, "image/png")
                    }
                )
            }
        ) {
            header(HttpHeaders.Authorization, "Bearer ${user101.accessToken}")
        }
        assertEquals(HttpStatusCode.OK, user101Upload.status)
        val foreignAttachment = json.decodeFromString(AttachmentDto.serializer(), user101Upload.bodyAsText())
        val foreignFile = client.post("/v1/groups/${group.groupId}/messages/file") {
            header(HttpHeaders.Authorization, "Bearer ${user100.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    SendGroupFileMessageRequest.serializer(),
                    SendGroupFileMessageRequest(
                        clientMessageId = "group-file-cli-foreign",
                        type = "FILE",
                        fileId = foreignAttachment.fileId
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.Forbidden, foreignFile.status)
    }

    @Test
    fun websocketDeliversRealtimeEvents() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        val wsClient = client.config {
            install(WebSockets)
        }
        val session = wsClient.webSocketSession {
            url("/ws")
            header(HttpHeaders.Authorization, "Bearer ${user101.accessToken}")
        }

        discardInitialSocketEvent(session)

        postJson<ApiAckDto, SendFriendRequestRequest>(
            token = user100.accessToken,
            path = "/v1/friends/requests",
            body = SendFriendRequestRequest(targetUserId = "101", message = "ping")
        )
        val friendEvent = nextSocketEvent(session)
        assertEquals(SocketEventTypes.FRIEND_REQUESTED, friendEvent.type)

        val requests = getJson<List<FriendRequestDto>>(user101.accessToken, "/v1/friends/requests")
        val requestId = requests.first().requestId
        postWithoutBody<ApiAckDto>(user101.accessToken, "/v1/friends/requests/$requestId/accept")

        postJson<MessageDto, SendTextMessageRequest>(
            token = user100.accessToken,
            path = "/v1/messages/text",
            body = SendTextMessageRequest(
                clientMessageId = "cli-ws-1",
                conversationId = "dm:100:101",
                receiverUserId = "101",
                text = "ws hello"
            )
        )
        val messageEvent = awaitSocketEventType(session, SocketEventTypes.MESSAGE_CREATED)
        assertEquals(SocketEventTypes.MESSAGE_CREATED, messageEvent.type)
        assertFalse(messageEvent.payload.isNullOrEmpty())
    }

    @Test
    fun groupMessagingAndGroupCallControlFlowWorks() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")
        val user102 = login("102")
        val user103 = login("103")
        val user104 = login("104")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "MVP group",
                memberUserIds = listOf("101", "102", "104")
            )
        )
        assertEquals("MVP group", group.name)
        assertEquals(setOf("100", "101", "102", "104"), group.members.map { it.userId }.toSet())

        val memberConversations = getJson<List<ConversationDto>>(user101.accessToken, "/v1/conversations")
        val groupConversation = memberConversations.first { it.groupId == group.groupId }
        assertEquals("GROUP", groupConversation.conversationType)
        assertEquals("MVP group", groupConversation.title)

        val groupMessage = postJson<MessageDto, SendGroupTextMessageRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/messages/text",
            body = SendGroupTextMessageRequest(
                clientMessageId = "group-cli-1",
                text = "hello group"
            )
        )
        assertEquals("GROUP", groupMessage.conversationType)
        assertEquals(group.groupId, groupMessage.groupId)
        assertEquals("hello group", groupMessage.textBody)

        val groupMessagesFor102 = getJson<List<MessageDto>>(
            token = user102.accessToken,
            path = "/v1/conversations/${group.conversationId}/messages"
        )
        assertEquals("hello group", groupMessagesFor102.first().textBody)

        val forbidden = client.get("/v1/conversations/${group.conversationId}/messages") {
            header(HttpHeaders.Authorization, "Bearer ${user103.accessToken}")
        }
        assertEquals(HttpStatusCode.Forbidden, forbidden.status)

        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(
                endpoint = mediaEndpoint("100", 41000)
            )
        )
        assertEquals("ACTIVE", call.status)
        assertEquals(setOf("100", "101", "102", "104"), call.participants.map { it.userId }.toSet())
        assertEquals("JOINED", call.participants.first { it.userId == "100" }.state)
        assertEquals("INVITED", call.participants.first { it.userId == "101" }.state)
        val createSync = getJson<SyncResponse>(user101.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(createSync.events.any { it.type == SocketEventTypes.GROUP_CALL_CREATE })

        val activeFor101 = getJson<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/groups/${group.groupId}/calls/active"
        )
        assertEquals(call.callId, activeFor101.callId)

        val ringing = postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/ringing"
        )
        assertEquals("RINGING", ringing.participants.first { it.userId == "101" }.state)
        val ringingSync = getJson<SyncResponse>(user100.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(ringingSync.events.any { it.type == SocketEventTypes.GROUP_CALL_RINGING })

        val joined = postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/join",
            body = JoinGroupCallRequest(endpoint = mediaEndpoint("101", 42000))
        )
        assertEquals("JOINED", joined.participants.first { it.userId == "101" }.state)

        val mutedVideoOff = postJson<GroupCallSessionDto, UpdateGroupCallMediaStateRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/media-state",
            body = UpdateGroupCallMediaStateRequest(micEnabled = false, cameraEnabled = false)
        )
        val user101State = mutedVideoOff.participants.first { it.userId == "101" }
        assertFalse(user101State.micEnabled)
        assertFalse(user101State.cameraEnabled)

        val reboundEndpoint = mediaEndpoint("101", 42500)
        val rebound = postJson<GroupCallSessionDto, UpdateGroupCallMediaStateRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/media-state",
            body = UpdateGroupCallMediaStateRequest(
                micEnabled = false,
                cameraEnabled = false,
                endpoint = reboundEndpoint
            )
        )
        val reboundUser101 = rebound.participants.first { it.userId == "101" }
        assertEquals(42500, reboundUser101.endpoint?.audioPort)
        assertEquals(42502, reboundUser101.endpoint?.videoPort)
        assertFalse(reboundUser101.micEnabled)
        assertFalse(reboundUser101.cameraEnabled)

        val mediaStateSync = getJson<SyncResponse>(user100.accessToken, "/v1/sync?sinceSeq=0")
        val syncedMediaState = mediaStateSync.events
            .filter { it.type == SocketEventTypes.GROUP_CALL_MEDIA_UPDATE }
            .mapNotNull { event ->
                event.payload?.let { payload ->
                    json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
                }
            }
            .last { session ->
                session.callId == call.callId &&
                    session.participants.any {
                        it.userId == "101" &&
                            it.endpoint?.audioPort == 42500 &&
                            !it.micEnabled &&
                            !it.cameraEnabled
                    }
            }
        assertEquals(call.callId, syncedMediaState.callId)
        val syncedMediaStateEnvelope = mediaStateSync.events
            .last { event ->
                event.type == SocketEventTypes.GROUP_CALL_MEDIA_UPDATE &&
                    event.payload?.let { payload ->
                        json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload).callId == call.callId
                    } == true
            }
        assertEquals("101", syncedMediaStateEnvelope.actorUserId)
        assertEquals(listOf("101"), syncedMediaStateEnvelope.changedUserIds)
        assertEquals("media_endpoint_updated", syncedMediaStateEnvelope.reason)
        assertTrue((syncedMediaStateEnvelope.serverTime ?: 0L) > 0L)

        val declined = postWithoutBody<GroupCallSessionDto>(
            token = user102.accessToken,
            path = "/v1/group-calls/${call.callId}/reject"
        )
        assertEquals("REJECTED", declined.participants.first { it.userId == "102" }.state)

        val ignored = postWithoutBody<GroupCallSessionDto>(
            token = user104.accessToken,
            path = "/v1/group-calls/${call.callId}/ignore"
        )
        assertEquals("IGNORED", ignored.participants.first { it.userId == "104" }.state)
        val ignoreSync = getJson<SyncResponse>(user100.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(ignoreSync.events.any { it.type == SocketEventTypes.GROUP_CALL_IGNORE })
        val user104SeqBeforeReinvite = getJson<SyncResponse>(user104.accessToken, "/v1/sync?sinceSeq=0")
            .events
            .maxOfOrNull { it.seq } ?: 0L

        val reinvited = postJson<GroupCallSessionDto, InviteGroupCallParticipantsRequest>(
            token = user100.accessToken,
            path = "/v1/group-calls/${call.callId}/participants/invite",
            body = InviteGroupCallParticipantsRequest(userIds = listOf("104"))
        )
        assertEquals("INVITED", reinvited.participants.first { it.userId == "104" }.state)
        val reinviteSync = getJson<SyncResponse>(
            user104.accessToken,
            "/v1/sync?sinceSeq=$user104SeqBeforeReinvite"
        )
        assertTrue(
            reinviteSync.events.any { event ->
                event.type == SocketEventTypes.GROUP_CALL_INVITE &&
                    event.payload?.let { payload ->
                        json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload)
                            .participants
                            .any { it.userId == "104" && it.state == "INVITED" }
                    } == true
            }
        )

        val user100SeqBeforeNoopInvite = getJson<SyncResponse>(user100.accessToken, "/v1/sync?sinceSeq=0")
            .events
            .maxOfOrNull { it.seq } ?: 0L
        val noopInvite = postJson<GroupCallSessionDto, InviteGroupCallParticipantsRequest>(
            token = user100.accessToken,
            path = "/v1/group-calls/${call.callId}/participants/invite",
            body = InviteGroupCallParticipantsRequest(userIds = listOf("104"))
        )
        assertEquals("INVITED", noopInvite.participants.first { it.userId == "104" }.state)
        val noopInviteSync = getJson<SyncResponse>(
            user100.accessToken,
            "/v1/sync?sinceSeq=$user100SeqBeforeNoopInvite"
        )
        assertFalse(noopInviteSync.events.any { it.type == SocketEventTypes.GROUP_CALL_MEMBER_UPDATE })

        val afterInitiatorLeaves = postWithoutBody<GroupCallSessionDto>(
            token = user100.accessToken,
            path = "/v1/group-calls/${call.callId}/leave"
        )
        assertEquals("ACTIVE", afterInitiatorLeaves.status)
        assertEquals("LEFT", afterInitiatorLeaves.participants.first { it.userId == "100" }.state)

        val rejoined = postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/group-calls/${call.callId}/join",
            body = JoinGroupCallRequest(endpoint = mediaEndpoint("100", 43000))
        )
        assertEquals("ACTIVE", rejoined.status)
        assertEquals("JOINED", rejoined.participants.first { it.userId == "100" }.state)
        assertEquals(43000, rejoined.participants.first { it.userId == "100" }.endpoint?.audioPort)

        val afterInitiatorLeavesAgain = postWithoutBody<GroupCallSessionDto>(
            token = user100.accessToken,
            path = "/v1/group-calls/${call.callId}/leave"
        )
        assertEquals("ACTIVE", afterInitiatorLeavesAgain.status)
        assertEquals("LEFT", afterInitiatorLeavesAgain.participants.first { it.userId == "100" }.state)

        val forcedEnd = client.post("/v1/group-calls/${call.callId}/end") {
            header(HttpHeaders.Authorization, "Bearer ${user101.accessToken}")
        }
        assertEquals(HttpStatusCode.Conflict, forcedEnd.status)

        val ended = postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/leave"
        )
        assertEquals("ENDED", ended.status)
    }

    @Test
    fun groupCallCanInviteSelectedMembersAndAllowUninvitedMembersToJoinLater() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")
        val user102 = login("102")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Selected invite group",
                memberUserIds = listOf("101", "102")
            )
        )

        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(
                endpoint = mediaEndpoint("100", 44000),
                invitedUserIds = listOf("101")
            )
        )

        assertEquals("ACTIVE", call.status)
        assertEquals(setOf("100", "101"), call.participants.map { it.userId }.toSet())
        assertEquals("JOINED", call.participants.first { it.userId == "100" }.state)
        assertEquals("INVITED", call.participants.first { it.userId == "101" }.state)
        assertFalse(call.participants.any { it.userId == "102" })

        val initiatorSync = getJson<SyncResponse>(user100.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(initiatorSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_CREATE, call.callId))
        assertFalse(initiatorSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_INVITE, call.callId))

        val invitedSync = getJson<SyncResponse>(user101.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(invitedSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_CREATE, call.callId))
        assertTrue(invitedSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_INVITE, call.callId))

        val uninvitedSync = getJson<SyncResponse>(user102.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(uninvitedSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_CREATE, call.callId))
        assertFalse(uninvitedSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_INVITE, call.callId))

        listOf("ringing", "reject", "ignore", "leave").forEach { action ->
            val response = client.post("/v1/group-calls/${call.callId}/$action") {
                header(HttpHeaders.Authorization, "Bearer ${user102.accessToken}")
            }
            assertEquals(HttpStatusCode.Forbidden, response.status)
        }
        val prematureMediaState = client.post("/v1/group-calls/${call.callId}/media-state") {
            header(HttpHeaders.Authorization, "Bearer ${user102.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(UpdateGroupCallMediaStateRequest(micEnabled = false, cameraEnabled = false)))
        }
        assertEquals(HttpStatusCode.Forbidden, prematureMediaState.status)

        val activeForUninvited = getJson<GroupCallSessionDto>(
            token = user102.accessToken,
            path = "/v1/groups/${group.groupId}/calls/active"
        )
        assertEquals(call.callId, activeForUninvited.callId)

        val joinedLater = postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user102.accessToken,
            path = "/v1/group-calls/${call.callId}/join",
            body = JoinGroupCallRequest(endpoint = mediaEndpoint("102", 45000))
        )
        val lateJoiner = joinedLater.participants.first { it.userId == "102" }
        assertEquals("JOINED", lateJoiner.state)
        assertEquals(45000, lateJoiner.endpoint?.audioPort)
    }

    @Test
    fun groupCallCanStartWithNoExplicitInviteesAndRemainJoinableFromChat() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Open room group",
                memberUserIds = listOf("101")
            )
        )

        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(
                endpoint = mediaEndpoint("100", 46000),
                invitedUserIds = emptyList()
            )
        )

        assertEquals("ACTIVE", call.status)
        assertEquals(listOf("100"), call.participants.map { it.userId })
        assertEquals("JOINED", call.participants.single().state)

        val memberSync = getJson<SyncResponse>(user101.accessToken, "/v1/sync?sinceSeq=0")
        assertTrue(memberSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_CREATE, call.callId))
        assertFalse(memberSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_INVITE, call.callId))

        val activeForMember = getJson<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/groups/${group.groupId}/calls/active"
        )
        assertEquals(call.callId, activeForMember.callId)

        val joinedFromChat = postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/join",
            body = JoinGroupCallRequest(endpoint = mediaEndpoint("101", 47000))
        )
        assertEquals("JOINED", joinedFromChat.participants.first { it.userId == "101" }.state)
    }

    @Test
    fun groupCallCreateAndJoinReturnLiveKitJoinInfoWithoutLeakingTokensFromActiveLookup() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "LiveKit group",
                memberUserIds = listOf("101")
            )
        )

        val created = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 48000))
        )

        val creatorLiveKit = created.liveKit
        assertNotNull(creatorLiveKit)
        assertEquals("group-call-${created.callId}", creatorLiveKit?.roomName)
        assertEquals("100", creatorLiveKit?.participantIdentity)
        assertEquals("ws://127.0.0.1:7880", creatorLiveKit?.liveKitUrl)
        assertTrue(creatorLiveKit?.joinToken.orEmpty().split('.').size == 3)

        val activeForInvitee = getJson<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/groups/${group.groupId}/calls/active"
        )
        assertEquals(created.callId, activeForInvitee.callId)
        assertEquals(null, activeForInvitee.liveKit?.joinToken)

        val joined = postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${created.callId}/join",
            body = JoinGroupCallRequest(endpoint = mediaEndpoint("101", 49000))
        )

        val joinerLiveKit = joined.liveKit
        assertNotNull(joinerLiveKit)
        assertEquals("group-call-${created.callId}", joinerLiveKit?.roomName)
        assertEquals("101", joinerLiveKit?.participantIdentity)
        assertTrue(joinerLiveKit?.joinToken.orEmpty().split('.').size == 3)
        assertTrue(joinerLiveKit?.joinToken != creatorLiveKit?.joinToken)
    }

    @Test
    fun groupCallCreateWorksWithLegacyNotNullParticipantInstanceIdColumn() = testApplication {
        val tempDir = configureMessagingServer()
        val user100 = login("100")
        login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Legacy participant instance group",
                memberUserIds = listOf("101")
            )
        )

        DriverManager.getConnection("jdbc:sqlite:${tempDir.resolve("messaging.db")}").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate("DROP TABLE group_call_participants")
                statement.executeUpdate(
                    """
                    CREATE TABLE group_call_participants (
                        call_id VARCHAR(64) NOT NULL,
                        user_id VARCHAR(64) NOT NULL,
                        state VARCHAR(16) NOT NULL,
                        media_ip VARCHAR(64),
                        audio_port INTEGER,
                        video_port INTEGER,
                        audio_payload_type INTEGER,
                        video_payload_type INTEGER,
                        has_audio BOOLEAN NOT NULL DEFAULT 1,
                        has_video BOOLEAN NOT NULL DEFAULT 1,
                        mic_enabled BOOLEAN NOT NULL DEFAULT 1,
                        camera_enabled BOOLEAN NOT NULL DEFAULT 1,
                        joined_at BIGINT,
                        left_at BIGINT,
                        updated_at BIGINT NOT NULL,
                        participant_instance_id VARCHAR(128) NOT NULL,
                        PRIMARY KEY (call_id, user_id)
                    )
                    """.trimIndent()
                )
            }
        }

        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 53000))
        )

        assertEquals("ACTIVE", call.status)
    }

    @Test
    fun duplicateGroupCallCreateReturnsConflictWithoutCreatingSessionOrBroadcastingEvents() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")
        val user102 = login("102")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Duplicate create group",
                memberUserIds = listOf("101", "102")
            )
        )
        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 48000))
        )
        assertEquals("ACTIVE", call.status)

        val user100SeqBeforeDuplicateCreate = latestSyncSeq(user100.accessToken)
        val user101SeqBeforeDuplicateCreate = latestSyncSeq(user101.accessToken)
        val user102SeqBeforeDuplicateCreate = latestSyncSeq(user102.accessToken)

        val duplicateCreate = client.post("/v1/groups/${group.groupId}/calls") {
            header(HttpHeaders.Authorization, "Bearer ${user101.accessToken}")
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    CreateGroupCallRequest(
                        endpoint = mediaEndpoint("101", 49000),
                        invitedUserIds = listOf("100", "102")
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.Conflict, duplicateCreate.status)

        val activeFor101 = getJson<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/groups/${group.groupId}/calls/active"
        )
        assertEquals(call.callId, activeFor101.callId)

        assertNoDuplicateGroupCallCreateEvents(user100.accessToken, user100SeqBeforeDuplicateCreate)
        assertNoDuplicateGroupCallCreateEvents(user101.accessToken, user101SeqBeforeDuplicateCreate)
        assertNoDuplicateGroupCallCreateEvents(user102.accessToken, user102SeqBeforeDuplicateCreate)
    }

    @Test
    fun groupCallSessionsSchemaRejectsSecondActiveCallForSameGroup() {
        val tempDir = Files.createTempDirectory("messaging-server-test")
        MessagingRepository(tempDir, json)

        DriverManager.getConnection("jdbc:sqlite:${tempDir.resolve("messaging.db")}").use { connection ->
            fun insertRawSession(callId: String, groupId: String, status: String) {
                connection.prepareStatement(
                    """
                    INSERT INTO group_call_sessions (
                        call_id,
                        group_id,
                        conversation_id,
                        initiator_user_id,
                        media_type,
                        status,
                        created_at,
                        started_at,
                        ended_at,
                        expires_at
                    ) VALUES (?, ?, ?, '100', 'VIDEO', ?, 1, 1, NULL, 1000)
                    """.trimIndent()
                ).use { statement ->
                    statement.setString(1, callId)
                    statement.setString(2, groupId)
                    statement.setString(3, "group:$groupId")
                    statement.setString(4, status)
                    statement.executeUpdate()
                }
            }

            insertRawSession(callId = "call-active-1", groupId = "group-1", status = "ACTIVE")

            assertThrows(SQLException::class.java) {
                insertRawSession(callId = "call-active-2", groupId = "group-1", status = "ACTIVE")
            }
        }
    }

    @Test
    fun createGroupCallReturnsConflictWhenActiveCallAppearsDuringInsert() {
        val tempDir = Files.createTempDirectory("messaging-server-test")
        val repository = MessagingRepository(tempDir, json)
        val groupId = "group-race"

        DriverManager.getConnection("jdbc:sqlite:${tempDir.resolve("messaging.db")}").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    """
                    INSERT INTO group_members (
                        group_id,
                        user_id,
                        role,
                        state,
                        joined_at,
                        updated_at
                    ) VALUES ('$groupId', '100', 'OWNER', 'ACTIVE', 1, 1)
                    """.trimIndent()
                )
                statement.executeUpdate(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS group_call_sessions_active_group_unique_idx
                    ON group_call_sessions(group_id)
                    WHERE status = 'ACTIVE'
                    """.trimIndent()
                )
                statement.executeUpdate(
                    """
                    CREATE TRIGGER create_competing_active_group_call
                    BEFORE INSERT ON group_call_sessions
                    WHEN NEW.status = 'ACTIVE'
                    BEGIN
                        INSERT INTO group_call_sessions (
                            call_id,
                            group_id,
                            conversation_id,
                            initiator_user_id,
                            media_type,
                            status,
                            created_at,
                            started_at,
                            ended_at,
                            expires_at
                        ) VALUES (
                            'competing-active-call',
                            NEW.group_id,
                            NEW.conversation_id,
                            '101',
                            NEW.media_type,
                            'ACTIVE',
                            NEW.created_at,
                            NEW.started_at,
                            NULL,
                            NEW.expires_at
                        );
                    END
                    """.trimIndent()
                )
            }
        }

        val error = assertThrows(ApiException::class.java) {
            repository.createGroupCall(
                userId = "100",
                groupId = groupId,
                request = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 50000))
            )
        }
        assertEquals(HttpStatusCode.Conflict, error.status)
    }

    @Test
    fun createGroupCallExpiresStaleActiveCallBeforeCreatingNewSession() = testApplication {
        val tempDir = configureMessagingServer()
        val user100 = login("100")
        login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Expired active call group",
                memberUserIds = listOf("101")
            )
        )
        val staleCall = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 51000))
        )

        DriverManager.getConnection("jdbc:sqlite:${tempDir.resolve("messaging.db")}").use { connection ->
            connection.prepareStatement(
                "UPDATE group_call_sessions SET expires_at = 1 WHERE call_id = ?"
            ).use { statement ->
                statement.setString(1, staleCall.callId)
                statement.executeUpdate()
            }
        }

        val freshCall = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 52000))
        )
        assertEquals("ACTIVE", freshCall.status)
        assertTrue(freshCall.callId != staleCall.callId)

        DriverManager.getConnection("jdbc:sqlite:${tempDir.resolve("messaging.db")}").use { connection ->
            connection.prepareStatement(
                "SELECT status FROM group_call_sessions WHERE call_id = ?"
            ).use { statement ->
                statement.setString(1, staleCall.callId)
                statement.executeQuery().use { result ->
                    assertTrue(result.next())
                    assertEquals("EXPIRED", result.getString("status"))
                }
            }
        }

        val active = getJson<GroupCallSessionDto>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls/active"
        )
        assertEquals(freshCall.callId, active.callId)
    }

    @Test
    fun repositoryStartupRepairsLegacyDuplicateActiveGroupCallsBeforeCreatingUniqueIndex() {
        val tempDir = Files.createTempDirectory("messaging-server-test")

        DriverManager.getConnection("jdbc:sqlite:${tempDir.resolve("messaging.db")}").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    """
                    CREATE TABLE group_call_sessions (
                        call_id VARCHAR(64) PRIMARY KEY NOT NULL,
                        group_id VARCHAR(64) NOT NULL,
                        conversation_id VARCHAR(128) NOT NULL,
                        initiator_user_id VARCHAR(64) NOT NULL,
                        media_type VARCHAR(16) NOT NULL,
                        status VARCHAR(16) NOT NULL,
                        created_at BIGINT NOT NULL,
                        started_at BIGINT,
                        ended_at BIGINT,
                        expires_at BIGINT NOT NULL
                    )
                    """.trimIndent()
                )
                statement.executeUpdate(
                    """
                    INSERT INTO group_call_sessions (
                        call_id,
                        group_id,
                        conversation_id,
                        initiator_user_id,
                        media_type,
                        status,
                        created_at,
                        started_at,
                        ended_at,
                        expires_at
                    ) VALUES (
                        'legacy-active-old',
                        'legacy-group',
                        'group:legacy-group',
                        '100',
                        'VIDEO',
                        'ACTIVE',
                        1,
                        1,
                        NULL,
                        1000
                    )
                    """.trimIndent()
                )
                statement.executeUpdate(
                    """
                    INSERT INTO group_call_sessions (
                        call_id,
                        group_id,
                        conversation_id,
                        initiator_user_id,
                        media_type,
                        status,
                        created_at,
                        started_at,
                        ended_at,
                        expires_at
                    ) VALUES (
                        'legacy-active-new',
                        'legacy-group',
                        'group:legacy-group',
                        '101',
                        'VIDEO',
                        'ACTIVE',
                        2,
                        2,
                        NULL,
                        1000
                    )
                    """.trimIndent()
                )
            }
        }

        MessagingRepository(tempDir, json)

        DriverManager.getConnection("jdbc:sqlite:${tempDir.resolve("messaging.db")}").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(
                    """
                    SELECT call_id, status, ended_at
                    FROM group_call_sessions
                    WHERE group_id = 'legacy-group'
                    ORDER BY created_at ASC
                    """.trimIndent()
                ).use { result ->
                    assertTrue(result.next())
                    assertEquals("legacy-active-old", result.getString("call_id"))
                    assertEquals("ENDED", result.getString("status"))
                    assertTrue(result.getLong("ended_at") > 0)

                    assertTrue(result.next())
                    assertEquals("legacy-active-new", result.getString("call_id"))
                    assertEquals("ACTIVE", result.getString("status"))
                    assertFalse(result.next())
                }
            }
        }
    }

    @Test
    fun duplicateGroupCallJoinReturnsSessionWithoutRebroadcastingMemberEvents() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Duplicate join group",
                memberUserIds = listOf("101")
            )
        )
        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(
                endpoint = mediaEndpoint("100", 48000),
                invitedUserIds = listOf("101")
            )
        )
        val endpoint = mediaEndpoint("101", 49000)
        val joined = postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/join",
            body = JoinGroupCallRequest(endpoint = endpoint)
        )
        assertEquals("JOINED", joined.participants.first { it.userId == "101" }.state)
        val user100SeqBeforeDuplicateJoin = getJson<SyncResponse>(user100.accessToken, "/v1/sync?sinceSeq=0")
            .events
            .maxOfOrNull { it.seq } ?: 0L

        val duplicateJoin = postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/join",
            body = JoinGroupCallRequest(endpoint = endpoint)
        )
        assertEquals("JOINED", duplicateJoin.participants.first { it.userId == "101" }.state)
        val duplicateSync = getJson<SyncResponse>(
            user100.accessToken,
            "/v1/sync?sinceSeq=$user100SeqBeforeDuplicateJoin"
        )
        assertFalse(duplicateSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_JOIN, call.callId))
        assertFalse(duplicateSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_MEMBER_UPDATE, call.callId))
    }

    @Test
    fun duplicateGroupCallRingingRejectAndIgnoreReturnSessionWithoutRebroadcastingMemberEvents() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")
        val user102 = login("102")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Duplicate disposition group",
                memberUserIds = listOf("101", "102")
            )
        )
        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 50000))
        )

        postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/ringing"
        )
        val user100SeqBeforeDuplicateRinging = latestSyncSeq(user100.accessToken)
        val duplicateRinging = postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/ringing"
        )
        assertEquals("RINGING", duplicateRinging.participants.first { it.userId == "101" }.state)
        val duplicateRingingSync = getJson<SyncResponse>(
            user100.accessToken,
            "/v1/sync?sinceSeq=$user100SeqBeforeDuplicateRinging"
        )
        assertFalse(duplicateRingingSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_RINGING, call.callId))
        assertFalse(duplicateRingingSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_MEMBER_UPDATE, call.callId))

        postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/reject"
        )
        val user100SeqBeforeDuplicateReject = latestSyncSeq(user100.accessToken)
        val duplicateReject = postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/reject"
        )
        assertEquals("REJECTED", duplicateReject.participants.first { it.userId == "101" }.state)
        val duplicateRejectSync = getJson<SyncResponse>(
            user100.accessToken,
            "/v1/sync?sinceSeq=$user100SeqBeforeDuplicateReject"
        )
        assertFalse(duplicateRejectSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_REJECT, call.callId))
        assertFalse(duplicateRejectSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_MEMBER_UPDATE, call.callId))

        postWithoutBody<GroupCallSessionDto>(
            token = user102.accessToken,
            path = "/v1/group-calls/${call.callId}/ignore"
        )
        val user100SeqBeforeDuplicateIgnore = latestSyncSeq(user100.accessToken)
        val duplicateIgnore = postWithoutBody<GroupCallSessionDto>(
            token = user102.accessToken,
            path = "/v1/group-calls/${call.callId}/ignore"
        )
        assertEquals("IGNORED", duplicateIgnore.participants.first { it.userId == "102" }.state)
        val duplicateIgnoreSync = getJson<SyncResponse>(
            user100.accessToken,
            "/v1/sync?sinceSeq=$user100SeqBeforeDuplicateIgnore"
        )
        assertFalse(duplicateIgnoreSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_IGNORE, call.callId))
        assertFalse(duplicateIgnoreSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_MEMBER_UPDATE, call.callId))
    }

    @Test
    fun legacyDeclinedGroupCallRejectReturnsSessionWithoutRebroadcastingMemberEvents() = testApplication {
        val tempDir = configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Legacy declined group",
                memberUserIds = listOf("101")
            )
        )
        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 50500))
        )

        DriverManager.getConnection("jdbc:sqlite:${tempDir.resolve("messaging.db")}").use { connection ->
            connection.prepareStatement(
                """
                UPDATE group_call_participants
                SET state = 'DECLINED', mic_enabled = 0, camera_enabled = 0, left_at = ?, updated_at = ?
                WHERE call_id = ? AND user_id = '101'
                """.trimIndent()
            ).use { statement ->
                val now = System.currentTimeMillis()
                statement.setLong(1, now)
                statement.setLong(2, now)
                statement.setString(3, call.callId)
                statement.executeUpdate()
            }
        }

        val user100SeqBeforeLegacyReject = latestSyncSeq(user100.accessToken)
        val legacyReject = postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/reject"
        )
        assertEquals("DECLINED", legacyReject.participants.first { it.userId == "101" }.state)
        val legacyRejectSync = getJson<SyncResponse>(
            user100.accessToken,
            "/v1/sync?sinceSeq=$user100SeqBeforeLegacyReject"
        )
        assertFalse(legacyRejectSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_REJECT, call.callId))
        assertFalse(legacyRejectSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_MEMBER_UPDATE, call.callId))
    }

    @Test
    fun duplicateGroupCallLeaveReturnsSessionWithoutRebroadcastingMemberEvents() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Duplicate leave group",
                memberUserIds = listOf("101")
            )
        )
        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 51000))
        )
        postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/join",
            body = JoinGroupCallRequest(endpoint = mediaEndpoint("101", 52000))
        )

        val left = postWithoutBody<GroupCallSessionDto>(
            token = user100.accessToken,
            path = "/v1/group-calls/${call.callId}/leave"
        )
        assertEquals("ACTIVE", left.status)
        assertEquals("LEFT", left.participants.first { it.userId == "100" }.state)

        val user101SeqBeforeDuplicateLeave = latestSyncSeq(user101.accessToken)
        val duplicateLeave = postWithoutBody<GroupCallSessionDto>(
            token = user100.accessToken,
            path = "/v1/group-calls/${call.callId}/leave"
        )
        assertEquals("ACTIVE", duplicateLeave.status)
        assertEquals("LEFT", duplicateLeave.participants.first { it.userId == "100" }.state)
        assertEquals("JOINED", duplicateLeave.participants.first { it.userId == "101" }.state)

        val duplicateLeaveSync = getJson<SyncResponse>(
            user101.accessToken,
            "/v1/sync?sinceSeq=$user101SeqBeforeDuplicateLeave"
        )
        assertFalse(duplicateLeaveSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_LEAVE, call.callId))
        assertFalse(duplicateLeaveSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_MEMBER_UPDATE, call.callId))
    }

    @Test
    fun duplicateGroupCallLeaveAfterCallEndedReturnsEndedSessionWithoutRebroadcastingEvents() = testApplication {
        configureMessagingServer()
        val user100 = login("100")
        val user101 = login("101")

        val group = postJson<GroupDto, CreateGroupRequest>(
            token = user100.accessToken,
            path = "/v1/groups",
            body = CreateGroupRequest(
                name = "Terminal duplicate leave group",
                memberUserIds = listOf("101")
            )
        )
        val call = postJson<GroupCallSessionDto, CreateGroupCallRequest>(
            token = user100.accessToken,
            path = "/v1/groups/${group.groupId}/calls",
            body = CreateGroupCallRequest(endpoint = mediaEndpoint("100", 53000))
        )
        postJson<GroupCallSessionDto, JoinGroupCallRequest>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/join",
            body = JoinGroupCallRequest(endpoint = mediaEndpoint("101", 54000))
        )

        val afterInitiatorLeaves = postWithoutBody<GroupCallSessionDto>(
            token = user100.accessToken,
            path = "/v1/group-calls/${call.callId}/leave"
        )
        assertEquals("ACTIVE", afterInitiatorLeaves.status)

        val ended = postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/leave"
        )
        assertEquals("ENDED", ended.status)
        assertEquals("LEFT", ended.participants.first { it.userId == "101" }.state)

        val user100SeqBeforeDuplicateLeave = latestSyncSeq(user100.accessToken)
        val duplicateLeave = postWithoutBody<GroupCallSessionDto>(
            token = user101.accessToken,
            path = "/v1/group-calls/${call.callId}/leave"
        )
        assertEquals("ENDED", duplicateLeave.status)
        assertEquals("LEFT", duplicateLeave.participants.first { it.userId == "100" }.state)
        assertEquals("LEFT", duplicateLeave.participants.first { it.userId == "101" }.state)

        val duplicateLeaveSync = getJson<SyncResponse>(
            user100.accessToken,
            "/v1/sync?sinceSeq=$user100SeqBeforeDuplicateLeave"
        )
        assertFalse(duplicateLeaveSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_LEAVE, call.callId))
        assertFalse(duplicateLeaveSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_END, call.callId))
        assertFalse(duplicateLeaveSync.events.anyGroupCallEvent(SocketEventTypes.GROUP_CALL_MEMBER_UPDATE, call.callId))
    }

    private fun mediaEndpoint(userId: String, basePort: Int): MediaEndpointDto {
        return MediaEndpointDto(
            userId = userId,
            ip = "10.0.0.${userId.toInt() % 200}",
            audioPort = basePort,
            videoPort = basePort + 2,
            audioPayloadType = 0,
            videoPayloadType = 96,
            hasAudio = true,
            hasVideo = true
        )
    }

    private fun List<SocketEnvelopeDto>.anyGroupCallEvent(type: String, callId: String): Boolean {
        return any { event ->
            event.type == type &&
                event.payload?.let { payload ->
                    json.decodeFromJsonElement(GroupCallSessionDto.serializer(), payload).callId == callId
                } == true
        }
    }

    private suspend fun ApplicationTestBuilder.latestSyncSeq(token: String): Long {
        return getJson<SyncResponse>(token, "/v1/sync?sinceSeq=0")
            .events
            .maxOfOrNull { it.seq } ?: 0L
    }

    private suspend fun ApplicationTestBuilder.assertNoDuplicateGroupCallCreateEvents(
        token: String,
        sinceSeq: Long
    ) {
        val sync = getJson<SyncResponse>(token, "/v1/sync?sinceSeq=$sinceSeq")
        val unexpected = sync.events.filter {
            it.type in setOf(
                SocketEventTypes.GROUP_CALL_CREATE,
                SocketEventTypes.GROUP_CALL_INVITE,
                SocketEventTypes.GROUP_CALL_MEMBER_UPDATE
            )
        }
        assertTrue(unexpected.isEmpty(), "Unexpected duplicate group call events: ${unexpected.map { it.type }}")
    }

    private suspend fun ApplicationTestBuilder.login(userId: String): AuthSessionResponse {
        val response = client.post("/v1/auth/session") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    AuthSessionRequest(
                        sipUserId = userId,
                        password = userId,
                        deviceId = "test-device"
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return json.decodeFromString(AuthSessionResponse.serializer(), response.bodyAsText())
    }

    private suspend inline fun <reified T> ApplicationTestBuilder.getJson(
        token: String,
        path: String
    ): T {
        val response = client.get(path) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return json.decodeFromString(response.bodyAsText())
    }

    private suspend inline fun <reified T, reified B> ApplicationTestBuilder.postJson(
        token: String,
        path: String,
        body: B
    ): T {
        val response = client.post(path) {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(body))
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return json.decodeFromString(response.bodyAsText())
    }

    private suspend inline fun <reified T> ApplicationTestBuilder.postWithoutBody(
        token: String,
        path: String
    ): T {
        val response = client.post(path) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        return json.decodeFromString(response.bodyAsText())
    }

    private fun ApplicationTestBuilder.configureMessagingServer(): Path {
        val tempDir = Files.createTempDirectory("messaging-server-test")
        environment {
            config = MapApplicationConfig(
                "messaging.dataDir" to tempDir.toString()
            )
        }
        application {
            messagingServerModule()
        }
        return tempDir
    }

    private suspend fun discardInitialSocketEvent(session: io.ktor.client.plugins.websocket.DefaultClientWebSocketSession) {
        nextSocketEvent(session)
    }

    private suspend fun nextSocketEvent(
        session: io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
    ): SocketEnvelopeDto {
        val frame = withTimeout(5_000) { session.incoming.receive() } as Frame.Text
        return json.decodeFromString(SocketEnvelopeDto.serializer(), frame.readText())
    }

    private suspend fun awaitSocketEventType(
        session: io.ktor.client.plugins.websocket.DefaultClientWebSocketSession,
        expectedType: String
    ): SocketEnvelopeDto {
        repeat(5) {
            val event = nextSocketEvent(session)
            if (event.type == expectedType) {
                return event
            }
        }
        throw AssertionError("Did not receive socket event type $expectedType")
    }
}
