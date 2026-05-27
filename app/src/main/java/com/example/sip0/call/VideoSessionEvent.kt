package com.example.sip0.call

sealed interface VideoSessionEvent {
    data object Starting : VideoSessionEvent
    data object LocalCaptureStarted : VideoSessionEvent
    data object FirstRemoteFrameReceived : VideoSessionEvent
    data class Failed(
        val stage: VideoFailureStage,
        val message: String
    ) : VideoSessionEvent

    data object Stopped : VideoSessionEvent
}

enum class VideoFailureStage(val label: String) {
    NEGOTIATION("Negotiation"),
    CAMERA("Camera"),
    ENCODER("Encoder"),
    DECODER("Decoder"),
    AUDIO("Audio"),
    RTP("RTP"),
    SURFACE("Surface"),
    TIMEOUT("Timeout"),
    UNKNOWN("Unknown")
}
