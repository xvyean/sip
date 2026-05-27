package com.example.sip0.feature.chat.media

import android.media.MediaRecorder
import java.io.File

class AudioMessageRecorder(
    private val cacheDir: File
) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    fun isRecording(): Boolean = recorder != null
    fun elapsedMs(nowMs: Long = System.currentTimeMillis()): Long = (nowMs - startedAtMs).coerceAtLeast(0L)

    fun start(): File {
        cancel()
        val targetDir = File(cacheDir, "audio_messages").apply { mkdirs() }
        val file = File.createTempFile("audio_", ".m4a", targetDir)
        val mediaRecorder = MediaRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(128_000)
            setAudioSamplingRate(44_100)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = mediaRecorder
        outputFile = file
        startedAtMs = System.currentTimeMillis()
        return file
    }

    fun stop(): VoiceRecordingResult? {
        val durationMs = elapsedMs()
        return runCatching {
            recorder?.stop()
            recorder?.release()
            outputFile?.let { VoiceRecordingResult(it, durationMs.coerceAtMost(VoiceRecordingPolicy.MAX_DURATION_MS)) }
        }.getOrNull().also {
            recorder = null
            outputFile = null
            startedAtMs = 0L
        }
    }

    fun cancel() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        outputFile?.delete()
        recorder = null
        outputFile = null
        startedAtMs = 0L
    }
}
