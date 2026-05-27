package com.example.sip0.messaging.server

import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class LiveKitConfig(
    val url: String,
    val apiKey: String,
    val apiSecret: String,
    val enabled: Boolean = true
) {
    val isUsable: Boolean
        get() = enabled && url.isNotBlank() && apiKey.isNotBlank() && apiSecret.isNotBlank()
}

class LiveKitTokenService(
    private val config: LiveKitConfig,
    private val json: Json = Json
) {
    fun joinInfo(
        callId: String,
        participantIdentity: String,
        ttlSeconds: Long = 60L * 60L
    ): LiveKitJoinInfo {
        val roomName = roomNameFor(callId)
        val token = if (config.isUsable) {
            createJwt(roomName, participantIdentity, ttlSeconds)
        } else {
            null
        }
        return LiveKitJoinInfo(
            roomName = roomName,
            participantIdentity = participantIdentity,
            liveKitUrl = config.url,
            joinToken = token
        )
    }

    private fun createJwt(roomName: String, participantIdentity: String, ttlSeconds: Long): String {
        val nowSeconds = System.currentTimeMillis() / 1000L
        val header = buildJsonObject {
            put("alg", "HS256")
            put("typ", "JWT")
        }
        val payload = buildJsonObject {
            put("iss", config.apiKey)
            put("sub", participantIdentity)
            put("nbf", nowSeconds)
            put("exp", nowSeconds + ttlSeconds)
            put("video", buildJsonObject {
                put("room", roomName)
                put("roomJoin", true)
                put("canPublish", true)
                put("canSubscribe", true)
            })
        }
        val encodedHeader = base64Url(json.encodeToString(JsonObject.serializer(), header))
        val encodedPayload = base64Url(json.encodeToString(JsonObject.serializer(), payload))
        val signedContent = "$encodedHeader.$encodedPayload"
        val signature = hmacSha256(signedContent, config.apiSecret)
        return "$signedContent.${base64Url(signature)}"
    }

    private fun hmacSha256(content: String, secret: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(content.toByteArray(StandardCharsets.UTF_8))
    }

    private fun base64Url(value: String): String {
        return base64Url(value.toByteArray(StandardCharsets.UTF_8))
    }

    private fun base64Url(value: ByteArray): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value)
    }

    companion object {
        fun roomNameFor(callId: String): String = "group-call-$callId"
    }
}

data class LiveKitJoinInfo(
    val roomName: String,
    val participantIdentity: String,
    val liveKitUrl: String,
    val joinToken: String?
)
