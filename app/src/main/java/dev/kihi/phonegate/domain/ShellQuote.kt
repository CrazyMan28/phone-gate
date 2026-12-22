package dev.kihi.phonegate.domain

object ShellQuote {
    /** Makes [text] one plain argument. Nothing inside it can end the argument or start a command. */
    fun quote(text: String): String {
        require('\u0000' !in text) { "Text cannot contain a zero byte." }
        return "'" + text.replace("'", "'\\''") + "'"
    }
}
