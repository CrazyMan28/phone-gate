package dev.kihi.phonegate.domain

/**
 * Makes text safe to judge by eye. Invisible and direction-changing characters can make a command
 * look different from what will run, so they are shown as codes instead.
 */
object DisplayText {
    private const val NOTIFICATION_CHARS = 240
    private const val NOTIFICATION_LINES = 5

    fun reveal(text: String): String = buildString {
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            i += Character.charCount(code)
            if (code == '\n'.code || !isHidden(code)) appendCodePoint(code) else append("<U+%04X>".format(code))
        }
    }

    /** A long command must be opened to be approved, so its end can never go unseen. */
    fun fitsInNotification(text: String): Boolean =
        text.length <= NOTIFICATION_CHARS && text.count { it == '\n' } < NOTIFICATION_LINES

    private fun isHidden(code: Int): Boolean = when (Character.getType(code).toByte()) {
        Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
        Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
        -> true
        Character.SPACE_SEPARATOR -> code != ' '.code
        else -> false
    }
}
