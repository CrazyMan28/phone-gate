package dev.kihi.phonegate.data

import dev.kihi.phonegate.TestPhone
import dev.kihi.phonegate.data.mcp.McpEndpoint
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class McpEndpointTest {
    @get:Rule val folder = TemporaryFolder()
    private val phone by lazy { TestPhone(folder.root) }

    private fun send(body: String, headers: Map<String, String> = emptyMap()) = phone.mcp.handle(body) { headers[it] }

    private fun now(body: String, headers: Map<String, String> = emptyMap()) = send(body, headers) as McpEndpoint.Reply.Now

    private val McpEndpoint.Reply.Now.result get() = body["result"]!!.jsonObject
    private val McpEndpoint.Reply.Now.errorCode get() = body["error"]!!.jsonObject["code"]!!.jsonPrimitive.int
    private fun JsonObject.text(key: String) = this[key]!!.jsonPrimitive.content

    private fun modern(method: String, params: String = "", version: String = "2026-07-28", capabilities: String = """,$CAPABILITIES:{}""") =
        """{"jsonrpc":"2.0","id":1,"method":"$method","params":{$params"_meta":{$VERSION:"$version"$capabilities}}}"""

    private fun modernHeaders(method: String, version: String = "2026-07-28") =
        mapOf("MCP-Protocol-Version" to version, "Mcp-Method" to method)

    @Test fun `older clients can open a connection`() {
        val reply = now("""{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")
        assertEquals("2025-06-18", reply.result.text("protocolVersion"))
        assertEquals("phone-gate", reply.result["serverInfo"]!!.jsonObject.text("name"))
        assertTrue("tools" in reply.result["capabilities"]!!.jsonObject)
        assertEquals(0, reply.body["id"]!!.jsonPrimitive.int)
        assertEquals(McpEndpoint.Reply.Accepted, send("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        assertEquals(200, now("""{"jsonrpc":"2.0","id":"a","method":"ping"}""").status)
    }

    @Test fun `an unknown version gets the newest one that has an opening step`() {
        val reply = now("""{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"1999-01-01"}}""")
        assertEquals("2025-11-25", reply.result.text("protocolVersion"))
    }

    @Test fun `newer clients can discover the server`() {
        val reply = now(modern("server/discover"), modernHeaders("server/discover"))
        assertEquals("complete", reply.result.text("resultType"))
        assertEquals("2026-07-28", reply.result["supportedVersions"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("private", reply.result.text("cacheScope"))
    }

    @Test fun `newer requests with missing or wrong parts are refused`() {
        val list = "tools/list"
        assertEquals(-32020, now(modern(list)).errorCode)
        assertEquals(-32020, now(modern(list), modernHeaders("tools/call")).errorCode)
        assertEquals(-32020, now(modern("tools/call", """"name":"shell","""), modernHeaders("tools/call") + ("Mcp-Name" to "screenshot")).errorCode)
        assertEquals(-32602, now(modern(list, capabilities = ""), modernHeaders(list)).errorCode)
        val old = now(modern(list, version = "2030-01-01"), modernHeaders(list, "2030-01-01"))
        assertEquals(400 to -32022, old.status to old.errorCode)
        assertEquals("2026-07-28", old.body["error"]!!.jsonObject["data"]!!.jsonObject["supported"]!!.jsonArray.single().jsonPrimitive.content)
        val claimsNewInHeaderOnly = now("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""", modernHeaders(list))
        assertEquals(400 to -32602, claimsNewInHeaderOnly.status to claimsNewInHeaderOnly.errorCode)
        val unknown = now(modern("resources/list"), modernHeaders("resources/list"))
        assertEquals(404 to -32601, unknown.status to unknown.errorCode)
    }

    @Test fun `broken messages get an error, not a crash`() {
        assertEquals(-32700, now("{").errorCode)
        listOf("[]", "1", "null", "{}", """{"id":1}""", """{"id":null,"method":"ping"}""", """{"id":1.5,"method":"ping"}""", """{"id":{},"method":"ping"}""")
            .forEach { assertEquals(it, 400 to -32600, now(it).let { reply -> reply.status to reply.errorCode }) }
        assertEquals(-32601, now("""{"id":1,"method":"nope"}""").errorCode)
        assertEquals(400, now("""{"id":1,"method":"ping"}""", mapOf("MCP-Protocol-Version" to "1999-01-01")).status)
    }

    @Test fun `lists every tool with a usable description of its input`() {
        val tools = now("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""").result["tools"]!!.jsonArray.map { it.jsonObject }
        assertEquals(22, tools.size)
        tools.forEach { tool ->
            val schema = tool["inputSchema"]!!.jsonObject
            assertEquals("object", schema.text("type"))
            assertTrue(schema["required"]!!.jsonArray.all { it.jsonPrimitive.content in schema["properties"]!!.jsonObject })
        }
    }

    @Test fun `calls a tool in both generations`() = runTest {
        phone.rawAnswer = { dev.kihi.phonegate.domain.RawResult("png".toByteArray(), 0) }
        val older = send("""{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"screenshot"}}""") as McpEndpoint.Reply.Later
        val newer = send(modern("tools/call", """"name":"screenshot","""), modernHeaders("tools/call") + ("Mcp-Name" to "=?base64?c2NyZWVuc2hvdA==?=")) as McpEndpoint.Reply.Later
        listOf(older, newer).map { it.run()["result"]!!.jsonObject }.forEach { result ->
            val image = result["content"]!!.jsonArray.first().jsonObject
            assertEquals("image" to "cG5n", image.text("type") to image.text("data"))
            assertEquals("false", result.text("isError"))
        }
    }

    @Test fun `an unknown tool is refused before anything runs`() {
        assertEquals(-32602, now("""{"id":1,"method":"tools/call","params":{"name":"format_phone"}}""").errorCode)
        assertEquals(-32602, now("""{"id":1,"method":"tools/call","params":{"name":"shell","arguments":[]}}""").errorCode)
        assertTrue(phone.commands.isEmpty())
    }

    private companion object {
        const val VERSION = "\"io.modelcontextprotocol/protocolVersion\""
        const val CAPABILITIES = "\"io.modelcontextprotocol/clientCapabilities\""
    }
}
