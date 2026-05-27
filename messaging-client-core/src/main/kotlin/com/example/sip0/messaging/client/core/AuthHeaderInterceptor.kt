package com.example.sip0.messaging.client.core

import okhttp3.Interceptor
import okhttp3.Response

class AuthHeaderInterceptor(
    private val sessionStore: SessionStorePort
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val requestBuilder = chain.request().newBuilder()
        val token = sessionStore.cached.accessToken
        if (token.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer $token")
        }
        return chain.proceed(requestBuilder.build())
    }
}
