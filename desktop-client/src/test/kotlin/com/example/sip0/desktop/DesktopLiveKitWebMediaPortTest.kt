package com.example.sip0.desktop

import com.example.sip0.messaging.contract.LiveKitJoinInfoDto
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DesktopLiveKitWebMediaPortTest {
    @Test
    fun `web call url carries LiveKit connection details`() {
        val url = liveKitWebCallUrl(
            LiveKitJoinInfoDto(
                roomName = "group-call-call-1",
                participantIdentity = "100",
                liveKitUrl = "ws://127.0.0.1:7880",
                joinToken = "header.payload.signature"
            )
        )

        assertTrue(url.startsWith("https://meet.livekit.io/custom?"))
        assertTrue(url.contains("liveKitUrl=ws%3A%2F%2F127.0.0.1%3A7880"))
        assertTrue(url.contains("token=header.payload.signature"))
        assertTrue(url.contains("roomName=group-call-call-1"))
        assertTrue(url.contains("identity=100"))
    }
}
