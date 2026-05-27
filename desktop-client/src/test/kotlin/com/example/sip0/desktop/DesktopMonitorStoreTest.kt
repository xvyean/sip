package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class DesktopMonitorStoreTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `missing monitor file loads empty snapshot`() {
        val store = DesktopMonitorStore(tempDir.resolve("monitor-stats.json"))

        val snapshot = store.load()

        assertEquals(0, snapshot.sentTotal)
        assertEquals(0, snapshot.receivedTotal)
        assertEquals(emptyList<DesktopVideoCallMonitorRecord>(), snapshot.recentVideoCalls)
    }

    @Test
    fun `saved monitor snapshot can be loaded`() {
        val store = DesktopMonitorStore(tempDir.resolve("monitor-stats.json"))
        val snapshot = DesktopMessageMonitorSnapshot(
            sentTotal = 1,
            receivedTotal = 2,
            sentByType = DesktopMessageMonitorSnapshot.emptyCounts().plus(DesktopMonitoredMessageType.TEXT to 1),
            receivedByType = DesktopMessageMonitorSnapshot.emptyCounts().plus(DesktopMonitoredMessageType.FILE to 2),
            recentVideoCalls = listOf(
                DesktopVideoCallMonitorRecord(
                    callId = "call-1",
                    peerUserId = "101",
                    direction = DesktopVideoCallDirection.INCOMING,
                    requestedAt = 1_000L,
                    answeredAt = 2_000L,
                    firstRemoteFrameAt = 3_000L,
                    endedAt = 4_000L,
                    result = DesktopVideoCallResult.ENDED
                )
            )
        )

        store.save(snapshot)

        val loaded = store.load()
        assertEquals(snapshot, loaded)
    }

    @Test
    fun `corrupt monitor file loads empty snapshot`() {
        val path = tempDir.resolve("monitor-stats.json")
        Files.writeString(path, "{not-json")
        val store = DesktopMonitorStore(path)

        val snapshot = store.load()

        assertEquals(0, snapshot.sentTotal)
        assertEquals(emptyList<DesktopVideoCallMonitorRecord>(), snapshot.recentVideoCalls)
    }
}
