package com.example.sip0.messaging.client.core

import com.example.sip0.messaging.contract.AttachmentDto
import com.example.sip0.messaging.contract.ConversationDto
import com.example.sip0.messaging.contract.FriendDto
import com.example.sip0.messaging.contract.FriendRequestDto
import com.example.sip0.messaging.contract.MessageDto
import kotlinx.coroutines.flow.Flow
import java.io.File

interface FriendStore {
    fun observeFriends(ownerUserId: String): Flow<List<FriendDto>>
    suspend fun replaceFriends(ownerUserId: String, friends: List<FriendDto>)
    suspend fun replaceRequests(ownerUserId: String, requests: List<FriendRequestDto>)
}

interface ConversationStore {
    fun observeConversations(ownerUserId: String): Flow<List<ConversationDto>>
    suspend fun replaceConversations(ownerUserId: String, conversations: List<ConversationDto>)
}

interface MessageStore {
    fun observeMessages(ownerUserId: String, conversationId: String): Flow<List<MessageDto>>
    suspend fun replaceMessages(ownerUserId: String, conversationId: String, messages: List<MessageDto>)
}

interface AttachmentStore {
    suspend fun updateAttachment(ownerUserId: String, attachment: AttachmentDto, localFile: File? = null)
}

interface SyncStateStore {
    suspend fun getLastSeq(ownerUserId: String): Long
    suspend fun setLastSeq(ownerUserId: String, lastSeq: Long)
}

interface AttachmentTransferScheduler {
    suspend fun upload(
        ownerUserId: String,
        receiverUserId: String,
        conversationId: String,
        messageType: String,
        file: File,
        mimeType: String
    ): MessageDto

    suspend fun download(ownerUserId: String, attachment: AttachmentDto): File
}
