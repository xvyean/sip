package com.example.sip0.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

class DesktopMonitorStore(
    private val path: Path,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
) {
    fun load(): DesktopMessageMonitorSnapshot {
        if (!Files.exists(path)) return DesktopMessageMonitorSnapshot()
        return runCatching {
            val text = Files.readString(path)
            json.decodeFromString<PersistedDesktopMonitorSnapshot>(text).toSnapshot()
        }.getOrElse {
            DesktopMessageMonitorSnapshot()
        }
    }

    fun save(snapshot: DesktopMessageMonitorSnapshot) {
        Files.createDirectories(path.parent)
        val tmp = path.resolveSibling("${path.fileName}.tmp")
        Files.writeString(tmp, json.encodeToString(PersistedDesktopMonitorSnapshot.from(snapshot)))
        runCatching {
            Files.move(
                tmp,
                path,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        }.getOrElse {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

@Serializable
private data class PersistedDesktopMonitorSnapshot(
    val schemaVersion: Int = 1,
    val snapshot: DesktopMessageMonitorSnapshot = DesktopMessageMonitorSnapshot()
) {
    fun toSnapshot(): DesktopMessageMonitorSnapshot {
        return snapshot
    }

    companion object {
        fun from(snapshot: DesktopMessageMonitorSnapshot): PersistedDesktopMonitorSnapshot {
            return PersistedDesktopMonitorSnapshot(snapshot = snapshot)
        }
    }
}
