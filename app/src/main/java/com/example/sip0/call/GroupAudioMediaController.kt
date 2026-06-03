package com.example.sip0.call

import com.example.sip0.core.rtp.MultiPeerRtpSession
import com.example.sip0.core.rtp.LowLatencyPcmMixer
import com.example.sip0.core.rtp.RtpPeerEndpoint
import com.example.sip0.media.AudioEngine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal interface GroupAudioEnginePort {
    var captureCallback: ((ShortArray) -> Unit)?
    var isMuted: Boolean
    fun start()
    fun stop()
    fun play(pcm: ShortArray)
}

internal interface GroupAudioRtpSessionPort {
    var listener: ((String?, ShortArray) -> Unit)?
    val boundLocalPort: Int
    fun start(initialPeers: List<RtpPeerEndpoint>)
    fun updatePeers(nextPeers: List<RtpPeerEndpoint>)
    fun sendFrame(pcm: ShortArray)
    fun stop()
}

internal class GroupAudioMediaController(
    private val audioEngineFactory: () -> GroupAudioEnginePort,
    private val rtpSessionFactory: (localPort: Int, payloadType: Int) -> GroupAudioRtpSessionPort,
    private val onFailure: (Throwable) -> Unit
) {
    private var audioEngine: GroupAudioEnginePort? = null
    private var audioSession: GroupAudioRtpSessionPort? = null
    private var mixer: LowLatencyPcmMixer? = null
    private val playoutRunning = AtomicBoolean(false)
    private var playoutThread: Thread? = null

    val isMuted: Boolean
        get() = audioEngine?.isMuted ?: false

    fun startOrUpdate(
        localPort: Int,
        payloadType: Int,
        peers: List<RtpPeerEndpoint>
    ): Int {
        if (peers.isEmpty()) {
            stop()
            return localPort
        }
        audioSession?.let { session ->
            runCatching { session.updatePeers(peers) }
                .onFailure { error ->
                    stop()
                    onFailure(error)
                }
            return session.boundLocalPort.takeIf { it > 0 } ?: localPort
        }

        val nextSession = rtpSessionFactory(localPort, payloadType)
        val nextAudio = audioEngineFactory()
        val nextMixer = LowLatencyPcmMixer()
        nextAudio.captureCallback = { pcm -> nextSession.sendFrame(pcm) }
        nextSession.listener = { peerId, pcmSamples -> nextMixer.offer(peerId, pcmSamples) }

        audioSession = nextSession
        audioEngine = nextAudio
        mixer = nextMixer
        var boundPort = localPort
        runCatching {
            nextSession.start(peers)
            boundPort = nextSession.boundLocalPort.takeIf { it > 0 } ?: localPort
            nextAudio.start()
            startPlayout(nextAudio, nextMixer)
        }.onFailure { error ->
            stop()
            onFailure(error)
            return localPort
        }
        return boundPort
    }

    fun toggleMute(): Boolean {
        val engine = audioEngine ?: return false
        engine.isMuted = !engine.isMuted
        return engine.isMuted
    }

    fun stop() {
        stopPlayout()
        runCatching { audioEngine?.stop() }
        runCatching { audioSession?.stop() }
        mixer?.clear()
        mixer = null
        audioEngine = null
        audioSession = null
    }

    private fun startPlayout(audio: GroupAudioEnginePort, mixer: LowLatencyPcmMixer) {
        if (!playoutRunning.compareAndSet(false, true)) return
        playoutThread = thread(name = "group-audio-playout", isDaemon = true) {
            while (playoutRunning.get()) {
                val frame = mixer.takeMixedFrame()
                if (frame != null) {
                    audio.play(frame)
                } else {
                    Thread.sleep(5)
                }
            }
        }
    }

    private fun stopPlayout() {
        playoutRunning.set(false)
        playoutThread = null
    }
}

internal class AndroidAudioEnginePort(
    private val engine: AudioEngine = AudioEngine()
) : GroupAudioEnginePort {
    private var installedCaptureCallback: ((ShortArray) -> Unit)? = null

    override var captureCallback: ((ShortArray) -> Unit)?
        get() = installedCaptureCallback
        set(value) {
            installedCaptureCallback = value
            engine.captureCallback = value?.let { callback ->
                object : AudioEngine.CaptureCallback {
                    override fun onCaptured(pcm: ShortArray) {
                        callback(pcm)
                    }
                }
            }
        }

    override var isMuted: Boolean
        get() = engine.isMuted
        set(value) {
            engine.isMuted = value
        }

    override fun start() {
        engine.start()
    }

    override fun stop() {
        engine.stop()
    }

    override fun play(pcm: ShortArray) {
        engine.play(pcm)
    }
}

internal class MultiPeerAudioRtpSessionPort(
    private val session: MultiPeerRtpSession
) : GroupAudioRtpSessionPort {
    override val boundLocalPort: Int
        get() = session.boundLocalPort

    override var listener: ((String?, ShortArray) -> Unit)? = null
        set(value) {
            field = value
            session.listener = value?.let { callback ->
                object : MultiPeerRtpSession.Listener {
                    override fun onRtpReceived(peerId: String?, pcmSamples: ShortArray) {
                        callback(peerId, pcmSamples)
                    }
                }
            }
        }

    override fun start(initialPeers: List<RtpPeerEndpoint>) {
        session.start(initialPeers)
    }

    override fun updatePeers(nextPeers: List<RtpPeerEndpoint>) {
        session.updatePeers(nextPeers)
    }

    override fun sendFrame(pcm: ShortArray) {
        session.sendFrame(pcm)
    }

    override fun stop() {
        session.stop()
    }
}
