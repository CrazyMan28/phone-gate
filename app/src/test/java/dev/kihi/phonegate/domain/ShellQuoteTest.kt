package dev.kihi.phonegate.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ShellQuoteTest {
    @Test fun `a real shell gets back exactly what was quoted`() {
        listOf(
            "plain", "", "two words", "'; echo hacked; '", "\$(id)", "`id`", "\$HOME", "a\nb", "\\", "\\'", "\"", "*", "~", "#x",
            "a'b'c", "''", "& | > <", "-n", "日本語",
        ).forEach { text ->
            val process = ProcessBuilder("sh", "-c", "printf '%s' ${ShellQuote.quote(text)}").redirectErrorStream(true).start()
            assertEquals(text, process.inputStream.readBytes().decodeToString())
        }
    }

    @Test fun `refuses a zero byte, which would cut the command short`() {
        assertThrows(IllegalArgumentException::class.java) { ShellQuote.quote("a\u0000b") }
    }
}
