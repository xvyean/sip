package com.example.sip0.domain.service

import com.example.sip0.app.session.SessionStore
import com.example.sip0.data.local.dao.FriendDao
import com.example.sip0.data.local.dao.FriendRequestDao
import com.example.sip0.data.remote.api.FriendApi
import com.example.sip0.data.remote.dto.FriendDto
import com.example.sip0.data.remote.dto.FriendRequestDto
import com.example.sip0.data.remote.dto.SendFriendRequestRequest
import com.example.sip0.data.remote.toEntity
import com.example.sip0.domain.model.FriendRequestStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

@OptIn(ExperimentalCoroutinesApi::class)
class FriendManager(
    private val sessionStore: SessionStore,
    private val friendApi: FriendApi,
    private val friendDao: FriendDao,
    private val requestDao: FriendRequestDao
) {
    fun observeFriends(): Flow<List<com.example.sip0.data.local.entity.FriendEntity>> {
        return sessionStore.session.flatMapLatest { snapshot ->
            if (snapshot.sipUserId.isBlank()) flowOf(emptyList())
            else friendDao.observeFriends(snapshot.sipUserId)
        }
    }

    fun observeRequests(): Flow<List<com.example.sip0.data.local.entity.FriendRequestEntity>> {
        return sessionStore.session.flatMapLatest { snapshot ->
            if (snapshot.sipUserId.isBlank()) flowOf(emptyList())
            else requestDao.observeRequests(snapshot.sipUserId)
        }
    }

    suspend fun refreshAll() {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        val friends = friendApi.getFriends().map { it.toEntity(ownerUserId) }
        val requests = friendApi.getFriendRequests().map { it.toEntity(ownerUserId) }
        friendDao.clearOwner(ownerUserId)
        requestDao.clearOwner(ownerUserId)
        friendDao.upsertAll(friends)
        requestDao.upsertAll(requests)
    }

    suspend fun sendFriendRequest(targetUserId: String, message: String?) {
        friendApi.sendFriendRequest(SendFriendRequestRequest(targetUserId, message))
        refreshAll()
    }

    suspend fun acceptRequest(requestId: String) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        friendApi.acceptRequest(requestId)
        requestDao.updateStatus(
            ownerUserId = ownerUserId,
            requestId = requestId,
            statusName = FriendRequestStatus.ACCEPTED.name,
            updatedAt = System.currentTimeMillis()
        )
        refreshAll()
    }

    suspend fun rejectRequest(requestId: String) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        friendApi.rejectRequest(requestId)
        requestDao.updateStatus(
            ownerUserId = ownerUserId,
            requestId = requestId,
            statusName = FriendRequestStatus.REJECTED.name,
            updatedAt = System.currentTimeMillis()
        )
        refreshAll()
    }

    suspend fun applyFriendRequest(event: FriendRequestDto) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        requestDao.upsertAll(listOf(event.toEntity(ownerUserId)))
    }

    suspend fun applyFriendAccepted(event: FriendDto) {
        val ownerUserId = sessionStore.cached.sipUserId
        if (ownerUserId.isBlank()) return
        friendDao.upsertAll(listOf(event.toEntity(ownerUserId)))
        refreshAll()
    }
}
