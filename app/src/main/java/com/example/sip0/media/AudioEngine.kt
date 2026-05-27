package com.example.sip0.media

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * AudioEngine: captures audio from the microphone and plays received audio.
 * Captured PCM is sent via the [CaptureCallback]; received decoded PCM is
 * written to the playback buffer via [play].
 */
class AudioEngine {

    companion object {
        private const val SAMPLE_RATE = 8000
        private const val FRAME_SIZE = 160  // 20ms @ 8kHz
        private const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        private const val CHANNEL_OUT = AudioFormat.CHANNEL_OUT_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    }

    interface CaptureCallback {
        fun onCaptured(pcm: ShortArray)
    }

    var captureCallback: CaptureCallback? = null

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private val running = AtomicBoolean(false)
    private var captureThread: Thread? = null
    private val _isMuted = AtomicBoolean(false)

    var isMuted: Boolean
        get() = _isMuted.get()
        set(value) { _isMuted.set(value) }

    @SuppressLint("MissingPermission")
    fun start() {
        try {
            val minRecBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_IN, ENCODING)
            val recBuf = maxOf(minRecBuf, FRAME_SIZE * 2 * 4)

            audioRecord = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(ENCODING)
                        .setChannelMask(CHANNEL_IN)
                        .build()
                )
                .setBufferSizeInBytes(recBuf)
                .build()

            val minPlayBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_OUT, ENCODING)
            val playBuf = maxOf(minPlayBuf, FRAME_SIZE * 2 * 4)

            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(ENCODING)
                        .setChannelMask(CHANNEL_OUT)
                        .build()
                )
                .setBufferSizeInBytes(playBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            audioTrack?.play()
            audioRecord?.startRecording()
            running.set(true)

            captureThread = thread(name = "audio-capture", isDaemon = true) {
                val buf = ShortArray(FRAME_SIZE)
                while (running.get()) {
                    val read = audioRecord?.read(buf, 0, FRAME_SIZE) ?: break
                    if (read == FRAME_SIZE) {
                        if (_isMuted.get()) {
                            captureCallback?.onCaptured(ShortArray(FRAME_SIZE))
                        } else {
                            captureCallback?.onCaptured(buf.copyOf())
                        }
                    }
                }
            }
        } catch (error: Exception) {
            stop()
            throw error
        }
    }

    fun stop() {
        running.set(false)
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        try { audioTrack?.stop() } catch (_: Exception) {}
        try { audioTrack?.release() } catch (_: Exception) {}
        audioRecord = null
        audioTrack = null
        captureThread = null
    }

    /** Write decoded PCM samples to the playback buffer. Called from RTP receive thread. */
    fun play(pcm: ShortArray) {
        audioTrack?.write(pcm, 0, pcm.size)
    }
}
