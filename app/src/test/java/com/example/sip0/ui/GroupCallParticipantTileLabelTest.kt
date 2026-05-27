package com.example.sip0.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupCallParticipantTileLabelTest {
    @Test
    fun participantTileLabelsExplainVideoReadinessAndCameraState() {
        assertEquals(
            "Alice · 视频已连接",
            groupCallParticipantTileLabel(
                displayName = "Alice",
                state = "JOINED",
                cameraEnabled = true,
                hasMediaPeer = true,
                isRemoteVideoReady = true
            )
        )
        assertEquals(
            "Bob · 摄像头已关闭",
            groupCallParticipantTileLabel(
                displayName = "Bob",
                state = "JOINED",
                cameraEnabled = false,
                hasMediaPeer = true,
                isRemoteVideoReady = false
            )
        )
        assertEquals(
            "Carol · 正在等待视频画面",
            groupCallParticipantTileLabel(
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
            groupCallParticipantTileLabel(
                displayName = "Dan",
                state = "RINGING",
                cameraEnabled = true,
                hasMediaPeer = false,
                isRemoteVideoReady = false
            )
        )
        assertEquals(
            "Eve · 已邀请",
            groupCallParticipantTileLabel(
                displayName = "Eve",
                state = "INVITED",
                cameraEnabled = true,
                hasMediaPeer = false,
                isRemoteVideoReady = false
            )
        )
    }
}
