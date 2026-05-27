package com.example.sip0.messaging.server

import com.example.sip0.messaging.contract.ApiAckDto
import com.example.sip0.messaging.contract.AuthSessionRequest
import com.example.sip0.messaging.contract.CreateGroupCallRequest
import com.example.sip0.messaging.contract.CreateGroupRequest
import com.example.sip0.messaging.contract.InviteGroupCallParticipantsRequest
import com.example.sip0.messaging.contract.JoinGroupCallRequest
import com.example.sip0.messaging.contract.MarkReadRequest
import com.example.sip0.messaging.contract.SendGroupTextMessageRequest
import com.example.sip0.messaging.contract.SendGroupFileMessageRequest
import com.example.sip0.messaging.contract.SendFileMessageRequest
import com.example.sip0.messaging.contract.SendFriendRequestRequest
import com.example.sip0.messaging.contract.SendTextMessageRequest
import com.example.sip0.messaging.contract.SocketEnvelopeDto
import com.example.sip0.messaging.contract.SocketEventTypes
import com.example.sip0.messaging.contract.SyncRequiredPayload
import com.example.sip0.messaging.contract.UpdateGroupCallMediaStateRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.MultiPartData
import io.ktor.http.content.PartData
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.plugins.callloging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.ApplicationRequest
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.utils.io.core.readAvailable
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.UUID

fun main() {
    io.ktor.server.netty.EngineMain.main(emptyArray())
}

fun Application.module() {
    messagingServerModule()
}

