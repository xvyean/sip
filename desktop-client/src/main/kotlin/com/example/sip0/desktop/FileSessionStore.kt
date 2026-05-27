package com.example.sip0.desktop

import com.example.sip0.messaging.client.core.SessionSnapshot
import com.example.sip0.messaging.client.core.SessionStorePort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

class FileSessionStore(
    private val scope: CoroutineScope,
    private val filePath: Path
) : SessionStorePort {
    private val _session = MutableStateFlow(loadSnapshot())
    override val session: StateFlow<SessionSnapshot> = _session

    @Volatile
    override var cached: SessionSnapshot = _session.value
        private set

    init {
        scope.launch(Dispatchers.IO) {
            session.collect { cached = it }
        }
    }

    override suspend fun updateServerHost(serverHost: String) {
        persist(cached.copy(serverHost = serverHost))
    }

    override suspend fun saveSession(
        sipUserId: String,
        accessToken: String,
        refreshToken: String,
        displayName: String,
        avatarUrl: String?,
        serverHost: String,
        wsUrl: String,
        lastSyncSeq: Long
    ) {
        persist(
            SessionSnapshot(
                sipUserId = sipUserId,
                accessToken = accessToken,
                refreshToken = refreshToken,
                displayName = displayName,
                avatarUrl = avatarUrl,
                serverHost = serverHost,
                wsUrl = wsUrl,
                lastSyncSeq = lastSyncSeq
            )
        )
    }

    override suspend fun updateLastSyncSeq(lastSyncSeq: Long) {
        persist(cached.copy(lastSyncSeq = lastSyncSeq))
    }

    override suspend fun clear() {
        persist(SessionSnapshot())
    }

    private fun loadSnapshot(): SessionSnapshot {
        if (!Files.exists(filePath)) return SessionSnapshot()
        val properties = Properties()
        Files.newInputStream(filePath).use(properties::load)
        return SessionSnapshot(
            sipUserId = properties.getProperty("sipUserId").orEmpty(),
            accessToken = properties.getProperty("accessToken").orEmpty(),
            refreshToken = properties.getProperty("refreshToken").orEmpty(),
            displayName = properties.getProperty("displayName").orEmpty(),
            avatarUrl = properties.getProperty("avatarUrl"),
            serverHost = properties.getProperty("serverHost").orEmpty(),
            wsUrl = properties.getProperty("wsUrl").orEmpty(),
            lastSyncSeq = properties.getProperty("lastSyncSeq")?.toLongOrNull() ?: 0L
        )
    }

    private suspend fun persist(snapshot: SessionSnapshot) {
        Files.createDirectories(filePath.parent)
        val properties = Properties().apply {
            setProperty("sipUserId", snapshot.sipUserId)
            setProperty("accessToken", snapshot.accessToken)
            setProperty("refreshToken", snapshot.refreshToken)
            setProperty("displayName", snapshot.displayName)
            setProperty("serverHost", snapshot.serverHost)
            setProperty("wsUrl", snapshot.wsUrl)
            setProperty("lastSyncSeq", snapshot.lastSyncSeq.toString())
            if (!snapshot.avatarUrl.isNullOrBlank()) {
                setProperty("avatarUrl", snapshot.avatarUrl)
            }
        }
        Files.newOutputStream(filePath).use { output ->
            properties.store(output, "sip0 desktop session")
        }
        _session.value = snapshot
    }
}
