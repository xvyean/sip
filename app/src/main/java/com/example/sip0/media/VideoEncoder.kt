package com.example.sip0.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal data class VideoEncoderFormatSettings(
    val mimeType: String,
    val width: Int,
    val height: Int,
    val bitRate: Int,
    val frameRate: Int,
    val iFrameIntervalSeconds: Int,
    val bitRateMode: Int,
    val profile: Int,
    val level: Int,
    val latencyFrames: Int,
    val priority: Int
)

class VideoEncoder {

    companion object {
        private const val TAG = "VideoEncoder"
        const val MIME_TYPE = "video/avc"
        const val WIDTH = 360
        const val HEIGHT = 480
        const val FPS = 15
        const val BIT_RATE = 600_000
        const val I_FRAME_INTERVAL = 1
        const val BITRATE_MODE = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
        internal const val LOW_LATENCY_FRAMES = 0
    }

    interface EncoderCallback {
        fun onEncodedNal(nalData: ByteArray, isKeyFrame: Boolean, presentationTimeUs: Long)
    }

    var callback: EncoderCallback? = null

    private var mediaCodec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private val running = AtomicBoolean(false)
    private var drainThread: Thread? = null
    private var codecConfigNals: List<ByteArray> = emptyList()
    private val invalidNalLogged = AtomicBoolean(false)
    private var encodedFrameOutputCount = 0L
    private var firstEncodedFrameOutputNanos = 0L
    private var firstEncodedFramePresentationTimeUs = 0L
    private var lastEncodedFramePresentationTimeUs = 0L

    fun start(): Surface {
        val format = createLowLatencyFormat()

        val codec = MediaCodec.createEncoderByType(MIME_TYPE)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)

        val surface = codec.createInputSurface()
        inputSurface = surface
        mediaCodec = codec
        codecConfigNals = emptyList()
        invalidNalLogged.set(false)
        encodedFrameOutputCount = 0L
        firstEncodedFrameOutputNanos = 0L
        firstEncodedFramePresentationTimeUs = 0L
        lastEncodedFramePresentationTimeUs = 0L

        codec.start()
        running.set(true)

        drainThread = thread(name = "video-enc-drain", isDaemon = true) {
            drainEncoder()
        }

