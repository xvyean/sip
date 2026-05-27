package com.example.sip0.feature.chat.media

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceRecordingPolicyTest {
    @Test
    fun `recording shorter than one second is discarded`() {
        assertEquals(
            VoiceRecordingDecision.DiscardTooShort,
            VoiceRecordingPolicy.decide(elapsedMs = 999)
        )
    }

    @Test
    fun `recording from one second to max duration is sent`() {
        assertEquals(
            VoiceRecordingDecision.Send,
            VoiceRecordingPolicy.decide(elapsedMs = 1_000)
        )
        assertEquals(
            VoiceRecordingDecision.Send,
            VoiceRecordingPolicy.decide(elapsedMs = 120_000)
        )
    }

    @Test
    fun `duration display rounds up to nearest second`() {
        assertEquals("1''", VoiceRecordingPolicy.formatDuration(1))
        assertEquals("2''", VoiceRecordingPolicy.formatDuration(1_001))
        assertEquals("120''", VoiceRecordingPolicy.formatDuration(120_000))
    }
}
