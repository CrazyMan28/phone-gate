package dev.kihi.phonegate.data.mcp

import dev.kihi.phonegate.domain.ShellBackend
import dev.kihi.phonegate.domain.ShellQuote.quote
import dev.kihi.phonegate.domain.UiDump
import dev.kihi.phonegate.domain.UiNode
import java.io.IOException
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class Picture(val bytes: ByteArray, val mimeType: String, val width: Int, val height: Int, val screenWidth: Int, val screenHeight: Int)

/** Makes a screenshot small enough to send to an agent. */
fun interface PictureShrinker {
    fun shrink(png: ByteArray): Picture
}

class ScreenTools @Inject constructor(private val shell: ShellBackend, private val pictures: PictureShrinker) {
    private val oneDump = Mutex()

    val tools = listOf(
        Tool("screenshot", "Take a screenshot", "Shows what is on the phone's screen.", readOnly = true) {
            Plan("screencap -p") { screenshot() }
        },
        Tool(
            "ui_dump", "Read the screen",
            "Lists the text, buttons and fields on the screen, with the coordinates to tap.",
            readOnly = true,
        ) {
            Plan("uiautomator dump") {
                val nodes = readScreen()
                words(if (nodes.isEmpty()) "Nothing readable on this screen. Try screenshot." else clip(nodes.joinToString("\n")))
            }
        },
        Tool("current_app", "Current app", "Tells which app and screen is open.", readOnly = true) {
            val command = "dumpsys activity activities | grep -m1 -E 'topResumedActivity|ResumedActivity'"
            Plan(command) { words(shell.output(command)) }
        },
        Tool("tap", "Tap", "Taps one point on the screen.", listOf(coordinate("x"), coordinate("y"))) { args ->
            touch("input tap ${args.number("x", SCREEN)} ${args.number("y", SCREEN)}")
        },
        Tool(
            "tap_text", "Tap something by its text",
            "Finds a button or other item by its text or description and taps it. Safer than tap.",
            listOf(text("text", "The text to look for. Upper and lower case do not matter.")),
        ) { args -> tapText(args.text("text")) },
        Tool(
            "swipe", "Swipe", "Swipes from one point to another. Use it to scroll.",
            listOf(
                coordinate("x1"), coordinate("y1"), coordinate("x2"), coordinate("y2"),
                number("duration_ms", "How long the swipe takes. Default 300.", SWIPE_TIME, required = false),
            ),
        ) { args ->
            val points = listOf("x1", "y1", "x2", "y2").joinToString(" ") { args.number(it, SCREEN).toString() }
            touch("input swipe $points ${args.optionalNumber("duration_ms", SWIPE_TIME) ?: 300}")
        },
        Tool(
            "type_text", "Type text",
            "Types into the field that has focus. Tap the field first. Plain keyboard characters only, on one line.",
            listOf(text("text", "What to type.")),
        ) { args -> typeText(args.text("text")) },
        Tool(
            "key", "Press a key", "Presses a phone or keyboard key.",
            listOf(choice("key", "Which key.", KEYS.keys)),
        ) { args -> touch("input keyevent ${KEYS.getValue(args.choice("key", KEYS.keys))}") },
    )

    private fun touch(command: String) = Plan(command) {
        shell.output(command)
        words("Done.")
    }

    private suspend fun screenshot(): List<Content> {
        val png = shell.execRaw("screencap -p 2>/dev/null")
        if (!png.succeeded || png.bytes.isEmpty()) throw IOException("The phone could not take a screenshot.")
        val shot = pictures.shrink(png.bytes)
        val scale = shot.screenWidth.toDouble() / shot.width
        val hint = "The screen is ${shot.screenWidth}x${shot.screenHeight}. This picture is ${shot.width}x${shot.height}." +
            if (scale == 1.0) "" else " Multiply a position in the picture by ${"%.3f".format(java.util.Locale.ROOT, scale)} before you tap it."
        return listOf(Content.Image(shot.bytes, shot.mimeType), Content.Text(hint))
    }

    private suspend fun readScreen(): List<UiNode> = oneDump.withLock {
        val file = "/data/local/tmp/phone_gate_ui.xml"
        val dump = shell.execRaw("rm -f $file; uiautomator dump $file >/dev/null 2>&1; cat $file 2>/dev/null && rm -f $file", 30.seconds)
        if (!dump.succeeded) throw IOException("The screen could not be read. This happens while something on it keeps moving. Try screenshot.")
        UiDump.parse(dump.bytes.decodeToString())
    }

    private suspend fun tapText(text: String): Plan {
        val matches = UiDump.find(readScreen(), text)
        if (matches.isEmpty()) throw BadInput("Nothing on the screen says \"$text\". Use ui_dump to see what is there.")
        if (matches.size > 1) {
            throw BadInput("${matches.size} things match. Use tap with the position of the right one:\n" + clip(matches.joinToString("\n"), 4_000))
        }
        val target = matches.single()
        val command = "input tap ${target.x} ${target.y}"
        return Plan(command) {
            shell.output(command)
            words("Tapped $target")
        }
    }

    private fun typeText(text: String): Plan {
        if (text.any { it !in ' '..'~' }) throw BadInput("Only plain keyboard characters can be typed. For a new line, use key with \"enter\".")
        // `input text` turns %s into a space, so those two characters have to be sent apart.
        val command = text.replace("%s", "%\u0000s").split('\u0000').joinToString(" && ") { "input text ${quote(it)}" }
        return touch(command)
    }

    private companion object {
        val SCREEN = 0..20_000
        val SWIPE_TIME = 50..5_000

        fun coordinate(name: String) = number(name, "In screen pixels.", SCREEN)

        val KEYS = sortedMapOf(
            "back" to "KEYCODE_BACK", "home" to "KEYCODE_HOME", "recents" to "KEYCODE_APP_SWITCH", "menu" to "KEYCODE_MENU",
            "enter" to "KEYCODE_ENTER", "tab" to "KEYCODE_TAB", "space" to "KEYCODE_SPACE", "escape" to "KEYCODE_ESCAPE",
            "backspace" to "KEYCODE_DEL", "delete" to "KEYCODE_FORWARD_DEL", "search" to "KEYCODE_SEARCH",
            "up" to "KEYCODE_DPAD_UP", "down" to "KEYCODE_DPAD_DOWN", "left" to "KEYCODE_DPAD_LEFT", "right" to "KEYCODE_DPAD_RIGHT",
            "center" to "KEYCODE_DPAD_CENTER", "page_up" to "KEYCODE_PAGE_UP", "page_down" to "KEYCODE_PAGE_DOWN",
            "line_start" to "KEYCODE_MOVE_HOME", "line_end" to "KEYCODE_MOVE_END",
            "volume_up" to "KEYCODE_VOLUME_UP", "volume_down" to "KEYCODE_VOLUME_DOWN", "mute" to "KEYCODE_VOLUME_MUTE",
            "play_pause" to "KEYCODE_MEDIA_PLAY_PAUSE", "wake" to "KEYCODE_WAKEUP", "sleep" to "KEYCODE_SLEEP",
        )
    }
}
