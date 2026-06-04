package com.example.sip0.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.bytedeco.javacv.Frame
import org.bytedeco.javacv.Java2DFrameConverter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.Collections

class DesktopGroupVideoEngineTest {

    @Test
    fun `desktop group local preview is throttled to avoid frame allocation bursts`() = runBlocking {
        val previewFrames = Collections.synchronizedList(mutableListOf<BufferedImage>())
        val engine = DesktopGroupVideoEngine(
            DesktopVideoEngineDependencies(
                cameraGrabberFactory = {
                    FakeGroupCameraGrabber(frame = testFrame(), grabDelayMs = 2L)
                },
                recorderFactory = { FakeGroupVideoRecorder() },
                remoteDecoderFactory = { FakeGroupRemoteVideoDecoder() }
            )
        )
        val job = collectLocalPreviews(engine, previewFrames)

        try {
            engine.start(localPort = 0, peers = emptyList())
            awaitPreview(previewFrames)
            previewFrames.clear()
            delay(220L)

            assertTrue(
                previewFrames.size in 1..4,
                "Expected throttled local preview updates, got ${previewFrames.size} frames"
            )
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `desktop group remote preview is throttled to avoid frame allocation bursts`() = runBlocking {
        val remoteFrames = Collections.synchronizedList(mutableListOf<BufferedImage>())
        val engine = DesktopGroupVideoEngine(
            DesktopVideoEngineDependencies(
                cameraGrabberFactory = {
                    FakeGroupCameraGrabber(frame = testFrame(), grabDelayMs = 10L)
                },
                recorderFactory = { FakeGroupVideoRecorder() },
                remoteDecoderFactory = {
                    FakeGroupRemoteVideoDecoder(frame = testFrame(), grabDelayMs = 2L)
                }
            )
        )
        val job = collectRemotePreviews(engine, "101", remoteFrames)

        try {
            engine.start(localPort = 0, peers = emptyList())
            engine.handleRemoteNalForTest("101", byteArrayOf(0x67, 0x42, 0x00, 0x1f))
            engine.handleRemoteNalForTest("101", byteArrayOf(0x68, 0xce.toByte(), 0x06))
            engine.handleRemoteNalForTest("101", byteArrayOf(0x65, 0x11, 0x22))
            awaitPreview(remoteFrames)
            remoteFrames.clear()
            delay(220L)

            assertTrue(
                remoteFrames.size in 2..8,
                "Expected smooth throttled remote preview updates, got ${remoteFrames.size} frames"
            )
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `desktop group remote preview keeps default throttle when one to one preview is unthrottled`() = runBlocking {
        val remoteFrames = Collections.synchronizedList(mutableListOf<BufferedImage>())
        val engine = DesktopGroupVideoEngine(
            DesktopVideoEngineDependencies(
                cameraGrabberFactory = {
                    FakeGroupCameraGrabber(frame = testFrame(), grabDelayMs = 10L)
                },
                recorderFactory = { FakeGroupVideoRecorder() },
                remoteDecoderFactory = {
                    FakeGroupRemoteVideoDecoder(frame = testFrame(), grabDelayMs = 2L)
                },
                remotePreviewFrameIntervalMs = 0L
            )
        )
        val job = collectRemotePreviews(engine, "101", remoteFrames)

        try {
            engine.start(localPort = 0, peers = emptyList())
            engine.handleRemoteNalForTest("101", byteArrayOf(0x67, 0x42, 0x00, 0x1f))
            engine.handleRemoteNalForTest("101", byteArrayOf(0x68, 0xce.toByte(), 0x06))
            engine.handleRemoteNalForTest("101", byteArrayOf(0x65, 0x11, 0x22))
            awaitPreview(remoteFrames)
            remoteFrames.clear()
            delay(220L)

            assertTrue(
                remoteFrames.size in 2..8,
                "Group remote preview should keep a throttle fallback; got ${remoteFrames.size} frames"
            )
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `desktop group remote preview uses remote frame throttle instead of local preview throttle`() = runBlocking {
        val remoteFrames = Collections.synchronizedList(mutableListOf<BufferedImage>())
        val engine = DesktopGroupVideoEngine(
            DesktopVideoEngineDependencies(
                cameraGrabberFactory = {
                    FakeGroupCameraGrabber(frame = testFrame(), grabDelayMs = 10L)
                },
                recorderFactory = { FakeGroupVideoRecorder() },
                remoteDecoderFactory = {
                    FakeGroupRemoteVideoDecoder(frame = testFrame(), grabDelayMs = 2L)
                },
                previewFrameIntervalMs = 1_000L,
                remotePreviewFrameIntervalMs = 25L
            )
        )
        val job = collectRemotePreviews(engine, "101", remoteFrames)

        try {
            engine.start(localPort = 0, peers = emptyList())
            engine.handleRemoteNalForTest("101", byteArrayOf(0x67, 0x42, 0x00, 0x1f))
            engine.handleRemoteNalForTest("101", byteArrayOf(0x68, 0xce.toByte(), 0x06))
            engine.handleRemoteNalForTest("101", byteArrayOf(0x65, 0x11, 0x22))
            awaitPreview(remoteFrames)
            remoteFrames.clear()
            delay(160L)

            assertTrue(
                remoteFrames.size >= 3,
                "Remote preview should keep using the faster remote throttle; got ${remoteFrames.size} frames"
            )
        } finally {
            engine.stop()
            job.cancel()
        }
    }

    @Test
    fun `desktop group remote queue preserves recovery bootstrap under backpressure`() = runBlocking {
        val decoder = FakeGroupRemoteVideoDecoder(feedDelayMs = 500L)
        val engine = DesktopGroupVideoEngine(
            DesktopVideoEngineDependencies(
                cameraGrabberFactory = {
                    FakeGroupCameraGrabber(frame = testFrame(), grabDelayMs = 10L)
                },
                recorderFactory = { FakeGroupVideoRecorder() },
                remoteDecoderFactory = { decoder },
                remoteNalQueueCapacity = 2
            )
        )

        try {
            engine.start(localPort = 0, peers = emptyList())

            val sps1 = byteArrayOf(0x67, 0x42, 0x00, 0x1f)
            val pps1 = byteArrayOf(0x68, 0xce.toByte(), 0x06)
            val idr1 = byteArrayOf(0x65, 0x11, 0x22)
            val sps2 = byteArrayOf(0x67, 0x42, 0x00, 0x20)
            val pps2 = byteArrayOf(0x68, 0xce.toByte(), 0x07)
            val idr2 = byteArrayOf(0x65, 0x33, 0x44)

            engine.handleRemoteNalForTest("101", sps1)
            engine.handleRemoteNalForTest("101", pps1)
            engine.handleRemoteNalForTest("101", idr1)
            decoder.awaitFirstFeed()

            repeat(6) { index ->
                engine.handleRemoteNalForTest("101", byteArrayOf(0x41, index.toByte(), 0x66))
            }

            engine.handleRemoteNalForTest("101", sps2)
            engine.handleRemoteNalForTest("101", pps2)
            engine.handleRemoteNalForTest("101", idr2)
            awaitNalListContainsInOrder(decoder.fedNals, listOf(sps2, pps2, idr2))

            assertNalListContainsInOrder(decoder.fedNals, listOf(sps2, pps2, idr2))
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `desktop group decoder is released exactly once after its worker thread stops`() = runBlocking {
        // Tearing a group call down (hang up / last peer leaves) must not free the native
        // decoder while its feed/decode threads are still using it, nor free it twice.
        // A double native release / use-after-free crashes the whole JVM with no Java trace.
        val decoder = TeardownTrackingDecoder()
        val engine = DesktopGroupVideoEngine(
            DesktopVideoEngineDependencies(
                cameraGrabberFactory = { FakeGroupCameraGrabber(frame = testFrame(), grabDelayMs = 10L) },
                recorderFactory = { FakeGroupVideoRecorder() },
                remoteDecoderFactory = { decoder }
            )
        )
        try {
            engine.start(localPort = 0, peers = emptyList())
            engine.handleRemoteNalForTest("101", byteArrayOf(0x67, 0x42, 0x00, 0x1f))
            decoder.awaitStarted()
        } finally {
            engine.stop()
        }

        assertEquals(1, decoder.releaseCount.get(), "decoder must be released exactly once, not double-freed")
        assertFalse(decoder.grabbedAfterRelease.get(), "grabImage must not run after the decoder was released")
    }

    private fun collectLocalPreviews(
        engine: DesktopGroupVideoEngine,
        previewFrames: MutableList<BufferedImage>
    ): Job {
        return kotlinx.coroutines.CoroutineScope(Dispatchers.Default).launch {
            engine.localPreview.collect { image ->
                if (image != null) {
                    previewFrames += image
                }
            }
        }
    }

    private fun collectRemotePreviews(
        engine: DesktopGroupVideoEngine,
        userId: String,
        previewFrames: MutableList<BufferedImage>
    ): Job {
        return kotlinx.coroutines.CoroutineScope(Dispatchers.Default).launch {
            engine.remotePreviews.collect { previews ->
                val image = previews[userId]
                if (image != null) {
                    previewFrames += image
                }
            }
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

    private suspend fun awaitPreview(previewFrames: List<BufferedImage>) {
        repeat(40) {
            if (previewFrames.isNotEmpty()) {
                return
            }
            delay(25L)
        }
        error("Timed out waiting for preview")
    }

    private suspend fun awaitNalListContainsInOrder(actual: List<ByteArray>, expected: List<ByteArray>) {
        repeat(80) {
            if (nalListContainsInOrder(actual, expected)) {
                return
            }
            delay(50L)
        }
    }

    private fun DesktopGroupVideoEngine.handleRemoteNalForTest(userId: String, nalData: ByteArray) {
        val method = javaClass.getDeclaredMethod(
            "handleRemoteNal",
            String::class.java,
            ByteArray::class.java
        )
        method.isAccessible = true
        method.invoke(this, userId, nalData)
    }

    private fun assertNalListContainsInOrder(actual: List<ByteArray>, expected: List<ByteArray>) {
        val snapshot = snapshotNalList(actual)
        assertTrue(
            nalListContainsInOrder(snapshot, expected),
            "Expected NALs ${expected.map { it.toList() }} in ${snapshot.map { it.toList() }}"
        )
    }

    // [actual] may be a Collections.synchronizedList that the decoder thread keeps appending to;
    // iterating it directly off-thread races into ConcurrentModificationException, so snapshot first.
    private fun snapshotNalList(actual: List<ByteArray>): List<ByteArray> =
        synchronized(actual) { ArrayList(actual) }

    private fun nalListContainsInOrder(actual: List<ByteArray>, expected: List<ByteArray>): Boolean {
        val snapshot = snapshotNalList(actual)
        var searchFrom = 0
        expected.forEach { expectedNal ->
            val foundAt = snapshot.subList(searchFrom, snapshot.size)
                .indexOfFirst { it.contentEquals(expectedNal) }
            if (foundAt < 0) {
                return false
            }
            searchFrom += foundAt + 1
        }
        return true
    }
}

private class FakeGroupCameraGrabber(
    private val frame: Frame,
    private val grabDelayMs: Long
) : DesktopCameraGrabber {
    override fun start() = Unit

    override fun grab(): Frame? {
        Thread.sleep(grabDelayMs)
        return frame
    }

    override fun stop() = Unit

    override fun release() = Unit
}

private class TeardownTrackingDecoder : DesktopRemoteVideoDecoder {
    val releaseCount = AtomicInteger(0)
    val grabbedAfterRelease = AtomicBoolean(false)
    private val startedLatch = CountDownLatch(1)

    @Volatile
    private var released = false

    override fun start() {
        startedLatch.countDown()
    }

    override fun feedNal(nalData: ByteArray) = Unit

    override fun grabImage(): Frame? {
        if (released) grabbedAfterRelease.set(true)
        Thread.sleep(5)
        return null
    }

    override fun stop() = Unit

    override fun release() {
        released = true
        releaseCount.incrementAndGet()
    }

    fun awaitStarted() {
        assertTrue(startedLatch.await(2, TimeUnit.SECONDS), "Timed out waiting for decoder start")
    }
}

private class FakeGroupVideoRecorder : DesktopVideoRecorder {
    override val startupDescription: String = "fake-group-recorder"

    override fun start() = Unit

    override fun record(frame: Frame) = Unit

    override fun stop() = Unit

    override fun release() = Unit
}

private class FakeGroupRemoteVideoDecoder(
    private val frame: Frame? = null,
    private val grabDelayMs: Long = 0L
) : DesktopRemoteVideoDecoder {
    constructor(
        frame: Frame? = null,
        grabDelayMs: Long = 0L,
        feedDelayMs: Long
    ) : this(frame, grabDelayMs) {
        this.feedDelayMs = feedDelayMs
    }

    @Volatile
    private var feedCount: Int = 0
    private var feedDelayMs: Long = 0L
    private val firstFeedLatch = CountDownLatch(1)
    val fedNals: MutableList<ByteArray> = Collections.synchronizedList(mutableListOf())

    override fun start() = Unit

    override fun feedNal(nalData: ByteArray) {
        fedNals += nalData.copyOf()
        feedCount += 1
        firstFeedLatch.countDown()
        if (feedDelayMs > 0L) {
            Thread.sleep(feedDelayMs)
        }
    }

    override fun grabImage(): Frame? {
        if (grabDelayMs > 0L) {
            Thread.sleep(grabDelayMs)
        }
        return if (feedCount > 0) frame else null
    }

    override fun stop() = Unit

    override fun release() = Unit

    fun awaitFirstFeed() {
        assertTrue(firstFeedLatch.await(2, TimeUnit.SECONDS), "Timed out waiting for first decoder feed")
    }
}
