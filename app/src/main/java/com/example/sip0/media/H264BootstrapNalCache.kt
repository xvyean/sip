package com.example.sip0.media

internal class H264BootstrapNalCache {
    data class Sample(
        val nalData: ByteArray,
        val timestampUs: Long
    )

    private var sps: Sample? = null
    private var pps: Sample? = null
    private var idr: Sample? = null

    fun observe(nalData: ByteArray, timestampUs: Long) {
        observeAndBuildBootstrap(nalData, timestampUs)
    }

    fun observeAndBuildBootstrap(nalData: ByteArray, timestampUs: Long): List<Sample> {
        if (nalData.isEmpty()) return emptyList()
        val sample = Sample(nalData.copyOf(), timestampUs)
        when (H264ParameterSetGate.nalType(nalData)) {
            H264ParameterSetGate.NAL_TYPE_SPS -> {
                sps = sample
                idr = null
                return emptyList()
            }

            H264ParameterSetGate.NAL_TYPE_PPS -> {
                pps = sample
                idr = null
                return emptyList()
            }

            H264ParameterSetGate.NAL_TYPE_IDR -> {
                idr = sample
                return snapshotForDecoder()
            }
        }
        return emptyList()
    }

    fun snapshotForDecoder(): List<Sample> {
        val cachedSps = sps ?: return emptyList()
        val cachedPps = pps ?: return emptyList()
        val cachedIdr = idr ?: return emptyList()
        return listOf(
            cachedSps.copy(nalData = cachedSps.nalData.copyOf()),
            cachedPps.copy(nalData = cachedPps.nalData.copyOf()),
            cachedIdr.copy(nalData = cachedIdr.nalData.copyOf())
        )
    }

    fun clear() {
        sps = null
        pps = null
        idr = null
    }
}
