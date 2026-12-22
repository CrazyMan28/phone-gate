package dev.kihi.phonegate.domain

import java.net.InetAddress
import java.security.MessageDigest

/** Decides whether a request may be handled at all. Runs before any route. */
class RequestGuard(token: String) {
    enum class Verdict(val status: Int) { ALLOWED(200), NOT_TAILNET(403), FROM_BROWSER(403), BAD_TOKEN(401) }

    private val expected = "Bearer $token".toByteArray()

    init {
        require(token.length >= 32) { "Token is too short" }
    }

    /** [hasUploadLink] stands in for the token, for the one upload that link was made for. */
    fun check(peer: String, origin: String?, authorization: String?, hasUploadLink: Boolean = false): Verdict = when {
        !isTailnetPeer(peer) -> Verdict.NOT_TAILNET
        origin != null -> Verdict.FROM_BROWSER
        hasUploadLink -> Verdict.ALLOWED
        !MessageDigest.isEqual(expected, authorization.orEmpty().toByteArray()) -> Verdict.BAD_TOKEN
        else -> Verdict.ALLOWED
    }

    private fun isTailnetPeer(peer: String): Boolean {
        // Only accept literal addresses, so a hostname can never trigger a DNS lookup here.
        if (!IP_LITERAL.matches(peer)) return false
        return runCatching { TailscaleAddress.isTailnet(InetAddress.getByName(peer)) }.getOrDefault(false)
    }

    private companion object {
        val IP_LITERAL = Regex("""\d{1,3}(\.\d{1,3}){3}|[0-9a-fA-F.]*:[0-9a-fA-F:.]*""")
    }
}
