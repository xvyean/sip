package com.example.sip0.desktop

import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.Frame
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import kotlin.math.max

class DesktopVoicePlayer {
    @Volatile
    private var currentId: String? = null
    @Volatile
    private var stopRequested = false
    private var playbackThread: Thread? = null

    fun playingId(): String? = currentId

    fun toggle(messageId: String, file: File, onStarted: () -> Unit, onEnded: () -> Unit) {
        if (currentId == messageId) {
            stop()
            onEnded()
            return
        }
        stop()
        stopRequested = false
        currentId = messageId
        playbackThread = thread(name = "desktop-voice-player", isDaemon = true) {
            try {
                playWithJavaSound(file)
            } catch (_: Throwable) {
                runCatching { playWithFfmpeg(file) }
            } finally {
                currentId = null
                onEnded()
            }
        }
        onStarted()
    }

    fun stop() {
        stopRequested = true
        playbackThread?.interrupt()
        playbackThread = null
        currentId = null
    }

    private fun playWithJavaSound(file: File) {
        AudioSystem.getAudioInputStream(file).use { input ->
            val base = input.format
            val decoded = AudioFormat(
                AudioFormat.Encoding.PCM_SIGNED,
                base.sampleRate,
                16,
                base.channels,
                max(1, base.channels) * 2,
                base.sampleRate,
                false
            )
            AudioSystem.getAudioInputStream(decoded, input).use { pcm ->
                val line = AudioSystem.getLine(DataLine.Info(SourceDataLine::class.java, decoded)) as SourceDataLine
                line.open(decoded)
                line.start()
                try {
                    val buffer = ByteArray(4096)
                    while (!stopRequested) {
                        val read = pcm.read(buffer)
                        if (read <= 0) break
                        line.write(buffer, 0, read)
                    }
                    line.drain()
                } finally {
                    line.stop()
                    line.close()
                }
            }
        }
    }

    private fun playWithFfmpeg(file: File) {
        FFmpegFrameGrabber(file).use { grabber ->
            grabber.sampleFormat = avutil.AV_SAMPLE_FMT_S16
            grabber.start()
            val channels = grabber.audioChannels.coerceAtLeast(1)
            val sampleRate = grabber.sampleRate.takeIf { it > 0 } ?: 44_100
            val format = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
            val line = AudioSystem.getLine(DataLine.Info(SourceDataLine::class.java, format)) as SourceDataLine
            line.open(format)
            line.start()
            try {
                while (!stopRequested) {
                    val frame: Frame = grabber.grabSamples() ?: break
                    val samples = frame.samples?.firstOrNull() ?: continue
                    if (samples is java.nio.ShortBuffer) {
                        val copy = samples.slice()
                        val bytes = ByteArray(copy.remaining() * 2)
                        var index = 0
                        while (copy.hasRemaining()) {
                            val sample = copy.get().toInt()
                            bytes[index++] = (sample and 0xFF).toByte()
                            bytes[index++] = ((sample ushr 8) and 0xFF).toByte()
                        }
                        line.write(bytes, 0, bytes.size)
                    }
                }
                line.drain()
            } finally {
                line.stop()
                line.close()
                grabber.stop()
            }
        }
    }
}
