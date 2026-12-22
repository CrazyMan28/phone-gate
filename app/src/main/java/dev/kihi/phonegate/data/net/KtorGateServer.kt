package dev.kihi.phonegate.data.net

import dev.kihi.phonegate.domain.GateServer
import dev.kihi.phonegate.domain.RequestGuard
import dev.kihi.phonegate.domain.TailscaleAddress
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

@Singleton
class KtorGateServer @Inject constructor(private val tokens: TokenStore) : GateServer {
    private var running: EmbeddedServer<*, *>? = null

    override suspend fun start(address: InetAddress) = withContext(Dispatchers.IO) {
        // Last line of defence: refuse to open a port anywhere but the tailnet.
        require(TailscaleAddress.isTailnet(address)) { "Refusing to serve outside Tailscale." }
        stopNow()
        val guard = RequestGuard(tokens.token())
        val server = embeddedServer(CIO, port = PORT, host = address.hostAddress!!) { gateModule(guard) }
        running = server
        server.start(wait = false)
        withTimeout(5.seconds) { server.engine.resolvedConnectors() }
        Unit
    }

    override suspend fun stop() = withContext(Dispatchers.IO) { stopNow() }

    private fun stopNow() {
        running?.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        running = null
    }

    companion object {
        const val PORT = 8765
    }
}

/** Every request, including unknown paths, passes the guard before any route can see it. */
fun Application.gateModule(
    guard: RequestGuard,
    peerOf: (ApplicationCall) -> String = { it.request.local.remoteAddress },
) {
    intercept(ApplicationCallPipeline.Plugins) {
        val verdict = guard.check(
            peer = peerOf(call),
            origin = call.request.header(HttpHeaders.Origin),
            authorization = call.request.header(HttpHeaders.Authorization),
        )
        if (verdict != RequestGuard.Verdict.ALLOWED) {
            call.respond(HttpStatusCode.fromValue(verdict.status))
            finish()
        }
    }
    routing {
        get("/health") { call.respondText("""{"status":"ok"}""", ContentType.Application.Json) }
    }
}
