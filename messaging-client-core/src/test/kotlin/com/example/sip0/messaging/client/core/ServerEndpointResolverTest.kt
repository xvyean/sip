package com.example.sip0.messaging.client.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ServerEndpointResolverTest {

    @Test
    fun `http base url uses messaging port 8081`() {
        assertEquals(
            "http://192.168.1.8:8081/",
            ServerEndpointResolver.httpBaseUrl("192.168.1.8").toString()
        )
    }

    @Test
    fun `websocket url uses messaging port 8081`() {
        assertEquals(
            "ws://192.168.1.8:8081/ws",
            ServerEndpointResolver.defaultWebSocketUrl("192.168.1.8")
        )
    }

    @Test
    fun `blank host falls back to loopback`() {
        assertEquals(
            "http://127.0.0.1:8081/",
            ServerEndpointResolver.httpBaseUrl("").toString()
        )
        assertEquals(
            "ws://127.0.0.1:8081/ws",
            ServerEndpointResolver.defaultWebSocketUrl(" ")
        )
    }

    @Test
    fun `explicit port is preserved`() {
        assertEquals(
            "http://192.168.1.8:9090/",
            ServerEndpointResolver.httpBaseUrl("192.168.1.8:9090").toString()
        )
        assertEquals(
            "ws://192.168.1.8:9090/ws",
            ServerEndpointResolver.defaultWebSocketUrl("192.168.1.8:9090")
        )
    }

    @Test
    fun `scheme prefixes are normalized`() {
        assertEquals(
            "http://192.168.1.8:8081/",
            ServerEndpointResolver.httpBaseUrl("http://192.168.1.8").toString()
        )
        assertEquals(
            "ws://192.168.1.8:8081/ws",
            ServerEndpointResolver.defaultWebSocketUrl("wss://192.168.1.8/")
        )
    }
}
