package com.example.sip0.app

import com.example.sip0.app.session.SessionStore
import okhttp3.Interceptor
import okhttp3.Response

class DynamicBaseUrlInterceptor(
    private val sessionStore: SessionStore
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != "127.0.0.1") {
            return chain.proceed(request)
        }
        val currentHost = sessionStore.cached.serverHost
        val baseUrl = ServerEndpointResolver.httpBaseUrl(currentHost)
        val newUrl = request.url.newBuilder()
            .scheme(baseUrl.scheme)
            .host(baseUrl.host)
            .port(baseUrl.port)
            .build()
        return chain.proceed(request.newBuilder().url(newUrl).build())
    }
}
