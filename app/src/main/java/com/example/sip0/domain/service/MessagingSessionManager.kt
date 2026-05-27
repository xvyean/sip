package com.example.sip0.domain.service

import android.os.Build
import com.example.sip0.app.ServerEndpointResolver
import com.example.sip0.app.session.SessionStore
import com.example.sip0.data.remote.api.AuthApi
import com.example.sip0.data.remote.dto.AuthSessionRequest

class MessagingSessionManager(
    private val authApi: AuthApi,
    private val sessionStore: SessionStore,
    private val syncOrchestrator: MessageSyncOrchestrator,
    private val friendManager: FriendManager,
    private val messageService: MessageService
) {
    suspend fun establishSession(
        sipUserId: String,
        password: String,
        serverHost: String
    ) {
        sessionStore.updateServerHost(serverHost)
        val response = authApi.createSession(
            AuthSessionRequest(
                sipUserId = sipUserId,
                password = password,
                deviceId = "${Build.MODEL}-${Build.VERSION.SDK_INT}"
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
        friendManager.refreshAll()
        messageService.refreshConversations()
        syncOrchestrator.start()
    }

    suspend fun logout() {
        syncOrchestrator.stop()
        sessionStore.clear()
    }
}
