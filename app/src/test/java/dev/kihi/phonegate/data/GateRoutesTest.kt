package dev.kihi.phonegate.data

import dev.kihi.phonegate.data.net.gateModule
import dev.kihi.phonegate.domain.RequestGuard
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.testing.testApplication
import org.junit.Assert.assertEquals
import org.junit.Test

class GateRoutesTest {
    private val token = "t".repeat(43)

    private fun server(peer: String, test: suspend io.ktor.server.testing.ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { gateModule(RequestGuard(token), peerOf = { peer }) }
            test()
        }

    @Test fun `answers a tailnet caller with the token`() = server("100.100.1.2") {
        val response = client.get("/health") { header(HttpHeaders.Authorization, "Bearer $token") }
        assertEquals(200, response.status.value)
        assertEquals("""{"status":"ok"}""", response.bodyAsText())
    }

    @Test fun `every path needs the token, even ones that do not exist`() = server("100.100.1.2") {
        assertEquals(401, client.get("/health").status.value)
        assertEquals(401, client.get("/nope").status.value)
        assertEquals(401, client.post("/mcp").status.value)
        assertEquals("", client.get("/health").bodyAsText())
    }

    @Test fun `refuses callers that are not on the tailnet`() = server("192.168.0.9") {
        assertEquals(403, client.get("/health") { header(HttpHeaders.Authorization, "Bearer $token") }.status.value)
    }

    @Test fun `refuses browsers`() = server("100.100.1.2") {
        val response = client.get("/health") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Origin, "https://example.com")
        }
        assertEquals(403, response.status.value)
    }
}
