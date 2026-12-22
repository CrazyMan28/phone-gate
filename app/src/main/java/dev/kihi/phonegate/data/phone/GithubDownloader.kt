package dev.kihi.phonegate.data.phone

import dev.kihi.phonegate.data.mcp.ApkDownloader
import dev.kihi.phonegate.domain.ReleaseUrl
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import javax.inject.Inject

class GithubDownloader @Inject constructor(private val store: ApkStore) : ApkDownloader {
    override suspend fun download(url: String): File {
        var next = url
        // Follow redirects by hand, so each stop can be checked before anything is sent to it.
        repeat(MAX_STEPS) {
            val connection = URL(next).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                when (val status = connection.responseCode) {
                    200 -> return connection.inputStream.use { store.save(UUID.randomUUID().toString(), it) }
                    in 301..303, 307, 308 -> {
                        val target = URL(URL(next), connection.getHeaderField("Location").orEmpty()).toString()
                        if (!ReleaseUrl.mayRedirectTo(target)) throw IOException("GitHub redirected to an unexpected site.")
                        next = target
                    }
                    404 -> throw IOException("GitHub has no such file. Private repositories do not work here, so upload the file instead.")
                    else -> throw IOException("GitHub answered with status $status.")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("GitHub redirected too many times.")
    }

    private companion object {
        const val MAX_STEPS = 5
    }
}
