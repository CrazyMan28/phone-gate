package dev.kihi.phonegate.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ShellProtocolTest {
    private fun finished(raw: String) = raw.toByteArray().let { ShellProtocol.finished(it, it.size, "MARK") }

    private fun run(script: String): RawResult? {
        val process = ProcessBuilder("bash", "-c", script).redirectErrorStream(true).start()
        return process.inputStream.readBytes().let { ShellProtocol.finished(it, it.size, "MARK") }
    }

    @Test fun `splits output from the exit code`() {
        val result = finished("hello\nMARK:0\n")!!
        assertEquals("hello\n", result.bytes.decodeToString())
        assertEquals(0, result.exitCode)
        assertEquals(127, finished("MARK:127\r\n")!!.exitCode)
    }

    @Test fun `waits until the closing line is complete`() {
        listOf("", "partial", "hello\nMARK", "hello\nMARK:", "hello\nMARK:12").forEach { assertNull(it, finished(it)) }
        assertFalse(ShellResult("partial", null).succeeded)
    }

    @Test fun `uses the last marker, not one printed by the command`() {
        val result = finished("MARK:0\nMARK:1\n")!!
        assertEquals("MARK:0\n", result.bytes.decodeToString())
        assertEquals(1, result.exitCode)
    }

    @Test fun `ignores bytes past the end`() {
        assertNull(ShellProtocol.finished("abMARK:0\n".toByteArray(), 2, "MARK"))
    }

    @Test fun `reports the exit code of the command in a real shell`() {
        listOf(ShellProtocol::wrap, ShellProtocol::wrapRaw).forEach { wrap ->
            assertEquals(3, run(wrap("echo hi; exit 3", "MARK"))!!.exitCode)
            assertEquals("hi\n", run(wrap("echo hi # note", "MARK"))!!.bytes.decodeToString())
            assertNotNull("a broken command still finishes", run(wrap("echo 'oops", "MARK"))!!.exitCode)
        }
    }
}
