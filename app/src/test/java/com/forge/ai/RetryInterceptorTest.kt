package com.forge.ai

import com.forge.ai.data.remote.RetryInterceptor
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

class RetryInterceptorTest {

    @Test
    fun `retries on 429 and succeeds on third attempt`() {
        val interceptor = RetryInterceptor(maxRetries = 3, initialDelayMs = 1L)
        var calls = 0

        val fakeChain = object : Interceptor.Chain {
            private val req = Request.Builder().url("https://example.com").build()
            override fun request(): Request = req
            override fun proceed(request: Request): Response {
                calls++
                val code = if (calls < 3) 429 else 200
                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Rate Limited")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            override fun connection(): Connection? = null
            override fun call(): Call = throw UnsupportedOperationException()
            override fun connectTimeoutMillis(): Int = 1000
            override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
            override fun readTimeoutMillis(): Int = 1000
            override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
            override fun writeTimeoutMillis(): Int = 1000
            override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
        }

        val response = interceptor.intercept(fakeChain)
        assertEquals(200, response.code)
        assertEquals(3, calls)
    }
}
