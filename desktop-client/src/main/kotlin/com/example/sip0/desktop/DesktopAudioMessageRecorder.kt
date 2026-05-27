package com.example.sip0.desktop

import java.io.File
import java.nio.file.Files
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread

class DesktopAudioMessageRecorder(
    private val cacheDir: File
) {
    private val format = AudioFormat(16_000f, 16, 1, true, false)
    private var line: TargetDataLine? = null
    private var outputFile: File? = null
    private var recordingThread: Thread? = null
    private var startedAtMs: Long = 0L

    fun isRecording(): Boolean = line != null
    fun elapsedMs(nowMs: Long = System.currentTimeMillis()): Long = (nowMs - startedAtMs).coerceAtLeast(0L)

    fun start() {
        if (line != null) return
        Files.createDirectories(cacheDir.toPath())
        val info = DataLine.Info(TargetDataLine::class.java, format)
        val targetLine = AudioSystem.getLine(info) as TargetDataLine
        targetLine.open(format)
        targetLine.start()
        val file = cacheDir.resolve("audio_${System.currentTimeMillis()}.wav")
        val stream = AudioInputStream(targetLine)
        recordingThread = thread(name = "desktop-audio-message", isDaemon = true) {
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, file)
        }
        line = targetLine
        outputFile = file
        startedAtMs = System.currentTimeMillis()
    }

    fun stop(): DesktopVoiceRecordingResult? {
        val durationMs = elapsedMs().coerceAtMost(DESKTOP_VOICE_MAX_DURATION_MS)
        val currentLine = line ?: return null
        runCatching { currentLine.stop() }
        runCatching { currentLine.close() }
        line = null
        recordingThread?.join(1500)
        recordingThread = null
        val file = outputFile?.takeIf { it.exists() }
        outputFile = null
        startedAtMs = 0L
        return file?.let { DesktopVoiceRecordingResult(it, durationMs) }
    }

    fun cancel() {
        val currentLine = line
        runCatching { currentLine?.stop() }
        runCatching { currentLine?.close() }
        line = null
        recordingThread?.join(500)
        recordingThread = null
        outputFile?.delete()
        outputFile = null
        startedAtMs = 0L
    }
}

data class DesktopVoiceRecordingResult(
    val file: File,
    val durationMs: Long
)

const val DESKTOP_VOICE_MIN_DURATION_MS: Long = 1_000L
const val DESKTOP_VOICE_MAX_DURATION_MS: Long = 120_000L

fun desktopVoiceDurationLabel(durationMs: Long?): String {
    val safeMs = durationMs?.coerceAtLeast(1L) ?: DESKTOP_VOICE_MIN_DURATION_MS
    val seconds = ((safeMs + 999L) / 1_000L).coerceIn(1L, DESKTOP_VOICE_MAX_DURATION_MS / 1_000L)
    return "$seconds''"
}
