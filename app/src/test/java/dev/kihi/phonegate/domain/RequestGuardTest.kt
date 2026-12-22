package dev.kihi.phonegate.domain

import dev.kihi.phonegate.domain.RequestGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RequestGuardTest {
    private val token = "t".repeat(43)
    private val guard = RequestGuard(token)
    private val peer = "100.100.1.2"

    @Test fun `allows a tailnet caller with the right token`() {
        assertEquals(Verdict.ALLOWED, guard.check(peer, null, "Bearer $token"))
    }

    @Test fun `refuses missing and wrong tokens`() {
        listOf(null, "", token, "Bearer ", "Bearer ${token}x", "Bearer ${token.dropLast(1)}", "bearer $token").forEach {
            assertEquals("$it", Verdict.BAD_TOKEN, guard.check(peer, null, it))
        }
    }

    @Test fun `refuses callers outside the tailnet even with the right token`() {
        listOf("192.168.0.9", "127.0.0.1", "8.8.8.8", "::1", "localhost", "unknown", "", "100.100.1.2.evil.example").forEach {
            assertEquals(it, Verdict.NOT_TAILNET, guard.check(it, null, "Bearer $token"))
        }
    }

    @Test fun `refuses browser requests even with the right token`() {
        listOf("https://example.com", "null", "").forEach {
            assertEquals(it, Verdict.FROM_BROWSER, guard.check(peer, it, "Bearer $token"))
        }
    }

    @Test fun `will not run with a weak token`() {
        assertThrows(IllegalArgumentException::class.java) { RequestGuard("") }
        assertThrows(IllegalArgumentException::class.java) { RequestGuard("short") }
    }
}
