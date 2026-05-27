package com.example.sip0

import com.example.sip0.app.ServerEndpointResolver
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerEndpointResolverTest {
    @Test
    fun normalizesDefaultHttpAndWsEndpoints() {
        assertEquals(
            "http://10.0.0.8:8081/",
            ServerEndpointResolver.httpBaseUrl("10.0.0.8").toString()
        )
        assertEquals(
            "ws://10.0.0.8:8081/ws",
            ServerEndpointResolver.defaultWebSocketUrl("10.0.0.8")
        )
    }

    @Test
    fun keepsExplicitPort() {
        assertEquals(
            "http://10.0.0.8:9090/",
            ServerEndpointResolver.httpBaseUrl("10.0.0.8:9090").toString()
        )
    }

    @Test
    fun normalizesSchemePrefixes() {
        assertEquals(
            "http://10.0.0.8:8081/",
            ServerEndpointResolver.httpBaseUrl("http://10.0.0.8").toString()
        )
        assertEquals(
            "ws://10.0.0.8:8081/ws",
            ServerEndpointResolver.defaultWebSocketUrl("wss://10.0.0.8/")
        )
    }
}
