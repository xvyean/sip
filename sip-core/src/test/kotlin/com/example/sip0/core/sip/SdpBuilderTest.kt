package com.example.sip0.core.sip

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SdpBuilderTest {

    @Test
    fun `build and parse video sdp`() {
        val sdp = SdpBuilder.build(
            sessionId = "12345",
            localIp = "192.168.1.20",
            audioPort = 50000,
            videoPort = 50002
        )

        assertTrue(sdp.contains("m=audio 50000 RTP/AVP 0 8"))
        assertTrue(sdp.contains("m=video 50002 RTP/AVP 96"))
        assertTrue(sdp.contains("a=fmtp:96 profile-level-id=42e01f;packetization-mode=1"))

        val parsed = SdpBuilder.parse(sdp)
        assertNotNull(parsed)
        assertEquals("192.168.1.20", parsed?.ip)
        assertEquals(50000, parsed?.audioPort)
        assertEquals(50002, parsed?.videoPort)
        assertTrue(parsed?.hasVideo() == true)
        assertEquals("H264", parsed?.preferredVideoCodec()?.name)
    }
}
