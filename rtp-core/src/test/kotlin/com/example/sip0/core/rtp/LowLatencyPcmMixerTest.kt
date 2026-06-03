package com.example.sip0.core.rtp

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LowLatencyPcmMixerTest {
    @Test
    fun returnsSinglePeerFrameUnchanged() {
        val mixer = LowLatencyPcmMixer(frameSize = 3, maxQueuedFramesPerPeer = 4)

        mixer.offer("alice", shortArrayOf(1, 2, 3))

        assertArrayEquals(shortArrayOf(1, 2, 3), mixer.takeMixedFrame())
        assertNull(mixer.takeMixedFrame())
    }

    @Test
    fun mixesOneFrameFromEachPeerIntoSinglePlayoutFrame() {
        val mixer = LowLatencyPcmMixer(frameSize = 3, maxQueuedFramesPerPeer = 4)

        mixer.offer("alice", shortArrayOf(10, 20, 30))
        mixer.offer("bob", shortArrayOf(30, 40, 50))

        assertArrayEquals(shortArrayOf(20, 30, 40), mixer.takeMixedFrame())
        assertNull(mixer.takeMixedFrame())
    }

    @Test
    fun dropsOldestFramesWhenPeerQueueExceedsLatencyBudget() {
        val mixer = LowLatencyPcmMixer(frameSize = 1, maxQueuedFramesPerPeer = 2)

        mixer.offer("alice", shortArrayOf(1))
        mixer.offer("alice", shortArrayOf(2))
        mixer.offer("alice", shortArrayOf(3))

        assertArrayEquals(shortArrayOf(2), mixer.takeMixedFrame())
        assertArrayEquals(shortArrayOf(3), mixer.takeMixedFrame())
        assertNull(mixer.takeMixedFrame())
    }

    @Test
    fun clearsQueuedFrames() {
        val mixer = LowLatencyPcmMixer(frameSize = 1, maxQueuedFramesPerPeer = 2)

        mixer.offer("alice", shortArrayOf(1))
        mixer.clear()

        assertEquals(null, mixer.takeMixedFrame())
    }
}
