package com.example.sip0.messaging.contract

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupCallRtpPortSelectorTest {
    @Test
    fun selectsPreferredUserPortPairWhenAudioAndVideoPortsAreAvailable() {
        val selector = GroupCallRtpPortSelector(
            baseAudioPort = 52000,
            portAvailability = GroupCallUdpPortAvailability { true }
        )

        val ports = selector.selectForUser("100")

        assertEquals(GroupCallRtpPortPair(audioPort = 52400, videoPort = 52402), ports)
    }

    @Test
    fun skipsUnavailablePreferredPortPairAndUsesNextPair() {
        val busyPorts = setOf(52400, 52402)
        val selector = GroupCallRtpPortSelector(
            baseAudioPort = 52000,
            portAvailability = GroupCallUdpPortAvailability { port -> port !in busyPorts }
        )

        val ports = selector.selectForUser("100")

        assertEquals(GroupCallRtpPortPair(audioPort = 52404, videoPort = 52406), ports)
    }

    @Test
    fun usesFallbackProviderWhenAllCandidatePortPairsAreUnavailable() {
        val selector = GroupCallRtpPortSelector(
            baseAudioPort = 52000,
            maxCandidatePairs = 2,
            portAvailability = GroupCallUdpPortAvailability { false },
            fallbackPortProvider = GroupCallRtpFallbackPortProvider {
                GroupCallRtpPortPair(audioPort = 61000, videoPort = 61001)
            }
        )

        val ports = selector.selectForUser("100")

        assertEquals(GroupCallRtpPortPair(audioPort = 61000, videoPort = 61001), ports)
    }
}
