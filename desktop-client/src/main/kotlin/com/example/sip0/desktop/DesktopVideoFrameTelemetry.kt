package com.example.sip0.desktop

import java.awt.image.BufferedImage
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal data class DesktopVideoFrameTelemetrySnapshot(
    val name: String,
    val publishedFrames: Long,
    val panelUpdates: Long,
    val paintedFrames: Long,
    val lastPublishToUpdateMs: Double,
    val lastUpdateToPaintMs: Double,
    val lastPublishToPaintMs: Double
) {
    fun toLogLine(): String {
        return "Desktop video UI telemetry " +
            "ui=$name, " +
            "published=$publishedFrames, " +
            "panelUpdates=$panelUpdates, " +
            "painted=$paintedFrames, " +
            "publishToUpdateMs=${lastPublishToUpdateMs.toMillisString()}, " +
            "updateToPaintMs=${lastUpdateToPaintMs.toMillisString()}, " +
            "publishToPaintMs=${lastPublishToPaintMs.toMillisString()}"
    }

    private fun Double.toMillisString(): String {
        return "%.3f".format(this)
    }
}

internal class DesktopVideoFrameTelemetry(
    private val name: String
) {
    private data class FrameTimes(
        val publishedNanos: Long,
        var panelUpdatedNanos: Long = 0L,
        var paintedNanos: Long = 0L
    )

    private val frameTimes = Collections.synchronizedMap(WeakHashMap<BufferedImage, FrameTimes>())
    private val publishedCount = AtomicLong(0L)
    private val updateCount = AtomicLong(0L)
    private val paintCount = AtomicLong(0L)
    private val lastPublishToUpdateNanos = AtomicLong(0L)
    private val lastUpdateToPaintNanos = AtomicLong(0L)
    private val lastPublishToPaintNanos = AtomicLong(0L)
    private val lastLogNanos = AtomicLong(0L)

    fun markPublished(image: BufferedImage?, nowNanos: Long = System.nanoTime()) {
        if (image == null) return
        frameTimes[image] = FrameTimes(publishedNanos = nowNanos)
        publishedCount.incrementAndGet()
    }

    fun markPanelUpdated(image: BufferedImage?, nowNanos: Long = System.nanoTime()) {
        if (image == null) return
        val times = frameTimes[image] ?: return
        times.panelUpdatedNanos = nowNanos
        updateCount.incrementAndGet()
        lastPublishToUpdateNanos.set(nowNanos - times.publishedNanos)
    }

    fun markPainted(image: BufferedImage?, nowNanos: Long = System.nanoTime()) {
        if (image == null) return
        val times = frameTimes[image] ?: return
        times.paintedNanos = nowNanos
        paintCount.incrementAndGet()
        lastPublishToPaintNanos.set(nowNanos - times.publishedNanos)
        if (times.panelUpdatedNanos > 0L) {
            lastUpdateToPaintNanos.set(nowNanos - times.panelUpdatedNanos)
        }
    }

    fun logIfDue(nowNanos: Long = System.nanoTime(), intervalMs: Long = 2_000L) {
        val intervalNanos = TimeUnit.MILLISECONDS.toNanos(intervalMs)
        while (true) {
            val previous = lastLogNanos.get()
            if (previous != 0L && nowNanos - previous < intervalNanos) return
            if (lastLogNanos.compareAndSet(previous, nowNanos)) {
                println(snapshot().toLogLine())
                return
            }
        }
    }

    fun snapshot(): DesktopVideoFrameTelemetrySnapshot {
        return DesktopVideoFrameTelemetrySnapshot(
            name = name,
            publishedFrames = publishedCount.get(),
            panelUpdates = updateCount.get(),
            paintedFrames = paintCount.get(),
            lastPublishToUpdateMs = lastPublishToUpdateNanos.get().toMillis(),
            lastUpdateToPaintMs = lastUpdateToPaintNanos.get().toMillis(),
            lastPublishToPaintMs = lastPublishToPaintNanos.get().toMillis()
        )
    }

    private fun Long.toMillis(): Double {
        return this / 1_000_000.0
    }
}

internal object DesktopVideoTelemetryRegistry {
    val callRemote = DesktopVideoFrameTelemetry("call-remote")
    val groupRemote = DesktopVideoFrameTelemetry("group-remote")
}
