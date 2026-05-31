package com.example.sip0.desktop

import com.example.sip0.core.rtp.VideoRtpSession as CoreVideoRtpSession
import com.example.sip0.core.rtp.VideoRtpDiagnostics
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FFmpegFrameRecorder
import org.bytedeco.javacv.Frame
import org.bytedeco.javacv.Java2DFrameConverter
import org.bytedeco.javacv.OpenCVFrameGrabber
import kotlin.concurrent.thread

internal data class DesktopVideoEngineDependencies(
    val rtpSessionFactory: (Int) -> DesktopVideoRtpSession = { RealDesktopVideoRtpSession(it) },
    val cameraGrabberFactory: () -> DesktopCameraGrabber = {
        OpenCvDesktopCameraGrabber(
            cameraIndex = 0,
            width = DesktopVideoCallEngine.WIDTH,
            height = DesktopVideoCallEngine.HEIGHT,
            fps = DesktopVideoCallEngine.FPS
        )
    },
    val recorderFactory: (OutputStream) -> DesktopVideoRecorder = { output ->
        FfmpegDesktopVideoRecorder(
            output = output,
            width = DesktopVideoCallEngine.WIDTH,
            height = DesktopVideoCallEngine.HEIGHT,
            fps = DesktopVideoCallEngine.FPS,
            bitRate = DesktopVideoCallEngine.BIT_RATE
        )
    },
    val remoteDecoderFactory: () -> DesktopRemoteVideoDecoder = { FfmpegDesktopRemoteVideoDecoder() },
    val recorderStartTimeoutMs: Long = 15_000L,
    val remoteNalQueueCapacity: Int = 12,
    val previewFrameIntervalMs: Long = 100L,
    val remotePreviewFrameIntervalMs: Long = 40L
)

internal interface DesktopVideoRtpSession {
    var listener: ((ByteArray, Long) -> Unit)?
    fun start(remoteIp: String, remotePort: Int)
    fun stop()
    fun sendNalUnit(nalData: ByteArray, presentationTimeUs: Long, isLastNalOfFrame: Boolean)
    fun diagnosticsSnapshot(): VideoRtpDiagnostics?
}

internal interface DesktopCameraGrabber {
    fun start()
    fun grab(): Frame?
    fun stop()
    fun release()
}

internal interface DesktopVideoRecorder {
    val startupDescription: String
    fun start()
    fun record(frame: Frame)
    fun stop()
    fun release()
}

internal interface DesktopRemoteVideoDecoder {
    fun start()
    fun feedNal(nalData: ByteArray)
    fun grabImage(): Frame?
    fun stop()
    fun release()
}

internal object DesktopFrameImages {
    fun fromFrame(frame: Frame, converter: Java2DFrameConverter): BufferedImage? {
        val source = converter.getBufferedImage(frame) ?: return null
        return copyOf(source)
    }

    fun copyOf(source: BufferedImage): BufferedImage {
        val type = if (source.type == BufferedImage.TYPE_CUSTOM) {
            BufferedImage.TYPE_3BYTE_BGR
        } else {
            source.type
        }
        val copy = BufferedImage(source.width, source.height, type)
        val graphics = copy.createGraphics()
        try {
            graphics.drawImage(source, 0, 0, null)
        } finally {
            graphics.dispose()
        }
        return copy
    }
}

internal class RealDesktopVideoRtpSession(
    private val localPort: Int
) : DesktopVideoRtpSession {
    private val delegate = CoreVideoRtpSession(localPort, payloadType = 96)

    override var listener: ((ByteArray, Long) -> Unit)? = null
        set(value) {
            field = value
            delegate.listener = if (value == null) {
                null
            } else {
                object : CoreVideoRtpSession.Listener {
                    override fun onVideoNalReceived(nalData: ByteArray, timestampUs: Long) {
                        value(nalData, timestampUs)
                    }
                }
            }
        }

    override fun start(remoteIp: String, remotePort: Int) {
        delegate.start(remoteIp, remotePort)
    }

    override fun stop() {
        delegate.stop()
    }

    override fun sendNalUnit(
        nalData: ByteArray,
        presentationTimeUs: Long,
        isLastNalOfFrame: Boolean
    ) {
        delegate.sendNalUnit(nalData, presentationTimeUs, isLastNalOfFrame)
    }

    override fun diagnosticsSnapshot(): VideoRtpDiagnostics = delegate.diagnosticsSnapshot()
}

