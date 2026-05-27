package com.example.sip0.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

class FileSessionStoreTest {

    @Test
    fun `save session persists snapshot and reloads from disk`() = runBlocking {
        val root = Files.createTempDirectory("sip0-desktop-session")
        val sessionFile = root.resolve("session.properties")
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val store = FileSessionStore(scope, sessionFile)
            store.saveSession(
                sipUserId = "101",
                accessToken = "token-a",
                refreshToken = "refresh-a",
                displayName = "User 101",
                avatarUrl = "https://example.com/avatar.png",
                serverHost = "192.168.1.9",
                wsUrl = "ws://192.168.1.9:8081/ws",
                lastSyncSeq = 42L
            )

            val reloaded = FileSessionStore(scope, sessionFile)
            val snapshot = reloaded.cached

            assertTrue(snapshot.isLoggedIn)
            assertEquals("101", snapshot.sipUserId)
            assertEquals("token-a", snapshot.accessToken)
            assertEquals("refresh-a", snapshot.refreshToken)
            assertEquals("User 101", snapshot.displayName)
            assertEquals("https://example.com/avatar.png", snapshot.avatarUrl)
            assertEquals("192.168.1.9", snapshot.serverHost)
            assertEquals("ws://192.168.1.9:8081/ws", snapshot.wsUrl)
            assertEquals(42L, snapshot.lastSyncSeq)
        } finally {
            scope.cancel()
            Files.deleteIfExists(sessionFile)
            Files.deleteIfExists(root)
        }
    }

    @Test
    fun `clear resets persisted session`() = runBlocking {
        val root = Files.createTempDirectory("sip0-desktop-session-clear")
        val sessionFile = root.resolve("session.properties")
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val store = FileSessionStore(scope, sessionFile)
            store.saveSession(
                sipUserId = "100",
                accessToken = "token-b",
                refreshToken = "refresh-b",
                displayName = "User 100",
                avatarUrl = null,
                serverHost = "10.0.0.10",
                wsUrl = "ws://10.0.0.10:8081/ws",
                lastSyncSeq = 7L
            )

            store.clear()

            val reloaded = FileSessionStore(scope, sessionFile)
            val snapshot = reloaded.cached
            assertTrue(!snapshot.isLoggedIn)
            assertEquals("", snapshot.sipUserId)
            assertEquals("", snapshot.accessToken)
            assertEquals("", snapshot.serverHost)
            assertEquals("", snapshot.wsUrl)
            assertEquals(0L, snapshot.lastSyncSeq)
        } finally {
            scope.cancel()
            Files.deleteIfExists(sessionFile)
            Files.deleteIfExists(root)
        }
    }
}
