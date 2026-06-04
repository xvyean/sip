package com.example.sip0.desktop

import com.example.sip0.core.rtp.MultiPeerVideoRtpSession
import com.example.sip0.core.rtp.RtpPeerEndpoint
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.bytedeco.javacv.Frame
import org.bytedeco.javacv.Java2DFrameConverter
import kotlin.concurrent.thread

internal class DesktopGroupVideoEngine(
    private val dependencies: DesktopVideoEngineDependencies = DesktopVideoEngineDependencies()
) {
    private companion object {
        const val DEFAULT_REMOTE_PREVIEW_INTERVAL_MS = 40L
    }

    private data class RemotePipeline(
        val userId: String,
        val decoder: DesktopRemoteVideoDecoder,
        val queue: ArrayBlockingQueue<List<ByteArray>>,
        val converter: Java2DFrameConverter,
        val gate: H264ParameterSetGate,
        val previewThrottle: PreviewFrameThrottle,
        val firstFrameEmitted: AtomicBoolean = AtomicBoolean(false),
        val firstNalLogged: AtomicBoolean = AtomicBoolean(false),
        val firstSpsLogged: AtomicBoolean = AtomicBoolean(false),
        val firstPpsLogged: AtomicBoolean = AtomicBoolean(false),
        val firstIdrLogged: AtomicBoolean = AtomicBoolean(false),
        val firstNonIdrLogged: AtomicBoolean = AtomicBoolean(false),
        val firstDroppedSliceLogged: AtomicBoolean = AtomicBoolean(false),
        val queueDropCount: AtomicLong = AtomicLong(0),
        val feedCount: AtomicLong = AtomicLong(0),
        val decodeCount: AtomicLong = AtomicLong(0),
        var feedThread: Thread? = null,
        var decodeThread: Thread? = null
    )

    private val running = AtomicBoolean(false)
    private val cameraEnabled = AtomicBoolean(true)
    private val captureRunning = AtomicBoolean(false)
    private val localConverter = Java2DFrameConverter()
    private val localPreviewThrottle = PreviewFrameThrottle(dependencies.previewFrameIntervalMs)
    private val _localPreview = MutableStateFlow<java.awt.image.BufferedImage?>(null)
    private val _remotePreviews = MutableStateFlow<Map<String, java.awt.image.BufferedImage?>>(emptyMap())
    private val _videoEvents = MutableSharedFlow<DesktopGroupVideoEvent>(replay = 1, extraBufferCapacity = 32)

    private var videoSession: MultiPeerVideoRtpSession? = null
    private var cameraGrabber: DesktopCameraGrabber? = null
    private var frameRecorder: DesktopVideoRecorder? = null
    private var captureThread: Thread? = null
    private val pipelines = mutableMapOf<String, RemotePipeline>()
    private var localVideoPort: Int = 0
    private val firstLocalEncodedNalLogged = AtomicBoolean(false)

    val localPreview: StateFlow<java.awt.image.BufferedImage?> = _localPreview
    val remotePreviews: StateFlow<Map<String, java.awt.image.BufferedImage?>> = _remotePreviews
    val videoEvents: Flow<DesktopGroupVideoEvent> = _videoEvents

    @Synchronized
    fun start(localPort: Int, peers: List<DesktopGroupMediaPeer>): Int {
        if (running.get()) {
            logInfo("Group video already running; updating peers=${peers.describePeers()}")
            updatePeers(peers)
            return videoSession?.boundLocalPort?.takeIf { it > 0 } ?: localVideoPort
        }
        localVideoPort = localPort
        localPreviewThrottle.reset()
        firstLocalEncodedNalLogged.set(false)
        running.set(true)
        _remotePreviews.value = peers.associate { it.userId to null }
        _videoEvents.tryEmit(DesktopGroupVideoEvent.Starting(null))
        logInfo("Starting group video local=$localPort peers=${peers.describePeers()}")

        val session = MultiPeerVideoRtpSession(localPort, payloadType = 96)
        session.listener = object : MultiPeerVideoRtpSession.Listener {
            override fun onVideoNalReceived(peerId: String?, nalData: ByteArray, timestampUs: Long) {
                val userId = peerId ?: return
                handleRemoteNal(userId, nalData)
            }
        }
        session.start(peers.toRtpEndpoints())
        localVideoPort = session.boundLocalPort.takeIf { it > 0 } ?: localPort
        videoSession = session
        logInfo("Group video RTP bound local=$localVideoPort peers=${peers.describePeers()}")
        if (cameraEnabled.get()) {
            startCaptureLoop(session)
        } else {
            logInfo("Group video camera disabled; capture loop not started")
        }
        return localVideoPort
    }

    @Synchronized
    fun updatePeers(peers: List<DesktopGroupMediaPeer>): Int? {
        if (!running.get()) {
            return if (peers.isNotEmpty()) start(localVideoPort, peers) else null
        }
        logInfo("Updating group video peers=${peers.describePeers()}")
        videoSession?.updatePeers(peers.toRtpEndpoints())
        val peerIds = peers.map { it.userId }.toSet()
        pipelines.keys.filter { it !in peerIds }.forEach { userId ->
            stopPipeline(userId)
        }
        val existing = _remotePreviews.value
        _remotePreviews.value = peers.associate { peer -> peer.userId to existing[peer.userId] }
        return videoSession?.boundLocalPort?.takeIf { it > 0 } ?: localVideoPort
    }

    @Synchronized
    fun stop() {
        val wasRunning = running.getAndSet(false)
        val session = videoSession
        videoSession = null

        stopCapture()
        runCatching { session?.stop() }
        pipelines.keys.toList().forEach { stopPipeline(it) }
        _localPreview.value = null
        _remotePreviews.value = emptyMap()
        if (wasRunning) {
            logInfo("Group video stopped")
            _videoEvents.tryEmit(DesktopGroupVideoEvent.Stopped)
        }
    }

    @Synchronized
    fun setCameraEnabled(enabled: Boolean) {
        cameraEnabled.set(enabled)
        logInfo("Group video camera enabled=$enabled")
        if (!enabled) {
            stopCapture()
            return
        }
        val session = videoSession ?: return
        startCaptureLoop(session)
    }

    private fun startCaptureLoop(session: MultiPeerVideoRtpSession) {
        if (!cameraEnabled.get()) return
        if (!captureRunning.compareAndSet(false, true)) return
        captureThread = thread(name = "desktop-group-video-capture", isDaemon = true) {
            val grabber = try {
                dependencies.cameraGrabberFactory()
            } catch (t: Throwable) {
                captureRunning.set(false)
                emitFailure(null, VideoFailureStage.CAMERA, "Failed to create desktop camera grabber", t)
                return@thread
            }

            val nalOutput = AnnexBOutputStream { nal ->
                if (!running.get()) return@AnnexBOutputStream
                if (firstLocalEncodedNalLogged.compareAndSet(false, true)) {
                    logInfo("First group encoded video NAL sent (${nal.size} bytes, type=${H264ParameterSetGate.nalType(nal)})")
                }
                session.sendNalUnit(
                    nalData = nal,
                    presentationTimeUs = System.nanoTime() / 1_000L,
                    isLastNalOfFrame = shouldMarkFrameEnd(nal)
                )
            }

            val recorder = try {
                dependencies.recorderFactory(nalOutput)
            } catch (t: Throwable) {
                emitFailure(null, VideoFailureStage.ENCODER, "Failed to create desktop video recorder", t)
                runCatching { grabber.release() }
                captureRunning.set(false)
                return@thread
            }

            try {
                grabber.start()
                if (!running.get()) return@thread
                cameraGrabber = grabber
                frameRecorder = recorder
                logInfo("Group camera capture started")
                logInfo("Group video encoder config: ${recorder.startupDescription}")
                recorder.start()
                logInfo("Group video recorder started")
                _videoEvents.tryEmit(DesktopGroupVideoEvent.LocalCaptureStarted(null))

                while (running.get() && cameraEnabled.get()) {
                    val frame = grabber.grab()
                    if (frame == null) {
                        Thread.sleep(10)
                        continue
                    }
                    if (localPreviewThrottle.shouldEmit()) {
                        _localPreview.value = frame.toBufferedImage(localConverter)
                    }
                    recorder.record(frame)
                }
            } catch (t: Throwable) {
                emitFailure(null, VideoFailureStage.UNKNOWN, "Desktop group video capture failed", t)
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
                captureRunning.set(false)
            }
        }
    }

    @Synchronized
    private fun stopCapture() {
        val capture = captureThread
        captureThread = null
        frameRecorder = null
        cameraGrabber = null

        // The capture loop exits once running/cameraEnabled flips false (its grab() returns
        // within a frame interval), and its own finally stops/releases the recorder and
        // grabber. Joining here — instead of releasing those native objects from this thread —
        // avoids freeing them while the capture thread is still inside grab()/record().
        joinThread(capture)
        captureRunning.set(false)
        _localPreview.value = null
    }

    private fun handleRemoteNal(userId: String, nalData: ByteArray) {
        val pipeline = ensurePipeline(userId)
        val nalType = H264ParameterSetGate.nalType(nalData)
        if (pipeline.firstNalLogged.compareAndSet(false, true)) {
            logInfo("First group remote video NAL received user=$userId size=${nalData.size} type=$nalType")
        }
        logRemoteNalType(pipeline, nalType, nalData.size)
        val accepted = synchronized(pipeline.gate) {
            pipeline.gate.accept(nalData)
        }
        if (
            accepted.isEmpty() &&
            nalType in H264ParameterSetGate.NAL_TYPE_NON_IDR..H264ParameterSetGate.NAL_TYPE_IDR &&
            pipeline.firstDroppedSliceLogged.compareAndSet(false, true)
        ) {
            logInfo("Dropping group remote video slice until SPS/PPS are available user=$userId type=$nalType")
        }
        enqueueRemoteNalBatch(pipeline, accepted)
    }

    private fun enqueueRemoteNalBatch(pipeline: RemotePipeline, nals: List<ByteArray>) {
        if (nals.isEmpty()) return
        val batch = nals.map { it.copyOf() }
        if (pipeline.queue.offer(batch)) return

        pipeline.queueDropCount.incrementAndGet()
        logInfo(
            "Group remote decoder queue is full user=${pipeline.userId} " +
                "batchTypes=${batch.describeNalTypes()} drops=${pipeline.queueDropCount.get()}"
        )
        if (batch.isRecoveryBatch()) {
            pipeline.queue.clear()
            pipeline.queue.offer(batch)
            logInfo("Cleared group remote decoder queue for recovery batch user=${pipeline.userId}")
            return
        }

        dropOneStalePredictedBatch(pipeline.queue)
        if (pipeline.queue.offer(batch)) {
            logInfo("Dropped stale predicted group remote NAL batch user=${pipeline.userId}")
        } else {
            logInfo("Dropping incoming group remote NAL batch user=${pipeline.userId}; queue stayed full")
        }
    }

    private fun List<ByteArray>.isRecoveryBatch(): Boolean {
        return any { nal ->
            when (H264ParameterSetGate.nalType(nal)) {
                H264ParameterSetGate.NAL_TYPE_SPS,
                H264ParameterSetGate.NAL_TYPE_PPS,
                H264ParameterSetGate.NAL_TYPE_IDR -> true
                else -> false
            }
        }
    }

    private fun dropOneStalePredictedBatch(queue: ArrayBlockingQueue<List<ByteArray>>) {
        val retained = mutableListOf<List<ByteArray>>()
        var dropped = false
        while (true) {
            val candidate = queue.poll() ?: break
            if (!dropped && !candidate.isRecoveryBatch()) {
                dropped = true
            } else {
                retained += candidate
            }
        }
        retained.forEach(queue::offer)
    }

    @Synchronized
    private fun ensurePipeline(userId: String): RemotePipeline {
        pipelines[userId]?.let { return it }
        val decoder = dependencies.remoteDecoderFactory()
        val pipeline = RemotePipeline(
            userId = userId,
            decoder = decoder,
            queue = ArrayBlockingQueue(maxOf(1, dependencies.remoteNalQueueCapacity)),
            converter = Java2DFrameConverter(),
            gate = H264ParameterSetGate(),
            previewThrottle = PreviewFrameThrottle(groupRemotePreviewIntervalMs())
        )
        pipelines[userId] = pipeline
        _remotePreviews.value = _remotePreviews.value.toMutableMap().apply { putIfAbsent(userId, null) }
        logInfo("Starting group remote decoder pipeline user=$userId")
        pipeline.feedThread = thread(name = "desktop-group-video-feed-$userId", isDaemon = true) {
            try {
                while (running.get() && pipelines[userId] === pipeline) {
                    val batch = pipeline.queue.poll(50, TimeUnit.MILLISECONDS) ?: continue
                    batch.forEach { nal ->
                        decoder.feedNal(nal)
                        pipeline.feedCount.incrementAndGet()
                    }
                }
            } catch (t: Throwable) {
                emitFailure(userId, VideoFailureStage.DECODER, "Desktop group decoder feed failed", t)
            }
        }
        pipeline.decodeThread = thread(name = "desktop-group-video-decode-$userId", isDaemon = true) {
            try {
                decoder.start()
                logInfo("Group remote video decoder started user=$userId")
                while (running.get() && pipelines[userId] === pipeline) {
                    val frame = decoder.grabImage() ?: continue
                    pipeline.decodeCount.incrementAndGet()
                    if (pipeline.previewThrottle.shouldEmit()) {
                        val image = frame.toBufferedImage(pipeline.converter)
                        DesktopVideoTelemetryRegistry.groupRemote.markPublished(image)
                        _remotePreviews.value = _remotePreviews.value.toMutableMap().apply {
                            put(userId, image)
                        }
                        if (image != null && pipeline.firstFrameEmitted.compareAndSet(false, true)) {
                            logInfo("First group remote video frame decoded user=$userId")
                            _videoEvents.tryEmit(DesktopGroupVideoEvent.FirstRemoteFrameReceived(userId))
                        }
                    }
                }
            } catch (t: Throwable) {
                emitFailure(userId, VideoFailureStage.DECODER, "Desktop group decoder failed", t)
            } finally {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
            }
        }
        return pipeline
    }

    @Synchronized
    private fun stopPipeline(userId: String) {
        val pipeline = pipelines.remove(userId) ?: return
        logInfo(
            "Stopping group remote decoder pipeline user=$userId " +
                "fed=${pipeline.feedCount.get()} decoded=${pipeline.decodeCount.get()} drops=${pipeline.queueDropCount.get()}"
        )
        // Removing the pipeline from the map signals both worker threads to leave their loops.
        // Unblock the parked grabImage() (without freeing the native grabber), then join the
        // threads; the decode thread's finally is the single owner of decoder.stop()/release(),
        // so the native decoder is never freed while another thread is still using it.
        runCatching { pipeline.decoder.unblock() }
        joinThread(pipeline.feedThread)
        joinThread(pipeline.decodeThread)
        _remotePreviews.value = _remotePreviews.value.toMutableMap().apply { remove(userId) }
    }

    private fun emitFailure(userId: String?, stage: VideoFailureStage, message: String, throwable: Throwable? = null) {
        val reason = throwable?.message ?: message
        logInfo("Group video failure user=${userId ?: "local"} stage=$stage reason=$reason")
        _videoEvents.tryEmit(DesktopGroupVideoEvent.Failed(userId, stage, reason))
    }

    private fun List<DesktopGroupMediaPeer>.toRtpEndpoints(): List<RtpPeerEndpoint> {
        return filter { it.sdp.hasVideo() }
            .map { peer -> RtpPeerEndpoint(peer.userId, peer.sdp.ip, peer.sdp.videoPort) }
    }

    private fun Frame.toBufferedImage(converter: Java2DFrameConverter): java.awt.image.BufferedImage? {
        return DesktopFrameImages.fromFrame(this, converter)
    }

    private fun shouldMarkFrameEnd(nalData: ByteArray): Boolean {
        if (nalData.isEmpty()) return false
        val nalType = nalData[0].toInt() and 0x1F
        return nalType in 1..5
    }

    private fun logRemoteNalType(pipeline: RemotePipeline, nalType: Int, size: Int) {
        when (nalType) {
            H264ParameterSetGate.NAL_TYPE_SPS -> {
                if (pipeline.firstSpsLogged.compareAndSet(false, true)) {
                    logInfo("First group remote SPS received user=${pipeline.userId} (${size} bytes)")
                }
            }

            H264ParameterSetGate.NAL_TYPE_PPS -> {
                if (pipeline.firstPpsLogged.compareAndSet(false, true)) {
                    logInfo("First group remote PPS received user=${pipeline.userId} (${size} bytes)")
                }
            }

            H264ParameterSetGate.NAL_TYPE_IDR -> {
                if (pipeline.firstIdrLogged.compareAndSet(false, true)) {
                    logInfo("First group remote IDR received user=${pipeline.userId} (${size} bytes)")
                }
            }

            H264ParameterSetGate.NAL_TYPE_NON_IDR -> {
                if (pipeline.firstNonIdrLogged.compareAndSet(false, true)) {
                    logInfo("First group remote non-IDR slice received user=${pipeline.userId} (${size} bytes)")
                }
            }
        }
    }

    private fun List<DesktopGroupMediaPeer>.describePeers(): String {
        if (isEmpty()) return "[]"
        return joinToString(prefix = "[", postfix = "]") { peer ->
            "${peer.userId}@${peer.sdp.ip}:${peer.sdp.audioPort}/${peer.sdp.videoPort}"
        }
    }

    private fun List<ByteArray>.describeNalTypes(): String {
        return joinToString(prefix = "[", postfix = "]") { nal ->
            H264ParameterSetGate.nalType(nal).toString()
        }
    }

    private fun logInfo(message: String) {
        println("DesktopGroupVideoEngine: $message")
    }

    private fun groupRemotePreviewIntervalMs(): Long {
        return if (dependencies.remotePreviewFrameIntervalMs <= 0L) {
            DEFAULT_REMOTE_PREVIEW_INTERVAL_MS
        } else {
            dependencies.remotePreviewFrameIntervalMs
        }
    }

    private fun joinThread(thread: Thread?) {
        if (thread == null || thread === Thread.currentThread()) return
        runCatching { thread.join(2_000) }
    }

    private class PreviewFrameThrottle(intervalMs: Long) {
        private val intervalNanos = TimeUnit.MILLISECONDS.toNanos(intervalMs.coerceAtLeast(0L))
        private var lastEmitNanos = 0L

        fun reset() {
            lastEmitNanos = 0L
        }

        fun shouldEmit(nowNanos: Long = System.nanoTime()): Boolean {
            if (intervalNanos <= 0L) return true
            if (lastEmitNanos == 0L || nowNanos - lastEmitNanos >= intervalNanos) {
                lastEmitNanos = nowNanos
                return true
            }
            return false
        }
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
                if (end > start) onNalUnit(data.copyOfRange(start, end))
            }

            val keepStart = if (finalFlush) data.size else starts.last().first
            val remaining = if (keepStart < data.size) data.copyOfRange(keepStart, data.size) else ByteArray(0)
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
