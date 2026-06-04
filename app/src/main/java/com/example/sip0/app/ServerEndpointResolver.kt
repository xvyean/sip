package com.example.sip0.app

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

object ServerEndpointResolver {
    private const val DEFAULT_HTTP_PORT = 8081

    fun normalizeServerHost(serverHost: String): String {
        val trimmed = serverHost.trim()
        return trimmed.removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("ws://")
            .removePrefix("wss://")
            .trimEnd('/')
    }

    fun httpBaseUrl(serverHost: String): HttpUrl {
        val normalized = normalizeServerHost(serverHost)
        if (normalized.isBlank()) {
            return "http://10.129.46.75:$DEFAULT_HTTP_PORT/".toHttpUrl()
        }
        return if (normalized.contains(':')) {
            "http://$normalized/".toHttpUrl()
        } else {
            "http://$normalized:$DEFAULT_HTTP_PORT/".toHttpUrl()
        }
    }

    fun defaultWebSocketUrl(serverHost: String): String {
        val http = httpBaseUrl(serverHost)
        val prefix = if (http.isHttps) "wss://" else "ws://"
        return buildString {
            append(prefix)
            append(http.host)
            append(":")
            append(http.port)
            append("/ws")
        }
    }
}
