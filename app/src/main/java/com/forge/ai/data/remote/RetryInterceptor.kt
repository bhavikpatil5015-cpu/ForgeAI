package com.forge.ai.data.remote

import okhttp3.Interceptor
import okhttp3.Response

class RetryInterceptor(private val maxRetries: Int = 2, private val initialDelayMs: Long = 800L) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var attempt = 0
        while (true) {
            if (chain.call().isCanceled()) throw java.io.IOException("Request cancelled")
            val response = chain.proceed(chain.request())
            // 401/403/429 are returned immediately; never replay a dropped completion.
            if (response.code !in 500..599 || attempt >= maxRetries) return response
            response.close()
            val until = System.currentTimeMillis() + (initialDelayMs * (1L shl attempt)).coerceAtMost(8000)
            while (System.currentTimeMillis() < until) {
                if (chain.call().isCanceled()) throw java.io.IOException("Request cancelled")
                Thread.sleep(50)
            }
            attempt++
        }
    }
}
