package com.example.sip0.domain.service

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.sip0.app.session.SessionStore
import com.example.sip0.data.local.dao.AttachmentDao
import com.example.sip0.data.local.dao.ConversationDao
import com.example.sip0.data.local.dao.FriendDao
import com.example.sip0.data.local.dao.MessageDao
import com.example.sip0.data.local.dao.SyncStateDao
import com.example.sip0.data.local.entity.AttachmentEntity
import com.example.sip0.data.local.entity.ConversationEntity
import com.example.sip0.data.local.entity.MessageEntity
import com.example.sip0.data.local.entity.SyncStateEntity
import com.example.sip0.data.local.relation.MessageWithAttachment
import com.example.sip0.data.remote.newLocalMessageId
import com.example.sip0.data.remote.toEntity
import com.example.sip0.data.remote.api.ConversationApi
import com.example.sip0.data.remote.api.GroupApi
import com.example.sip0.data.remote.api.MessageApi
import com.example.sip0.data.remote.dto.CreateGroupRequest
import com.example.sip0.data.remote.dto.DeliveryReceiptPayload
import com.example.sip0.data.remote.dto.MarkReadRequest
import com.example.sip0.data.remote.dto.MessageDto
import com.example.sip0.data.remote.dto.SendGroupTextMessageRequest
import com.example.sip0.data.remote.dto.SendTextMessageRequest
import com.example.sip0.domain.model.AttachmentDraft
import com.example.sip0.domain.model.AttachmentTransferStatus
import com.example.sip0.domain.model.MessageDirection
import com.example.sip0.domain.model.MessageStatus
import com.example.sip0.domain.model.MessageType
import com.example.sip0.monitor.MessageMonitor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class MessageService(
    private val context: Context,
    private val sessionStore: SessionStore,
    private val conversationApi: ConversationApi,
    private val messageApi: MessageApi,
    private val groupApi: GroupApi,
    private val friendDao: FriendDao,
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val attachmentDao: AttachmentDao,
    private val syncStateDao: SyncStateDao,
    private val messageMonitor: MessageMonitor
) {
    private var fileTransferManager: FileTransferManager? = null

    fun attachFileTransferManager(manager: FileTransferManager) {
        fileTransferManager = manager
    }

    fun observeConversationSummaries(): Flow<List<ConversationEntity>> {
        return sessionStore.session.flatMapLatest { snapshot ->
            if (snapshot.sipUserId.isBlank()) flowOf(emptyList())
            else conversationDao.observeConversations(snapshot.sipUserId)
        }
    }

    fun observeUnreadCount(): Flow<Int> {
        return sessionStore.session.flatMapLatest { snapshot ->
            if (snapshot.sipUserId.isBlank()) flowOf(0)
            else conversationDao.observeUnreadCount(snapshot.sipUserId)
        }
    }

    fun observeConversation(conversationId: String): Flow<List<MessageWithAttachment>> {
        return sessionStore.session.flatMapLatest { snapshot ->
            if (snapshot.sipUserId.isBlank()) flowOf(emptyList())
            else messageDao.observeMessages(snapshot.sipUserId, conversationId)
        }
    }

    suspend fun refreshConversations() {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        conversationDao.upsertAll(conversationApi.getConversations().map { it.toEntity(ownerUserId) })
    }

    suspend fun refreshMessages(conversationId: String) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        conversationApi.getMessages(conversationId).forEach { upsertRemoteMessage(it) }
    }

    suspend fun sendText(peerUserId: String, text: String) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank() || text.isBlank()) return

        val conversationId = directConversationId(ownerUserId, peerUserId)
        val localMessageId = UUID.randomUUID().toString()
        val createdAt = System.currentTimeMillis()

        ensureConversation(ownerUserId, conversationId, peerUserId, peerUserId)
        messageDao.insert(
            MessageEntity(
                ownerUserId = ownerUserId,
                localMessageId = localMessageId,
                conversationId = conversationId,
                clientMessageId = localMessageId,
                senderUserId = ownerUserId,
                receiverUserId = peerUserId,
                type = MessageType.TEXT,
                direction = MessageDirection.OUTGOING,
                textBody = text,
                attachmentId = null,
                status = MessageStatus.PENDING,
                createdAt = createdAt
            )
        )
        updateConversationSummary(ownerUserId, conversationId, peerUserId, "You: $text", createdAt)

        runCatching {
            messageApi.sendText(
                SendTextMessageRequest(
                    clientMessageId = localMessageId,
                    conversationId = conversationId,
                    receiverUserId = peerUserId,
                    text = text
                )
            )
        }.onSuccess {
            upsertRemoteMessage(it, preferredLocalMessageId = localMessageId)
            messageMonitor.recordSent(MessageType.TEXT)
        }.onFailure {
            messageDao.updateDelivery(ownerUserId, localMessageId, MessageStatus.FAILED)
        }
    }

    suspend fun createGroup(name: String, memberUserIds: List<String>): String? {
        if (name.isBlank() || memberUserIds.isEmpty()) return null
        val group = groupApi.createGroup(
            CreateGroupRequest(
                name = name.trim(),
                memberUserIds = memberUserIds.distinct()
            )
        )
        refreshConversations()
        return group.groupId
    }

    suspend fun sendGroupText(groupId: String, conversationId: String, text: String) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank() || groupId.isBlank() || text.isBlank()) return

        val localMessageId = UUID.randomUUID().toString()
        val createdAt = System.currentTimeMillis()
        ensureGroupConversation(
            ownerUserId = ownerUserId,
            conversationId = conversationId,
            groupId = groupId
        )
        messageDao.insert(
            MessageEntity(
                ownerUserId = ownerUserId,
                localMessageId = localMessageId,
                conversationId = conversationId,
                clientMessageId = localMessageId,
                senderUserId = ownerUserId,
                receiverUserId = "",
                type = MessageType.TEXT,
                direction = MessageDirection.OUTGOING,
                textBody = text,
                attachmentId = null,
                status = MessageStatus.PENDING,
                createdAt = createdAt
            )
        )
        updateConversationSummary(ownerUserId, conversationId, "", "You: $text", createdAt)

        runCatching {
            groupApi.sendText(
                groupId = groupId,
                request = SendGroupTextMessageRequest(
                    clientMessageId = localMessageId,
                    text = text
                )
            )
        }.onSuccess {
            upsertRemoteMessage(it, preferredLocalMessageId = localMessageId)
            messageMonitor.recordSent(MessageType.TEXT)
        }.onFailure {
            messageDao.updateDelivery(ownerUserId, localMessageId, MessageStatus.FAILED)
        }
    }

    suspend fun sendAttachment(peerUserId: String, type: MessageType, draft: AttachmentDraft) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        val conversationId = directConversationId(ownerUserId, peerUserId)
        val localMessageId = UUID.randomUUID().toString()
        val attachmentId = UUID.randomUUID().toString()
        val createdAt = System.currentTimeMillis()
        val persisted = copyIntoAppCache(draft)

        ensureConversation(ownerUserId, conversationId, peerUserId, peerUserId)
        attachmentDao.upsert(
            AttachmentEntity(
                ownerUserId = ownerUserId,
                attachmentId = attachmentId,
                messageLocalId = localMessageId,
                fileName = persisted.fileName,
                mimeType = persisted.mimeType,
                sizeBytes = persisted.sizeBytes,
                localPath = persisted.file.absolutePath,
                remoteUrl = null,
                thumbnailUrl = null,
                durationMs = draft.durationMs,
                width = draft.width,
                height = draft.height,
                status = AttachmentTransferStatus.LOCAL_ONLY,
                transferProgress = 0
            )
        )
        messageDao.insert(
            MessageEntity(
                ownerUserId = ownerUserId,
                localMessageId = localMessageId,
                conversationId = conversationId,
                clientMessageId = localMessageId,
                senderUserId = ownerUserId,
                receiverUserId = peerUserId,
                type = type,
                direction = MessageDirection.OUTGOING,
                textBody = null,
                attachmentId = attachmentId,
                status = MessageStatus.UPLOADING,
                createdAt = createdAt
            )
        )
        updateConversationSummary(
            ownerUserId = ownerUserId,
            conversationId = conversationId,
            peerUserId = peerUserId,
            preview = messagePreview(type, null, attachmentDao.getAttachment(ownerUserId, attachmentId)),
            eventTime = createdAt
        )
        fileTransferManager?.enqueueUpload(
            ownerUserId = ownerUserId,
            receiverUserId = peerUserId,
            conversationId = conversationId,
            localMessageId = localMessageId,
            attachmentId = attachmentId,
            messageType = type.name
        )
        messageMonitor.recordSent(type)
    }

    suspend fun sendGroupAttachment(
        groupId: String,
        conversationId: String,
        type: MessageType,
        draft: AttachmentDraft
    ) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank() || groupId.isBlank()) return
        val localMessageId = UUID.randomUUID().toString()
        val attachmentId = UUID.randomUUID().toString()
        val createdAt = System.currentTimeMillis()
        val persisted = copyIntoAppCache(draft)

        ensureGroupConversation(
            ownerUserId = ownerUserId,
            conversationId = conversationId,
            groupId = groupId
        )
        attachmentDao.upsert(
            AttachmentEntity(
                ownerUserId = ownerUserId,
                attachmentId = attachmentId,
                messageLocalId = localMessageId,
                fileName = persisted.fileName,
                mimeType = persisted.mimeType,
                sizeBytes = persisted.sizeBytes,
                localPath = persisted.file.absolutePath,
                remoteUrl = null,
                thumbnailUrl = null,
                durationMs = draft.durationMs,
                width = draft.width,
                height = draft.height,
                status = AttachmentTransferStatus.LOCAL_ONLY,
                transferProgress = 0
            )
        )
        messageDao.insert(
            MessageEntity(
                ownerUserId = ownerUserId,
                localMessageId = localMessageId,
                conversationId = conversationId,
                clientMessageId = localMessageId,
                senderUserId = ownerUserId,
                receiverUserId = "",
                type = type,
                direction = MessageDirection.OUTGOING,
                textBody = null,
                attachmentId = attachmentId,
                status = MessageStatus.UPLOADING,
                createdAt = createdAt
            )
        )
        updateConversationSummary(
            ownerUserId = ownerUserId,
            conversationId = conversationId,
            peerUserId = "",
            preview = messagePreview(type, null, attachmentDao.getAttachment(ownerUserId, attachmentId)),
            eventTime = createdAt
        )
        fileTransferManager?.enqueueUpload(
            ownerUserId = ownerUserId,
            receiverUserId = "",
            conversationId = conversationId,
            localMessageId = localMessageId,
            attachmentId = attachmentId,
            messageType = type.name,
            conversationType = "GROUP",
            groupId = groupId
        )
        messageMonitor.recordSent(type)
    }

    suspend fun markConversationRead(conversationId: String) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        val localIds = messageDao.getUnreadIncomingLocalIds(ownerUserId, conversationId)
        if (localIds.isEmpty()) return

        val serverIds = messageDao.getUnreadIncomingServerIds(ownerUserId, conversationId)
        val now = System.currentTimeMillis()
        messageDao.markLocalIdsRead(ownerUserId, localIds, MessageStatus.READ, now)
        conversationDao.clearUnread(ownerUserId, conversationId, now)
        runCatching {
            if (serverIds.isNotEmpty()) {
                messageApi.markRead(MarkReadRequest(conversationId, serverIds))
            }
        }
        syncStateDao.upsert(SyncStateEntity(ownerUserId, sessionStore.cached.lastSyncSeq, now))
    }

    suspend fun upsertRemoteMessage(
        dto: MessageDto,
        preferredLocalMessageId: String? = null
    ) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return

        val existing = dto.clientMessageId?.let { messageDao.getByClientMessageId(ownerUserId, it) }
            ?: messageDao.getByServerMessageId(ownerUserId, dto.messageId)

        val localMessageId = preferredLocalMessageId
            ?: existing?.localMessageId
            ?: dto.clientMessageId
            ?: newLocalMessageId()

        val attachment = dto.attachment
        val attachmentId = when {
            attachment == null -> existing?.attachmentId
            existing?.attachmentId != null -> existing.attachmentId
            else -> "remote_${attachment.fileId}"
        }

        if (attachment != null && attachmentId != null) {
            attachmentDao.upsert(attachment.toEntity(ownerUserId, attachmentId, localMessageId))
        }

        val entity = dto.toEntity(ownerUserId, localMessageId, attachmentId)
        messageDao.upsert(entity)

        val peerUserId = if (dto.senderUserId == ownerUserId) dto.receiverUserId else dto.senderUserId
        val previewAttachment = attachmentId?.let { attachmentDao.getAttachment(ownerUserId, it) }
        updateConversationSummary(
            ownerUserId = ownerUserId,
            conversationId = dto.conversationId,
            peerUserId = peerUserId,
            preview = messagePreview(entity.type, entity.textBody, previewAttachment),
            eventTime = dto.createdAt
        )
        updateSyncState(dto.seq)
    }

    suspend fun applyDeliveryReceipt(payload: DeliveryReceiptPayload, isRead: Boolean) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return

        val localMessageId = payload.localMessageId
        val clientMessageId = payload.clientMessageId
        val serverMessageId = payload.serverMessageId
        val target = when {
            !localMessageId.isNullOrBlank() -> messageDao.getByLocalId(ownerUserId, localMessageId)
            !clientMessageId.isNullOrBlank() -> messageDao.getByClientMessageId(ownerUserId, clientMessageId)
            !serverMessageId.isNullOrBlank() -> messageDao.getByServerMessageId(ownerUserId, serverMessageId)
            else -> null
        } ?: return

        messageDao.updateDelivery(
            ownerUserId = ownerUserId,
            localMessageId = target.localMessageId,
            status = if (isRead) MessageStatus.READ else MessageStatus.DELIVERED,
            serverMessageId = payload.serverMessageId,
            deliveredAt = payload.deliveredAt,
            readAt = payload.readAt
        )
    }

    suspend fun deleteConversation(conversationId: String) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        messageDao.deleteConversation(ownerUserId, conversationId)
        conversationDao.deleteConversation(ownerUserId, conversationId)
    }

    private suspend fun ensureConversation(
        ownerUserId: String,
        conversationId: String,
        peerUserId: String,
        titleHint: String
    ) {
        if (conversationDao.getConversation(ownerUserId, conversationId) != null) return
        val friend = friendDao.getFriend(ownerUserId, peerUserId)
        conversationDao.upsert(
            ConversationEntity(
                ownerUserId = ownerUserId,
                conversationId = conversationId,
                peerUserId = peerUserId,
                title = friend?.alias ?: friend?.displayName ?: titleHint,
                avatarUrl = friend?.avatarUrl,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private suspend fun ensureGroupConversation(
        ownerUserId: String,
        conversationId: String,
        groupId: String
    ) {
        if (conversationDao.getConversation(ownerUserId, conversationId) != null) return
        val group = runCatching { groupApi.getGroup(groupId) }.getOrNull()
        conversationDao.upsert(
            ConversationEntity(
                ownerUserId = ownerUserId,
                conversationId = conversationId,
                peerUserId = "",
                title = group?.name ?: "Group",
                avatarUrl = group?.avatarUrl,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private suspend fun updateConversationSummary(
        ownerUserId: String,
        conversationId: String,
        peerUserId: String,
        preview: String,
        eventTime: Long
    ) {
        ensureConversation(ownerUserId, conversationId, peerUserId, peerUserId)
        val unreadCount = messageDao.countUnreadIncoming(ownerUserId, conversationId)
        conversationDao.updateSummary(
            ownerUserId = ownerUserId,
            conversationId = conversationId,
            unreadCount = unreadCount,
            preview = preview,
            lastMessageAt = eventTime,
            updatedAt = System.currentTimeMillis()
        )
    }

    private suspend fun updateSyncState(seq: Long?) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank() || seq == null || seq <= sessionStore.cached.lastSyncSeq) return
        val now = System.currentTimeMillis()
        syncStateDao.upsert(SyncStateEntity(ownerUserId, seq, now))
        sessionStore.updateLastSyncSeq(seq)
    }

    private suspend fun copyIntoAppCache(draft: AttachmentDraft): PersistedAttachment {
        return withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val sourceName = draft.fileName.ifBlank {
                queryDisplayName(resolver, draft.uri) ?: "attachment"
            }
            val ext = sourceName.substringAfterLast('.', "")
            val targetDir = File(context.cacheDir, "attachments").apply { mkdirs() }
            val target = File.createTempFile(
                "msg_${System.currentTimeMillis()}_",
                if (ext.isBlank()) "" else ".$ext",
                targetDir
            )
            resolver.openInputStream(draft.uri).use { input ->
                target.outputStream().use { output ->
                    requireNotNull(input) { "Unable to open source attachment" }
                    input.copyTo(output)
                }
            }
            PersistedAttachment(target, sourceName, draft.mimeType, draft.sizeBytes)
        }
    }

    private fun queryDisplayName(contentResolver: ContentResolver, uri: Uri): String? {
        return contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            }
    }

    private data class PersistedAttachment(
        val file: File,
        val fileName: String,
        val mimeType: String,
        val sizeBytes: Long
    )
}
