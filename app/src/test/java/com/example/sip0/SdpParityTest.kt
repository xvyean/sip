package com.example.sip0

import com.example.sip0.core.sip.SdpBuilder as CoreSdpBuilder
import com.example.sip0.sip.SdpBuilder as AppSdpBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SdpParityTest {

    @Test
    fun app_and_core_sdp_builders_stay_in_sync_for_video_offer() {
        val appSdp = AppSdpBuilder.build(
            sessionId = "999",
            localIp = "192.168.3.10",
            audioPort = 50000,
            videoPort = 50002
        )
        val coreSdp = CoreSdpBuilder.build(
            sessionId = "999",
            localIp = "192.168.3.10",
            audioPort = 50000,
            videoPort = 50002
        )

        assertEquals(appSdp, coreSdp)
        val parsed = AppSdpBuilder.parse(coreSdp)
        assertTrue(parsed?.hasVideo() == true)
        assertEquals(50002, parsed?.videoPort)
    }
}
