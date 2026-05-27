package com.example.sip0.core.sip

data class SdpInfo(
    val ip: String,
    val audioPort: Int,
    val codecs: List<CodecInfo>,
    val ptime: Int = 20,
    val direction: String = "sendrecv",
    // ── 视频字段 ──
    val videoPort: Int = 0,
    val videoCodecs: List<CodecInfo> = emptyList(),
    val videoFmtp: Map<Int, String> = emptyMap()
) {
    data class CodecInfo(val payloadType: Int, val name: String, val clockRate: Int)

    fun hasVideo(): Boolean = videoPort > 0 && videoCodecs.isNotEmpty()

    fun preferredCodec(): CodecInfo? =
        codecs.firstOrNull { it.payloadType == 0 || it.payloadType == 8 }

    fun preferredVideoCodec(): CodecInfo? =
        videoCodecs.firstOrNull { it.name.equals("H264", ignoreCase = true) }
}

object SdpBuilder {

    /**
     * 构造 SDP 正文。当 [videoPort] > 0 时会自动附加 m=video 行。
     */
    fun build(
        sessionId: String,
        localIp: String,
        audioPort: Int,
        codecs: List<SdpInfo.CodecInfo> = defaultCodecs(),
        videoPort: Int = 0,
        videoCodecs: List<SdpInfo.CodecInfo> = defaultVideoCodecs()
    ): String {
        val sb = StringBuilder()
        sb.append("v=0\r\n")
        sb.append("o=- $sessionId $sessionId IN IP4 $localIp\r\n")
        sb.append("s=sip0\r\n")
        sb.append("c=IN IP4 $localIp\r\n")
        sb.append("t=0 0\r\n")

        // ── 音频媒体行 ──
        val audioPts = codecs.joinToString(" ") { it.payloadType.toString() }
        sb.append("m=audio $audioPort RTP/AVP $audioPts\r\n")
        for (c in codecs) {
            sb.append("a=rtpmap:${c.payloadType} ${c.name}/${c.clockRate}\r\n")
        }
        sb.append("a=ptime:20\r\n")
        sb.append("a=sendrecv\r\n")

        // ── 视频媒体行 ──
        if (videoPort > 0 && videoCodecs.isNotEmpty()) {
            val videoPts = videoCodecs.joinToString(" ") { it.payloadType.toString() }
            sb.append("m=video $videoPort RTP/AVP $videoPts\r\n")
            for (vc in videoCodecs) {
                sb.append("a=rtpmap:${vc.payloadType} ${vc.name}/${vc.clockRate}\r\n")
                // H.264 的默认 fmtp
                if (vc.name.equals("H264", ignoreCase = true)) {
                    sb.append("a=fmtp:${vc.payloadType} profile-level-id=42e01f;packetization-mode=1\r\n")
                }
            }
            sb.append("a=sendrecv\r\n")
        }

        return sb.toString()
    }

    /**
     * 解析 SDP 正文，同时提取音频和视频媒体信息。
     */
    fun parse(sdp: String): SdpInfo? {
        var ip: String? = null
        var audioPort = 0
        val codecs = mutableListOf<SdpInfo.CodecInfo>()
        var ptime = 20
        var direction = "sendrecv"

        var videoPort = 0
        val videoCodecs = mutableListOf<SdpInfo.CodecInfo>()
        val videoFmtp = mutableMapOf<Int, String>()

        // 当前正在解析的媒体段类型
        var currentMedia: String? = null  // "audio" / "video" / null

        for (line in sdp.lines()) {
            val t = line.trim()
            when {
                t.startsWith("c=") -> {
                    // 会话级别 connection（仅在未设置时生效；媒体级别可覆盖）
                    if (ip == null) {
                        val parts = t.substring(2).split(" ")
                        if (parts.size >= 3) ip = parts[2]
                    }
                }

                t.startsWith("m=audio ") -> {
                    currentMedia = "audio"
                    val parts = t.split(" ")
                    if (parts.size >= 2) audioPort = parts[1].toIntOrNull() ?: 0
                }

                t.startsWith("m=video ") -> {
                    currentMedia = "video"
                    val parts = t.split(" ")
                    if (parts.size >= 2) videoPort = parts[1].toIntOrNull() ?: 0
                }

                t.startsWith("m=") -> {
                    // 其它媒体类型（如 application）— 跳过
                    currentMedia = null
                }

                t.startsWith("a=rtpmap:") -> {
                    val after = t.substring(9)
                    val sp = after.split(" ", limit = 2)
                    val pt = sp[0].toIntOrNull() ?: continue
                    if (sp.size >= 2) {
                        val nameRate = sp[1].split("/")
                        val codec = SdpInfo.CodecInfo(
                            pt, nameRate[0],
                            nameRate.getOrNull(1)?.toIntOrNull() ?: 8000
                        )
                        when (currentMedia) {
                            "audio" -> codecs.add(codec)
                            "video" -> videoCodecs.add(codec)
                        }
                    }
                }

                t.startsWith("a=fmtp:") -> {
                    val after = t.substring(7)
                    val sp = after.split(" ", limit = 2)
                    val pt = sp[0].toIntOrNull() ?: continue
                    val params = sp.getOrNull(1) ?: ""
                    if (currentMedia == "video") {
                        videoFmtp[pt] = params
                    }
                }

                t.startsWith("a=ptime:") -> {
                    ptime = t.substring(8).trim().toIntOrNull() ?: 20
                }

                t == "a=sendrecv" || t == "a=sendonly" || t == "a=recvonly" || t == "a=inactive" -> {
                    direction = t.substring(2)
                }
            }
        }

        if (ip == null || audioPort == 0) return null

        // 如果音频没有解析到 rtpmap，则根据 PT 号推断
        if (codecs.isEmpty()) {
            val mLine = sdp.lines().firstOrNull { it.trim().startsWith("m=audio ") }
            if (mLine != null) {
                val parts = mLine.trim().split(" ")
                for (i in 3 until parts.size) {
                    when (parts[i].toIntOrNull()) {
                        0 -> codecs.add(SdpInfo.CodecInfo(0, "PCMU", 8000))
                        8 -> codecs.add(SdpInfo.CodecInfo(8, "PCMA", 8000))
                    }
                }
            }
        }

        return SdpInfo(
            ip = ip,
            audioPort = audioPort,
            codecs = codecs,
            ptime = ptime,
            direction = direction,
            videoPort = videoPort,
            videoCodecs = videoCodecs,
            videoFmtp = videoFmtp
        )
    }

    fun defaultCodecs() = listOf(
        SdpInfo.CodecInfo(0, "PCMU", 8000),
        SdpInfo.CodecInfo(8, "PCMA", 8000)
    )

    fun defaultVideoCodecs() = listOf(
        SdpInfo.CodecInfo(96, "H264", 90000)
    )
}
