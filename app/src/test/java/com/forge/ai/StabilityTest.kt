package com.forge.ai

import com.forge.ai.data.remote.KadoClient
import com.forge.ai.data.remote.KadoFailure
import com.forge.ai.domain.model.ChatSession
import com.forge.ai.domain.model.ForgeMode
import com.forge.ai.domain.model.InferenceMessage
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import com.forge.ai.platform.shareNetworkStatus
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class StabilityTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun networkCollectorsShareRegistrationUntilLastCancellation() = runTest {
        var registrations = 0
        val status = flow {
            registrations++
            try {
                emit(true)
                awaitCancellation()
            } finally {
                registrations--
            }
        }.shareNetworkStatus(backgroundScope)
        val first = backgroundScope.launch { status.collect {} }
        runCurrent()
        val second = backgroundScope.launch { status.collect {} }
        runCurrent()
        assertEquals(1, registrations)
        assertTrue(status.first())
        first.cancel()
        runCurrent()
        assertEquals(1, registrations)
        second.cancel()
        runCurrent()
        assertEquals(0, registrations)
    }

    @Test fun freshChatStartsEmptyInAssistantMode() {
        val fresh = ChatSession()
        assertNotEquals(ChatSession().id, fresh.id)
        assertEquals(ForgeMode.ASSISTANT, fresh.mode)
        assertEquals("idle", fresh.developmentState)
        assertTrue(fresh.messages.isEmpty() && fresh.experiences.isEmpty())
        assertNull(fresh.cloudOwner)
    }

    @Test fun streamRecoversAfterTimeoutAndCooldown() = runBlocking {
        val requests = java.util.concurrent.atomic.AtomicInteger()
        LocalHttpFixture {
            when (requests.incrementAndGet()) {
                1 -> {
                    Thread.sleep(350)
                    FixtureResponse("")
                }
                2 -> FixtureResponse("", status = 429, headers = mapOf("Retry-After" to "1"))
                else -> FixtureResponse(
                    """data: {"choices":[{"delta":{"content":"one"}}]}

data: {"choices":[{"delta":{"content":" two"}}]}

data: [DONE]

""", "text/event-stream")
            }
        }.use { server ->
            val http = OkHttpClient.Builder().retryOnConnectionFailure(false).addInterceptor { chain ->
                val local = chain.request().newBuilder().url("http://127.0.0.1:${server.port}/").build()
                val timed = if (requests.get() == 0) chain.withReadTimeout(150, TimeUnit.MILLISECONDS) else chain
                timed.proceed(local)
            }.build()
            val client = KadoClient({ "kado_eu_test" }, http)
            suspend fun stream() = client.streamChat(listOf(InferenceMessage("user", "hello")), 0.0).toList()
            assertTrue(runCatching { stream() }.exceptionOrNull() is SocketTimeoutException)
            val limit = runCatching { stream() }.exceptionOrNull() as KadoFailure
            assertEquals(429, limit.status)
            delay(limit.retryAfterMs + 50)
            val start = System.nanoTime()
            assertEquals(listOf("one", " two"), stream())
            println("Loopback stream completion ms = ${(System.nanoTime() - start) / 1_000_000.0}")
            assertEquals(3, requests.get())
        }
    }
}