fun Application.messagingServerModule() {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    val dataDir = resolveDataDir()
    val liveKitConfig = LiveKitConfig(
        url = environment.config.propertyOrNull("livekit.url")?.getString()
            ?: "ws://127.0.0.1:7880",
        apiKey = environment.config.propertyOrNull("livekit.apiKey")?.getString()
            ?: "devkey",
        apiSecret = environment.config.propertyOrNull("livekit.apiSecret")?.getString()
            ?: "secret",
        enabled = environment.config.propertyOrNull("livekit.enabled")?.getString()?.toBooleanStrictOrNull()
            ?: true
    )
    val repository = MessagingRepository(
        dataDir = dataDir,
        json = json,
        liveKitTokenService = LiveKitTokenService(liveKitConfig, json)
    )
    val socketHub = WebSocketHub(json)

    install(CallLogging)
    install(ContentNegotiation) {
        json(json)
    }
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            call.respond(
                cause.status,
                ApiAckDto(success = false, message = cause.message)
            )
        }
        exception<Throwable> { call, cause ->
            this@messagingServerModule.environment.log.error("Unhandled messaging server error", cause)
            call.respond(
                io.ktor.http.HttpStatusCode.InternalServerError,
                ApiAckDto(success = false, message = cause.message ?: "Internal server error")
            )
        }
    }
    install(WebSockets)

    routing {
        get("/health") {
            call.respond(mapOf("status" to "ok"))
        }

        post("/v1/auth/session") {
            val request = call.receive<AuthSessionRequest>()
            call.respond(repository.createSession(request, call.request.toWebSocketUrl()))
        }

        get("/v1/friends") {
            call.respond(repository.listFriends(call.requireUserId(repository)))
        }

        get("/v1/friends/requests") {
            call.respond(repository.listFriendRequests(call.requireUserId(repository)))
        }

        post("/v1/friends/requests") {
            val userId = call.requireUserId(repository)
            val request = call.receive<SendFriendRequestRequest>()
            val result = repository.sendFriendRequest(userId, request)
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/friends/requests/{requestId}/accept") {
            val userId = call.requireUserId(repository)
            val result = repository.acceptFriendRequest(
                userId = userId,
                requestId = call.parameters["requestId"].orEmpty()
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/friends/requests/{requestId}/reject") {
            call.respond(
                repository.rejectFriendRequest(
                    userId = call.requireUserId(repository),
                    requestId = call.parameters["requestId"].orEmpty()
                )
            )
        }

        get("/v1/conversations") {
            call.respond(repository.listConversations(call.requireUserId(repository)))
        }

        get("/v1/conversations/{conversationId}/messages") {
            call.respond(
                repository.listMessages(
                    userId = call.requireUserId(repository),
                    conversationId = call.parameters["conversationId"].orEmpty(),
                    cursor = call.request.queryParameters["cursor"]
                )
            )
        }

        post("/v1/groups") {
            val userId = call.requireUserId(repository)
            val request = call.receive<CreateGroupRequest>()
            val result = repository.createGroup(userId, request)
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        get("/v1/groups") {
            call.respond(repository.listGroups(call.requireUserId(repository)))
        }

        get("/v1/groups/{groupId}") {
            val userId = call.requireUserId(repository)
            call.respond(repository.getGroup(userId, call.parameters["groupId"].orEmpty()))
        }

        post("/v1/groups/{groupId}/messages/text") {
            val userId = call.requireUserId(repository)
            val request = call.receive<SendGroupTextMessageRequest>()
            val result = repository.sendGroupTextMessage(
                userId = userId,
                groupId = call.parameters["groupId"].orEmpty(),
                request = request
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/groups/{groupId}/messages/file") {
            val userId = call.requireUserId(repository)
            val request = call.receive<SendGroupFileMessageRequest>()
            val result = repository.sendGroupFileMessage(
                userId = userId,
                groupId = call.parameters["groupId"].orEmpty(),
                request = request
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/groups/{groupId}/calls") {
            val userId = call.requireUserId(repository)
            val request = call.receive<CreateGroupCallRequest>()
            val result = repository.createGroupCall(
                userId = userId,
                groupId = call.parameters["groupId"].orEmpty(),
                request = request
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        get("/v1/groups/{groupId}/calls/active") {
            val userId = call.requireUserId(repository)
            call.respond(repository.activeGroupCall(userId, call.parameters["groupId"].orEmpty()))
        }

        post("/v1/group-calls/{callId}/join") {
            val userId = call.requireUserId(repository)
            val request = call.receive<JoinGroupCallRequest>()
            val result = repository.joinGroupCall(
                userId = userId,
                callId = call.parameters["callId"].orEmpty(),
                request = request
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/group-calls/{callId}/ringing") {
            val userId = call.requireUserId(repository)
            val result = repository.markGroupCallRinging(
                userId = userId,
                callId = call.parameters["callId"].orEmpty()
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/group-calls/{callId}/participants/invite") {
            val userId = call.requireUserId(repository)
            val request = call.receive<InviteGroupCallParticipantsRequest>()
            val result = repository.inviteGroupCallParticipants(
                userId = userId,
                callId = call.parameters["callId"].orEmpty(),
                request = request
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/group-calls/{callId}/reject") {
            val userId = call.requireUserId(repository)
            val result = repository.rejectGroupCall(
                userId = userId,
                callId = call.parameters["callId"].orEmpty()
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/group-calls/{callId}/ignore") {
            val userId = call.requireUserId(repository)
            val result = repository.ignoreGroupCall(
                userId = userId,
                callId = call.parameters["callId"].orEmpty()
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/group-calls/{callId}/leave") {
            val userId = call.requireUserId(repository)
            val result = repository.leaveGroupCall(
                userId = userId,
                callId = call.parameters["callId"].orEmpty()
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/group-calls/{callId}/end") {
            val userId = call.requireUserId(repository)
            val result = repository.endGroupCall(
                userId = userId,
                callId = call.parameters["callId"].orEmpty()
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/group-calls/{callId}/media-state") {
            val userId = call.requireUserId(repository)
            val request = call.receive<UpdateGroupCallMediaStateRequest>()
            val result = repository.updateGroupCallMediaState(
                userId = userId,
                callId = call.parameters["callId"].orEmpty(),
                request = request
            )
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/messages/text") {
            val userId = call.requireUserId(repository)
            val request = call.receive<SendTextMessageRequest>()
            val result = repository.sendTextMessage(userId, request)
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/messages/file") {
            val userId = call.requireUserId(repository)
            val request = call.receive<SendFileMessageRequest>()
            val result = repository.sendFileMessage(userId, request)
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        post("/v1/messages/read") {
            val userId = call.requireUserId(repository)
            val request = call.receive<MarkReadRequest>()
            val result = repository.markRead(userId, request)
            socketHub.publishAll(result.events)
            call.respond(result.response)
        }

        get("/v1/sync") {
            val userId = call.requireUserId(repository)
            val sinceSeq = call.request.queryParameters["sinceSeq"]?.toLongOrNull() ?: 0L
            call.respond(repository.sync(userId, sinceSeq))
        }

        post("/v1/files") {
            val userId = call.requireUserId(repository)
            val upload = saveUpload(dataDir, call.receiveMultipart())
            call.respond(
                repository.saveAttachment(
                    userId = userId,
                    fileName = upload.fileName,
                    mimeType = upload.mimeType,
                    size = upload.size,
                    storedPath = upload.path,
                    publicBaseUrl = call.request.toHttpBaseUrl(),
                    durationMs = upload.durationMs,
                    width = upload.width,
                    height = upload.height
                )
            )
        }

        get("/v1/files/{fileId}") {
            call.requireUserId(repository)
            val attachment = repository.getAttachmentMetadata(call.parameters["fileId"].orEmpty())
                ?: throw ApiException(io.ktor.http.HttpStatusCode.NotFound, "Attachment not found")
            call.respond(attachment)
        }

        get("/v1/files/content/{fileId}") {
            call.requireUserId(repository)
            val fileRecord = repository.getAttachmentContent(call.parameters["fileId"].orEmpty())
                ?: throw ApiException(io.ktor.http.HttpStatusCode.NotFound, "Attachment not found")
            call.response.headers.append(
                HttpHeaders.ContentDisposition,
                """attachment; filename="${fileRecord.fileName}""""
            )
            call.response.headers.append(
                HttpHeaders.ContentType,
                fileRecord.mimeType
            )
            call.respondBytes(
                bytes = fileRecord.file.readBytes(),
                contentType = ContentType.parse(fileRecord.mimeType)
            )
        }

        webSocket("/ws") {
            val userId = runCatching { call.requireUserId(repository) }.getOrNull()
            if (userId == null) {
                send(Frame.Close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Unauthorized")))
                cancel("Unauthorized websocket request")
                return@webSocket
            }

            socketHub.register(userId, this)
            socketHub.publish(
                userId = userId,
                envelope = SocketEnvelopeDto(
                    type = SocketEventTypes.SYNC_REQUIRED,
                    seq = repository.currentSequence(),
                    payload = json.encodeToJsonElement(
                        SyncRequiredPayload.serializer(),
                        SyncRequiredPayload()
                    ).jsonObject
                )
            )

            try {
                for (frame in incoming) {
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        if (text.contains("\"type\":\"ping\"") || text.contains("\"type\": \"ping\"")) {
                            send(Frame.Text("""{"type":"pong"}"""))
                        }
                    }
                }
            } finally {
                socketHub.unregister(userId, this)
            }
        }
    }
}

private fun Application.resolveDataDir(): Path {
    val configured = environment.config.propertyOrNull("messaging.dataDir")?.getString() ?: "./data"
    val dataDir = Paths.get(configured).toAbsolutePath().normalize()
    Files.createDirectories(dataDir)
    return dataDir
}

private fun ApplicationCall.requireUserId(repository: MessagingRepository): String {
    return repository.requireUserId(request.headers[HttpHeaders.Authorization])
}

private suspend fun saveUpload(
    dataDir: Path,
    multipart: MultiPartData
): UploadPayload {
    val uploadsDir = dataDir.resolve("uploads")
    Files.createDirectories(uploadsDir)

    var payload: UploadPayload? = null
    var durationMs: Long? = null
    var width: Int? = null
    var height: Int? = null
    while (true) {
        val part = multipart.readPart() ?: break
        when (part) {
            is PartData.FormItem -> {
                when (part.name) {
                    "durationMs" -> durationMs = part.value.toLongOrNull()?.takeIf { it > 0L }
                    "width" -> width = part.value.toIntOrNull()?.takeIf { it > 0 }
                    "height" -> height = part.value.toIntOrNull()?.takeIf { it > 0 }
                }
            }

            is PartData.FileItem -> {
                val originalFileName = part.originalFileName?.ifBlank { null } ?: "attachment.bin"
                val sanitized = originalFileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val fileId = UUID.randomUUID().toString()
                val target = uploadsDir.resolve("${fileId}_$sanitized")
                val size = part.provider().use { input ->
                    Files.newOutputStream(target).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (!input.endOfInput) {
                            val read = input.readAvailable(buffer, 0, buffer.size)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_UPLOAD_BYTES) {
                                Files.deleteIfExists(target)
                                throw ApiException(io.ktor.http.HttpStatusCode.PayloadTooLarge, "File is too large")
                            }
                            output.write(buffer, 0, read)
                        }
                        total
                    }
                }
                payload = UploadPayload(
                    fileName = originalFileName,
                    mimeType = part.contentType?.toString() ?: ContentType.Application.OctetStream.toString(),
                    size = size,
                    path = target,
                    durationMs = durationMs,
                    width = width,
                    height = height
                )
            }

            else -> Unit
        }
        part.dispose()
    }

    return (payload ?: throw ApiException(io.ktor.http.HttpStatusCode.BadRequest, "Missing file part")).copy(
        durationMs = durationMs,
        width = width,
        height = height
    )
}

private fun ApplicationRequest.toHttpBaseUrl(): String {
    val origin = origin
    val portSuffix = when {
        origin.scheme == "http" && origin.serverPort == 80 -> ""
        origin.scheme == "https" && origin.serverPort == 443 -> ""
        else -> ":${origin.serverPort}"
    }
    return "${origin.scheme}://${origin.serverHost}$portSuffix"
}

private fun ApplicationRequest.toWebSocketUrl(): String {
    val origin = origin
    val scheme = if (origin.scheme == "https") "wss" else "ws"
    val portSuffix = when {
        scheme == "ws" && origin.serverPort == 80 -> ""
        scheme == "wss" && origin.serverPort == 443 -> ""
        else -> ":${origin.serverPort}"
    }
    return "$scheme://${origin.serverHost}$portSuffix/ws"
}

private const val MAX_UPLOAD_BYTES = 100L * 1024L * 1024L

private data class UploadPayload(
    val fileName: String,
    val mimeType: String,
    val size: Long,
    val path: Path,
    val durationMs: Long?,
    val width: Int?,
    val height: Int?
)
