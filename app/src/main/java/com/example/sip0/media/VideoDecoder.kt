package com.example.sip0.media

import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class VideoDecoder {

    companion object {
        private const val TAG = "VideoDecoder"
        private const val MIME_TYPE = "video/avc"
        private const val QUEUE_CAPACITY = 200
    }

    interface Listener {
        fun onDecoderConfigured()
        fun onFirstFrameRendered()
        fun onDecoderError(error: String)
    }

    private data class NalItem(val data: ByteArray, val timestampUs: Long)

    var listener: Listener? = null

    private var mediaCodec: MediaCodec? = null
    private val running = AtomicBoolean(false)
    private var feedThread: Thread? = null
    private val nalQueue = LinkedBlockingQueue<NalItem>(QUEUE_CAPACITY)
    private var spsData: ByteArray? = null
    private var ppsData: ByteArray? = null
    private var isConfigured = false
    private var outputSurface: Surface? = null
    private var hasRenderedFirstFrame = false
    private val parameterSetGate = H264ParameterSetGate()

    fun start(surface: Surface) {
        outputSurface = surface
        running.set(true)
        isConfigured = false
        hasRenderedFirstFrame = false
        spsData = null
        ppsData = null
        parameterSetGate.clear()
        nalQueue.clear()

        feedThread = thread(name = "video-dec-feed", isDaemon = true) {
            feedLoop()
        }

        Log.i(TAG, "VideoDecoder started, waiting for SPS/PPS")
    }

    fun stop() {
        running.set(false)
        nalQueue.clear()
        val currentFeedThread = feedThread
        if (currentFeedThread != null && Thread.currentThread() !== currentFeedThread) {
            currentFeedThread.join(2000)
        }
        try {
            mediaCodec?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaCodec?.release()
        } catch (_: Exception) {
        }
        mediaCodec = null
        outputSurface = null
        isConfigured = false
        hasRenderedFirstFrame = false
        parameterSetGate.clear()
        feedThread = null
        Log.i(TAG, "VideoDecoder stopped")
    }

    fun feedNalUnit(nalData: ByteArray, timestampUs: Long) {
        if (!running.get() || nalData.isEmpty()) return

        val accepted = synchronized(parameterSetGate) {
            parameterSetGate.accept(nalData)
        }
        if (accepted.isEmpty()) return

        if (
            accepted.size >= 3 &&
            H264ParameterSetGate.nalType(accepted[0]) == H264ParameterSetGate.NAL_TYPE_SPS &&
            H264ParameterSetGate.nalType(accepted[1]) == H264ParameterSetGate.NAL_TYPE_PPS
        ) {
            configureDecoderFor(accepted[0], accepted[1])
            accepted.drop(2).forEach { acceptedNal ->
                enqueueSliceIfConfigured(acceptedNal, timestampUs)
            }
            return
        }

        accepted.forEach { acceptedNal ->
            when (H264ParameterSetGate.nalType(acceptedNal)) {
                H264ParameterSetGate.NAL_TYPE_SPS -> {
                    spsData = acceptedNal.copyOf()
                    Log.d(TAG, "Received SPS (${acceptedNal.size} bytes)")
                    tryConfigureDecoder()
                }

                H264ParameterSetGate.NAL_TYPE_PPS -> {
                    ppsData = acceptedNal.copyOf()
                    Log.d(TAG, "Received PPS (${acceptedNal.size} bytes)")
                    tryConfigureDecoder()
                }

                else -> enqueueSliceIfConfigured(acceptedNal, timestampUs)
            }
        }
    }

    private fun configureDecoderFor(sps: ByteArray, pps: ByteArray) {
        val sameParameterSets = spsData?.contentEquals(sps) == true &&
            ppsData?.contentEquals(pps) == true
        if (isConfigured && sameParameterSets) return
        if (isConfigured) {
            resetCodecForReconfigure()
        }
        spsData = sps.copyOf()
        ppsData = pps.copyOf()
        Log.d(TAG, "Received SPS (${sps.size} bytes)")
        Log.d(TAG, "Received PPS (${pps.size} bytes)")
        tryConfigureDecoder()
    }

    private fun enqueueSliceIfConfigured(nalData: ByteArray, timestampUs: Long) {
        if (!isConfigured) return
        if (!nalQueue.offer(NalItem(nalData, timestampUs))) {
            nalQueue.poll()
            nalQueue.offer(NalItem(nalData, timestampUs))
        }
    }

    private fun tryConfigureDecoder() {
        val sps = spsData ?: return
        val pps = ppsData ?: return
        if (isConfigured) return
        val surface = outputSurface ?: return

        try {
            val format = MediaFormat.createVideoFormat(
                MIME_TYPE,
                VideoEncoder.WIDTH,
                VideoEncoder.HEIGHT
            )
            format.setByteBuffer("csd-0", ByteBuffer.wrap(withStartCode(sps)))
            format.setByteBuffer("csd-1", ByteBuffer.wrap(withStartCode(pps)))

            val codec = MediaCodec.createDecoderByType(MIME_TYPE)
            codec.configure(format, surface, null, 0)
            codec.start()
            mediaCodec = codec
            isConfigured = true
            Log.i(TAG, "VideoDecoder configured with SPS/PPS")
            listener?.onDecoderConfigured()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to configure decoder", e)
            handleDecoderFailure(e.message ?: "Failed to configure decoder", e)
        }
    }

    private fun resetCodecForReconfigure() {
        nalQueue.clear()
        try {
            mediaCodec?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaCodec?.release()
        } catch (_: Exception) {
        }
        mediaCodec = null
        isConfigured = false
    }

    private fun feedLoop() {
        val bufferInfo = MediaCodec.BufferInfo()

        while (running.get()) {
            val codec = mediaCodec
            if (codec == null) {
                Thread.sleep(20)
                continue
            }

            val item = nalQueue.poll(10, TimeUnit.MILLISECONDS)
            if (item != null) {
                try {
                    val inputIndex = codec.dequeueInputBuffer(5_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex) ?: continue
                        inputBuffer.clear()
                        inputBuffer.put(byteArrayOf(0, 0, 0, 1))
                        inputBuffer.put(item.data)
                        codec.queueInputBuffer(
                            inputIndex,
                            0,
                            4 + item.data.size,
                            item.timestampUs,
                            0
                        )
                    }
                } catch (e: Exception) {
                    handleDecoderFailure(e.message ?: "Failed to queue decoder input", e)
                    continue
                }
            }

            while (running.get()) {
                val outputIndex = try {
                    codec.dequeueOutputBuffer(bufferInfo, 0)
                } catch (e: Exception) {
                    handleDecoderFailure(e.message ?: "Failed to dequeue decoder output", e)
                    break
                }
                if (outputIndex < 0) {
                    break
                }

                try {
                    codec.releaseOutputBuffer(outputIndex, true)
                    if (!hasRenderedFirstFrame) {
                        hasRenderedFirstFrame = true
                        Log.i(TAG, "First remote frame rendered")
                        listener?.onFirstFrameRendered()
                    }
                } catch (e: Exception) {
                    handleDecoderFailure(e.message ?: "Failed to release decoder output", e)
                    break
                }
            }
        }
    }

    private fun handleDecoderFailure(message: String, error: Exception) {
        Log.e(TAG, message, error)
        resetCodecForReconfigure()
        synchronized(parameterSetGate) {
            parameterSetGate.resetAfterDecoderFailure()
        }
        listener?.onDecoderError(message)
    }

    private fun withStartCode(data: ByteArray): ByteArray {
        return byteArrayOf(0, 0, 0, 1) + data
    }
}
