package com.example.sip0.domain.service

import com.example.sip0.app.session.SessionStore
import com.example.sip0.data.local.dao.SyncStateDao
import com.example.sip0.data.local.entity.SyncStateEntity
import com.example.sip0.data.remote.api.MessageApi
import com.example.sip0.data.realtime.MessagingSocketManager
import com.example.sip0.data.realtime.SocketDomainEvent
import com.example.sip0.data.realtime.SocketEventParser
import com.example.sip0.domain.model.MessageType
import com.example.sip0.monitor.MessageMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MessageSyncOrchestrator(
    private val scope: CoroutineScope,
    private val sessionStore: SessionStore,
    private val syncStateDao: SyncStateDao,
    private val messageApi: MessageApi,
    private val socketManager: MessagingSocketManager,
    private val parser: SocketEventParser,
    private val friendManager: FriendManager,
    private val messageService: MessageService,
    private val groupCallCoordinator: GroupCallCoordinator,
    private val messageMonitor: MessageMonitor
) {
    private var eventJob: Job? = null

    fun start() {
        if (eventJob?.isActive == true) return
        socketManager.connect()
        eventJob = scope.launch(Dispatchers.IO) {
            syncNow()
            socketManager.events.collectLatest { event ->
                applyEvent(event)
            }
        }
    }

    fun stop() {
        eventJob?.cancel()
        eventJob = null
        socketManager.disconnect()
    }

    suspend fun syncNow() {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        val lastSeq = syncStateDao.getState(ownerUserId)?.lastSeq ?: sessionStore.cached.lastSyncSeq
        val response = messageApi.sync(lastSeq)
        response.events.sortedBy { it.seq }.forEach { envelope ->
            parser.parse(envelope)?.let { applyEvent(it) }
        }
    }

    private suspend fun applyEvent(event: SocketDomainEvent) {
        when (event) {
            is SocketDomainEvent.FriendRequested -> friendManager.applyFriendRequest(event.payload)
            is SocketDomainEvent.FriendAccepted -> friendManager.applyFriendAccepted(event.payload)
            is SocketDomainEvent.MessageCreated -> {
                messageService.upsertRemoteMessage(event.payload)
                val ownerUserId = sessionStore.cached.sipUserId
                if (event.payload.receiverUserId == ownerUserId) {
                    messageMonitor.recordReceived(MessageType.valueOf(event.payload.type.uppercase()))
                }
            }

            is SocketDomainEvent.GroupCreated -> messageService.refreshConversations()

            is SocketDomainEvent.GroupMessageCreated -> {
                messageService.upsertRemoteMessage(event.payload)
                messageMonitor.recordReceived(MessageType.valueOf(event.payload.type.uppercase()))
            }

            is SocketDomainEvent.GroupCallInvite -> groupCallCoordinator.applyInvite(event.payload)
            is SocketDomainEvent.GroupCallCreate -> groupCallCoordinator.applySessionUpdate(event.payload)
            is SocketDomainEvent.GroupCallRinging -> groupCallCoordinator.applyInvite(event.payload)
            is SocketDomainEvent.GroupCallJoin -> groupCallCoordinator.applySessionUpdate(event.payload)
            is SocketDomainEvent.GroupCallLeave -> groupCallCoordinator.applySessionUpdate(event.payload)
            is SocketDomainEvent.GroupCallReject -> groupCallCoordinator.applySessionUpdate(event.payload)
            is SocketDomainEvent.GroupCallIgnore -> groupCallCoordinator.applySessionUpdate(event.payload)
            is SocketDomainEvent.GroupCallMemberUpdate -> groupCallCoordinator.applySessionUpdate(event.payload)
            is SocketDomainEvent.GroupCallMediaUpdate -> groupCallCoordinator.applySessionUpdate(event.payload)
            is SocketDomainEvent.GroupCallEnd -> groupCallCoordinator.applyEnded(event.payload)

            is SocketDomainEvent.MessageDelivered ->
                messageService.applyDeliveryReceipt(event.payload, isRead = false)

            is SocketDomainEvent.MessageRead ->
                messageService.applyDeliveryReceipt(event.payload, isRead = true)

            is SocketDomainEvent.ConversationDeleted ->
                messageService.deleteConversation(event.payload.conversationId)

            is SocketDomainEvent.SyncRequired -> syncNow()
        }

        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isNotBlank()) {
            val now = System.currentTimeMillis()
            syncStateDao.upsert(SyncStateEntity(ownerUserId, event.seq, now))
            sessionStore.updateLastSyncSeq(event.seq)
        }
    }
}
