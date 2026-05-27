package com.example.sip0.desktop

import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread

class DesktopAudioEngine {
    companion object {
        private const val SAMPLE_RATE = 8000f
        private const val FRAME_SIZE = 160
        private const val BYTES_PER_SAMPLE = 2
    }

    interface CaptureCallback {
        fun onCaptured(pcm: ShortArray)
    }

    var captureCallback: CaptureCallback? = null

    private val format = AudioFormat(SAMPLE_RATE, 16, 1, true, false)
    private var targetLine: TargetDataLine? = null
    private var sourceLine: SourceDataLine? = null
    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)

    var isMuted: Boolean
        get() = muted.get()
        set(value) {
            muted.set(value)
        }

    fun start() {
        if (running.get()) return
        val targetInfo = DataLine.Info(TargetDataLine::class.java, format)
        val sourceInfo = DataLine.Info(SourceDataLine::class.java, format)
        targetLine = (AudioSystem.getLine(targetInfo) as TargetDataLine).apply {
            open(format)
            start()
        }
        sourceLine = (AudioSystem.getLine(sourceInfo) as SourceDataLine).apply {
            open(format)
            start()
        }
        running.set(true)

        thread(name = "desktop-audio-capture", isDaemon = true) {
            val bytes = ByteArray(FRAME_SIZE * BYTES_PER_SAMPLE)
            while (running.get()) {
                val read = targetLine?.read(bytes, 0, bytes.size) ?: break
                if (read == bytes.size) {
                    val pcm = ShortArray(FRAME_SIZE)
                    for (i in 0 until FRAME_SIZE) {
                        val lo = bytes[i * 2].toInt() and 0xFF
                        val hi = bytes[i * 2 + 1].toInt()
                        pcm[i] = ((hi shl 8) or lo).toShort()
                    }
                    captureCallback?.onCaptured(if (muted.get()) ShortArray(FRAME_SIZE) else pcm)
                }
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { targetLine?.stop() }
        runCatching { targetLine?.close() }
        runCatching { sourceLine?.stop() }
        runCatching { sourceLine?.close() }
        targetLine = null
        sourceLine = null
    }

    fun play(pcm: ShortArray) {
        val output = ByteArray(pcm.size * BYTES_PER_SAMPLE)
        pcm.forEachIndexed { index, sample ->
            output[index * 2] = (sample.toInt() and 0xFF).toByte()
            output[index * 2 + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
        }
        sourceLine?.write(output, 0, output.size)
    }
}
