package com.example.sip0.messaging.client.core

import kotlinx.coroutines.flow.StateFlow

interface SessionStorePort {
    val session: StateFlow<SessionSnapshot>
    val cached: SessionSnapshot

    suspend fun updateServerHost(serverHost: String)

    suspend fun saveSession(
        sipUserId: String,
        accessToken: String,
        refreshToken: String,
        displayName: String,
        avatarUrl: String?,
        serverHost: String,
        wsUrl: String,
        lastSyncSeq: Long
    )

    suspend fun updateLastSyncSeq(lastSyncSeq: Long)

    suspend fun clear()
}
