package com.example.sip0.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.example.sip0.core.rtp.VideoRtpDiagnostics
import org.bytedeco.javacv.Frame
import org.bytedeco.javacv.Java2DFrameConverter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Collections

class DesktopVideoCallEngineTest {

    @Test
    fun `desktop recorder startup description does not advertise unsupported baseline profile option`() {
        val recorder = FfmpegDesktopVideoRecorder(
            output = ByteArrayOutputStream(),
            width = DesktopVideoCallEngine.WIDTH,
            height = DesktopVideoCallEngine.HEIGHT,
            fps = DesktopVideoCallEngine.FPS,
            bitRate = DesktopVideoCallEngine.BIT_RATE
        )

        assertFalse(recorder.startupDescription.contains("profile=baseline"))
    }

    @Test
    fun `desktop sender uses desktop-friendly stable video quality`() {
        assertEquals(480, DesktopVideoCallEngine.WIDTH)
        assertEquals(640, DesktopVideoCallEngine.HEIGHT)
        assertEquals(20.0, DesktopVideoCallEngine.FPS)
        assertTrue(DesktopVideoCallEngine.BIT_RATE in 1_000_000..1_400_000)
    }

    @Test
    fun `desktop remote video queue tolerates transient decoder jitter by default`() {
        val dependencies = DesktopVideoEngineDependencies()

        assertTrue(
            dependencies.remoteNalQueueCapacity in 3..6,
            "remote NAL queue should stay small so live video drops stale frames instead of building delay"
        )
    }

    @Test
    fun `one to one remote preview publishes decoded frames without display throttle`() {
        val dependencies = DesktopVideoEngineDependencies()

        assertEquals(0L, dependencies.remotePreviewFrameIntervalMs)
    }

    @Test
    fun `ffmpeg remote decoder uses low latency options`() {
        val options = FfmpegDesktopRemoteVideoDecoder.lowLatencyOptions()
        val videoOptions = FfmpegDesktopRemoteVideoDecoder.lowLatencyVideoOptions()

        assertEquals("nobuffer", options["fflags"])
        assertEquals("low_delay", options["flags"])
        assertEquals("32768", options["probesize"])
        assertEquals("0", options["analyzeduration"])
        assertEquals("0", options["reorder_queue_size"])
        assertEquals("0", options["max_delay"])
        assertEquals("0", options["sync"])

        assertEquals("low_delay", videoOptions["flags"])
        assertEquals("fast", videoOptions["flags2"])
        assertEquals("1", videoOptions["threads"])
        assertEquals("slice", videoOptions["thread_type"])
    }

    @Test
    fun `remote video stats log exposes input decode fps and backlog classification`() {
        val snapshot = RemoteVideoStatsSnapshot(
            rtpPackets = 30,
            packetRate = 15.0,
            fedNals = 50,
            inputFps = 20.0,
            decodedFrames = 22,
            decodeFps = 5.0,
            queueDrops = 2,
            lastFeedMs = "0.100",
            lastGrabMs = "12.000",
            lastConvertMs = "1.500",
            rtpLastSeq = 42,
            rtpLastNalType = 1,
            rtpArrivalSkewMs = "3.500",
            decoderInput = "annexBQueued=0"
        )

        val line = snapshot.toLogLine()

        assertTrue(line.contains("inputFps=20.0/s"))
        assertTrue(line.contains("decodeFps=5.0/s"))
        assertTrue(line.contains("decodeBacklog=decoder-behind"))
        assertTrue(line.contains("rtpArrivalSkewMs=3.500"))
        assertTrue(line.contains("decoderInput=annexBQueued=0"))
    }

