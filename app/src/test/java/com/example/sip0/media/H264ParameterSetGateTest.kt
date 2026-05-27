package com.example.sip0.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class H264ParameterSetGateTest {

    @Test
    fun `drops non idr slices until first idr is available`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val nonIdr = nal(1, 0x55, 0x66)

        assertTrue(gate.accept(sps).isEmpty())
        assertTrue(gate.accept(pps).isEmpty())
        assertTrue(gate.accept(nonIdr).isEmpty())
    }

    @Test
    fun `emits cached parameter sets before first idr`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val idr = nal(5, 0x11, 0x22)

        gate.accept(sps)
        gate.accept(pps)

        assertNalListEquals(listOf(sps, pps, idr), gate.accept(idr))
    }

    @Test
    fun `passes non idr slices after first idr`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val idr = nal(5, 0x11, 0x22)
        val nonIdr = nal(1, 0x55, 0x66)

        gate.accept(sps)
        gate.accept(pps)
        gate.accept(idr)

        assertNalListEquals(listOf(nonIdr), gate.accept(nonIdr))
    }

    @Test
    fun `waits for a new idr after parameter sets change`() {
        val gate = H264ParameterSetGate()
        val sps1 = nal(7, 0x42, 0x00, 0x1f)
        val pps1 = nal(8, 0xce, 0x06)
        val sps2 = nal(7, 0x42, 0x00, 0x20)
        val pps2 = nal(8, 0xcf, 0x07)
        val idr1 = nal(5, 0x11, 0x22)
        val idr2 = nal(5, 0x33, 0x44)
        val nonIdr = nal(1, 0x55, 0x66)

        gate.accept(sps1)
        gate.accept(pps1)
        gate.accept(idr1)
        gate.accept(sps2)
        gate.accept(pps2)

        assertTrue(gate.accept(nonIdr).isEmpty())
        assertNalListEquals(listOf(sps2, pps2, idr2), gate.accept(idr2))
    }

    @Test
    fun `waits for a new idr after decoder recovery reset`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val idr1 = nal(5, 0x11, 0x22)
        val idr2 = nal(5, 0x33, 0x44)
        val nonIdr = nal(1, 0x55, 0x66)

        gate.accept(sps)
        gate.accept(pps)
        gate.accept(idr1)
        gate.resetAfterDecoderFailure()

        assertTrue(gate.accept(nonIdr).isEmpty())
        assertNalListEquals(listOf(sps, pps, idr2), gate.accept(idr2))
    }

    @Test
    fun `clear removes cached parameter sets between decoder lifetimes`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val idr = nal(5, 0x11, 0x22)

        gate.accept(sps)
        gate.accept(pps)
        gate.clear()

        assertTrue(gate.accept(idr).isEmpty())
    }

    private fun nal(type: Int, vararg payload: Int): ByteArray {
        return byteArrayOf(type.toByte()) + payload.map { it.toByte() }
    }

    private fun assertNalListEquals(expected: List<ByteArray>, actual: List<ByteArray>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (expectedNal, actualNal) ->
            assertTrue(expectedNal.contentEquals(actualNal))
        }
    }
}