internal class OpenCvDesktopCameraGrabber(
    cameraIndex: Int,
    width: Int,
    height: Int,
    fps: Double
) : DesktopCameraGrabber {
    private val delegate = OpenCVFrameGrabber(cameraIndex).apply {
        imageWidth = width
        imageHeight = height
        frameRate = fps
    }

    override fun start() {
        delegate.start()
    }

    override fun grab(): Frame? = delegate.grab()

    override fun stop() {
        delegate.stop()
    }

    override fun release() {
        delegate.release()
    }
}

internal class FfmpegDesktopVideoRecorder(
    output: OutputStream,
    width: Int,
    height: Int,
    fps: Double,
    bitRate: Int
) : DesktopVideoRecorder {
    private val delegate = FFmpegFrameRecorder(output, width, height, 0).apply {
        format = "h264"
        videoCodec = avcodec.AV_CODEC_ID_H264
        frameRate = fps
        gopSize = 30
        videoBitrate = bitRate
        pixelFormat = avutil.AV_PIX_FMT_YUV420P
    }

    override val startupDescription: String =
        "codec=H264 pixelFormat=YUV420P size=${width}x${height} fps=$fps bitRate=$bitRate"

    override fun start() {
        delegate.start()
    }

    override fun record(frame: Frame) {
        delegate.record(frame)
    }

    override fun stop() {
        delegate.stop()
    }

    override fun release() {
        delegate.release()
    }
}

internal class FfmpegDesktopRemoteVideoDecoder : DesktopRemoteVideoDecoder {
    private val input = PipedInputStream(64 * 1024)
    private val output = PipedOutputStream(input)
    private val grabber = FFmpegFrameGrabber(input).apply {
        format = "h264"
        imageWidth = DesktopVideoCallEngine.WIDTH
        imageHeight = DesktopVideoCallEngine.HEIGHT
        frameRate = DesktopVideoCallEngine.FPS
        setOption("fflags", "nobuffer")
        setOption("flags", "low_delay")
        setOption("probesize", "32768")
        setOption("analyzeduration", "0")
    }

    override fun start() {
        grabber.start(false)
    }

    override fun feedNal(nalData: ByteArray) {
        output.write(byteArrayOf(0, 0, 0, 1))
        output.write(nalData)
        output.flush()
    }

    override fun grabImage(): Frame? = grabber.grabImage()

    override fun stop() {
        runCatching { output.close() }
        runCatching { input.close() }
        runCatching { grabber.stop() }
    }

    override fun release() {
        runCatching { grabber.release() }
    }
}