    @Test
    fun `low latency annex b input drops stale predicted nals before recovery`() {
        val input = LowLatencyAnnexBInputStream(maxQueuedNals = 4)
        val p1 = byteArrayOf(0x41, 0x01)
        val p2 = byteArrayOf(0x41, 0x02)
        val p3 = byteArrayOf(0x41, 0x03)
        val sps = byteArrayOf(0x67, 0x42)
        val pps = byteArrayOf(0x68, 0x06)
        val idr = byteArrayOf(0x65, 0x09)

        input.offerNal(p1)
        input.offerNal(p2)
        input.offerNal(p3)
        input.offerNal(sps)
        input.offerNal(pps)
        input.offerNal(idr)

        val stream = buildList {
            repeat(3) {
                val bytes = ByteArray(64)
                val read = input.read(bytes, 0, bytes.size)
                if (read > 0) {
                    addAll(bytes.copyOf(read).toList())
                }
            }
        }

        assertFalse(stream.containsSubsequence(p1.toList()))
        assertFalse(stream.containsSubsequence(p2.toList()))
        assertFalse(stream.containsSubsequence(p3.toList()))
        assertTrue(stream.containsSubsequence(sps.toList()))
        assertTrue(stream.containsSubsequence(pps.toList()))
        assertTrue(stream.containsSubsequence(idr.toList()))
        assertTrue(input.diagnosticsSnapshot().contains("droppedPredicted="))
    }

    @Test
    fun `desktop frame image copy does not share source pixels`() {
        val source = BufferedImage(2, 2, BufferedImage.TYPE_3BYTE_BGR)
        source.setRGB(0, 0, 0x00FF0000)

        val copy = DesktopFrameImages.copyOf(source)
        source.setRGB(0, 0, 0x000000FF)

        assertEquals(0xFFFF0000.toInt(), copy.getRGB(0, 0))
    }

    @Test
    fun `desktop video engine uses separate frame converters for local and remote previews`() {
        val engine = DesktopVideoCallEngine()
        val localConverter = engine.privateField("localFrameConverter")
        val remoteConverter = engine.privateField("remoteFrameConverter")

        assertTrue(localConverter !== remoteConverter)
    }

