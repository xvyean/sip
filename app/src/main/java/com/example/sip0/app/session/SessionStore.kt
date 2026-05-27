package com.example.sip0.app.session

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.sip0.domain.service.GroupCallSessionStorePort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val Context.sessionDataStore by preferencesDataStore(name = "sip0_session")

class SessionStore(
    private val context: Context,
    scope: CoroutineScope
) : GroupCallSessionStorePort {
    private val accessTokenKey = stringPreferencesKey("access_token")
    private val refreshTokenKey = stringPreferencesKey("refresh_token")
    private val sipUserIdKey = stringPreferencesKey("sip_user_id")
    private val displayNameKey = stringPreferencesKey("display_name")
    private val avatarUrlKey = stringPreferencesKey("avatar_url")
    private val serverHostKey = stringPreferencesKey("server_host")
    private val wsUrlKey = stringPreferencesKey("ws_url")
    private val lastSyncSeqKey = longPreferencesKey("last_sync_seq")

    val session: StateFlow<SessionSnapshot> = context.sessionDataStore.data
        .map(::preferencesToSnapshot)
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = SessionSnapshot()
        )

    @Volatile
    override var cached: SessionSnapshot = SessionSnapshot()
        private set

    init {
        scope.launch(Dispatchers.IO) {
            session.collect { cached = it }
        }
    }

    suspend fun updateServerHost(serverHost: String) {
        cached = cached.copy(serverHost = serverHost)
        context.sessionDataStore.edit { prefs ->
            prefs[serverHostKey] = serverHost
        }
    }

    suspend fun saveSession(
        sipUserId: String,
        accessToken: String,
        refreshToken: String,
        displayName: String,
        avatarUrl: String?,
        serverHost: String,
        wsUrl: String,
        lastSyncSeq: Long
    ) {
        cached = SessionSnapshot(
            sipUserId = sipUserId,
            accessToken = accessToken,
            refreshToken = refreshToken,
            displayName = displayName,
            avatarUrl = avatarUrl,
            serverHost = serverHost,
            wsUrl = wsUrl,
            lastSyncSeq = lastSyncSeq
        )
        context.sessionDataStore.edit { prefs ->
            prefs[sipUserIdKey] = sipUserId
            prefs[accessTokenKey] = accessToken
            prefs[refreshTokenKey] = refreshToken
            prefs[displayNameKey] = displayName
            if (avatarUrl.isNullOrBlank()) {
                prefs.remove(avatarUrlKey)
            } else {
                prefs[avatarUrlKey] = avatarUrl
            }
            prefs[serverHostKey] = serverHost
            prefs[wsUrlKey] = wsUrl
            prefs[lastSyncSeqKey] = lastSyncSeq
        }
    }

    suspend fun updateLastSyncSeq(lastSyncSeq: Long) {
        cached = cached.copy(lastSyncSeq = lastSyncSeq)
        context.sessionDataStore.edit { prefs ->
            prefs[lastSyncSeqKey] = lastSyncSeq
        }
    }

    suspend fun clear() {
        cached = SessionSnapshot()
        context.sessionDataStore.edit { it.clear() }
    }

    private fun preferencesToSnapshot(prefs: Preferences): SessionSnapshot {
        return SessionSnapshot(
            sipUserId = prefs[sipUserIdKey].orEmpty(),
            accessToken = prefs[accessTokenKey].orEmpty(),
            refreshToken = prefs[refreshTokenKey].orEmpty(),
            displayName = prefs[displayNameKey].orEmpty(),
            avatarUrl = prefs[avatarUrlKey],
            serverHost = prefs[serverHostKey].orEmpty(),
            wsUrl = prefs[wsUrlKey].orEmpty(),
            lastSyncSeq = prefs[lastSyncSeqKey] ?: 0L
        )
    }
}
