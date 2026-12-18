package com.forge.ai.data.remote

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

class RetryInterceptor(
    private val maxRetries: Int = 3,
    private val initialDelayMs: Long = 800L
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var attempt = 0
        var delayMs = initialDelayMs
        var lastException: IOException? = null

        while (true) {
            try {
                val response = chain.proceed(request)
                val shouldRetry = response.code == 429 || response.code >= 500
                if (!shouldRetry || attempt >= maxRetries) {
                    return response
                }
                val retryAfterSec = response.header("Retry-After")?.toLongOrNull()
                response.close()
                val sleepMs = if (retryAfterSec != null && retryAfterSec in 1..15) {
                    retryAfterSec * 1000L
                } else {
                    delayMs
                }
                Thread.sleep(sleepMs)
            } catch (e: IOException) {
                lastException = e
                if (attempt >= maxRetries) throw e
                Thread.sleep(delayMs)
            }
            attempt++
            delayMs *= 2
        }
    }
}