    @Test
    fun `recorder start failure is reported as encoder failure`() = runBlocking {
        val events = mutableListOf<VideoSessionEvent>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = { FakeDesktopVideoRtpSession() },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = {
                    FakeDesktopVideoRecorder(startError = IllegalStateException("encoder start failed"))
                },
                remoteDecoderFactory = { FakeDesktopRemoteVideoDecoder() }
            )
        )
        val job = collectEvents(engine, events)
        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            val failure = awaitFailure(events)
            assertEquals(VideoFailureStage.ENCODER, failure.stage)
            assertTrue(failure.message.contains("encoder start failed"))
            val diagnostics = engine.describeStartupState()
            assertTrue(diagnostics.contains("encoderStarted=false"))
            assertTrue(diagnostics.contains("lastError=encoder start failed"))
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `recorder start timeout is reported as encoder failure`() = runBlocking {
        val events = mutableListOf<VideoSessionEvent>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = { FakeDesktopVideoRtpSession() },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = {
                    FakeDesktopVideoRecorder(startDelayMs = 1_000L)
                },
                remoteDecoderFactory = { FakeDesktopRemoteVideoDecoder() },
                recorderStartTimeoutMs = 25L
            )
        )
        val job = collectEvents(engine, events)
        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            val failure = awaitFailure(events)
            assertEquals(VideoFailureStage.ENCODER, failure.stage)
            assertTrue(failure.message.contains("timed out"))
            assertTrue(engine.describeStartupState().contains("encoderStarted=false"))
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `slow recorder start within timeout reaches local capture started`() = runBlocking {
        val events = mutableListOf<VideoSessionEvent>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = { FakeDesktopVideoRtpSession() },
                cameraGrabberFactory = { FakeDesktopCameraGrabber(frame = testFrame()) },
                recorderFactory = {
                    FakeDesktopVideoRecorder(startDelayMs = 50L)
                },
                remoteDecoderFactory = { FakeDesktopRemoteVideoDecoder() },
                recorderStartTimeoutMs = 500L
            )
        )
        val job = collectEvents(engine, events)
        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            awaitEvent<VideoSessionEvent.LocalCaptureStarted>(events)
            assertTrue(engine.describeStartupState().contains("localCaptureStarted=true"))
            awaitDiagnostic(engine, "encoderStarted=true")
            assertTrue(engine.describeStartupState().contains("encoderStarted=true"))
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `slow recorder start does not block local preview`() = runBlocking {
        val events = mutableListOf<VideoSessionEvent>()
        val recorder = FakeDesktopVideoRecorder(startDelayMs = 2_000L)
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = { FakeDesktopVideoRtpSession() },
                cameraGrabberFactory = { FakeDesktopCameraGrabber(frame = testFrame()) },
                recorderFactory = { recorder },
                remoteDecoderFactory = { FakeDesktopRemoteVideoDecoder() },
                recorderStartTimeoutMs = 5_000L
            )
        )
        val job = collectEvents(engine, events)
        try {
            engine.start(50_204, "10.0.0.8", 10_034)

            awaitLocalPreview(engine)

            assertNotNull(engine.localPreview.value)
            assertTrue(engine.describeStartupState().contains("localCaptureStarted=true"))
            assertTrue(engine.describeStartupState().contains("encoderStarted=false"))
            assertEquals(0, recorder.recordCount)
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `camera start failure is reported as camera failure`() = runBlocking {
        val events = mutableListOf<VideoSessionEvent>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = { FakeDesktopVideoRtpSession() },
                cameraGrabberFactory = {
                    FakeDesktopCameraGrabber(startError = IllegalStateException("camera busy"))
                },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = { FakeDesktopRemoteVideoDecoder() }
            )
        )
        val job = collectEvents(engine, events)
        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            val failure = awaitFailure(events)
            assertEquals(VideoFailureStage.CAMERA, failure.stage)
            assertTrue(failure.message.contains("camera busy"))
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `late rtp callbacks from previous session are ignored after restart`() = runBlocking {
        val sessions = mutableListOf<FakeDesktopVideoRtpSession>()
        val decoders = mutableListOf<FakeDesktopRemoteVideoDecoder>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = {
                    FakeDesktopVideoRtpSession().also(sessions::add)
                },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = {
                    FakeDesktopRemoteVideoDecoder().also(decoders::add)
                }
            )
        )

        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            val oldSession = sessions.first()
            oldSession.triggerIncoming(byteArrayOf(0x67, 0x42, 0x00, 0x1f), 0L)
            oldSession.triggerIncoming(byteArrayOf(0x68, 0xce.toByte(), 0x06), 0L)
            oldSession.triggerIncoming(byteArrayOf(0x65, 0x11, 0x22), 0L)
            val oldDecoder = awaitDecoder(decoders)
            val oldFeedCount = oldDecoder.feedCount

            engine.stop()
            engine.start(50_204, "10.0.0.8", 10_034)
            delay(100)

            oldSession.triggerIncoming(byteArrayOf(0x67, 0x42, 0x00, 0x1f), 0L)
            delay(50)

            assertEquals(oldFeedCount, oldDecoder.feedCount)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `desktop video engine waits for pps before feeding remote idr to decoder`() = runBlocking {
        val sessions = mutableListOf<FakeDesktopVideoRtpSession>()
        val decoders = mutableListOf<FakeDesktopRemoteVideoDecoder>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = {
                    FakeDesktopVideoRtpSession().also(sessions::add)
                },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = {
                    FakeDesktopRemoteVideoDecoder().also(decoders::add)
                }
            )
        )

        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            delay(100)

            val session = sessions.single()
            val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1f)
            val pps = byteArrayOf(0x68, 0xce.toByte(), 0x06)
            val nonIdrBeforeIdr = byteArrayOf(0x41, 0x55, 0x66)
            val idrWithoutPps = byteArrayOf(0x65, 0x11, 0x22)
            val idrAfterPps = byteArrayOf(0x65, 0x33, 0x44)

            session.triggerIncoming(sps, 0L)
            session.triggerIncoming(idrWithoutPps, 0L)
            delay(50)

            assertTrue(decoders.isEmpty())

            session.triggerIncoming(pps, 0L)
            session.triggerIncoming(nonIdrBeforeIdr, 0L)
            delay(50)

            assertTrue(decoders.isEmpty())

            session.triggerIncoming(idrAfterPps, 0L)
            val decoder = awaitDecoder(decoders)

            assertNalListEquals(listOf(sps, pps, idrAfterPps), decoder.fedNals)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `desktop video engine starts RTP before decoder after remote bootstrap`() = runBlocking {
        val order = Collections.synchronizedList(mutableListOf<String>())
        val sessions = mutableListOf<OrderedDesktopVideoRtpSession>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = { OrderedDesktopVideoRtpSession(order).also(sessions::add) },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = { OrderedDesktopRemoteVideoDecoder(order) }
            )
        )

        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            delay(100)
            assertTrue(order.contains("rtp"))

            assertFalse(order.contains("decoder"))

            sessions.single().triggerIncoming(byteArrayOf(0x67, 0x42, 0x00, 0x1f), 0L)
            sessions.single().triggerIncoming(byteArrayOf(0x68, 0xce.toByte(), 0x06), 0L)
            sessions.single().triggerIncoming(byteArrayOf(0x65, 0x11, 0x22), 0L)

            repeat(20) {
                if (order.contains("decoder")) return@repeat
                delay(25)
            }
            assertTrue(order.contains("decoder"))
            assertTrue(order.indexOf("rtp") < order.indexOf("decoder"))
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `desktop diagnostics include remote nal feed counts`() = runBlocking {
        val sessions = mutableListOf<FakeDesktopVideoRtpSession>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = {
                    FakeDesktopVideoRtpSession().also(sessions::add)
                },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = { FakeDesktopRemoteVideoDecoder() }
            )
        )

        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            delay(100)

            val session = sessions.single()
            session.triggerIncoming(byteArrayOf(0x67, 0x42, 0x00, 0x1f), 0L)
            session.triggerIncoming(byteArrayOf(0x68, 0xce.toByte(), 0x06), 0L)
            session.triggerIncoming(byteArrayOf(0x65, 0x11, 0x22), 0L)
            awaitDiagnostic(engine, "remoteNalFeedCount=3")

            assertTrue(engine.describeStartupState().contains("remoteNalFeedCount=3"))
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `desktop diagnostics include rtp packet counters`() = runBlocking {
        val sessions = mutableListOf<FakeDesktopVideoRtpSession>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = {
                    FakeDesktopVideoRtpSession(
                        diagnostics = VideoRtpDiagnostics(
                            packetsReceived = 2,
                            payloadTypeMismatches = 1,
                            lastSource = "10.129.72.185:50202",
                            lastPayloadType = 97,
                            lastPacketSize = 1200,
                            lastSequence = 42,
                            lastNalType = 28,
                            lastNalSize = 1188
                        )
                    ).also(sessions::add)
                },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = { FakeDesktopRemoteVideoDecoder() }
            )
        )

        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            delay(100)

            val diagnostics = engine.describeStartupState()

            assertTrue(diagnostics.contains("rtpPacketsReceived=2"))
            assertTrue(diagnostics.contains("rtpPayloadTypeMismatches=1"))
            assertTrue(diagnostics.contains("rtpLastSource=10.129.72.185:50202"))
            assertTrue(diagnostics.contains("rtpLastPayloadType=97"))
            assertTrue(diagnostics.contains("rtpLastSequence=42"))
            assertTrue(diagnostics.contains("rtpLastNalType=28"))
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `slow remote decoder feed does not block rtp callback`() = runBlocking {
        val sessions = mutableListOf<FakeDesktopVideoRtpSession>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = {
                    FakeDesktopVideoRtpSession().also(sessions::add)
                },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = {
                    FakeDesktopRemoteVideoDecoder(feedDelayMs = 75L)
                }
            )
        )

        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            delay(100)

            val session = sessions.single()
            val elapsedMs = kotlin.system.measureTimeMillis {
                session.triggerIncoming(byteArrayOf(0x67, 0x42, 0x00, 0x1f), 0L)
                session.triggerIncoming(byteArrayOf(0x68, 0xce.toByte(), 0x06), 0L)
                session.triggerIncoming(byteArrayOf(0x65, 0x11, 0x22), 0L)
            }

            assertTrue(elapsedMs < 100, "RTP callback blocked for ${elapsedMs}ms")
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `remote queue overflow preserves next idr without clearing decoder state`() = runBlocking {
        val sessions = mutableListOf<FakeDesktopVideoRtpSession>()
        val decoders = mutableListOf<FakeDesktopRemoteVideoDecoder>()
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = {
                    FakeDesktopVideoRtpSession().also(sessions::add)
                },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = {
                    FakeDesktopRemoteVideoDecoder(feedDelayMs = 200L).also(decoders::add)
                },
                remoteNalQueueCapacity = 3
            )
        )

        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            delay(100)

            val session = sessions.single()
            val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1f)
            val pps = byteArrayOf(0x68, 0xce.toByte(), 0x06)
            val idr1 = byteArrayOf(0x65, 0x11, 0x22)
            val idr2 = byteArrayOf(0x65, 0x33, 0x44)

            session.triggerIncoming(sps, 0L)
            session.triggerIncoming(pps, 0L)
            session.triggerIncoming(idr1, 0L)
            val firstDecoder = awaitDecoderCreated(decoders)

            repeat(10) { index ->
                session.triggerIncoming(byteArrayOf(0x41, index.toByte(), 0x66), 0L)
            }
            awaitQueueDropCountAtLeast(engine, 1)

            session.triggerIncoming(idr2, 0L)
            delay(1_500)

            assertTrue(
                firstDecoder.fedNals.any { it.contentEquals(idr2) },
                "next IDR should be preserved for recovery"
            )
            assertTrue(
                firstDecoder.fedNals.count { H264ParameterSetGate.nalType(it) == H264ParameterSetGate.NAL_TYPE_NON_IDR } < 10,
                "stale non-IDR frames should be dropped instead of being decoded after a recovery frame"
            )
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `remote decoder failure waits for next idr without stopping video engine`() = runBlocking {
        val events = mutableListOf<VideoSessionEvent>()
        val sessions = mutableListOf<FakeDesktopVideoRtpSession>()
        val decoders = Collections.synchronizedList(mutableListOf<FakeDesktopRemoteVideoDecoder>())
        val engine = DesktopVideoCallEngine(
            DesktopVideoEngineDependencies(
                rtpSessionFactory = {
                    FakeDesktopVideoRtpSession().also(sessions::add)
                },
                cameraGrabberFactory = { FakeDesktopCameraGrabber() },
                recorderFactory = { FakeDesktopVideoRecorder() },
                remoteDecoderFactory = {
                    val decoder = if (decoders.isEmpty()) {
                        FakeDesktopRemoteVideoDecoder(
                            grabErrorAfterFeed = IllegalStateException("corrupt remote gop")
                        )
                    } else {
                        FakeDesktopRemoteVideoDecoder()
                    }
                    decoders += decoder
                    decoder
                }
            )
        )
        val job = collectEvents(engine, events)

        try {
            engine.start(50_204, "10.0.0.8", 10_034)
            delay(100)

            val session = sessions.single()
            val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1f)
            val pps = byteArrayOf(0x68, 0xce.toByte(), 0x06)
            val idr1 = byteArrayOf(0x65, 0x11, 0x22)
            val nonIdrAfterFailure = byteArrayOf(0x41, 0x55, 0x66)
            val idr2 = byteArrayOf(0x65, 0x33, 0x44)

            session.triggerIncoming(sps, 0L)
            session.triggerIncoming(pps, 0L)
            session.triggerIncoming(idr1, 0L)

            val firstDecoder = awaitDecoder(decoders)
            awaitDecoderStopped(firstDecoder)
            assertNoFailure(events)

            session.triggerIncoming(nonIdrAfterFailure, 0L)
            delay(100)

            assertEquals(1, decoders.size)

            session.triggerIncoming(idr2, 0L)
            val secondDecoder = awaitDecoderAt(decoders, 1)

            assertNalListEquals(listOf(sps, pps, idr2), secondDecoder.fedNals)
            assertNoFailure(events)
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    private fun collectEvents(
        engine: DesktopVideoCallEngine,
        events: MutableList<VideoSessionEvent>
    ): Job {
        return CoroutineScope(Dispatchers.Default).launch {
            engine.videoEvents.collect { event ->
                synchronized(events) {
                    events += event
                }
            }
        }
    }

    private suspend fun awaitFailure(events: MutableList<VideoSessionEvent>): VideoSessionEvent.Failed {
        repeat(20) {
            val failure = synchronized(events) {
                events.filterIsInstance<VideoSessionEvent.Failed>().lastOrNull()
            }
            if (failure != null) {
                return failure
            }
            delay(25)
        }
        error("Timed out waiting for failed video event")
    }

    private suspend inline fun <reified T : VideoSessionEvent> awaitEvent(
        events: MutableList<VideoSessionEvent>
    ): T {
        repeat(20) {
            val event = synchronized(events) {
                events.filterIsInstance<T>().lastOrNull()
            }
            if (event != null) {
                return event
            }
            delay(25)
        }
        error("Timed out waiting for ${T::class.simpleName} video event")
    }

    private suspend fun awaitLocalPreview(engine: DesktopVideoCallEngine) {
        repeat(20) {
            if (engine.localPreview.value != null) {
                return
            }
            delay(25)
        }
        error("Timed out waiting for local preview")
    }

    private suspend fun awaitDiagnostic(engine: DesktopVideoCallEngine, expected: String) {
        repeat(20) {
            if (engine.describeStartupState().contains(expected)) {
                return
            }
            delay(25)
        }
        error("Timed out waiting for diagnostics to contain $expected")
    }

    private suspend fun awaitQueueDropCountAtLeast(engine: DesktopVideoCallEngine, expected: Long) {
        repeat(20) {
            val diagnostics = engine.describeStartupState()
            val count = Regex("remoteNalQueueDropCount=(\\d+)")
                .find(diagnostics)
                ?.groupValues
                ?.get(1)
                ?.toLongOrNull()
                ?: 0L
            if (count >= expected) {
                return
            }
            delay(25)
        }
        error("Timed out waiting for remote NAL queue drop count >= $expected")
    }

    private suspend fun awaitDecoder(
        decoders: List<FakeDesktopRemoteVideoDecoder>
    ): FakeDesktopRemoteVideoDecoder {
        repeat(20) {
            val decoder = decoders.firstOrNull()
            if (decoder != null && decoder.feedCount > 0) {
                return decoder
            }
            delay(25)
        }
        error("Timed out waiting for decoder bootstrap")
    }

    private suspend fun awaitDecoderCreated(
        decoders: List<FakeDesktopRemoteVideoDecoder>
    ): FakeDesktopRemoteVideoDecoder {
        repeat(20) {
            val decoder = decoders.firstOrNull()
            if (decoder != null) {
                return decoder
            }
            delay(25)
        }
        error("Timed out waiting for decoder creation")
    }

    private suspend fun awaitDecoderAt(
        decoders: List<FakeDesktopRemoteVideoDecoder>,
        index: Int
    ): FakeDesktopRemoteVideoDecoder {
        repeat(20) {
            val decoder = decoders.getOrNull(index)
            if (decoder != null && decoder.feedCount > 0) {
                return decoder
            }
            delay(25)
        }
        error("Timed out waiting for decoder at index $index")
    }

    private suspend fun awaitDecoderStopped(decoder: FakeDesktopRemoteVideoDecoder) {
        repeat(20) {
            if (decoder.stopped) {
                return
            }
            delay(25)
        }
        error("Timed out waiting for decoder to stop")
    }

    private fun assertNoFailure(events: MutableList<VideoSessionEvent>) {
        val failures = synchronized(events) {
            events.filterIsInstance<VideoSessionEvent.Failed>()
        }
        assertTrue(failures.isEmpty(), "Unexpected video failures: $failures")
    }

    private fun assertNalListEquals(expected: List<ByteArray>, actual: List<ByteArray>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (expectedNal, actualNal) ->
            assertTrue(expectedNal.contentEquals(actualNal))
        }
    }

    private fun testFrame(): Frame {
        val image = BufferedImage(
            DesktopVideoCallEngine.WIDTH,
            DesktopVideoCallEngine.HEIGHT,
            BufferedImage.TYPE_3BYTE_BGR
        )
        val graphics = image.graphics
        try {
            graphics.fillRect(0, 0, image.width, image.height)
        } finally {
            graphics.dispose()
        }
        return Java2DFrameConverter().convert(image)
    }

    private fun Any.privateField(name: String): Any {
        val field = javaClass.getDeclaredField(name)
        field.isAccessible = true
        return field.get(this)
    }

    private fun List<Byte>.containsSubsequence(expected: List<Byte>): Boolean {
        if (expected.isEmpty()) return true
        return windowed(expected.size).any { it == expected }
    }
}

