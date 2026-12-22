package dev.kihi.phonegate.domain

/** [exitCode] is null when the command never finished, for example because it timed out. */
data class ShellResult(val output: String, val exitCode: Int?) {
    val succeeded get() = exitCode == 0
}

/** Like [ShellResult], with the exact bytes the command printed. */
class RawResult(val bytes: ByteArray, val exitCode: Int?) {
    val succeeded get() = exitCode == 0
}

/** The basic ADB shell service does not report exit codes, so we print one after a random marker. */
object ShellProtocol {
    // Longest ending is ":255\r\n". A little room is added for safety.
    private const val ENDING = 12

    /** For text. The command gets no input, and prints as it would into a file, without columns or colors. */
    fun wrap(command: String, marker: String): String =
        "sh -c ${ShellQuote.quote(command)} </dev/null 2>&1 | cat\necho \"$marker:\${PIPESTATUS[0]}\""

    /** For exact bytes, and for commands that read input. */
    fun wrapRaw(command: String, marker: String): String =
        "sh -c ${ShellQuote.quote(command)} 2>&1\necho \"$marker:$?\""

    /** Null until the closing line has arrived in full. Only the first [size] bytes of [raw] count. */
    fun finished(raw: ByteArray, size: Int, marker: String): RawResult? {
        val from = maxOf(0, size - marker.length - ENDING)
        val tail = String(raw, from, size - from, Charsets.ISO_8859_1)
        val at = tail.lastIndexOf("$marker:")
        if (at < 0 || !tail.endsWith("\n")) return null
        val code = tail.substring(at + marker.length + 1).trim().toIntOrNull()
        return RawResult(raw.copyOf(from + at), code)
    }
}
