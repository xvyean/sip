package com.example.sip0.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class H264BootstrapNalCacheTest {

    @Test
    fun `captures parameter sets and idr for a decoder that attaches late`() {
        val cache = H264BootstrapNalCache()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val idr = nal(5, 0x11, 0x22)

        cache.observe(sps, timestampUs = 1_000L)
        cache.observe(pps, timestampUs = 2_000L)
        cache.observe(idr, timestampUs = 3_000L)

        assertSampleListEquals(
            listOf(
                H264BootstrapNalCache.Sample(sps, 1_000L),
                H264BootstrapNalCache.Sample(pps, 2_000L),
                H264BootstrapNalCache.Sample(idr, 3_000L)
            ),
            cache.snapshotForDecoder()
        )
    }

    @Test
    fun `does not replay slices without parameter sets`() {
        val cache = H264BootstrapNalCache()

        cache.observe(nal(1, 0x55, 0x66), timestampUs = 1_000L)
        cache.observe(nal(5, 0x11, 0x22), timestampUs = 2_000L)

        assertTrue(cache.snapshotForDecoder().isEmpty())
    }

    @Test
    fun `returns bootstrap sequence when idr completes cached parameter sets`() {
        val cache = H264BootstrapNalCache()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val idr = nal(5, 0x11, 0x22)

        assertTrue(cache.observeAndBuildBootstrap(sps, timestampUs = 1_000L).isEmpty())
        assertTrue(cache.observeAndBuildBootstrap(pps, timestampUs = 2_000L).isEmpty())

        assertSampleListEquals(
            listOf(
                H264BootstrapNalCache.Sample(sps, 1_000L),
                H264BootstrapNalCache.Sample(pps, 2_000L),
                H264BootstrapNalCache.Sample(idr, 3_000L)
            ),
            cache.observeAndBuildBootstrap(idr, timestampUs = 3_000L)
        )
    }

    @Test
    fun `uses the latest parameter sets and idr`() {
        val cache = H264BootstrapNalCache()
        val oldSps = nal(7, 0x42, 0x00, 0x1f)
        val oldPps = nal(8, 0xce, 0x06)
        val oldIdr = nal(5, 0x11, 0x22)
        val newSps = nal(7, 0x42, 0x00, 0x20)
        val newPps = nal(8, 0xcf, 0x07)
        val newIdr = nal(5, 0x33, 0x44)

        cache.observe(oldSps, timestampUs = 1_000L)
        cache.observe(oldPps, timestampUs = 2_000L)
        cache.observe(oldIdr, timestampUs = 3_000L)
        cache.observe(newSps, timestampUs = 4_000L)
        cache.observe(newPps, timestampUs = 5_000L)
        cache.observe(newIdr, timestampUs = 6_000L)

        assertSampleListEquals(
            listOf(
                H264BootstrapNalCache.Sample(newSps, 4_000L),
                H264BootstrapNalCache.Sample(newPps, 5_000L),
                H264BootstrapNalCache.Sample(newIdr, 6_000L)
            ),
            cache.snapshotForDecoder()
        )
    }

    private fun nal(type: Int, vararg payload: Int): ByteArray {
        return byteArrayOf(type.toByte()) + payload.map { it.toByte() }
    }

    private fun assertSampleListEquals(
        expected: List<H264BootstrapNalCache.Sample>,
        actual: List<H264BootstrapNalCache.Sample>
    ) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (expectedSample, actualSample) ->
            assertTrue(expectedSample.nalData.contentEquals(actualSample.nalData))
            assertEquals(expectedSample.timestampUs, actualSample.timestampUs)
        }
    }
}
