package com.example.sip0.media

internal object H264NalUnitExtractor {
    fun extract(data: ByteArray): List<ByteArray> {
        if (data.isEmpty()) return emptyList()

        val annexBUnits = extractAnnexB(data)
        if (annexBUnits.isNotEmpty()) return annexBUnits

        val avcConfigUnits = extractAvcDecoderConfigurationRecord(data)
        if (avcConfigUnits.isNotEmpty()) return avcConfigUnits

        val lengthPrefixedUnits = extractLengthPrefixed(data)
        if (lengthPrefixedUnits.isNotEmpty()) return lengthPrefixedUnits

        return if (isValidNalUnit(data)) {
            listOf(data.copyOf())
        } else {
            emptyList()
        }
    }

    private fun extractAnnexB(data: ByteArray): List<ByteArray> {
        val startCodes = findStartCodes(data)
        if (startCodes.isEmpty()) return emptyList()

        val result = mutableListOf<ByteArray>()
        for (index in startCodes.indices) {
            val start = startCodes[index].nalStart
            val end = if (index + 1 < startCodes.size) {
                startCodes[index + 1].start
            } else {
                data.size
            }
            if (end > start) {
                val nal = data.copyOfRange(start, end)
                if (isValidNalUnit(nal)) {
                    result += nal
                }
            }
        }
        return result
    }

    private fun findStartCodes(data: ByteArray): List<StartCode> {
        val result = mutableListOf<StartCode>()
        var index = 0
        while (index <= data.size - 3) {
            if (data[index] == 0.toByte() && data[index + 1] == 0.toByte()) {
                if (data[index + 2] == 1.toByte()) {
                    result += StartCode(start = index, nalStart = index + 3)
                    index += 3
                    continue
                }
                if (
                    index <= data.size - 4 &&
                    data[index + 2] == 0.toByte() &&
                    data[index + 3] == 1.toByte()
                ) {
                    result += StartCode(start = index, nalStart = index + 4)
                    index += 4
                    continue
                }
            }
            index += 1
        }
        return result
    }

    private fun extractLengthPrefixed(data: ByteArray): List<ByteArray> {
        val result = mutableListOf<ByteArray>()
        var offset = 0
        while (offset < data.size) {
            if (offset + 4 > data.size) return emptyList()

            val length = readUInt32(data, offset)
            offset += 4
            if (length <= 0 || offset + length > data.size) {
                return emptyList()
            }

            val nal = data.copyOfRange(offset, offset + length)
            if (!isValidNalUnit(nal)) {
                return emptyList()
            }
            result += nal
            offset += length
        }
        return result
    }

    private fun extractAvcDecoderConfigurationRecord(data: ByteArray): List<ByteArray> {
        if (data.size < 7 || data[0] != 1.toByte()) return emptyList()

        var offset = 5
        val spsCount = data[offset].toInt() and 0x1F
        offset += 1
        if (spsCount <= 0) return emptyList()

        val result = mutableListOf<ByteArray>()
        repeat(spsCount) {
            val nal = readAvcConfigNal(data, offset) ?: return emptyList()
            result += nal
            offset += 2 + nal.size
        }

        if (offset >= data.size) return emptyList()
        val ppsCount = data[offset].toInt() and 0xFF
        offset += 1
        repeat(ppsCount) {
            val nal = readAvcConfigNal(data, offset) ?: return emptyList()
            result += nal
            offset += 2 + nal.size
        }

        return if (offset == data.size && result.all(::isValidNalUnit)) {
            result
        } else {
            emptyList()
        }
    }

    private fun readAvcConfigNal(data: ByteArray, offset: Int): ByteArray? {
        if (offset + 2 > data.size) return null
        val length = ((data[offset].toInt() and 0xFF) shl 8) or
            (data[offset + 1].toInt() and 0xFF)
        if (length <= 0 || offset + 2 + length > data.size) return null
        return data.copyOfRange(offset + 2, offset + 2 + length)
    }

    private fun readUInt32(data: ByteArray, offset: Int): Int {
        val value = ((data[offset].toLong() and 0xFF) shl 24) or
            ((data[offset + 1].toLong() and 0xFF) shl 16) or
            ((data[offset + 2].toLong() and 0xFF) shl 8) or
            (data[offset + 3].toLong() and 0xFF)
        return if (value > Int.MAX_VALUE) -1 else value.toInt()
    }

    private fun isValidNalUnit(nal: ByteArray): Boolean {
        if (nal.isEmpty()) return false
        val type = nal[0].toInt() and 0x1F
        return type in 1..23
    }

    private data class StartCode(
        val start: Int,
        val nalStart: Int
    )
}
