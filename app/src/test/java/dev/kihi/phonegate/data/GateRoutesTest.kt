package dev.kihi.phonegate.data

import dev.kihi.phonegate.TestPhone
import dev.kihi.phonegate.data.net.gateModule
import dev.kihi.phonegate.domain.RequestGuard
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.net.Socket
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GateRoutesTest {
    @get:Rule val folder = TemporaryFolder()
    private val phone by lazy { TestPhone(folder.root.resolve("apks")) }
    private val token = "t".repeat(43)
    private val shellCall =
        """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"shell","arguments":{"command":"id","reason":"x"}}}"""

    private fun server(peer: String = "100.100.1.2", test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { gateModule(RequestGuard(token), phone.mcp, phone.store, keepAlive = 50.milliseconds, peerOf = { peer }) }
        test()
    }

    private fun HttpRequestBuilder.withToken() = header(HttpHeaders.Authorization, "Bearer $token")

    @Test fun `answers a tailnet caller with the token`() = server {
        val response = client.get("/health") { withToken() }
        assertEquals(200, response.status.value)
        assertEquals("""{"status":"ok"}""", response.bodyAsText())
    }

    @Test fun `every path needs the token, even ones that do not exist`() = server {
        assertEquals(401, client.get("/health").status.value)
        assertEquals(401, client.get("/nope").status.value)
        assertEquals(401, client.post("/mcp") { setBody(shellCall) }.status.value)
        assertEquals(401, client.put("/upload/nope") { setBody("x") }.status.value)
        assertEquals("", client.get("/health").bodyAsText())
        assertEquals(null, phone.approvals.pending.value)
    }

    @Test fun `refuses callers that are not on the tailnet`() = server("192.168.0.9") {
        assertEquals(403, client.get("/health") { withToken() }.status.value)
        assertEquals(403, client.put("/upload/${phone.store.newUploadId()}") { setBody("x") }.status.value)
    }

    @Test fun `refuses browsers`() = server {
        val response = client.get("/health") {
            withToken()
            header(HttpHeaders.Origin, "https://example.com")
        }
        assertEquals(403, response.status.value)
        val upload = client.put("/upload/${phone.store.newUploadId()}") {
            setBody("x")
            header(HttpHeaders.Origin, "https://example.com")
        }
        assertEquals(403, upload.status.value)
    }

    @Test fun `speaks MCP over POST only`() = server {
        val ping = client.post("/mcp") { withToken(); setBody("""{"jsonrpc":"2.0","id":1,"method":"ping"}""") }
        assertEquals("""{"jsonrpc":"2.0","id":1,"result":{}}""", ping.bodyAsText())
        assertEquals("application/json", ping.headers[HttpHeaders.ContentType]?.substringBefore(';'))
        val notification = client.post("/mcp") { withToken(); setBody("""{"jsonrpc":"2.0","method":"notifications/initialized"}""") }
        assertEquals(202 to "", notification.status.value to notification.bodyAsText())
        assertEquals(405, client.get("/mcp") { withToken() }.status.value)
        assertEquals(413, client.post("/mcp") { withToken(); setBody("x".repeat(2 * 1024 * 1024 + 1)) }.status.value)
    }

    @Test fun `shows signs of life while the owner decides`() = server {
        coroutineScope {
            val response = async { client.post("/mcp") { withToken(); setBody(shellCall) }.bodyAsText() }
            val request = withTimeout(10.seconds) { phone.approvals.pending.filterNotNull().first() }
            delay(300.milliseconds)
            phone.approvals.answer(request.id, true)
            val text = response.await()
            assertTrue(text, text.startsWith(": still working\n\n"))
            assertTrue(text, text.substringAfter("data: ").startsWith("""{"jsonrpc":"2.0","id":5,"result":"""))
        }
    }

    @Test fun `an upload link works once and for uploading only`() = server {
        val id = phone.store.newUploadId()
        assertEquals(401, client.get("/upload/$id").status.value)
        assertEquals(200, client.put("/upload/$id") { setBody("my apk") }.status.value)
        assertEquals("my apk", phone.store.find(id)!!.readText())
        assertEquals(401, client.put("/upload/$id") { setBody("other") }.status.value)
        assertEquals("my apk", phone.store.find(id)!!.readText())
    }

    @Test fun `when the client goes away, its request leaves the phone`() = runBlocking {
        val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            gateModule(RequestGuard(token), phone.mcp, phone.store, keepAlive = 100.milliseconds, peerOf = { "100.100.1.2" })
        }
        server.start(wait = false)
        try {
            val socket = Socket("127.0.0.1", server.engine.resolvedConnectors().first().port)
            val head = "POST /mcp HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer $token\r\nContent-Length: ${shellCall.length}\r\n\r\n"
            socket.getOutputStream().apply { write((head + shellCall).toByteArray()); flush() }
            withTimeout(10.seconds) { phone.approvals.pending.filterNotNull().first() }
            socket.close()
            withTimeout(10.seconds) { phone.approvals.pending.first { it == null } }
            assertTrue("nothing ran", phone.commands.isEmpty())
        } finally {
            server.stop(0, 1_000)
        }
    }
}
