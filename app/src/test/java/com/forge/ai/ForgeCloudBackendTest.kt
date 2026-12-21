package com.forge.ai

import com.forge.ai.data.remote.ForgeCloudBackend
import com.forge.ai.data.remote.VerifiedAccount
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ForgeCloudBackendTest {
    @Test fun sendsBearerOnlyToAuthenticatedEndpoint() = runBlocking {
        val requests = LinkedBlockingQueue<FixtureRequest>()
        LocalHttpFixture { request ->
            requests.add(request)
            FixtureResponse("{}")
        }.use { server ->
            val backend = ForgeCloudBackend("http://127.0.0.1:${server.port}")
            assertEquals(200, backend.health().status)
            assertEquals(200, backend.verify("test-supabase-token").status)
        }
        val health = requests.remove()
        val me = requests.remove()
        assertEquals("/health", health.path)
        assertNull(health.headers["authorization"])
        assertEquals("/api/me", me.path)
        assertEquals("Bearer test-supabase-token", me.headers["authorization"])
        assertEquals("", me.body)
    }

    @Test fun distinguishesServerRejectionRateLimitAndNetworkFailure() = runBlocking {
        val status = AtomicInteger(401)
        val backend = LocalHttpFixture { request ->
            if (request.path == "/redirected") FixtureResponse("{}")
            else FixtureResponse("{}", status = status.get(),
                headers = mapOf("Retry-After" to "45", "Location" to "/redirected"))
        }.use { server ->
            ForgeCloudBackend("http://127.0.0.1:${server.port}").also { backend ->
                assertEquals(401, backend.verify("test-token").status)
                status.set(429)
                assertEquals(ForgeCloudBackend.Result(429, 45_000), backend.verify("test-token"))
                status.set(503)
                assertEquals(503, backend.verify("test-token").status)
                status.set(302)
                assertEquals(302, backend.verify("test-token").status)
            }
        }
        assertEquals(0, backend.verify("test-token").status)
    }

    @Test fun offlineGrantIsBoundToItsOwnerAndExpires() {
        val verified = VerifiedAccount("owner", 1000)
        val cutoff = 1000 + VerifiedAccount.OFFLINE_WINDOW
        assertTrue(verified.allows("owner", cutoff - 1))
        assertFalse(verified.allows("owner", cutoff))
        assertFalse(verified.allows("owner", 999))
        assertFalse(verified.allows("other-owner", 1000))
    }
}