private class FakeDesktopVideoRtpSession(
    private val diagnostics: VideoRtpDiagnostics? = null
) : DesktopVideoRtpSession {
    override var listener: ((ByteArray, Long) -> Unit)? = null

    override fun start(remoteIp: String, remotePort: Int) = Unit

    override fun stop() = Unit

    override fun sendNalUnit(
        nalData: ByteArray,
        presentationTimeUs: Long,
        isLastNalOfFrame: Boolean
    ) = Unit

    override fun diagnosticsSnapshot(): VideoRtpDiagnostics? = diagnostics

    fun triggerIncoming(nalData: ByteArray, timestampUs: Long) {
        listener?.invoke(nalData, timestampUs)
    }
}

private class FakeDesktopCameraGrabber(
    private val startError: Throwable? = null,
    private val frame: Frame? = null
) : DesktopCameraGrabber {
    override fun start() {
        startError?.let { throw it }
    }

    override fun grab(): Frame? {
        Thread.sleep(10)
        return frame
    }

    override fun stop() = Unit

    override fun release() = Unit
}

private class FakeDesktopVideoRecorder(
    private val startError: Throwable? = null,
    private val startDelayMs: Long = 0L
) : DesktopVideoRecorder {
    override val startupDescription: String = "fake-recorder"
    var recordCount: Int = 0
        private set

    override fun start() {
        if (startDelayMs > 0L) {
            Thread.sleep(startDelayMs)
        }
        startError?.let { throw it }
    }

    override fun record(frame: Frame) {
        recordCount += 1
    }

    override fun stop() = Unit

    override fun release() = Unit
}

