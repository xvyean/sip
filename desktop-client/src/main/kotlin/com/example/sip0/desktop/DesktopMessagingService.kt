package com.example.sip0.desktop

import com.example.sip0.messaging.client.core.ServerEndpointResolver
import com.example.sip0.messaging.client.core.SessionStorePort
import com.example.sip0.messaging.client.core.SocketDomainEvent
import com.example.sip0.messaging.client.core.MessagingSocketManager
import com.example.sip0.messaging.client.core.SocketEventParser
import com.example.sip0.messaging.client.core.api.AuthApi
import com.example.sip0.messaging.client.core.api.ConversationApi
import com.example.sip0.messaging.client.core.api.FileApi
import com.example.sip0.messaging.client.core.api.FriendApi
import com.example.sip0.messaging.client.core.api.GroupApi
import com.example.sip0.messaging.client.core.api.MessageApi
import com.example.sip0.messaging.contract.AttachmentDto
import com.example.sip0.messaging.contract.AuthSessionRequest
import com.example.sip0.messaging.contract.CreateGroupRequest
import com.example.sip0.messaging.contract.FriendRequestDto
import com.example.sip0.messaging.contract.MarkReadRequest
import com.example.sip0.messaging.contract.SendFileMessageRequest
import com.example.sip0.messaging.contract.SendFriendRequestRequest
import com.example.sip0.messaging.contract.SendGroupFileMessageRequest
import com.example.sip0.messaging.contract.SendGroupTextMessageRequest
import com.example.sip0.messaging.contract.SendTextMessageRequest
import com.example.sip0.messaging.contract.directConversationIdFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.awt.Desktop
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class DesktopMessagingService(
    private val scope: CoroutineScope,
    private val sessionStore: SessionStorePort,
    private val database: DesktopDatabase,
    private val authApi: AuthApi,
    private val friendApi: FriendApi,
    private val conversationApi: ConversationApi,
    private val messageApi: MessageApi,
    private val groupApi: GroupApi,
    private val fileApi: FileApi,
    private val socketManager: MessagingSocketManager,
    private val parser: SocketEventParser,
    private val cacheDir: Path,
    private val messageMonitor: DesktopMessageMonitor
) {
    private val _friends = MutableStateFlow(emptyList<DesktopFriend>())
    val friends: StateFlow<List<DesktopFriend>> = _friends.asStateFlow()

    private val _requests = MutableStateFlow(emptyList<DesktopFriendRequest>())
    val requests: StateFlow<List<DesktopFriendRequest>> = _requests.asStateFlow()

    private val _conversations = MutableStateFlow(emptyList<DesktopConversation>())
    val conversations: StateFlow<List<DesktopConversation>> = _conversations.asStateFlow()

    private val _messages = MutableStateFlow(emptyList<DesktopMessage>())
    val messages: StateFlow<List<DesktopMessage>> = _messages.asStateFlow()

    private val _status = MutableStateFlow("Not connected")
    val status: StateFlow<String> = _status.asStateFlow()

    private var socketJob: Job? = null
    private var currentConversationId: String? = null
    var socketEventObserver: ((SocketDomainEvent) -> Unit)? = null

    init {
        scope.launch(Dispatchers.IO) {
            val ownerUserId = sessionStore.cached.sipUserId
            if (ownerUserId.isNotBlank()) {
                loadFromDatabase(ownerUserId)
            }
        }
    }

    suspend fun establishSession(
        sipUserId: String,
        password: String,
        serverHost: String
    ) {
        sessionStore.updateServerHost(serverHost)
        _status.value = "Connecting messaging..."
        val response = authApi.createSession(
            AuthSessionRequest(
                sipUserId = sipUserId,
                password = password,
                deviceId = "desktop-${System.getProperty("user.name").orEmpty()}"
            )
        )
        sessionStore.saveSession(
            sipUserId = response.userProfile.userId,
            accessToken = response.accessToken,
            refreshToken = response.refreshToken,
            displayName = response.userProfile.displayName,
            avatarUrl = response.userProfile.avatarUrl,
            serverHost = serverHost,
            wsUrl = response.wsUrl ?: ServerEndpointResolver.defaultWebSocketUrl(serverHost),
            lastSyncSeq = response.lastSyncSeq
        )
        refreshAll()
        startSocketSync()
        _status.value = "Messaging connected"
    }

    suspend fun logout() {
        socketJob?.cancel()
        socketJob = null
        socketManager.disconnect()
        sessionStore.clear()
        currentConversationId = null
        _friends.value = emptyList()
        _requests.value = emptyList()
        _conversations.value = emptyList()
        _messages.value = emptyList()
        _status.value = "Not connected"
    }

    suspend fun refreshAll() {
        refreshFriends()
        refreshRequests()
        refreshConversations()
        currentConversationId?.let { refreshMessages(it) }
        syncNow()
    }

    suspend fun refreshFriends() {
        val ownerUserId = ownerUserId() ?: return
        database.replaceFriends(ownerUserId, friendApi.getFriends())
        _friends.value = database.getFriends(ownerUserId)
    }

    suspend fun refreshRequests() {
        val ownerUserId = ownerUserId() ?: return
        database.replaceFriendRequests(ownerUserId, friendApi.getFriendRequests())
        _requests.value = database.getFriendRequests(ownerUserId)
    }

    suspend fun refreshConversations() {
        val ownerUserId = ownerUserId() ?: return
        database.replaceConversations(ownerUserId, conversationApi.getConversations())
        _conversations.value = database.getConversations(ownerUserId)
    }

    suspend fun refreshMessages(conversationId: String) {
        val ownerUserId = ownerUserId() ?: return
        currentConversationId = conversationId
        database.replaceMessages(ownerUserId, conversationId, conversationApi.getMessages(conversationId))
        val loaded = database.getMessages(ownerUserId, conversationId)
        _messages.value = loaded
        autoCacheVoiceMessages(ownerUserId, loaded)
    }

    suspend fun selectConversation(conversationId: String) {
        refreshMessages(conversationId)
        markConversationRead(conversationId)
    }

    suspend fun sendFriendRequest(targetUserId: String, message: String?) {
        friendApi.sendFriendRequest(
            SendFriendRequestRequest(targetUserId = targetUserId, message = message?.ifBlank { null })
        )
        refreshRequests()
    }

    suspend fun acceptRequest(request: DesktopFriendRequest) {
        friendApi.acceptRequest(request.requestId)
        refreshFriends()
        refreshRequests()
    }

    suspend fun rejectRequest(request: DesktopFriendRequest) {
        friendApi.rejectRequest(request.requestId)
        refreshRequests()
    }

    suspend fun sendText(peerUserId: String, text: String) {
        val ownerUserId = ownerUserId() ?: return
        if (text.isBlank()) return
        val conversationId = directConversationIdFor(ownerUserId, peerUserId)
        messageApi.sendText(
            SendTextMessageRequest(
                clientMessageId = UUID.randomUUID().toString(),
                conversationId = conversationId,
                receiverUserId = peerUserId,
                text = text
            )
        )
        messageMonitor.recordSent("TEXT")
        refreshMessages(conversationId)
        refreshConversations()
    }

    suspend fun sendGroupText(groupId: String, conversationId: String, text: String) {
        if (ownerUserId() == null || text.isBlank()) return
        groupApi.sendText(
            groupId = groupId,
            request = SendGroupTextMessageRequest(
                clientMessageId = UUID.randomUUID().toString(),
                text = text
            )
        )
        messageMonitor.recordSent("TEXT")
        refreshMessages(conversationId)
        refreshConversations()
    }

    suspend fun createGroupWithFriends(name: String, friends: List<DesktopFriend>): String? {
        if (friends.isEmpty()) return null
        val group = groupApi.createGroup(
            CreateGroupRequest(
                name = name,
                memberUserIds = friends.map { it.userId }
            )
        )
        refreshConversations()
        return group.groupId
    }

    suspend fun sendAttachment(
        peerUserId: String,
        type: String,
        file: File,
        mimeType: String,
        durationMs: Long? = null
    ) {
        val ownerUserId = ownerUserId() ?: return
        val conversationId = directConversationIdFor(ownerUserId, peerUserId)
        val uploaded = uploadAttachment(file, mimeType, durationMs)
        messageApi.sendFile(
            SendFileMessageRequest(
                clientMessageId = UUID.randomUUID().toString(),
                conversationId = conversationId,
                receiverUserId = peerUserId,
                type = type,
                fileId = uploaded.fileId
            )
        )
        messageMonitor.recordSent(type)
        refreshMessages(conversationId)
        refreshConversations()
    }

    suspend fun sendGroupAttachment(
        groupId: String,
        conversationId: String,
        type: String,
        file: File,
        mimeType: String,
        durationMs: Long? = null
    ) {
        if (ownerUserId() == null) return
        val uploaded = uploadAttachment(file, mimeType, durationMs)
        groupApi.sendFile(
            groupId = groupId,
            request = SendGroupFileMessageRequest(
                clientMessageId = UUID.randomUUID().toString(),
                type = type,
                fileId = uploaded.fileId
            )
        )
        messageMonitor.recordSent(type)
        refreshMessages(conversationId)
        refreshConversations()
    }

    suspend fun downloadAttachment(attachment: DesktopAttachment): File {
        val ownerUserId = ownerUserId() ?: error("Not logged in")
        Files.createDirectories(cacheDir.resolve("downloads"))
        val safeName = attachment.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = cacheDir.resolve("downloads").resolve("${attachment.fileId}_$safeName").toFile()
        if (!target.exists()) {
            val temp = target.resolveSibling("${target.name}.part")
            if (temp.exists()) temp.delete()
            val body = fileApi.downloadContent(attachment.fileId)
            try {
                body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
            } catch (error: Throwable) {
                temp.delete()
                throw error
            }
        }
        database.updateAttachmentLocalPath(ownerUserId, attachment.fileId, target.absolutePath)
        currentConversationId?.let { _messages.value = database.getMessages(ownerUserId, it) }
        return target
    }

    suspend fun openAttachment(attachment: DesktopAttachment) {
        val localFile = if (!attachment.localPath.isNullOrBlank()) {
            File(attachment.localPath)
        } else {
            downloadAttachment(attachment)
        }
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().open(localFile)
        }
    }

    suspend fun syncNow() {
        val ownerUserId = ownerUserId() ?: return
        val lastSeq = maxOf(database.getLastSeq(ownerUserId), sessionStore.cached.lastSyncSeq)
        val response = messageApi.sync(lastSeq)
        response.events.sortedBy { it.seq }.forEach { envelope ->
            parser.parse(envelope)?.let { event ->
                applySocketEvent(event)
                database.setLastSeq(ownerUserId, event.seq)
                sessionStore.updateLastSyncSeq(event.seq)
            }
        }
    }

    private fun startSocketSync() {
        if (socketJob?.isActive == true) return
        socketManager.connect()
        socketJob = scope.launch(Dispatchers.IO) {
            socketManager.events.collectLatest { event ->
                applySocketEvent(event)
                ownerUserId()?.let { owner ->
                    database.setLastSeq(owner, event.seq)
                    sessionStore.updateLastSyncSeq(event.seq)
                }
            }
        }
    }

    private suspend fun applySocketEvent(event: SocketDomainEvent) {
        socketEventObserver?.invoke(event)
        when (event) {
            is SocketDomainEvent.FriendRequested -> {
                refreshRequests()
                refreshFriends()
            }

            is SocketDomainEvent.FriendAccepted -> {
                refreshFriends()
                refreshRequests()
            }

            is SocketDomainEvent.MessageCreated -> {
                ownerUserId()?.let { owner ->
                    messageMonitor.recordReceivedIfIncoming(owner, event.payload)
                }
                refreshConversations()
                currentConversationId?.let { refreshMessages(it) }
            }

            is SocketDomainEvent.GroupCreated,
            is SocketDomainEvent.GroupMessageCreated,
            is SocketDomainEvent.GroupCallCreate,
            is SocketDomainEvent.GroupCallInvite,
            is SocketDomainEvent.GroupCallRinging,
            is SocketDomainEvent.GroupCallJoin,
            is SocketDomainEvent.GroupCallLeave,
            is SocketDomainEvent.GroupCallReject,
            is SocketDomainEvent.GroupCallIgnore,
            is SocketDomainEvent.GroupCallMemberUpdate,
            is SocketDomainEvent.GroupCallMediaUpdate,
            is SocketDomainEvent.GroupCallEnd -> {
                refreshConversations()
                currentConversationId?.let { refreshMessages(it) }
            }

            is SocketDomainEvent.MessageDelivered,
            is SocketDomainEvent.MessageRead,
            is SocketDomainEvent.ConversationDeleted,
            is SocketDomainEvent.SyncRequired -> {
                refreshConversations()
                currentConversationId?.let { refreshMessages(it) }
            }
        }
    }

    private suspend fun markConversationRead(conversationId: String) {
        val ownerUserId = ownerUserId() ?: return
        val serverIds = database.getUnreadServerIds(ownerUserId, conversationId)
        if (serverIds.isEmpty()) return
        messageApi.markRead(MarkReadRequest(conversationId = conversationId, messageIds = serverIds))
        refreshMessages(conversationId)
        refreshConversations()
    }

    private fun loadFromDatabase(ownerUserId: String) {
        _friends.value = database.getFriends(ownerUserId)
        _requests.value = database.getFriendRequests(ownerUserId)
        _conversations.value = database.getConversations(ownerUserId)
        currentConversationId?.let {
            _messages.value = database.getMessages(ownerUserId, it)
        }
    }

    fun markVoiceListened(messageId: String) {
        val ownerUserId = ownerUserId() ?: return
        database.markVoiceListened(ownerUserId, messageId)
        currentConversationId?.let { _messages.value = database.getMessages(ownerUserId, it) }
    }

    private suspend fun autoCacheVoiceMessages(ownerUserId: String, messages: List<DesktopMessage>) {
        messages.asSequence()
            .filter { it.senderUserId != ownerUserId && it.type.equals("AUDIO", ignoreCase = true) }
            .mapNotNull { it.attachment }
            .filter { it.localPath.isNullOrBlank() }
            .forEach { attachment ->
                scope.launch(Dispatchers.IO) {
                    runCatching { downloadAttachment(attachment) }
                }
            }
    }

    private suspend fun uploadAttachment(file: File, mimeType: String, durationMs: Long? = null): AttachmentDto {
        val requestBody = file.asRequestBody(mimeType.toMediaTypeOrNull())
        val part = MultipartBody.Part.createFormData("file", file.name, requestBody)
        return fileApi.uploadFile(
            filePart = part,
            durationMs = durationMs?.toString()?.toRequestBody(MultipartBody.FORM)
        )
    }

    private fun ownerUserId(): String? {
        return sessionStore.cached.sipUserId.ifBlank { null }
    }
}
