package com.example.sip0.messaging.client.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

object ServerEndpointResolver {
    private const val DEFAULT_MESSAGE_PORT = 8081

    fun httpBaseUrl(host: String): HttpUrl {
        return "http://${normalizeHost(host)}:$DEFAULT_MESSAGE_PORT/".toHttpUrl()
    }

    fun defaultWebSocketUrl(host: String): String {
        return "ws://${normalizeHost(host)}:$DEFAULT_MESSAGE_PORT/ws"
    }

    private fun normalizeHost(host: String): String {
        return host.ifBlank { "10.29.92.2" }.trim()
    }
}