private class FakeDesktopRemoteVideoDecoder(
    private val grabErrorAfterFeed: Throwable? = null,
    private val feedDelayMs: Long = 0L
) : DesktopRemoteVideoDecoder {
    val fedNals: MutableList<ByteArray> = Collections.synchronizedList(mutableListOf())

    var feedCount: Int = 0
        private set

    @Volatile
    var stopped: Boolean = false
        private set

    override fun start() = Unit

    override fun feedNal(nalData: ByteArray) {
        if (feedDelayMs > 0L) {
            Thread.sleep(feedDelayMs)
        }
        fedNals += nalData.copyOf()
        feedCount += 1
    }

    override fun grabImage(): Frame? {
        if (grabErrorAfterFeed != null && feedCount > 0) {
            throw grabErrorAfterFeed
        }
        Thread.sleep(10)
        return null
    }

    override fun stop() {
        stopped = true
    }

    override fun release() = Unit
}

private class OrderedDesktopVideoRtpSession(
    private val order: MutableList<String>
) : DesktopVideoRtpSession {
    override var listener: ((ByteArray, Long) -> Unit)? = null

    override fun start(remoteIp: String, remotePort: Int) {
        order += "rtp"
    }

    override fun stop() = Unit

    override fun sendNalUnit(
        nalData: ByteArray,
        presentationTimeUs: Long,
        isLastNalOfFrame: Boolean
    ) = Unit

    override fun diagnosticsSnapshot(): VideoRtpDiagnostics? = null

    fun triggerIncoming(nalData: ByteArray, timestampUs: Long) {
        listener?.invoke(nalData, timestampUs)
    }
}

private class OrderedDesktopRemoteVideoDecoder(
    private val order: MutableList<String>
) : DesktopRemoteVideoDecoder {
    override fun start() {
        order += "decoder"
    }

    override fun feedNal(nalData: ByteArray) = Unit

    override fun grabImage(): Frame? {
        Thread.sleep(10)
        return null
    }

    override fun stop() = Unit

    override fun release() = Unit
}
