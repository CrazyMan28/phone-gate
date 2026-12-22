package dev.kihi.phonegate.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayTextTest {
    @Test fun `leaves ordinary text alone`() {
        listOf("ls -la /sdcard\npwd", "echo 'héllo wörld' 日本語 😀").forEach { assertEquals(it, DisplayText.reveal(it)) }
    }

    @Test fun `shows characters that could hide something`() {
        assertEquals("a<U+202E>b", DisplayText.reveal("a\u202Eb"))
        assertEquals("a<U+200B>b", DisplayText.reveal("a\u200Bb"))
        assertEquals("ls<U+000D>rm", DisplayText.reveal("ls\rrm"))
        assertEquals("a<U+00A0>b", DisplayText.reveal("a\u00A0b"))
    }

    @Test fun `long commands must be opened to be approved`() {
        assertTrue(DisplayText.fitsInNotification("pm clear com.example.app"))
        assertFalse(DisplayText.fitsInNotification("echo " + "a".repeat(300) + "; rm -rf /sdcard"))
        assertFalse(DisplayText.fitsInNotification("echo hi" + "\n".repeat(20) + "rm -rf /sdcard"))
    }
}