        val settings = lowLatencySettings()
        Log.i(
            TAG,
            "VideoEncoder started: ${WIDTH}x${HEIGHT} @ ${FPS}fps, ${BIT_RATE / 1000}kbps " +
                "requestedLatency=${settings.latencyFrames} requestedPriority=${settings.priority}"
        )
        return surface
    }

    internal fun createLowLatencyFormat(): MediaFormat {
        val settings = lowLatencySettings()
        return MediaFormat.createVideoFormat(settings.mimeType, settings.width, settings.height).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, settings.bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, settings.frameRate)
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, settings.iFrameIntervalSeconds)
            setInteger(MediaFormat.KEY_BITRATE_MODE, settings.bitRateMode)
            setInteger(MediaFormat.KEY_PROFILE, settings.profile)
            setInteger(MediaFormat.KEY_LEVEL, settings.level)
            setInteger(MediaFormat.KEY_LATENCY, settings.latencyFrames)
            setInteger(MediaFormat.KEY_PRIORITY, settings.priority)
        }
    }

    internal fun lowLatencySettings(): VideoEncoderFormatSettings {
        return VideoEncoderFormatSettings(
            mimeType = MIME_TYPE,
            width = WIDTH,
            height = HEIGHT,
            bitRate = BIT_RATE,
            frameRate = FPS,
            iFrameIntervalSeconds = I_FRAME_INTERVAL,
            bitRateMode = BITRATE_MODE,
            profile = MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
            level = MediaCodecInfo.CodecProfileLevel.AVCLevel31,
            latencyFrames = LOW_LATENCY_FRAMES,
            priority = 0
        )
    }

    fun stop() {
        running.set(false)
        try {
            mediaCodec?.signalEndOfInputStream()
        } catch (_: Exception) {
        }
        drainThread?.join(2000)
        try {
            mediaCodec?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaCodec?.release()
        } catch (_: Exception) {
        }
        try {
            inputSurface?.release()
        } catch (_: Exception) {
        }
        mediaCodec = null
        inputSurface = null
        drainThread = null
        codecConfigNals = emptyList()
        invalidNalLogged.set(false)
        encodedFrameOutputCount = 0L
        firstEncodedFrameOutputNanos = 0L
        firstEncodedFramePresentationTimeUs = 0L
        lastEncodedFramePresentationTimeUs = 0L
        Log.i(TAG, "VideoEncoder stopped")
    }

    fun getInputSurface(): Surface? = inputSurface

    fun requestKeyFrame() {
        try {
            val params = android.os.Bundle()
            params.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            mediaCodec?.setParameters(params)
            Log.d(TAG, "Requested IDR frame")
        } catch (e: Exception) {
            Log.w(TAG, "requestKeyFrame failed: ${e.message}")
        }
    }

    private fun drainEncoder() {
        val codec = mediaCodec ?: return
        val bufferInfo = MediaCodec.BufferInfo()

        while (running.get()) {
            val idx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> continue

                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val newFormat = codec.outputFormat
                    Log.i(TAG, "Encoder output format changed: $newFormat")
                    codecConfigNals = extractCodecConfigNals(newFormat)
                    if (codecConfigNals.isNotEmpty()) {
                        Log.i(TAG, "Extracted ${codecConfigNals.size} codec config NALs")
                    }
                }

                idx >= 0 -> {
                    val outputBuffer = codec.getOutputBuffer(idx)
                    if (outputBuffer == null) {
                        codec.releaseOutputBuffer(idx, false)
                        continue
                    }

                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        val configData = outputBuffer.copyRange(bufferInfo.offset, bufferInfo.size)
                        codecConfigNals = canonicalizeCodecConfigNals(
                            H264NalUnitExtractor.extract(configData)
                        )
                        codecConfigNals.forEach { nal ->
                            callback?.onEncodedNal(nal, isKeyFrame = true, bufferInfo.presentationTimeUs)
                        }
                        codec.releaseOutputBuffer(idx, false)
                        continue
                    }

                    if (bufferInfo.size > 0) {
                        val data = outputBuffer.copyRange(bufferInfo.offset, bufferInfo.size)
                        val isKey = bufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0

                        // Some encoders only expose SPS/PPS in outputFormat, so prepend them to key frames.
                        if (isKey && codecConfigNals.isNotEmpty()) {
                            codecConfigNals.forEach { nal ->
                                callback?.onEncodedNal(nal, isKeyFrame = true, bufferInfo.presentationTimeUs)
                            }
                        }

                        emitNalUnits(data, isKey, bufferInfo.presentationTimeUs, source = "frame")
                        logEncoderOutputStats(bufferInfo, isKey)
                    }

                    codec.releaseOutputBuffer(idx, false)

                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        Log.i(TAG, "Encoder EOS")
                        break
                    }
                }
            }
        }
    }

    private fun logEncoderOutputStats(
        bufferInfo: MediaCodec.BufferInfo,
        isKeyFrame: Boolean
    ) {
        encodedFrameOutputCount += 1L
        val nowNanos = System.nanoTime()
        if (firstEncodedFrameOutputNanos == 0L) {
            firstEncodedFrameOutputNanos = nowNanos
            firstEncodedFramePresentationTimeUs = bufferInfo.presentationTimeUs
        }
        val previousPtsUs = lastEncodedFramePresentationTimeUs
        lastEncodedFramePresentationTimeUs = bufferInfo.presentationTimeUs

        if (encodedFrameOutputCount <= 5L || encodedFrameOutputCount % 60L == 0L) {
            val elapsedSeconds = ((nowNanos - firstEncodedFrameOutputNanos) / 1_000_000_000.0)
                .coerceAtLeast(0.001)
            val outputFps = encodedFrameOutputCount / elapsedSeconds
            val ptsDeltaMs = if (previousPtsUs == 0L) {
                0.0
            } else {
                (bufferInfo.presentationTimeUs - previousPtsUs) / 1000.0
            }
            val mediaElapsedMs =
                (bufferInfo.presentationTimeUs - firstEncodedFramePresentationTimeUs) / 1000.0
            val wallMinusPtsMs = (nowNanos - firstEncodedFrameOutputNanos) / 1_000_000.0 -
                mediaElapsedMs
            Log.i(
                TAG,
                "Encoder output frame count=$encodedFrameOutputCount outputFps=${"%.1f".format(outputFps)}/s " +
                    "ptsDeltaMs=${"%.1f".format(ptsDeltaMs)} wallMinusPtsMs=${"%.1f".format(wallMinusPtsMs)} " +
                    "size=${bufferInfo.size} key=$isKeyFrame flags=${bufferInfo.flags}"
            )
        }
    }

    private fun extractCodecConfigNals(format: MediaFormat): List<ByteArray> {
        val result = mutableListOf<ByteArray>()
        listOf("csd-0", "csd-1").forEach { key ->
            val buffer = format.getByteBuffer(key) ?: return@forEach
            val bytes = buffer.toByteArray()
            if (bytes.isNotEmpty()) {
                result += H264NalUnitExtractor.extract(bytes)
            }
        }
        return canonicalizeCodecConfigNals(result)
    }

    private fun canonicalizeCodecConfigNals(nals: List<ByteArray>): List<ByteArray> {
        if (nals.isEmpty()) return emptyList()
        val sps = nals.filter { it.nalType() == 7 }
        val pps = nals.filter { it.nalType() == 8 }
        val others = nals.filterNot { it.nalType() == 7 || it.nalType() == 8 }
        return sps + pps + others
    }

    private fun emitNalUnits(
        data: ByteArray,
        isKeyFrame: Boolean,
        presentationTimeUs: Long,
        source: String
    ) {
        val nalUnits = H264NalUnitExtractor.extract(data)
        if (nalUnits.isEmpty() && invalidNalLogged.compareAndSet(false, true)) {
            Log.w(
                TAG,
                "No valid H264 NAL units extracted from $source buffer size=${data.size} firstBytes=${data.firstBytesHex()}"
            )
        }
        nalUnits.forEach { nal ->
            callback?.onEncodedNal(nal, isKeyFrame, presentationTimeUs)
        }
    }

    private fun ByteBuffer.toByteArray(): ByteArray {
        val dup = duplicate()
        dup.position(0)
        val bytes = ByteArray(dup.remaining())
        dup.get(bytes)
        return bytes
    }

    private fun ByteBuffer.copyRange(offset: Int, size: Int): ByteArray {
        val dup = duplicate()
        dup.position(offset)
        dup.limit(offset + size)
        val bytes = ByteArray(size)
        dup.get(bytes)
        return bytes
    }

    private fun ByteArray.firstBytesHex(limit: Int = 8): String {
        return take(limit).joinToString(" ") { byte ->
            "%02x".format(byte.toInt() and 0xFF)
        }
    }

    private fun ByteArray.nalType(): Int {
        if (isEmpty()) return 0
        return this[0].toInt() and 0x1F
    }
}
