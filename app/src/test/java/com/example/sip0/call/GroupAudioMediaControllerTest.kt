package com.example.sip0.call

import com.example.sip0.core.rtp.RtpPeerEndpoint
import java.net.BindException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupAudioMediaControllerTest {
    @Test
    fun audioRecordFailureIsReportedAndTornDownWithoutThrowing() {
        val failure = UnsupportedOperationException("Cannot create AudioRecord")
        val engine = FakeGroupAudioEngine(startFailure = failure)
        val rtp = FakeGroupAudioRtpSession()
        val failures = mutableListOf<Throwable>()
        val controller = GroupAudioMediaController(
            audioEngineFactory = { engine },
            rtpSessionFactory = { _, _ -> rtp },
            onFailure = failures::add
        )

        controller.startOrUpdate(
            localPort = 41000,
            payloadType = 0,
            peers = listOf(RtpPeerEndpoint("101", "127.0.0.1", 42000))
        )

        assertEquals(listOf(failure), failures)
        assertTrue(engine.stopped)
        assertTrue(rtp.stopped)
        assertFalse(controller.isMuted)
    }

    @Test
    fun rtpBindFailureIsReportedAndTornDownWithoutThrowing() {
        val failure = BindException("Address already in use")
        val engine = FakeGroupAudioEngine()
        val rtp = FakeGroupAudioRtpSession(startFailure = failure)
        val failures = mutableListOf<Throwable>()
        val controller = GroupAudioMediaController(
            audioEngineFactory = { engine },
            rtpSessionFactory = { _, _ -> rtp },
            onFailure = failures::add
        )

        controller.startOrUpdate(
            localPort = 41000,
            payloadType = 0,
            peers = listOf(RtpPeerEndpoint("101", "127.0.0.1", 42000))
        )

        assertEquals(listOf(failure), failures)
        assertTrue(engine.stopped)
        assertTrue(rtp.stopped)
    }

    @Test
    fun existingAudioSessionOnlyUpdatesPeers() {
        val engine = FakeGroupAudioEngine()
        val rtp = FakeGroupAudioRtpSession()
        val controller = GroupAudioMediaController(
            audioEngineFactory = { engine },
            rtpSessionFactory = { _, _ -> rtp },
            onFailure = { error -> throw AssertionError(error) }
        )

        controller.startOrUpdate(
            localPort = 41000,
            payloadType = 0,
            peers = listOf(RtpPeerEndpoint("101", "127.0.0.1", 42000))
        )
        controller.startOrUpdate(
            localPort = 41000,
            payloadType = 0,
            peers = listOf(RtpPeerEndpoint("102", "127.0.0.1", 43000))
        )

        assertEquals(1, engine.startCount)
        assertEquals(1, rtp.startCount)
        assertEquals(listOf("102"), rtp.updatedPeers.last().map { it.peerId })
    }

    @Test
    fun updatePeersFailureIsReportedAndTornDownWithoutThrowing() {
        val failure = IllegalArgumentException("bad peer host")
        val engine = FakeGroupAudioEngine()
        val rtp = FakeGroupAudioRtpSession().apply {
            updateFailure = failure
        }
        val failures = mutableListOf<Throwable>()
        val controller = GroupAudioMediaController(
            audioEngineFactory = { engine },
            rtpSessionFactory = { _, _ -> rtp },
            onFailure = failures::add
        )

        controller.startOrUpdate(
            localPort = 41000,
            payloadType = 0,
            peers = listOf(RtpPeerEndpoint("101", "127.0.0.1", 42000))
        )
        controller.startOrUpdate(
            localPort = 41000,
            payloadType = 0,
            peers = listOf(RtpPeerEndpoint("102", "bad-host", 43000))
        )

        assertEquals(listOf(failure), failures)
        assertTrue(engine.stopped)
        assertTrue(rtp.stopped)
    }

    @Test
    fun androidAudioEnginePortReturnsInstalledCaptureCallback() {
        val port = AndroidAudioEnginePort()
        val callback: (ShortArray) -> Unit = {}

        port.captureCallback = callback

        assertEquals(callback, port.captureCallback)
    }
}

private class FakeGroupAudioEngine(
    private val startFailure: Throwable? = null
) : GroupAudioEnginePort {
    override var captureCallback: ((ShortArray) -> Unit)? = null
    override var isMuted: Boolean = false
    var startCount = 0
    var stopped = false

    override fun start() {
        startCount += 1
        startFailure?.let { throw it }
    }

    override fun stop() {
        stopped = true
    }

    override fun play(pcm: ShortArray) = Unit
}

private class FakeGroupAudioRtpSession(
    private val startFailure: Throwable? = null
) : GroupAudioRtpSessionPort {
    override var listener: ((String?, ShortArray) -> Unit)? = null
    override var boundLocalPort: Int = 41000
    var startCount = 0
    var stopped = false
    val updatedPeers = mutableListOf<List<RtpPeerEndpoint>>()
    var updateFailure: Throwable? = null

    override fun start(initialPeers: List<RtpPeerEndpoint>) {
        startCount += 1
        updatedPeers += initialPeers
        startFailure?.let { throw it }
    }

    override fun updatePeers(nextPeers: List<RtpPeerEndpoint>) {
        updateFailure?.let { throw it }
        updatedPeers += nextPeers
    }

    override fun sendFrame(pcm: ShortArray) = Unit

    override fun stop() {
        stopped = true
    }
}
