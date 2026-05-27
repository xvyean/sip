package com.example.sip0.messaging.client.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

object ServerEndpointResolver {
    private const val DEFAULT_MESSAGE_PORT = 8081

    fun httpBaseUrl(host: String): HttpUrl {
        val normalized = normalizeHost(host)
        return if (normalized.contains(':')) {
            "http://$normalized/".toHttpUrl()
        } else {
            "http://$normalized:$DEFAULT_MESSAGE_PORT/".toHttpUrl()
        }
    }

    fun defaultWebSocketUrl(host: String): String {
        val http = httpBaseUrl(host)
        return "ws://${http.host}:${http.port}/ws"
    }

    private fun normalizeHost(host: String): String {
        val trimmed = host.trim()
        return trimmed.removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("ws://")
            .removePrefix("wss://")
            .trimEnd('/')
            .ifBlank { "127.0.0.1" }
    }
}
