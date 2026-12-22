package dev.kihi.phonegate.domain

/** [exitCode] is null when the command never finished, for example because it timed out. */
data class ShellResult(val output: String, val exitCode: Int?) {
    val succeeded get() = exitCode == 0
}

/** The basic ADB shell service does not report exit codes, so we print one after a random marker. */
object ShellProtocol {
    fun wrap(command: String, marker: String): String = "(\n$command\n) 2>&1\necho \"$marker:$?\""

    fun parse(raw: String, marker: String): ShellResult {
        val at = raw.lastIndexOf("$marker:")
        if (at < 0) return ShellResult(raw, exitCode = null)
        val code = raw.substring(at + marker.length + 1).trim().toIntOrNull()
        return ShellResult(raw.substring(0, at), code)
    }
}
