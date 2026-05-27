package com.example.sip0.messaging.client.core

data class SessionSnapshot(
    val sipUserId: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val displayName: String = "",
    val avatarUrl: String? = null,
    val serverHost: String = "",
    val wsUrl: String = "",
    val lastSyncSeq: Long = 0L
) {
    val isLoggedIn: Boolean
        get() = sipUserId.isNotBlank() && accessToken.isNotBlank()
}
