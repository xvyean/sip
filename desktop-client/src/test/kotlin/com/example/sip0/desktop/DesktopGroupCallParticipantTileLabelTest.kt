package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DesktopGroupCallParticipantTileLabelTest {
    @Test
    fun participantTileLabelsExplainVideoReadinessAndCameraState() {
        assertEquals(
            "Alice · 视频已连接",
            desktopGroupCallParticipantTileLabel(
                displayName = "Alice",
                state = "JOINED",
                cameraEnabled = true,
                hasMediaPeer = true,
                isRemoteVideoReady = true
            )
        )
        assertEquals(
            "Bob · 摄像头已关闭",
            desktopGroupCallParticipantTileLabel(
                displayName = "Bob",
                state = "JOINED",
                cameraEnabled = false,
                hasMediaPeer = true,
                isRemoteVideoReady = false
            )
        )
        assertEquals(
            "Carol · 正在等待视频画面",
            desktopGroupCallParticipantTileLabel(
                displayName = "Carol",
                state = "JOINED",
                cameraEnabled = true,
                hasMediaPeer = true,
                isRemoteVideoReady = false
            )
        )
    }

    @Test
    fun participantTileLabelsExplainNonJoinedStates() {
        assertEquals(
            "Dan · 响铃中",
            desktopGroupCallParticipantTileLabel(
                displayName = "Dan",
                state = "RINGING",
                cameraEnabled = true,
                hasMediaPeer = false,
                isRemoteVideoReady = false
            )
        )
        assertEquals(
            "Eve · 已邀请",
            desktopGroupCallParticipantTileLabel(
                displayName = "Eve",
                state = "INVITED",
                cameraEnabled = true,
                hasMediaPeer = false,
                isRemoteVideoReady = false
            )
        )
    }
}
