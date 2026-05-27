package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class H264ParameterSetGateTest {

    @Test
    fun `drops idr until both sps and pps are known`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val idr = nal(5, 0x11, 0x22)

        assertTrue(gate.accept(sps).isEmpty())
        assertTrue(gate.accept(idr).isEmpty())
    }

    @Test
    fun `emits cached parameter sets before first idr`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val idr = nal(5, 0x11, 0x22)

        assertTrue(gate.accept(sps).isEmpty())
        assertTrue(gate.accept(pps).isEmpty())
        assertNalListEquals(listOf(sps, pps, idr), gate.accept(idr))
    }

    @Test
    fun `emits cached parameter sets before later idr frames`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val idr1 = nal(5, 0x11, 0x22)
        val idr2 = nal(5, 0x33, 0x44)

        gate.accept(sps)
        gate.accept(pps)
        gate.accept(idr1)

        assertNalListEquals(listOf(sps, pps, idr2), gate.accept(idr2))
    }

    @Test
    fun `drops non idr slices before parameter sets are known`() {
        val gate = H264ParameterSetGate()

        assertTrue(gate.accept(nal(1, 0x55, 0x66)).isEmpty())
    }

    @Test
    fun `drops non idr slices until first idr is known`() {
        val gate = H264ParameterSetGate()
        val sps = nal(7, 0x42, 0x00, 0x1f)
        val pps = nal(8, 0xce, 0x06)
        val nonIdr = nal(1, 0x55, 0x66)

        gate.accept(sps)
        gate.accept(pps)

        assertTrue(gate.accept(nonIdr).isEmpty())
    }

    @Test
    fun `passes non idr slices after first idr is known`() {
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
        val nonIdr = nal(1, 0x55, 0x66)
        val idr2 = nal(5, 0x33, 0x44)

        gate.accept(sps)
        gate.accept(pps)
        gate.accept(idr1)
        gate.resetAfterDecoderFailure()

        assertTrue(gate.accept(nonIdr).isEmpty())
        assertNalListEquals(listOf(sps, pps, idr2), gate.accept(idr2))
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
