package com.example.sip0.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class H264NalUnitExtractorTest {

    @Test
    fun `extracts annex b nal units without start codes`() {
        val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1f)
        val pps = byteArrayOf(0x68, 0xce.toByte(), 0x06, 0xe2.toByte())
        val idr = byteArrayOf(0x65, 0x11, 0x22, 0x33)
        val data = byteArrayOf(0, 0, 0, 1) + sps +
            byteArrayOf(0, 0, 1) + pps +
            byteArrayOf(0, 0, 0, 1) + idr

        val result = H264NalUnitExtractor.extract(data)

        assertEquals(3, result.size)
        assertArrayEquals(sps, result[0])
        assertArrayEquals(pps, result[1])
        assertArrayEquals(idr, result[2])
    }

    @Test
    fun `extracts four byte length prefixed avcc nal units`() {
        val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1f)
        val pps = byteArrayOf(0x68, 0xce.toByte(), 0x06, 0xe2.toByte())
        val data = lengthPrefixed(sps) + lengthPrefixed(pps)

        val result = H264NalUnitExtractor.extract(data)

        assertEquals(2, result.size)
        assertArrayEquals(sps, result[0])
        assertArrayEquals(pps, result[1])
    }

    @Test
    fun `extracts raw single nal unit when it has a valid header`() {
        val idr = byteArrayOf(0x65, 0x11, 0x22, 0x33)

        val result = H264NalUnitExtractor.extract(idr)

        assertEquals(1, result.size)
        assertArrayEquals(idr, result[0])
    }

    @Test
    fun `extracts sps and pps from avc decoder configuration record`() {
        val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1f)
        val pps = byteArrayOf(0x68, 0xce.toByte(), 0x06, 0xe2.toByte())
        val data = byteArrayOf(
            0x01,
            0x42,
            0x00,
            0x1f,
            0xff.toByte(),
            0xe1.toByte(),
            0x00,
            sps.size.toByte()
        ) + sps + byteArrayOf(
            0x01,
            0x00,
            pps.size.toByte()
        ) + pps

        val result = H264NalUnitExtractor.extract(data)

        assertEquals(2, result.size)
        assertArrayEquals(sps, result[0])
        assertArrayEquals(pps, result[1])
    }

    @Test
    fun `rejects unframed data without a valid nal header`() {
        val garbage = byteArrayOf(0, 1, 2, 3, 4)

        val result = H264NalUnitExtractor.extract(garbage)

        assertTrue(result.isEmpty())
    }

    @Test
    fun `rejects malformed avcc length prefix`() {
        val truncated = byteArrayOf(0, 0, 0, 8, 0x67, 0x42)

        val result = H264NalUnitExtractor.extract(truncated)

        assertTrue(result.isEmpty())
    }

    private fun lengthPrefixed(nal: ByteArray): ByteArray {
        val length = nal.size
        return byteArrayOf(
            (length ushr 24).toByte(),
            (length ushr 16).toByte(),
            (length ushr 8).toByte(),
            length.toByte()
        ) + nal
    }
}
