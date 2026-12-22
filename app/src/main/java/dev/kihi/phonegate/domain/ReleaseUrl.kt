package dev.kihi.phonegate.domain

import java.net.URI

/** The only downloads the app makes: APKs attached to public GitHub releases. */
object ReleaseUrl {
    private val releasePath = Regex("""/[\w.-]+/[\w.-]+/releases/(download/[^/]+|latest/download)/[^/]+\.apk""")

    fun isRelease(url: String): Boolean {
        val uri = plainHttps(url) ?: return false
        return uri.host.lowercase() == "github.com" && releasePath.matches(uri.path.orEmpty())
    }

    /** GitHub sends the browser on to its file storage. Anywhere else is refused. */
    fun mayRedirectTo(url: String): Boolean {
        val host = plainHttps(url)?.host?.lowercase() ?: return false
        return host == "github.com" || host.endsWith(".githubusercontent.com")
    }

    private fun plainHttps(url: String): URI? = runCatching { URI(url) }.getOrNull()
        ?.takeIf { it.scheme.equals("https", ignoreCase = true) && it.host != null && it.userInfo == null && it.port == -1 }
}
