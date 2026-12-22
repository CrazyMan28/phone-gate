package dev.kihi.phonegate.domain

enum class Access { FREE, ASK }

/** What may run without asking. Anything not listed here asks, including tools added later. */
object ToolPolicy {
    /** Tools that touch the screen. These are blocked whenever they could press our own buttons. */
    val input = setOf("tap", "tap_text", "swipe", "type_text", "key")

    val free = input + setOf(
        "screenshot", "ui_dump", "current_app", "device_info", "logcat", "crash_log", "list_apps", "app_info", "launch_app",
    )

    fun accessFor(tool: String): Access = if (tool in free) Access.FREE else Access.ASK
}
