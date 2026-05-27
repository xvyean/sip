package com.example.sip0.feature.chat.media

enum class VoiceRecordingDecision {
    Send,
    DiscardTooShort
}

object VoiceRecordingPolicy {
    const val MIN_DURATION_MS: Long = 1_000L
    const val MAX_DURATION_MS: Long = 120_000L

    fun decide(elapsedMs: Long): VoiceRecordingDecision {
        return if (elapsedMs < MIN_DURATION_MS) {
            VoiceRecordingDecision.DiscardTooShort
        } else {
            VoiceRecordingDecision.Send
        }
    }

    fun formatDuration(durationMs: Long?): String {
        val safeMs = durationMs?.coerceAtLeast(1L) ?: MIN_DURATION_MS
        val seconds = ((safeMs + 999L) / 1_000L).coerceIn(1L, MAX_DURATION_MS / 1_000L)
        return "$seconds''"
    }
}

data class VoiceRecordingResult(
    val file: java.io.File,
    val durationMs: Long
)
