package dev.kihi.phonegate.data.mcp

import dev.kihi.phonegate.domain.ShellBackend
import dev.kihi.phonegate.domain.ShellQuote.quote
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

class SystemTools @Inject constructor(private val shell: ShellBackend) {
    val tools = listOf(
        Tool("device_info", "Phone details", "Model, Android version, screen size, battery and free space.", readOnly = true) {
            Plan("getprop") { words(shell.output(DEVICE_INFO)) }
        },
        Tool(
            "logcat", "Read the log", "Recent lines from the phone's log, oldest first.",
            listOf(
                text("package", "Only lines from this app, such as com.example.app. It has to be running.", required = false),
                choice("level", "The least serious level to include. Default I.", LEVELS, required = false),
                text("contains", "Only lines with this text. Upper and lower case do not matter.", required = false),
                number("lines", "How many lines at most. Default 200.", LINES, required = false),
            ),
            readOnly = true,
        ) { args ->
            val app = args.optionalApp()
            val level = args.optionalChoice("level", LEVELS) ?: "I"
            val contains = args.optionalText("contains")
            val lines = args.optionalNumber("lines", LINES) ?: 200
            Plan("logcat") { words(readLog(app, level, contains, lines)) }
        },
        Tool(
            "crash_log", "Read recent crashes", "The latest app crashes, with stack traces.",
            listOf(number("lines", "How many lines at most. Default 200.", LINES, required = false)),
            readOnly = true,
        ) { args ->
            val command = "logcat -b crash -d -v threadtime -t ${args.optionalNumber("lines", LINES) ?: 200}"
            Plan(command) { words(clip(shell.output(command)).ifEmpty { "No crashes in the log." }) }
        },
        Tool(
            "shell", "Run a command",
            "Runs a shell command on the phone as the adb shell user. Use the other tools when one of them fits.",
            listOf(
                text("command", "The command. The owner sees it exactly as written, so keep it short and easy to read."),
                number("timeout_seconds", "When to give up. Default 20.", TIMEOUT, required = false),
            ),
        ) { args ->
            val command = args.text("command", max = 8_000)
            val timeout = (args.optionalNumber("timeout_seconds", TIMEOUT) ?: 20).seconds
            Plan(command) {
                val result = shell.exec(command, timeout)
                val ending = result.exitCode?.let { "Exit code: $it" } ?: "Stopped after $timeout without finishing."
                words(clip(result.output.trimEnd()) + "\n\n$ending")
            }
        },
        Tool(
            "settings_put", "Change a setting", "Changes one Android system setting.",
            listOf(
                choice("namespace", "Which group the setting is in.", NAMESPACES),
                text("key", "The setting's name, such as screen_brightness."),
                text("value", "The new value."),
            ),
        ) { args ->
            val namespace = args.choice("namespace", NAMESPACES)
            val key = args.text("key").also { if (!SETTING.matches(it)) throw BadInput("key can only have letters, numbers, dots, dashes and underscores.") }
            val command = "settings put $namespace $key ${quote(args.text("value"))}"
            Plan(command) { words(shell.output(command).ifEmpty { "Changed." }) }
        },
        Tool(
            "read_file", "Read a file", "Reads a text file or picture from the phone, up to 1 MB.",
            listOf(text("path", "The full path, such as /sdcard/Download/log.txt.")),
            readOnly = true,
        ) { args ->
            val path = args.path()
            Plan("Read the file $path") { readFile(path) }
        },
        Tool(
            "write_file", "Write a file", "Writes text to a file on the phone. Replaces the file if it exists.",
            listOf(text("path", "The full path, such as /sdcard/Download/notes.txt."), text("content", "The text to write.")),
        ) { args ->
            val path = args.path()
            val content = args.text("content", max = 200_000)
            Plan("Write the file $path\nThis replaces it if it exists. New content:\n\n$content") { writeFile(path, content) }
        },
    )

    private suspend fun readLog(app: String?, level: String, contains: String?, lines: Int): String {
        val process = app?.let {
            val ids = shell.exec("pidof $it").output.trim().split(' ').filter { id -> id.toIntOrNull() != null }
            ids.firstOrNull() ?: throw IOException("$it is not running. If it crashed, use crash_log.")
        }
        val filter = if (process == null) "" else "--pid=$process "
        val log = shell.output("logcat -d -v threadtime -t 5000 $filter'*:$level'")
        val wanted = log.lines().filter { contains == null || it.contains(contains, ignoreCase = true) }
        return clip(wanted.takeLast(lines).joinToString("\n")).ifBlank { "No matching lines." }
    }

    private suspend fun readFile(path: String): List<Content> {
        val file = shell.execRaw("head -c ${MAX_FILE + 1} ${quote(path)} 2>/dev/null")
        if (!file.succeeded) throw IOException("That file could not be read. It may not exist, or the adb shell user may not have access.")
        val bytes = file.bytes
        if (bytes.size > MAX_FILE) throw IOException("That file is larger than 1 MB.")
        val picture = when {
            bytes.startsWith(0x89, 0x50, 0x4E, 0x47) -> "image/png"
            bytes.startsWith(0xFF, 0xD8, 0xFF) -> "image/jpeg"
            else -> null
        }
        if (picture != null) return listOf(Content.Image(bytes, picture))
        val text = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            throw IOException("That file is not text or a picture. It is ${bytes.size} bytes.")
        }
        return words(clip(text, max = 100_000).ifEmpty { "The file is empty." })
    }

    private suspend fun writeFile(path: String, content: String): List<Content> {
        val bytes = content.toByteArray()
        // `head` stops by itself after the last byte. `cat` would wait for more.
        val result = shell.execRaw("head -c ${bytes.size} > ${quote(path)}", 30.seconds, ByteArrayInputStream(bytes))
        if (!result.succeeded) throw IOException("The file was not written. ${result.bytes.decodeToString().trim()}")
        return words("Wrote ${bytes.size} bytes.")
    }

    private fun ByteArray.startsWith(vararg start: Int) =
        size >= start.size && start.indices.all { this[it] == start[it].toByte() }

    private companion object {
        const val MAX_FILE = 1024 * 1024
        val LEVELS = listOf("V", "D", "I", "W", "E", "F")
        val LINES = 1..2_000
        val TIMEOUT = 1..120
        val NAMESPACES = listOf("system", "secure", "global")
        val SETTING = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")
        const val DEVICE_INFO =
            "for p in ro.product.manufacturer ro.product.model ro.build.version.release ro.build.version.sdk " +
                "ro.build.version.security_patch ro.product.cpu.abi; do echo \"\$p: \$(getprop \$p)\"; done; " +
                "wm size; wm density; dumpsys battery | grep -E '^ *(level|status|temperature):'; df -h /data"
    }
}
