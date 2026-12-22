package dev.kihi.phonegate.data.phone

import dev.kihi.phonegate.domain.MonotonicClock
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Holds APKs in app-private storage while they wait to be installed. A saved file never changes. */
class ApkStore(private val folder: File, private val clock: MonotonicClock) {
    private val links = ConcurrentHashMap<String, Duration>()

    /** Allows one upload under a random id, for a few minutes. */
    fun newUploadId(): String = UUID.randomUUID().toString().also { links[it] = clock.now() + LINK_LIFE }

    fun expects(id: String): Boolean = links[id]?.let { clock.now() < it } ?: false

    /** False when the id is unknown, used up or too old. */
    fun receive(id: String, input: InputStream): Boolean {
        val until = links.remove(id) ?: return false
        if (clock.now() >= until) return false
        save(id, input)
        return true
    }

    fun save(id: String, input: InputStream): File {
        folder.mkdirs()
        folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP - 1).forEach { it.delete() }
        val partial = File(folder, "$id.part")
        try {
            partial.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_BYTES) throw IOException("The file is larger than ${MAX_BYTES / 1024 / 1024} MB.")
                    output.write(buffer, 0, count)
                }
            }
            val done = File(folder, "$id.apk")
            if (!partial.renameTo(done)) throw IOException("The file could not be saved.")
            return done
        } finally {
            partial.delete()
        }
    }

    fun find(id: String): File? =
        id.takeIf { runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false) }
            ?.let { File(folder, "$it.apk") }?.takeIf { it.isFile }

    fun clear() {
        links.clear()
        folder.deleteRecursively()
    }

    private companion object {
        val LINK_LIFE = 5.minutes
        const val KEEP = 4
        const val MAX_BYTES = 500L * 1024 * 1024
    }
}