class DesktopVideoCallEngine internal constructor(
    private val dependencies: DesktopVideoEngineDependencies
) {
    companion object {
        private const val TAG = "DesktopVideoCallEngine"
        const val WIDTH = 480
        const val HEIGHT = 640
        const val FPS = 20.0
        const val BIT_RATE = 1_200_000
    }

    constructor() : this(DesktopVideoEngineDependencies())

    private val running = AtomicBoolean(false)
    private val localFrameConverter = Java2DFrameConverter()
    private val remoteFrameConverter = Java2DFrameConverter()
    private val generationCounter = AtomicLong(0)
    private val _videoEvents = MutableSharedFlow<VideoSessionEvent>(
        replay = 1,
        extraBufferCapacity = 32
    )

    private var videoRtpSession: DesktopVideoRtpSession? = null
    private var cameraGrabber: DesktopCameraGrabber? = null
    private var frameRecorder: DesktopVideoRecorder? = null
    private var remoteDecoder: DesktopRemoteVideoDecoder? = null
    private var captureThread: Thread? = null
    private var decodeThread: Thread? = null
    private var remoteFeedThread: Thread? = null
    private var remoteNalQueue: ArrayBlockingQueue<ByteArray>? = null
    private val decoderLock = Any()

    private val _localPreview = MutableStateFlow<BufferedImage?>(null)
    val localPreview: StateFlow<BufferedImage?> = _localPreview

    private val _remotePreview = MutableStateFlow<BufferedImage?>(null)
    val remotePreview: StateFlow<BufferedImage?> = _remotePreview

    val videoEvents: Flow<VideoSessionEvent>
        get() = _videoEvents

    @Volatile
    var hasCamera: Boolean = false
        private set

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    private var activeGeneration: Long = 0L

    @Volatile
    private var currentRemoteTarget: String? = null

    private val firstEncodedNalLogged = AtomicBoolean(false)
    private val firstRemoteNalLogged = AtomicBoolean(false)
    private val firstRemoteSpsLogged = AtomicBoolean(false)
    private val firstRemotePpsLogged = AtomicBoolean(false)
    private val firstRemoteIdrLogged = AtomicBoolean(false)
    private val firstRemoteNonIdrLogged = AtomicBoolean(false)
    private val firstRemoteDroppedSliceLogged = AtomicBoolean(false)
    private val localCaptureStarted = AtomicBoolean(false)
    private val encoderStarted = AtomicBoolean(false)
    private val remoteDecoderStarted = AtomicBoolean(false)
    private val firstRemoteFrameEmitted = AtomicBoolean(false)
    private val remoteNalFeedCount = AtomicLong(0)
    private val remoteFrameDecodeCount = AtomicLong(0)
    private val lastRemoteFeedNanos = AtomicLong(0)
    private val lastRemoteGrabNanos = AtomicLong(0)
    private val lastRemoteFrameConvertNanos = AtomicLong(0)
    private val remoteNalQueueDropCount = AtomicLong(0)
    private val localPreviewThrottle = PreviewFrameThrottle(dependencies.previewFrameIntervalMs)
    private val remotePreviewThrottle = PreviewFrameThrottle(dependencies.remotePreviewFrameIntervalMs)

    fun start(localPort: Int, remoteIp: String, remotePort: Int) {
        stop()
        val generation = generationCounter.incrementAndGet()
        activeGeneration = generation
        running.set(true)
        lastError = null
        currentRemoteTarget = "$remoteIp:$remotePort"
        hasCamera = false
        _localPreview.value = null
        _remotePreview.value = null
        resetRuntimeState()
        emitEvent(VideoSessionEvent.Starting, generation)
        logInfo("Starting desktop video engine local=$localPort remote=$remoteIp:$remotePort")

        val rtp = startRtp(generation, localPort, remoteIp, remotePort) ?: return
        startCaptureLoop(generation, rtp)
    }

    fun stop() {
        val wasRunning = running.getAndSet(false)
        activeGeneration = generationCounter.incrementAndGet()

        val capture = captureThread
        val decode = decodeThread
        val feed = remoteFeedThread
        val recorder = frameRecorder
        val grabber = cameraGrabber
        val decoder = remoteDecoder
        val rtp = videoRtpSession

        frameRecorder = null
        cameraGrabber = null
        remoteDecoder = null
        videoRtpSession = null
        captureThread = null
        decodeThread = null
        remoteFeedThread = null
        remoteNalQueue = null
        currentRemoteTarget = null

        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        runCatching { grabber?.stop() }
        runCatching { grabber?.release() }
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        runCatching { rtp?.stop() }

        joinThread(capture)
        joinThread(feed)
        joinThread(decode)

        hasCamera = false
        _localPreview.value = null
        _remotePreview.value = null
        resetRuntimeState()

        if (wasRunning) {
            logInfo("Desktop video engine stopped")
            _videoEvents.tryEmit(VideoSessionEvent.Stopped)
        }
    }

    fun describeStartupState(): String {
        return buildString {
            append("localCaptureStarted=").append(localCaptureStarted.get())
            append(", encoderStarted=").append(encoderStarted.get())
            append(", remoteDecoderStarted=").append(remoteDecoderStarted.get())
            append(", remoteNalReceived=").append(firstRemoteNalLogged.get())
            append(", remoteFrameReceived=").append(firstRemoteFrameEmitted.get())
            append(", remoteTarget=").append(currentRemoteTarget ?: "none")
            append(", remoteNalFeedCount=").append(remoteNalFeedCount.get())
            append(", remoteNalQueueDropCount=").append(remoteNalQueueDropCount.get())
            append(", remoteFrameDecodeCount=").append(remoteFrameDecodeCount.get())
            videoRtpSession?.diagnosticsSnapshot()?.let { rtp ->
                append(", rtpPacketsReceived=").append(rtp.packetsReceived)
                append(", rtpShortPackets=").append(rtp.shortPackets)
                append(", rtpPayloadTypeMismatches=").append(rtp.payloadTypeMismatches)
                append(", rtpEmptyPayloads=").append(rtp.emptyPayloads)
                append(", rtpLastSource=").append(rtp.lastSource ?: "none")
                append(", rtpLastPayloadType=").append(rtp.lastPayloadType)
                append(", rtpLastPacketSize=").append(rtp.lastPacketSize)
                append(", rtpLastSequence=").append(rtp.lastSequence)
                append(", rtpLastNalType=").append(rtp.lastNalType)
                append(", rtpLastNalSize=").append(rtp.lastNalSize)
            }
            append(", lastRemoteFeedMs=").append(lastRemoteFeedNanos.get().toMillisString())
            append(", lastRemoteGrabMs=").append(lastRemoteGrabNanos.get().toMillisString())
            append(", lastRemoteFrameConvertMs=").append(lastRemoteFrameConvertNanos.get().toMillisString())
            append(", lastError=").append(lastError ?: "none")
        }
    }

    private fun startRtp(
        generation: Long,
        localPort: Int,
        remoteIp: String,
        remotePort: Int
    ): DesktopVideoRtpSession? {
        val session = try {
            dependencies.rtpSessionFactory(localPort)
        } catch (t: Throwable) {
            emitFailure(VideoFailureStage.RTP, "Failed to create desktop video RTP session", t, generation)
            return null
        }

        val parameterSetGate = H264ParameterSetGate()
        val parameterSetGateLock = Any()
        session.listener = remoteNalListener@ { nalData, _ ->
            if (!isGenerationActive(generation)) return@remoteNalListener
            val nalType = H264ParameterSetGate.nalType(nalData)
            if (firstRemoteNalLogged.compareAndSet(false, true)) {
                logInfo("First remote video NAL received (${nalData.size} bytes, type=$nalType)")
            }
            logRemoteNalType(nalType, nalData.size)
            val nalsToFeed = synchronized(parameterSetGateLock) {
                parameterSetGate.accept(nalData)
            }
            if (
                nalsToFeed.isEmpty() &&
                nalType in H264ParameterSetGate.NAL_TYPE_NON_IDR..H264ParameterSetGate.NAL_TYPE_IDR &&
                firstRemoteDroppedSliceLogged.compareAndSet(false, true)
            ) {
                logInfo("Dropping remote video slice until SPS/PPS are available (type=$nalType)")
            }
            if (nalsToFeed.isNotEmpty()) {
                val decoder = ensureRemoteDecoderStarted(
                    generation = generation,
                    resetParameterGate = {
                        synchronized(parameterSetGateLock) {
                            parameterSetGate.resetAfterDecoderFailure()
                        }
                    }
                ) ?: return@remoteNalListener
                nalsToFeed.forEach { nal ->
                    enqueueRemoteNal(
                        generation = generation,
                        decoder = decoder,
                        nalData = nal,
                        resetParameterGate = {
                            synchronized(parameterSetGateLock) {
                                parameterSetGate.resetAfterDecoderFailure()
                            }
                        }
                    )
                }
            }
        }

        try {
            session.start(remoteIp, remotePort)
        } catch (t: Throwable) {
            emitFailure(VideoFailureStage.RTP, "Failed to start video RTP session", t, generation)
            return null
        }

        videoRtpSession = session
        logInfo("Desktop video RTP bound local=$localPort remote=$remoteIp:$remotePort")
        return session
    }

    private fun startCaptureLoop(generation: Long, rtp: DesktopVideoRtpSession) {
        captureThread = thread(name = "desktop-video-capture", isDaemon = true) {
            val grabber = try {
                dependencies.cameraGrabberFactory()
            } catch (t: Throwable) {
                emitFailure(VideoFailureStage.CAMERA, "Failed to create desktop camera grabber", t, generation)
                return@thread
            }

            val nalOutput = AnnexBOutputStream onNalUnit@ { nal ->
                if (!isGenerationActive(generation)) return@onNalUnit
                if (firstEncodedNalLogged.compareAndSet(false, true)) {
                    logInfo("First encoded video NAL sent (${nal.size} bytes, type=${H264ParameterSetGate.nalType(nal)})")
                }
                val timestampUs = System.nanoTime() / 1_000L
                rtp.sendNalUnit(
                    nalData = nal,
                    presentationTimeUs = timestampUs,
                    isLastNalOfFrame = shouldMarkFrameEnd(nal)
                )
            }

            val recorder = try {
                dependencies.recorderFactory(nalOutput)
            } catch (t: Throwable) {
                emitFailure(VideoFailureStage.ENCODER, "Failed to create desktop video recorder", t, generation)
                runCatching { grabber.release() }
                return@thread
            }

            var cameraStarted = false
            var recorderStartup: RecorderStartup? = null
            try {
                grabber.start()
                cameraStarted = true
                if (!isGenerationActive(generation)) return@thread

                hasCamera = true
                cameraGrabber = grabber
                localCaptureStarted.set(true)
                logInfo("Desktop camera capture started")
                emitEvent(VideoSessionEvent.LocalCaptureStarted, generation)

                logInfo("Desktop video encoder config: ${recorder.startupDescription}")

                frameRecorder = recorder
                recorderStartup = startRecorderAsync(recorder, generation)

                while (running.get() && isGenerationActive(generation)) {
                    val frame = try {
                        grabber.grab()
                    } catch (t: Throwable) {
                        emitFailure(VideoFailureStage.CAMERA, "Desktop camera capture failed", t, generation)
                        break
                    }

                    if (frame == null) {
                        Thread.sleep(10)
                        continue
                    }

                    if (isGenerationActive(generation) && localPreviewThrottle.shouldEmit()) {
                        _localPreview.value = frame.toBufferedImage(localFrameConverter)
                    }

                    if (recorderStartup?.ready?.get() == true) {
                        try {
                            recorder.record(frame)
                        } catch (t: Throwable) {
                            emitFailure(VideoFailureStage.ENCODER, "Desktop video encode failed", t, generation)
                            break
                        }
                    }
                }
            } catch (t: Throwable) {
                val stage = if (!cameraStarted) {
                    VideoFailureStage.CAMERA
                } else if (recorderStartup?.ready?.get() != true && encoderStarted.get()) {
                    VideoFailureStage.ENCODER
                } else if (recorderStartup?.ready?.get() != true) {
                    VideoFailureStage.ENCODER
                } else {
                    VideoFailureStage.UNKNOWN
                }
                val message = when (stage) {
                    VideoFailureStage.CAMERA -> "Desktop camera open failed"
                    VideoFailureStage.ENCODER -> "Desktop video encoder start failed"
                    else -> "Desktop video capture failed"
                }
                emitFailure(stage, message, t, generation)
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                runCatching { grabber.stop() }
                runCatching { grabber.release() }
                if (frameRecorder === recorder) {
                    frameRecorder = null
                }
                if (cameraGrabber === grabber) {
                    cameraGrabber = null
                }
            }
        }
    }

    private fun ensureRemoteDecoderStarted(
        generation: Long,
        resetParameterGate: () -> Unit
    ): DesktopRemoteVideoDecoder? {
        synchronized(decoderLock) {
            if (!isGenerationActive(generation)) return null
            remoteDecoder?.let { return it }

            val decoder = try {
                dependencies.remoteDecoderFactory()
            } catch (t: Throwable) {
                emitFailure(VideoFailureStage.DECODER, "Failed to create desktop remote video decoder", t, generation)
                return null
            }

            remoteDecoder = decoder
            val queue = ArrayBlockingQueue<ByteArray>(maxOf(1, dependencies.remoteNalQueueCapacity))
            remoteNalQueue = queue
            startRemoteFeedLoop(generation, decoder, queue, resetParameterGate)
            startDecodeLoop(generation, decoder, resetParameterGate)
            return decoder
        }
    }

    private fun enqueueRemoteNal(
        generation: Long,
        decoder: DesktopRemoteVideoDecoder,
        nalData: ByteArray,
        resetParameterGate: () -> Unit
    ) {
        if (!isGenerationActive(generation) || remoteDecoder !== decoder) return
        val queue = remoteNalQueue ?: return
        if (queue.offer(nalData.copyOf())) return

        remoteNalQueueDropCount.incrementAndGet()
        val nalType = H264ParameterSetGate.nalType(nalData)
        logInfo("Remote decoder feed queue is full (type=$nalType, size=${nalData.size})")
        if (nalType == H264ParameterSetGate.NAL_TYPE_NON_IDR && dropOneStaleNonIdr(queue)) {
            if (queue.offer(nalData.copyOf())) {
                logInfo("Dropped stale non-IDR remote NAL to keep the latest slice")
                return
            }
        }

        if (nalType == H264ParameterSetGate.NAL_TYPE_NON_IDR) {
            logInfo("Dropping incoming non-IDR remote NAL to avoid adding latency")
            return
        }

        while (!queue.offer(nalData.copyOf())) {
            val dropped = queue.poll()
            if (dropped == null) {
                logInfo("Dropping remote NAL because decoder feed queue stayed full (type=$nalType)")
                return
            }
            logInfo(
                "Dropped stale queued remote NAL to preserve recovery NAL " +
                    "(staleType=${H264ParameterSetGate.nalType(dropped)}, incomingType=$nalType)"
            )
        }
    }

    private fun dropOneStaleNonIdr(queue: ArrayBlockingQueue<ByteArray>): Boolean {
        val retained = mutableListOf<ByteArray>()
        var dropped = false
        while (true) {
            val candidate = queue.poll() ?: break
            if (!dropped && H264ParameterSetGate.nalType(candidate) == H264ParameterSetGate.NAL_TYPE_NON_IDR) {
                dropped = true
            } else {
                retained += candidate
            }
        }
        retained.forEach(queue::offer)
        return dropped
    }

    private fun startRemoteFeedLoop(
        generation: Long,
        decoder: DesktopRemoteVideoDecoder,
        queue: ArrayBlockingQueue<ByteArray>,
        resetParameterGate: () -> Unit
    ) {
        remoteFeedThread = thread(name = "desktop-video-remote-feed", isDaemon = true) {
            try {
                while (
                    running.get() &&
                    isGenerationActive(generation) &&
                    remoteDecoder === decoder
                ) {
                    val nal = queue.poll(50, TimeUnit.MILLISECONDS) ?: continue
                    feedRemoteDecoderNal(decoder, nal)
                }
            } catch (t: Throwable) {
                if (isGenerationActive(generation)) {
                    resetRemoteDecoderAfterFailure(
                        generation = generation,
                        decoder = decoder,
                        throwable = t,
                        resetParameterGate = resetParameterGate,
                        stopDecoder = true
                    )
                }
            }
        }
    }

    private fun feedRemoteDecoderNal(decoder: DesktopRemoteVideoDecoder, nalData: ByteArray) {
        val startedAt = System.nanoTime()
        decoder.feedNal(nalData)
        lastRemoteFeedNanos.set(System.nanoTime() - startedAt)
        remoteNalFeedCount.incrementAndGet()
    }

    private fun startDecodeLoop(
        generation: Long,
        decoder: DesktopRemoteVideoDecoder,
        resetParameterGate: () -> Unit
    ) {
        if (!isGenerationActive(generation)) return
        decodeThread = thread(name = "desktop-video-decode", isDaemon = true) {
            try {
                decoder.start()
                if (!isGenerationActive(generation)) return@thread
                remoteDecoderStarted.set(true)
                logInfo("Desktop remote video decoder started")
                while (running.get() && isGenerationActive(generation)) {
                    val grabStartedAt = System.nanoTime()
                    val frame = decoder.grabImage()
                    lastRemoteGrabNanos.set(System.nanoTime() - grabStartedAt)
                    if (frame == null) continue
                    if (!isGenerationActive(generation)) break
                    remoteFrameDecodeCount.incrementAndGet()
                    if (remotePreviewThrottle.shouldEmit()) {
                        val convertStartedAt = System.nanoTime()
                        _remotePreview.value = frame.toBufferedImage(remoteFrameConverter)
                        lastRemoteFrameConvertNanos.set(System.nanoTime() - convertStartedAt)
                    }
                    if (firstRemoteFrameEmitted.compareAndSet(false, true)) {
                        logInfo("First remote video frame decoded")
                        emitEvent(VideoSessionEvent.FirstRemoteFrameReceived, generation)
                    }
                }
            } catch (t: Throwable) {
                if (isGenerationActive(generation)) {
                    resetRemoteDecoderAfterFailure(
                        generation = generation,
                        decoder = decoder,
                        throwable = t,
                        resetParameterGate = resetParameterGate,
                        stopDecoder = false
                    )
                }
            } finally {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
                synchronized(decoderLock) {
                    if (remoteDecoder === decoder) {
                        remoteDecoder = null
                        remoteNalQueue = null
                    }
                }
                remoteDecoderStarted.set(false)
            }
        }
    }

    private fun resetRemoteDecoderAfterFailure(
        generation: Long,
        decoder: DesktopRemoteVideoDecoder,
        throwable: Throwable,
        resetParameterGate: () -> Unit,
        stopDecoder: Boolean
    ) {
        if (!isGenerationActive(generation)) {
            return
        }
        val reason = throwable.message ?: throwable::class.java.simpleName
        lastError = "remote decoder reset: $reason"
        logInfo("Desktop remote decoder reset after corrupted stream ($reason); waiting for next IDR")
        resetParameterGate()
        firstRemoteDroppedSliceLogged.set(false)
        remoteDecoderStarted.set(false)
        synchronized(decoderLock) {
            if (remoteDecoder === decoder) {
                remoteDecoder = null
            }
        }
        if (stopDecoder) {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }
    }

    private fun shouldMarkFrameEnd(nalData: ByteArray): Boolean {
        if (nalData.isEmpty()) return false
        val nalType = nalData[0].toInt() and 0x1F
        return nalType in 1..5
    }

    private fun startRecorderAsync(
        recorder: DesktopVideoRecorder,
        generation: Long
    ): RecorderStartup {
        val startup = RecorderStartup()
        val startTimeMs = System.currentTimeMillis()
        val completed = CountDownLatch(1)
        thread(name = "desktop-video-recorder-start", isDaemon = true) {
            try {
                recorder.start()
                if (
                    isGenerationActive(generation) &&
                    !startup.timedOut.get() &&
                    startup.failureReported.compareAndSet(false, true)
                ) {
                    startup.ready.set(true)
                    encoderStarted.set(true)
                    logInfo("Desktop video recorder started in ${System.currentTimeMillis() - startTimeMs}ms")
                }
            } catch (t: Throwable) {
                if (
                    isGenerationActive(generation) &&
                    startup.failureReported.compareAndSet(false, true)
                ) {
                    emitFailure(VideoFailureStage.ENCODER, "Desktop video encoder start failed", t, generation)
                }
            } finally {
                completed.countDown()
            }
        }

        thread(name = "desktop-video-recorder-timeout", isDaemon = true) {
            val started = completed.await(dependencies.recorderStartTimeoutMs, TimeUnit.MILLISECONDS)
            if (!isGenerationActive(generation) || started) return@thread
            startup.timedOut.set(true)
            if (startup.failureReported.compareAndSet(false, true)) {
                emitFailure(
                    VideoFailureStage.ENCODER,
                    "Desktop video encoder start failed",
                    IllegalStateException(
                        "Desktop video encoder start timed out after ${dependencies.recorderStartTimeoutMs}ms"
                    ),
                    generation
                )
            }
        }

        return startup
    }

    private class RecorderStartup {
        val ready = AtomicBoolean(false)
        val timedOut = AtomicBoolean(false)
        val failureReported = AtomicBoolean(false)
    }

    private class PreviewFrameThrottle(
        private val intervalMs: Long
    ) {
        private val lastEmitNanos = AtomicLong(0L)

        fun shouldEmit(nowNanos: Long = System.nanoTime()): Boolean {
            if (intervalMs <= 0L) return true
            val intervalNanos = TimeUnit.MILLISECONDS.toNanos(intervalMs)
            while (true) {
                val previous = lastEmitNanos.get()
                if (previous != 0L && nowNanos - previous < intervalNanos) {
                    return false
                }
                if (lastEmitNanos.compareAndSet(previous, nowNanos)) {
                    return true
                }
            }
        }

        fun reset() {
            lastEmitNanos.set(0L)
        }
    }

    private fun logRemoteNalType(nalType: Int, size: Int) {
        when (nalType) {
            H264ParameterSetGate.NAL_TYPE_SPS -> {
                if (firstRemoteSpsLogged.compareAndSet(false, true)) {
                    logInfo("First remote SPS received (${size} bytes)")
                }
            }

            H264ParameterSetGate.NAL_TYPE_PPS -> {
                if (firstRemotePpsLogged.compareAndSet(false, true)) {
                    logInfo("First remote PPS received (${size} bytes)")
                }
            }

            H264ParameterSetGate.NAL_TYPE_IDR -> {
                if (firstRemoteIdrLogged.compareAndSet(false, true)) {
                    logInfo("First remote IDR received (${size} bytes)")
                }
            }

            H264ParameterSetGate.NAL_TYPE_NON_IDR -> {
                if (firstRemoteNonIdrLogged.compareAndSet(false, true)) {
                    logInfo("First remote non-IDR slice received (${size} bytes)")
                }
            }
        }
    }

    private fun Frame.toBufferedImage(converter: Java2DFrameConverter): BufferedImage? {
        return DesktopFrameImages.fromFrame(this, converter)
    }

    private fun emitFailure(
        stage: VideoFailureStage,
        message: String,
        throwable: Throwable? = null,
        generation: Long = activeGeneration
    ) {
        if (!isGenerationActive(generation)) {
            return
        }
        lastError = throwable?.message ?: message
        if (throwable == null) {
            logInfo("Video failure [$stage]: $message")
        } else {
            System.err.println("$TAG failure [$stage]: $message (${throwable.message})")
        }
        emitEvent(
            VideoSessionEvent.Failed(stage, throwable?.message ?: message),
            generation
        )
        stop()
    }

    private fun emitEvent(event: VideoSessionEvent, generation: Long = activeGeneration) {
        if (!isGenerationActive(generation)) {
            return
        }
        _videoEvents.tryEmit(event)
    }

    private fun isGenerationActive(generation: Long): Boolean {
        return running.get() && generation == activeGeneration
    }

    private fun resetRuntimeState() {
        firstEncodedNalLogged.set(false)
        firstRemoteNalLogged.set(false)
        firstRemoteSpsLogged.set(false)
        firstRemotePpsLogged.set(false)
        firstRemoteIdrLogged.set(false)
        firstRemoteNonIdrLogged.set(false)
        firstRemoteDroppedSliceLogged.set(false)
        localCaptureStarted.set(false)
        encoderStarted.set(false)
        remoteDecoderStarted.set(false)
        firstRemoteFrameEmitted.set(false)
        remoteNalFeedCount.set(0)
        remoteFrameDecodeCount.set(0)
        lastRemoteFeedNanos.set(0)
        lastRemoteGrabNanos.set(0)
        lastRemoteFrameConvertNanos.set(0)
        remoteNalQueueDropCount.set(0)
        localPreviewThrottle.reset()
        remotePreviewThrottle.reset()
    }

    private fun joinThread(thread: Thread?) {
        if (thread == null || thread === Thread.currentThread()) {
            return
        }
        runCatching { thread.join(2_000) }
    }

    private fun logInfo(message: String) {
        println("$TAG: $message")
    }

    private fun Long.toMillisString(): String {
        return "%.3f".format(this / 1_000_000.0)
    }

    private class AnnexBOutputStream(
        private val onNalUnit: (ByteArray) -> Unit
    ) : OutputStream() {
        private val buffer = ByteArrayOutputStream()

        override fun write(b: Int) {
            buffer.write(b)
            emitAvailable(finalFlush = false)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            buffer.write(b, off, len)
            emitAvailable(finalFlush = false)
        }

        override fun flush() {
            emitAvailable(finalFlush = false)
        }

        override fun close() {
            emitAvailable(finalFlush = true)
        }

        private fun emitAvailable(finalFlush: Boolean) {
            val data = buffer.toByteArray()
            val starts = findStartCodes(data)
            if (starts.isEmpty()) return

            val emitUntil = if (finalFlush) starts.size else starts.size - 1
            if (emitUntil <= 0) return

            for (index in 0 until emitUntil) {
                val start = starts[index].second
                val end = if (index + 1 < starts.size) starts[index + 1].first else data.size
                if (end > start) {
                    onNalUnit(data.copyOfRange(start, end))
                }
            }

            val keepStart = if (finalFlush) data.size else starts.last().first
            val remaining = if (keepStart < data.size) {
                data.copyOfRange(keepStart, data.size)
            } else {
                ByteArray(0)
            }
            buffer.reset()
            buffer.write(remaining)
        }

        private fun findStartCodes(data: ByteArray): List<Pair<Int, Int>> {
            val result = mutableListOf<Pair<Int, Int>>()
            var index = 0
            while (index < data.size - 3) {
                if (data[index] == 0.toByte() && data[index + 1] == 0.toByte()) {
                    if (data[index + 2] == 1.toByte()) {
                        result += index to (index + 3)
                        index += 3
                        continue
                    }
                    if (
                        index < data.size - 4 &&
                        data[index + 2] == 0.toByte() &&
                        data[index + 3] == 1.toByte()
                    ) {
                        result += index to (index + 4)
                        index += 4
                        continue
                    }
                }
                index++
            }
            return result
        }
    }
}
