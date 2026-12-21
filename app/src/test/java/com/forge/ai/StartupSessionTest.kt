package com.forge.ai

import com.forge.ai.data.remote.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class StartupSessionTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun missingOrCorruptLocalDataDoesNotUnlockChat() {
        for (raw in listOf(null, "", "{", "{}", """{"user":null}""")) {
            assertNull(decodeSavedSession(json, raw))
        }
        assertEquals(StartupSession.Unauthenticated, sessionRoute(CloudAccess(), null, null))
    }

    @Test fun upgradeReadsSavedFormatAndStillRequiresVerification() {
        val old = """{"access_token":"fixture","refresh_token":"refresh","token_type":"bearer",
            "expires_in":3600,"expiresAt":"2026-01-01T00:00:00Z",
            "user":{"aud":"authenticated","id":"one"},"old_field":1}"""
        val id = decodeSavedSession(json, old)?.user?.id
        assertEquals("one", id)
        assertEquals(StartupSession.Checking, sessionRoute(CloudAccess(), id, null))
        val access = CloudAccess("one", true)
        assertEquals(StartupSession.Authenticated("one"), sessionRoute(access,id,null))
        assertFalse(sessionRoute(access,"other",null) is StartupSession.Authenticated)
        assertEquals(StartupSession.Unauthenticated, sessionRoute(access,id,id))
        assertEquals(StartupSession.Unauthenticated, sessionRoute(access,null,null))
    }

    @Test fun offlineAndTimeoutCannotUnlockOrRequireSignOut() = runTest {
        assertTrue(sessionRoute(CloudAccess(message="Offline"),"one",null) is StartupSession.RecoverableError)
        assertNull(restoreWithin(100) { delay(101); true })
        assertEquals(true,restoreWithin(100) { true })
    }

    @Test fun offlineGrantOpensOnlyMatchingLocalAccountAndNeverEnablesSync() {
        val offline = CloudAccess("one", message = "Offline", offlineVerified = true)
        assertEquals(StartupSession.Authenticated("one"), sessionRoute(offline, "one", null))
        assertFalse(offline.connected)
        assertFalse(sessionRoute(offline, "two", null) is StartupSession.Authenticated)
        assertFalse(sessionRoute(offline, "one", "one") is StartupSession.Authenticated)
        assertFalse(sessionRoute(offline, null, null) is StartupSession.Authenticated)
    }

    @Test fun rateLimitsAndOutagesNeverTriggerRefresh() = runTest {
        for (code in listOf(0, 429, 503)) {
            val result = verifySession(false, { fail("unexpected refresh") }, { ForgeCloudBackend.Result(code) })
            assertEquals(code, result.status)
        }
    }

    @Test fun validSessionDoesNotRefresh() = runTest {
        val result=verifySession(false,{fail("unexpected refresh")},{ForgeCloudBackend.Result(200)})
        assertEquals(200,result.status)
    }

    @Test fun expiredAndRejectedTokensRefreshAtMostOnce() = runTest {
        for (due in listOf(true,false)) {
            var count=0
            var checks=0
            val result=verifySession(due,{count++},{ checks++; ForgeCloudBackend.Result(401) })
            assertEquals(1,count)
            assertEquals(if(due) 1 else 2,checks)
            assertEquals(401,result.status)
        }
    }

    @Test fun onlyConfirmedRefreshFailuresInvalidateSession() {
        assertTrue(invalidRefresh(400,"refresh_token_not_found"))
        assertTrue(invalidRefresh(401,"invalid_grant"))
        assertFalse(invalidRefresh(401,"Unauthorized"))
        assertFalse(invalidRefresh(500,"session_expired"))
        assertFalse(invalidRefresh(429,null))
    }

    @Test fun diagnosticsKeepCauseChainWithoutMessages() {
        val trace=StartupTrace.describe(IllegalStateException("private email",
            IllegalArgumentException("private token",java.io.IOException("secret"))))
        assertTrue(trace.contains("IllegalStateException"))
        assertTrue(trace.contains("Caused by java.lang.IllegalArgumentException"))
        assertTrue(trace.contains("Caused by java.io.IOException"))
        assertFalse(trace.contains("private"))
        assertFalse(trace.contains("secret"))
    }

    @Test fun refreshedSessionIsVerifiedBeforeReturningToChat() = runTest {
        val events = mutableListOf<String>()
        val result = verifySession(true, { events += "refresh" }, {
            events += "verify"
            ForgeCloudBackend.Result(200)
        })
        assertEquals(listOf("refresh","verify"),events)
        assertEquals(200,result.status)
    }
}
