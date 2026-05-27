package com.example.sip0.messaging.contract

import java.net.DatagramSocket

data class GroupCallRtpPortPair(
    val audioPort: Int,
    val videoPort: Int
)

fun interface GroupCallUdpPortAvailability {
    fun isAvailable(port: Int): Boolean
}

object DatagramGroupCallUdpPortAvailability : GroupCallUdpPortAvailability {
    override fun isAvailable(port: Int): Boolean {
        return runCatching {
            DatagramSocket(port).use { }
        }.isSuccess
    }
}

fun interface GroupCallRtpFallbackPortProvider {
    fun selectFallbackPortPair(): GroupCallRtpPortPair?
}

object EphemeralGroupCallRtpFallbackPortProvider : GroupCallRtpFallbackPortProvider {
    override fun selectFallbackPortPair(): GroupCallRtpPortPair? {
        return runCatching {
            DatagramSocket(0).use { audioSocket ->
                DatagramSocket(0).use { videoSocket ->
                    GroupCallRtpPortPair(
                        audioPort = audioSocket.localPort,
                        videoPort = videoSocket.localPort
                    )
                }
            }
        }.getOrNull()
    }
}

class GroupCallRtpPortSelector(
    private val baseAudioPort: Int,
    private val maxCandidatePairs: Int = DEFAULT_MAX_CANDIDATE_PAIRS,
    private val portAvailability: GroupCallUdpPortAvailability = DatagramGroupCallUdpPortAvailability,
    private val fallbackPortProvider: GroupCallRtpFallbackPortProvider =
        EphemeralGroupCallRtpFallbackPortProvider
) {
    fun selectForUser(userId: String): GroupCallRtpPortPair {
        val preferred = preferredAudioPortForUser(userId)
        return candidateAudioPorts(preferred)
            .firstOrNull { audioPort ->
                isValidAudioVideoPair(audioPort) &&
                    portAvailability.isAvailable(audioPort) &&
                    portAvailability.isAvailable(audioPort + VIDEO_PORT_OFFSET)
            }
            ?.let { audioPort ->
                GroupCallRtpPortPair(audioPort = audioPort, videoPort = audioPort + VIDEO_PORT_OFFSET)
            }
            ?: fallbackPortProvider.selectFallbackPortPair()
            ?: GroupCallRtpPortPair(audioPort = preferred, videoPort = preferred + VIDEO_PORT_OFFSET)
    }

    private fun preferredAudioPortForUser(userId: String): Int {
        val userNum = userId.toIntOrNull() ?: 0
        return baseAudioPort + (userNum % USER_PORT_BUCKETS) * PORT_PAIR_STEP
    }

    private fun candidateAudioPorts(preferredAudioPort: Int): Sequence<Int> {
        return generateSequence(preferredAudioPort) { it + PORT_PAIR_STEP }
            .take(maxCandidatePairs.coerceAtLeast(1))
    }

    private fun isValidAudioVideoPair(audioPort: Int): Boolean {
        return audioPort in MIN_PORT..MAX_PORT &&
            audioPort + VIDEO_PORT_OFFSET in MIN_PORT..MAX_PORT
    }

    private companion object {
        const val DEFAULT_MAX_CANDIDATE_PAIRS = 64
        const val USER_PORT_BUCKETS = 1000
        const val PORT_PAIR_STEP = 4
        const val VIDEO_PORT_OFFSET = 2
        const val MIN_PORT = 1
        const val MAX_PORT = 65535
    }
}
