package com.example.sip0.core.rtp

import java.util.ArrayDeque

class LowLatencyPcmMixer(
    private val frameSize: Int = RtpSession.FRAME_SIZE,
    private val maxQueuedFramesPerPeer: Int = 4
) {
    private val lock = Any()
    private val queuesByPeer = linkedMapOf<String, ArrayDeque<ShortArray>>()

    fun offer(peerId: String?, pcm: ShortArray) {
        val key = peerId ?: UNKNOWN_PEER_ID
        val frame = pcm.copyOf(frameSize)
        synchronized(lock) {
            val queue = queuesByPeer.getOrPut(key) { ArrayDeque() }
            while (queue.size >= maxQueuedFramesPerPeer) {
                queue.removeFirst()
            }
            queue.addLast(frame)
        }
    }

    fun takeMixedFrame(): ShortArray? {
        val frames = synchronized(lock) {
            val nextFrames = mutableListOf<ShortArray>()
            val iterator = queuesByPeer.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val frame = entry.value.pollFirst()
                if (frame != null) {
                    nextFrames += frame
                }
                if (entry.value.isEmpty()) {
                    iterator.remove()
                }
            }
            nextFrames
        }
        if (frames.isEmpty()) return null
        if (frames.size == 1) return frames.first()

        val mixed = ShortArray(frameSize)
        for (sampleIndex in 0 until frameSize) {
            var sum = 0
            frames.forEach { frame ->
                sum += frame[sampleIndex].toInt()
            }
            mixed[sampleIndex] = (sum / frames.size)
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return mixed
    }

    fun clear() {
        synchronized(lock) {
            queuesByPeer.clear()
        }
    }

    companion object {
        private const val UNKNOWN_PEER_ID = "unknown"
    }
}
