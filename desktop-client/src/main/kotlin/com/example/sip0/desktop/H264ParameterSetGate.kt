package com.example.sip0.desktop

internal class H264ParameterSetGate {
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var firstIdrAccepted = false

    fun accept(nalData: ByteArray): List<ByteArray> {
        if (nalData.isEmpty()) return emptyList()

        val copy = nalData.copyOf()
        return when (nalType(copy)) {
            NAL_TYPE_SPS -> {
                sps = copy
                firstIdrAccepted = false
                emptyList()
            }

            NAL_TYPE_PPS -> {
                pps = copy
                firstIdrAccepted = false
                emptyList()
            }

            NAL_TYPE_IDR -> {
                val cachedSps = sps
                val cachedPps = pps
                if (cachedSps == null || cachedPps == null) {
                    emptyList()
                } else {
                    firstIdrAccepted = true
                    listOf(cachedSps.copyOf(), cachedPps.copyOf(), copy)
                }
            }

            in NAL_TYPE_NON_IDR..NAL_TYPE_IDR -> {
                if (firstIdrAccepted) {
                    listOf(copy)
                } else {
                    emptyList()
                }
            }

            else -> {
                if (firstIdrAccepted) {
                    listOf(copy)
                } else {
                    emptyList()
                }
            }
        }
    }

    fun resetAfterDecoderFailure() {
        firstIdrAccepted = false
    }

    companion object {
        const val NAL_TYPE_NON_IDR = 1
        const val NAL_TYPE_IDR = 5
        const val NAL_TYPE_SPS = 7
        const val NAL_TYPE_PPS = 8

        fun nalType(nalData: ByteArray): Int {
            if (nalData.isEmpty()) return 0
            return nalData[0].toInt() and 0x1F
        }
    }
}
