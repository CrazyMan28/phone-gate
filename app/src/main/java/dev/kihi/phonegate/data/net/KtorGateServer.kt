package dev.kihi.phonegate.data.net

import dev.kihi.phonegate.data.mcp.McpEndpoint
import dev.kihi.phonegate.data.phone.ApkStore
import dev.kihi.phonegate.domain.GateServer
import dev.kihi.phonegate.domain.GateUrl
import dev.kihi.phonegate.domain.RequestGuard
import dev.kihi.phonegate.domain.TailscaleAddress
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import io.ktor.utils.io.jvm.javaio.toInputStream
import io.ktor.utils.io.readRemaining
import io.ktor.utils.io.writeStringUtf8
import java.io.IOException
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readString
import kotlinx.serialization.json.JsonObject

private const val UPLOAD = "/upload/"
private const val MAX_MESSAGE = 2L * 1024 * 1024

@Singleton
class KtorGateServer @Inject constructor(
    private val tokens: TokenStore,
    private val mcp: McpEndpoint,
    private val apks: ApkStore,
) : GateServer {
    private var running: EmbeddedServer<*, *>? = null

    override suspend fun start(address: InetAddress) = withContext(Dispatchers.IO) {
        // Last line of defence: refuse to open a port anywhere but the tailnet.
        require(TailscaleAddress.isTailnet(address)) { "Refusing to serve outside Tailscale." }
        stopNow()
        val guard = RequestGuard(tokens.token())
        val server = embeddedServer(CIO, port = GateUrl.PORT, host = address.hostAddress!!) { gateModule(guard, mcp, apks) }
        running = server
        server.start(wait = false)
        withTimeout(5.seconds) { server.engine.resolvedConnectors() }
        Unit
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopNow() }

    private fun stopNow() {
        running?.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        running = null
        apks.clear()
    }
}

/** Every request, including unknown paths, passes the guard before any route can see it. */
fun Application.gateModule(
    guard: RequestGuard,
    mcp: McpEndpoint,
    apks: ApkStore,
    keepAlive: Duration = 5.seconds,
    peerOf: (ApplicationCall) -> String = { it.request.local.remoteAddress },
) {
    intercept(ApplicationCallPipeline.Plugins) {
        val path = call.request.path()
        val verdict = guard.check(
            peer = peerOf(call),
            origin = call.request.header(HttpHeaders.Origin),
            authorization = call.request.header(HttpHeaders.Authorization),
            // Only someone with the token can get such a link, and it works once.
            hasUploadLink = call.request.httpMethod == HttpMethod.Put &&
                path.startsWith(UPLOAD) && apks.expects(path.removePrefix(UPLOAD)),
        )
        if (verdict != RequestGuard.Verdict.ALLOWED) {
            call.respond(HttpStatusCode.fromValue(verdict.status))
            finish()
        }
    }
    routing {
        get("/health") { call.respondText("""{"status":"ok"}""", ContentType.Application.Json) }
        post("/mcp") {
            val body = call.receiveChannel().readRemaining(MAX_MESSAGE + 1).readString()
            if (body.length > MAX_MESSAGE) return@post call.respond(HttpStatusCode.PayloadTooLarge)
            when (val reply = mcp.handle(body) { call.request.header(it) }) {
                McpEndpoint.Reply.Accepted -> call.respond(HttpStatusCode.Accepted)
                is McpEndpoint.Reply.Now -> call.respondJson(reply.body, HttpStatusCode.fromValue(reply.status))
                is McpEndpoint.Reply.Later -> call.respondWhenReady(keepAlive, reply.run)
            }
        }
        put("$UPLOAD{id}") {
            val saved = try {
                val input = call.receiveChannel().toInputStream()
                withContext(Dispatchers.IO) { apks.receive(call.parameters["id"].orEmpty(), input) }
            } catch (e: IOException) {
                return@put call.respondText("${e.message}\n", status = HttpStatusCode.PayloadTooLarge)
            }
            if (saved) call.respondText("Uploaded.\n") else call.respond(HttpStatusCode.NotFound)
        }
    }
}

private suspend fun ApplicationCall.respondJson(body: JsonObject, status: HttpStatusCode = HttpStatusCode.OK) =
    respondText(body.toString(), ContentType.Application.Json, status)

/**
 * Quick answers go out as plain JSON. Slow ones, such as waiting for the owner, become a stream with
 * a sign of life every few seconds. When the client is gone, writing fails, and that cancels the call.
 */
private suspend fun ApplicationCall.respondWhenReady(keepAlive: Duration, run: suspend () -> JsonObject) = coroutineScope {
    val answer = async(Dispatchers.IO) { run() }
    withTimeoutOrNull(keepAlive) { answer.await() }?.let { return@coroutineScope respondJson(it) }
    response.header(HttpHeaders.CacheControl, "no-cache")
    respondBytesWriter(ContentType.Text.EventStream) {
        var done: JsonObject? = null
        while (done == null) {
            writeStringUtf8(": still working\n\n")
            flush()
            done = withTimeoutOrNull(keepAlive) { answer.await() }
        }
        writeStringUtf8("data: $done\n\n")
        flush()
    }
}
