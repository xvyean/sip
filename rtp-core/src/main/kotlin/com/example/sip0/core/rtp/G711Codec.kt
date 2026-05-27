package com.example.sip0.core.rtp

/**
 * G.711 codec — PCMU (μ-law, payload type 0) and PCMA (A-law, payload type 8).
 * Converts between 16-bit linear PCM and 8-bit compressed samples.
 */
object G711Codec {

    // ── PCMU (μ-law) ────────────────────────────────────

    private const val MULAW_BIAS = 0x84
    private const val MULAW_MAX = 0x7FFF

    fun linearToMulaw(sample: Short): Byte {
        var pcm = sample.toInt()
        val sign = (pcm shr 8) and 0x80
        if (sign != 0) pcm = -pcm
        if (pcm > MULAW_MAX) pcm = MULAW_MAX
        pcm += MULAW_BIAS

        var exponent = 7
        var mask = 0x4000
        while (exponent > 0 && (pcm and mask) == 0) {
            exponent--
            mask = mask shr 1
        }
        val mantissa = (pcm shr (exponent + 3)) and 0x0F
        val mulawByte = (sign or (exponent shl 4) or mantissa).inv() and 0xFF
        return mulawByte.toByte()
    }

    fun mulawToLinear(mulaw: Byte): Short {
        val mu = (mulaw.toInt() and 0xFF).inv() and 0xFF
        val sign = mu and 0x80
        val exponent = (mu shr 4) and 0x07
        val mantissa = mu and 0x0F
        var sample = ((mantissa shl 1) + 33) shl (exponent + 2)
        sample -= MULAW_BIAS
        return if (sign == 0) sample.toShort() else (-sample).toShort()
    }

    // ── PCMA (A-law) ────────────────────────────────────

    fun linearToAlaw(sample: Short): Byte {
        var pcm = sample.toInt()
        val sign: Int
        if (pcm >= 0) {
            sign = 0xD5
        } else {
            sign = 0x55
            pcm = -pcm
        }
        if (pcm > 0x7FFF) pcm = 0x7FFF

        val alawByte: Int
        if (pcm >= 256) {
            var exponent = 7
            var mask = 0x4000
            while (exponent > 1 && (pcm and mask) == 0) {
                exponent--
                mask = mask shr 1
            }
            val mantissa = (pcm shr (exponent + 3)) and 0x0F
            alawByte = (exponent shl 4) or mantissa
        } else {
            alawByte = pcm shr 4
        }
        return (alawByte xor sign).toByte()
    }

    fun alawToLinear(alaw: Byte): Short {
        val a = (alaw.toInt() and 0xFF) xor 0xD5
        val sign = a and 0x80
        val exponent = (a shr 4) and 0x07
        val mantissa = a and 0x0F
        var sample = if (exponent > 0) {
            ((mantissa shl 1) or 0x21) shl (exponent + 2)
        } else {
            (mantissa shl 4) + 8
        }
        if (sign != 0) sample = -sample
        return sample.toShort()
    }

    // ── Bulk encode/decode ──────────────────────────────

    fun encodeMulaw(pcm: ShortArray, offset: Int = 0, count: Int = pcm.size): ByteArray {
        val out = ByteArray(count)
        for (i in 0 until count) {
            out[i] = linearToMulaw(pcm[offset + i])
        }
        return out
    }

    fun decodeMulaw(data: ByteArray, offset: Int = 0, count: Int = data.size): ShortArray {
        val out = ShortArray(count)
        for (i in 0 until count) {
            out[i] = mulawToLinear(data[offset + i])
        }
        return out
    }

    fun encodeAlaw(pcm: ShortArray, offset: Int = 0, count: Int = pcm.size): ByteArray {
        val out = ByteArray(count)
        for (i in 0 until count) {
            out[i] = linearToAlaw(pcm[offset + i])
        }
        return out
    }

    fun decodeAlaw(data: ByteArray, offset: Int = 0, count: Int = data.size): ShortArray {
        val out = ShortArray(count)
        for (i in 0 until count) {
            out[i] = alawToLinear(data[offset + i])
        }
        return out
    }

    fun encode(payloadType: Int, pcm: ShortArray, offset: Int = 0, count: Int = pcm.size): ByteArray =
        if (payloadType == 8) encodeAlaw(pcm, offset, count) else encodeMulaw(pcm, offset, count)

    fun decode(payloadType: Int, data: ByteArray, offset: Int = 0, count: Int = data.size): ShortArray =
        if (payloadType == 8) decodeAlaw(data, offset, count) else decodeMulaw(data, offset, count)
}
