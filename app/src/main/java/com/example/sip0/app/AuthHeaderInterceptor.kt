package com.example.sip0.app

import com.example.sip0.app.session.SessionStore
import okhttp3.Interceptor
import okhttp3.Response

class AuthHeaderInterceptor(
    private val sessionStore: SessionStore
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = sessionStore.cached.accessToken
        val request = chain.request().newBuilder()
        if (token.isNotBlank()) {
            request.header("Authorization", "Bearer $token")
        }
        return chain.proceed(request.build())
    }
}
